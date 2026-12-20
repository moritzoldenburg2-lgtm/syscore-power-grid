package de.mts.syscore.power.core.protection;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Breaker protection middleware (pure Java).
 *
 * <p>Monitors the load of a bay against its configured watt trip limit and the rated
 * maximum watts. Overload trips are delayed and scheduled exclusively through the
 * open-core {@link EventScheduler}; if the load drops below the limit in time, the
 * pending trip is cancelled. Short-circuit / arc-flash trips fire immediately.
 */
public final class BreakerMiddleware {

    /** Delay (ticks) between overload detection and the delayed trip. */
    public static final long OVERLOAD_TRIP_DELAY_TICKS = 100L;

    /** Scheduler event kind for delayed overload trips. */
    public static final Key OVERLOAD_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "overload_trip");

    /** Scheduler event kind for immediate arc-flash trips. */
    public static final Key ARC_FLASH_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "arc_flash_trip");

    /**
     * One monitored bay.
     *
     * @param nodePos        packed grid node position (unique per bay)
     * @param bay            the bay state to trip
     * @param maxRatedWatts  absolute rating of the installed equipment
     */
    public record MonitoredBay(long nodePos, CabinetBayState bay, long maxRatedWatts) {

        public MonitoredBay {
            Objects.requireNonNull(bay, "bay");
            if (maxRatedWatts <= 0) {
                throw new IllegalArgumentException("maxRatedWatts must be > 0");
            }
        }
    }

    private final Map<Long, MonitoredBay> monitored = new HashMap<>();

    /** Registers (or replaces) a bay under monitoring. */
    public void monitor(MonitoredBay entry) {
        monitored.put(entry.nodePos(), Objects.requireNonNull(entry, "entry"));
    }

    /** Stops monitoring a bay and cancels all pending trips of it. */
    public void unmonitor(long nodePos, EventScheduler<?> scheduler) {
        monitored.remove(nodePos);
        scheduler.cancelAll(nodePos);
    }

    public MonitoredBay monitored(long nodePos) {
        return monitored.get(nodePos);
    }

    public int monitoredCount() {
        return monitored.size();
    }

    /**
     * Evaluates the current load of a bay.
     *
     * <ul>
     *   <li>Load above {@code maxRatedWatts} (short circuit / arc flash): immediate trip.</li>
     *   <li>Load above {@code wattTripLimit}: schedules a delayed overload trip if none pending.</li>
     *   <li>Load back below the limit: cancels the pending overload trip.</li>
     * </ul>
     *
     * @return true when a trip was triggered or a pending trip was scheduled/cancelled
     */
    public boolean evaluate(long nodePos, double currentWatts, long nowTick, EventScheduler<Object> scheduler) {
        MonitoredBay entry = monitored.get(nodePos);
        if (entry == null) {
            return false;
        }
        long limit = Math.min(entry.bay().wattTripLimit(), entry.maxRatedWatts());
        if (currentWatts > entry.maxRatedWatts()) {
            // Short circuit / arc flash: immediate trip, no scheduler delay.
            tripArcFlash(nodePos, scheduler);
            return true;
        }
        if (currentWatts > limit) {
            if (!scheduler.isScheduled(nodePos, 0, OVERLOAD_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERLOAD_TRIP_DELAY_TICKS, nodePos, 0, OVERLOAD_TRIP_KIND, null);
            }
            return true;
        }
        // Load dropped in time: cancel any pending overload trip.
        return scheduler.cancel(nodePos, 0, OVERLOAD_TRIP_KIND);
    }

    /** Immediate arc-flash / short-circuit trip. */
    public void tripArcFlash(long nodePos, EventScheduler<Object> scheduler) {
        MonitoredBay entry = monitored.get(nodePos);
        scheduler.cancel(nodePos, 0, OVERLOAD_TRIP_KIND);
        if (entry != null) {
            entry.bay().tripBreaker();
            entry.bay().applyLockout(PowerGridLockouts.ARC_FLASH);
        }
    }

    /**
     * Applies all due overload (and arc-flash) trips from the scheduler.
     *
     * <p><b>Shared-scheduler safety:</b> the scheduler is shared with other subsystems and
     * {@link EventScheduler#pollDue(long)} returns <em>every</em> due event and removes its
     * target from the pending deadlines. Foreign event kinds must therefore NOT be silently
     * dropped: each foreign event is immediately re-scheduled with its original
     * {@code triggerTick}, {@code nodePos}, {@code subId}, {@code kind} and {@code payload}
     * via {@link EventScheduler#schedule(long, long, int, de.mts.syscore.api.key.Key, Object)}
     * (not {@code scheduleIfAbsent}, since the target was already removed from the deadlines),
     * so its owner still sees and can process it. Only this middleware's own kinds
     * ({@link #OVERLOAD_TRIP_KIND} and {@link #ARC_FLASH_TRIP_KIND}) are consumed here.
     *
     * @return number of bays tripped
     */
    public int applyDueOverloadTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERLOAD_TRIP_KIND.equals(event.kind())) {
                MonitoredBay entry = monitored.get(event.nodePos());
                if (entry != null && entry.bay().breakerPosition() != BreakerPosition.TRIPPED) {
                    entry.bay().tripBreaker();
                    entry.bay().applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
                    tripped++;
                }
            } else if (ARC_FLASH_TRIP_KIND.equals(event.kind())) {
                MonitoredBay entry = monitored.get(event.nodePos());
                if (entry != null && entry.bay().breakerPosition() != BreakerPosition.TRIPPED) {
                    entry.bay().tripBreaker();
                    entry.bay().applyLockout(PowerGridLockouts.ARC_FLASH);
                    tripped++;
                }
            } else {
                // Foreign event of another subsystem: pollDue already removed it from the
                // deadlines, so re-schedule it verbatim so its owner can still see it.
                scheduler.schedule(event.triggerTick(), event.nodePos(), event.subId(),
                        event.kind(), event.payload());
            }
        }
        return tripped;
    }
}