package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server action payload for bidirectional FE converter HMI controls. */
public record FeConverterActionPayload(BlockPos pos, Action action, int value, long wattsLimit)
        implements CustomPacketPayload {

    public enum Action {
        SET_DIRECTION,
        SET_MAX_WATTS_LIMIT,
        RESET_LOCKOUT,
        TOGGLE_LOTO,
        UNKNOWN
    }

    public static final CustomPacketPayload.Type<FeConverterActionPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "fe_converter_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FeConverterActionPayload> CODEC =
            StreamCodec.of(FeConverterActionPayload::encode, FeConverterActionPayload::decode);

    public static void encode(FriendlyByteBuf buf, FeConverterActionPayload payload) {
        buf.writeBlockPos(payload.pos() == null ? BlockPos.ZERO : payload.pos());
        buf.writeVarInt(payload.action().ordinal());
        buf.writeVarInt(payload.value());
        buf.writeLong(payload.wattsLimit());
    }

    public static FeConverterActionPayload decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int ordinal = buf.readVarInt();
        Action[] values = Action.values();
        Action action = ordinal >= 0 && ordinal < values.length ? values[ordinal] : Action.UNKNOWN;
        int value = buf.readVarInt();
        long wattsLimit = buf.readLong();
        return new FeConverterActionPayload(pos, action, value, wattsLimit);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
