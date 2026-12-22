package de.mts.syscore.power.core.transformer;

/** Five-position on-load tap changer for secondary voltage trim (-5% .. +5%). */
public enum TapSetting {
    MINUS_5(-5.0, 0.95, "-5%"),
    MINUS_2_5(-2.5, 0.975, "-2.5%"),
    NOMINAL(0.0, 1.00, "0%"),
    PLUS_2_5(2.5, 1.025, "+2.5%"),
    PLUS_5(5.0, 1.05, "+5%");

    private final double percentOffset;
    private final double voltageMultiplier;
    private final String shortLabel;

    TapSetting(double percentOffset, double voltageMultiplier, String shortLabel) {
        this.percentOffset = percentOffset;
        this.voltageMultiplier = voltageMultiplier;
        this.shortLabel = shortLabel;
    }

    public double percentOffset() {
        return percentOffset;
    }

    public double voltageMultiplier() {
        return voltageMultiplier;
    }

    public String shortLabel() {
        return shortLabel;
    }

    public double adjustedVolts(double baseVolts) {
        return baseVolts * voltageMultiplier;
    }
}
