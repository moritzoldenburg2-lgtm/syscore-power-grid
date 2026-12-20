package de.mts.syscore.power.client.screen;

import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.platform.network.SwitchboardActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

/**
 * Typed client-to-server action for the Switchboard HMI.
 * <p>
 * Button clicks enqueue immutable action instances; the screen drains them via
 * {@link SwitchboardClientData#consumePendingActions()} and dispatches them with
 * {@link #send()}. Each action carries the target cabinet position and is sent
 * as a {@link SwitchboardActionPayload} through the vanilla client connection.
 * </p>
 */
public sealed interface SwitchboardAction permits
        SwitchboardAction.SetRole,
        SwitchboardAction.OpenBreaker,
        SwitchboardAction.CloseBreaker,
        SwitchboardAction.ResetTrip,
        SwitchboardAction.SetWattLimit,
        SwitchboardAction.SetUfls,
        SwitchboardAction.ToggleLoto,
        SwitchboardAction.RemoveModule {

    /** Target cabinet position of this action. */
    BlockPos pos();

    /** Maps this action to its wire payload. */
    SwitchboardActionPayload toPayload();

    /** Dispatches this action to the server via the client connection. */
    default void send() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundCustomPayloadPacket(toPayload()));
        }
    }

    /** Switch the cabinet role. */
    record SetRole(BlockPos pos, CabinetRole role) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.SET_ROLE, role.ordinal(), 0L);
        }
    }

    /** Open the main breaker. */
    record OpenBreaker(BlockPos pos) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.BREAKER_OPEN, 0, 0L);
        }
    }

    /** Close the main breaker. */
    record CloseBreaker(BlockPos pos) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.BREAKER_CLOSE, 0, 0L);
        }
    }

    /** Reset a tripped breaker. */
    record ResetTrip(BlockPos pos) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.BREAKER_RESET, 0, 0L);
        }
    }

    /** Set the watt trip limit. */
    record SetWattLimit(BlockPos pos, long limit) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.SET_WATT_LIMIT, (int) limit, limit);
        }
    }

    /** Set the UFLS load-shedding priority. */
    record SetUfls(BlockPos pos, UflsPriority priority) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.SET_UFLS, priority.ordinal(), 0L);
        }
    }

    /** Toggle the LOTO lock. */
    record ToggleLoto(BlockPos pos) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.TOGGLE_LOTO, 0, 0L);
        }
    }

    /** Remove a module from a slot. */
    record RemoveModule(BlockPos pos, int slotIndex) implements SwitchboardAction {
        @Override
        public SwitchboardActionPayload toPayload() {
            return new SwitchboardActionPayload(pos, SwitchboardActionPayload.Action.REMOVE_MODULE, slotIndex, 0L);
        }
    }

    // --- Factory helpers (position is bound by the screen via withPos) ---

    /**
     * Returns a {@link SetRole} action for the given role (position bound later).
     */
    static SetRole role(CabinetRole role) {
        return new SetRole(BlockPos.ZERO, role);
    }

    /**
     * Returns a {@link SetWattLimit} action for the given limit (position bound later).
     */
    static SetWattLimit wattLimit(long limit) {
        return new SetWattLimit(BlockPos.ZERO, limit);
    }

    /**
     * Returns a {@link SetUfls} action for the given priority (position bound later).
     */
    static SetUfls ufls(UflsPriority priority) {
        return new SetUfls(BlockPos.ZERO, priority);
    }

    /**
     * Returns an OPEN_BREAKER action (position bound later).
     */
    static OpenBreaker openBreaker() {
        return new OpenBreaker(BlockPos.ZERO);
    }

    /**
     * Returns a CLOSE_BREAKER action (position bound later).
     */
    static CloseBreaker closeBreaker() {
        return new CloseBreaker(BlockPos.ZERO);
    }

    /**
     * Returns a RESET_TRIP action (position bound later).
     */
    static ResetTrip resetTrip() {
        return new ResetTrip(BlockPos.ZERO);
    }

    /**
     * Returns a TOGGLE_LOTO action (position bound later).
     */
    static ToggleLoto toggleLoto() {
        return new ToggleLoto(BlockPos.ZERO);
    }
}