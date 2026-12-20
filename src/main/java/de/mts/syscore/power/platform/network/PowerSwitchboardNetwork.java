package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.client.screen.LockoutOrder;
import de.mts.syscore.power.client.screen.SwitchboardClientData;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Payload registration of the switchboard HMI data exchange.
 * <p>
 * Registered on the mod event bus via
 * {@code RegisterPayloadHandlersEvent} (see {@code SysCorePowerMod}).
 * <ul>
 *   <li>Client handler for {@link SwitchboardSyncPayload}: rebuilds the
 *       {@link SwitchboardClientData} snapshot and updates the static holder.</li>
 *   <li>Server handler for {@link SwitchboardActionPayload}: applies the action
 *       to the target {@link SwitchboardBlockEntity} and pushes a fresh sync
 *       payload back to the acting player.</li>
 * </ul>
 */
public final class PowerSwitchboardNetwork {

    public static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(
                SwitchboardSyncPayload.TYPE,
                SwitchboardSyncPayload.CODEC,
                PowerSwitchboardNetwork::onSyncPayload);
        event.registrar("1").playToServer(
                SwitchboardActionPayload.TYPE,
                SwitchboardActionPayload.CODEC,
                PowerSwitchboardNetwork::onActionPayload);
    }

    /** Client side: applies the incoming HMI snapshot to the static holder. */
    private static void onSyncPayload(SwitchboardSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            List<TerminalModuleKind> modules = new ArrayList<>(payload.modules().size());
            for (String name : payload.modules()) {
                try {
                    modules.add(TerminalModuleKind.valueOf(name));
                } catch (IllegalArgumentException ignored) {
                    // Unknown module id: skip.
                }
            }
            SwitchboardClientData.set(SwitchboardClientData.fromSnapshot(
                    payload.snapshot(), modules, payload.tierLevel()));
            SwitchboardClientData.setTargetPos(payload.pos());
        });
    }

    /** Server side: mutates the target block entity and syncs the result back. */
    private static void onActionPayload(SwitchboardActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (!(player.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof SwitchboardBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case SET_ROLE -> {
                    var roles = de.mts.syscore.power.core.cabinet.CabinetRole.values();
                    if (payload.value() >= 0 && payload.value() < roles.length) {
                        be.setRole(roles[payload.value()]);
                    }
                }
                case BREAKER_OPEN -> be.openBreaker();
                case BREAKER_CLOSE -> be.closeBreaker();
                case BREAKER_RESET -> be.resetTrip();
                case SET_WATT_LIMIT -> be.setWattTripLimit(Math.max(0L, payload.wattLimit()));
                case SET_UFLS -> {
                    var priorities = de.mts.syscore.power.core.cabinet.UflsPriority.values();
                    if (payload.value() >= 0 && payload.value() < priorities.length) {
                        be.setUflsPriority(priorities[payload.value()]);
                    }
                }
                case TOGGLE_LOTO -> be.setLotoLocked(!be.isLotoLocked(), player.getUUID());
                case SET_DOOR -> { /* door toggling is tool-driven; no-op here */ }
            }
            // markDirtyAndSync already pushed the fresh snapshot to trackers;
            // ensure the acting player always receives it.
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
        });
    }

    private PowerSwitchboardNetwork() {
    }
}