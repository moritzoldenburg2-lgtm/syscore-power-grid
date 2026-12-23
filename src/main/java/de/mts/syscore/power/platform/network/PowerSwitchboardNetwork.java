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
import java.util.function.Consumer;

/**
 * Payload registration of the switchboard HMI data exchange (common, dedicated-server safe).
 * <p>
 * Both directions are registered together on the mod event bus via
 * {@link RegisterPayloadHandlersEvent}:
 * <ul>
 *   <li>{@code playToServer} for {@link SwitchboardActionPayload}: applies the action
 *       to the target {@link SwitchboardBlockEntity} and pushes a fresh sync
 *       payload back to the acting player.</li>
 *   <li>{@code playToClient} for {@link SwitchboardSyncPayload}: forwards the snapshot
 *       to the client-side handler registered by {@code SysCorePowerClient} through
 *       {@link #setClientSyncHandler(Consumer)} (default: no-op), keeping this
 *       common class free of any client imports.</li>
 * </ul>
 */
public final class PowerSwitchboardNetwork {

    public static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    /**
     * Client-side sync handler bridge. Registered by {@code SysCorePowerClient}
     * on client start; defaults to a no-op so dedicated servers never touch
     * client classes.
     */
    private static volatile Consumer<SwitchboardSyncPayload> clientSyncHandler = payload -> {
    };

    /** Registers the client-side sync handler (client only). */
    public static void setClientSyncHandler(Consumer<SwitchboardSyncPayload> handler) {
        clientSyncHandler = handler == null ? payload -> {
        } : handler;
    }

    /** Registers BOTH payload directions on the mod event bus (common). */
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToServer(SwitchboardActionPayload.TYPE, SwitchboardActionPayload.CODEC,
                        PowerSwitchboardNetwork::onActionPayload)
                .playToClient(SwitchboardSyncPayload.TYPE, SwitchboardSyncPayload.CODEC,
                        PowerSwitchboardNetwork::onSyncPayload);
    }

    /** Client side: forwards the snapshot to the registered client handler. */
    private static void onSyncPayload(SwitchboardSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientSyncHandler.accept(payload));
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
                LOGGER.warn("SwitchboardActionPayload rejected: player {} too far (distSq={}) from {}",
                        player.getName().getString(), distSq, payload.pos());
                return;
            }
            // (b) Menu-open validation: player must have the switchboard menu open
            //     AND the open menu must belong to the payload target cabinet.
            if (!(player.containerMenu instanceof SwitchboardMenu menu)) {
                LOGGER.warn("SwitchboardActionPayload rejected: menu not open for player {}",
                        player.getName().getString());
                return;
            }
            if (menu.pos() == null || !menu.pos().equals(payload.pos())) {
                LOGGER.warn("SwitchboardActionPayload rejected: menu {} does not match payload target {}",
                        menu.pos(), payload.pos());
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
                    // Remove module from slot (value = slot index) and return the
                    // matching clamp item to the player — no item loss on removal.
                    int slotIndex = payload.value();
                    List<de.mts.syscore.api.key.Key> mods = be.installedModuleKeys();
                    if (slotIndex >= 0 && slotIndex < mods.size()) {
                        var removed = be.removeModuleAtSlot(slotIndex);
                        if (removed.isPresent()) {
                            de.mts.syscore.api.key.Key key = removed.get();
                            net.minecraft.world.item.Item clampItem = de.mts.syscore.power.api.platform
                                    .TerminalModuleItemRegistry.getItem(key)
                                    .orElseGet(() -> TerminalModuleKind.fromKey(key)
                                            .map(de.mts.syscore.power.registry.PowerItems.CLAMP_ITEMS::get)
                                            .map(net.neoforged.neoforge.registries.DeferredItem::value)
                                            .orElse(null));
                            if (clampItem != null) {
                                net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(clampItem);
                                player.getInventory().placeItemBackInInventory(stack);
                            }
                        }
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