package de.mts.syscore.power.core.storage;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java runtime state of an energy storage unit (UPS, 48V exotic UPS, battery cabinet, BESS, or SMES).
 */
public final class EnergyStorageState {

    public static final double AMBIENT_TEMP_C = 25.0;

    private final StorageSpec spec;
    private StorageMode mode;
    private boolean formed;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private long storedWt;
    private int mediumAmountMb;
    private double tempC = AMBIENT_TEMP_C;
    private boolean localClampCoupled;
    private boolean preferredItClampPresent;
    private double lastChargeWatts;
    private double lastDischargeWatts;
    private double liveBusVolts;

    public EnergyStorageState(StorageSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.mode = StorageMode.AUTO_BUFFER;
        this.formed = !spec.family().isMultiblock();
        // Sealed units never need medium; non-local units default coupled to true.
        this.localClampCoupled = !spec.family().isLocalClampOnly();
    }

    public StorageSpec spec() {
        return spec;
    }

    public IPowerTier tier() {
        return spec.tier();
    }

    public VoltageTier gridVoltage() {
        return spec.gridVoltage();
    }

    public StorageMode mode() {
        return mode;
    }

    public void setMode(StorageMode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
    }

    public boolean isFormed() {
        return formed;
    }

    public void setFormed(boolean formed) {
        this.formed = formed;
        if (!formed) {
            clearLiveWatts();
        }
    }

    public boolean isLotoLocked() {
        return lotoLocked;
    }

    public boolean setLotoLocked(boolean locked, UUID actorId) {
        if (locked) {
            lotoLocked = true;
            lotoActorId = actorId;
            clearLiveWatts();
        } else {
            lotoLocked = false;
            lotoActorId = null;
        }
        return lotoLocked == locked;
    }

    public UUID lotoActorId() {
        return lotoActorId;
    }

    public LockoutReason lockoutReason() {
        return lockoutReason;
    }

    public void applyLockout(LockoutReason reason) {
        this.lockoutReason = Objects.requireNonNull(reason, "reason");
        clearLiveWatts();
    }

    public boolean clearLockout() {
        if (lotoLocked || lockoutReason == null) {
            return false;
        }
        lockoutReason = null;
        return true;
    }

    public void setLockoutRaw(LockoutReason reason) {
        this.lockoutReason = reason;
        if (reason != null) {
            clearLiveWatts();
        }
    }

    /** Triggers a superconducting quench: discharges stored energy to 0 and locks out. */
    public void triggerQuench() {
        storedWt = 0L;
        applyLockout(PowerGridLockouts.QUENCH);
    }

    // ---- energy & SoC ----

    public long storedWt() {
        return storedWt;
    }

    public void setStoredWt(long storedWt) {
        this.storedWt = Math.max(0L, Math.min(spec.capacityWt(), storedWt));
    }

    public double socFraction() {
        return spec.capacityWt() > 0L ? (double) storedWt / spec.capacityWt() : 0.0;
    }

    public double socPercent() {
        return socFraction() * 100.0;
    }

    /** Discrete BlockState indicator in range 0..4 (0 when empty, 1..4 in 25% segments). */
    public int socLevel() {
        if (storedWt <= 0L) {
            return 0;
        }
        double f = socFraction();
        if (f <= 0.25) {
            return 1;
        }
        if (f <= 0.50) {
            return 2;
        }
        if (f <= 0.75) {
            return 3;
        }
        return 4;
    }

    public long estimatedRemainingTicks() {
        if (storedWt <= 0L || lastDischargeWatts <= 0.0) {
            return 0L;
        }
        double effWatts = lastDischargeWatts / spec.oneWayEfficiency();
        return effWatts > 0.0 ? (long) Math.floor(storedWt / effWatts) : 0L;
    }

    // ---- medium & coupling ----

    public int mediumAmountMb() {
        return mediumAmountMb;
    }

    public void setMediumAmountMb(int mediumAmountMb) {
        this.mediumAmountMb = Math.max(0, Math.min(spec.mediumCapacityMb(), mediumAmountMb));
    }

    public int addMediumMb(int amountMb) {
        if (amountMb <= 0 || spec.mediumCapacityMb() <= 0) {
            return 0;
        }
        int accepted = Math.min(amountMb, spec.mediumCapacityMb() - mediumAmountMb);
        mediumAmountMb += accepted;
        return accepted;
    }

    public int drainMediumMb(int maxAmountMb) {
        if (maxAmountMb <= 0) {
            return 0;
        }
        int drained = Math.min(maxAmountMb, mediumAmountMb);
        mediumAmountMb -= drained;
        return drained;
    }

    public boolean hasRequiredMedium() {
        return !spec.medium().isRequired() || mediumAmountMb >= spec.minRequiredMediumMb();
    }

    public double tempC() {
        return tempC;
    }

    public void setTempC(double tempC) {
        if (Double.isFinite(tempC)) {
            this.tempC = Math.max(AMBIENT_TEMP_C, tempC);
        }
    }

    public boolean isLocalClampCoupled() {
        return localClampCoupled;
    }

    public void setLocalClampCoupled(boolean localClampCoupled) {
        this.localClampCoupled = !spec.family().isLocalClampOnly() || localClampCoupled;
        if (!this.localClampCoupled) {
            clearLiveWatts();
        }
    }

    public boolean isPreferredItClampPresent() {
        return preferredItClampPresent;
    }

    public void setPreferredItClampPresent(boolean preferredItClampPresent) {
        this.preferredItClampPresent = preferredItClampPresent;
    }

    // ---- charge/discharge contract ----

    public boolean canOperate() {
        if (!formed || lotoLocked || lockoutReason != null) {
            return false;
        }
        if (spec.family().isLocalClampOnly() && !localClampCoupled) {
            return false;
        }
        return hasRequiredMedium();
    }

    public boolean canCharge() {
        return canOperate() && mode.canCharge() && storedWt < spec.capacityWt();
    }

    public boolean canDischarge() {
        return canOperate() && mode.canDischarge() && storedWt > 0L;
    }

    public double demandedChargeWatts() {
        if (!canCharge()) {
            return 0.0;
        }
        long headroomWt = spec.capacityWt() - storedWt;
        double maxGridIn = headroomWt / spec.oneWayEfficiency();
        return Math.min(spec.maxChargeWatts(), Math.max(0.0, maxGridIn));
    }

    public double availableDischargeWatts() {
        if (!canDischarge()) {
            return 0.0;
        }
        double maxGridOut = storedWt * spec.oneWayEfficiency();
        return Math.min(spec.maxDischargeWatts(), Math.max(0.0, maxGridOut));
    }

    /** Commits grid power drawn into storage for one tick. Returns actual grid watts accepted. */
    public double commitCharge(double offeredGridWatts) {
        if (!canCharge() || !Double.isFinite(offeredGridWatts) || offeredGridWatts <= 0.0) {
            lastChargeWatts = 0.0;
            return 0.0;
        }
        double eta = spec.oneWayEfficiency();
        double maxAccept = Math.min(spec.maxChargeWatts(), (spec.capacityWt() - storedWt) / eta);
        double accepted = Math.max(0.0, Math.min(offeredGridWatts, maxAccept));
        long storedDelta = Math.round(accepted * eta);
        storedWt = Math.min(spec.capacityWt(), storedWt + storedDelta);
        lastChargeWatts = accepted;
        lastDischargeWatts = 0.0;
        return accepted;
    }

    /** Commits grid power discharged from storage for one tick. Returns actual grid watts delivered. */
    public double commitDischarge(double requestedGridWatts) {
        if (!canDischarge() || !Double.isFinite(requestedGridWatts) || requestedGridWatts <= 0.0) {
            lastDischargeWatts = 0.0;
            return 0.0;
        }
        double eta = spec.oneWayEfficiency();
        double maxDeliver = Math.min(spec.maxDischargeWatts(), storedWt * eta);
        double delivered = Math.max(0.0, Math.min(requestedGridWatts, maxDeliver));
        long consumed = Math.min(storedWt, Math.max(1L, Math.round(delivered / eta)));
        storedWt -= consumed;
        lastDischargeWatts = delivered;
        lastChargeWatts = 0.0;
        return delivered;
    }

    public void clearLiveWatts() {
        lastChargeWatts = 0.0;
        lastDischargeWatts = 0.0;
    }

    public double lastChargeWatts() {
        return lastChargeWatts;
    }

    public double lastDischargeWatts() {
        return lastDischargeWatts;
    }

    public double liveBusVolts() {
        return liveBusVolts;
    }

    public void setLiveBusVolts(double liveBusVolts) {
        this.liveBusVolts = Double.isFinite(liveBusVolts) ? Math.max(0.0, liveBusVolts) : 0.0;
    }

    public double effectiveInertiaContribution() {
        return canOperate() && storedWt > 0L ? spec.syntheticInertia() : 0.0;
    }

    public boolean isEnergized() {
        return canOperate()
                && spec.gridVoltage().nominalVolts() >= 20_000
                && (liveBusVolts >= 20_000.0 || lastChargeWatts > 0.0 || lastDischargeWatts > 0.0 || storedWt > 0L);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!formed || mode == StorageMode.STANDBY || (spec.family().isLocalClampOnly() && !localClampCoupled)) {
            return PowerVisualState.OFF;
        }
        if (!hasRequiredMedium()) {
            return PowerVisualState.OFF;
        }
        if (lastChargeWatts > spec.maxChargeWatts() || lastDischargeWatts > spec.maxDischargeWatts()) {
            return PowerVisualState.OVERLOAD;
        }
        if (lastChargeWatts > 0.0 || lastDischargeWatts > 0.0) {
            return PowerVisualState.ONLINE;
        }
        return storedWt > 0L || liveBusVolts > 0.0 ? PowerVisualState.IDLE : PowerVisualState.OFF;
    }
}
