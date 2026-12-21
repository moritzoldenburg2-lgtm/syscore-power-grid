package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.power.core.protection.EStopCircuit;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Platform-side bridge between the emergency stop pillar block entities and the pure-Java
 * {@link EStopCircuit}. Keeps the circuit instance per level and couples switchboards
 * into the pillar zone (explicit coupling list or adjacent zone coupling).
 */
public final class PowerEStopBridge {

    private static final Map<Level, EStopCircuit> CIRCUITS = new ConcurrentHashMap<>();

    private PowerEStopBridge() {
    }

    /** Returns (and lazily creates) the E-Stop circuit of a level. */
    public static EStopCircuit circuitOf(Level level) {
        return CIRCUITS.computeIfAbsent(level, l -> new EStopCircuit());
    }

    /** Clears all per-level circuits (called on ServerStoppingEvent; no stale Level refs). */
    public static void clearAll() {
        CIRCUITS.clear();
    }

    /** Couples a switchboard position into the zone of the pillar at {@code pillarPos}. */
    public static void couple(Level level, BlockPos pillarPos, BlockPos switchPos) {
        NodePos pillar = toNode(pillarPos);
        NodePos switchNode = toNode(switchPos);
        EStopCircuit circuit = circuitOf(level);
        de.mts.syscore.power.core.cabinet.CabinetBayState bay = null;
        if (level.getBlockEntity(switchPos) instanceof SwitchboardBlockEntity be) {
            bay = be.bay();
        }
        circuit.couple(pillar, switchNode, bay);
        if (level.getBlockEntity(pillarPos) instanceof EStopPillarBlockEntity pillarBe) {
            pillarBe.couple(switchPos);
        }
    }

    /** Removes a switchboard from all E-Stop zones. */
    public static void decouple(Level level, BlockPos switchPos) {
        circuitOf(level).decouple(toNode(switchPos));
    }

    /**
     * Triggers the E-Stop of the pillar at {@code pillarPos}: trips all coupled bays with
     * {@code E_STOP} and syncs their visual BlockStates.
     *
     * @return the number of tripped bays
     */
    public static int trigger(Level level, BlockPos pillarPos, EStopPillarBlockEntity pillar) {
        EStopCircuit circuit = circuitOf(level);
        // Ensure the zone exists and includes the persisted coupling list.
        EStopCircuit.Zone zone = circuit.zoneOf(toNode(pillarPos));
        for (BlockPos switchPos : pillar.coupledSwitches()) {
            de.mts.syscore.power.core.cabinet.CabinetBayState bay = null;
            if (level.getBlockEntity(switchPos) instanceof SwitchboardBlockEntity be) {
                bay = be.bay();
            }
            zone.couple(toNode(switchPos), bay);
        }
        int tripped = circuit.trigger(toNode(pillarPos));
        // Sync visuals of the coupled switchboards.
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