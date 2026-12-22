package de.mts.syscore.power.core.generation;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java runtime state of a diesel genset, synchronous turbine, or synchronous condenser.
 */
public final class GeneratorState {

    private final GeneratorSpec spec;
    private GovernorMode governorMode;
    private boolean formed;
    private boolean running;
    private boolean coupled;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private int fuelAmountMb;
    private double fuelRemainderMb;
    private double rotorHz;
    private double speedTrimHz;
    private boolean autoSyncEnabled;
    private double lastOutputWatts;
    private double liveBusVolts;
    private double liveBusFrequencyHz;

    public GeneratorState(GeneratorSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.governorMode = GovernorMode.DROOP;
        this.formed = !spec.family().isMultiblock();
        this.autoSyncEnabled = spec.family() == GeneratorFamily.DIESEL_GENSET;
    }

    public GeneratorSpec spec() {
        return spec;
    }

    public IPowerTier tier() {
        return spec.tier();
    }

    public VoltageTier gridVoltage() {
        return spec.gridVoltage();
    }

    public GovernorMode governorMode() {
        return governorMode;
    }

    public void setGovernorMode(GovernorMode governorMode) {
        this.governorMode = Objects.requireNonNull(governorMode, "governorMode");
    }

    public boolean isFormed() {
        return formed;
    }

    public void setFormed(boolean formed) {
        this.formed = formed;
        if (!formed) {
            coupled = false;
            running = false;
            lastOutputWatts = 0.0;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public boolean start() {
        if (!formed || lotoLocked || lockoutReason != null) {
            return false;
        }
        if (spec.requiresFuel() && fuelAmountMb <= 0) {
            return false;
        }
        running = true;
        return true;
    }

    public void stop() {
        running = false;
        coupled = false;
        lastOutputWatts = 0.0;
    }

    public void setRunningRaw(boolean running) {
        this.running = running && formed && !lotoLocked && lockoutReason == null;
        if (!this.running) {
            this.coupled = false;
        }
    }

    public boolean isCoupled() {
        return coupled;
    }

    public void setCoupledRaw(boolean coupled) {
        this.coupled = coupled && formed && !lotoLocked && lockoutReason == null;
        if (!this.coupled) {
            this.lastOutputWatts = 0.0;
        }
    }

    public void decouple() {
        coupled = false;
        lastOutputWatts = 0.0;
    }

    public boolean isLotoLocked() {
        return lotoLocked;
    }

    public boolean setLotoLocked(boolean locked, UUID actorId) {
        if (locked) {
            lotoLocked = true;
            lotoActorId = actorId;
            running = false;
            coupled = false;
            lastOutputWatts = 0.0;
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
        this.running = false;
        this.coupled = false;
        this.lastOutputWatts = 0.0;
    }

    public boolean clearLockout() {
        if (lotoLocked) {
            return false;
        }
        if (lockoutReason == null) {
            return false;
        }
        lockoutReason = null;
        return true;
    }

    public void setLockoutRaw(LockoutReason reason) {
        this.lockoutReason = reason;
        if (reason != null) {
            this.running = false;
            this.coupled = false;
            this.lastOutputWatts = 0.0;
        }
    }

    // ---- fuel ----

    public int fuelAmountMb() {
        return fuelAmountMb;
    }

    public void setFuelAmountMb(int fuelAmountMb) {
        this.fuelAmountMb = Math.max(0, Math.min(spec.fuelCapacityMb(), fuelAmountMb));
    }

    /** Inserts fuel into the internal tank; returns the accepted amount in mB. */
    public int addFuelMb(int amountMb) {
        if (amountMb <= 0 || spec.fuelCapacityMb() <= 0) {
            return 0;
        }
        int accepted = Math.min(amountMb, spec.fuelCapacityMb() - fuelAmountMb);
        fuelAmountMb += accepted;
        return accepted;
    }

    public int drainFuelMb(int maxAmountMb) {
        if (maxAmountMb <= 0) {
            return 0;
        }
        int drained = Math.min(maxAmountMb, fuelAmountMb);
        fuelAmountMb -= drained;
        return drained;
    }

    private void consumeFuelFractional(double mb) {
        if (!spec.requiresFuel() || mb <= 0.0) {
            return;
        }
        fuelRemainderMb += mb;
        int whole = (int) Math.floor(fuelRemainderMb);
        if (whole > 0) {
            int taken = Math.min(whole, fuelAmountMb);
            fuelAmountMb -= taken;
            fuelRemainderMb = Math.max(0.0, fuelRemainderMb - whole);
            if (fuelAmountMb == 0) {
                fuelRemainderMb = 0.0;
            }
        }
    }

    // ---- synchronoscope & speed ----

    public double rotorHz() {
        return rotorHz;
    }

    public void setRotorHz(double rotorHz) {
        if (!Double.isFinite(rotorHz)) {
            return;
        }
        this.rotorHz = Math.max(0.0, Math.min(60.0, rotorHz));
    }

    public double speedTrimHz() {
        return speedTrimHz;
    }

    public void setSpeedTrimHz(double speedTrimHz) {
        if (!Double.isFinite(speedTrimHz)) {
            return;
        }
        this.speedTrimHz = Math.max(-GeneratorSpec.MAX_TRIM_HZ, Math.min(GeneratorSpec.MAX_TRIM_HZ, speedTrimHz));
    }

    public void adjustSpeedTrimHz(double deltaHz) {
        setSpeedTrimHz(speedTrimHz + deltaHz);
    }

    public boolean isAutoSyncEnabled() {
        return autoSyncEnabled;
    }

    public void setAutoSyncEnabled(boolean autoSyncEnabled) {
        this.autoSyncEnabled = autoSyncEnabled;
    }

    public double frequencyErrorHz(double busVolts, double busFrequencyHz) {
        double target = busVolts > 0.0 && busFrequencyHz > 0.0 ? busFrequencyHz : GeneratorSpec.NOMINAL_HZ;
        return rotorHz - target;
    }

    public boolean isWithinSyncWindow(double busVolts, double busFrequencyHz) {
        return Math.abs(frequencyErrorHz(busVolts, busFrequencyHz)) <= GeneratorSpec.SYNC_WINDOW_HZ + 1e-9;
    }

    /**
     * Attempts to close the generator breaker onto the bus.
     *
     * <p>Dead bus ({@code busVolts <= 0.0}, blackstart): requires {@code |rotorHz - 50.00| <= 0.15 Hz}.
     * Live bus ({@code busVolts > 0.0}): requires {@code |rotorHz - busFrequencyHz| <= 0.15 Hz}.
     * Any attempt outside the tolerance window trips immediately with {@link PowerGridLockouts#SYNC_FAULT}.
     */
    public boolean tryCouple(double busVolts, double busFrequencyHz) {
        if (!formed || lotoLocked || lockoutReason != null || !running) {
            return false;
        }
        if (spec.requiresFuel() && fuelAmountMb <= 0) {
            return false;
        }
        if (coupled) {
            return true;
        }
        if (isWithinSyncWindow(busVolts, busFrequencyHz)) {
            coupled = true;
            return true;
        }
        coupled = false;
        applyLockout(PowerGridLockouts.SYNC_FAULT);
        return false;
    }

    /**
     * Advances rotor speed, fuel consumption, overspeed protection, and optional diesel auto-sync.
     *
     * @return true if a protection trip or coupling transition occurred
     */
    public boolean stepMechanicalTick(double busVolts, double busFrequencyHz) {
        boolean changed = false;
        this.liveBusVolts = Double.isFinite(busVolts) ? Math.max(0.0, busVolts) : 0.0;
        this.liveBusFrequencyHz = Double.isFinite(busFrequencyHz) ? Math.max(0.0, busFrequencyHz) : 0.0;

        if (!formed || lotoLocked || lockoutReason != null) {
            if (coupled || running) {
                changed = true;
            }
            coupled = false;
            running = false;
            lastOutputWatts = 0.0;
            rotorHz = Math.max(0.0, rotorHz - spec.coastDownHzPerTick());
            return changed;
        }

        if (rotorHz >= GeneratorSpec.OVERSPEED_THRESHOLD_HZ) {
            applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
            return true;
        }

        boolean hasFuel = !spec.requiresFuel() || fuelAmountMb > 0;
        if (!running || !hasFuel) {
            if (coupled) {
                coupled = false;
                lastOutputWatts = 0.0;
                changed = true;
            }
            if (!hasFuel && running) {
                running = false;
                changed = true;
            }
            rotorHz = Math.max(0.0, rotorHz - spec.coastDownHzPerTick());
            return changed;
        }

        // Running with fuel available.
        consumeFuelFractional(spec.idleFuelMbPerTick());

        double targetHz;
        if (coupled) {
            targetHz = (liveBusVolts > 0.0 && liveBusFrequencyHz > 0.0)
                    ? liveBusFrequencyHz
                    : GeneratorSpec.NOMINAL_HZ + speedTrimHz;
            // Synchronized machine tracks the bus frequency tightly.
            double maxStep = spec.spinUpHzPerTick();
            double diff = targetHz - rotorHz;
            if (Math.abs(diff) <= maxStep) {
                rotorHz = targetHz;
            } else {
                rotorHz += Math.copySign(maxStep, diff);
            }
        } else {
            double busTarget = (liveBusVolts > 0.0 && liveBusFrequencyHz > 0.0)
                    ? liveBusFrequencyHz
                    : GeneratorSpec.NOMINAL_HZ;
            if (autoSyncEnabled) {
                targetHz = busTarget;
            } else {
                targetHz = GeneratorSpec.NOMINAL_HZ + speedTrimHz;
            }
            double step = Math.abs(targetHz - rotorHz) < 1.0 && autoSyncEnabled
                    ? Math.max(spec.autoSyncTrimStepHz(), 0.02)
                    : spec.spinUpHzPerTick();
            double diff = targetHz - rotorHz;
            if (Math.abs(diff) <= step) {
                rotorHz = targetHz;
            } else {
                rotorHz += Math.copySign(step, diff);
            }
            if (spec.family() == GeneratorFamily.DIESEL_GENSET && autoSyncEnabled
                    && isWithinSyncWindow(liveBusVolts, liveBusFrequencyHz)) {
                coupled = true;
                changed = true;
            }
        }

        if (rotorHz >= GeneratorSpec.OVERSPEED_THRESHOLD_HZ) {
            applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
            return true;
        }
        return changed;
    }

    // ---- solver integration ----

    public boolean canOperate() {
        if (!formed || lotoLocked || lockoutReason != null || !running || !coupled) {
            return false;
        }
        return !spec.requiresFuel() || fuelAmountMb > 0;
    }

    public boolean canSupplyActivePower() {
        return spec.family().producesActivePower() && canOperate();
    }

    public double availableOutputWatts() {
        return canSupplyActivePower() ? spec.ratedWatts() : 0.0;
    }

    /** Commits active output for one solve tick and burns proportional fuel. */
    public double commitSupplyWatts(double requestedOutputWatts) {
        if (!canSupplyActivePower() || !Double.isFinite(requestedOutputWatts) || requestedOutputWatts <= 0.0) {
            lastOutputWatts = 0.0;
            return 0.0;
        }
        double delivered = Math.min(spec.ratedWatts(), requestedOutputWatts);
        lastOutputWatts = delivered;
        consumeFuelFractional(delivered * spec.fuelMbPerWattTick());
        return delivered;
    }

    public double condenserDemandedWatts() {
        if (spec.family() != GeneratorFamily.SYNCHRONOUS_CONDENSER || !canOperate()) {
            return 0.0;
        }
        return spec.condenserParasiticWatts();
    }

    public double commitCondenserLoad(double deliveredWatts) {
        double accepted = Math.max(0.0, Math.min(condenserDemandedWatts(),
                Double.isFinite(deliveredWatts) ? deliveredWatts : 0.0));
        lastOutputWatts = accepted;
        return accepted;
    }

    public void clearLiveWatts() {
        lastOutputWatts = 0.0;
    }

    public double lastOutputWatts() {
        return lastOutputWatts;
    }

    public double liveBusVolts() {
        return liveBusVolts;
    }

    public double liveBusFrequencyHz() {
        return liveBusFrequencyHz;
    }

    public void setLiveBusTelemetry(double volts, double frequencyHz) {
        this.liveBusVolts = Double.isFinite(volts) ? Math.max(0.0, volts) : 0.0;
        this.liveBusFrequencyHz = Double.isFinite(frequencyHz) ? Math.max(0.0, frequencyHz) : 0.0;
    }

    public double effectiveInertiaContribution() {
        return canOperate() ? spec.inertia() : 0.0;
    }

    public SourcePriority sourcePriority() {
        return governorMode == GovernorMode.ISOCHRONOUS
                ? SourcePriority.BASE_GENERATION
                : SourcePriority.SYNCHRONOUS_DROOP;
    }

    public boolean supportsDroopSharing() {
        return governorMode.supportsDroopSharing();
    }

    public boolean isEnergized() {
        return canOperate() && (liveBusVolts >= 20_000.0 || lastOutputWatts > 0.0
                || spec.gridVoltage().nominalVolts() >= 20_000);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!formed || !running) {
            return PowerVisualState.OFF;
        }
        if (!coupled) {
            return PowerVisualState.IDLE;
        }
        if (spec.family().producesActivePower() && lastOutputWatts > spec.ratedWatts()) {
            return PowerVisualState.OVERLOAD;
        }
        return lastOutputWatts > 0.0 || spec.family() == GeneratorFamily.SYNCHRONOUS_CONDENSER
                ? PowerVisualState.ONLINE
                : PowerVisualState.IDLE;
    }
}
