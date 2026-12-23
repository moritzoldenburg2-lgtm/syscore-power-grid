package de.mts.syscore.power.platform.grid;

import de.mts.syscore.api.conduit.CableTrayRegistry;
import de.mts.syscore.api.conduit.PowerCableSpec;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.api.platform.ICableTrayPowerView;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Fallback {@link ICableTrayPowerView} reader for {@code syscore-core:1.0.0} cable trays
 * that do not yet expose {@code SysCorePowerCapabilities.CABLE_TRAY_VIEW}.
 *
 * <p>Reads only the public NBT serialization schema of {@code syscore:cable_tray}
 * ({@code DisconnectedSides}, {@code StrandMedia_<i>}, {@code StrandCable_<i>},
 * {@code StrandMask_<i>}, {@code StrandNb_<i>}, {@code StrandMuffe_<i>}).
 */
final class LegacyCoreTrayNbtReader {

    static final Identifier POWER_CABLE_230V_ID = Identifier.fromNamespaceAndPath("syscore", "power_cable_230v");
    static final PowerCableSpec DEFAULT_230V_SPEC =
            new PowerCableSpec(VoltageTier.AC_230V, 15_000L, 0.002, 0x3B8DF8, false);
    private static final int MAX_TRAY_SLOTS = 8;

    private LegacyCoreTrayNbtReader() {
    }

    static @Nullable ICableTrayPowerView read(ServerLevel level, BlockPos trayPos) {
        BlockEntity be = level.getBlockEntity(trayPos);
        if (be == null) {
            return null;
        }
        CompoundTag tag = be.saveWithoutMetadata(level.registryAccess());
        int disconnected = tag.getIntOr("DisconnectedSides", 0) & 0x3F;
        java.util.List<ICableTrayPowerView.LaneView> lanes = new java.util.ArrayList<>();
        for (int slot = 0; slot < MAX_TRAY_SLOTS; slot++) {
            String media = tag.getStringOr("StrandMedia_" + slot, "");
            if (!"POWER_230V".equals(media)) {
                continue;
            }
            String cableIdStr = tag.getStringOr("StrandCable_" + slot, "");
            Identifier cableId = cableIdStr.isEmpty() ? POWER_CABLE_230V_ID : Identifier.tryParse(cableIdStr);
            PowerCableSpec spec = cableId == null
                    ? DEFAULT_230V_SPEC
                    : CableTrayRegistry.getPowerCable(cableId).orElse(DEFAULT_230V_SPEC);
            int mask = tag.getIntOr("StrandMask_" + slot, 0) & 0x3F;
            int packedNb = tag.getIntOr("StrandNb_" + slot, 0xFFFFFF);
            boolean hasMuffe = tag.getBooleanOr("StrandMuffe_" + slot, false);
            lanes.add(new ICableTrayPowerView.LaneView(slot, spec, mask, packedNb, hasMuffe));
        }
        final int discMask = disconnected;
        final java.util.List<ICableTrayPowerView.LaneView> immutable = java.util.List.copyOf(lanes);
        return new ICableTrayPowerView() {
            @Override
            public int disconnectedSidesMask() {
                return discMask;
            }

            @Override
            public java.util.List<LaneView> powerLanes() {
                return immutable;
            }
        };
    }
}
