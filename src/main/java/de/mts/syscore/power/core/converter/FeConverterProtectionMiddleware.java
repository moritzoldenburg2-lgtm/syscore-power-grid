package de.mts.syscore.power.core.converter;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java protection and thermal stepping middleware for bidirectional FE converters.
 * Shares {@link EventScheduler} safely by re-scheduling all foreign event kinds verbatim.
 */
public final class FeConverterProtectionMiddleware {

    public static final int OVERLOAD_SUB_ID = 20;
    public static final long OVERLOAD_TRIP_DELAY_TICKS = 100L;
    public static final Key OVERLOAD_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "converter_overload_trip");

    private final Map<Long, FeConverterState> monitored = new HashMap<>();

    public void monitor(long nodePos, FeConverterState state) {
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
     * Steps converter temperature and enforces quench, thermal runaway, and delayed overload rules.
     *
     * @return true if a lockout fired or an overload event was scheduled/cancelled
     */
    public boolean evaluateAndStepThermal(long nodePos, double demandedWatts,
                                          long nowTick, EventScheduler<Object> scheduler) {
        FeConverterState state = monitored.get(nodePos);
        if (state == null) {
            return false;
        }
        FeConverterSpec spec = state.spec();
        double demand = Double.isFinite(demandedWatts) ? Math.max(0.0, demandedWatts) : 0.0;

        if (state.isLotoLocked() || !state.isFormed() || state.lockoutReason() != null) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.clearLiveMetrics();
            stepCoolingOnly(state, spec);
            return false;
        }

        // Immediate SF6 / quench check on PT7..PT8 under load.
        if (demand > 0.0 && spec.requiresSf6()
                && (state.sf6AmountMb() < spec.requiredSf6Mb() || demand > state.tier().nominalWatts())) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.QUENCH);
            return true;
        }

        double lossFactor = (1.0 / spec.efficiency()) - 1.0;
        double actualLoss = demand * lossFactor;
        double nominalLoss = state.tier().nominalWatts() * lossFactor;
        double normLoss = nominalLoss > 0.0 ? actualLoss / nominalLoss : 0.0;
        double heatGain = state.canOperate() ? 1.5 * normLoss : 0.0;

        double sf6Factor = !spec.requiresSf6() ? 1.0
                : (state.sf6AmountMb() >= spec.requiredSf6Mb() ? 1.5 : 0.25);
        double prevTemp = state.tempC();
        double coolingCoeff = (0.006 + state.heatsinkCount() * 0.012) * sf6Factor;
        double nextTemp = Math.max(
                FeConverterState.AMBIENT_TEMP_C,
                prevTemp + heatGain - (prevTemp - FeConverterState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setTempC(nextTemp);

        if (spec.requiresSf6() && (prevTemp >= FeConverterState.QUENCH_TEMP_C
                || nextTemp >= FeConverterState.QUENCH_TEMP_C)) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.QUENCH);
            return true;
        }
        if (prevTemp >= FeConverterState.CRITICAL_RUNAWAY_TEMP_C
                || nextTemp >= FeConverterState.CRITICAL_RUNAWAY_TEMP_C) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.THERMAL_RUNAWAY);
            return true;
        }

        if (state.canOperate() && demand > state.maxWattsLimit()) {
            if (!scheduler.isScheduled(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERLOAD_TRIP_DELAY_TICKS,
                        nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND, null);
                return true;
            }
            return false;
        }
        return scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
    }

    private static void stepCoolingOnly(FeConverterState state, FeConverterSpec spec) {
        double sf6Factor = !spec.requiresSf6() ? 1.0
                : (state.sf6AmountMb() >= spec.requiredSf6Mb() ? 1.5 : 0.25);
        double coolingCoeff = (0.006 + state.heatsinkCount() * 0.012) * sf6Factor;
        double nextTemp = Math.max(
                FeConverterState.AMBIENT_TEMP_C,
                state.tempC() - (state.tempC() - FeConverterState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setTempC(nextTemp);
    }

    /** Consumes due converter overload trips and re-schedules all foreign events verbatim. */
    public int applyDueTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERLOAD_TRIP_KIND.equals(event.kind())) {
                FeConverterState state = monitored.get(event.nodePos());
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
