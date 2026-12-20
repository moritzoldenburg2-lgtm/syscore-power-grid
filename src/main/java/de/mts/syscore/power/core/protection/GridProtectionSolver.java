package de.mts.syscore.power.core.protection;

import de.mts.syscore.api.sched.EventScheduler;

import java.util.Objects;

/**
 * Deterministic coordination of the protection stack (pure Java).
 *
 * <p>Wires {@link BreakerMiddleware}, {@link UflsController} and {@link EStopCircuit}
 * onto a single {@link EventScheduler} and evaluates everything in one deterministic,
 * 0-tick-capable pass. The platform layer feeds grid frequency and loads into it.
 */
public final class GridProtectionSolver {

    private final EventScheduler<Object> scheduler;
    private final BreakerMiddleware breakerMiddleware;
    private final UflsController uflsController;
    private final EStopCircuit eStopCircuit;

    public GridProtectionSolver(EventScheduler<Object> scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.breakerMiddleware = new BreakerMiddleware();
        this.uflsController = new UflsController();
        this.eStopCircuit = new EStopCircuit();
    }

    public EventScheduler<Object> scheduler() {
        return scheduler;
    }

    public BreakerMiddleware breakerMiddleware() {
        return breakerMiddleware;
    }

    public UflsController uflsController() {
        return uflsController;
    }

    public EStopCircuit eStopCircuit() {
        return eStopCircuit;
    }

    /**
     * One deterministic evaluation pass:
     * <ol>
     *   <li>apply due delayed overload trips,</li>
     *   <li>evaluate the current grid frequency for UFLS shedding,</li>
     *   <li>evaluate all monitored bay loads (schedule/cancel overload trips, immediate arc-flash).</li>
     * </ol>
     *
     * @param nowTick       current tick (may be 0)
     * @param frequencyHz   current grid frequency in Hz
     * @param loadSamples   load samples to evaluate, in deterministic order
     * @return number of actions taken (trips + sheds + schedule/cancel changes)
     */
    public int tick(long nowTick, double frequencyHz, Iterable<LoadSample> loadSamples) {
        int actions = 0;
        actions += breakerMiddleware.applyDueOverloadTrips(nowTick, scheduler);
        actions += uflsController.evaluate(frequencyHz, scheduler).size();
        for (LoadSample sample : loadSamples) {
            if (breakerMiddleware.evaluate(sample.nodePos(), sample.watts(), nowTick, scheduler)) {
                actions++;
            }
        }
        return actions;
    }

    /**
     * One load sample of a monitored bay.
     *
     * @param nodePos packed grid node position
     * @param watts   current load in watts
     */
    public record LoadSample(long nodePos, double watts) {
    }
}