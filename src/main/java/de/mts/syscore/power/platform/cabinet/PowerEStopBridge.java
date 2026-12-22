package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.protection.EStopCircuit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Platform-side bridge between the emergency stop pillar block entities and the pure-Java
 * {@link EStopCircuit}. Keeps the circuit instance per dimension ({@link ResourceKey})
 * and couples connected switchboard rows (max 16 blocks) into the pillar zone.
 */
public final class PowerEStopBridge {

    /** Maximum number of connected switchboard bays coupled by one flood-fill. */
    public static final int MAX_COUPLED_ROW = 16;

    private static final Map<ResourceKey<Level>, EStopCircuit> CIRCUITS = new ConcurrentHashMap<>();

    private PowerEStopBridge() {
    }

    /** Returns (and lazily creates) the E-Stop circuit of a dimension. */
    public static EStopCircuit circuitOf(Level level) {
        return CIRCUITS.computeIfAbsent(level.dimension(), d -> new EStopCircuit());
    }

    /** Clears all per-dimension circuits (called on ServerStoppingEvent). */
    public static void clearAll() {
        CIRCUITS.clear();
    }

    /**
     * Couples the switchboard at {@code switchPos} and all directly horizontally connected
     * switchboard bays sharing the same {@code FACING} (up to {@value #MAX_COUPLED_ROW} blocks)
     * into the zone of the pillar at {@code pillarPos}.
     */
    public static void couple(Level level, BlockPos pillarPos, BlockPos switchPos) {
        if (level == null || level.isClientSide()) {
            return;
        }
        NodePos pillar = toNode(pillarPos);
        EStopCircuit circuit = circuitOf(level);
        EStopPillarBlockEntity pillarBe = level.getBlockEntity(pillarPos) instanceof EStopPillarBlockEntity p
                ? p : null;

        BlockState startState = level.getBlockState(switchPos);
        if (!(startState.getBlock() instanceof SwitchboardBlock)) {
            coupleSingle(level, circuit, pillar, pillarBe, switchPos);
            return;
        }

        Direction rowFacing = startState.getValue(SwitchboardBlock.FACING);
        Queue<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        BlockPos start = switchPos.immutable();
        queue.add(start);
        visited.add(start);

        while (!queue.isEmpty() && visited.size() <= MAX_COUPLED_ROW) {
            BlockPos current = queue.poll();
            coupleSingle(level, circuit, pillar, pillarBe, current);
            if (visited.size() >= MAX_COUPLED_ROW) {
                continue;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = current.relative(side).immutable();
                if (visited.contains(next) || visited.size() >= MAX_COUPLED_ROW) {
                    continue;
                }
                BlockState nextState = level.getBlockState(next);
                if (nextState.getBlock() instanceof SwitchboardBlock
                        && nextState.getValue(SwitchboardBlock.FACING) == rowFacing) {
                    visited.add(next);
                    queue.add(next);
                }
            }
        }
    }

    private static void coupleSingle(Level level, EStopCircuit circuit, NodePos pillar,
                                     EStopPillarBlockEntity pillarBe, BlockPos switchPos) {
        CabinetBayState bay = level.getBlockEntity(switchPos) instanceof SwitchboardBlockEntity be
                ? be.bay() : null;
        circuit.couple(pillar, toNode(switchPos), bay);
        if (pillarBe != null) {
            pillarBe.couple(switchPos);
        }
    }

    /** Removes a switchboard from all E-Stop zones in its dimension. */
    public static void decouple(Level level, BlockPos switchPos) {
        if (level == null || level.isClientSide()) {
            return;
        }
        circuitOf(level).decouple(toNode(switchPos));
    }

    /**
     * Triggers the E-Stop of the pillar at {@code pillarPos}: trips all coupled bays with
     * {@code E_STOP} and syncs their visual BlockStates.
     *
     * @return the number of tripped bays
     */
    public static int trigger(Level level, BlockPos pillarPos, EStopPillarBlockEntity pillar) {
        if (level == null || level.isClientSide()) {
            return 0;
        }
        EStopCircuit circuit = circuitOf(level);
        EStopCircuit.Zone zone = circuit.zoneOf(toNode(pillarPos));
        for (BlockPos switchPos : pillar.coupledSwitches()) {
            CabinetBayState bay = level.getBlockEntity(switchPos) instanceof SwitchboardBlockEntity be
                    ? be.bay() : null;
            zone.couple(toNode(switchPos), bay);
        }
        int tripped = circuit.trigger(toNode(pillarPos));
        for (BlockPos switchPos : pillar.coupledSwitches()) {
            if (level.getBlockEntity(switchPos) instanceof SwitchboardBlockEntity be) {
                be.markDirtyAndSync();
            }
        }
        return tripped;
    }

    private static NodePos toNode(BlockPos pos) {
        return new NodePos(pos.getX(), pos.getY(), pos.getZ());
    }
}