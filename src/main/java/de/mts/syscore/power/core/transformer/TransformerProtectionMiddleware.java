package de.mts.syscore.power.core.transformer;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java protection and thermal stepping middleware for multiblock power transformers.
 * Shares {@link EventScheduler} safely by re-scheduling all foreign event kinds verbatim.
 */
public final class TransformerProtectionMiddleware {

    public static final int OVERLOAD_SUB_ID = 10;
    public static final int BUCHHOLZ_SUB_ID = 11;
    public static final long OVERLOAD_TRIP_DELAY_TICKS = 100L;
    public static final long BUCHHOLZ_TRIP_DELAY_TICKS = 60L;

    public static final Key OVERLOAD_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "transformer_overload_trip");
    public static final Key BUCHHOLZ_TRIP_KIND = new Key(PowerGridLockouts.NAMESPACE, "transformer_buchholz_trip");

    private final Map<Long, TransformerState> monitored = new HashMap<>();

    public void monitor(long nodePos, TransformerState state) {
        monitored.put(nodePos, Objects.requireNonNull(state, "state"));
    }

    public void unmonitor(long nodePos, EventScheduler<Object> scheduler) {
        monitored.remove(nodePos);
        cancelOwnEvents(nodePos, scheduler);
    }

    public int monitoredCount() {
        return monitored.size();
    }

    private static void cancelOwnEvents(long nodePos, EventScheduler<Object> scheduler) {
        scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
        scheduler.cancel(nodePos, BUCHHOLZ_SUB_ID, BUCHHOLZ_TRIP_KIND);
    }

    /**
     * Steps thermal state and evaluates protection rules for one monitored transformer.
     *
     * @return true when a protection fault fired or a trip event was scheduled/cancelled
     */
    public boolean evaluateAndStepThermal(long nodePos, double demandedOutputWatts,
                                          long nowTick, EventScheduler<Object> scheduler) {
        TransformerState state = monitored.get(nodePos);
        if (state == null) {
            return false;
        }
        TransformerSpec spec = state.spec();
        double demand = Double.isFinite(demandedOutputWatts) ? Math.max(0.0, demandedOutputWatts) : 0.0;

        if (state.isLotoLocked() || !state.isFormed() || state.lockoutReason() != null) {
            cancelOwnEvents(nodePos, scheduler);
            state.clearLiveWatts();
            stepCoolingOnly(state, spec);
            return false;
        }

        // Immediate cooling-starvation and quench protection under load.
        if (demand > 0.0) {
            if (spec.cooling() == CoolingMediumRequirement.SF6_CRYO
                    && (state.fluidAmountMb() < spec.requiredFluidMb() || demand > state.tier().nominalWatts())) {
                cancelOwnEvents(nodePos, scheduler);
                state.applyLockout(PowerGridLockouts.QUENCH);
                return true;
            }
            if (spec.cooling() == CoolingMediumRequirement.TRANSFORMER_OIL
                    && state.fluidAmountMb() < spec.requiredFluidMb()) {
                cancelOwnEvents(nodePos, scheduler);
                state.applyLockout(PowerGridLockouts.BUCHHOLZ_TRIP);
                return true;
            }
        }

        // Thermal step based on normalized loss watts and radiator/medium cooling.
        double lossFactor = (1.0 / spec.efficiency()) - 1.0;
        double actualLoss = demand * lossFactor;
        double nominalLoss = state.tier().nominalWatts() * lossFactor;
        double normLoss = nominalLoss > 0.0 ? actualLoss / nominalLoss : 0.0;
        double heatGain = state.canOperate() ? 1.2 * normLoss : 0.0;

        double mediumFactor = switch (spec.cooling()) {
            case DRY_AIR -> 1.0;
            case TRANSFORMER_OIL -> state.fluidAmountMb() >= spec.requiredFluidMb() ? 1.35 : 0.35;
            case SF6_CRYO -> state.fluidAmountMb() >= spec.requiredFluidMb() ? 1.60 : 0.25;
        };
        double prevTemp = state.coreTempC();
        double coolingCoeff = (0.008 + state.radiatorCount() * 0.006) * mediumFactor;
        double nextTemp = Math.max(
                TransformerState.AMBIENT_TEMP_C,
                prevTemp + heatGain - (prevTemp - TransformerState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setCoreTempC(nextTemp);

        // Critical thermal checks (trip immediately if already >= threshold or after this step).
        if (spec.cooling() == CoolingMediumRequirement.SF6_CRYO
                && (prevTemp >= TransformerState.QUENCH_TEMP_C
                || nextTemp >= TransformerState.QUENCH_TEMP_C)) {
            cancelOwnEvents(nodePos, scheduler);
            state.applyLockout(PowerGridLockouts.QUENCH);
            return true;
        }
        if (prevTemp >= TransformerState.CRITICAL_RUNAWAY_TEMP_C
                || nextTemp >= TransformerState.CRITICAL_RUNAWAY_TEMP_C) {
            cancelOwnEvents(nodePos, scheduler);
            state.applyLockout(PowerGridLockouts.THERMAL_RUNAWAY);
            return true;
        }

        boolean changed = false;
        if (spec.cooling() == CoolingMediumRequirement.TRANSFORMER_OIL) {
            if (nextTemp > TransformerState.BUCHHOLZ_WARN_TEMP_C) {
                if (!scheduler.isScheduled(nodePos, BUCHHOLZ_SUB_ID, BUCHHOLZ_TRIP_KIND)) {
                    scheduler.schedule(nowTick + BUCHHOLZ_TRIP_DELAY_TICKS,
                            nodePos, BUCHHOLZ_SUB_ID, BUCHHOLZ_TRIP_KIND, null);
                    changed = true;
                }
            } else {
                changed |= scheduler.cancel(nodePos, BUCHHOLZ_SUB_ID, BUCHHOLZ_TRIP_KIND);
            }
        }

        if (state.canOperate() && demand > state.wattTripLimit()) {
            if (!scheduler.isScheduled(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND)) {
                scheduler.schedule(nowTick + OVERLOAD_TRIP_DELAY_TICKS,
                        nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND, null);
                changed = true;
            }
        } else {
            changed |= scheduler.cancel(nodePos, OVERLOAD_SUB_ID, OVERLOAD_TRIP_KIND);
        }
        return changed;
    }

    private static void stepCoolingOnly(TransformerState state, TransformerSpec spec) {
        double mediumFactor = switch (spec.cooling()) {
            case DRY_AIR -> 1.0;
            case TRANSFORMER_OIL -> state.fluidAmountMb() >= spec.requiredFluidMb() ? 1.35 : 0.35;
            case SF6_CRYO -> state.fluidAmountMb() >= spec.requiredFluidMb() ? 1.60 : 0.25;
        };
        double coolingCoeff = (0.008 + state.radiatorCount() * 0.006) * mediumFactor;
        double nextTemp = Math.max(
                TransformerState.AMBIENT_TEMP_C,
                state.coreTempC() - (state.coreTempC() - TransformerState.AMBIENT_TEMP_C) * coolingCoeff);
        state.setCoreTempC(nextTemp);
    }

    /** Consumes due transformer trips and re-schedules all foreign events verbatim. */
    public int applyDueTrips(long nowTick, EventScheduler<Object> scheduler) {
        int tripped = 0;
        for (EventScheduler.ScheduledEvent<Object> event : scheduler.pollDue(nowTick)) {
            if (OVERLOAD_TRIP_KIND.equals(event.kind())) {
                TransformerState state = monitored.get(event.nodePos());
                if (state != null && state.lockoutReason() == null) {
                    state.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
                    tripped++;
                }
            } else if (BUCHHOLZ_TRIP_KIND.equals(event.kind())) {
                TransformerState state = monitored.get(event.nodePos());
                if (state != null && state.lockoutReason() == null) {
                    state.applyLockout(PowerGridLockouts.BUCHHOLZ_TRIP);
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
