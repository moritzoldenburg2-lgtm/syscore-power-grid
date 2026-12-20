package de.mts.syscore.power.platform.protection;

import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;

/**
 * Platform runtime of the protection stack (dedicated-server safe).
 *
 * <p>Instantiates the pure-Java {@link GridProtectionSolver} once per server,
 * ticks it from the NeoForge server tick loop and feeds the grid frequency
 * from an {@link IGridFrequencyProvider} (no hard-coded 50.0 Hz). The solver
 * coordinates {@code BreakerMiddleware}, {@code UflsController} and
 * {@code EStopCircuit} on a single shared {@link EventScheduler}.
 */
public final class PowerProtectionRuntime {

    private static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    /** Nominal fallback frequency used only while no provider is registered. */
    private static final double NOMINAL_HZ = 50.0;

    private static PowerProtectionRuntime instance;

    private final GridProtectionSolver solver;
    private volatile IGridFrequencyProvider frequencyProvider;

    public PowerProtectionRuntime(EventScheduler<Object> scheduler) {
        this.solver = new GridProtectionSolver(Objects.requireNonNull(scheduler, "scheduler"));
    }

    /** Registers the runtime on the NeoForge game bus (server tick driven). */
    public static void bootstrap() {
        if (instance != null) {
            return;
        }
        instance = new PowerProtectionRuntime(new EventScheduler<>());
        NeoForge.EVENT_BUS.addListener(PowerProtectionRuntime::onServerStarted);
        NeoForge.EVENT_BUS.addListener(PowerProtectionRuntime::onServerStopping);
        LOGGER.info("PowerProtectionRuntime bootstrapped (GridProtectionSolver ticking on server tick).");
    }

    /** Exposes the shared solver (e.g. for bay load registration / tests). */
    public static PowerProtectionRuntime instance() {
        return instance;
    }

    public GridProtectionSolver solver() {
        return solver;
    }

    /** Sets the grid frequency source; {@code null} resets to the nominal fallback. */
    public void setFrequencyProvider(IGridFrequencyProvider provider) {
        this.frequencyProvider = provider;
    }

    private static void onServerStarted(ServerStartedEvent event) {
        if (instance != null) {
            instance.solver.scheduler().clear();
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        if (instance != null) {
            instance.solver.scheduler().clear();
            instance.frequencyProvider = null;
        }
    }

    /**
     * One deterministic protection pass. Called from the server tick loop.
     *
     * @param nowTick     current server tick
     * @param loadSamples monitored bay load samples (deterministic order)
     */
    public void tick(long nowTick, List<GridProtectionSolver.LoadSample> loadSamples) {
        double hz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : SwitchboardBlockEntity.currentGridFrequencyHz(NOMINAL_HZ);
        solver.tick(nowTick, hz, loadSamples);
    }
}