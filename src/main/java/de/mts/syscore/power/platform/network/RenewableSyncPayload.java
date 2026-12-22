package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> Client live telemetry snapshot for solar panels and wind turbines. */
public record RenewableSyncPayload(
        BlockPos pos,
        RenewableKind kind,
        int tierLevel,
        int voltageVolts,
        boolean formed,
        boolean enabled,
        boolean stormBrakeEnabled,
        boolean lotoLocked,
        boolean skyAccess,
        boolean rotorClear,
        int hubAltitudeY,
        double effectiveFactor,
        double rotorRpm,
        double nominalRpm,
        double maxSafeRpm,
        double availableWatts,
        double suppliedWatts,
        long nominalWatts,
        double inertia,
        double busVolts,
        double busFrequencyHz,
        String lockoutReasonPath,
        int visualStateOrdinal
) implements CustomPacketPayload {

    public static final Type<RenewableSyncPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "renewable_sync"));

    public static final StreamCodec<FriendlyByteBuf, RenewableSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RenewableSyncPayload decode(FriendlyByteBuf buf) {
                    BlockPos pos = buf.readBlockPos();
                    RenewableKind kind = RenewableKind.byId(buf.readVarInt());
                    int tierLevel = buf.readVarInt();
                    int voltageVolts = buf.readVarInt();
                    int flags = buf.readUnsignedByte();
                    int hubAltitudeY = buf.readVarInt();
                    double effectiveFactor = buf.readDouble();
                    double rotorRpm = buf.readDouble();
                    double nominalRpm = buf.readDouble();
                    double maxSafeRpm = buf.readDouble();
                    double availableWatts = buf.readDouble();
                    double suppliedWatts = buf.readDouble();
                    long nominalWatts = buf.readLong();
                    double inertia = buf.readDouble();
                    double busVolts = buf.readDouble();
                    double busFrequencyHz = buf.readDouble();
                    String lockoutPath = buf.readUtf();
                    int visualOrdinal = buf.readVarInt();
                    return new RenewableSyncPayload(
                            pos, kind, tierLevel, voltageVolts,
                            (flags & 0x01) != 0,
                            (flags & 0x02) != 0,
                            (flags & 0x04) != 0,
                            (flags & 0x08) != 0,
                            (flags & 0x10) != 0,
                            (flags & 0x20) != 0,
                            hubAltitudeY, effectiveFactor, rotorRpm, nominalRpm, maxSafeRpm,
                            availableWatts, suppliedWatts, nominalWatts, inertia,
                            busVolts, busFrequencyHz, lockoutPath, visualOrdinal);
                }

                @Override
                public void encode(FriendlyByteBuf buf, RenewableSyncPayload p) {
                    buf.writeBlockPos(p.pos);
                    buf.writeVarInt(p.kind.id());
                    buf.writeVarInt(p.tierLevel);
                    buf.writeVarInt(p.voltageVolts);
                    int flags = (p.formed ? 0x01 : 0)
                            | (p.enabled ? 0x02 : 0)
                            | (p.stormBrakeEnabled ? 0x04 : 0)
                            | (p.lotoLocked ? 0x08 : 0)
                            | (p.skyAccess ? 0x10 : 0)
                            | (p.rotorClear ? 0x20 : 0);
                    buf.writeByte(flags);
                    buf.writeVarInt(p.hubAltitudeY);
                    buf.writeDouble(p.effectiveFactor);
                    buf.writeDouble(p.rotorRpm);
                    buf.writeDouble(p.nominalRpm);
                    buf.writeDouble(p.maxSafeRpm);
                    buf.writeDouble(p.availableWatts);
                    buf.writeDouble(p.suppliedWatts);
                    buf.writeLong(p.nominalWatts);
                    buf.writeDouble(p.inertia);
                    buf.writeDouble(p.busVolts);
                    buf.writeDouble(p.busFrequencyHz);
                    buf.writeUtf(p.lockoutReasonPath != null ? p.lockoutReasonPath : "");
                    buf.writeVarInt(p.visualStateOrdinal);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
