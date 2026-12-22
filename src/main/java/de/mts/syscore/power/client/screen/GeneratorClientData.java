package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.platform.network.GeneratorSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded LRU client-side snapshot holder for {@link GeneratorScreen}. */
public record GeneratorClientData(
        BlockPos pos,
        GeneratorFamily family,
        int tierLevel,
        @Nullable VoltageTier voltageTier,
        boolean formed,
        boolean running,
        boolean coupled,
        boolean lotoLocked,
        boolean autoSyncEnabled,
        GovernorMode governorMode,
        PowerVisualState visualState,
        long ratedWatts,
        double outputWatts,
        double rotorHz,
        double busFrequencyHz,
        double busVolts,
        double speedTrimHz,
        double inertia,
        int fuelAmountMb,
        int fuelCapacityMb,
        LockoutReason lockoutReason
) {
    public static final int MAX_CACHED_POSITIONS = 64;

    private static final GeneratorClientData DEFAULT = new GeneratorClientData(
            BlockPos.ZERO, GeneratorFamily.DIESEL_GENSET, 1, VoltageTier.AC_230V,
            true, false, false, false, true, GovernorMode.DROOP, PowerVisualState.OFF,
            15_000L, 0.0, 0.0, GeneratorSpec.NOMINAL_HZ, 0.0, 0.0, 2.5,
            0, 8_000, LockoutReason.NONE);

    private static final Map<BlockPos, GeneratorClientData> BY_POS =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<BlockPos, GeneratorClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    private static volatile GeneratorClientData current = DEFAULT;

    public static GeneratorClientData get() {
        return current;
    }

    public static GeneratorClientData get(@Nullable BlockPos pos) {
        if (pos == null) {
            return current;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    public static @Nullable GeneratorClientData getIfPresent(@Nullable BlockPos pos) {
        if (pos == null) {
            return null;
        }
        synchronized (BY_POS) {
            return BY_POS.get(pos);
        }
    }

    public static void set(GeneratorClientData data) {
        if (data != null) {
            current = data;
            if (data.pos() != null) {
                synchronized (BY_POS) {
                    BY_POS.put(data.pos().immutable(), data);
                }
            }
        }
    }

    public static void clearCache() {
        synchronized (BY_POS) {
            BY_POS.clear();
        }
        current = DEFAULT;
    }

    public static GeneratorClientData fromPayload(GeneratorSyncPayload p) {
        GeneratorFamily[] families = GeneratorFamily.values();
        GeneratorFamily fam = p.familyOrdinal() >= 0 && p.familyOrdinal() < families.length
                ? families[p.familyOrdinal()] : GeneratorFamily.DIESEL_GENSET;
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualOrdinal() >= 0 && p.visualOrdinal() < visuals.length
                ? visuals[p.visualOrdinal()] : PowerVisualState.OFF;
        return new GeneratorClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                fam,
                Math.max(1, p.tierLevel()),
                VoltageTier.fromCode(p.voltageCode()),
                p.formed(),
                p.running(),
                p.coupled(),
                p.lotoLocked(),
                p.autoSyncEnabled(),
                GovernorMode.fromOrdinalSafe(p.governorOrdinal()),
                visual,
                p.ratedWatts(),
                p.outputWatts(),
                p.rotorHz(),
                p.busFrequencyHz(),
                p.busVolts(),
                p.speedTrimHz(),
                p.inertia(),
                p.fuelAmountMb(),
                p.fuelCapacityMb(),
                p.lockoutReason());
    }
}
