package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> Server control command payload for energy storage HMIs. */
public record EnergyStorageActionPayload(BlockPos pos, Action action, int value) implements CustomPacketPayload {

    public enum Action {
        SET_MODE,
        RESET_LOCKOUT,
        TOGGLE_LOTO,
        UNKNOWN;

        public static Action fromOrdinalSafe(int ordinal) {
            Action[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : UNKNOWN;
        }
    }

    public static final Type<EnergyStorageActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "energy_storage_action"));

    public static final StreamCodec<FriendlyByteBuf, EnergyStorageActionPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public EnergyStorageActionPayload decode(FriendlyByteBuf buf) {
                    return new EnergyStorageActionPayload(
                            buf.readBlockPos(),
                            Action.fromOrdinalSafe(buf.readVarInt()),
                            buf.readVarInt()
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, EnergyStorageActionPayload p) {
                    buf.writeBlockPos(p.pos());
                    buf.writeVarInt(p.action().ordinal());
                    buf.writeVarInt(p.value());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
