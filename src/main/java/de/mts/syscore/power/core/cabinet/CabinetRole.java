package de.mts.syscore.power.core.cabinet;

/** Functional role of a switchboard bay within a distribution row. */
public enum CabinetRole {

    /** Feeds power into the bus from a source side. */
    FEEDER,

    /** Outgoing consumer feeder. */
    OUTGOING,

    /** Couples two bus sections. */
    BUS_COUPLER
}