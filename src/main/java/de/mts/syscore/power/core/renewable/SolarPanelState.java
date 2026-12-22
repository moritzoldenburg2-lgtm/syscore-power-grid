package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;

import java.util.Objects;
import java.util.UUID;

/** Pure-Java runtime state of one T1..T4 solar panel module. */
public final class SolarPanelState {

    private final SolarTierSpec spec;
    private boolean feedEnabled = true;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private boolean skyAccess;
    private double effectiveFactor;
    private double availableWatts;
    private double lastSuppliedWatts;
    private double liveBusVolts;

    public SolarPanelState(SolarTierSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    public SolarTierSpec spec() {
        return spec;
    }

    public IPowerTier powerTier() {
        return spec.powerTier();
    }

    public VoltageTier voltageTier() {
        return spec.voltageTier();
    }

    public boolean isFeedEnabled() {
        return feedEnabled;
    }

    public void setFeedEnabled(boolean feedEnabled) {
        this.feedEnabled = feedEnabled;
        if (!feedEnabled) {
            availableWatts = 0.0;
            lastSuppliedWatts = 0.0;
            effectiveFactor = 0.0;
        }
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
            effectiveFactor = 0.0;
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
        this.effectiveFactor = 0.0;
    }

    public void setLockoutRaw(LockoutReason reason) {
        this.lockoutReason = reason;
        if (reason != null) {
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            this.effectiveFactor = 0.0;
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

    public double effectiveFactor() {
        return effectiveFactor;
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

    /** Deterministically recomputes available solar output from sky access, sun angle, weather, and altitude. */
    public void stepEnvironment(boolean hasSkyAccess, double sunFactor,
                                boolean raining, boolean thundering, int altitudeY) {
        this.skyAccess = hasSkyAccess;
        if (!feedEnabled || lotoLocked || lockoutReason != null
                || !hasSkyAccess || !Double.isFinite(sunFactor) || sunFactor <= 0.0) {
            this.effectiveFactor = 0.0;
            this.availableWatts = 0.0;
            this.lastSuppliedWatts = 0.0;
            return;
        }
        double clampedSun = Math.min(1.0, sunFactor);
        double shapedSun = Math.pow(clampedSun, spec.lowAngleCurveExponent());
        double weather = thundering ? spec.thunderFactor() : (raining ? spec.rainFactor() : 1.0);
        double altBonus = 1.0 + Math.max(0.0, Math.min(SolarTierSpec.MAX_ALTITUDE_BONUS,
                (altitudeY - SolarTierSpec.BASE_ALTITUDE_Y) * SolarTierSpec.ALTITUDE_BONUS_PER_BLOCK));
        this.effectiveFactor = shapedSun * weather * altBonus;
        this.availableWatts = Math.min(spec.peakWatts() * (1.0 + SolarTierSpec.MAX_ALTITUDE_BONUS),
                spec.peakWatts() * this.effectiveFactor);
    }

    public SourcePriority priority() {
        return SourcePriority.BASE_GENERATION;
    }

    public boolean canOperate() {
        return feedEnabled && !lotoLocked && lockoutReason == null;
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

    public boolean isEnergized() {
        return canOperate() && spec.voltageTier().nominalVolts() >= 20_000
                && (availableWatts > 0.0 || lastSuppliedWatts > 0.0 || liveBusVolts >= 20_000.0);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!feedEnabled) {
            return PowerVisualState.OFF;
        }
        if (lastSuppliedWatts > 0.0 || availableWatts > 0.0) {
            return PowerVisualState.ONLINE;
        }
        return PowerVisualState.IDLE;
    }
}
