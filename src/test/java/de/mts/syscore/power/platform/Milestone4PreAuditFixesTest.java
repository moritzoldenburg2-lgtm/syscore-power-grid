package de.mts.syscore.power.platform;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.grid.GridNetworkSnapshot;
import de.mts.syscore.power.core.grid.GridPowerSink;
import de.mts.syscore.power.core.grid.GridPowerSource;
import de.mts.syscore.power.core.grid.MultiVoltageGridSolver;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.UflsController;
import de.mts.syscore.power.core.storage.EnergyStorageState;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.core.storage.StorageSpec;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests verifying WP0 pre-M4 audit bugfixes:
 * <ol>
 *   <li>LV/MV-below-20kV energy storages never report HV-energized.</li>
 *   <li>48V exotic UPS charges and discharges on the coupled PT1 AC_230V bus.</li>
 *   <li>PowerProtectionRuntime does not false-trip UFLS during a 0.0 Hz blackout
 *       when no external frequency provider is configured.</li>
 * </ol>
 */
class Milestone4PreAuditFixesTest {

    @Test
    void lvStoragesNeverReportHvEnergizedWhileHvStoragesDo() {
        PowerGridLockouts.bootstrap();

        for (StorageSpec lvSpec : List.of(
                StorageSpec.exoticUps48v(),
                StorageSpec.onlineUps230v(),
                StorageSpec.cabinetBattery(PowerTiers.PT2),
                StorageSpec.cabinetBattery(PowerTiers.PT3))) {
            EnergyStorageState state = new EnergyStorageState(lvSpec);
            state.setFormed(true);
            state.setLocalClampCoupled(true);
            if (lvSpec.mediumCapacityMb() > 0) {
                state.setMediumAmountMb(lvSpec.mediumCapacityMb());
            }
            state.setStoredWt(lvSpec.capacityWt() / 2L);
            state.setLiveBusVolts(lvSpec.gridVoltage().nominalVolts());
            assertTrue(state.canOperate(), lvSpec.family() + " must be operable");
            assertFalse(state.isEnergized(),
                    lvSpec.family() + " (" + lvSpec.gridVoltage() + ") must NEVER trigger HV shock");

            state.commitDischarge(1_000.0);
            assertFalse(state.isEnergized(), "Discharging LV storage must still not trigger HV shock");
            state.commitCharge(1_000.0);
            assertFalse(state.isEnergized(), "Charging LV storage must still not trigger HV shock");
        }

        StorageSpec bessSpec = StorageSpec.bess(PowerTiers.PT4);
        EnergyStorageState bess = new EnergyStorageState(bessSpec);
        bess.setFormed(true);
        bess.setMediumAmountMb(bessSpec.mediumCapacityMb());
        bess.setStoredWt(bessSpec.capacityWt() / 4L);
        bess.setLiveBusVolts(20_000.0);
        assertTrue(bess.isEnergized(), "20 kV BESS with charge and live bus must report HV energized");

        StorageSpec smesSpec = StorageSpec.smes(PowerTiers.PT7);
        EnergyStorageState smes = new EnergyStorageState(smesSpec);
        smes.setFormed(true);
        smes.setMediumAmountMb(smesSpec.mediumCapacityMb());
        smes.setStoredWt(smesSpec.capacityWt() / 4L);
        assertTrue(smes.isEnergized(), "110 kV SMES with stored energy must report HV energized");
    }

    @Test
    void exotic48vUpsChargesAndDischargesOnCoupled230vBus() {
        PowerGridLockouts.bootstrap();
        NodePos busNode = new NodePos(10, 64, 10);

        EnergyStorageState ups = new EnergyStorageState(StorageSpec.exoticUps48v());
        ups.setFormed(true);
        ups.setLocalClampCoupled(true);
        ups.setMode(StorageMode.AUTO_BUFFER);
        assertEquals(VoltageTier.EXOTIC_48V, ups.gridVoltage(), "UPS internal voltage stays 48V");

        GeneratorState gen = new GeneratorState(GeneratorSpec.of(GeneratorFamily.DIESEL_GENSET, PowerTiers.PT1));
        gen.setFuelAmountMb(4_000);
        gen.setAutoSyncEnabled(true);
        gen.start();
        gen.setRotorHz(50.0);
        assertTrue(gen.tryCouple(0.0, 0.0));

        MultiVoltageGridSolver solver = new MultiVoltageGridSolver();

        // Phase A: Generator runs on AC_230V -> 48V UPS coupled onto AC_230V bus charges.
        GridNetworkSnapshot chargeSnap = GridNetworkSnapshot.builder()
                .addSource(GridPowerSource.ofGenerator("gen1", busNode, gen, v -> { }))
                .addSink(GridPowerSink.ofStorage("ups_sink", busNode, VoltageTier.AC_230V, ups, v -> { }))
                .build();
        MultiVoltageGridSolver.SolveSummary chargeSummary = solver.solve(chargeSnap);
        assertTrue(chargeSummary.totalDeliveredWatts() > 0.0, "UPS sink must receive power on AC_230V bus");
        assertTrue(ups.storedWt() > 0L, "UPS must accumulate stored energy");
        assertTrue(ups.lastChargeWatts() > 0.0, "UPS must record positive charge watts");

        // Phase B: Generator stops -> UPS discharges seamlessly onto AC_230V bus to feed a 230V consumer.
        AtomicReference<Double> delivered = new AtomicReference<>(0.0);
        GridNetworkSnapshot dischargeSnap = GridNetworkSnapshot.builder()
                .addSource(GridPowerSource.ofStorage("ups_src", busNode, VoltageTier.AC_230V, ups, v -> { }))
                .addSink(GridPowerSink.ofConsumer("load1", busNode, VoltageTier.AC_230V, 2_000L, true,
                        Integer.MAX_VALUE, (dem, del, volts, energized, n1) -> delivered.set(del)))
                .build();
        MultiVoltageGridSolver.SolveSummary disSummary = solver.solve(dischargeSnap);
        assertTrue(disSummary.totalDeliveredWatts() > 0.0, "UPS source must supply AC_230V load");
        assertEquals(2_000.0, delivered.get(), 1.0, "230V consumer must receive full backed-up power");
        assertTrue(ups.lastDischargeWatts() > 0.0, "UPS must record positive discharge watts");
    }

    @Test
    void blackoutZeroHzDoesNotFalseTripUflsWithoutExternalProvider() {
        PowerGridLockouts.bootstrap();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);
        // Ensure no external provider is set (matches live server default).
        runtime.setFrequencyProvider(null);

        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        assertTrue(bay.closeBreaker());

        runtime.solverOf(Level.OVERWORLD).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(99L, bay, 100_000L));
        runtime.solverOf(Level.OVERWORLD).uflsController().register(
                new UflsController.UflsBay(99L, bay));

        // Reset dynamics to explicit 0.0 Hz blackout.
        var dynamics = PowerProtectionRuntime.frequencyDynamicsOf(Level.OVERWORLD);
        dynamics.reset();
        assertTrue(dynamics.isBlackout());
        assertEquals(0.0, dynamics.getGridFrequencyHz(), 1e-6);

        runtime.tickDimension(Level.OVERWORLD, 1L, List.of());

        assertEquals(BreakerPosition.CLOSED, bay.breakerPosition(),
                "0.0 Hz unpowered blackout must NOT false-trip UFLS switchboard");
        assertNull(bay.lockoutReason(), "No UFLS_SHED lockout expected during unpowered blackout");
    }
}
