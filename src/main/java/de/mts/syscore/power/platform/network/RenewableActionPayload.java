package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> Server HMI action packet for solar panels and wind turbines. */
public record RenewableActionPayload(BlockPos pos, Action action) implements CustomPacketPayload {

    public enum Action {
        TOGGLE_ENABLED(0),
        TOGGLE_STORM_BRAKE(1),
        TOGGLE_LOTO(2),
        RESET_LOCKOUT(3),
        REVALIDATE_STRUCTURE(4);

        private final int id;

        Action(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        public static Action byId(int id) {
            for (Action a : values()) {
                if (a.id == id) {
                    return a;
                }
            }
            return TOGGLE_ENABLED;
        }
    }

    public static final Type<RenewableActionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "renewable_action"));

    public static final StreamCodec<FriendlyByteBuf, RenewableActionPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RenewableActionPayload decode(FriendlyByteBuf buf) {
                    return new RenewableActionPayload(buf.readBlockPos(), Action.byId(buf.readVarInt()));
                }

                @Override
                public void encode(FriendlyByteBuf buf, RenewableActionPayload p) {
                    buf.writeBlockPos(p.pos);
                    buf.writeVarInt(p.action.id());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
