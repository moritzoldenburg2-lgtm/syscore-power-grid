package de.mts.syscore.power.core.storage;

import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;

import java.util.Objects;

/** Immutable physical specification of an energy storage unit. */
public record StorageSpec(
        StorageFamily family,
        IPowerTier tier,
        VoltageTier gridVoltage,
        StorageMediumRequirement medium,
        int mediumCapacityMb,
        int minRequiredMediumMb,
        SourcePriority dischargePriority,
        long capacityWt,
        long maxChargeWatts,
        long maxDischargeWatts,
        double roundTripEfficiency,
        double syntheticInertia,
        double thermalRunawayTempC,
        double quenchTempC
) {

    /** 1 Wh = 3600 s * 20 ticks/s = 72,000 Watt-ticks. */
    public static final long WATT_TICKS_PER_WH = 72_000L;

    /**
     * Maximum source priority rank permitted when charging a storage sink.
     * Strictly below {@link SourcePriority#BESS_PEAK_SHAVING} (3), {@link SourcePriority#FE_INFEED} (4),
     * and {@link SourcePriority#UPS_BACKUP} (5), preventing storage-to-storage discharge loops.
     */
    public static final int MAX_CHARGING_SOURCE_RANK = SourcePriority.BESS_PEAK_SHAVING.rank() - 1;

    public static final double OVERLOAD_TRIP_MULTIPLIER = 1.15;

    public StorageSpec {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(gridVoltage, "gridVoltage");
        Objects.requireNonNull(medium, "medium");
        Objects.requireNonNull(dischargePriority, "dischargePriority");
        if (capacityWt <= 0) {
            throw new IllegalArgumentException("capacityWt must be > 0");
        }
        if (maxChargeWatts <= 0 || maxDischargeWatts <= 0) {
            throw new IllegalArgumentException("max charge/discharge watts must be > 0");
        }
        if (roundTripEfficiency <= 0.0 || roundTripEfficiency > 1.0) {
            throw new IllegalArgumentException("roundTripEfficiency must be in (0, 1]");
        }
    }

    /** Symmetric one-way efficiency so charge*discharge recovers exact {@link #roundTripEfficiency()}. */
    public double oneWayEfficiency() {
        return Math.sqrt(roundTripEfficiency);
    }

    public double capacityWh() {
        return (double) capacityWt / WATT_TICKS_PER_WH;
    }

    public static StorageSpec onlineUps230v() {
        return new StorageSpec(
                StorageFamily.ONLINE_UPS_230V,
                PowerTiers.PT1,
                VoltageTier.AC_230V,
                StorageMediumRequirement.SEALED_NONE,
                0, 0,
                SourcePriority.UPS_BACKUP,
                500L * WATT_TICKS_PER_WH,
                15_000L, 15_000L,
                0.94, 0.0,
                125.0, Double.POSITIVE_INFINITY);
    }

    public static StorageSpec exoticUps48v() {
        return new StorageSpec(
                StorageFamily.EXOTIC_UPS_48V,
                PowerTiers.PT1,
                VoltageTier.EXOTIC_48V,
                StorageMediumRequirement.SEALED_NONE,
                0, 0,
                SourcePriority.UPS_BACKUP,
                250L * WATT_TICKS_PER_WH,
                5_000L, 5_000L,
                0.92, 0.0,
                125.0, Double.POSITIVE_INFINITY);
    }

    public static StorageSpec cabinetBattery(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        int level = tier.tierLevel();
        if (level == 2) {
            return new StorageSpec(
                    StorageFamily.CABINET_BATTERY, tier, VoltageTier.AC_600V_3P,
                    StorageMediumRequirement.BATTERY_ACID, 4_000, 1_000,
                    SourcePriority.BESS_PEAK_SHAVING,
                    2_000L * WATT_TICKS_PER_WH,
                    tier.nominalWatts(), tier.nominalWatts(),
                    0.88, 0.0,
                    125.0, Double.POSITIVE_INFINITY);
        }
        if (level == 3) {
            return new StorageSpec(
                    StorageFamily.CABINET_BATTERY, tier, VoltageTier.LV_1KV,
                    StorageMediumRequirement.LITHIUM_ELECTROLYTE, 6_000, 1_500,
                    SourcePriority.BESS_PEAK_SHAVING,
                    10_000L * WATT_TICKS_PER_WH,
                    tier.nominalWatts(), tier.nominalWatts(),
                    0.93, 0.0,
                    125.0, Double.POSITIVE_INFINITY);
        }
        throw new IllegalArgumentException("CABINET_BATTERY only supports PT2..PT3, got " + tier.code());
    }

    public static StorageSpec bess(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        int level = tier.tierLevel();
        if (level < 4 || level > 6) {
            throw new IllegalArgumentException("BESS_MULTIBLOCK only supports PT4..PT6, got " + tier.code());
        }
        int capMb = switch (level) {
            case 4 -> 12_000;
            case 5 -> 24_000;
            default -> 48_000;
        };
        long wh = switch (level) {
            case 4 -> 100_000L;
            case 5 -> 500_000L;
            default -> 2_500_000L;
        };
        double eff = switch (level) {
            case 4 -> 0.94;
            case 5 -> 0.95;
            default -> 0.96;
        };
        return new StorageSpec(
                StorageFamily.BESS_MULTIBLOCK, tier, tier.defaultVoltage(),
                StorageMediumRequirement.LITHIUM_ELECTROLYTE, capMb, capMb / 4,
                SourcePriority.BESS_PEAK_SHAVING,
                wh * WATT_TICKS_PER_WH,
                tier.nominalWatts(), tier.nominalWatts(),
                eff, 0.0,
                125.0, Double.POSITIVE_INFINITY);
    }

    public static StorageSpec smes(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        int level = tier.tierLevel();
        if (level != 7 && level != 8) {
            throw new IllegalArgumentException("SMES_MULTIBLOCK only supports PT7..PT8, got " + tier.code());
        }
        int capMb = level == 7 ? 32_000 : 64_000;
        long wh = level == 7 ? 5_000_000L : 20_000_000L;
        double inertia = level == 7 ? 80.0 : 200.0;
        return new StorageSpec(
                StorageFamily.SMES_MULTIBLOCK, tier, tier.defaultVoltage(),
                StorageMediumRequirement.SF6_CRYO, capMb, capMb / 4,
                SourcePriority.BESS_PEAK_SHAVING,
                wh * WATT_TICKS_PER_WH,
                tier.nominalWatts(), tier.nominalWatts(),
                0.995, inertia,
                Double.POSITIVE_INFINITY, 85.0);
    }
}
