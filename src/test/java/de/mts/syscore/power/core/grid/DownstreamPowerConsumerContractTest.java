package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.api.PowerSupplySlice;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.core.transformer.TransformerState;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DownstreamPowerConsumerContractTest {

    @Test
    void fullSupplyAndBrownoutReportAccurateSlices() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos sinkFull = new NodePos(1, 64, 0);
        NodePos sinkBrown = new NodePos(2, 64, 0);

        AtomicReference<PowerSupplySlice> fullSlice = new AtomicReference<>();
        AtomicReference<PowerSupplySlice> brownSlice = new AtomicReference<>();

        GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(src, sinkFull, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addCable(new GridCableSegment(sinkFull, sinkBrown, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_230V; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 8_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .addSink(GridPowerSink.ofConsumer("full", sinkFull, VoltageTier.AC_230V, 5_000L, true, Integer.MAX_VALUE,
                        (dem, del, v, en, n1) -> fullSlice.set(PowerSupplySlice.fromResolved((long) dem, del, v, 50.0, n1))))
                .addSink(GridPowerSink.ofConsumer("brown", sinkBrown, VoltageTier.AC_230V, 6_000L, true, Integer.MAX_VALUE,
                        (dem, del, v, en, n1) -> brownSlice.set(PowerSupplySlice.fromResolved((long) dem, del, v, 49.4, n1))))
                .build();

        MultiVoltageGridSolver.SolveSummary summary = new MultiVoltageGridSolver().solve(snapshot);
        assertTrue(fullSlice.get().isFullySupplied());
        assertFalse(fullSlice.get().isBrownout());
        assertEquals(1.0, fullSlice.get().fulfillmentRatio(), 1e-9);
        assertEquals(5_000L, fullSlice.get().deliveredWatts());

        assertTrue(brownSlice.get().isBrownout());
        assertFalse(brownSlice.get().isFullySupplied());
        assertEquals(3_000L, brownSlice.get().deliveredWatts());
        assertEquals(0.5, brownSlice.get().fulfillmentRatio(), 1e-9);
        assertEquals(11_000.0, summary.energizedFirmDemandWatts(), 1e-6);
    }

    @Test
    void transformerTapPlusFivePropagatesVoltageDeviation() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos trP = new NodePos(1, 64, 0);
        NodePos trS = new NodePos(2, 64, 0);
        NodePos load = new NodePos(3, 64, 0);

        TransformerState tr = new TransformerState(PowerTiers.PT2);
        tr.setFormed(true);
        tr.setPrimaryVoltage(VoltageTier.AC_600V_3P);
        tr.setSecondaryVoltage(VoltageTier.AC_230V);
        tr.setMode(TransformerMode.STEP_DOWN);
        tr.setTap(TapSetting.PLUS_5);

        AtomicReference<PowerSupplySlice> sliceRef = new AtomicReference<>();
        new MultiVoltageGridSolver().solve(GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(src, trP, VoltageTier.AC_600V_3P, 100_000L, 0.0, 0))
                .addCable(new GridCableSegment(trS, load, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addTransformer(new GridTransformerLink(1L, trP, trS, tr, (pv, sv) -> { }))
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "src"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_600V_3P; }
                    @Override public SourcePriority priority() { return SourcePriority.SYNCHRONOUS_DROOP; }
                    @Override public double availableOutputWatts() { return 50_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .addSink(GridPowerSink.ofConsumer("load", load, VoltageTier.AC_230V, 2_000L, true, Integer.MAX_VALUE,
                        (dem, del, v, en, n1) -> sliceRef.set(PowerSupplySlice.fromResolved((long) dem, del, v, 50.0, n1))))
                .build());

        PowerSupplySlice slice = sliceRef.get();
        assertTrue(slice.energized());
        assertEquals(0.05, slice.voltageDeviationFraction(VoltageTier.AC_230V), 1e-6);
    }

    @Test
    void blackoutProducesDeenergizedSliceAndNonFirmLoadsExcludedFromFirmDemand() {
        NodePos src = new NodePos(0, 64, 0);
        NodePos nonFirm = new NodePos(1, 64, 0);
        NodePos upsOnlySink = new NodePos(2, 64, 0);

        AtomicReference<PowerSupplySlice> blackoutSlice = new AtomicReference<>();
        AtomicReference<PowerSupplySlice> restrictedSlice = new AtomicReference<>();

        // Offline source -> DEENERGIZED.
        new MultiVoltageGridSolver().solve(GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(src, nonFirm, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addSink(GridPowerSink.ofConsumer("nf", nonFirm, VoltageTier.AC_230V, 4_000L, false, Integer.MAX_VALUE,
                        (dem, del, v, en, n1) -> blackoutSlice.set(PowerSupplySlice.fromResolved((long) dem, del, v, 0.0, n1))))
                .build());
        assertEquals(PowerSupplySlice.DEENERGIZED, blackoutSlice.get());
        assertFalse(blackoutSlice.get().energized());

        // Online UPS-only source: non-firm load excluded from energizedFirmDemandWatts;
        // consumer with maxSourcePriorityRank strictly below UPS_BACKUP gets 0 W delivered.
        MultiVoltageGridSolver.SolveSummary summary = new MultiVoltageGridSolver().solve(GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(src, nonFirm, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addCable(new GridCableSegment(nonFirm, upsOnlySink, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addSource(new GridPowerSource() {
                    @Override public String id() { return "ups"; }
                    @Override public NodePos node() { return src; }
                    @Override public VoltageTier voltageTier() { return VoltageTier.AC_230V; }
                    @Override public SourcePriority priority() { return SourcePriority.UPS_BACKUP; }
                    @Override public double availableOutputWatts() { return 10_000.0; }
                    @Override public double commitSupplyWatts(double requested) { return requested; }
                })
                .addSink(GridPowerSink.ofConsumer("nf", nonFirm, VoltageTier.AC_230V, 4_000L, false, Integer.MAX_VALUE, null))
                .addSink(GridPowerSink.ofConsumer("gated", upsOnlySink, VoltageTier.AC_230V, 3_000L, true,
                        SourcePriority.UPS_BACKUP.rank() - 1,
                        (dem, del, v, en, n1) -> restrictedSlice.set(PowerSupplySlice.fromResolved((long) dem, del, v, 50.0, n1))))
                .build());

        assertEquals(3_000.0, summary.energizedFirmDemandWatts(), 1e-6);
        assertEquals(0L, restrictedSlice.get().deliveredWatts());
        assertTrue(restrictedSlice.get().isBrownout());
    }
}
