package de.mts.syscore.power.core.generation;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GeneratorAndSyncKernelTest {

    @Test
    void blackoutLedFixPreservesParameterlessBehavior() {
        CabinetBayState bay = new CabinetBayState(PowerTiers.PT1);
        bay.closeBreaker();
        assertEquals(PowerVisualState.ONLINE, bay.visualState());
        assertEquals(PowerVisualState.OFF, bay.visualState(0.0, 0.0));
        assertEquals(PowerVisualState.IDLE, bay.visualState(0.0, 230.0));
        assertEquals(PowerVisualState.ONLINE, bay.visualState(500.0, 230.0));
    }

    @Test
    void synchronoscopeEnforcesPlusMinusZeroPointFifteenHzWindowAndTripsOnMismatch() {
        GeneratorState turbine = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT4));
        turbine.setFormed(true);
        turbine.addFuelMb(4_000);
        assertTrue(turbine.start());

        // Inside +-0.15 Hz on live 50.00 Hz bus -> couples cleanly.
        turbine.setRotorHz(50.14);
        assertTrue(turbine.tryCouple(20_000.0, 50.00));
        assertTrue(turbine.isCoupled());
        assertNull(turbine.lockoutReason());

        // Outside +-0.15 Hz on live bus -> immediate SYNC_FAULT lockout.
        turbine.decouple();
        turbine.setRotorHz(50.20);
        assertFalse(turbine.tryCouple(20_000.0, 50.00));
        assertFalse(turbine.isCoupled());
        assertEquals(PowerGridLockouts.SYNC_FAULT, turbine.lockoutReason());

        // Dead bus blackstart check: within +-0.15 Hz of 50.00 Hz succeeds.
        assertTrue(turbine.clearLockout());
        assertTrue(turbine.start());
        turbine.setRotorHz(49.86);
        assertTrue(turbine.tryCouple(0.0, 0.0));
        assertTrue(turbine.isCoupled());
    }

    @Test
    void dualIsochronousMastersTripInSameConnectedComponentOnly() {
        GeneratorState m1 = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT3));
        GeneratorState m2 = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT3));
        GeneratorState m3 = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT3));
        for (GeneratorState g : List.of(m1, m2, m3)) {
            g.setFormed(true);
            g.addFuelMb(5_000);
            g.setGovernorMode(GovernorMode.ISOCHRONOUS);
            g.start();
            g.setRotorHz(50.0);
            g.tryCouple(0.0, 0.0);
        }

        NodePos n1 = new NodePos(0, 64, 0);
        NodePos n2 = new NodePos(5, 64, 0);
        NodePos n3 = new NodePos(50, 64, 0);
        GridFrequencyDynamics dyn = new GridFrequencyDynamics();
        int tripped = dyn.detectAndTripDualIsochronousMasters(
                List.of(Set.of(n1, n2), Set.of(n3)),
                Map.of(n1, m1, n2, m2, n3, m3));

        assertEquals(2, tripped);
        assertEquals(PowerGridLockouts.DUAL_MASTER_CONFLICT, m1.lockoutReason());
        assertEquals(PowerGridLockouts.DUAL_MASTER_CONFLICT, m2.lockoutReason());
        assertNull(m3.lockoutReason());
    }

    @Test
    void frequencyDynamicsHandlesInertiaBlackoutAndDroopFloor() {
        GeneratorState g = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT4));
        GeneratorState condenser = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNCHRONOUS_CONDENSER, PowerTiers.PT4));
        g.setFormed(true);
        g.addFuelMb(5_000);
        g.start();
        g.setRotorHz(50.0);
        g.tryCouple(0.0, 0.0);

        GridFrequencyDynamics dyn = new GridFrequencyDynamics();
        // No active sources or storage -> blackout 0 Hz.
        dyn.stepFrequency(List.of(), 0.0, 0.0, false);
        assertTrue(dyn.isBlackout());
        assertEquals(0.0, dyn.getGridFrequencyHz());

        // Passive FE-infeed island stays at 50.00 Hz.
        dyn.stepFrequency(List.of(), 10_000.0, 0.0, true);
        assertFalse(dyn.isBlackout());
        assertEquals(50.0, dyn.getGridFrequencyHz(), 1e-6);

        // Full droop load settles at 49.60 Hz (safely above UFLS P4 49.50 Hz).
        dyn.reset();
        dyn.stepFrequency(List.of(g), g.spec().ratedWatts(), g.spec().ratedWatts(), false);
        assertEquals(49.60, dyn.getGridFrequencyHz(), 1e-6);

        // Higher inertia from condenser slows deficit drop.
        condenser.start();
        condenser.setRotorHz(49.60);
        assertTrue(condenser.tryCouple(20_000.0, 49.60));
        GridFrequencyDynamics lowH = new GridFrequencyDynamics();
        GridFrequencyDynamics highH = new GridFrequencyDynamics();
        lowH.stepFrequency(List.of(g), g.spec().ratedWatts(), g.spec().ratedWatts(), false);
        highH.stepFrequency(List.of(g, condenser), g.spec().ratedWatts(), g.spec().ratedWatts(), false);
        lowH.stepFrequency(List.of(g), g.spec().ratedWatts() * 2.0, g.spec().ratedWatts(), false);
        highH.stepFrequency(List.of(g, condenser), g.spec().ratedWatts() * 2.0, g.spec().ratedWatts(), false);
        assertTrue(highH.getGridFrequencyHz() > lowH.getGridFrequencyHz());

        // Collapse below 47.50 Hz triggers blackout and decouples sync machines.
        for (int i = 0; i < 40 && !lowH.isBlackout(); i++) {
            lowH.stepFrequency(List.of(g), g.spec().ratedWatts() * 5.0, g.spec().ratedWatts(), false);
        }
        assertTrue(lowH.isBlackout());
        assertEquals(0.0, lowH.getGridFrequencyHz());
        assertFalse(g.isCoupled());
    }

    @Test
    void generatorProtectionPreservesForeignEventsAndTripsOverspeed() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        Key foreignKind = new Key("syscore_power", "foreign_probe");
        scheduler.schedule(5L, 999L, 7, foreignKind, "keep-me");

        GeneratorState g = new GeneratorState(GeneratorSpec.of(GeneratorFamily.SYNC_TURBINE, PowerTiers.PT3));
        g.setFormed(true);
        g.addFuelMb(2_000);
        g.start();
        g.setRotorHz(52.55);

        GeneratorProtectionMiddleware mw = new GeneratorProtectionMiddleware();
        mw.monitor(10L, g);
        assertTrue(mw.evaluate(10L, 5L, scheduler));
        assertEquals(PowerGridLockouts.OVERSPEED_BRAKE, g.lockoutReason());

        mw.applyDueTrips(5L, scheduler);
        assertTrue(scheduler.isScheduled(999L, 7, foreignKind),
                "Foreign scheduler event must be preserved verbatim");
    }

    @Test
    void dieselGensetAutoStartsAndCouplesWithinWindow() {
        GeneratorState diesel = new GeneratorState(GeneratorSpec.of(GeneratorFamily.DIESEL_GENSET, PowerTiers.PT1));
        diesel.addFuelMb(2_000);
        assertTrue(diesel.start());
        for (int i = 0; i < 80 && !diesel.isCoupled(); i++) {
            diesel.stepMechanicalTick(0.0, 0.0);
        }
        assertTrue(diesel.isCoupled());
        assertEquals(50.0, diesel.rotorHz(), GeneratorSpec.SYNC_WINDOW_HZ);
        double supplied = diesel.commitSupplyWatts(15_000.0);
        assertEquals(15_000.0, supplied, 1e-6);
    }
}
