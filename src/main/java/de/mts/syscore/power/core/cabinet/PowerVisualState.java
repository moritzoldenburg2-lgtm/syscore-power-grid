package de.mts.syscore.power.core.cabinet;

/** Visual power state of a switchboard cabinet (drives the BlockState LED/indicator). */
public enum PowerVisualState {

    /** De-energised. */
    OFF,

    /** Energised but no load. */
    IDLE,

    /** Energised with normal load. */
    ONLINE,

    /** Load above the trip limit. */
    OVERLOAD,

    /** Locked out by protection or LOTO. */
    LOCKOUT
}