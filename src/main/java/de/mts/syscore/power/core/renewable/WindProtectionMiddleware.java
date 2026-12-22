package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java obstruction and overspeed protection middleware for wind turbines.
 * Shares {@link EventScheduler} safely by re-scheduling all foreign event kinds verbatim.
 */
public final class WindProtectionMiddleware {

    public static final int OVERSPEED_SUB_ID = 50;
    public static final long OVERSPEED_DELAY_TICKS = 40L;
    public static final Key OVERSPEED_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "wind_overspeed_trip");

    private final Map<Long, WindTurbineState> monitored = new HashMap<>();

    public void monitor(long nodePos, WindTurbineState state) {
        monitored.put(nodePos, Objects.requireNonNull(state, "state"));
    }

    public void unmonitor(long nodePos, EventScheduler<Object> scheduler) {
        monitored.remove(nodePos);
        scheduler.cancel(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND);
    }

    public int monitoredCount() {
        return monitored.size();
    }

    /**
     * Evaluates rotor obstruction and overspeed protection for one monitored wind turbine.
     *
     * @return true if a trip fired or an event was scheduled/cancelled
     */
    public boolean evaluate(long nodePos, long nowTick, EventScheduler<Object> scheduler) {
        WindTurbineState state = monitored.get(nodePos);
        if (state == null) {
            return false;
        }
        if (!state.isFormed() || state.isLotoLocked() || state.lockoutReason() != null || !state.isRunning()) {
            return scheduler.cancel(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND);
        }
        if (!state.isRotorClear()) {
            scheduler.cancel(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.ROTOR_OBSTRUCTED);
            return true;
        }
        if (state.rotorRpm() > state.spec().maxSafeRpm() * 1.05) {
            scheduler.cancel(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
            return true;
        }
        if (state.rotorRpm() > state.spec().maxSafeRpm()) {
            if (!scheduler.isScheduled(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERSPEED_DELAY_TICKS,
                        nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND, null);
                return true;
            }
            return false;
        }
        return scheduler.cancel(nodePos, OVERSPEED_SUB_ID, OVERSPEED_TRIP_KIND);
    }

    /** Consumes due wind overspeed trips and re-schedules all foreign events verbatim. */
    public int applyDueTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERSPEED_TRIP_KIND.equals(event.kind())) {
                WindTurbineState state = monitored.get(event.nodePos());
                if (state != null && state.lockoutReason() == null) {
                    state.applyLockout(PowerGridLockouts.OVERSPEED_BRAKE);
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
