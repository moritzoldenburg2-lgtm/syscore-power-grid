package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -&gt; client sync payload carrying the full switchboard HMI snapshot.
 * <p>
 * Typed record: 64-bit values use {@code writeLong}/{@code writeDouble} directly
 * (no int splitting), the lockout reason travels as its stable wire key
 * ({@code LockoutReason#key()}) instead of fragile core ordinals.
 */
public record SwitchboardSyncPayload(
        int roleOrdinal,
        int breakerOrdinal,
        boolean lotoLocked,
        long wattTripLimit,
        int uflsOrdinal,
        int doorOrdinal,
        boolean doorOpen,
        int visualOrdinal,
        String lockoutKey,
        double volts,
        double amps,
        double watts,
        double maxWatts,
        double frequencyHz,
        double loadPercent,
        boolean n1Redundant,
        List<String> modules,
        int tierLevel,
        BlockPos pos) implements CustomPacketPayload {

    // createType(String) setzt Default-Namespace "minecraft" -> forbidden domain.
    // Expliziter Identifier mit eigener Domain noetig (Type ist ein public Record).
    public static final CustomPacketPayload.Type<SwitchboardSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "switchboard_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SwitchboardSyncPayload> CODEC =
            StreamCodec.of(SwitchboardSyncPayload::encode, SwitchboardSyncPayload::decode);

    public static void encode(FriendlyByteBuf buf, SwitchboardSyncPayload payload) {
        buf.writeVarInt(payload.roleOrdinal());
        buf.writeVarInt(payload.breakerOrdinal());
        buf.writeBoolean(payload.lotoLocked());
        buf.writeLong(payload.wattTripLimit());
        buf.writeVarInt(payload.uflsOrdinal());
        buf.writeVarInt(payload.doorOrdinal());
        buf.writeBoolean(payload.doorOpen());
        buf.writeVarInt(payload.visualOrdinal());
        buf.writeUtf(payload.lockoutKey() == null
                ? LockoutReason.NONE.key().toString() : payload.lockoutKey());
        buf.writeDouble(payload.volts());
        buf.writeDouble(payload.amps());
        buf.writeDouble(payload.watts());
        buf.writeDouble(payload.maxWatts());
        buf.writeDouble(payload.frequencyHz());
        buf.writeDouble(payload.loadPercent());
        buf.writeBoolean(payload.n1Redundant());
        List<String> modules = payload.modules() == null ? List.of() : payload.modules();
        buf.writeVarInt(modules.size());
        for (String module : modules) {
            buf.writeUtf(module);
        }
        buf.writeVarInt(payload.tierLevel());
        buf.writeBlockPos(payload.pos() == null ? BlockPos.ZERO : payload.pos());
    }

    public static SwitchboardSyncPayload decode(FriendlyByteBuf buf) {
        int roleOrdinal = buf.readVarInt();
        int breakerOrdinal = buf.readVarInt();
        boolean lotoLocked = buf.readBoolean();
        long wattTripLimit = buf.readLong();
        int uflsOrdinal = buf.readVarInt();
        int doorOrdinal = buf.readVarInt();
        boolean doorOpen = buf.readBoolean();
        int visualOrdinal = buf.readVarInt();
        String lockoutKey = buf.readUtf();
        double volts = buf.readDouble();
        double amps = buf.readDouble();
        double watts = buf.readDouble();
        double maxWatts = buf.readDouble();
        double frequencyHz = buf.readDouble();
        double loadPercent = buf.readDouble();
        boolean n1Redundant = buf.readBoolean();
        int moduleCount = buf.readVarInt();
        List<String> modules = new ArrayList<>(moduleCount);
        for (int i = 0; i < moduleCount; i++) {
            modules.add(buf.readUtf());
        }
        int tierLevel = buf.readVarInt();
        BlockPos pos = buf.readBlockPos();
        return new SwitchboardSyncPayload(roleOrdinal, breakerOrdinal, lotoLocked, wattTripLimit,
                uflsOrdinal, doorOrdinal, doorOpen, visualOrdinal, lockoutKey,
                volts, amps, watts, maxWatts, frequencyHz, loadPercent,
                n1Redundant, modules, tierLevel, pos);
    }

    /**
     * Resolves the wire lockout key back to a {@link LockoutReason}.
     * Unknown keys (e.g. from other addons) fall back to {@link LockoutReason#NONE}.
     */
    public LockoutReason lockoutReason() {
        try {
            return LockoutReason.valueOf(lockoutKey);
        } catch (RuntimeException e) {
            return LockoutReason.NONE;
        }
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}