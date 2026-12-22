package de.mts.syscore.power.core.converter;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;

import java.util.Objects;

/**
 * Immutable technical specification of a bidirectional multiblock FE converter station.
 *
 * <p>Conversion bridge constant: {@code 1 FE/t = 25.0 W}.
 */
public record FeConverterSpec(
        IPowerTier tier,
        double efficiency,
        long feCapacity,
        int requiredSf6Mb,
        int sf6CapacityMb,
        int minHeatsinks,
        int maxAllowedVolts
) {
    /** Deterministic SysCore Power <-> Forge Energy conversion bridge (1 FE/t = 25 W). */
    public static final double WATTS_PER_FE_PER_TICK = 25.0;

    public FeConverterSpec {
        Objects.requireNonNull(tier, "tier");
        if (efficiency <= 0.0 || efficiency > 1.0) {
            throw new IllegalArgumentException("efficiency must be in (0, 1], got " + efficiency);
        }
        if (feCapacity <= 0L) {
            throw new IllegalArgumentException("feCapacity must be > 0");
        }
        if (requiredSf6Mb < 0 || sf6CapacityMb < requiredSf6Mb) {
            throw new IllegalArgumentException("invalid SF6 bounds: " + requiredSf6Mb + "/" + sf6CapacityMb);
        }
        if (minHeatsinks < 0) {
            throw new IllegalArgumentException("minHeatsinks must be >= 0");
        }
        if (maxAllowedVolts <= 0) {
            throw new IllegalArgumentException("maxAllowedVolts must be > 0");
        }
    }

    public boolean requiresSf6() {
        return requiredSf6Mb > 0;
    }

    public boolean isGridVoltageAllowed(VoltageTier voltage) {
        return voltage != null && !voltage.isExotic() && voltage.nominalVolts() <= maxAllowedVolts;
    }

    public static double wattsToIdealFe(double watts) {
        if (watts <= 0.0 || !Double.isFinite(watts)) {
            return 0.0;
        }
        return watts / WATTS_PER_FE_PER_TICK;
    }

    public static double feToIdealWatts(long fePerTick) {
        if (fePerTick <= 0L) {
            return 0.0;
        }
        return fePerTick * WATTS_PER_FE_PER_TICK;
    }

    public static FeConverterSpec of(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        return switch (tier.tierLevel()) {
            case 1 -> new FeConverterSpec(tier, 0.930, 60_000L, 0, 0, 2, 230);
            case 2 -> new FeConverterSpec(tier, 0.942, 400_000L, 0, 0, 2, 600);
            case 3 -> new FeConverterSpec(tier, 0.954, 2_000_000L, 0, 0, 2, 1_000);
            case 4 -> new FeConverterSpec(tier, 0.965, 10_000_000L, 0, 0, 2, 20_000);
            case 5 -> new FeConverterSpec(tier, 0.974, 48_000_000L, 0, 0, 2, 20_000);
            case 6 -> new FeConverterSpec(tier, 0.982, 240_000_000L, 0, 0, 2, 110_000);
            case 7 -> new FeConverterSpec(tier, 0.988, 1_000_000_000L, 4_000, 16_000, 2, 380_000);
            case 8 -> new FeConverterSpec(tier, 0.992, 4_000_000_000L, 8_000, 32_000, 2, 380_000);
            default -> new FeConverterSpec(tier, 0.992, 4_000_000_000L,
                    8_000, 32_000, 2, tier.defaultVoltage().nominalVolts());
        };
    }
}
