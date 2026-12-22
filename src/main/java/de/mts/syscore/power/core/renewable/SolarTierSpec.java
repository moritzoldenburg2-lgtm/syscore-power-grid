package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;

/** Immutable electrical and environmental characteristics for solar panel tiers T1..T4. */
public enum SolarTierSpec {
    T1(1, PowerTiers.PT1, VoltageTier.AC_230V, 750L, 0.40, 0.16, 1.00),
    T2(2, PowerTiers.PT2, VoltageTier.AC_600V_3P, 3_000L, 0.45, 0.20, 0.90),
    T3(3, PowerTiers.PT3, VoltageTier.LV_1KV, 12_500L, 0.50, 0.24, 0.72),
    T4(4, PowerTiers.PT4, VoltageTier.MV_20KV, 50_000L, 0.55, 0.28, 0.58);

    public static final double ALTITUDE_BONUS_PER_BLOCK = 0.0012;
    public static final double MAX_ALTITUDE_BONUS = 0.15;
    public static final int BASE_ALTITUDE_Y = 64;

    private final int solarTier;
    private final IPowerTier powerTier;
    private final VoltageTier voltageTier;
    private final long peakWatts;
    private final double rainFactor;
    private final double thunderFactor;
    private final double lowAngleCurveExponent;

    SolarTierSpec(int solarTier, IPowerTier powerTier, VoltageTier voltageTier, long peakWatts,
                  double rainFactor, double thunderFactor, double lowAngleCurveExponent) {
        this.solarTier = solarTier;
        this.powerTier = powerTier;
        this.voltageTier = voltageTier;
        this.peakWatts = peakWatts;
        this.rainFactor = rainFactor;
        this.thunderFactor = thunderFactor;
        this.lowAngleCurveExponent = lowAngleCurveExponent;
    }

    public int solarTier() {
        return solarTier;
    }

    public IPowerTier powerTier() {
        return powerTier;
    }

    public VoltageTier voltageTier() {
        return voltageTier;
    }

    public long peakWatts() {
        return peakWatts;
    }

    public double rainFactor() {
        return rainFactor;
    }

    public double thunderFactor() {
        return thunderFactor;
    }

    /** Exponent &lt; 1.0 lifts morning/evening yield (MPPT / multi-junction diffuse capture). */
    public double lowAngleCurveExponent() {
        return lowAngleCurveExponent;
    }

    public static SolarTierSpec byTier(int solarTier) {
        return switch (solarTier) {
            case 1 -> T1;
            case 2 -> T2;
            case 3 -> T3;
            case 4 -> T4;
            default -> throw new IllegalArgumentException("Unknown solar tier: T" + solarTier);
        };
    }

    /**
     * Converts Minecraft's 24000-tick clock into a smooth daylight sun factor {@code [0.0, 1.0]}.
     * Tick {@code 6000} is solar noon ({@code 1.0}); ticks {@code 12500..23500} are night ({@code 0.0}).
     */
    public static double computeSunFactorFromClockTicks(long clockTicks) {
        long t = ((clockTicks % 24_000L) + 24_000L) % 24_000L;
        if (t >= 12_500L && t <= 23_500L) {
            return 0.0;
        }
        double shifted = (t > 23_500L) ? (t - 24_000L + 500.0) : (t + 500.0);
        double sinVal = Math.sin(Math.PI * shifted / 13_000.0);
        return Math.max(0.0, Math.min(1.0, sinVal));
    }
}
