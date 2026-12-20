package de.mts.syscore.power.platform.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import de.mts.syscore.power.SysCorePowerConstants;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -&gt; client sync payload carrying the full switchboard HMI snapshot.
 * <p>
 * The snapshot is the 17-field logical array of
 * {@code SwitchboardMenu#getSnapshot()} (longs/doubles already split into
 * low/high ints), plus the list of installed terminal module ids.
 */
public record SwitchboardSyncPayload(int[] snapshot, List<String> modules, int tierLevel,
                                     net.minecraft.core.BlockPos pos) implements CustomPacketPayload {

    // createType(String) setzt Default-Namespace "minecraft" -> forbidden domain.
    // Expliziter Identifier mit eigener Domain noetig (Type ist ein public Record).
    public static final CustomPacketPayload.Type<SwitchboardSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(
                            SysCorePowerConstants.MOD_ID, "switchboard_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SwitchboardSyncPayload> CODEC =
            StreamCodec.of(SwitchboardSyncPayload::encode, SwitchboardSyncPayload::decode);

    public static void encode(FriendlyByteBuf buf, SwitchboardSyncPayload payload) {
        int[] snapshot = payload.snapshot() == null ? new int[0] : payload.snapshot();
        buf.writeVarInt(snapshot.length);
        for (int value : snapshot) {
            buf.writeVarInt(value);
        }
        List<String> modules = payload.modules() == null ? List.of() : payload.modules();
        buf.writeVarInt(modules.size());
        for (String module : modules) {
            buf.writeUtf(module);
        }
        buf.writeVarInt(payload.tierLevel());
        buf.writeBlockPos(payload.pos() == null ? net.minecraft.core.BlockPos.ZERO : payload.pos());
    }

    public static SwitchboardSyncPayload decode(FriendlyByteBuf buf) {
        int length = buf.readVarInt();
        int[] snapshot = new int[length];
        for (int i = 0; i < length; i++) {
            snapshot[i] = buf.readVarInt();
        }
        int moduleCount = buf.readVarInt();
        List<String> modules = new ArrayList<>(moduleCount);
        for (int i = 0; i < moduleCount; i++) {
            modules.add(buf.readUtf());
        }
        int tierLevel = buf.readVarInt();
        net.minecraft.core.BlockPos pos = buf.readBlockPos();
        return new SwitchboardSyncPayload(snapshot, modules, tierLevel, pos);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}