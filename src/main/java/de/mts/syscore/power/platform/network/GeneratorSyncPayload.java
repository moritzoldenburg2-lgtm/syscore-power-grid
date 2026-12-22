package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> Client 64-bit snapshot payload for generator and synchronous condenser HMIs. */
public record GeneratorSyncPayload(
        BlockPos pos,
        int familyOrdinal,
        int tierLevel,
        int voltageCode,
        boolean formed,
        boolean running,
        boolean coupled,
        boolean lotoLocked,
        boolean autoSyncEnabled,
        int governorOrdinal,
        int visualOrdinal,
        long ratedWatts,
        double outputWatts,
        double rotorHz,
        double busFrequencyHz,
        double busVolts,
        double speedTrimHz,
        double inertia,
        int fuelAmountMb,
        int fuelCapacityMb,
        String lockoutKey
) implements CustomPacketPayload {

    public static final Type<GeneratorSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "generator_sync"));

    public static final StreamCodec<FriendlyByteBuf, GeneratorSyncPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public GeneratorSyncPayload decode(FriendlyByteBuf buf) {
                    return new GeneratorSyncPayload(
                            buf.readBlockPos(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readLong(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readUtf(128)
                    );
                }

                @Override
                public void encode(FriendlyByteBuf buf, GeneratorSyncPayload p) {
                    buf.writeBlockPos(p.pos());
                    buf.writeVarInt(p.familyOrdinal());
                    buf.writeVarInt(p.tierLevel());
                    buf.writeVarInt(p.voltageCode());
                    buf.writeBoolean(p.formed());
                    buf.writeBoolean(p.running());
                    buf.writeBoolean(p.coupled());
                    buf.writeBoolean(p.lotoLocked());
                    buf.writeBoolean(p.autoSyncEnabled());
                    buf.writeVarInt(p.governorOrdinal());
                    buf.writeVarInt(p.visualOrdinal());
                    buf.writeLong(p.ratedWatts());
                    buf.writeDouble(p.outputWatts());
                    buf.writeDouble(p.rotorHz());
                    buf.writeDouble(p.busFrequencyHz());
                    buf.writeDouble(p.busVolts());
                    buf.writeDouble(p.speedTrimHz());
                    buf.writeDouble(p.inertia());
                    buf.writeVarInt(p.fuelAmountMb());
                    buf.writeVarInt(p.fuelCapacityMb());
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
