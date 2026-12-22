package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> Client 64-bit snapshot payload for energy storage HMIs. */
public record EnergyStorageSyncPayload(
        BlockPos pos,
        int familyOrdinal,
        int tierLevel,
        int voltageCode,
        boolean formed,
        boolean lotoLocked,
        boolean localClampCoupled,
        int modeOrdinal,
        int visualOrdinal,
        int socLevel,
        long storedWt,
        long capacityWt,
        long maxChargeWatts,
        long maxDischargeWatts,
        double chargeWatts,
        double dischargeWatts,
        double roundTripEfficiency,
        double tempC,
        int mediumAmountMb,
        int mediumCapacityMb,
        int minRequiredMediumMb,
        String mediumFluidId,
        long remainingTicks,
        String lockoutKey
) implements CustomPacketPayload {

    public static final Type<EnergyStorageSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "energy_storage_sync"));

    public static final StreamCodec<FriendlyByteBuf, EnergyStorageSyncPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public EnergyStorageSyncPayload decode(FriendlyByteBuf buf) {
                    return new EnergyStorageSyncPayload(
                            buf.readBlockPos(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readLong(),
                            buf.readLong(),
                            buf.readLong(),
                            buf.readLong(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readUtf(64),
                            buf.readLong(),
                            buf.readUtf(128)
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, EnergyStorageSyncPayload p) {
                    buf.writeBlockPos(p.pos());
                    buf.writeVarInt(p.familyOrdinal());
                    buf.writeVarInt(p.tierLevel());
                    buf.writeVarInt(p.voltageCode());
                    buf.writeBoolean(p.formed());
                    buf.writeBoolean(p.lotoLocked());
                    buf.writeBoolean(p.localClampCoupled());
                    buf.writeVarInt(p.modeOrdinal());
                    buf.writeVarInt(p.visualOrdinal());
                    buf.writeVarInt(p.socLevel());
                    buf.writeLong(p.storedWt());
                    buf.writeLong(p.capacityWt());
                    buf.writeLong(p.maxChargeWatts());
                    buf.writeLong(p.maxDischargeWatts());
                    buf.writeDouble(p.chargeWatts());
                    buf.writeDouble(p.dischargeWatts());
                    buf.writeDouble(p.roundTripEfficiency());
                    buf.writeDouble(p.tempC());
                    buf.writeVarInt(p.mediumAmountMb());
                    buf.writeVarInt(p.mediumCapacityMb());
                    buf.writeVarInt(p.minRequiredMediumMb());
                    buf.writeUtf(p.mediumFluidId() == null ? "" : p.mediumFluidId(), 64);
                    buf.writeLong(p.remainingTicks());
                    buf.writeUtf(p.lockoutKey() == null ? LockoutReason.NONE.key().toString() : p.lockoutKey(), 128);
                }
            };

    public LockoutReason lockoutReason() {
        if (lockoutKey == null || lockoutKey.isEmpty()) {
            return LockoutReason.NONE;
        }
        try {
            return LockoutReason.valueOf(lockoutKey);
        } catch (RuntimeException ignored) {
            return LockoutReason.NONE;
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
