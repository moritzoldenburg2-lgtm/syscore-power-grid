package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.storage.StorageFamily;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.core.storage.StorageSpec;
import de.mts.syscore.power.platform.network.EnergyStorageSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded LRU client-side snapshot holder for {@link EnergyStorageScreen}. */
public record EnergyStorageClientData(
        BlockPos pos,
        StorageFamily family,
        int tierLevel,
        @Nullable VoltageTier voltageTier,
        boolean formed,
        boolean lotoLocked,
        boolean localClampCoupled,
        StorageMode mode,
        PowerVisualState visualState,
        int socLevel,
        long storedWt,
        long capacityWt,
        long maxChargeWatts,
        long maxDischargeWatts,
        double chargeWatts,
        double dischargeWatts,
        double roundTripEfficiency,
        double tempC,
        int mediumAmountMb,
        int mediumCapacityMb,
        int minRequiredMediumMb,
        String mediumFluidId,
        long remainingTicks,
        LockoutReason lockoutReason
) {
    public static final int MAX_CACHED_POSITIONS = 64;

    private static final EnergyStorageClientData DEFAULT = new EnergyStorageClientData(
            BlockPos.ZERO, StorageFamily.ONLINE_UPS_230V, 1, VoltageTier.AC_230V,
            true, false, true, StorageMode.AUTO_BUFFER, PowerVisualState.OFF,
            0, 0L, 500L * StorageSpec.WATT_TICKS_PER_WH, 15_000L, 15_000L,
            0.0, 0.0, 0.94, 25.0, 0, 0, 0, "", 0L, LockoutReason.NONE);

    private static final Map<BlockPos, EnergyStorageClientData> BY_POS =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<BlockPos, EnergyStorageClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    private static volatile EnergyStorageClientData current = DEFAULT;

    public static EnergyStorageClientData get() {
        return current;
    }

    public static EnergyStorageClientData get(@Nullable BlockPos pos) {
        if (pos == null) {
            return current;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    public static void set(EnergyStorageClientData data) {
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

    public double socFraction() {
        return capacityWt > 0L ? Math.min(1.0, Math.max(0.0, (double) storedWt / capacityWt)) : 0.0;
    }

    public static EnergyStorageClientData fromPayload(EnergyStorageSyncPayload p) {
        StorageFamily[] families = StorageFamily.values();
        StorageFamily fam = p.familyOrdinal() >= 0 && p.familyOrdinal() < families.length
                ? families[p.familyOrdinal()] : StorageFamily.ONLINE_UPS_230V;
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualOrdinal() >= 0 && p.visualOrdinal() < visuals.length
                ? visuals[p.visualOrdinal()] : PowerVisualState.OFF;
        return new EnergyStorageClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                fam,
                Math.max(1, p.tierLevel()),
                VoltageTier.fromCode(p.voltageCode()),
                p.formed(),
                p.lotoLocked(),
                p.localClampCoupled(),
                StorageMode.fromOrdinalSafe(p.modeOrdinal()),
                visual,
                Math.max(0, Math.min(4, p.socLevel())),
                Math.max(0L, p.storedWt()),
                Math.max(1L, p.capacityWt()),
                p.maxChargeWatts(),
                p.maxDischargeWatts(),
                p.chargeWatts(),
                p.dischargeWatts(),
                p.roundTripEfficiency(),
                p.tempC(),
                p.mediumAmountMb(),
                p.mediumCapacityMb(),
                p.minRequiredMediumMb(),
                p.mediumFluidId() == null ? "" : p.mediumFluidId(),
                Math.max(0L, p.remainingTicks()),
                p.lockoutReason());
    }
}
