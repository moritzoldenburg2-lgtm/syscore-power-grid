package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cable.PowerCableCatalog;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.converter.FeConverterProtectionMiddleware;
import de.mts.syscore.power.core.converter.FeConverterState;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.core.transformer.TransformerProtectionMiddleware;
import de.mts.syscore.power.core.transformer.TransformerState;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-Java end-to-end regression test covering the full multi-voltage power-flow chain:
 * FeConverter PT4 (FE_TO_GRID, 1 kV) -> 1 kV cable -> Transformer PT4 (1 kV -> 20 kV)
 * -> 20 kV cable -> Switchboard PT4 (20 kV) -> 20 kV cable
 * -> Transformer PT4 (20 kV -> 230 V) -> 230 V cable -> FeConverter PT1 (GRID_TO_FE, 230 V).
 */
class EndToEndPowerFlowTest {

    private static final NodePos SRC_NODE = new NodePos(0, 64, 0);
    private static final NodePos TR1_PRI = new NodePos(2, 64, 0);
    private static final NodePos TR1_SEC = new NodePos(4, 64, 0);
    private static final NodePos SW_NODE = new NodePos(6, 64, 0);
    private static final NodePos TR2_PRI = new NodePos(8, 64, 0);
    private static final NodePos TR2_SEC = new NodePos(10, 64, 0);
    private static final NodePos SINK_NODE = new NodePos(12, 64, 0);

    private static final class ChainFixture {
        final FeConverterState src = new FeConverterState(PowerTiers.PT4);
        final TransformerState trUp = new TransformerState(PowerTiers.PT4);
        final CabinetBayState bay = new CabinetBayState(PowerTiers.PT4);
        final TransformerState trDown = new TransformerState(PowerTiers.PT4);
        final FeConverterState sink = new FeConverterState(PowerTiers.PT1);
        final MultiVoltageGridSolver solver = new MultiVoltageGridSolver();

        double sbVolts;
        double sbAmps;
        double sbWatts;
        boolean sbN1;

        ChainFixture() {
            src.setFormed(true);
            src.setGridVoltage(VoltageTier.LV_1KV);
            src.setDirection(ConverterDirection.FE_TO_GRID);
            src.setFeBuffer(500_000L);

            trUp.setFormed(true);
            trUp.setMode(TransformerMode.AUTO_BIDIRECTIONAL);
            trUp.setPrimaryVoltage(VoltageTier.LV_1KV);
            trUp.setSecondaryVoltage(VoltageTier.MV_20KV);
            trUp.setFluidAmountMb(trUp.fluidCapacityMb());
            trUp.setRadiatorCount(4);

            bay.closeBreaker();

            trDown.setFormed(true);
            trDown.setMode(TransformerMode.AUTO_BIDIRECTIONAL);
            trDown.setPrimaryVoltage(VoltageTier.MV_20KV);
            trDown.setSecondaryVoltage(VoltageTier.AC_230V);
            trDown.setFluidAmountMb(trDown.fluidCapacityMb());
            trDown.setRadiatorCount(4);

            sink.setFormed(true);
            sink.setGridVoltage(VoltageTier.AC_230V);
            sink.setDirection(ConverterDirection.GRID_TO_FE);
            sink.setFeBuffer(0L);
        }

        MultiVoltageGridSolver.SolveSummary tick() {
            PowerCableDefinition c1kv = PowerCableCatalog.byId("power_cable_1kv").orElseThrow();
            PowerCableDefinition c20kv = PowerCableCatalog.byId("power_cable_20kv").orElseThrow();

            GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                    .addCable(new GridCableSegment(SRC_NODE, TR1_PRI, VoltageTier.LV_1KV,
                            c1kv.maxWatts(), c1kv.lossPerBlock(), 2))
                    .addCable(new GridCableSegment(TR1_SEC, SW_NODE, VoltageTier.MV_20KV,
                            c20kv.maxWatts(), c20kv.lossPerBlock(), 2))
                    .addCable(new GridCableSegment(SW_NODE, TR2_PRI, VoltageTier.MV_20KV,
                            c20kv.maxWatts(), c20kv.lossPerBlock(), 2))
                    .addCable(new GridCableSegment(TR2_SEC, SINK_NODE, VoltageTier.AC_230V,
                            50_000L, 0.002, 2))
                    .addSwitchboard(new GridSwitchboardNode(SW_NODE, bay, PowerTiers.PT4.nominalWatts(),
                            (v, a, w, n1) -> {
                                sbVolts = v;
                                sbAmps = a;
                                sbWatts = w;
                                sbN1 = n1;
                            }))
                    .addTransformer(new GridTransformerLink(1L, TR1_PRI, TR1_SEC, trUp))
                    .addTransformer(new GridTransformerLink(2L, TR2_PRI, TR2_SEC, trDown))
                    .addSource(GridPowerSource.ofFeConverter("src_pt4", SRC_NODE, src, v -> {
                    }))
                    .addSink(GridPowerSink.ofFeConverter("sink_pt1", SINK_NODE, sink, v -> {
                    }))
                    .build();
            return solver.solve(snapshot);
        }
    }

    @Test
    void fullMultiVoltageChainFlowsAndHeatsAndStopsOnBreakerOpen() {
        ChainFixture fx = new ChainFixture();
        TransformerProtectionMiddleware trProt = new TransformerProtectionMiddleware();
        FeConverterProtectionMiddleware cvProt = new FeConverterProtectionMiddleware();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        trProt.monitor(1L, fx.trUp);
        trProt.monitor(2L, fx.trDown);
        cvProt.monitor(10L, fx.src);
        cvProt.monitor(11L, fx.sink);

        long initialSrcFe = fx.src.feBuffer();
        for (int t = 1; t <= 10; t++) {
            fx.tick();
            trProt.evaluateAndStepThermal(1L, fx.trUp.lastOutputWatts(), t, scheduler);
            trProt.evaluateAndStepThermal(2L, fx.trDown.lastOutputWatts(), t, scheduler);
            cvProt.evaluateAndStepThermal(10L, fx.src.lastWatts(), t, scheduler);
            cvProt.evaluateAndStepThermal(11L, fx.sink.lastWatts(), t, scheduler);
        }

        // Source drained and active
        assertTrue(fx.src.feBuffer() < initialSrcFe, "Source FE buffer must drain");
        assertTrue(fx.src.lastWatts() > 0.0, "Source must report active output watts");
        assertEquals(PowerVisualState.ONLINE, fx.src.visualState());

        // Both transformers actively converting with losses and thermal rise
        assertTrue(fx.trUp.lastInputWatts() > fx.trUp.lastOutputWatts() && fx.trUp.lastOutputWatts() > 0.0);
        assertEquals(PowerVisualState.ONLINE, fx.trUp.visualState());
        assertTrue(fx.trUp.coreTempC() > TransformerState.AMBIENT_TEMP_C, "Step-up transformer must warm up");

        assertTrue(fx.trDown.lastInputWatts() > fx.trDown.lastOutputWatts() && fx.trDown.lastOutputWatts() > 0.0);
        assertEquals(PowerVisualState.ONLINE, fx.trDown.visualState());
        assertTrue(fx.trDown.coreTempC() > TransformerState.AMBIENT_TEMP_C, "Step-down transformer must warm up");

        // Switchboard carries 20 kV load telemetry
        assertEquals(20_000.0, fx.sbVolts, 0.001);
        assertTrue(fx.sbWatts > 0.0);
        assertTrue(fx.sbAmps > 0.0);
        assertFalse(fx.sbN1, "Radial chain must not report N-1 redundancy");

        // Sink received FE
        assertTrue(fx.sink.feBuffer() > 0L, "Sink FE buffer must charge");
        assertTrue(fx.sink.lastWatts() > 0.0);
        assertTrue(fx.sink.lastFePerTick() > 0L);

        // Opening the switchboard breaker immediately cuts flow everywhere
        long srcBeforeOpen = fx.src.feBuffer();
        long sinkBeforeOpen = fx.sink.feBuffer();
        fx.bay.openBreaker();
        assertEquals(BreakerPosition.OPEN, fx.bay.breakerPosition());
        fx.tick();

        assertEquals(0.0, fx.src.lastWatts(), 0.0);
        assertEquals(0.0, fx.trUp.lastInputWatts(), 0.0);
        assertEquals(0.0, fx.trUp.lastOutputWatts(), 0.0);
        assertEquals(0.0, fx.trDown.lastInputWatts(), 0.0);
        assertEquals(0.0, fx.trDown.lastOutputWatts(), 0.0);
        assertEquals(0.0, fx.sbWatts, 0.0);
        assertEquals(0.0, fx.sbVolts, 0.0);
        assertEquals(0.0, fx.sink.lastWatts(), 0.0);
        assertEquals(srcBeforeOpen, fx.src.feBuffer());
        assertEquals(sinkBeforeOpen, fx.sink.feBuffer());
    }

    @Test
    void lotoOnAnyNodeCutsEndToEndPowerFlow() {
        UUID actor = UUID.randomUUID();
        for (int target = 0; target < 5; target++) {
            ChainFixture fx = new ChainFixture();
            // Warm baseline
            fx.tick();
            assertTrue(fx.sink.lastWatts() > 0.0);

            switch (target) {
                case 0 -> fx.src.setLotoLocked(true, actor);
                case 1 -> fx.trUp.setLotoLocked(true, actor);
                case 2 -> fx.bay.setLotoLocked(true, actor);
                case 3 -> fx.trDown.setLotoLocked(true, actor);
                case 4 -> fx.sink.setLotoLocked(true, actor);
                default -> throw new IllegalStateException();
            }

            long srcBefore = fx.src.feBuffer();
            long sinkBefore = fx.sink.feBuffer();
            fx.tick();

            assertEquals(0.0, fx.src.lastWatts(), 0.0, "target=" + target);
            assertEquals(0.0, fx.trUp.lastOutputWatts(), 0.0, "target=" + target);
            assertEquals(0.0, fx.trDown.lastOutputWatts(), 0.0, "target=" + target);
            assertEquals(0.0, fx.sink.lastWatts(), 0.0, "target=" + target);
            assertEquals(srcBefore, fx.src.feBuffer(), "target=" + target);
            assertEquals(sinkBefore, fx.sink.feBuffer(), "target=" + target);
        }
    }

    @Test
    void sourcePriorityAndN1RingRedundancyWorkDeterministically() {
        NodePos srcBase = new NodePos(0, 64, 0);
        NodePos srcUps = new NodePos(0, 64, 4);
        NodePos mid = new NodePos(4, 64, 0);
        NodePos target = new NodePos(4, 64, 4);

        CabinetBayState bay = new CabinetBayState(PowerTiers.PT4);
        bay.closeBreaker();

        AtomicReference<Double> baseUsed = new AtomicReference<>(0.0);
        AtomicReference<Double> upsUsed = new AtomicReference<>(0.0);
        AtomicReference<Boolean> n1Flag = new AtomicReference<>(false);

        GridPowerSource baseGen = new GridPowerSource() {
            @Override
            public String id() {
                return "base";
            }

            @Override
            public NodePos node() {
                return srcBase;
            }

            @Override
            public VoltageTier voltageTier() {
                return VoltageTier.MV_20KV;
            }

            @Override
            public SourcePriority priority() {
                return SourcePriority.BASE_GENERATION;
            }

            @Override
            public double availableOutputWatts() {
                return 50_000.0;
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                baseUsed.set(requestedOutputWatts);
                return requestedOutputWatts;
            }
        };

        GridPowerSource upsGen = new GridPowerSource() {
            @Override
            public String id() {
                return "ups";
            }

            @Override
            public NodePos node() {
                return srcUps;
            }

            @Override
            public VoltageTier voltageTier() {
                return VoltageTier.MV_20KV;
            }

            @Override
            public SourcePriority priority() {
                return SourcePriority.UPS_BACKUP;
            }

            @Override
            public double availableOutputWatts() {
                return 50_000.0;
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                upsUsed.set(requestedOutputWatts);
                return requestedOutputWatts;
            }
        };

        GridPowerSink load = new GridPowerSink() {
            @Override
            public String id() {
                return "load";
            }

            @Override
            public NodePos node() {
                return target;
            }

            @Override
            public VoltageTier voltageTier() {
                return VoltageTier.MV_20KV;
            }

            @Override
            public double demandedInputWatts() {
                return 10_000.0;
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return deliveredInputWatts;
            }
        };

        // Two edge-disjoint paths to target (ring through mid and direct from srcUps)
        GridNetworkSnapshot snapshot = GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(srcBase, mid, VoltageTier.MV_20KV, 100_000L, 0.0, 2))
                .addCable(new GridCableSegment(mid, target, VoltageTier.MV_20KV, 100_000L, 0.0, 2))
                .addCable(new GridCableSegment(srcUps, target, VoltageTier.MV_20KV, 100_000L, 0.0, 2))
                .addSwitchboard(new GridSwitchboardNode(target, bay, PowerTiers.PT4.nominalWatts(),
                        (v, a, w, n1) -> n1Flag.set(n1)))
                .addSource(upsGen)
                .addSource(baseGen)
                .addSink(load)
                .build();

        new MultiVoltageGridSolver().solve(snapshot);

        assertEquals(10_000.0, baseUsed.get(), 0.01, "BASE_GENERATION must serve before UPS_BACKUP");
        assertEquals(0.0, upsUsed.get(), 0.01, "UPS_BACKUP must remain idle when base covers demand");
        assertTrue(n1Flag.get(), "Switchboard fed by two edge-disjoint paths must report N-1 redundant");
    }
}
