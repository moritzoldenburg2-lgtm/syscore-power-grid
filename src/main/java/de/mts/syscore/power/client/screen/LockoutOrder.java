package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;

import java.util.List;

/**
 * Stable ordinal order of the core lockout reasons shared by the server-side
 * snapshot encoder ({@code SwitchboardBlockEntity#buildSyncPayload}) and the
 * client-side snapshot decoder ({@code SwitchboardClientData#fromSnapshot}).
 */
public final class LockoutOrder {

    /** Core lockout reasons in wire order. */
    public static final List<LockoutReason> ORDER = List.of(
            LockoutReason.NONE,
            LockoutReason.OVERCURRENT,
            LockoutReason.VOLTAGE_MISMATCH,
            LockoutReason.SYNC_MISMATCH,
            LockoutReason.FREQ_OUT_OF_RANGE,
            LockoutReason.PHASE_IMBALANCE,
            LockoutReason.CABLE_SPLIT_ERROR,
            LockoutReason.BANDWIDTH_OVERLOAD,
            LockoutReason.SWITCH_OVERLOAD,
            LockoutReason.THERMAL_OVERLOAD,
            LockoutReason.HIGH_LATENCY,
            LockoutReason.MANUAL_TRIP);

    private LockoutOrder() {
    }
}