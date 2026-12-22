package de.mts.syscore.power.core;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.ConnectedBusShape;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.EStopCircuit;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.core.protection.N1RedundancyAnalyzer;
import de.mts.syscore.power.core.protection.UflsController;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure-Java kernel tests for CabinetBayState semantics — no Minecraft imports.
 *
 * <p>Tests cover: module install/remove, breaker close/open/trip/reset, LOTO,
 * wattTripLimit-triggered trips, UFLS priority thresholds, and lockoutReason.
 */
class PowerGridProtectionTest {

    // ---- module installation ----

    @Test
    void installModuleFits() {
        CabinetBayState bay = new CabinetBayState(1); // PT1 → 600 V → HALF_BLOCK_LV
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertTrue(bay.installModule(TerminalModuleKind.BREAKER_CLAMP));
        assertEquals(2, bay.modules().size());
    }

    @Test
    void installModuleDuplicatesAllowedUntilSlotCount() {
        // Phase-2-Semantik: identische Klemmen sind bis SLOT_COUNT=4 erlaubt.
        CabinetBayState bay = new CabinetBayState(1);
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertEquals(4, bay.modules().size());
        // 5. Klemme muss abgelehnt werden (SLOT_COUNT erreicht).
        assertFalse(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertEquals(4, bay.modules().size());
    }

    @Test
    void installModuleWrongClassFails() {
        CabinetBayState bay = new CabinetBayState(1); // LV
        assertFalse(bay.installModule(TerminalModuleKind.HV_FEED_THROUGH_CLAMP)); // HV
    }

    @Test
    void installModuleLv230OnlyFailsForHV() {
        CabinetBayState bay = new CabinetBayState(5); // PT5 → 20 kV → FULL_BLOCK_HV
        // IT_UPS_FEED_CLAMP requires AC_230V voltage tier, so it should fail for HV
        assertFalse(bay.installModule(TerminalModuleKind.IT_UPS_FEED_CLAMP));
    }

    @Test
    void removeModule() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP);
        assertTrue(bay.removeModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertFalse(bay.removeModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
    }

    // ---- breaker operations ----

    @Test
    void initialBreakerOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void closeBreakerSucceeds() {
        CabinetBayState bay = new CabinetBayState(1);
        assertTrue(bay.closeBreaker());
        assertEquals(BreakerPosition.CLOSED, bay.breakerPosition());
    }

    @Test
    void closeBreakerFailsUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.closeBreaker());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void closeBreakerFailsUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertFalse(bay.closeBreaker());
    }

    @Test
    void openBreakerAlwaysWorks() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.openBreaker();
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void tripBreakerAlwaysWorks() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    @Test
    void resetTripSucceeds() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        assertTrue(bay.resetTrip());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void resetTripFailsWhenNotTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        assertFalse(bay.resetTrip());
    }

    @Test
    void resetTripFailsUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.resetTrip());
    }

    // ---- conducting state ----

    @Test
    void isConductingClosedNoLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        assertTrue(bay.isConducting());
    }

    @Test
    void isConductingFalseWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseWhenTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.tripBreaker();
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertFalse(bay.isConducting());
    }

    // ---- LOTO ----

    @Test
    void setLotoLockedSetsBreakerOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        UUID actor = UUID.randomUUID();
        assertTrue(bay.setLotoLocked(true, actor));
        assertTrue(bay.isLotoLocked());
        assertEquals(actor, bay.lotoActorId());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void setLotoClearsLock() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertTrue(bay.setLotoLocked(false, null));
        assertFalse(bay.isLotoLocked());
        assertNull(bay.lotoActorId());
    }

    // ---- door ----

    @Test
    void doorBlockingWhenClosed() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setDoorVariant(DoorVariant.SOLID);
        // Eine geschlossene Tuer blockiert das manuelle Schalten.
        assertTrue(bay.isDoorBlocking());
        bay.setDoorOpen(true);
        assertFalse(bay.isDoorBlocking());
    }

    @Test
    void doorNotBlockingWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setDoorVariant(DoorVariant.SOLID);
        bay.setDoorOpen(true);
        assertFalse(bay.isDoorBlocking());
    }

    // ---- visual state ----

    @Test
    void visualStateOnlineWhenClosed() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        assertEquals(PowerVisualState.ONLINE, bay.visualState());
    }

    @Test
    void visualStateOffWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(PowerVisualState.OFF, bay.visualState());
    }

    @Test
    void visualStateLockoutUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertEquals(PowerVisualState.LOCKOUT, bay.visualState());
    }

    @Test
    void visualStateWithLiveTelemetry() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(10_000L);
        assertEquals(PowerVisualState.OFF, bay.visualState(0.0, 230.0));
        bay.closeBreaker();
        assertEquals(PowerVisualState.IDLE, bay.visualState(0.0, 230.0));
        assertEquals(PowerVisualState.ONLINE, bay.visualState(5_000.0, 230.0));
        assertEquals(PowerVisualState.OVERLOAD, bay.visualState(10_001.0, 230.0));
        bay.tripBreaker();
        assertEquals(PowerVisualState.LOCKOUT, bay.visualState(0.0, 230.0));
    }

    @Test
    void visualStateLockoutUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertEquals(PowerVisualState.LOCKOUT, bay.visualState());
    }

    // ---- wattTripLimit ----

    @Test
    void wattTripLimitDefault() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(bay.tier().nominalWatts(), bay.wattTripLimit());
    }

    @Test
    void setWattTripLimit() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50000L);
        assertEquals(50000L, bay.wattTripLimit());
    }

    @Test
    void setWattTripLimitZeroThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(IllegalArgumentException.class, () -> bay.setWattTripLimit(0));
    }

    // ---- UFLS priority thresholds ----

    @Test
    void uflsP1ShedBelow48() {
        assertTrue(UflsPriority.P1.shouldShedAt(47.9));
        assertFalse(UflsPriority.P1.shouldShedAt(48.0));
    }

    @Test
    void uflsP2ShedBelow485() {
        assertTrue(UflsPriority.P2.shouldShedAt(48.4));
        assertFalse(UflsPriority.P2.shouldShedAt(48.5));
    }

    @Test
    void uflsP3ShedBelow49() {
        assertTrue(UflsPriority.P3.shouldShedAt(48.9));
        assertFalse(UflsPriority.P3.shouldShedAt(49.0));
    }

    @Test
    void uflsP4ShedBelow495() {
        assertTrue(UflsPriority.P4.shouldShedAt(49.4));
        assertFalse(UflsPriority.P4.shouldShedAt(49.5));
    }

    @Test
    void uflsNoneNeverSheds() {
        assertFalse(UflsPriority.NONE.shouldShedAt(0.0));
        assertFalse(UflsPriority.NONE.shouldShedAt(40.0));
        assertFalse(UflsPriority.NONE.shouldShedAt(50.0));
    }

    @Test
    void uflsSeverityOrder() {
        assertEquals(1, UflsPriority.P1.severity());
        assertEquals(2, UflsPriority.P2.severity());
        assertEquals(3, UflsPriority.P3.severity());
        assertEquals(4, UflsPriority.P4.severity());
        assertEquals(0, UflsPriority.NONE.severity());
    }

    // ---- lockoutReason ----

    @Test
    void applyLockoutSetsReasonAndTrips() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertEquals(PowerGridLockouts.E_STOP, bay.lockoutReason());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    @Test
    void clearLockoutClearsReasonButKeepsTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertNotNull(bay.lockoutReason());
        bay.clearLockout();
        assertNull(bay.lockoutReason());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    // ---- role ----

    @Test
    void defaultRoleFeeder() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(CabinetRole.FEEDER, bay.role());
    }

    @Test
    void setRole() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setRole(CabinetRole.OUTGOING);
        assertEquals(CabinetRole.OUTGOING, bay.role());
    }

    // ---- null safety ----

    @Test
    void nullTierThrows() {
        assertThrows(NullPointerException.class, () -> new CabinetBayState((de.mts.syscore.api.tier.IPowerTier) null));
    }

    @Test
    void nullRoleThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setRole(null));
    }

    @Test
    void nullModuleThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.installModule(null));
    }

    @Test
    void nullUflsPriorityThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setUflsPriority(null));
    }

    @Test
    void nullDoorVariantThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setDoorVariant(null));
    }

    // ---- tier level ----

    @Test
    void tierLevel() {
        CabinetBayState bay = new CabinetBayState(3);
        assertEquals(3, bay.tierLevel());
    }

    // ---- unmodifiable modules list ----

    @Test
    void modulesListUnmodifiable() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(UnsupportedOperationException.class, () -> bay.modules().add(TerminalModuleKind.FEED_THROUGH_CLAMP));
    }

    // ==================================================================
    // ---- Schutz-Kernel-Tests (protection package, pure Java) ----
    // ==================================================================

    // ---- (1) Ueberlast-Trip: delayed trip via EventScheduler ----

    @Test
    void overloadTripSchedulesAndApplies() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        long nodePos = 42L;
        long maxRated = 100_000L;
        bay.setWattTripLimit(50_000L);
        BreakerMiddleware middleware = new BreakerMiddleware();
        middleware.monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, maxRated));
        EventScheduler<Object> scheduler = new EventScheduler<>();

        // Load above the trip limit but below the rating -> delayed trip scheduled.
        assertTrue(middleware.evaluate(nodePos, 60_000.0, 0L, scheduler));
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));

        // Not yet due -> nothing happens.
        assertEquals(0, middleware.applyDueOverloadTrips(50L, scheduler));
        assertEquals(BreakerPosition.CLOSED, bay.breakerPosition());

        // Due now -> trip applied with OVERLOAD_TRIP lockout.
        assertEquals(1, middleware.applyDueOverloadTrips(100L, scheduler));
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.OVERLOAD_TRIP, bay.lockoutReason());
    }

    // ---- (2) Abbruch bei Lastreduktion ----

    @Test
    void overloadTripCancelledByLoadReduction() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        long nodePos = 7L;
        bay.setWattTripLimit(50_000L);
        BreakerMiddleware middleware = new BreakerMiddleware();
        middleware.monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        EventScheduler<Object> scheduler = new EventScheduler<>();

        assertTrue(middleware.evaluate(nodePos, 60_000.0, 0L, scheduler));
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));

        // Load drops below the limit in time -> pending trip cancelled.
        assertTrue(middleware.evaluate(nodePos, 40_000.0, 10L, scheduler));
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));

        // Even past the original deadline: breaker stays closed.
        assertEquals(0, middleware.applyDueOverloadTrips(100L, scheduler));
        assertEquals(BreakerPosition.CLOSED, bay.breakerPosition());
        assertNull(bay.lockoutReason());
    }

    // ---- (3) ARC_FLASH: immediate trip, no scheduler ----

    @Test
    void arcFlashLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        long nodePos = 99L;
        bay.setWattTripLimit(50_000L);
        BreakerMiddleware middleware = new BreakerMiddleware();
        middleware.monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        EventScheduler<Object> scheduler = new EventScheduler<>();

        // Load above the absolute rating -> immediate arc-flash trip.
        assertTrue(middleware.evaluate(nodePos, 150_000.0, 0L, scheduler));
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.ARC_FLASH, bay.lockoutReason());
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertEquals(0, scheduler.pendingCount());
    }

    // ---- (4) UFLS gestaffelt ----

    @Test
    void uflsStagedShed() {
        UflsController controller = new UflsController();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        CabinetBayState p1 = new CabinetBayState(1);
        CabinetBayState p2 = new CabinetBayState(1);
        CabinetBayState p3 = new CabinetBayState(1);
        CabinetBayState p4 = new CabinetBayState(1);
        p1.setUflsPriority(UflsPriority.P1);
        p2.setUflsPriority(UflsPriority.P2);
        p3.setUflsPriority(UflsPriority.P3);
        p4.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(1L, p1));
        controller.register(new UflsController.UflsBay(2L, p2));
        controller.register(new UflsController.UflsBay(3L, p3));
        controller.register(new UflsController.UflsBay(4L, p4));
        assertEquals(4, controller.registeredCount());

        // 47.9 Hz -> all four shed, in order P4, P3, P2, P1.
        List<Long> shed = controller.evaluate(47.9, scheduler);
        assertEquals(List.of(4L, 3L, 2L, 1L), shed);
        for (CabinetBayState bay : List.of(p1, p2, p3, p4)) {
            assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
            assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());
        }
    }

    @Test
    void uflsMildDropShedsOnlyP4() {
        UflsController controller = new UflsController();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        CabinetBayState p1 = new CabinetBayState(1);
        CabinetBayState p4 = new CabinetBayState(1);
        p1.setUflsPriority(UflsPriority.P1);
        p4.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(1L, p1));
        controller.register(new UflsController.UflsBay(4L, p4));

        // 49.2 Hz -> only P4 (< 49.5) sheds.
        assertEquals(List.of(4L), controller.evaluate(49.2, scheduler));
        assertEquals(BreakerPosition.TRIPPED, p4.breakerPosition());
        assertEquals(BreakerPosition.OPEN, p1.breakerPosition());
    }

    @Test
    void uflsNominalFrequencyShedsNothing() {
        UflsController controller = new UflsController();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        CabinetBayState p1 = new CabinetBayState(1);
        CabinetBayState p4 = new CabinetBayState(1);
        p1.setUflsPriority(UflsPriority.P1);
        p4.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(1L, p1));
        controller.register(new UflsController.UflsBay(4L, p4));

        // 50.0 Hz -> nominal, nothing sheds.
        assertTrue(controller.evaluate(50.0, scheduler).isEmpty());
        assertEquals(BreakerPosition.OPEN, p1.breakerPosition());
        assertEquals(BreakerPosition.OPEN, p4.breakerPosition());
    }

    // ---- (5) E_STOP ----

    @Test
    void eStopTripsAllBays() {
        EStopCircuit circuit = new EStopCircuit();
        NodePos pillar = new NodePos(0, 64, 0);
        NodePos sw1 = new NodePos(1, 64, 0);
        NodePos sw2 = new NodePos(2, 64, 0);
        NodePos sw3 = new NodePos(3, 64, 0);
        CabinetBayState bay1 = new CabinetBayState(1);
        CabinetBayState bay2 = new CabinetBayState(1);
        CabinetBayState bay3 = new CabinetBayState(1);
        bay1.closeBreaker();
        bay2.closeBreaker();
        bay3.closeBreaker();
        circuit.couple(pillar, sw1, bay1);
        circuit.couple(pillar, sw2, bay2);
        circuit.couple(pillar, sw3, bay3);
        assertEquals(1, circuit.zoneCount());
        assertEquals(3, circuit.zoneOf(pillar).switches().size());

        // Trigger -> all three bays tripped with E_STOP lockout.
        assertEquals(3, circuit.trigger(pillar));
        for (CabinetBayState bay : List.of(bay1, bay2, bay3)) {
            assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
            assertEquals(PowerGridLockouts.E_STOP, bay.lockoutReason());
        }
    }

    @Test
    void eStopUnknownPillarTripsNothing() {
        EStopCircuit circuit = new EStopCircuit();
        assertEquals(0, circuit.trigger(new NodePos(9, 9, 9)));
    }

    // ---- (6) N1-Redundanz ----

    @Test
    void n1RingSurvivesSingleLoss() {
        NodePos s = new NodePos(0, 64, 0);
        NodePos a = new NodePos(1, 64, 0);
        NodePos b = new NodePos(2, 64, 0);
        NodePos c = new NodePos(3, 64, 0);
        N1RedundancyAnalyzer analyzer = new N1RedundancyAnalyzer();

        // Ring S-A-B-C-S with a single source: two edge-disjoint paths from any target.
        N1RedundancyAnalyzer.Graph ring = new N1RedundancyAnalyzer.Graph();
        ring.addEdge(s, a);
        ring.addEdge(a, b);
        ring.addEdge(b, c);
        ring.addEdge(c, s);
        assertTrue(analyzer.isN1Redundant(ring, b, Set.of(s)));
        assertTrue(analyzer.isN1Redundant(ring, a, Set.of(s)));

        // Broken ring -> only one path remains.
        ring.removeEdge(c, s);
        assertFalse(analyzer.isN1Redundant(ring, b, Set.of(s)));
    }

    @Test
    void n1RadialLineNotRedundant() {
        NodePos s = new NodePos(0, 64, 0);
        NodePos t = new NodePos(1, 64, 0);
        N1RedundancyAnalyzer analyzer = new N1RedundancyAnalyzer();

        // Stichleitung S-T: single edge, no redundancy.
        N1RedundancyAnalyzer.Graph radial = new N1RedundancyAnalyzer.Graph();
        radial.addEdge(s, t);
        assertFalse(analyzer.isN1Redundant(radial, t, Set.of(s)));
    }

    // ---- (7) Solver 0-Tick ----

    @Test
    void solverZeroTickDeterministic() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        GridProtectionSolver solver = new GridProtectionSolver(scheduler);

        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.setWattTripLimit(50_000L);
        long nodePos = 5L;
        solver.breakerMiddleware().monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        CabinetBayState uflsBay = new CabinetBayState(1);
        uflsBay.setUflsPriority(UflsPriority.P4);
        solver.uflsController().register(new UflsController.UflsBay(6L, uflsBay));

        // Tick 0 at nominal frequency, load below limit -> no actions.
        assertEquals(0, solver.tick(0L, 50.0, List.of(new GridProtectionSolver.LoadSample(nodePos, 10_000.0))));

        // Tick 0 at 49.0 Hz with overload -> UFLS shed (P4) + overload schedule = 2 actions.
        int actions = solver.tick(0L, 49.0, List.of(new GridProtectionSolver.LoadSample(nodePos, 60_000.0)));
        assertEquals(2, actions);
        assertEquals(BreakerPosition.TRIPPED, uflsBay.breakerPosition());
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));

        // Deterministic repeat: same inputs, same action count.
        GridProtectionSolver solver2 = new GridProtectionSolver(new EventScheduler<>());
        CabinetBayState bay2 = new CabinetBayState(1);
        bay2.setWattTripLimit(50_000L);
        solver2.breakerMiddleware().monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay2, 100_000L));
        CabinetBayState uflsBay2 = new CabinetBayState(1);
        uflsBay2.setUflsPriority(UflsPriority.P4);
        solver2.uflsController().register(new UflsController.UflsBay(6L, uflsBay2));
        assertEquals(actions, solver2.tick(0L, 49.0, List.of(new GridProtectionSolver.LoadSample(nodePos, 60_000.0))));
    }

    // ---- (8) ConnectedBusShape ----

    @Test
    void connectedBusShapeComputation() {
        assertEquals(ConnectedBusShape.SINGLE, ConnectedBusShape.compute(false, false));
        assertEquals(ConnectedBusShape.LEFT, ConnectedBusShape.compute(true, false));
        assertEquals(ConnectedBusShape.RIGHT, ConnectedBusShape.compute(false, true));
        assertEquals(ConnectedBusShape.CENTER, ConnectedBusShape.compute(true, true));
    }

    // ---- (9) Klemmen-Kompatibilitaet ----

    @Test
    void terminalModuleLvFitsHalfBlockLv() {
        assertTrue(TerminalModuleKind.FEED_THROUGH_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P));
        assertTrue(TerminalModuleKind.BREAKER_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_230V));
        assertTrue(TerminalModuleKind.METERING_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.LV_1KV));
        // LV modules never fit HV cabinets.
        assertFalse(TerminalModuleKind.FEED_THROUGH_CLAMP.canInstallIn(CabinetClass.FULL_BLOCK_HV, VoltageTier.HV_110KV));
    }

    @Test
    void terminalModuleLv230OnlyRestrictions() {
        assertTrue(TerminalModuleKind.IT_UPS_FEED_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_230V));
        assertTrue(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.EXOTIC_48V));
        // 600 V is HALF_BLOCK_LV but not an LV/230 V class -> restricted clamps fail.
        assertFalse(TerminalModuleKind.IT_UPS_FEED_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P));
        assertFalse(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P));
    }

    @Test
    void terminalModuleHvFitsFullBlockHv() {
        assertTrue(TerminalModuleKind.HV_FEED_THROUGH_CLAMP.canInstallIn(CabinetClass.FULL_BLOCK_HV, VoltageTier.MV_20KV));
        assertTrue(TerminalModuleKind.HV_BREAKER_CLAMP.canInstallIn(CabinetClass.FULL_BLOCK_HV, VoltageTier.HV_110KV));
        assertTrue(TerminalModuleKind.ISOLATOR_LOTO_CLAMP.canInstallIn(CabinetClass.FULL_BLOCK_HV, VoltageTier.EHV_380KV));
        // HV modules never fit LV cabinets.
        assertFalse(TerminalModuleKind.HV_FEED_THROUGH_CLAMP.canInstallIn(CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P));
    }
}