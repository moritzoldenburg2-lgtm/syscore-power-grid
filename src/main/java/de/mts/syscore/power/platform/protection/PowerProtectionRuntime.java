package de.mts.syscore.power.platform.protection;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.core.protection.UflsController;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.grid.PowerGridNetworkBridge;
import de.mts.syscore.power.platform.menu.FeConverterMenu;
import de.mts.syscore.power.platform.menu.SwitchboardMenu;
import de.mts.syscore.power.platform.menu.TransformerMenu;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Platform runtime of the protection stack (dedicated-server safe).
 *
 * <p>Instantiates a pure-Java {@link GridProtectionSolver} PER DIMENSION and
 * ticks it from the NeoForge server tick loop. Bay registration is keyed by
 * {@code ResourceKey<Level>} + packed {@code BlockPos.asLong()} so that bays in
 * different dimensions never collide on a bare node position. The solver
 * coordinates {@code BreakerMiddleware}, {@code UflsController} and
 * {@code EStopCircuit} on one shared scheduler per dimension.
 *
 * <p>After every protection pass each monitored bay's
 * {@code (breakerPosition, lockoutReason)} is compared against the pre-tick
 * snapshot; bays whose state changed receive an immediate
 * {@link SwitchboardBlockEntity#markDirtyAndSync()} so trips reach BlockState,
 * DirtyIndex and open HMIs without waiting for player interaction.
 */
public final class PowerProtectionRuntime {

    private static final Logger LOGGER = LoggerFactory.getLogger("syscore_power");

    /** Nominal fallback frequency used only while no provider is registered. */
    private static final double NOMINAL_HZ = 50.0;

    private static volatile PowerProtectionRuntime instance;

    /**
     * Static per-dimension bay registry: works even before {@link #bootstrap()}
     * and survives server stop/start (block entities re-register on load).
     * Keyed by dimension, inner map by the packed {@code BlockPos.asLong()}.
     */
    private static final ConcurrentHashMap<ResourceKey<Level>, DimensionRuntime> DIMENSIONS =
            new ConcurrentHashMap<>();

    /** Shared scheduler across all dimensions (solver components are per-dimension). */
    private final EventScheduler<Object> scheduler;

    /** Grid frequency source, shared by all dimension runtimes. */
    private volatile IGridFrequencyProvider frequencyProvider;

    /**
     * Per-dimension runtime: own solver + own bay map. Created lazily on first
     * registration or tick of a dimension.
     */
    static final class DimensionRuntime {
        final GridProtectionSolver solver;
        final ConcurrentHashMap<Long, SwitchboardBlockEntity> bays = new ConcurrentHashMap<>();
        final de.mts.syscore.power.core.transformer.TransformerProtectionMiddleware transformerProtection =
                new de.mts.syscore.power.core.transformer.TransformerProtectionMiddleware();
        final ConcurrentHashMap<Long, TransformerControllerBlockEntity> transformers =
                new ConcurrentHashMap<>();
        final de.mts.syscore.power.core.converter.FeConverterProtectionMiddleware converterProtection =
                new de.mts.syscore.power.core.converter.FeConverterProtectionMiddleware();
        final ConcurrentHashMap<Long, FeConverterControllerBlockEntity> converters =
                new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, TransformerBushingBlockEntity> bushings =
                new ConcurrentHashMap<>();

        DimensionRuntime() {
            this.solver = new GridProtectionSolver(new EventScheduler<>());
        }
    }

    public PowerProtectionRuntime() {
        this(new EventScheduler<>());
    }

    public PowerProtectionRuntime(EventScheduler<Object> scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    /** Registers the runtime on the NeoForge game bus (server tick driven). */
    public static void bootstrap() {
        if (instance != null) {
            return;
        }
        instance = new PowerProtectionRuntime(new EventScheduler<>());
        PowerGridNetworkBridge.bootstrap();
        NeoForge.EVENT_BUS.addListener(PowerProtectionRuntime::onServerStarted);
        NeoForge.EVENT_BUS.addListener(PowerProtectionRuntime::onServerStopping);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            MinecraftServer server = event.getServer();
            de.mts.syscore.power.platform.multiblock.PowerMultiblockManager.flushPending(server);
            PowerProtectionRuntime runtime = instance;
            if (runtime != null) {
                runtime.onServerTick(server, server.getTickCount());
            }
        });
        LOGGER.info("PowerProtectionRuntime bootstrapped (GridProtectionSolver + MultiVoltageGridSolver ticking per dimension).");
    }

    /** Returns (and lazily creates) the isolated runtime of one dimension. */
    private static DimensionRuntime dimensionOf(ResourceKey<Level> dim) {
        return DIMENSIONS.computeIfAbsent(dim, d -> new DimensionRuntime());
    }

    /**
     * Registers a monitored bay in the given dimension (null-safe; works before
     * bootstrap). Server-side only — callers must guard with
     * {@code level != null && !level.isClientSide()}.
     */
    public static void registerBay(ResourceKey<Level> dim, long nodePos, SwitchboardBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        // Replace any stale registration for this node first, so no duplicate
        // entries accumulate in the middleware map / UFLS list.
        runtime.bays.remove(nodePos);
        runtime.solver.breakerMiddleware().unmonitor(nodePos, runtime.solver.scheduler());
        runtime.solver.uflsController().unregister(nodePos);
        runtime.bays.put(nodePos, be);
        PowerProtectionRuntime owner = instance;
        if (owner != null) {
            runtime.solver.breakerMiddleware().monitor(
                    new BreakerMiddleware.MonitoredBay(nodePos, be.bay(), be.maxRatedWatts()));
            runtime.solver.uflsController().register(new UflsController.UflsBay(nodePos, be.bay()));
        }
    }

    /** Unregisters a monitored bay from the given dimension (null-safe no-op). */
    public static void unregisterBay(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.bays.remove(nodePos);
        PowerProtectionRuntime owner = instance;
        if (owner != null) {
            runtime.solver.breakerMiddleware().unmonitor(nodePos, runtime.solver.scheduler());
            runtime.solver.uflsController().unregister(nodePos);
        }
    }

    public static void registerTransformer(ResourceKey<Level> dim, long nodePos,
                                           de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.transformers.put(nodePos, be);
        runtime.transformerProtection.monitor(nodePos, be.state());
    }

    public static void unregisterTransformer(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.transformers.remove(nodePos);
        runtime.transformerProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    public static void registerConverter(ResourceKey<Level> dim, long nodePos,
                                         de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.converters.put(nodePos, be);
        runtime.converterProtection.monitor(nodePos, be.state());
    }

    public static void unregisterConverter(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.converters.remove(nodePos);
        runtime.converterProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    public static void registerBushing(ResourceKey<Level> dim, long nodePos, TransformerBushingBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        dimensionOf(dim).bushings.put(nodePos, be);
    }

    public static void unregisterBushing(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime != null) {
            runtime.bushings.remove(nodePos);
        }
    }

    /** One protection pass driven by the NeoForge server tick loop (test/no-server entry point). */
    public void onServerTick(long nowTick) {
        onServerTick(null, nowTick);
    }

    /** One power-flow + protection pass with optional live server bridge and open-HMI sync. */
    public void onServerTick(@Nullable MinecraftServer server, long nowTick) {
        double hz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : SwitchboardBlockEntity.currentGridFrequencyHz(NOMINAL_HZ);
        for (Map.Entry<ResourceKey<Level>, DimensionRuntime> entry : DIMENSIONS.entrySet()) {
            ServerLevel level = server != null ? server.getLevel(entry.getKey()) : null;
            tickDimension(level, entry.getValue(), nowTick, hz);
        }
        if (server != null && nowTick % 10L == 0L) {
            syncOpenHmis(server);
        }
    }

    /** Sends fresh live telemetry snapshots every 10 ticks to players with an open Power HMI. */
    private static void syncOpenHmis(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.containerMenu instanceof SwitchboardMenu m && m.pos() != null
                    && player.level().getBlockEntity(m.pos()) instanceof SwitchboardBlockEntity be) {
                PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
            } else if (player.containerMenu instanceof TransformerMenu m && m.pos() != null
                    && player.level().getBlockEntity(m.pos()) instanceof TransformerControllerBlockEntity be) {
                PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
            } else if (player.containerMenu instanceof FeConverterMenu m && m.pos() != null
                    && player.level().getBlockEntity(m.pos()) instanceof FeConverterControllerBlockEntity be) {
                PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
            }
        }
    }

    /**
     * One deterministic power-flow + protection pass of a single dimension, including the
     * trip/visual diff-sync: breaker/lockout changes trigger {@code markDirtyAndSync()},
     * while visual-only transitions update the BlockState via {@code syncVisualAndClients()}.
     */
    private void tickDimension(@Nullable ServerLevel level, DimensionRuntime runtime, long nowTick, double hz) {
        // Pre-tick snapshots (plain HashMaps because lockoutReason may be null).
        HashMap<Long, BreakerPosition> beforeBreaker = new HashMap<>();
        HashMap<Long, LockoutReason> beforeLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeBayVisual = new HashMap<>();
        for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : runtime.bays.entrySet()) {
            SwitchboardBlockEntity be = entry.getValue();
            if (be != null) {
                beforeBreaker.put(entry.getKey(), be.bay().breakerPosition());
                beforeLockout.put(entry.getKey(), be.bay().lockoutReason());
                beforeBayVisual.put(entry.getKey(), be.bay().visualState(be.currentLoadWatts(), be.telemetry().volts()));
            }
        }
        HashMap<Long, LockoutReason> beforeTrLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeTrVisual = new HashMap<>();
        for (var entry : runtime.transformers.entrySet()) {
            TransformerControllerBlockEntity tr = entry.getValue();
            if (tr != null) {
                beforeTrLockout.put(entry.getKey(), tr.state().lockoutReason());
                beforeTrVisual.put(entry.getKey(), tr.state().visualState());
            }
        }
        HashMap<Long, LockoutReason> beforeCvLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeCvVisual = new HashMap<>();
        for (var entry : runtime.converters.entrySet()) {
            FeConverterControllerBlockEntity cv = entry.getValue();
            if (cv != null) {
                beforeCvLockout.put(entry.getKey(), cv.state().lockoutReason());
                beforeCvVisual.put(entry.getKey(), cv.state().visualState());
            }
        }

        // WP1: Topology-cached multi-voltage power flow & active FE push before protection evaluation.
        if (level != null) {
            PowerGridNetworkBridge.tickDimension(
                    level,
                    runtime.bays.values(),
                    runtime.transformers.values(),
                    runtime.converters.values(),
                    runtime.bushings.values());
        }

        List<GridProtectionSolver.LoadSample> samples = collectSamples(runtime);
        runtime.solver.tick(nowTick, hz, samples);

        // Post-tick diff for switchboards.
        for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : runtime.bays.entrySet()) {
            SwitchboardBlockEntity be = entry.getValue();
            if (be == null) {
                continue;
            }
            BreakerPosition beforeB = beforeBreaker.get(entry.getKey());
            LockoutReason beforeL = beforeLockout.get(entry.getKey());
            if (be.bay().breakerPosition() != beforeB || be.bay().lockoutReason() != beforeL) {
                be.markDirtyAndSync();
            } else {
                PowerVisualState afterV = be.bay().visualState(be.currentLoadWatts(), be.telemetry().volts());
                if (afterV != beforeBayVisual.get(entry.getKey())) {
                    be.syncVisualAndClients();
                }
            }
        }

        // Phase 3: transformer protection & thermal stepping with diff-sync.
        if (!runtime.transformers.isEmpty()) {
            List<Long> trKeys = new ArrayList<>(runtime.transformers.keySet());
            trKeys.sort(Long::compareTo);
            for (Long key : trKeys) {
                var tr = runtime.transformers.get(key);
                if (tr != null) {
                    runtime.transformerProtection.evaluateAndStepThermal(
                            key, tr.state().lastOutputWatts(), nowTick, runtime.solver.scheduler());
                }
            }
            runtime.transformerProtection.applyDueTrips(nowTick, runtime.solver.scheduler());
            for (Long key : trKeys) {
                var tr = runtime.transformers.get(key);
                if (tr == null) {
                    continue;
                }
                if (tr.state().lockoutReason() != beforeTrLockout.get(key)) {
                    tr.markDirtyAndSync();
                } else if (tr.state().visualState() != beforeTrVisual.get(key)) {
                    tr.syncVisualAndClients();
                }
            }
        }

        // Phase 3: FE converter protection & thermal stepping with diff-sync.
        if (!runtime.converters.isEmpty()) {
            List<Long> cvKeys = new ArrayList<>(runtime.converters.keySet());
            cvKeys.sort(Long::compareTo);
            for (Long key : cvKeys) {
                var cv = runtime.converters.get(key);
                if (cv != null) {
                    runtime.converterProtection.evaluateAndStepThermal(
                            key, cv.state().lastWatts(), nowTick, runtime.solver.scheduler());
                }
            }
            runtime.converterProtection.applyDueTrips(nowTick, runtime.solver.scheduler());
            for (Long key : cvKeys) {
                var cv = runtime.converters.get(key);
                if (cv == null) {
                    continue;
                }
                if (cv.state().lockoutReason() != beforeCvLockout.get(key)) {
                    cv.markDirtyAndSync();
                } else if (cv.state().visualState() != beforeCvVisual.get(key)) {
                    cv.syncVisualAndClients();
                }
            }
        }
    }

    /** Deterministic load samples of one dimension, sorted by node position. */
    private List<GridProtectionSolver.LoadSample> collectSamples(DimensionRuntime runtime) {
        List<GridProtectionSolver.LoadSample> samples = new ArrayList<>(runtime.bays.size());
        for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : runtime.bays.entrySet()) {
            SwitchboardBlockEntity be = entry.getValue();
            if (be != null) {
                samples.add(new GridProtectionSolver.LoadSample(entry.getKey(), be.currentLoadWatts()));
            }
        }
        samples.sort(Comparator.comparingLong(GridProtectionSolver.LoadSample::nodePos));
        return samples;
    }

    /** Exposes the shared runtime (e.g. for bay load registration / tests). */
    public static PowerProtectionRuntime instance() {
        return instance;
    }

    /** Sets the grid frequency source; {@code null} resets to the nominal fallback. */
    public void setFrequencyProvider(IGridFrequencyProvider provider) {
        this.frequencyProvider = provider;
    }

    private static void onServerStarted(ServerStartedEvent event) {
        PowerProtectionRuntime runtime = instance;
        if (runtime == null) {
            return;
        }
        // Fresh scheduler: rebuild every dimension's solver components from the
        // surviving bay registry (block entities re-register via onLoad()).
        runtime.scheduler.clear();
        for (DimensionRuntime dim : DIMENSIONS.values()) {
            dim.solver.scheduler().clear();
            for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : dim.bays.entrySet()) {
                SwitchboardBlockEntity be = entry.getValue();
                if (be != null) {
                    dim.solver.breakerMiddleware().monitor(
                            new BreakerMiddleware.MonitoredBay(entry.getKey(), be.bay(), be.maxRatedWatts()));
                    dim.solver.uflsController().register(new UflsController.UflsBay(entry.getKey(), be.bay()));
                }
            }
            for (var entry : dim.transformers.entrySet()) {
                if (entry.getValue() != null) {
                    dim.transformerProtection.monitor(entry.getKey(), entry.getValue().state());
                }
            }
            for (var entry : dim.converters.entrySet()) {
                if (entry.getValue() != null) {
                    dim.converterProtection.monitor(entry.getKey(), entry.getValue().state());
                }
            }
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PowerProtectionRuntime runtime = instance;
        if (runtime != null) {
            runtime.scheduler.clear();
            runtime.frequencyProvider = null;
        }
        for (DimensionRuntime dim : DIMENSIONS.values()) {
            dim.solver.scheduler().clear();
        }
        PowerGridNetworkBridge.clearAll();
        // NOTE: DIMENSIONS is cleared here - block entities do not survive server
        // stop/start; they re-register via onLoad() on world load.
        DIMENSIONS.clear();
    }

    /**
     * One deterministic protection pass over all dimensions (test entry point).
     *
     * @param nowTick current server tick
     */
    public void tick(long nowTick) {
        onServerTick(nowTick);
    }

    /**
     * Test seam: runs one deterministic protection pass with EXPLICIT load samples
     * against the runtime of one dimension (no sample collection from the registry).
     * Mirrors the old {@code tick(long, List)} entry point.
     */
    public void tickDimension(ResourceKey<Level> dim, long nowTick, List<GridProtectionSolver.LoadSample> samples) {
        double hz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : SwitchboardBlockEntity.currentGridFrequencyHz(NOMINAL_HZ);
        dimensionOf(dim).solver.tick(nowTick, hz, samples);
    }

    /** Test seam: the solver of one dimension (creates it if absent). */
    public GridProtectionSolver solverOf(ResourceKey<Level> dim) {
        return dimensionOf(dim).solver;
    }
}