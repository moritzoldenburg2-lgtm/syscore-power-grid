package de.mts.syscore.power.core.generation;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java protection middleware for generators and synchronous condensers.
 * Shares {@link EventScheduler} safely by re-scheduling all foreign event kinds verbatim.
 */
public final class GeneratorProtectionMiddleware {

    public static final int OVERLOAD_SUB_ID = 30;
    public static final long OVERLOAD_TRIP_DELAY_TICKS = 100L;

    public static final Key OVERLOAD_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "generator_overload_trip");

    private final Map<Long, GeneratorState> monitored = new HashMap<>();

    public void monitor(long nodePos, GeneratorState state) {
        monitored.put(nodePos, Objects.requireNonNull(state, "state"));
    }

    public void unmonitor(long nodePos, EventScheduler<Object> scheduler) {
        monitored.remove(nodePos);
        scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
    }

    public int monitoredCount() {
        return monitored.size();
    }

    /**
     * Evaluates overspeed and delayed overload protection for one monitored generator.
     *
     * @return true when a protection fault fired or a trip event was scheduled/cancelled
     */
    public boolean evaluate(long nodePos, long nowTick, EventScheduler<Object> scheduler) {
        GeneratorState state = monitored.get(nodePos);
        if (state == null) {
            return false;
        }
        if (state.isLotoLocked() || !state.isFormed() || state.lockoutReason() != null) {
            return scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
        }
        if (state.rotorHz() >= GeneratorSpec.OVERSPEED_THRESHOLD_HZ) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
            return true;
        }
        if (state.canSupplyActivePower() && state.lastOutputWatts() > state.spec().overloadTripWatts()) {
            if (!scheduler.isScheduled(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERLOAD_TRIP_DELAY_TICKS,
                        nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND, null);
                return true;
            }
            return false;
        }
        return scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
    }

    /** Consumes due generator trips and re-schedules all foreign events verbatim. */
    public int applyDueTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERLOAD_TRIP_KIND.equals(event.kind())) {
                GeneratorState state = monitored.get(event.nodePos());
                if (state != null && state.lockoutReason() == null) {
                    state.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
                    tripped++;
                }
            } else {
                scheduler.schedule(event.triggerTick(), event.nodePos(), event.subId(),
                        event.kind(), event.payload());
            }
        }
        return tripped;
    }
}
