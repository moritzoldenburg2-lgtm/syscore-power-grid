package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client sync payload for a multiblock power transformer controller HMI. */
public record TransformerSyncPayload(
        BlockPos pos,
        int tierLevel,
        boolean formed,
        boolean lotoLocked,
        int modeOrdinal,
        int tapOrdinal,
        int visualOrdinal,
        int primaryVoltageCode,
        int secondaryVoltageCode,
        long ratedWatts,
        long wattTripLimit,
        double inputWatts,
        double outputWatts,
        double lossWatts,
        double efficiency,
        double coreTempC,
        int fluidAmountMb,
        int fluidCapacityMb,
        int requiredFluidMb,
        String coolingFluidId,
        String lockoutKey
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TransformerSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "transformer_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransformerSyncPayload> CODEC =
            StreamCodec.of(TransformerSyncPayload::encode, TransformerSyncPayload::decode);

    public static void encode(FriendlyByteBuf buf, TransformerSyncPayload p) {
        buf.writeBlockPos(p.pos() == null ? BlockPos.ZERO : p.pos());
        buf.writeVarInt(p.tierLevel());
        buf.writeBoolean(p.formed());
        buf.writeBoolean(p.lotoLocked());
        buf.writeVarInt(p.modeOrdinal());
        buf.writeVarInt(p.tapOrdinal());
        buf.writeVarInt(p.visualOrdinal());
        buf.writeVarInt(p.primaryVoltageCode());
        buf.writeVarInt(p.secondaryVoltageCode());
        buf.writeLong(p.ratedWatts());
        buf.writeLong(p.wattTripLimit());
        buf.writeDouble(p.inputWatts());
        buf.writeDouble(p.outputWatts());
        buf.writeDouble(p.lossWatts());
        buf.writeDouble(p.efficiency());
        buf.writeDouble(p.coreTempC());
        buf.writeVarInt(p.fluidAmountMb());
        buf.writeVarInt(p.fluidCapacityMb());
        buf.writeVarInt(p.requiredFluidMb());
        buf.writeUtf(p.coolingFluidId() == null ? "" : p.coolingFluidId());
        buf.writeUtf(p.lockoutKey() == null ? LockoutReason.NONE.key().toString() : p.lockoutKey());
    }

    public static TransformerSyncPayload decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int tierLevel = buf.readVarInt();
        boolean formed = buf.readBoolean();
        boolean lotoLocked = buf.readBoolean();
        int modeOrdinal = buf.readVarInt();
        int tapOrdinal = buf.readVarInt();
        int visualOrdinal = buf.readVarInt();
        int primaryCode = buf.readVarInt();
        int secondaryCode = buf.readVarInt();
        long ratedWatts = buf.readLong();
        long wattTripLimit = buf.readLong();
        double inputWatts = buf.readDouble();
        double outputWatts = buf.readDouble();
        double lossWatts = buf.readDouble();
        double efficiency = buf.readDouble();
        double coreTempC = buf.readDouble();
        int fluidAmount = buf.readVarInt();
        int fluidCap = buf.readVarInt();
        int reqFluid = buf.readVarInt();
        String coolingId = buf.readUtf();
        String lockoutKey = buf.readUtf();
        return new TransformerSyncPayload(pos, tierLevel, formed, lotoLocked, modeOrdinal, tapOrdinal,
                visualOrdinal, primaryCode, secondaryCode, ratedWatts, wattTripLimit, inputWatts,
                outputWatts, lossWatts, efficiency, coreTempC, fluidAmount, fluidCap, reqFluid,
                coolingId, lockoutKey);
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
