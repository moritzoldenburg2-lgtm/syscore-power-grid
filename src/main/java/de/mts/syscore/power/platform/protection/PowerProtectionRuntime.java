package de.mts.syscore.power.platform.protection;

import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.core.protection.UflsController;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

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

    /**
     * Static bay registry: works even before {@link #bootstrap()} and survives
     * server stop/start (block entities re-register on load). Keyed by the
     * packed {@code BlockPos.asLong()} node position.
     */
    private static final ConcurrentHashMap<Long, SwitchboardBlockEntity> BAYS = new ConcurrentHashMap<>();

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
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            if (instance != null) {
                instance.onServerTick(event.getServer().getTickCount());
            }
        });
        LOGGER.info("PowerProtectionRuntime bootstrapped (GridProtectionSolver ticking on server tick).");
    }

    /** Registers a monitored bay (null-safe; works before bootstrap). */
    public static void registerBay(long nodePos, SwitchboardBlockEntity be) {
        if (be == null) {
            return;
        }
        BAYS.put(nodePos, be);
        PowerProtectionRuntime runtime = instance;
        if (runtime != null) {
            // Replace any stale registration for this node first, so no duplicate
            // entries accumulate in the middleware map / UFLS list.
            runtime.solver.breakerMiddleware().unmonitor(nodePos, runtime.solver.scheduler());
            runtime.solver.uflsController().unregister(nodePos);
            runtime.solver.breakerMiddleware().monitor(
                    new BreakerMiddleware.MonitoredBay(nodePos, be.bay(), be.maxRatedWatts()));
            runtime.solver.uflsController().register(new UflsController.UflsBay(nodePos, be.bay()));
        }
    }

    /** Unregisters a monitored bay (null-safe no-op). */
    public static void unregisterBay(long nodePos) {
        BAYS.remove(nodePos);
        PowerProtectionRuntime runtime = instance;
        if (runtime != null) {
            runtime.solver.breakerMiddleware().unmonitor(nodePos, runtime.solver.scheduler());
            runtime.solver.uflsController().unregister(nodePos);
        }
    }

    /** One protection pass driven by the NeoForge server tick loop. */
    public void onServerTick(long nowTick) {
        tick(nowTick, collectSamples());
    }

    /** Deterministic load samples from the bay registry, sorted by node position. */
    private List<GridProtectionSolver.LoadSample> collectSamples() {
        List<GridProtectionSolver.LoadSample> samples = new ArrayList<>(BAYS.size());
        for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : BAYS.entrySet()) {
            SwitchboardBlockEntity be = entry.getValue();
            if (be != null) {
                samples.add(new GridProtectionSolver.LoadSample(entry.getKey(), be.currentLoadWatts()));
            }
        }
        samples.sort(Comparator.comparingLong(GridProtectionSolver.LoadSample::nodePos));
        return samples;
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
            // Re-register all known bays with the fresh solver components: the
            // scheduler was just cleared, so middleware/UFLS state must be rebuilt.
            for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : BAYS.entrySet()) {
                SwitchboardBlockEntity be = entry.getValue();
                if (be != null) {
                    instance.solver.breakerMiddleware().monitor(
                            new BreakerMiddleware.MonitoredBay(entry.getKey(), be.bay(), be.maxRatedWatts()));
                    instance.solver.uflsController().register(new UflsController.UflsBay(entry.getKey(), be.bay()));
                }
            }
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        if (instance != null) {
            instance.solver.scheduler().clear();
            instance.frequencyProvider = null;
        }
        // NOTE: BAYS is cleared here - block entities do not survive server
        // stop/start; they re-register via onLoad()/loadAdditional() on world load.
        BAYS.clear();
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