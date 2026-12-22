package de.mts.syscore.power.core.transformer;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java state machine and power/thermal model of one multiblock power transformer.
 */
public final class TransformerState {

    public static final double AMBIENT_TEMP_C = 25.0;
    public static final double BUCHHOLZ_WARN_TEMP_C = 95.0;
    public static final double QUENCH_TEMP_C = 85.0;
    public static final double CRITICAL_RUNAWAY_TEMP_C = 125.0;

    /** Result of a single power transfer calculation. */
    public record TransferResult(
            double inputWatts,
            double outputWatts,
            double lossWatts,
            double effectiveOutputVolts
    ) {
        public static final TransferResult ZERO = new TransferResult(0.0, 0.0, 0.0, 0.0);
    }

    private final IPowerTier tier;
    private final TransformerSpec spec;
    private TransformerMode mode = TransformerMode.AUTO_BIDIRECTIONAL;
    private TapSetting tap = TapSetting.NOMINAL;
    private boolean formed;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private VoltageTier primaryVoltage;
    private VoltageTier secondaryVoltage;
    private int fluidAmountMb;
    private int fluidCapacityMb;
    private int radiatorCount;
    private double coreTempC = AMBIENT_TEMP_C;
    private long wattTripLimit;
    private double lastInputWatts;
    private double lastOutputWatts;
    private double lastLossWatts;

    public TransformerState(IPowerTier tier) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.spec = TransformerSpec.of(tier);
        this.fluidCapacityMb = spec.fluidCapacityMb();
        this.wattTripLimit = tier.nominalWatts();
    }

    public IPowerTier tier() {
        return tier;
    }

    public int tierLevel() {
        return tier.tierLevel();
    }

    public TransformerSpec spec() {
        return spec;
    }

    public TransformerMode mode() {
        return mode;
    }

    public void setMode(TransformerMode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
    }

    public TapSetting tap() {
        return tap;
    }

    public void setTap(TapSetting tap) {
        this.tap = Objects.requireNonNull(tap, "tap");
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

    public UUID lotoActorId() {
        return lotoActorId;
    }

    public boolean setLotoLocked(boolean locked, UUID actorId) {
        this.lotoLocked = locked;
        this.lotoActorId = locked ? actorId : null;
        if (locked) {
            clearLiveWatts();
        }
        return true;
    }

    public LockoutReason lockoutReason() {
        return lockoutReason;
    }

    public void applyLockout(LockoutReason reason) {
        if (reason == null || reason == LockoutReason.NONE) {
            return;
        }
        this.lockoutReason = reason;
        clearLiveWatts();
    }

    /** Clears an active lockout unless LOTO is engaged. */
    public boolean resetLockout() {
        if (lotoLocked) {
            return false;
        }
        this.lockoutReason = null;
        return true;
    }

    public VoltageTier primaryVoltage() {
        return primaryVoltage;
    }

    public void setPrimaryVoltage(VoltageTier primaryVoltage) {
        this.primaryVoltage = primaryVoltage;
    }

    public VoltageTier secondaryVoltage() {
        return secondaryVoltage;
    }

    public void setSecondaryVoltage(VoltageTier secondaryVoltage) {
        this.secondaryVoltage = secondaryVoltage;
    }

    public int fluidAmountMb() {
        return fluidAmountMb;
    }

    public int fluidCapacityMb() {
        return fluidCapacityMb;
    }

    public void setFluidAmountMb(int amountMb) {
        this.fluidAmountMb = Math.max(0, Math.min(fluidCapacityMb, amountMb));
    }

    public int fillFluid(int amountMb) {
        if (amountMb <= 0 || fluidCapacityMb <= 0) {
            return 0;
        }
        int accepted = Math.min(amountMb, fluidCapacityMb - fluidAmountMb);
        fluidAmountMb += accepted;
        return accepted;
    }

    public int drainFluid(int amountMb) {
        if (amountMb <= 0 || fluidAmountMb <= 0) {
            return 0;
        }
        int drained = Math.min(amountMb, fluidAmountMb);
        fluidAmountMb -= drained;
        return drained;
    }

    public int radiatorCount() {
        return radiatorCount;
    }

    public void setRadiatorCount(int radiatorCount) {
        this.radiatorCount = Math.max(0, radiatorCount);
    }

    public double coreTempC() {
        return coreTempC;
    }

    public void setCoreTempC(double coreTempC) {
        this.coreTempC = Math.max(AMBIENT_TEMP_C, coreTempC);
    }

    public long wattTripLimit() {
        return wattTripLimit;
    }

    public void setWattTripLimit(long wattTripLimit) {
        if (wattTripLimit <= 0) {
            throw new IllegalArgumentException("wattTripLimit must be > 0");
        }
        this.wattTripLimit = wattTripLimit;
    }

    public double lastInputWatts() {
        return lastInputWatts;
    }

    public double lastOutputWatts() {
        return lastOutputWatts;
    }

    public double lastLossWatts() {
        return lastLossWatts;
    }

    public void clearLiveWatts() {
        this.lastInputWatts = 0.0;
        this.lastOutputWatts = 0.0;
        this.lastLossWatts = 0.0;
    }

    public double effectiveSecondaryVolts() {
        return secondaryVoltage == null ? 0.0 : tap.adjustedVolts(secondaryVoltage.nominalVolts());
    }

    /** True only when structure, bushings, fluid, mode, LOTO, and lockout all permit operation. */
    public boolean canOperate() {
        return formed
                && !lotoLocked
                && lockoutReason == null
                && mode != TransformerMode.ISOLATED
                && primaryVoltage != null
                && secondaryVoltage != null
                && primaryVoltage != secondaryVoltage
                && spec.isBushingVoltageAllowed(primaryVoltage)
                && spec.isBushingVoltageAllowed(secondaryVoltage)
                && fluidAmountMb >= spec.requiredFluidMb();
    }

    /** True when power may flow in the requested direction under the active {@link TransformerMode}. */
    public boolean canTransfer(boolean primaryToSecondary) {
        if (!canOperate()) {
            return false;
        }
        VoltageTier from = primaryToSecondary ? primaryVoltage : secondaryVoltage;
        VoltageTier to = primaryToSecondary ? secondaryVoltage : primaryVoltage;
        return switch (mode) {
            case AUTO_BIDIRECTIONAL -> true;
            case STEP_UP -> from.nominalVolts() < to.nominalVolts();
            case STEP_DOWN -> from.nominalVolts() > to.nominalVolts();
            case ISOLATED -> false;
        };
    }

    public TransferResult transferWatts(double requestedOutputWatts) {
        return transferWatts(true, requestedOutputWatts);
    }

    public TransferResult transferWatts(boolean primaryToSecondary, double requestedOutputWatts) {
        if (!canTransfer(primaryToSecondary) || requestedOutputWatts <= 0.0 || !Double.isFinite(requestedOutputWatts)) {
            clearLiveWatts();
            return TransferResult.ZERO;
        }
        double outWatts = Math.min(requestedOutputWatts, (double) tier.nominalWatts());
        double inWatts = outWatts / spec.efficiency();
        double lossWatts = inWatts - outWatts;
        VoltageTier outTier = primaryToSecondary ? secondaryVoltage : primaryVoltage;
        double effectiveVolts = tap.adjustedVolts(outTier.nominalVolts());

        this.lastInputWatts = inWatts;
        this.lastOutputWatts = outWatts;
        this.lastLossWatts = lossWatts;
        return new TransferResult(inWatts, outWatts, lossWatts, effectiveVolts);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!formed || mode == TransformerMode.ISOLATED) {
            return PowerVisualState.OFF;
        }
        if (!canOperate()) {
            return PowerVisualState.OFF;
        }
        if (lastOutputWatts > wattTripLimit || coreTempC >= BUCHHOLZ_WARN_TEMP_C) {
            return PowerVisualState.OVERLOAD;
        }
        if (lastOutputWatts > 0.0) {
            return PowerVisualState.ONLINE;
        }
        return PowerVisualState.IDLE;
    }
}
