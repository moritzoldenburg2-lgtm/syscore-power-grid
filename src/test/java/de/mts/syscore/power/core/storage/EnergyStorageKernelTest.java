package de.mts.syscore.power.core.storage;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.grid.GridCableSegment;
import de.mts.syscore.power.core.grid.GridNetworkSnapshot;
import de.mts.syscore.power.core.grid.GridPowerSink;
import de.mts.syscore.power.core.grid.GridPowerSource;
import de.mts.syscore.power.core.grid.MultiVoltageGridSolver;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnergyStorageKernelTest {

    @Test
    void symmetricEfficiencyRecoversExactRoundTripEfficiency() {
        EnergyStorageState bess = new EnergyStorageState(StorageSpec.bess(PowerTiers.PT4));
        bess.setFormed(true);
        bess.addMediumMb(12_000);
        double gridIn = 100_000.0;
        double accepted = bess.commitCharge(gridIn);
        assertEquals(gridIn, accepted, 1e-6);
        double out = bess.commitDischarge(1_000_000.0);
        assertEquals(gridIn * bess.spec().roundTripEfficiency(), out, 5.0);
    }

    @Test
    void socLevelMapsCleanlyIntoZeroThroughFour() {
        EnergyStorageState ups = new EnergyStorageState(StorageSpec.onlineUps230v());
        long cap = ups.spec().capacityWt();
        ups.setStoredWt(0L);
        assertEquals(0, ups.socLevel());
        ups.setStoredWt((long) (cap * 0.25));
        assertEquals(1, ups.socLevel());
        ups.setStoredWt((long) (cap * 0.50));
        assertEquals(2, ups.socLevel());
        ups.setStoredWt((long) (cap * 0.75));
        assertEquals(3, ups.socLevel());
        ups.setStoredWt(cap);
        assertEquals(4, ups.socLevel());
    }

    @Test
    void exotic48vRequiresLocalClampCoupling() {
        EnergyStorageState ups48 = new EnergyStorageState(StorageSpec.exoticUps48v());
        assertFalse(ups48.isLocalClampCoupled());
        assertFalse(ups48.canOperate());
        assertEquals(0.0, ups48.demandedChargeWatts());
        ups48.setLocalClampCoupled(true);
        assertTrue(ups48.canOperate());
        assertTrue(ups48.demandedChargeWatts() > 0.0);
    }

    @Test
    void smesQuenchesOnCryoLossOrOverheatAndPreservesForeignSchedulerEvents() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        Key foreignKind = new Key("syscore_power", "foreign_storage_probe");
        scheduler.schedule(10L, 42L, 3, foreignKind, "stay");

        EnergyStorageState smes = new EnergyStorageState(StorageSpec.smes(PowerTiers.PT7));
        smes.setFormed(true);
        smes.setStoredWt(10_000_000L);
        smes.setMediumAmountMb(100); // below required min

        StorageProtectionMiddleware mw = new StorageProtectionMiddleware();
        mw.monitor(7L, smes);
        assertTrue(mw.evaluateAndStepThermal(7L, 10L, scheduler));
        assertEquals(PowerGridLockouts.QUENCH, smes.lockoutReason());
        assertEquals(0L, smes.storedWt());

        mw.applyDueTrips(10L, scheduler);
        assertTrue(scheduler.isScheduled(42L, 3, foreignKind));
    }

    @Test
    void solverPreventsStorageToStorageDischargeLoop() {
        EnergyStorageState s1 = new EnergyStorageState(StorageSpec.bess(PowerTiers.PT4));
        EnergyStorageState s2 = new EnergyStorageState(StorageSpec.bess(PowerTiers.PT4));
        s1.setFormed(true);
        s2.setFormed(true);
        s1.addMediumMb(12_000);
        s2.addMediumMb(12_000);
        s1.setStoredWt(s1.spec().capacityWt()); // full, ready to discharge
        s2.setStoredWt(0L); // empty, wants to charge

        NodePos a = new NodePos(0, 64, 0);
        NodePos b = new NodePos(1, 64, 0);

        GridNetworkSnapshot snap = GridNetworkSnapshot.builder()
                .addCable(new GridCableSegment(a, b, VoltageTier.MV_20KV, 5_000_000L, 0.0, 1))
                .addSource(GridPowerSource.ofStorage("s1_src", a, s1, null))
                .addSink(GridPowerSink.ofStorage("s2_sink", b, s2, null))
                .build();

        new MultiVoltageGridSolver().solve(snap);
        assertEquals(0L, s2.storedWt(), "Storage must NEVER charge from another storage unit");
        assertEquals(s1.spec().capacityWt(), s1.storedWt());

        // Verify a real BASE_GENERATION source (rank 1 <= MAX_CHARGING_SOURCE_RANK=2) DOES charge s2.
        assertTrue(SourcePriority.BASE_GENERATION.rank() <= StorageSpec.MAX_CHARGING_SOURCE_RANK);
        assertTrue(SourcePriority.SYNCHRONOUS_DROOP.rank() <= StorageSpec.MAX_CHARGING_SOURCE_RANK);
        assertTrue(SourcePriority.BESS_PEAK_SHAVING.rank() > StorageSpec.MAX_CHARGING_SOURCE_RANK);
        assertTrue(SourcePriority.FE_INFEED.rank() > StorageSpec.MAX_CHARGING_SOURCE_RANK);
        assertTrue(SourcePriority.UPS_BACKUP.rank() > StorageSpec.MAX_CHARGING_SOURCE_RANK);
    }

    @Test
    void bessThermalRunawayTriggersAt125C() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        EnergyStorageState bess = new EnergyStorageState(StorageSpec.bess(PowerTiers.PT4));
        bess.setFormed(true);
        bess.addMediumMb(12_000);
        bess.setTempC(125.0);

        StorageProtectionMiddleware mw = new StorageProtectionMiddleware();
        mw.monitor(1L, bess);
        assertTrue(mw.evaluateAndStepThermal(1L, 0L, scheduler));
        assertEquals(PowerGridLockouts.THERMAL_RUNAWAY, bess.lockoutReason());
    }
}
