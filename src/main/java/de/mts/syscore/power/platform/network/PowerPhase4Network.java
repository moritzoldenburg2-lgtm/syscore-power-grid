package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.platform.generation.GeneratorBlockEntity;
import de.mts.syscore.power.platform.menu.EnergyStorageMenu;
import de.mts.syscore.power.platform.menu.GeneratorMenu;
import de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

/**
 * Common (dedicated-server safe) payload registration and server validation for
 * generator, synchronous condenser, and energy storage HMIs.
 */
public final class PowerPhase4Network {

    private static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");
    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    private static volatile Consumer<GeneratorSyncPayload> generatorSyncHandler = p -> {
    };
    private static volatile Consumer<EnergyStorageSyncPayload> storageSyncHandler = p -> {
    };

    private PowerPhase4Network() {
    }

    public static void setGeneratorSyncHandler(Consumer<GeneratorSyncPayload> handler) {
        generatorSyncHandler = handler == null ? p -> {
        } : handler;
    }

    public static void setStorageSyncHandler(Consumer<EnergyStorageSyncPayload> handler) {
        storageSyncHandler = handler == null ? p -> {
        } : handler;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(GeneratorSyncPayload.TYPE, GeneratorSyncPayload.CODEC,
                        (p, ctx) -> ctx.enqueueWork(() -> generatorSyncHandler.accept(p)))
                .playToServer(GeneratorActionPayload.TYPE, GeneratorActionPayload.CODEC,
                        PowerPhase4Network::onGeneratorAction)
                .playToClient(EnergyStorageSyncPayload.TYPE, EnergyStorageSyncPayload.CODEC,
                        (p, ctx) -> ctx.enqueueWork(() -> storageSyncHandler.accept(p)))
                .playToServer(EnergyStorageActionPayload.TYPE, EnergyStorageActionPayload.CODEC,
                        PowerPhase4Network::onStorageAction);
    }

    private static void onGeneratorAction(GeneratorActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel serverLevel)
                    || payload.pos() == null) {
                return;
            }
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5, payload.pos().getY() + 0.5, payload.pos().getZ() + 0.5);
            if (distSq > MAX_INTERACTION_DISTANCE_SQ) {
                LOGGER.warn("GeneratorActionPayload rejected: player {} too far from {}",
                        player.getName().getString(), payload.pos());
                return;
            }
            if (!(player.containerMenu instanceof GeneratorMenu menu)
                    || menu.pos() == null || !menu.pos().equals(payload.pos())) {
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof GeneratorBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case START -> be.start();
                case STOP -> be.stop();
                case COUPLE -> be.tryCouple();
                case DECOUPLE -> be.decouple();
                case SET_GOVERNOR -> {
                    GovernorMode[] modes = GovernorMode.values();
                    if (payload.value() >= 0 && payload.value() < modes.length) {
                        be.setGovernorMode(modes[payload.value()]);
                    }
                }
                case ADJUST_TRIM -> {
                    if (Double.isFinite(payload.trimDelta())) {
                        double clamped = Math.max(-0.50, Math.min(0.50, payload.trimDelta()));
                        be.adjustSpeedTrimHz(clamped);
                    }
                }
                case TOGGLE_AUTO_SYNC -> be.setAutoSyncEnabled(!be.state().isAutoSyncEnabled());
                case RESET_LOCKOUT -> be.resetLockout();
                case TOGGLE_LOTO -> be.setLotoLocked(!be.isLotoLocked(), player.getUUID());
                case UNKNOWN -> {
                }
            }
            PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
        });
    }

    private static void onStorageAction(EnergyStorageActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel serverLevel)
                    || payload.pos() == null) {
                return;
            }
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5, payload.pos().getY() + 0.5, payload.pos().getZ() + 0.5);
            if (distSq > MAX_INTERACTION_DISTANCE_SQ) {
                LOGGER.warn("EnergyStorageActionPayload rejected: player {} too far from {}",
                        player.getName().getString(), payload.pos());
                return;
            }
            if (!(player.containerMenu instanceof EnergyStorageMenu menu)
                    || menu.pos() == null || !menu.pos().equals(payload.pos())) {
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof EnergyStorageBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case SET_MODE -> {
                    StorageMode[] modes = StorageMode.values();
                    if (payload.value() >= 0 && payload.value() < modes.length) {
                        be.setMode(modes[payload.value()]);
                    }
                }
                case RESET_LOCKOUT -> be.resetLockout();
                case TOGGLE_LOTO -> be.setLotoLocked(!be.isLotoLocked(), player.getUUID());
                case UNKNOWN -> {
                }
            }
            PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
        });
    }
}
