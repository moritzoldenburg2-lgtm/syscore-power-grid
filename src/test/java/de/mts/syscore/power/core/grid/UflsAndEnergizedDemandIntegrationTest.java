package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.generation.GridFrequencyDynamics;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.protection.UflsController;
import de.mts.syscore.power.core.renewable.SolarPanelState;
import de.mts.syscore.power.core.renewable.SolarTierSpec;
import de.mts.syscore.power.core.storage.EnergyStorageState;
import de.mts.syscore.power.core.storage.StorageFamily;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.core.storage.StorageSpec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UflsAndEnergizedDemandIntegrationTest {

    @Test
    void storageChargingIsExcludedFromFirmDemandAndTrippedBayRelievesFrequency() {
        PowerGridLockouts.bootstrap();
        NodePos srcPos = new NodePos(0, 64, 0);
        NodePos bayPos = new NodePos(1, 64, 0);
        NodePos firmSinkPos = new NodePos(2, 64, 0);
        NodePos storagePos = new NodePos(3, 64, 0);

        GeneratorState gen = new GeneratorState(GeneratorSpec.of(GeneratorFamily.DIESEL_GENSET, PowerTiers.PT1));
        gen.addFuelMb(10_000);
        gen.start();
        gen.setRotorHz(50.0);
        assertTrue(gen.tryCouple(0.0, 0.0));

        CabinetBayState bay = new CabinetBayState(PowerTiers.PT1, CabinetRole.OUTGOING);
        bay.setUflsPriority(UflsPriority.P4);
        bay.closeBreaker();

        EnergyStorageState storage = new EnergyStorageState(StorageSpec.onlineUps230v());
        storage.setMode(StorageMode.CHARGE_ONLY);

        GridPowerSink firmSink = new GridPowerSink() {
            @Override
            public String id() {
                return "firm_load";
            }

            @Override
            public NodePos node() {
                return firmSinkPos;
            }

            @Override
            public VoltageTier voltageTier() {
                return VoltageTier.AC_230V;
            }

            @Override
            public double demandedInputWatts() {
                return 25_000.0; // Exceeds PT1 15 kW genset
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return deliveredInputWatts;
            }
        };

        MultiVoltageGridSolver solver = new MultiVoltageGridSolver();
        GridNetworkSnapshot energized = GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(srcPos, bayPos, VoltageTier.AC_230V, 50_000L, 0.0, 0))
                .addCable(new GridCableSegment(bayPos, firmSinkPos, VoltageTier.AC_230V, 50_000L, 0.0, 0))
                .addCable(new GridCableSegment(srcPos, storagePos, VoltageTier.AC_230V, 50_000L, 0.0, 0))
                .addSwitchboard(new GridSwitchboardNode(bayPos, bay, 50_000L, (v, a, w, n1) -> {
                }))
                .addSource(GridPowerSource.ofGenerator("gen", srcPos, gen, v -> {
                }))
                .addSink(firmSink)
                .addSink(GridPowerSink.ofStorage("ups", storagePos, storage, v -> {
                }))
                .build();

        MultiVoltageGridSolver.SolveSummary s1 = solver.solve(energized);
        // Only the firm load counts (storage charging is non-firm)
        assertEquals(25_000.0, s1.energizedFirmDemandWatts(), 1e-3);

        // Underfrequency sheds P4 bay -> firm load becomes unreachable and drops to 0 W
        GridFrequencyDynamics freq = new GridFrequencyDynamics();
        freq.stepFrequency(List.of(gen), 0.0, s1.energizedFirmDemandWatts(), gen.availableOutputWatts(), false);
        for (int i = 0; i < 4 && freq.getGridFrequencyHz() >= 49.50; i++) {
            freq.stepFrequency(List.of(gen), 0.0, s1.energizedFirmDemandWatts(), gen.availableOutputWatts(), false);
        }
        assertTrue(freq.getGridFrequencyHz() < 49.50);

        UflsController ufls = new UflsController();
        ufls.register(new UflsController.UflsBay(1L, bay));
        assertEquals(1, ufls.evaluate(freq.getGridFrequencyHz(), new de.mts.syscore.api.sched.EventScheduler<>()).size());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());

        MultiVoltageGridSolver.SolveSummary s2 = solver.solve(energized);
        assertEquals(0.0, s2.energizedFirmDemandWatts(), 1e-3);
    }

    @Test
    void solarSurplusChargesStorageAndInverterOnlyIslandCollapsesWhenOverloaded() {
        PowerGridLockouts.bootstrap();
        NodePos solarPos = new NodePos(0, 80, 0);
        NodePos storagePos = new NodePos(1, 80, 0);
        NodePos loadPos = new NodePos(2, 80, 0);

        SolarPanelState solar = new SolarPanelState(SolarTierSpec.T1);
        solar.stepEnvironment(true, 1.0, false, false, 80); // 750 W

        EnergyStorageState storage = new EnergyStorageState(StorageSpec.onlineUps230v());
        storage.setMode(StorageMode.AUTO_BUFFER);
        long beforeWt = storage.storedWt();

        MultiVoltageGridSolver solver = new MultiVoltageGridSolver();
        GridNetworkSnapshot solarCharge = GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(solarPos, storagePos, VoltageTier.AC_230V, 15_000L, 0.0, 0))
                .addSource(GridPowerSource.ofSolarPanel("pv", solarPos, solar, v -> {
                }))
                .addSink(GridPowerSink.ofStorage("ups", storagePos, storage, v -> {
                }))
                .build();

        MultiVoltageGridSolver.SolveSummary sCharge = solver.solve(solarCharge);
        assertTrue(sCharge.totalDeliveredWatts() > 0.0);
        assertTrue(storage.storedWt() > beforeWt);
        assertEquals(0.0, sCharge.energizedFirmDemandWatts(), 1e-6);

        // Inverter-only island without rotating sync generators requires supply >= firm demand
        GridFrequencyDynamics freq = new GridFrequencyDynamics();
        freq.stepFrequency(List.of(), 0.0, 500.0, 750.0, true);
        assertFalse(freq.isBlackout());
        assertEquals(50.0, freq.getGridFrequencyHz(), 1e-6);

        freq.stepFrequency(List.of(), 0.0, 1_000.0, 750.0, true);
        assertTrue(freq.isBlackout());
        assertEquals(0.0, freq.getGridFrequencyHz(), 1e-6);
    }
}
