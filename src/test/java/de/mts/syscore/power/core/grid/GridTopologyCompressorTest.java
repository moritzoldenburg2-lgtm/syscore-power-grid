package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.protection.N1RedundancyAnalyzer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GridTopologyCompressorTest {

    @Test
    void compresses100NodeLinearChainToSingleEdgeWithExactLoss() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos dst = new NodePos(101, 64, 0);
        double lossPerBlock = 0.002;
        long maxWatts = 15_000L;

        GridTopologyCompressor.Builder builder = GridTopologyCompressor.builder(VoltageTier.AC_230V);
        NodePos prev = GridTopologyCompressor.virtualJunctionPos(1, 64, 0, 0);
        builder.addDockingEdge(src, prev, maxWatts, lossPerBlock, 0.5);
        for (int i = 2; i <= 100; i++) {
            NodePos cur = GridTopologyCompressor.virtualJunctionPos(i, 64, 0, 0);
            builder.addConduitEdge(prev, cur, maxWatts, lossPerBlock, 1.0);
            prev = cur;
        }
        builder.addDockingEdge(dst, prev, maxWatts, lossPerBlock, 0.5);

        List<GridCableSegment> compressed = builder.compress();
        assertEquals(1, compressed.size());
        GridCableSegment seg = compressed.get(0);
        assertEquals(100.0, seg.effectiveLengthBlocks(), 1e-9);
        assertEquals(Math.pow(1.0 - lossPerBlock, 100.0), seg.transmissionFactor(), 1e-12);
        assertEquals(maxWatts, seg.maxWatts());

        // Solve power flow across the compressed edge and verify far-end loss matches (1-loss)^100.
        AtomicReference<Double> delivered = new AtomicReference<>(0.0);
        GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                .addCables(compressed)
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_230V; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 10_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .addSink(GridPowerSink.ofConsumer("dst", dst, VoltageTier.AC_230V, 5_000L, true, Integer.MAX_VALUE,
                        (dem, del, volts, energized, n1) -> delivered.set(del)))
                .build();

        MultiVoltageGridSolver.SolveSummary summary = new MultiVoltageGridSolver().solve(snapshot);
        assertEquals(5_000.0, delivered.get(), 1e-3);
        assertEquals(5_000.0 / Math.pow(1.0 - lossPerBlock, 100.0), summary.totalSuppliedWatts(), 1e-2);
    }

    @Test
    void enforcesSharedTrunkBottleneckAndReportsSaturation() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos j = GridTopologyCompressor.virtualJunctionPos(1, 64, 0, 0);
        NodePos sinkA = new NodePos(2, 64, 0);
        NodePos sinkB = new NodePos(1, 64, 1);

        // 500 kW trunk vs. two 15 kW branches -> total delivered cannot exceed 30 kW (15 kW + 15 kW).
        List<GridCableSegment> cables = GridTopologyCompressor.builder(VoltageTier.LV_1KV)
                .addDockingEdge(src, j, 500_000L, 0.0, 0.5)
                .addDockingEdge(sinkA, j, 15_000L, 0.0, 0.5)
                .addDockingEdge(sinkB, j, 15_000L, 0.0, 0.5)
                .compress();

        assertEquals(3, cables.size());

        GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                .addCables(cables)
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.LV_1KV; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 500_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .addSink(GridPowerSink.ofConsumer("a", sinkA, VoltageTier.LV_1KV, 50_000L, true, Integer.MAX_VALUE, null))
                .addSink(GridPowerSink.ofConsumer("b", sinkB, VoltageTier.LV_1KV, 50_000L, true, Integer.MAX_VALUE, null))
                .build();

        MultiVoltageGridSolver.SolveSummary summary = new MultiVoltageGridSolver().solve(snapshot);
        assertEquals(30_000.0, summary.totalDeliveredWatts(), 1e-3);
        assertTrue(summary.saturatedCableSegments() >= 2);
        assertEquals(1.0, summary.peakCableUtilization(), 1e-6);
    }

    @Test
    void prunesDeadEndsAndPreservesRadialVsRingN1Redundancy() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos sb = new NodePos(4, 64, 0);
        NodePos dead1 = GridTopologyCompressor.virtualJunctionPos(10, 64, 0, 0);
        NodePos dead2 = GridTopologyCompressor.virtualJunctionPos(11, 64, 0, 0);

        // Radial T-branch with dead-end spur -> dead end pruned, N-1 == false.
        NodePos tee = GridTopologyCompressor.virtualJunctionPos(2, 64, 0, 0);
        List<GridCableSegment> radial = GridTopologyCompressor.builder(VoltageTier.AC_230V)
                .addDockingEdge(src, tee, 15_000L, 0.0, 0.5)
                .addDockingEdge(sb, tee, 15_000L, 0.0, 0.5)
                .addConduitEdge(tee, dead1, 15_000L, 0.0, 1.0)
                .addConduitEdge(dead1, dead2, 15_000L, 0.0, 1.0)
                .compress();
        assertEquals(1, radial.size());

        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        AtomicBoolean n1Radial = new AtomicBoolean(true);
        new MultiVoltageGridSolver().solve(GridNetworkSnapshot.builder()
                .addCables(radial)
                .addSwitchboard(new GridSwitchboardNode(sb, bay, 15_000L, (v, a, w, n1) -> n1Radial.set(n1)))
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_230V; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 10_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .build());
        assertFalse(n1Radial.get());

        // Parallel route (direct bus tie + backup cable path src - j - sb) -> parallel-edge guard keeps N-1 == true.
        NodePos backup = GridTopologyCompressor.virtualJunctionPos(2, 65, 0, 0);
        List<GridCableSegment> ring = GridTopologyCompressor.builder(VoltageTier.AC_230V)
                .addDirectTerminalEdge(src, sb, 15_000L, 0.0, 0)
                .addDockingEdge(src, backup, 15_000L, 0.0, 0.5)
                .addDockingEdge(sb, backup, 15_000L, 0.0, 0.5)
                .compress();
        assertEquals(3, ring.size());

        AtomicBoolean n1Ring = new AtomicBoolean(false);
        new MultiVoltageGridSolver().solve(GridNetworkSnapshot.builder()
                .addCables(ring)
                .addSwitchboard(new GridSwitchboardNode(sb, bay, 15_000L, (v, a, w, n1) -> n1Ring.set(n1)))
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_230V; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 10_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .build());
        assertTrue(n1Ring.get());

        // Cutting the backup branch drops N-1 back to false.
        N1RedundancyAnalyzer.Graph cutGraph = new N1RedundancyAnalyzer.Graph();
        cutGraph.addEdge(src, sb);
        assertFalse(new N1RedundancyAnalyzer().isN1Redundant(cutGraph, sb, Set.of(src)));
    }

    @Test
    void multiSlotVirtualJunctionsAreBijectiveAcrossYBounds() {
        for (int y : new int[]{-64, 0, 64, 320}) {
            NodePos s0 = GridTopologyCompressor.virtualJunctionPos(10, y, -20, 0);
            NodePos s1 = GridTopologyCompressor.virtualJunctionPos(10, y, -20, 1);
            NodePos s7 = GridTopologyCompressor.virtualJunctionPos(10, y, -20, 7);
            assertTrue(GridTopologyCompressor.isVirtualJunction(s0));
            assertTrue(GridTopologyCompressor.isVirtualJunction(s1));
            assertTrue(GridTopologyCompressor.isVirtualJunction(s7));
            assertNotEquals(s0, s1);
            assertNotEquals(s0, s7);
            assertNotEquals(s1, s7);
            assertFalse(GridTopologyCompressor.isVirtualJunction(new NodePos(10, y, -20)));
        }
        assertNotEquals(
                GridTopologyCompressor.virtualJunctionPos(10, -64, 0, 0),
                GridTopologyCompressor.virtualJunctionPos(10, 320, 0, 0));
    }

    @Test
    void heterogeneous20kVAndHeavySpliceCompoundsBottleneckAndEfficiency() {
        NodePos a = new NodePos(0, 64, 0);
        NodePos j1 = GridTopologyCompressor.virtualJunctionPos(1, 64, 0, 0);
        NodePos j2 = GridTopologyCompressor.virtualJunctionPos(2, 64, 0, 0);
        NodePos b = new NodePos(3, 64, 0);

        double lossStd = 0.001;
        double lossHeavy = 0.0004;
        List<GridCableSegment> segs = GridTopologyCompressor.builder(VoltageTier.MV_20KV)
                .addDockingEdge(a, j1, 2_500_000L, lossStd, 0.5)
                .addSpliceConduitEdge(j1, j2, 2_500_000L, lossStd, 12_000_000L, lossHeavy)
                .addDockingEdge(b, j2, 12_000_000L, lossHeavy, 0.5)
                .compress();

        assertEquals(1, segs.size());
        GridCableSegment merged = segs.get(0);
        assertEquals(2_500_000L, merged.maxWatts());
        double expectedTf = (1.0 - lossStd) * (1.0 - lossHeavy);
        assertEquals(expectedTf, merged.transmissionFactor(), 1e-12);
    }
}
