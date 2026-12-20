package de.mts.syscore.power.core.cabinet;

/** Mechanical position of a bay breaker. */
public enum BreakerPosition {

    /** Contacts open, no conduction. */
    OPEN,

    /** Contacts closed, bay conducting. */
    CLOSED,

    /** Protection tripped; requires an explicit reset before closing again. */
    TRIPPED
}