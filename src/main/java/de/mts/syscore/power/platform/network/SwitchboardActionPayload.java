package de.mts.syscore.power.platform.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import de.mts.syscore.power.SysCorePowerConstants;

/**
 * Client -&gt; server action payload for switchboard HMI interactions.
 * <p>
 * Carries one {@link Action} plus a single int value whose meaning depends on
 * the action (e.g. enum ordinal for {@code SET_ROLE}, raw watt limit split is
 * NOT needed here because the limit is sent as two var ints only when the
 * value exceeds int range - callers currently use values within int range).
 */
public record SwitchboardActionPayload(net.minecraft.core.BlockPos pos, Action action, int value, long wattLimit)
        implements CustomPacketPayload {

    /** HMI actions the client can request from the server. */
    public enum Action {
        SET_ROLE,
        BREAKER_OPEN,
        BREAKER_CLOSE,
        BREAKER_RESET,
        SET_WATT_LIMIT,
        SET_UFLS,
        TOGGLE_LOTO,
        SET_DOOR,
        REMOVE_MODULE,
        /** Unknown/invalid action received — server ignores on purpose. */
        UNKNOWN
    }

    // createType(String) setzt Default-Namespace "minecraft" -> forbidden domain.
    // Expliziter Identifier mit eigener Domain noetig (Type ist ein public Record).
    public static final CustomPacketPayload.Type<SwitchboardActionPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(
                            SysCorePowerConstants.MOD_ID, "switchboard_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SwitchboardActionPayload> CODEC =
            StreamCodec.of(SwitchboardActionPayload::encode, SwitchboardActionPayload::decode);

    public static void encode(FriendlyByteBuf buf, SwitchboardActionPayload payload) {
        buf.writeBlockPos(payload.pos());
        buf.writeVarInt(payload.action().ordinal());
        buf.writeVarInt(payload.value());
        buf.writeLong(payload.wattLimit());
    }

    public static SwitchboardActionPayload decode(FriendlyByteBuf buf) {
        net.minecraft.core.BlockPos pos = buf.readBlockPos();
        int ordinal = buf.readVarInt();
        Action action = ordinal >= 0 && ordinal < Action.values().length
                ? Action.values()[ordinal] : Action.UNKNOWN;
        int value = buf.readVarInt();
        long wattLimit = buf.readLong();
        return new SwitchboardActionPayload(pos, action, value, wattLimit);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}