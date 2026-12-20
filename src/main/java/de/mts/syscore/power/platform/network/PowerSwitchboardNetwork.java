package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.menu.SwitchboardMenu;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Payload registration of the switchboard HMI data exchange.
 * <p>
 * Registered on the mod event bus via
 * {@code RegisterPayloadHandlersEvent} (see {@code SysCorePowerMod}).
 * <ul>
 *   <li>Server handler for {@link SwitchboardActionPayload}: applies the action
 *       to the target {@link SwitchboardBlockEntity} and pushes a fresh sync
 *       payload back to the acting player.</li>
 * </ul>
 * <p>
 * The client-side handler for {@link SwitchboardSyncPayload} is registered in
 * {@code SysCorePowerClient} to keep the platform package free of client imports.
 * </p>
 */
public final class PowerSwitchboardNetwork {

    public static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    /** Registers only the server-side payload handler. */
    public static void registerServer(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(
                SwitchboardActionPayload.TYPE,
                SwitchboardActionPayload.CODEC,
                PowerSwitchboardNetwork::onActionPayload);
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
            // (a) Distance validation: player must be within 8 blocks of the target block
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5,
                    payload.pos().getY() + 0.5,
                    payload.pos().getZ() + 0.5);
            if (distSq > 64.0) {
                LOGGER.warn("SwitchboardActionPayload rejected: player {} too far (distSq={:.2f}) from {}",
                        player.getName().getString(), distSq, payload.pos());
                return;
            }
            // (b) Menu-open validation: player must have the switchboard menu open
            if (!(player.containerMenu instanceof SwitchboardMenu)) {
                LOGGER.warn("SwitchboardActionPayload rejected: menu not open for player {}",
                        player.getName().getString());
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof SwitchboardBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case UNKNOWN -> {
                    // Unknown/invalid action: silently ignore.
                    LOGGER.debug("SwitchboardActionPayload: unknown action ignored for {}", payload.pos());
                }
                case SET_ROLE -> {
                    var roles = de.mts.syscore.power.core.cabinet.CabinetRole.values();
                    if (payload.value() >= 0 && payload.value() < roles.length) {
                        be.setRole(roles[payload.value()]);
                    }
                }
                case BREAKER_OPEN -> be.openBreaker();
                case BREAKER_CLOSE -> be.closeBreaker();
                case BREAKER_RESET -> be.resetTrip();
                case SET_WATT_LIMIT -> {
                    // (c) Watt limit must be > 0; setWattTripLimit(0) throws IAE.
                    if (payload.wattLimit() <= 0) {
                        LOGGER.warn("SwitchboardActionPayload.SET_WATT_LIMIT rejected: limit <= 0 for {}",
                                payload.pos());
                        return;
                    }
                    be.setWattTripLimit(payload.wattLimit());
                }
                case SET_UFLS -> {
                    var priorities = de.mts.syscore.power.core.cabinet.UflsPriority.values();
                    if (payload.value() >= 0 && payload.value() < priorities.length) {
                        be.setUflsPriority(priorities[payload.value()]);
                    }
                }
                case TOGGLE_LOTO -> be.setLotoLocked(!be.isLotoLocked(), player.getUUID());
                case REMOVE_MODULE -> {
                    // Remove module from slot (value = slot index)
                    int slotIndex = payload.value();
                    List<TerminalModuleKind> mods = be.installedModules();
                    if (slotIndex >= 0 && slotIndex < mods.size()) {
                        be.removeModule(mods.get(slotIndex));
                    }
                }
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