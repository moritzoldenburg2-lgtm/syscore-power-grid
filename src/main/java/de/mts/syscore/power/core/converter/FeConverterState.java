package de.mts.syscore.power.core.converter;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java state machine and bidirectional Watt <-> FE/t conversion model.
 */
public final class FeConverterState {

    public static final double AMBIENT_TEMP_C = 25.0;
    public static final double WARN_TEMP_C = 80.0;
    public static final double QUENCH_TEMP_C = 85.0;
    public static final double CRITICAL_RUNAWAY_TEMP_C = 125.0;

    /** Result of a single conversion step. */
    public record ConversionResult(double gridWatts, long feTransferred, double lossWatts) {
        public static final ConversionResult ZERO = new ConversionResult(0.0, 0L, 0.0);
    }

    private final IPowerTier tier;
    private final FeConverterSpec spec;
    private ConverterDirection direction = ConverterDirection.STANDBY;
    private boolean formed;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private LockoutReason lockoutReason;
    private VoltageTier gridVoltage;
    private long feBuffer;
    private final long feCapacity;
    private long maxWattsLimit;
    private double tempC = AMBIENT_TEMP_C;
    private int heatsinkCount;
    private int sf6AmountMb;
    private double lastWatts;
    private long lastFePerTick;

    public FeConverterState(IPowerTier tier) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.spec = FeConverterSpec.of(tier);
        this.feCapacity = spec.feCapacity();
        this.maxWattsLimit = tier.nominalWatts();
    }

    public IPowerTier tier() {
        return tier;
    }

    public int tierLevel() {
        return tier.tierLevel();
    }

    public FeConverterSpec spec() {
        return spec;
    }

    public ConverterDirection direction() {
        return direction;
    }

    public void setDirection(ConverterDirection direction) {
        this.direction = Objects.requireNonNull(direction, "direction");
        if (direction == ConverterDirection.STANDBY) {
            clearLiveMetrics();
        }
    }

    public boolean isFormed() {
        return formed;
    }

    public void setFormed(boolean formed) {
        this.formed = formed;
        if (!formed) {
            clearLiveMetrics();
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
            clearLiveMetrics();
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
        clearLiveMetrics();
    }

    public boolean resetLockout() {
        if (lotoLocked) {
            return false;
        }
        this.lockoutReason = null;
        return true;
    }

    public VoltageTier gridVoltage() {
        return gridVoltage;
    }

    public void setGridVoltage(VoltageTier gridVoltage) {
        this.gridVoltage = gridVoltage;
    }

    public long feBuffer() {
        return feBuffer;
    }

    public long feCapacity() {
        return feCapacity;
    }

    public void setFeBuffer(long amount) {
        this.feBuffer = Math.max(0L, Math.min(feCapacity, amount));
    }

    public long insertFe(long amount) {
        if (amount <= 0L) {
            return 0L;
        }
        long accepted = Math.min(amount, feCapacity - feBuffer);
        feBuffer += accepted;
        return accepted;
    }

    public long extractFe(long amount) {
        if (amount <= 0L) {
            return 0L;
        }
        long extracted = Math.min(amount, feBuffer);
        feBuffer -= extracted;
        return extracted;
    }

    public long maxWattsLimit() {
        return maxWattsLimit;
    }

    public void setMaxWattsLimit(long maxWattsLimit) {
        if (maxWattsLimit <= 0L) {
            throw new IllegalArgumentException("maxWattsLimit must be > 0");
        }
        this.maxWattsLimit = maxWattsLimit;
    }

    public double tempC() {
        return tempC;
    }

    public void setTempC(double tempC) {
        this.tempC = Math.max(AMBIENT_TEMP_C, tempC);
    }

    public int heatsinkCount() {
        return heatsinkCount;
    }

    public void setHeatsinkCount(int heatsinkCount) {
        this.heatsinkCount = Math.max(0, heatsinkCount);
    }

    public int sf6AmountMb() {
        return sf6AmountMb;
    }

    public void setSf6AmountMb(int sf6AmountMb) {
        this.sf6AmountMb = Math.max(0, Math.min(spec.sf6CapacityMb(), sf6AmountMb));
    }

    public int fillSf6(int amountMb) {
        if (amountMb <= 0 || spec.sf6CapacityMb() <= 0) {
            return 0;
        }
        int accepted = Math.min(amountMb, spec.sf6CapacityMb() - sf6AmountMb);
        sf6AmountMb += accepted;
        return accepted;
    }

    public int drainSf6(int amountMb) {
        if (amountMb <= 0 || sf6AmountMb <= 0) {
            return 0;
        }
        int drained = Math.min(amountMb, sf6AmountMb);
        sf6AmountMb -= drained;
        return drained;
    }

    public double lastWatts() {
        return lastWatts;
    }

    public long lastFePerTick() {
        return lastFePerTick;
    }

    public void clearLiveMetrics() {
        this.lastWatts = 0.0;
        this.lastFePerTick = 0L;
    }

    public boolean canOperate() {
        return formed
                && !lotoLocked
                && lockoutReason == null
                && direction != ConverterDirection.STANDBY
                && spec.isGridVoltageAllowed(gridVoltage)
                && sf6AmountMb >= spec.requiredSf6Mb();
    }

    /** Maximum grid output watts this converter can supply right now without mutating state. */
    public double availableGridOutputWatts() {
        if (!canOperate() || direction != ConverterDirection.FE_TO_GRID || feBuffer <= 0L) {
            return 0.0;
        }
        double cap = Math.min((double) tier.nominalWatts(), (double) maxWattsLimit);
        double fromBuffer = feBuffer * FeConverterSpec.WATTS_PER_FE_PER_TICK * spec.efficiency();
        return Math.min(cap, fromBuffer);
    }

    /** Maximum grid input watts this converter can accept right now without mutating state. */
    public double demandedGridInputWatts() {
        if (!canOperate() || direction != ConverterDirection.GRID_TO_FE) {
            return 0.0;
        }
        long headroom = feCapacity - feBuffer;
        if (headroom <= 0L) {
            return 0.0;
        }
        double cap = Math.min((double) tier.nominalWatts(), (double) maxWattsLimit);
        double maxFeWatts = (headroom * FeConverterSpec.WATTS_PER_FE_PER_TICK) / spec.efficiency();
        return Math.min(cap, maxFeWatts);
    }

    /** Mirrors {@link #convertGridToFe(double)} rounding without mutating buffer or live metrics. */
    public double quantizeAcceptedGridWatts(double availableGridWatts) {
        if (!canOperate() || direction != ConverterDirection.GRID_TO_FE
                || availableGridWatts <= 0.0 || !Double.isFinite(availableGridWatts)) {
            return 0.0;
        }
        long headroom = feCapacity - feBuffer;
        if (headroom <= 0L) {
            return 0.0;
        }
        double effectiveCap = Math.min((double) tier.nominalWatts(), (double) maxWattsLimit);
        double maxFeWatts = (headroom * FeConverterSpec.WATTS_PER_FE_PER_TICK) / spec.efficiency();
        double gridIn = Math.min(availableGridWatts, Math.min(effectiveCap, maxFeWatts));
        long feOut = Math.min(headroom, (long) Math.floor((gridIn * spec.efficiency()) / FeConverterSpec.WATTS_PER_FE_PER_TICK));
        return feOut <= 0L ? 0.0 : (feOut * FeConverterSpec.WATTS_PER_FE_PER_TICK) / spec.efficiency();
    }

    /** Converts grid watts into buffered FE (GRID_TO_FE mode). */
    public ConversionResult convertGridToFe(double availableGridWatts) {
        if (!canOperate() || direction != ConverterDirection.GRID_TO_FE
                || availableGridWatts <= 0.0 || !Double.isFinite(availableGridWatts)) {
            clearLiveMetrics();
            return ConversionResult.ZERO;
        }
        long headroom = feCapacity - feBuffer;
        if (headroom <= 0L) {
            clearLiveMetrics();
            return ConversionResult.ZERO;
        }
        double effectiveCap = Math.min((double) tier.nominalWatts(), (double) maxWattsLimit);
        double maxFeWatts = (headroom * FeConverterSpec.WATTS_PER_FE_PER_TICK) / spec.efficiency();
        double gridIn = Math.min(availableGridWatts, Math.min(effectiveCap, maxFeWatts));
        long feOut = Math.min(headroom, (long) Math.floor((gridIn * spec.efficiency()) / FeConverterSpec.WATTS_PER_FE_PER_TICK));
        if (feOut <= 0L) {
            clearLiveMetrics();
            return ConversionResult.ZERO;
        }
        double actualGridIn = (feOut * FeConverterSpec.WATTS_PER_FE_PER_TICK) / spec.efficiency();
        double lossWatts = actualGridIn - (feOut * FeConverterSpec.WATTS_PER_FE_PER_TICK);
        feBuffer = Math.min(feCapacity, feBuffer + feOut);
        lastWatts = actualGridIn;
        lastFePerTick = feOut;
        return new ConversionResult(actualGridIn, feOut, lossWatts);
    }

    /** Converts buffered FE into grid output watts (FE_TO_GRID mode). */
    public ConversionResult convertFeToGrid(double requestedGridOutputWatts) {
        if (!canOperate() || direction != ConverterDirection.FE_TO_GRID
                || requestedGridOutputWatts <= 0.0 || !Double.isFinite(requestedGridOutputWatts)
                || feBuffer <= 0L) {
            clearLiveMetrics();
            return ConversionResult.ZERO;
        }
        double desiredCap = Math.min(requestedGridOutputWatts,
                Math.min((double) tier.nominalWatts(), (double) maxWattsLimit));
        double idealInputWatts = desiredCap / spec.efficiency();
        long feNeeded = (long) Math.ceil(idealInputWatts / FeConverterSpec.WATTS_PER_FE_PER_TICK);
        long feUsed = Math.min(feBuffer, Math.max(1L, feNeeded));
        double feInputWatts = feUsed * FeConverterSpec.WATTS_PER_FE_PER_TICK;
        double gridOut = Math.min(desiredCap, feInputWatts * spec.efficiency());
        double lossWatts = Math.max(0.0, feInputWatts - gridOut);

        feBuffer = Math.max(0L, feBuffer - feUsed);
        lastWatts = gridOut;
        lastFePerTick = feUsed;
        return new ConversionResult(gridOut, feUsed, lossWatts);
    }

    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null) {
            return PowerVisualState.LOCKOUT;
        }
        if (!formed || direction == ConverterDirection.STANDBY || !canOperate()) {
            return PowerVisualState.OFF;
        }
        if (lastWatts > maxWattsLimit || tempC >= WARN_TEMP_C) {
            return PowerVisualState.OVERLOAD;
        }
        if (lastWatts > 0.0) {
            return PowerVisualState.ONLINE;
        }
        return PowerVisualState.IDLE;
    }
}
