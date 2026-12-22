package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.Objects;
import java.util.UUID;

/** Pure-Java runtime state of a small vertical (1x3x1) or large multiblock wind turbine. */
public final class WindTurbineState {

    private final WindTurbineSpec spec;
    private boolean formed;
    private boolean running = true;
    private boolean stormBrakeEnabled = true;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private boolean skyAccess = true;
    private boolean rotorClear = true;
    private int hubAltitudeY = 64;
    private double windFactor;
    private double rotorRpm;
    private double availableWatts;
    private double lastSuppliedWatts;
    private double liveBusVolts;

    public WindTurbineState(WindTurbineSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.formed = !spec.family().isMultiblock();
    }

    public WindTurbineSpec spec() {
        return spec;
    }

    public IPowerTier powerTier() {
        return spec.tier();
    }

    public VoltageTier voltageTier() {
        return spec.gridVoltage();
    }

    public boolean isFormed() {
        return formed;
    }

    public void setFormed(boolean formed) {
        this.formed = formed;
        if (!formed) {
            availableWatts = 0.0;
            lastSuppliedWatts = 0.0;
            rotorRpm = 0.0;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
        if (!running) {
            availableWatts = 0.0;
            lastSuppliedWatts = 0.0;
        }
    }

    public boolean isStormBrakeEnabled() {
        return stormBrakeEnabled;
    }

    public void setStormBrakeEnabled(boolean stormBrakeEnabled) {
        this.stormBrakeEnabled = stormBrakeEnabled;
    }

    public boolean isLotoLocked() {
        return lotoLocked;
    }

    public boolean setLotoLocked(boolean locked, UUID actorId) {
        if (locked) {
            lotoLocked = true;
            lotoActorId = actorId;
            availableWatts = 0.0;
            lastSuppliedWatts = 0.0;
            rotorRpm = 0.0;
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
        this.availableWatts = 0.0;
        this.lastSuppliedWatts = 0.0;
        this.windFactor = 0.0;
    }

    public void setLockoutRaw(LockoutReason reason) {
        this.lockoutReason = reason;
        if (reason != null) {
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            this.windFactor = 0.0;
        }
    }

    public boolean clearLockout() {
        if (lotoLocked || lockoutReason == null) {
            return false;
        }
        lockoutReason = null;
        return true;
    }

    public boolean hasSkyAccess() {
        return skyAccess;
    }

    public boolean isRotorClear() {
        return rotorClear;
    }

    public int hubAltitudeY() {
        return hubAltitudeY;
    }

    public double windFactor() {
        return windFactor;
    }

    public double rotorRpm() {
        return rotorRpm;
    }

    public void setRotorRpm(double rotorRpm) {
        if (Double.isFinite(rotorRpm)) {
            this.rotorRpm = Math.max(0.0, rotorRpm);
        }
    }

    public double lastSuppliedWatts() {
        return lastSuppliedWatts;
    }

    public double liveBusVolts() {
        return liveBusVolts;
    }

    public void setLiveBusVolts(double liveBusVolts) {
        this.liveBusVolts = Double.isFinite(liveBusVolts) ? Math.max(0.0, liveBusVolts) : 0.0;
    }

    /**
     * Evaluates wind generation, rotor obstruction, storm brake clamping, and extreme-gust overspeed.
     */
    public void stepWind(boolean hasSkyAndWindAccess, boolean rotorClear, int hubAltitudeY,
                         boolean raining, boolean thundering, double gustFactor) {
        this.skyAccess = hasSkyAndWindAccess;
        this.rotorClear = rotorClear;
        this.hubAltitudeY = hubAltitudeY;

        if (!formed || lotoLocked) {
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            this.windFactor = 0.0;
            this.rotorRpm = Math.max(0.0, this.rotorRpm * 0.60);
            return;
        }

        if (!rotorClear) {
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            this.windFactor = 0.0;
            this.rotorRpm = Math.max(0.0, this.rotorRpm * 0.40);
            applyLockout(PowerGridLockouts.ROTOR_OBSTRUCTED);
            return;
        }

        if (lockoutReason != null || !running || !hasSkyAndWindAccess) {
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            this.windFactor = 0.0;
            this.rotorRpm = Math.max(0.0, this.rotorRpm * 0.65);
            return;
        }

        double alt = WindTurbineSpec.altitudeFactor(hubAltitudeY);
        double weather = thundering ? WindTurbineSpec.THUNDER_WIND_MULTIPLIER
                : (raining ? WindTurbineSpec.RAIN_WIND_MULTIPLIER : 1.0);
        double gust = Double.isFinite(gustFactor) ? Math.max(0.5, Math.min(1.5, gustFactor)) : 1.0;
        double rawFactor = alt * weather * gust;

        if (stormBrakeEnabled) {
            double clamped = Math.min(1.0, rawFactor);
            this.windFactor = clamped;
            this.rotorRpm = spec.nominalRpm() * clamped;
            this.availableWatts = spec.nominalWatts() * clamped;
        } else {
            this.windFactor = rawFactor;
            this.rotorRpm = spec.nominalRpm() * rawFactor;
            double cappedOutputFactor = Math.min(WindTurbineSpec.STORM_OVERBOOST_CAP, rawFactor);
            this.availableWatts = spec.nominalWatts() * cappedOutputFactor;
            if (this.rotorRpm > spec.maxSafeRpm() * 1.05) {
                applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
            }
        }
    }

    public SourcePriority priority() {
        return SourcePriority.BASE_GENERATION;
    }

    public boolean canOperate() {
        return formed && running && !lotoLocked && lockoutReason == null && rotorClear;
    }

    public double availableOutputWatts() {
        return canOperate() ? availableWatts : 0.0;
    }

    public double commitSupplyWatts(double requestedOutputWatts) {
        if (!canOperate() || !Double.isFinite(requestedOutputWatts) || requestedOutputWatts <= 0.0) {
            lastSuppliedWatts = 0.0;
            return 0.0;
        }
        double supplied = Math.min(availableWatts, requestedOutputWatts);
        lastSuppliedWatts = supplied;
        return supplied;
    }

    public void clearLiveWatts() {
        lastSuppliedWatts = 0.0;
    }

    public double effectiveInertiaContribution() {
        return canOperate() ? spec.inertia() : 0.0;
    }

    public boolean isEnergized() {
        return canOperate() && spec.gridVoltage().nominalVolts() >= 20_000
                && (availableWatts > 0.0 || lastSuppliedWatts > 0.0 || liveBusVolts >= 20_000.0);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!formed || !running) {
            return PowerVisualState.OFF;
        }
        if (availableWatts > spec.nominalWatts() * 1.01) {
            return PowerVisualState.OVERLOAD;
        }
        if (lastSuppliedWatts > 0.0 || availableWatts > 0.0) {
            return PowerVisualState.ONLINE;
        }
        return PowerVisualState.IDLE;
    }
}
