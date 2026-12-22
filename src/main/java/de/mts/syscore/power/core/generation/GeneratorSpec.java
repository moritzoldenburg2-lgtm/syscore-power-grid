package de.mts.syscore.power.core.generation;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;

import java.util.Objects;

/** Immutable physical specification of a rotating generator or synchronous condenser. */
public record GeneratorSpec(
        GeneratorFamily family,
        IPowerTier tier,
        VoltageTier gridVoltage,
        long ratedWatts,
        double inertia,
        int fuelCapacityMb,
        double idleFuelMbPerTick,
        double fuelMbPerWattTick,
        double spinUpHzPerTick,
        double coastDownHzPerTick,
        double autoSyncTrimStepHz,
        boolean blackstartCapable
) {

    public static final double NOMINAL_HZ = 50.0;
    public static final double SYNC_WINDOW_HZ = 0.15;
    public static final double BLACKOUT_THRESHOLD_HZ = 47.50;
    public static final double OVERSPEED_THRESHOLD_HZ = 52.50;
    public static final double MAX_TRIM_HZ = 0.50;
    public static final double CONDENSER_PARASITIC_LOAD_FRACTION = 0.02;
    public static final double OVERLOAD_TRIP_MULTIPLIER = 1.15;

    public GeneratorSpec {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(gridVoltage, "gridVoltage");
        if (ratedWatts < 0) {
            throw new IllegalArgumentException("ratedWatts must be >= 0");
        }
        if (inertia <= 0.0) {
            throw new IllegalArgumentException("inertia must be > 0");
        }
        if (fuelCapacityMb < 0) {
            throw new IllegalArgumentException("fuelCapacityMb must be >= 0");
        }
    }

    /** Watts drawn continuously as parasitic self-consumption by a coupled synchronous condenser. */
    public double condenserParasiticWatts() {
        if (family != GeneratorFamily.SYNCHRONOUS_CONDENSER) {
            return 0.0;
        }
        return tier.nominalWatts() * CONDENSER_PARASITIC_LOAD_FRACTION;
    }

    public double overloadTripWatts() {
        return ratedWatts * OVERLOAD_TRIP_MULTIPLIER;
    }

    public boolean requiresFuel() {
        return family != GeneratorFamily.SYNCHRONOUS_CONDENSER;
    }

    public static GeneratorSpec of(GeneratorFamily family, IPowerTier tier) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tier, "tier");
        int level = tier.tierLevel();
        return switch (family) {
            case DIESEL_GENSET -> {
                if (level != 1 && level != 2) {
                    throw new IllegalArgumentException("DIESEL_GENSET only supports PT1..PT2, got " + tier.code());
                }
                int cap = level == 1 ? 8_000 : 16_000;
                double inertia = level == 1 ? 2.5 : 4.5;
                long rated = tier.nominalWatts();
                // ~1 mB per 300k Wt (full PT1 genset uses ~0.05 mB/tick at nominal, ~1 mB/sec)
                double fuelPerWt = level == 1 ? 1.0 / 300_000.0 : 1.0 / 1_000_000.0;
                yield new GeneratorSpec(
                        family, tier, tier.defaultVoltage(), rated, inertia,
                        cap, 0.005 * level, fuelPerWt,
                        1.25, 0.45, 0.25, true);
            }
            case SYNC_TURBINE -> {
                if (level < 3 || level > 6) {
                    throw new IllegalArgumentException("SYNC_TURBINE only supports PT3..PT6, got " + tier.code());
                }
                int cap = 16_000 * (level - 2);
                double inertia = switch (level) {
                    case 3 -> 8.0;
                    case 4 -> 14.0;
                    case 5 -> 24.0;
                    default -> 40.0;
                };
                double fuelPerWt = switch (level) {
                    case 3 -> 1.0 / 5_000_000.0;
                    case 4 -> 1.0 / 20_000_000.0;
                    case 5 -> 1.0 / 80_000_000.0;
                    default -> 1.0 / 350_000_000.0;
                };
                yield new GeneratorSpec(
                        family, tier, tier.defaultVoltage(), tier.nominalWatts(), inertia,
                        cap, 0.01 * (level - 2), fuelPerWt,
                        0.40, 0.15, 0.08, false);
            }
            case SYNCHRONOUS_CONDENSER -> {
                if (level != 4) {
                    throw new IllegalArgumentException("SYNCHRONOUS_CONDENSER only supports PT4, got " + tier.code());
                }
                yield new GeneratorSpec(
                        family, tier, tier.defaultVoltage(), 0L, 45.0,
                        0, 0.0, 0.0,
                        0.30, 0.10, 0.08, false);
            }
        };
    }
}
