package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;

import java.util.Objects;

/** Immutable physical specification for small vertical and large multiblock wind turbines. */
public record WindTurbineSpec(
        WindTurbineFamily family,
        IPowerTier tier,
        VoltageTier gridVoltage,
        long nominalWatts,
        double inertia,
        double nominalRpm,
        double maxSafeRpm
) {

    public static final double STORM_OVERBOOST_CAP = 1.35;
    public static final double RAIN_WIND_MULTIPLIER = 1.30;
    public static final double THUNDER_WIND_MULTIPLIER = 1.65;
    public static final double MIN_ALTITUDE_FACTOR = 0.35;
    public static final double MAX_ALTITUDE_FACTOR = 1.25;

    public WindTurbineSpec {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(gridVoltage, "gridVoltage");
        if (nominalWatts <= 0L) {
            throw new IllegalArgumentException("nominalWatts must be > 0");
        }
        if (nominalRpm <= 0.0 || maxSafeRpm < nominalRpm) {
            throw new IllegalArgumentException("Invalid RPM range");
        }
    }

    public static WindTurbineSpec smallVertical() {
        return new WindTurbineSpec(
                WindTurbineFamily.SMALL_VERTICAL_1X3X1,
                PowerTiers.PT1,
                VoltageTier.AC_230V,
                6_000L,
                0.0,
                90.0,
                90.0 * 1.35);
    }

    public static WindTurbineSpec largeMultiblock(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        return switch (tier.tierLevel()) {
            case 3 -> new WindTurbineSpec(
                    WindTurbineFamily.LARGE_MULTIBLOCK, tier, VoltageTier.LV_1KV,
                    400_000L, 5.0, 22.0, 22.0 * 1.35);
            case 4 -> new WindTurbineSpec(
                    WindTurbineFamily.LARGE_MULTIBLOCK, tier, VoltageTier.MV_20KV,
                    1_800_000L, 9.0, 18.0, 18.0 * 1.35);
            case 5 -> new WindTurbineSpec(
                    WindTurbineFamily.LARGE_MULTIBLOCK, tier, VoltageTier.MV_20KV,
                    7_500_000L, 15.0, 14.0, 14.0 * 1.35);
            default -> throw new IllegalArgumentException(
                    "LARGE_MULTIBLOCK wind turbine supports PT3..PT5 only, got " + tier.code());
        };
    }

    /** Altitude scaling from Y=30 (0.35x) through Y=60 (0.70x) to Y=200 (1.25x). */
    public static double altitudeFactor(int hubAltitudeY) {
        if (hubAltitudeY <= 60) {
            double t = Math.max(0.0, (hubAltitudeY - 30.0) / 30.0);
            return MIN_ALTITUDE_FACTOR + (0.70 - MIN_ALTITUDE_FACTOR) * t;
        }
        double t = Math.min(1.0, (hubAltitudeY - 60.0) / 140.0);
        return 0.70 + (MAX_ALTITUDE_FACTOR - 0.70) * t;
    }
}
