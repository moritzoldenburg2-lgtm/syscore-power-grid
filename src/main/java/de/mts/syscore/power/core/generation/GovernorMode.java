package de.mts.syscore.power.core.generation;

/** Governor regulation mode for rotating generators and turbines. */
public enum GovernorMode {
    DROOP,
    ISOCHRONOUS;

    /** True when multiple units of this mode share active load proportionally. */
    public boolean supportsDroopSharing() {
        return this == DROOP;
    }

    public static GovernorMode fromOrdinalSafe(int ordinal) {
        GovernorMode[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : DROOP;
    }
}
