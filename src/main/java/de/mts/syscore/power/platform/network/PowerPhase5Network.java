package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.platform.menu.RenewableMenu;
import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity;
import de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

/** Common (dedicated-server safe) payload registration and handler for Phase-5 renewable HMIs. */
public final class PowerPhase5Network {

    private static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");
    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    private static volatile Consumer<RenewableSyncPayload> renewableSyncHandler = p -> {
    };

    private PowerPhase5Network() {
    }

    public static void setRenewableSyncHandler(Consumer<RenewableSyncPayload> handler) {
        renewableSyncHandler = handler == null ? p -> {
        } : handler;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(RenewableSyncPayload.TYPE, RenewableSyncPayload.STREAM_CODEC,
                        (p, ctx) -> ctx.enqueueWork(() -> renewableSyncHandler.accept(p)))
                .playToServer(RenewableActionPayload.TYPE, RenewableActionPayload.STREAM_CODEC,
                        PowerPhase5Network::onRenewableAction);
    }

    private static void onRenewableAction(RenewableActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel serverLevel)
                    || payload.pos() == null) {
                return;
            }
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5, payload.pos().getY() + 0.5, payload.pos().getZ() + 0.5);
            if (distSq > MAX_INTERACTION_DISTANCE_SQ) {
                LOGGER.warn("RenewableActionPayload rejected: player {} too far from {}",
                        player.getName().getString(), payload.pos());
                return;
            }
            if (!(player.containerMenu instanceof RenewableMenu menu)
                    || menu.pos() == null || !menu.pos().equals(payload.pos())) {
                return;
            }
            BlockEntity be = serverLevel.getBlockEntity(payload.pos());
            if (be instanceof SolarPanelBlockEntity sp) {
                switch (payload.action()) {
                    case TOGGLE_ENABLED -> sp.setFeedEnabled(!sp.state().isFeedEnabled());
                    case TOGGLE_LOTO -> sp.setLotoLocked(!sp.isLotoLocked(), player.getUUID());
                    case RESET_LOCKOUT -> sp.resetLockout();
                    case TOGGLE_STORM_BRAKE, REVALIDATE_STRUCTURE -> {
                    }
                }
                PacketDistributor.sendToPlayer(player, sp.buildSyncPayload());
            } else if (be instanceof SmallWindTurbineBlockEntity sw) {
                switch (payload.action()) {
                    case TOGGLE_ENABLED -> sw.setRunning(!sw.state().isRunning());
                    case TOGGLE_STORM_BRAKE -> sw.setStormBrakeEnabled(!sw.state().isStormBrakeEnabled());
                    case TOGGLE_LOTO -> sw.setLotoLocked(!sw.isLotoLocked(), player.getUUID());
                    case RESET_LOCKOUT -> sw.resetLockout();
                    case REVALIDATE_STRUCTURE -> sw.refreshWindFromWorld(serverLevel.getGameTime());
                }
                PacketDistributor.sendToPlayer(player, sw.buildSyncPayload());
            } else if (be instanceof LargeWindTurbineControllerBlockEntity lw) {
                switch (payload.action()) {
                    case TOGGLE_ENABLED -> lw.setRunning(!lw.state().isRunning());
                    case TOGGLE_STORM_BRAKE -> lw.setStormBrakeEnabled(!lw.state().isStormBrakeEnabled());
                    case TOGGLE_LOTO -> lw.setLotoLocked(!lw.isLotoLocked(), player.getUUID());
                    case RESET_LOCKOUT -> lw.resetLockout();
                    case REVALIDATE_STRUCTURE -> lw.revalidateStructure();
                }
                PacketDistributor.sendToPlayer(player, lw.buildSyncPayload());
            }
        });
    }
}
