package de.mts.syscore.power.core.lockout;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.key.Key;

import java.util.List;

/** Lockout reasons of the Power &amp; Grid add-on, registered on the open core {@link LockoutReason} registry. */
public final class PowerGridLockouts {

    public static final String NAMESPACE = "syscore_power";

    public static final LockoutReason BUCHHOLZ_TRIP = of("buchholz_trip");
    public static final LockoutReason THERMAL_RUNAWAY = of("thermal_runaway");
    public static final LockoutReason QUENCH = of("quench");
    public static final LockoutReason E_STOP = of("e_stop");
    public static final LockoutReason SYNC_FAULT = of("sync_fault");
    public static final LockoutReason UFLS_SHED = of("ufls_shed");
    public static final LockoutReason ARC_FLASH = of("arc_flash");
    public static final LockoutReason OVERLOAD_TRIP = of("overload_trip");
    public static final LockoutReason ROTOR_OBSTRUCTED = of("rotor_obstructed");
    public static final LockoutReason OVERSPEED_BRAKE = of("overspeed_brake");
    public static final LockoutReason DUAL_MASTER_CONFLICT = of("dual_master_conflict");

    private static final List<LockoutReason> ALL = List.of(
            BUCHHOLZ_TRIP, THERMAL_RUNAWAY, QUENCH, E_STOP, SYNC_FAULT, UFLS_SHED, ARC_FLASH, OVERLOAD_TRIP,
            ROTOR_OBSTRUCTED, OVERSPEED_BRAKE, DUAL_MASTER_CONFLICT);

    private PowerGridLockouts() {
    }

    private static LockoutReason of(String path) {
        return LockoutReason.register(new Key(NAMESPACE, path));
    }

    /** All reasons contributed by this add-on, in registration order. */
    public static List<LockoutReason> all() {
        return ALL;
    }

    /** Forces class initialisation so that all keys are registered; safe to call repeatedly. */
    public static void bootstrap() {
        // class initialisation performs the registration
    }
}
