package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.platform.network.FeConverterSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Client-side snapshot holder for the active {@link FeConverterScreen}. */
public record FeConverterClientData(
        BlockPos pos,
        int tierLevel,
        boolean formed,
        boolean lotoLocked,
        ConverterDirection direction,
        PowerVisualState visualState,
        @Nullable VoltageTier gridVoltage,
        long ratedWatts,
        long maxWattsLimit,
        double currentWatts,
        long currentFePerTick,
        long feBuffer,
        long feCapacity,
        double efficiency,
        double tempC,
        int sf6AmountMb,
        int sf6CapacityMb,
        int requiredSf6Mb,
        LockoutReason lockoutReason
) {
    public static final int MAX_CACHED_POSITIONS = 64;

    private static final FeConverterClientData DEFAULT = new FeConverterClientData(
            BlockPos.ZERO, 1, false, false,
            ConverterDirection.STANDBY, PowerVisualState.OFF,
            null, 15_000L, 15_000L, 0.0, 0L, 0L, 60_000L, 0.93, 25.0,
            0, 0, 0, LockoutReason.NONE);

    private static final java.util.Map<BlockPos, FeConverterClientData> BY_POS =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<BlockPos, FeConverterClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    private static volatile FeConverterClientData current = DEFAULT;

    public static FeConverterClientData get() {
        return current;
    }

    /** Returns the isolated snapshot for {@code pos}, or {@link #DEFAULT} if unknown. */
    public static FeConverterClientData get(@Nullable BlockPos pos) {
        if (pos == null) {
            return current;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    public static void set(FeConverterClientData data) {
        if (data != null) {
            current = data;
            if (data.pos() != null) {
                synchronized (BY_POS) {
                    BY_POS.put(data.pos().immutable(), data);
                }
            }
        }
    }

    /** Clears all cached snapshots (disconnect / world change / test reset). */
    public static void clearCache() {
        synchronized (BY_POS) {
            BY_POS.clear();
        }
        current = DEFAULT;
    }

    public static FeConverterClientData fromPayload(FeConverterSyncPayload p) {
        ConverterDirection[] dirs = ConverterDirection.values();
        ConverterDirection dir = p.directionOrdinal() >= 0 && p.directionOrdinal() < dirs.length
                ? dirs[p.directionOrdinal()] : ConverterDirection.STANDBY;
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualOrdinal() >= 0 && p.visualOrdinal() < visuals.length
                ? visuals[p.visualOrdinal()] : PowerVisualState.OFF;
        return new FeConverterClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                Math.max(1, p.tierLevel()),
                p.formed(),
                p.lotoLocked(),
                dir,
                visual,
                VoltageTier.fromCode(p.gridVoltageCode()),
                p.ratedWatts(),
                p.maxWattsLimit(),
                p.currentWatts(),
                p.currentFePerTick(),
                p.feBuffer(),
                p.feCapacity(),
                p.efficiency(),
                p.tempC(),
                p.sf6AmountMb(),
                p.sf6CapacityMb(),
                p.requiredSf6Mb(),
                p.lockoutReason());
    }
}
