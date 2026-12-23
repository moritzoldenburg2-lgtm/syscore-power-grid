package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.conduit.PowerCableSpec;
import net.minecraft.core.Direction;

import java.util.List;
import java.util.Objects;

/**
 * Low-allocation capability view exposing occupied power cable lanes inside a cable tray
 * without serializing full BlockEntity NBT.
 */
@ApiStatus.Stable
public interface ICableTrayPowerView {

    int disconnectedSidesMask();

    List<LaneView> powerLanes();

    record LaneView(
            int slot,
            PowerCableSpec spec,
            int connectionMask,
            int packedNeighborSlots,
            boolean hasSpliceMuffe
    ) {
        public LaneView {
            Objects.requireNonNull(spec, "spec");
            connectionMask &= 0x3F;
        }

        public boolean isSideOpen(Direction dir, int disconnectedMask) {
            return (disconnectedMask & (1 << dir.get3DDataValue())) == 0;
        }

        public boolean isConnectedOn(Direction dir) {
            return (connectionMask & (1 << dir.get3DDataValue())) != 0;
        }

        public int neighborSlot(Direction dir) {
            return (packedNeighborSlots >>> (dir.get3DDataValue() * 4)) & 0xF;
        }

        public boolean isExternalExit(Direction dir, int disconnectedMask) {
            return isSideOpen(dir, disconnectedMask) && isConnectedOn(dir) && neighborSlot(dir) >= 8;
        }

        public boolean canDockOpenEnd(Direction dir, int disconnectedMask) {
            return isSideOpen(dir, disconnectedMask) && (Integer.bitCount(connectionMask) < 2 || hasSpliceMuffe);
        }
    }
}
