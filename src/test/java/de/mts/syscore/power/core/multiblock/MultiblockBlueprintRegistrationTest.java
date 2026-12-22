package de.mts.syscore.power.core.multiblock;

import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.multiblock.ArGhostState;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockBlueprintRegistry;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.PatternRequirement;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MultiblockBlueprintRegistrationTest {

    @Test
    void allTwentyEightBlueprintsHaveUniqueIdsValidDimensionsAndControllerAtOrigin() {
        assertEquals(28, PowerMultiblockBlueprints.all().size());

        MultiblockBlueprintRegistry reg = new MultiblockBlueprintRegistry();
        PowerMultiblockBlueprints.registerAll(reg);
        // Second call must be idempotent
        PowerMultiblockBlueprints.registerAll(reg);
        assertEquals(28, reg.all().size());

        Set<Key> seen = new HashSet<>();
        for (IMultiblockBlueprint bp : PowerMultiblockBlueprints.all()) {
            assertEquals("syscore_power", bp.id().namespace());
            assertTrue(seen.add(bp.id()), "Duplicate blueprint id: " + bp.id());
            MultiblockPattern pat = bp.pattern();
            assertTrue(pat.getWidthX() >= 3 && pat.getHeightY() >= 3 && pat.getDepthZ() >= 3);
            assertFalse(pat.getRequirements().isEmpty());

            boolean hasOriginController = pat.getRequirements().stream()
                    .anyMatch(r -> r.isController() && r.relativeOffset().equals(new NodePos(0, 0, 0)));
            assertTrue(hasOriginController, "Missing controller at (0,0,0) in " + bp.id());
        }
    }

    @Test
    void transformerValidatorAndArProviderEnforceBushingTierAndDistinctVoltages() {
        IMultiblockBlueprint bp = PowerMultiblockBlueprints.transformer(4); // PT4 max 20 kV
        NodePos origin = new NodePos(10, 64, 20);
        Map<NodePos, String> world = new HashMap<>();
        for (var e : bp.pattern().resolveWorldPositions(origin, DirectionAxis.NORTH).entrySet()) {
            world.put(e.getKey(), e.getValue().displayBlockId());
        }

        // Complete valid PT4 (1 kV / 20 kV)
        var ok = bp.validator().validate(bp.pattern(), origin, DirectionAxis.NORTH,
                p -> world.getOrDefault(p, "minecraft:air"));
        assertTrue(ok.valid());

        // Missing block invalidates structure
        NodePos secBushing = PowerMultiblockBlueprints.addOffset(origin,
                PowerMultiblockBlueprints.secondaryBushingOffset(4));
        String saved = world.remove(secBushing);
        assertFalse(bp.validator().validate(bp.pattern(), origin, DirectionAxis.NORTH,
                p -> world.getOrDefault(p, "minecraft:air")).valid());
        world.put(secBushing, saved);

        // Over-tier bushing (380 kV on PT4) rejected
        world.put(secBushing, PowerMultiblockBlueprints.BUSHING_380KV);
        assertFalse(bp.validator().validate(bp.pattern(), origin, DirectionAxis.NORTH,
                p -> world.getOrDefault(p, "minecraft:air")).valid());

        // Duplicate primary == secondary voltage rejected by validator AND flagged WRONG in AR provider
        world.put(secBushing, PowerMultiblockBlueprints.BUSHING_1KV);
        var dupRes = bp.validator().validate(bp.pattern(), origin, DirectionAxis.NORTH,
                p -> world.getOrDefault(p, "minecraft:air"));
        assertFalse(dupRes.valid());
        assertTrue(dupRes.wrongBlockPositions().containsKey(secBushing));

        var ghosts = bp.arBuildProvider().ghostBlocks(bp, origin, DirectionAxis.NORTH,
                p -> world.getOrDefault(p, "minecraft:air"));
        assertTrue(ghosts.stream().anyMatch(g -> g.pos().equals(secBushing) && g.state() == ArGhostState.WRONG));
    }

    @Test
    void feConverterPatternMatchesAllWorldBlocks() {
        IMultiblockBlueprint bp = PowerMultiblockBlueprints.converter(6);
        NodePos origin = new NodePos(0, 70, 0);
        Map<NodePos, String> world = new HashMap<>();
        for (var e : bp.pattern().resolveWorldPositions(origin, DirectionAxis.EAST).entrySet()) {
            PatternRequirement r = e.getValue();
            world.put(e.getKey(), r.displayBlockId());
        }
        assertTrue(bp.validator().validate(bp.pattern(), origin, DirectionAxis.EAST,
                p -> world.getOrDefault(p, "minecraft:air")).valid());
    }

    @Test
    void phase4TurbineBessAndSmesPatternsValidateCleanly() {
        for (IMultiblockBlueprint bp : java.util.List.of(
                PowerMultiblockBlueprints.syncTurbine(3),
                PowerMultiblockBlueprints.syncTurbine(6),
                PowerMultiblockBlueprints.bess(4),
                PowerMultiblockBlueprints.bess(6),
                PowerMultiblockBlueprints.smes(7),
                PowerMultiblockBlueprints.smes(8))) {
            NodePos origin = new NodePos(4, 65, -4);
            Map<NodePos, String> world = new HashMap<>();
            for (var e : bp.pattern().resolveWorldPositions(origin, DirectionAxis.SOUTH).entrySet()) {
                world.put(e.getKey(), e.getValue().displayBlockId());
            }
            assertTrue(bp.validator().validate(bp.pattern(), origin, DirectionAxis.SOUTH,
                    p -> world.getOrDefault(p, "minecraft:air")).valid(),
                    "Pattern failed validation: " + bp.id());
        }
    }

    @Test
    void phase5LargeWindTurbinePatternsValidateCleanly() {
        for (int lvl = 3; lvl <= 5; lvl++) {
            IMultiblockBlueprint bp = PowerMultiblockBlueprints.largeWindTurbine(lvl);
            assertEquals(3, bp.pattern().getWidthX());
            assertEquals(5, bp.pattern().getHeightY());
            assertEquals(3, bp.pattern().getDepthZ());
            NodePos origin = new NodePos(-6, 80, 12);
            Map<NodePos, String> world = new HashMap<>();
            for (var e : bp.pattern().resolveWorldPositions(origin, DirectionAxis.WEST).entrySet()) {
                world.put(e.getKey(), e.getValue().displayBlockId());
            }
            assertTrue(bp.validator().validate(bp.pattern(), origin, DirectionAxis.WEST,
                    p -> world.getOrDefault(p, "minecraft:air")).valid(),
                    "Pattern failed validation: " + bp.id());
        }
    }
}
