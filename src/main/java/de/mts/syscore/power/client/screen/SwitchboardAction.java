package de.mts.syscore.power.client.screen;

import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.UflsPriority;

/**
 * Typed client-to-server action for the Switchboard HMI.
 * <p>
 * Button clicks enqueue immutable action instances; the screen drains them via
 * {@link SwitchboardClientData#consumePendingActions()} and dispatches them with
 * {@link #send()}. The network transport (M3 {@code SwitchboardActionPayload})
 * plugs into {@link #send()} once the payload handler is registered.
 * </p>
 */
public sealed interface SwitchboardAction permits
        SwitchboardAction.SetRole,
        SwitchboardAction.OpenBreaker,
        SwitchboardAction.CloseBreaker,
        SwitchboardAction.ResetTrip,
        SwitchboardAction.SetWattLimit,
        SwitchboardAction.SetUfls,
        SwitchboardAction.ToggleLoto {

    /** Dispatches this action to the server (transport wired in M3). */
    void send();

    /** Switch the cabinet role. */
    record SetRole(CabinetRole role) implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.SET_ROLE via network channel
        }
    }

    /** Open the main breaker. */
    record OpenBreaker() implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.OPEN_BREAKER via network channel
        }
    }

    /** Close the main breaker. */
    record CloseBreaker() implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.CLOSE_BREAKER via network channel
        }
    }

    /** Reset a tripped breaker. */
    record ResetTrip() implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.RESET_TRIP via network channel
        }
    }

    /** Set the watt trip limit. */
    record SetWattLimit(long limit) implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.SET_WATT_LIMIT via network channel
        }
    }

    /** Set the UFLS load-shedding priority. */
    record SetUfls(UflsPriority priority) implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.SET_UFLS via network channel
        }
    }

    /** Toggle the LOTO lock. */
    record ToggleLoto() implements SwitchboardAction {
        @Override
        public void send() {
            // TODO(M3): send SwitchboardActionPayload.TOGGLE_LOTO via network channel
        }
    }

    // --- Factory constants / helpers for parameterless actions ---

    /** Singleton for OPEN_BREAKER. */
    SwitchboardAction OPEN_BREAKER = new OpenBreaker();
    /** Singleton for CLOSE_BREAKER. */
    SwitchboardAction CLOSE_BREAKER = new CloseBreaker();
    /** Singleton for RESET_TRIP. */
    SwitchboardAction RESET_TRIP = new ResetTrip();
    /** Singleton for TOGGLE_LOTO. */
    SwitchboardAction TOGGLE_LOTO = new ToggleLoto();

    /**
     * Returns a {@link SetRole} action for the given role.
     */
    static SetRole role(CabinetRole role) {
        return new SetRole(role);
    }

    /**
     * Returns a {@link SetWattLimit} action for the given limit.
     */
    static SetWattLimit wattLimit(long limit) {
        return new SetWattLimit(limit);
    }

    /**
     * Returns a {@link SetUfls} action for the given priority.
     */
    static SetUfls ufls(UflsPriority priority) {
        return new SetUfls(priority);
    }
}