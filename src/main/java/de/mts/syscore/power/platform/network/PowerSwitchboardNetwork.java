package de.mts.syscore.power.platform.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Payload registration of the switchboard HMI data exchange.
 * <p>
 * Registered on the mod event bus via
 * {@code RegisterPayloadHandlersEvent} (see {@code SysCorePowerMod}).
 * Handlers currently only log; game logic will follow.
 */
public final class PowerSwitchboardNetwork {

    public static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(
                SwitchboardSyncPayload.TYPE,
                SwitchboardSyncPayload.CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        LOGGER.debug("Received switchboard sync payload (snapshot length {})",
                                payload.snapshot() == null ? 0 : payload.snapshot().length)));
        event.registrar("1").playBidirectional(
                SwitchboardActionPayload.TYPE,
                SwitchboardActionPayload.CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        LOGGER.debug("Received switchboard action payload: {} value={}",
                                payload.action(), payload.value())));
    }

    private PowerSwitchboardNetwork() {
    }
}