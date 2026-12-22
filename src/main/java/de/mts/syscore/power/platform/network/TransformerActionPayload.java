package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server action payload for transformer HMI controls. */
public record TransformerActionPayload(BlockPos pos, Action action, int value) implements CustomPacketPayload {

    public enum Action {
        SET_MODE,
        SET_TAP,
        RESET_LOCKOUT,
        TOGGLE_LOTO,
        UNKNOWN
    }

    public static final CustomPacketPayload.Type<TransformerActionPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "transformer_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransformerActionPayload> CODEC =
            StreamCodec.of(TransformerActionPayload::encode, TransformerActionPayload::decode);

    public static void encode(FriendlyByteBuf buf, TransformerActionPayload payload) {
        buf.writeBlockPos(payload.pos() == null ? BlockPos.ZERO : payload.pos());
        buf.writeVarInt(payload.action().ordinal());
        buf.writeVarInt(payload.value());
    }

    public static TransformerActionPayload decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int ordinal = buf.readVarInt();
        Action[] values = Action.values();
        Action action = ordinal >= 0 && ordinal < values.length ? values[ordinal] : Action.UNKNOWN;
        int value = buf.readVarInt();
        return new TransformerActionPayload(pos, action, value);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
