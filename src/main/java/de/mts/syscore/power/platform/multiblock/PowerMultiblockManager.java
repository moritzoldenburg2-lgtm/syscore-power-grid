package de.mts.syscore.power.platform.multiblock;

import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.StructureIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-driven, zero-polling multiblock structure tracker (per dimension, server-side only).
 * Uses {@link StructureIndex} bounding boxes so normal ticks perform zero block scans.
 */
public final class PowerMultiblockManager {

    /** Contract implemented by transformer and FE converter controller block entities. */
    public interface IMultiblockController {
        BlockPos controllerPos();

        MultiblockPattern pattern();

        DirectionAxis facingAxis();

        void revalidateStructure();
    }

    private static final class DimensionStructures {
        final StructureIndex index = new StructureIndex();
        final ConcurrentHashMap<BlockPos, IMultiblockController> controllers = new ConcurrentHashMap<>();
        final Set<BlockPos> pendingControllerRevalidations = ConcurrentHashMap.newKeySet();
        final Set<BlockPos> pendingChangedPositions = ConcurrentHashMap.newKeySet();
    }

    private static final ConcurrentHashMap<ResourceKey<Level>, DimensionStructures> DIMENSIONS =
            new ConcurrentHashMap<>();

    private static volatile boolean bootstrapped;

    private PowerMultiblockManager() {
    }

    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        NeoForge.EVENT_BUS.addListener(PowerMultiblockManager::onBlockPlaced);
        NeoForge.EVENT_BUS.addListener(PowerMultiblockManager::onBlockBroken);
        NeoForge.EVENT_BUS.addListener(PowerMultiblockManager::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(PowerMultiblockManager::onServerStopping);
    }

    private static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            DimensionStructures dim = DIMENSIONS.get(level.dimension());
            if (dim != null && !dim.controllers.isEmpty()) {
                dim.pendingChangedPositions.add(event.getPos().immutable());
            }
        }
    }

    private static void onBlockBroken(BreakBlockEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            DimensionStructures dim = DIMENSIONS.get(level.dimension());
            if (dim != null && !dim.controllers.isEmpty()) {
                dim.pendingChangedPositions.add(event.getPos().immutable());
            }
        }
    }

    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            DimensionStructures dim = DIMENSIONS.get(level.dimension());
            if (dim != null && !dim.controllers.isEmpty()) {
                dim.pendingChangedPositions.add(event.getPos().immutable());
            }
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        clearAll();
    }

    public static void clearAll() {
        DIMENSIONS.clear();
    }

    public static DirectionAxis toDirectionAxis(Direction facing) {
        return switch (facing) {
            case SOUTH -> DirectionAxis.SOUTH;
            case EAST -> DirectionAxis.EAST;
            case WEST -> DirectionAxis.WEST;
            case UP -> DirectionAxis.UP;
            case DOWN -> DirectionAxis.DOWN;
            case NORTH -> DirectionAxis.NORTH;
        };
    }

    public static NodePos toNodePos(BlockPos pos) {
        return new NodePos(pos.getX(), pos.getY(), pos.getZ());
    }

    public static BlockPos toBlockPos(NodePos node) {
        return new BlockPos(node.x(), node.y(), node.z());
    }

    public static void registerController(Level level, IMultiblockController controller) {
        if (level == null || level.isClientSide() || controller == null) {
            return;
        }
        DimensionStructures dim = DIMENSIONS.computeIfAbsent(level.dimension(), d -> new DimensionStructures());
        BlockPos pos = controller.controllerPos().immutable();
        synchronized (dim.index) {
            dim.index.registerStructure(toNodePos(pos), controller.pattern(), controller.facingAxis());
        }
        dim.controllers.put(pos, controller);
        dim.pendingControllerRevalidations.add(pos);
    }

    public static void unregisterController(Level level, BlockPos pos) {
        if (level == null || level.isClientSide() || pos == null) {
            return;
        }
        DimensionStructures dim = DIMENSIONS.get(level.dimension());
        if (dim == null) {
            return;
        }
        synchronized (dim.index) {
            dim.index.unregisterStructure(toNodePos(pos));
        }
        dim.controllers.remove(pos);
        dim.pendingControllerRevalidations.remove(pos);
    }

    /** Immediately notifies any controllers whose bounding box contains {@code changedPos}. */
    public static void notifyBlockChanged(Level level, BlockPos changedPos) {
        if (level == null || level.isClientSide() || changedPos == null) {
            return;
        }
        DimensionStructures dim = DIMENSIONS.get(level.dimension());
        if (dim == null || dim.controllers.isEmpty()) {
            return;
        }
        Set<NodePos> affected;
        synchronized (dim.index) {
            affected = dim.index.findAffectedControllers(toNodePos(changedPos));
        }
        for (NodePos node : affected) {
            dim.pendingControllerRevalidations.add(toBlockPos(node));
        }
    }

    /** Flushes queued one-shot validations triggered by placement/break/load events. */
    public static void flushPending(MinecraftServer server) {
        if (DIMENSIONS.isEmpty()) {
            return;
        }
        for (var entry : DIMENSIONS.entrySet()) {
            DimensionStructures dim = entry.getValue();
            if (dim.pendingChangedPositions.isEmpty() && dim.pendingControllerRevalidations.isEmpty()) {
                continue;
            }
            if (!dim.pendingChangedPositions.isEmpty()) {
                List<BlockPos> changed = new ArrayList<>(dim.pendingChangedPositions);
                dim.pendingChangedPositions.removeAll(changed);
                synchronized (dim.index) {
                    for (BlockPos bp : changed) {
                        for (NodePos node : dim.index.findAffectedControllers(toNodePos(bp))) {
                            dim.pendingControllerRevalidations.add(toBlockPos(node));
                        }
                    }
                }
            }
            if (!dim.pendingControllerRevalidations.isEmpty()) {
                List<BlockPos> toValidate = new ArrayList<>(dim.pendingControllerRevalidations);
                dim.pendingControllerRevalidations.removeAll(toValidate);
                for (BlockPos ctrlPos : toValidate) {
                    IMultiblockController ctrl = dim.controllers.get(ctrlPos);
                    if (ctrl != null) {
                        ctrl.revalidateStructure();
                    }
                }
            }
        }
    }
}
