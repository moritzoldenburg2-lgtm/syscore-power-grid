package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> Server control command payload for generators and synchronous condensers. */
public record GeneratorActionPayload(BlockPos pos, Action action, int value, double trimDelta)
        implements CustomPacketPayload {

    public enum Action {
        START,
        STOP,
        COUPLE,
        DECOUPLE,
        SET_GOVERNOR,
        ADJUST_TRIM,
        TOGGLE_AUTO_SYNC,
        RESET_LOCKOUT,
        TOGGLE_LOTO,
        UNKNOWN;

        public static Action fromOrdinalSafe(int ordinal) {
            Action[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : UNKNOWN;
        }
    }

    public static final Type<GeneratorActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "generator_action"));

    public static final StreamCodec<FriendlyByteBuf, GeneratorActionPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public GeneratorActionPayload decode(FriendlyByteBuf buf) {
                    return new GeneratorActionPayload(
                            buf.readBlockPos(),
                            Action.fromOrdinalSafe(buf.readVarInt()),
                            buf.readVarInt(),
                            buf.readDouble()
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, GeneratorActionPayload p) {
                    buf.writeBlockPos(p.pos());
                    buf.writeVarInt(p.action().ordinal());
                    buf.writeVarInt(p.value());
                    buf.writeDouble(p.trimDelta());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
