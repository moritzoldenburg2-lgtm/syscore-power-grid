package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.platform.network.TransformerSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Client-side snapshot holder for the active {@link TransformerScreen}. */
public record TransformerClientData(
        BlockPos pos,
        int tierLevel,
        boolean formed,
        boolean lotoLocked,
        TransformerMode mode,
        TapSetting tap,
        PowerVisualState visualState,
        @Nullable VoltageTier primaryVoltage,
        @Nullable VoltageTier secondaryVoltage,
        long ratedWatts,
        long wattTripLimit,
        double inputWatts,
        double outputWatts,
        double lossWatts,
        double efficiency,
        double coreTempC,
        int fluidAmountMb,
        int fluidCapacityMb,
        int requiredFluidMb,
        String coolingFluidId,
        LockoutReason lockoutReason
) {
    public static final int MAX_CACHED_POSITIONS = 64;

    private static final TransformerClientData DEFAULT = new TransformerClientData(
            BlockPos.ZERO, 1, false, false,
            TransformerMode.AUTO_BIDIRECTIONAL, TapSetting.NOMINAL, PowerVisualState.OFF,
            null, null, 15_000L, 15_000L, 0.0, 0.0, 0.0, 0.94, 25.0,
            0, 0, 0, "", LockoutReason.NONE);

    private static final java.util.Map<BlockPos, TransformerClientData> BY_POS =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<BlockPos, TransformerClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    private static volatile TransformerClientData current = DEFAULT;

    public static TransformerClientData get() {
        return current;
    }

    /** Returns the isolated snapshot for {@code pos}, or {@link #DEFAULT} if unknown. */
    public static TransformerClientData get(@Nullable BlockPos pos) {
        if (pos == null) {
            return current;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    public static void set(TransformerClientData data) {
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

    public static TransformerClientData fromPayload(TransformerSyncPayload p) {
        TransformerMode[] modes = TransformerMode.values();
        TransformerMode mode = p.modeOrdinal() >= 0 && p.modeOrdinal() < modes.length
                ? modes[p.modeOrdinal()] : TransformerMode.AUTO_BIDIRECTIONAL;
        TapSetting[] taps = TapSetting.values();
        TapSetting tap = p.tapOrdinal() >= 0 && p.tapOrdinal() < taps.length
                ? taps[p.tapOrdinal()] : TapSetting.NOMINAL;
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualOrdinal() >= 0 && p.visualOrdinal() < visuals.length
                ? visuals[p.visualOrdinal()] : PowerVisualState.OFF;
        return new TransformerClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                Math.max(1, p.tierLevel()),
                p.formed(),
                p.lotoLocked(),
                mode,
                tap,
                visual,
                VoltageTier.fromCode(p.primaryVoltageCode()),
                VoltageTier.fromCode(p.secondaryVoltageCode()),
                p.ratedWatts(),
                p.wattTripLimit(),
                p.inputWatts(),
                p.outputWatts(),
                p.lossWatts(),
                p.efficiency(),
                p.coreTempC(),
                p.fluidAmountMb(),
                p.fluidCapacityMb(),
                p.requiredFluidMb(),
                p.coolingFluidId() == null ? "" : p.coolingFluidId(),
                p.lockoutReason());
    }
}
