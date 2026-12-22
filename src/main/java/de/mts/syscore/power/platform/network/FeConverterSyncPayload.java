package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client sync payload for a bidirectional FE converter controller HMI. */
public record FeConverterSyncPayload(
        BlockPos pos,
        int tierLevel,
        boolean formed,
        boolean lotoLocked,
        int directionOrdinal,
        int visualOrdinal,
        int gridVoltageCode,
        long ratedWatts,
        long maxWattsLimit,
        double currentWatts,
        long currentFePerTick,
        long feBuffer,
        long feCapacity,
        double efficiency,
        double tempC,
        int sf6AmountMb,
        int sf6CapacityMb,
        int requiredSf6Mb,
        String lockoutKey
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<FeConverterSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "fe_converter_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FeConverterSyncPayload> CODEC =
            StreamCodec.of(FeConverterSyncPayload::encode, FeConverterSyncPayload::decode);

    public static void encode(FriendlyByteBuf buf, FeConverterSyncPayload p) {
        buf.writeBlockPos(p.pos() == null ? BlockPos.ZERO : p.pos());
        buf.writeVarInt(p.tierLevel());
        buf.writeBoolean(p.formed());
        buf.writeBoolean(p.lotoLocked());
        buf.writeVarInt(p.directionOrdinal());
        buf.writeVarInt(p.visualOrdinal());
        buf.writeVarInt(p.gridVoltageCode());
        buf.writeLong(p.ratedWatts());
        buf.writeLong(p.maxWattsLimit());
        buf.writeDouble(p.currentWatts());
        buf.writeLong(p.currentFePerTick());
        buf.writeLong(p.feBuffer());
        buf.writeLong(p.feCapacity());
        buf.writeDouble(p.efficiency());
        buf.writeDouble(p.tempC());
        buf.writeVarInt(p.sf6AmountMb());
        buf.writeVarInt(p.sf6CapacityMb());
        buf.writeVarInt(p.requiredSf6Mb());
        buf.writeUtf(p.lockoutKey() == null ? LockoutReason.NONE.key().toString() : p.lockoutKey());
    }

    public static FeConverterSyncPayload decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int tierLevel = buf.readVarInt();
        boolean formed = buf.readBoolean();
        boolean lotoLocked = buf.readBoolean();
        int directionOrdinal = buf.readVarInt();
        int visualOrdinal = buf.readVarInt();
        int gridVoltageCode = buf.readVarInt();
        long ratedWatts = buf.readLong();
        long maxWattsLimit = buf.readLong();
        double currentWatts = buf.readDouble();
        long currentFePerTick = buf.readLong();
        long feBuffer = buf.readLong();
        long feCapacity = buf.readLong();
        double efficiency = buf.readDouble();
        double tempC = buf.readDouble();
        int sf6Amount = buf.readVarInt();
        int sf6Cap = buf.readVarInt();
        int reqSf6 = buf.readVarInt();
        String lockoutKey = buf.readUtf();
        return new FeConverterSyncPayload(pos, tierLevel, formed, lotoLocked, directionOrdinal,
                visualOrdinal, gridVoltageCode, ratedWatts, maxWattsLimit, currentWatts,
                currentFePerTick, feBuffer, feCapacity, efficiency, tempC,
                sf6Amount, sf6Cap, reqSf6, lockoutKey);
    }

    public LockoutReason lockoutReason() {
        try {
            return LockoutReason.valueOf(lockoutKey);
        } catch (RuntimeException ignored) {
            return LockoutReason.NONE;
        }
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
