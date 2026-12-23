package de.mts.syscore.power.platform.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.conduit.PowerCableSpec;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.core.generation.GridFrequencyDynamics;
import de.mts.syscore.power.core.grid.GridCableSegment;
import de.mts.syscore.power.core.grid.GridNetworkSnapshot;
import de.mts.syscore.power.core.grid.GridPowerSink;
import de.mts.syscore.power.core.grid.GridPowerSource;
import de.mts.syscore.power.core.grid.GridTopologyCompressor;
import de.mts.syscore.power.core.grid.MultiVoltageGridSolver;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.renewable.SolarPanelState;
import de.mts.syscore.power.core.renewable.SolarTierSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Targeted regression tests for Milestone 2 pre-audit fixes A1 (galvanic isolation on
 * non-conducting switchboards in dual-master detection) and A2 (side-aware {@code canConnect}
 * enforcement on standalone 230 V conduits).
 */
class Milestone2AuditFixesTest {

    private static GeneratorState coupledIsochronousGenset(int tierLevel) {
        GeneratorState gen = new GeneratorState(
                GeneratorSpec.of(GeneratorFamily.DIESEL_GENSET, tierLevel == 1 ? PowerTiers.PT1 : PowerTiers.PT2));
        gen.addFuelMb(4_000);
        gen.setGovernorMode(GovernorMode.ISOCHRONOUS);
        assertTrue(gen.start());
        gen.setRotorHz(50.0);
        assertTrue(gen.tryCouple(0.0, 0.0));
        return gen;
    }

    @Test
    void nonConductingBusCouplerIsolatesDualIsochronousMastersUntilClosed() {
        PowerGridLockouts.bootstrap();

        NodePos genNodeA = new NodePos(0, 64, 0);
        NodePos couplerNode = new NodePos(5, 64, 0);
        NodePos genNodeB = new NodePos(10, 64, 0);

        List<GridCableSegment> cables = List.of(
                new GridCableSegment(genNodeA, couplerNode, VoltageTier.AC_230V, 15_000L, 0.0, 5),
                new GridCableSegment(couplerNode, genNodeB, VoltageTier.AC_230V, 15_000L, 0.0, 5)
        );

        // 1) OPEN coupler isolates the two island grids.
        GeneratorState genA = coupledIsochronousGenset(1);
        GeneratorState genB = coupledIsochronousGenset(1);
        Map<NodePos, GeneratorState> gensByNode = Map.of(genNodeA, genA, genNodeB, genB);

        CabinetBayState busCoupler = new CabinetBayState(1);
        busCoupler.setRole(CabinetRole.BUS_COUPLER);
        busCoupler.openBreaker();
        assertFalse(busCoupler.isConducting());

        Set<NodePos> blockedOpen = PowerGridNetworkBridge.collectNonConductingNodes(Map.of(couplerNode, busCoupler));
        assertTrue(blockedOpen.contains(couplerNode));
        List<Set<NodePos>> compsOpen = PowerGridNetworkBridge.buildConnectedComponents(
                cables, List.of(), blockedOpen, gensByNode.keySet());
        assertEquals(2, compsOpen.size(), "Open BUS_COUPLER must keep generators in separate components");
        assertEquals(0, new GridFrequencyDynamics().detectAndTripDualIsochronousMasters(compsOpen, gensByNode));
        assertTrue(genA.isCoupled());
        assertTrue(genB.isCoupled());
        assertNull(genA.lockoutReason());
        assertNull(genB.lockoutReason());

        // 2) TRIPPED coupler isolates the two island grids.
        busCoupler.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertFalse(busCoupler.isConducting());
        Set<NodePos> blockedTripped = PowerGridNetworkBridge.collectNonConductingNodes(Map.of(couplerNode, busCoupler));
        assertTrue(blockedTripped.contains(couplerNode));
        List<Set<NodePos>> compsTripped = PowerGridNetworkBridge.buildConnectedComponents(
                cables, List.of(), blockedTripped, gensByNode.keySet());
        assertEquals(2, compsTripped.size(), "Tripped BUS_COUPLER must keep generators in separate components");
        assertEquals(0, new GridFrequencyDynamics().detectAndTripDualIsochronousMasters(compsTripped, gensByNode));
        assertTrue(genA.isCoupled());
        assertTrue(genB.isCoupled());

        // 3) LOTO-locked coupler isolates the two island grids.
        UUID actor = UUID.randomUUID();
        assertTrue(busCoupler.setLotoLocked(true, actor));
        assertFalse(busCoupler.isConducting());
        Set<NodePos> blockedLoto = PowerGridNetworkBridge.collectNonConductingNodes(Map.of(couplerNode, busCoupler));
        assertTrue(blockedLoto.contains(couplerNode));
        List<Set<NodePos>> compsLoto = PowerGridNetworkBridge.buildConnectedComponents(
                cables, List.of(), blockedLoto, gensByNode.keySet());
        assertEquals(2, compsLoto.size(), "LOTO-locked BUS_COUPLER must keep generators in separate components");
        assertEquals(0, new GridFrequencyDynamics().detectAndTripDualIsochronousMasters(compsLoto, gensByNode));
        assertTrue(genA.isCoupled());
        assertTrue(genB.isCoupled());

        // 4) Closing the healthy unlocked coupler merges both islands and trips BOTH masters.
        assertTrue(busCoupler.setLotoLocked(false, actor));
        busCoupler.clearLockout();
        assertTrue(busCoupler.closeBreaker());
        assertTrue(busCoupler.isConducting());

        Set<NodePos> blockedClosed = PowerGridNetworkBridge.collectNonConductingNodes(Map.of(couplerNode, busCoupler));
        assertTrue(blockedClosed.isEmpty());
        List<Set<NodePos>> compsClosed = PowerGridNetworkBridge.buildConnectedComponents(
                cables, List.of(), blockedClosed, gensByNode.keySet());
        assertEquals(1, compsClosed.size(), "Closed BUS_COUPLER must merge both generator islands");
        assertEquals(2, new GridFrequencyDynamics().detectAndTripDualIsochronousMasters(compsClosed, gensByNode));
        assertFalse(genA.isCoupled());
        assertFalse(genB.isCoupled());
        assertEquals(PowerGridLockouts.DUAL_MASTER_CONFLICT, genA.lockoutReason());
        assertEquals(PowerGridLockouts.DUAL_MASTER_CONFLICT, genB.lockoutReason());
    }

    private static IPowerEndpoint endpoint(VoltageTier tier, long maxWatts, java.util.function.Predicate<Direction> sideRule) {
        return new IPowerEndpoint() {
            @Override
            public VoltageTier voltageTier() {
                return tier;
            }

            @Override
            public boolean canConnect(Direction side) {
                return sideRule.test(side);
            }

            @Override
            public boolean isConducting() {
                return true;
            }

            @Override
            public long maxRatedWatts() {
                return maxWatts;
            }

            @Override
            public long currentLoadWatts() {
                return 0L;
            }
        };
    }

    private static double solveSolarDelivery(BlockPos solarPos, BlockPos loadPos, Set<BlockPos> conduits, BlockPos start) {
        IPowerEndpoint solarEp = endpoint(VoltageTier.AC_230V, 750L, side -> side != Direction.UP);
        IPowerEndpoint loadEp = endpoint(VoltageTier.AC_230V, 15_000L, side -> true);
        Map<BlockPos, IPowerEndpoint> seeds = Map.of(solarPos, solarEp, loadPos, loadEp);

        PowerCableSpec cable230 = LegacyCoreTrayNbtReader.DEFAULT_230V_SPEC;
        GridTopologyCompressor.Builder compressor = GridTopologyCompressor.builder(VoltageTier.AC_230V);
        Set<BlockPos> visited = new HashSet<>();
        visited.add(start);
        PowerGridNetworkBridge.traceStandaloneConduitGraph(
                start,
                cable230,
                pos -> true,
                conduits::contains,
                seeds,
                pos -> false,
                null,
                visited,
                compressor);
        List<GridCableSegment> segments = compressor.compress();

        SolarPanelState solarState = new SolarPanelState(SolarTierSpec.byTier(1));
        solarState.stepEnvironment(true, 1.0, false, false, 64);
        assertTrue(solarState.availableOutputWatts() > 0.0);

        double[] delivered = {0.0};
        GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                .addCables(segments)
                .addSource(GridPowerSource.ofSolarPanel(
                        "solar_t1",
                        new NodePos(solarPos.getX(), solarPos.getY(), solarPos.getZ()),
                        solarState,
                        v -> {
                        }))
                .addSink(GridPowerSink.ofConsumer(
                        "load_230v",
                        new NodePos(loadPos.getX(), loadPos.getY(), loadPos.getZ()),
                        VoltageTier.AC_230V,
                        500L,
                        true,
                        Integer.MAX_VALUE,
                        (demanded, watts, volts, energized, n1) -> delivered[0] = watts))
                .build();
        new MultiVoltageGridSolver().solve(snapshot);
        return delivered[0];
    }

    @Test
    void standalone230vConduitRejectsBlockedSolarTopFaceAndCouplesAllowedSides() {
        BlockPos solarPos = new BlockPos(0, 64, 0);
        BlockPos loadPos = new BlockPos(2, 65, 0);

        // 1) Blocked glass top face (Direction.UP): conduit sits at (0, 65, 0) -> MUST NOT couple.
        Set<BlockPos> topConduits = Set.of(new BlockPos(0, 65, 0), new BlockPos(1, 65, 0));
        double deliveredTop = solveSolarDelivery(solarPos, loadPos, topConduits, new BlockPos(0, 65, 0));
        assertEquals(0.0, deliveredTop, 1e-6,
                "Standalone 230 V cable must NOT couple to blocked Direction.UP glass face of solar_panel_t1");

        // 2) Allowed EAST side face: conduit touches (1, 64, 0) -> MUST couple and deliver full 500 W.
        Set<BlockPos> eastConduits = Set.of(new BlockPos(1, 64, 0), new BlockPos(1, 65, 0));
        double deliveredEast = solveSolarDelivery(solarPos, loadPos, eastConduits, new BlockPos(1, 64, 0));
        assertEquals(500.0, deliveredEast, 1e-6,
                "Standalone 230 V cable must couple to allowed EAST side face of solar_panel_t1");

        // 3) Allowed DOWN junction face: conduit touches (0, 63, 0) -> (1, 63, 0) -> (1, 64, 0) -> (1, 65, 0) -> load.
        Set<BlockPos> downConduits = Set.of(
                new BlockPos(0, 63, 0),
                new BlockPos(1, 63, 0),
                new BlockPos(2, 63, 0),
                new BlockPos(2, 64, 0));
        double deliveredDown = solveSolarDelivery(solarPos, loadPos, downConduits, new BlockPos(0, 63, 0));
        assertEquals(500.0, deliveredDown, 1e-6,
                "Standalone 230 V cable must couple to allowed DOWN conduit box of solar_panel_t1");
    }
}
