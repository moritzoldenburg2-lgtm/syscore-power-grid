package de.mts.syscore.power.core.cabinet;

/**
 * Under-frequency load shedding priority of an HV breaker clamp.
 *
 * <p>Shed order on falling grid frequency: {@link #P4} first (least critical),
 * then {@link #P3}, {@link #P2} and finally {@link #P1} (most critical).
 */
public enum UflsPriority {

    /** Not part of load shedding. */
    NONE(0, Double.NaN),

    /** Shed below 48.0 Hz. */
    P1(1, 48.0),

    /** Shed below 48.5 Hz. */
    P2(2, 48.5),

    /** Shed below 49.0 Hz. */
    P3(3, 49.0),

    /** Shed below 49.5 Hz. */
    P4(4, 49.5);

    private final int severity;
    private final double shedThresholdHz;

    UflsPriority(int severity, double shedThresholdHz) {
        this.severity = severity;
        this.shedThresholdHz = shedThresholdHz;
    }

    /** 0 for {@link #NONE}, otherwise 1..4 (higher = shed earlier). */
    public int severity() {
        return severity;
    }

    /** Frequency below which this priority is shed; {@link Double#NaN} for {@link #NONE}. */
    public double shedThresholdHz() {
        return shedThresholdHz;
    }

    /** True when this priority must be shed at the given grid frequency. */
    public boolean shouldShedAt(double frequencyHz) {
        return severity > 0 && frequencyHz < shedThresholdHz;
    }
}