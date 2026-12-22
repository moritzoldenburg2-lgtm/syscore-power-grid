package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.menu.FeConverterMenu;
import de.mts.syscore.power.platform.menu.TransformerMenu;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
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
 * transformer and bidirectional FE converter HMIs.
 */
public final class PowerPhase3Network {

    private static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");
    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    private static volatile Consumer<TransformerSyncPayload> transformerSyncHandler = p -> {
    };
    private static volatile Consumer<FeConverterSyncPayload> feConverterSyncHandler = p -> {
    };

    private PowerPhase3Network() {
    }

    public static void setTransformerSyncHandler(Consumer<TransformerSyncPayload> handler) {
        transformerSyncHandler = handler == null ? p -> {
        } : handler;
    }

    public static void setFeConverterSyncHandler(Consumer<FeConverterSyncPayload> handler) {
        feConverterSyncHandler = handler == null ? p -> {
        } : handler;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(TransformerSyncPayload.TYPE, TransformerSyncPayload.CODEC,
                        (p, ctx) -> ctx.enqueueWork(() -> transformerSyncHandler.accept(p)))
                .playToServer(TransformerActionPayload.TYPE, TransformerActionPayload.CODEC,
                        PowerPhase3Network::onTransformerAction)
                .playToClient(FeConverterSyncPayload.TYPE, FeConverterSyncPayload.CODEC,
                        (p, ctx) -> ctx.enqueueWork(() -> feConverterSyncHandler.accept(p)))
                .playToServer(FeConverterActionPayload.TYPE, FeConverterActionPayload.CODEC,
                        PowerPhase3Network::onFeConverterAction);
    }

    private static void onTransformerAction(TransformerActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (payload.pos() == null) {
                return;
            }
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5, payload.pos().getY() + 0.5, payload.pos().getZ() + 0.5);
            if (distSq > MAX_INTERACTION_DISTANCE_SQ) {
                LOGGER.warn("TransformerActionPayload rejected: player {} too far from {}",
                        player.getName().getString(), payload.pos());
                return;
            }
            if (!(player.containerMenu instanceof TransformerMenu menu)
                    || menu.pos() == null || !menu.pos().equals(payload.pos())) {
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof TransformerControllerBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case SET_MODE -> {
                    TransformerMode[] modes = TransformerMode.values();
                    if (payload.value() >= 0 && payload.value() < modes.length) {
                        be.setMode(modes[payload.value()]);
                    }
                }
                case SET_TAP -> {
                    TapSetting[] taps = TapSetting.values();
                    if (payload.value() >= 0 && payload.value() < taps.length) {
                        be.setTap(taps[payload.value()]);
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

    private static void onFeConverterAction(FeConverterActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            if (payload.pos() == null) {
                return;
            }
            double distSq = player.distanceToSqr(
                    payload.pos().getX() + 0.5, payload.pos().getY() + 0.5, payload.pos().getZ() + 0.5);
            if (distSq > MAX_INTERACTION_DISTANCE_SQ) {
                LOGGER.warn("FeConverterActionPayload rejected: player {} too far from {}",
                        player.getName().getString(), payload.pos());
                return;
            }
            if (!(player.containerMenu instanceof FeConverterMenu menu)
                    || menu.pos() == null || !menu.pos().equals(payload.pos())) {
                return;
            }
            if (!(serverLevel.getBlockEntity(payload.pos()) instanceof FeConverterControllerBlockEntity be)) {
                return;
            }
            switch (payload.action()) {
                case SET_DIRECTION -> {
                    ConverterDirection[] dirs = ConverterDirection.values();
                    if (payload.value() >= 0 && payload.value() < dirs.length) {
                        be.setDirection(dirs[payload.value()]);
                    }
                }
                case SET_MAX_WATTS_LIMIT -> {
                    if (payload.wattsLimit() > 0L) {
                        be.setMaxWattsLimit(payload.wattsLimit());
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
