package de.mts.syscore.power.protection;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.EStopCircuit;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.core.protection.UflsController;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the protection-stack runtime path (GridProtectionSolver).
 *
 * <p>Tests cover:
 * <ul>
 *   <li>tick() with empty load samples (zero actions),</li>
 *   <li>tick() consuming a pre-scheduled overload-trip event,</li>
 *   <li>frequency-dependent UFLS shedding (47.5 Hz vs 50.0 Hz),</li>
 *   <li>accessors (scheduler, breakerMiddleware, uflsController, eStopCircuit).</li>
 * </ul>
 */
class GridProtectionSolverTest {

    // -----------------------------------------------------------------------
    // Accessors
    // -----------------------------------------------------------------------

    @Test
    void accessorsNotNull() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        assertNotNull(solver.scheduler());
        assertNotNull(solver.breakerMiddleware());
        assertNotNull(solver.uflsController());
        assertNotNull(solver.eStopCircuit());
    }

    // -----------------------------------------------------------------------
    // tick() — empty load samples
    // -----------------------------------------------------------------------

    @Test
    void tickEmptySamplesReturnsZero() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        int actions = solver.tick(0L, 50.0, List.of());
        assertEquals(0, actions, "tick with empty samples must return 0 actions");
    }

    // -----------------------------------------------------------------------
    // tick() — pre-scheduled overload trip gets consumed
    // -----------------------------------------------------------------------

    @Test
    void tickConsumesPreScheduledOverloadTrip() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 42L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // Schedule an overload-trip event for tick 100.
        long tripTick = 100L;
        scheduler.schedule(tripTick, nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND, null);

        // Before tick: event is scheduled.
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertEquals(1, scheduler.pendingCount());

        // tick() at nowTick=100 must consume the due event and trip the bay.
        int actions = solver.tick(tripTick, 50.0, List.of());
        assertEquals(1, actions, "tick must return 1 action (the consumed trip)");

        // Event must be gone.
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertEquals(0, scheduler.pendingCount());

        // Bay must be tripped and locked out.
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.OVERLOAD_TRIP, bay.lockoutReason());
    }

    // -----------------------------------------------------------------------
    // tick() — frequency-dependent UFLS shedding
    // -----------------------------------------------------------------------

    @Test
    void tickAtNormalFrequencyNoShedding() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        solver.uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        // 50.0 Hz — above all UFLS thresholds, no shedding.
        int actions = solver.tick(0L, 50.0, List.of());
        assertEquals(0, actions, "at 50.0 Hz no actions should occur");
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
        assertNull(bay.lockoutReason());
    }

    @Test
    void tickAtLowFrequencyTriggersUflsShedding() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        solver.uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        // 47.5 Hz — below P4 threshold (49.5 Hz), UFLS must shed.
        int actions = solver.tick(0L, 47.5, List.of());
        // breakerMiddleware.evaluate returns false (no load sample),
        // uflsController.evaluate returns [nodePos] -> 1 action.
        assertEquals(1, actions, "at 47.5 Hz exactly one UFLS shed action must occur");

        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());
    }

    @Test
    void tickAtLowFrequencyMoreActionsThanNormal() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        solver.uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        int actionsNormal = solver.tick(0L, 50.0, List.of());
        // Reset bay state for fair comparison.
        bay.openBreaker();
        bay.clearLockout();

        int actionsLow = solver.tick(0L, 47.5, List.of());

        assertTrue(actionsLow > actionsNormal,
                "Low-frequency actions (" + actionsLow + ") must exceed normal (" + actionsNormal + ")");
    }

    // -----------------------------------------------------------------------
    // tick() — overload trip via load sample
    // -----------------------------------------------------------------------

    @Test
    void tickWithOverloadSampleSchedulesTrip() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // Load exceeds wattTripLimit but not maxRatedWatts -> delayed trip scheduled.
        int actions = solver.tick(0L, 50.0, List.of(new GridProtectionSolver.LoadSample(nodePos, 60_000.0)));
        assertEquals(1, actions, "overload sample must trigger scheduling");
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    // -----------------------------------------------------------------------
    // tick() — arc-flash trip via load sample
    // -----------------------------------------------------------------------

    @Test
    void tickWithArcFlashSampleTripsImmediately() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // Load exceeds maxRatedWatts -> immediate arc-flash trip.
        int actions = solver.tick(0L, 50.0, List.of(new GridProtectionSolver.LoadSample(nodePos, 150_000.0)));
        assertEquals(1, actions, "arc-flash sample must trip immediately");
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.ARC_FLASH, bay.lockoutReason());
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
    }

    // -----------------------------------------------------------------------
    // tick() — multiple load samples
    // -----------------------------------------------------------------------

    @Test
    void tickWithMultipleSamples() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long pos1 = 1L, pos2 = 2L;
        CabinetBayState bay1 = new CabinetBayState(1);
        bay1.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(pos1, bay1, 100_000L));

        CabinetBayState bay2 = new CabinetBayState(1);
        bay2.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(pos2, bay2, 100_000L));

        // pos1: normal load, pos2: overload.
        List<GridProtectionSolver.LoadSample> samples = List.of(
                new GridProtectionSolver.LoadSample(pos1, 30_000.0),
                new GridProtectionSolver.LoadSample(pos2, 60_000.0));

        int actions = solver.tick(0L, 50.0, samples);
        assertEquals(1, actions, "only pos2 should trigger");
        assertEquals(BreakerPosition.OPEN, bay1.breakerPosition());
        assertTrue(scheduler.isScheduled(pos2, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
    }

    // -----------------------------------------------------------------------
    // tick() — UFLS + overload combined
    // -----------------------------------------------------------------------

    @Test
    void tickCombinedUflsAndOverload() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long pos1 = 1L, pos2 = 2L;

        // pos1: UFLS-capable, normal load.
        CabinetBayState bay1 = new CabinetBayState(1);
        bay1.setWattTripLimit(50_000L);
        bay1.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(pos1, bay1, 100_000L));
        solver.uflsController().register(
                new UflsController.UflsBay(pos1, bay1));

        // pos2: overload sample.
        CabinetBayState bay2 = new CabinetBayState(1);
        bay2.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(pos2, bay2, 100_000L));

        // 47.5 Hz -> UFLS sheds pos1; overload sample trips pos2.
        List<GridProtectionSolver.LoadSample> samples = List.of(
                new GridProtectionSolver.LoadSample(pos1, 30_000.0),
                new GridProtectionSolver.LoadSample(pos2, 60_000.0));

        int actions = solver.tick(0L, 47.5, samples);
        // uflsController.evaluate returns [pos1] -> 1 action
        // breakerMiddleware.evaluate(pos2) returns true -> 1 action
        // total = 2
        assertEquals(2, actions, "combined UFLS shed + overload must yield 2 actions");

        assertEquals(BreakerPosition.TRIPPED, bay1.breakerPosition());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay1.lockoutReason());
        assertEquals(BreakerPosition.OPEN, bay2.breakerPosition());
        assertTrue(scheduler.isScheduled(pos2, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
    }

    // -----------------------------------------------------------------------
    // tick() — foreign events are not consumed
    // -----------------------------------------------------------------------

    @Test
    void tickDoesNotConsumeForeignEvents() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // Schedule a foreign event at tick 0.
        Key foreignKind = new Key("othermod", "some_action");
        scheduler.schedule(0L, nodePos, 99, foreignKind, "payload");

        int actions = solver.tick(0L, 50.0, List.of());
        assertEquals(0, actions, "no protection actions at normal load");

        // Foreign event must still be scheduled (re-scheduled by BreakerMiddleware).
        assertTrue(scheduler.isScheduled(nodePos, 99, foreignKind),
                "foreign event must remain after tick");
    }

    // -----------------------------------------------------------------------
    // tick() — idempotent UFLS (already-shed bay not shed again)
    // -----------------------------------------------------------------------

    @Test
    void tickIdempotentUfls() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        solver.breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        solver.uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        // First tick at 47.5 Hz -> shed.
        int actions1 = solver.tick(0L, 47.5, List.of());
        assertEquals(1, actions1);
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());

        // Second tick at 47.5 Hz -> no additional shed (idempotent).
        int actions2 = solver.tick(0L, 47.5, List.of());
        assertEquals(0, actions2, "second tick at same frequency must not shed again");
    }

    // -----------------------------------------------------------------------
    // tick() — eStopCircuit accessible
    // -----------------------------------------------------------------------

    @Test
    void eStopCircuitAccessible() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        EStopCircuit eStop = solver.eStopCircuit();
        assertNotNull(eStop);
        assertEquals(0, eStop.zoneCount());
    }

    // -----------------------------------------------------------------------
    // tick() — scheduler() returns the same instance
    // -----------------------------------------------------------------------

    @Test
    void schedulerReturnsSameInstance() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        assertSame(scheduler, solver.scheduler());
    }

    // -----------------------------------------------------------------------
    // tick() — breakerMiddleware() returns the same instance
    // -----------------------------------------------------------------------

    @Test
    void breakerMiddlewareReturnsSameInstance() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        assertNotNull(solver.breakerMiddleware());
        assertSame(solver.breakerMiddleware(), solver.breakerMiddleware());
    }

    // -----------------------------------------------------------------------
    // tick() — uflsController() returns the same instance
    // -----------------------------------------------------------------------

    @Test
    void uflsControllerReturnsSameInstance() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        assertNotNull(solver.uflsController());
        assertSame(solver.uflsController(), solver.uflsController());
    }
}
