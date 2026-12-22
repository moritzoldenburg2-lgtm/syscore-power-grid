package de.mts.syscore.power.core.storage;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java thermal, quench, and overload protection middleware for energy storage units.
 * Shares {@link EventScheduler} safely by re-scheduling all foreign event kinds verbatim.
 */
public final class StorageProtectionMiddleware {

    public static final int OVERLOAD_SUB_ID = 40;
    public static final long OVERLOAD_TRIP_DELAY_TICKS = 100L;

    public static final Key OVERLOAD_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "storage_overload_trip");

    private final Map<Long, EnergyStorageState> monitored = new HashMap<>();

    public void monitor(long nodePos, EnergyStorageState state) {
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
     * Steps thermal state and evaluates quench / thermal-runaway / overload protection.
     *
     * @return true when a protection fault fired or a trip event was scheduled/cancelled
     */
    public boolean evaluateAndStepThermal(long nodePos, long nowTick, EventScheduler<Object> scheduler) {
        EnergyStorageState state = monitored.get(nodePos);
        if (state == null) {
            return false;
        }
        StorageSpec spec = state.spec();
        if (state.isLotoLocked() || !state.isFormed() || state.lockoutReason() != null) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            stepCoolingOnly(state);
            return false;
        }

        // SMES quench check when cryo SF6 drops below minimum while energized.
        if (spec.family() == StorageFamily.SMES_MULTIBLOCK
                && state.storedWt() > 0L
                && (state.mediumAmountMb() < spec.minRequiredMediumMb()
                || state.tempC() >= spec.quenchTempC())) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.triggerQuench();
            return true;
        }

        // Thermal step based on active charge/discharge load relative to rated power.
        double activeWatts = Math.max(state.lastChargeWatts(), state.lastDischargeWatts());
        double ratedWatts = Math.max(1.0, Math.max(spec.maxChargeWatts(), spec.maxDischargeWatts()));
        double normLoad = activeWatts / ratedWatts;
        double lossScale = Math.max(0.02, 1.0 - spec.roundTripEfficiency());
        double heatGain = normLoad > 0.0 ? 8.0 * lossScale * normLoad : 0.0;
        double coolingCoeff = spec.family() == StorageFamily.SMES_MULTIBLOCK
                ? (state.hasRequiredMedium() ? 0.045 : 0.005)
                : (state.hasRequiredMedium() ? 0.025 : 0.008);
        double prevTemp = state.tempC();
        double nextTemp = Math.max(EnergyStorageState.AMBIENT_TEMP_C,
                prevTemp + heatGain - (prevTemp - EnergyStorageState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setTempC(nextTemp);

        if (spec.family() == StorageFamily.SMES_MULTIBLOCK
                && (prevTemp >= spec.quenchTempC() || nextTemp >= spec.quenchTempC())
                && state.storedWt() > 0L) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.triggerQuench();
            return true;
        }

        if (Double.isFinite(spec.thermalRunawayTempC())
                && (prevTemp >= spec.thermalRunawayTempC() || nextTemp >= spec.thermalRunawayTempC())) {
            scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
            state.applyLockout(PowerGridLockouts.THERMAL_RUNAWAY);
            return true;
        }

        boolean overloaded = state.lastChargeWatts() > spec.maxChargeWatts() * StorageSpec.OVERLOAD_TRIP_MULTIPLIER
                || state.lastDischargeWatts() > spec.maxDischargeWatts() * StorageSpec.OVERLOAD_TRIP_MULTIPLIER;
        if (overloaded) {
            if (!scheduler.isScheduled(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERLOAD_TRIP_DELAY_TICKS,
                        nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND, null);
                return true;
            }
            return false;
        }
        return scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
    }

    private static void stepCoolingOnly(EnergyStorageState state) {
        double coolingCoeff = state.spec().family() == StorageFamily.SMES_MULTIBLOCK ? 0.03 : 0.02;
        double nextTemp = Math.max(EnergyStorageState.AMBIENT_TEMP_C,
                state.tempC() - (state.tempC() - EnergyStorageState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setTempC(nextTemp);
    }

    /** Consumes due storage trips and re-schedules all foreign events verbatim. */
    public int applyDueTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERLOAD_TRIP_KIND.equals(event.kind())) {
                EnergyStorageState state = monitored.get(event.nodePos());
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
