package de.mts.syscore.power.core.protection;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import org.junit.jupiter.api.Test;

/**
 * Tests that BreakerMiddleware.applyDueOverloadTrips does NOT delete foreign
 * scheduler events — it must re-schedule them so their owners still see them.
 */
class BreakerMiddlewareForeignEventTest {

    /** Scheduler event kind for a foreign mod. */
    private static final Key FOREIGN_KIND = new Key("othermod", "some_action");

    @Test
    void foreignEventNotDeletedByApplyDueOverloadTrips() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        BreakerMiddleware middleware = new BreakerMiddleware();

        long nodePos = 42L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        middleware.monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // 1) Schedule our own overload-trip kind (will be consumed).
        long overloadTick = 200L;
        scheduler.schedule(overloadTick, nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND, null);

        // 2) Schedule a foreign event at the same tick.
        long foreignTick = 200L;
        scheduler.schedule(foreignTick, nodePos, 1, FOREIGN_KIND, "payload");

        // 3) Verify both are scheduled before polling.
        assertTrue(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertTrue(scheduler.isScheduled(nodePos, 1, FOREIGN_KIND));

        // 4) Apply due trips — overload trip should be consumed, foreign event re-scheduled.
        int tripped = middleware.applyDueOverloadTrips(200L, scheduler);
        assertEquals(1, tripped); // exactly one bay tripped

        // 5) The overload trip kind should no longer be scheduled.
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));

        // 6) The foreign event MUST still be scheduled (re-scheduled by middleware).
        assertTrue(scheduler.isScheduled(nodePos, 1, FOREIGN_KIND),
                "Foreign event must remain scheduled after applyDueOverloadTrips");

        // 7) Poll again — foreign event should now be deliverable.
        var due = scheduler.pollDue(200L);
        assertEquals(1, due.size());
        assertEquals(FOREIGN_KIND, due.get(0).kind());
    }

    @Test
    void onlyOwnKindsConsumed() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        BreakerMiddleware middleware = new BreakerMiddleware();

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        middleware.monitor(new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));

        // Schedule overload trip + arc flash trip + foreign event.
        long tick = 100L;
        scheduler.schedule(tick, nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND, null);
        scheduler.schedule(tick, nodePos, 2, BreakerMiddleware.ARC_FLASH_TRIP_KIND, null);
        scheduler.schedule(tick, nodePos, 3, FOREIGN_KIND, "data");

        int tripped = middleware.applyDueOverloadTrips(tick, scheduler);
        assertEquals(1, tripped); // only one bay, so max 1 trip

        // Both own kinds consumed.
        assertFalse(scheduler.isScheduled(nodePos, 0, BreakerMiddleware.OVERLOAD_TRIP_KIND));
        assertFalse(scheduler.isScheduled(nodePos, 2, BreakerMiddleware.ARC_FLASH_TRIP_KIND));

        // Foreign event still there.
        assertTrue(scheduler.isScheduled(nodePos, 3, FOREIGN_KIND));
    }
}
