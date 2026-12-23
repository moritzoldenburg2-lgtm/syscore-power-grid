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
        final de.mts.syscore.power.core.generation.GridFrequencyDynamics frequencyDynamics =
                new de.mts.syscore.power.core.generation.GridFrequencyDynamics();
        final de.mts.syscore.power.core.generation.GeneratorProtectionMiddleware generatorProtection =
                new de.mts.syscore.power.core.generation.GeneratorProtectionMiddleware();
        final ConcurrentHashMap<Long, de.mts.syscore.power.platform.generation.GeneratorBlockEntity> generators =
                new ConcurrentHashMap<>();
        final de.mts.syscore.power.core.storage.StorageProtectionMiddleware storageProtection =
                new de.mts.syscore.power.core.storage.StorageProtectionMiddleware();
        final ConcurrentHashMap<Long, de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity> storages =
                new ConcurrentHashMap<>();
        final de.mts.syscore.power.core.renewable.WindProtectionMiddleware windProtection =
                new de.mts.syscore.power.core.renewable.WindProtectionMiddleware();
        final ConcurrentHashMap<Long, de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity> solarPanels =
                new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity> smallWindTurbines =
                new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity> largeWindTurbines =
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
        de.mts.syscore.power.api.platform.GridEndpointRegistry
                .setDimensionActivationHook(PowerProtectionRuntime::ensureDimension);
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

    /** Ensures the dimension runtime exists so external-only islands are solved even without Power &amp; Grid blocks. */
    public static void ensureDimension(ResourceKey<Level> dim) {
        if (dim != null) {
            dimensionOf(dim);
        }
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

    public static void registerGenerator(ResourceKey<Level> dim, long nodePos,
                                         de.mts.syscore.power.platform.generation.GeneratorBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.generators.put(nodePos, be);
        runtime.generatorProtection.monitor(nodePos, be.state());
    }

    public static void unregisterGenerator(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.generators.remove(nodePos);
        runtime.generatorProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    public static void registerStorage(ResourceKey<Level> dim, long nodePos,
                                       de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.storages.put(nodePos, be);
        runtime.storageProtection.monitor(nodePos, be.state());
    }

    public static void unregisterStorage(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.storages.remove(nodePos);
        runtime.storageProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    public static void registerSolarPanel(ResourceKey<Level> dim, long nodePos,
                                          de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        dimensionOf(dim).solarPanels.put(nodePos, be);
    }

    public static void unregisterSolarPanel(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime != null) {
            runtime.solarPanels.remove(nodePos);
        }
    }

    public static void registerSmallWindTurbine(ResourceKey<Level> dim, long nodePos,
                                                de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.smallWindTurbines.put(nodePos, be);
        runtime.windProtection.monitor(nodePos, be.state());
    }

    public static void unregisterSmallWindTurbine(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.smallWindTurbines.remove(nodePos);
        runtime.windProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    public static void registerLargeWindTurbine(ResourceKey<Level> dim, long nodePos,
                                                de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity be) {
        if (be == null || dim == null) {
            return;
        }
        DimensionRuntime runtime = dimensionOf(dim);
        runtime.largeWindTurbines.put(nodePos, be);
        runtime.windProtection.monitor(nodePos, be.state());
    }

    public static void unregisterLargeWindTurbine(ResourceKey<Level> dim, long nodePos) {
        if (dim == null) {
            return;
        }
        DimensionRuntime runtime = DIMENSIONS.get(dim);
        if (runtime == null) {
            return;
        }
        runtime.largeWindTurbines.remove(nodePos);
        runtime.windProtection.unmonitor(nodePos, runtime.solver.scheduler());
    }

    /** Returns the per-dimension frequency dynamics model (creates lazily if absent). */
    public static de.mts.syscore.power.core.generation.GridFrequencyDynamics frequencyDynamicsOf(ResourceKey<Level> dim) {
        return dimensionOf(dim).frequencyDynamics;
    }

    private static boolean hasActiveDynamicGrid(DimensionRuntime dr) {
        return !dr.generators.isEmpty()
                || !dr.solarPanels.isEmpty()
                || !dr.smallWindTurbines.isEmpty()
                || !dr.largeWindTurbines.isEmpty();
    }

    /** Returns the live solved frequency for a dimension, or {@code fallbackHz} if no active dynamics exist yet. */
    public static double gridFrequencyHz(ResourceKey<Level> dim, double fallbackHz) {
        if (dim == null) {
            return fallbackHz;
        }
        PowerProtectionRuntime rt = instance;
        if (rt != null && rt.frequencyProvider != null) {
            return rt.frequencyProvider.getGridFrequencyHz();
        }
        DimensionRuntime dr = DIMENSIONS.get(dim);
        if (dr == null || (!hasActiveDynamicGrid(dr) && dr.frequencyDynamics.isBlackout())) {
            return fallbackHz;
        }
        return dr.frequencyDynamics.getGridFrequencyHz();
    }

    /** One protection pass driven by the NeoForge server tick loop (test/no-server entry point). */
    public void onServerTick(long nowTick) {
        onServerTick(null, nowTick);
    }

    /** One power-flow + protection pass with optional live server bridge and open-HMI sync. */
    public void onServerTick(@Nullable MinecraftServer server, long nowTick) {
        double fallbackHz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : SwitchboardBlockEntity.currentGridFrequencyHz(NOMINAL_HZ);
        for (Map.Entry<ResourceKey<Level>, DimensionRuntime> entry : DIMENSIONS.entrySet()) {
            ServerLevel level = server != null ? server.getLevel(entry.getKey()) : null;
            DimensionRuntime dr = entry.getValue();
            double dimHz = frequencyProvider != null
                    ? frequencyProvider.getGridFrequencyHz()
                    : (hasActiveDynamicGrid(dr) ? dr.frequencyDynamics.getGridFrequencyHz() : fallbackHz);
            tickDimension(level, dr, nowTick, dimHz);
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
            } else if (player.containerMenu instanceof de.mts.syscore.power.platform.menu.GeneratorMenu m && m.pos() != null
                    && player.level().getBlockEntity(m.pos()) instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity be) {
                PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
            } else if (player.containerMenu instanceof de.mts.syscore.power.platform.menu.EnergyStorageMenu m && m.pos() != null
                    && player.level().getBlockEntity(m.pos()) instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity be) {
                PacketDistributor.sendToPlayer(player, be.buildSyncPayload());
            } else if (player.containerMenu instanceof de.mts.syscore.power.platform.menu.RenewableMenu m && m.pos() != null) {
                var be = player.level().getBlockEntity(m.pos());
                if (be instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity sp) {
                    PacketDistributor.sendToPlayer(player, sp.buildSyncPayload());
                } else if (be instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity sw) {
                    PacketDistributor.sendToPlayer(player, sw.buildSyncPayload());
                } else if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity lw) {
                    PacketDistributor.sendToPlayer(player, lw.buildSyncPayload());
                }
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
        HashMap<Long, LockoutReason> beforeGenLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeGenVisual = new HashMap<>();
        HashMap<Long, Boolean> beforeGenCoupled = new HashMap<>();
        for (var entry : runtime.generators.entrySet()) {
            var gen = entry.getValue();
            if (gen != null) {
                beforeGenLockout.put(entry.getKey(), gen.state().lockoutReason());
                beforeGenVisual.put(entry.getKey(), gen.state().visualState());
                beforeGenCoupled.put(entry.getKey(), gen.state().isCoupled());
            }
        }
        HashMap<Long, LockoutReason> beforeStLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeStVisual = new HashMap<>();
        HashMap<Long, Integer> beforeStSoc = new HashMap<>();
        for (var entry : runtime.storages.entrySet()) {
            var st = entry.getValue();
            if (st != null) {
                beforeStLockout.put(entry.getKey(), st.state().lockoutReason());
                beforeStVisual.put(entry.getKey(), st.state().visualState());
                beforeStSoc.put(entry.getKey(), st.state().socLevel());
            }
        }
        HashMap<Long, PowerVisualState> beforeSolarVisual = new HashMap<>();
        for (var entry : runtime.solarPanels.entrySet()) {
            var sp = entry.getValue();
            if (sp != null) {
                beforeSolarVisual.put(entry.getKey(), sp.state().visualState());
            }
        }
        HashMap<Long, LockoutReason> beforeSmallWindLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeSmallWindVisual = new HashMap<>();
        for (var entry : runtime.smallWindTurbines.entrySet()) {
            var sw = entry.getValue();
            if (sw != null) {
                beforeSmallWindLockout.put(entry.getKey(), sw.state().lockoutReason());
                beforeSmallWindVisual.put(entry.getKey(), sw.state().visualState());
            }
        }
        HashMap<Long, LockoutReason> beforeLargeWindLockout = new HashMap<>();
        HashMap<Long, PowerVisualState> beforeLargeWindVisual = new HashMap<>();
        for (var entry : runtime.largeWindTurbines.entrySet()) {
            var lw = entry.getValue();
            if (lw != null) {
                beforeLargeWindLockout.put(entry.getKey(), lw.state().lockoutReason());
                beforeLargeWindVisual.put(entry.getKey(), lw.state().visualState());
            }
        }

        // Phase 4: Step mechanical rotor / fuel / diesel auto-sync before power-flow solve.
        if (!runtime.generators.isEmpty()) {
            double busHz = runtime.frequencyDynamics.getGridFrequencyHz();
            List<Long> genKeys = new ArrayList<>(runtime.generators.keySet());
            genKeys.sort(Long::compareTo);
            for (Long key : genKeys) {
                var gen = runtime.generators.get(key);
                if (gen != null) {
                    gen.state().stepMechanicalTick(gen.liveBusVolts(), busHz);
                }
            }
        }

        // Phase 5: Refresh solar & wind world environment every 20 ticks (or once on first loaded tick after chunk load).
        if (level != null) {
            boolean periodic = (nowTick % 20L == 0L);
            for (var sp : runtime.solarPanels.values()) {
                if (sp != null && !sp.isRemoved() && level.isLoaded(sp.getBlockPos())
                        && (periodic || sp.consumeInitialRefresh())) {
                    if (periodic) {
                        sp.consumeInitialRefresh();
                    }
                    sp.refreshEnvironmentFromWorld();
                }
            }
            for (var sw : runtime.smallWindTurbines.values()) {
                if (sw != null && !sw.isRemoved() && level.isLoaded(sw.getBlockPos())
                        && (periodic || sw.consumeInitialRefresh())) {
                    if (periodic) {
                        sw.consumeInitialRefresh();
                    }
                    sw.refreshWindFromWorld(nowTick);
                }
            }
            if (periodic) {
                for (var lw : runtime.largeWindTurbines.values()) {
                    if (lw != null && !lw.isRemoved() && level.isLoaded(lw.getBlockPos())) {
                        lw.refreshWindFromWorld(nowTick);
                    }
                }
            }
        }

        // WP1: Topology-cached multi-voltage power flow & active FE push before protection evaluation.
        if (level != null) {
            PowerGridNetworkBridge.tickDimension(
                    level,
                    runtime.bays.values(),
                    runtime.transformers.values(),
                    runtime.converters.values(),
                    runtime.bushings.values(),
                    runtime.generators.values(),
                    runtime.storages.values(),
                    runtime.solarPanels.values(),
                    runtime.smallWindTurbines.values(),
                    runtime.largeWindTurbines.values(),
                    runtime.frequencyDynamics);
        }

        double effectiveHz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : (hasActiveDynamicGrid(runtime)
                ? (runtime.frequencyDynamics.isBlackout() ? NOMINAL_HZ : runtime.frequencyDynamics.getGridFrequencyHz())
                : hz);

        List<GridProtectionSolver.LoadSample> samples = collectSamples(runtime);
        runtime.solver.tick(nowTick, effectiveHz, samples);

        // Post-tick diff for switchboards.
        for (ConcurrentHashMap.Entry<Long, SwitchboardBlockEntity> entry : runtime.bays.entrySet()) {
            SwitchboardBlockEntity be = entry.getValue();
            if (be == null) {
                continue;
            }
            BreakerPosition beforeB = beforeBreaker.get(entry.getKey());
            LockoutReason beforeL = beforeLockout.get(entry.getKey());
            if (be.bay().breakerPosition() != beforeB || be.bay().lockoutReason() != beforeL) {
                LockoutReason afterL = be.bay().lockoutReason();
                if (level != null && isNewLockout(beforeL, afterL)) {
                    emitLockoutSound(level, be.getBlockPos(), afterL);
                }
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
                    if (level != null && isNewLockout(beforeTrLockout.get(key), tr.state().lockoutReason())) {
                        emitLockoutSound(level, tr.getBlockPos(), tr.state().lockoutReason());
                    }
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
                    if (level != null && isNewLockout(beforeCvLockout.get(key), cv.state().lockoutReason())) {
                        emitLockoutSound(level, cv.getBlockPos(), cv.state().lockoutReason());
                    }
                    cv.markDirtyAndSync();
                } else if (cv.state().visualState() != beforeCvVisual.get(key)) {
                    cv.syncVisualAndClients();
                }
            }
        }

        // Phase 4: Generator protection with diff-sync.
        if (!runtime.generators.isEmpty()) {
            List<Long> genKeys = new ArrayList<>(runtime.generators.keySet());
            genKeys.sort(Long::compareTo);
            for (Long key : genKeys) {
                runtime.generatorProtection.evaluate(key, nowTick, runtime.solver.scheduler());
            }
            runtime.generatorProtection.applyDueTrips(nowTick, runtime.solver.scheduler());
            for (Long key : genKeys) {
                var gen = runtime.generators.get(key);
                if (gen == null) {
                    continue;
                }
                boolean stateChanged = gen.state().lockoutReason() != beforeGenLockout.get(key)
                        || gen.state().isCoupled() != Boolean.TRUE.equals(beforeGenCoupled.get(key));
                if (stateChanged) {
                    if (level != null && isNewLockout(beforeGenLockout.get(key), gen.state().lockoutReason())) {
                        emitLockoutSound(level, gen.getBlockPos(), gen.state().lockoutReason());
                    }
                    gen.markDirtyAndSync();
                } else if (gen.state().visualState() != beforeGenVisual.get(key)) {
                    gen.syncVisualAndClients();
                }
            }
        }

        // Phase 4: Storage thermal, quench & overload protection with diff-sync.
        if (!runtime.storages.isEmpty()) {
            List<Long> stKeys = new ArrayList<>(runtime.storages.keySet());
            stKeys.sort(Long::compareTo);
            for (Long key : stKeys) {
                runtime.storageProtection.evaluateAndStepThermal(key, nowTick, runtime.solver.scheduler());
            }
            runtime.storageProtection.applyDueTrips(nowTick, runtime.solver.scheduler());
            for (Long key : stKeys) {
                var st = runtime.storages.get(key);
                if (st == null) {
                    continue;
                }
                boolean lockoutChanged = st.state().lockoutReason() != beforeStLockout.get(key);
                boolean visualOrSocChanged = st.state().visualState() != beforeStVisual.get(key)
                        || !Objects.equals(st.state().socLevel(), beforeStSoc.get(key));
                if (lockoutChanged) {
                    if (level != null && isNewLockout(beforeStLockout.get(key), st.state().lockoutReason())) {
                        emitLockoutSound(level, st.getBlockPos(), st.state().lockoutReason());
                    }
                    st.markDirtyAndSync();
                } else if (visualOrSocChanged) {
                    st.syncVisualAndClients();
                }
            }
        }

        // Phase 5: Wind turbine obstruction / overspeed protection & solar visual diff-sync.
        if (!runtime.smallWindTurbines.isEmpty() || !runtime.largeWindTurbines.isEmpty()) {
            List<Long> swKeys = new ArrayList<>(runtime.smallWindTurbines.keySet());
            swKeys.sort(Long::compareTo);
            for (Long key : swKeys) {
                runtime.windProtection.evaluate(key, nowTick, runtime.solver.scheduler());
            }
            List<Long> lwKeys = new ArrayList<>(runtime.largeWindTurbines.keySet());
            lwKeys.sort(Long::compareTo);
            for (Long key : lwKeys) {
                runtime.windProtection.evaluate(key, nowTick, runtime.solver.scheduler());
            }
            runtime.windProtection.applyDueTrips(nowTick, runtime.solver.scheduler());
            for (Long key : swKeys) {
                var sw = runtime.smallWindTurbines.get(key);
                if (sw == null) {
                    continue;
                }
                if (sw.state().lockoutReason() != beforeSmallWindLockout.get(key)) {
                    if (level != null && isNewLockout(beforeSmallWindLockout.get(key), sw.state().lockoutReason())) {
                        emitLockoutSound(level, sw.getBlockPos(), sw.state().lockoutReason());
                    }
                    sw.markDirtyAndSync();
                } else if (sw.state().visualState() != beforeSmallWindVisual.get(key)) {
                    sw.syncVisualAndClients();
                }
            }
            for (Long key : lwKeys) {
                var lw = runtime.largeWindTurbines.get(key);
                if (lw == null) {
                    continue;
                }
                if (lw.state().lockoutReason() != beforeLargeWindLockout.get(key)) {
                    if (level != null && isNewLockout(beforeLargeWindLockout.get(key), lw.state().lockoutReason())) {
                        emitLockoutSound(level, lw.getBlockPos(), lw.state().lockoutReason());
                    }
                    lw.markDirtyAndSync();
                } else if (lw.state().visualState() != beforeLargeWindVisual.get(key)) {
                    lw.syncVisualAndClients();
                }
            }
        }
        for (var entry : runtime.solarPanels.entrySet()) {
            var sp = entry.getValue();
            if (sp != null && sp.state().visualState() != beforeSolarVisual.get(entry.getKey())) {
                sp.syncVisualAndClients();
            }
        }

        // Phase 6: Staggered, proximity-culled (<= 32 blocks) ambient industrial audio & particles.
        if (level != null) {
            emitAmbientEffects(level, runtime, nowTick);
        }
    }

    private static boolean isNewLockout(@Nullable LockoutReason before, @Nullable LockoutReason after) {
        return after != null && after != LockoutReason.NONE && after != before;
    }

    private static void emitLockoutSound(ServerLevel level, net.minecraft.core.BlockPos pos, LockoutReason reason) {
        if (reason == de.mts.syscore.power.core.lockout.PowerGridLockouts.ARC_FLASH
                || reason == de.mts.syscore.power.core.lockout.PowerGridLockouts.SYNC_FAULT) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playArcFlashWithSparks(level, pos);
        } else {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playTripAlarm(level, pos);
        }
    }

    private static void emitAmbientEffects(ServerLevel level, DimensionRuntime runtime, long nowTick) {
        if (nowTick % 45L == 0L) {
            boolean wet = level.isRaining() || level.isThundering();
            if (wet) {
                for (var b : runtime.bushings.values()) {
                    if (b == null || b.isRemoved() || b.liveVolts() < 100_000.0) {
                        continue;
                    }
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitCoronaSparks(level, b.getBlockPos());
                }
            }
            for (var tr : runtime.transformers.values()) {
                if (tr == null || tr.isRemoved() || !tr.state().canOperate()) {
                    continue;
                }
                if (tr.state().lastOutputWatts() > 0.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.playAmbientSound(
                            level, tr.getBlockPos(),
                            de.mts.syscore.power.registry.PowerSounds.TRANSFORMER_HUM.get(), 0.22f, 0.72f);
                }
                if (tr.state().coreTempC() >= 85.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitThermalSmoke(level, tr.getBlockPos());
                }
            }
        }
        if (nowTick % 50L == 0L) {
            for (var cv : runtime.converters.values()) {
                if (cv != null && !cv.isRemoved() && cv.state().tempC() >= 85.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitThermalSmoke(level, cv.getBlockPos());
                }
            }
            for (var gen : runtime.generators.values()) {
                if (gen == null || gen.isRemoved() || !gen.state().isRunning()) {
                    continue;
                }
                de.mts.syscore.power.platform.effects.PowerEffectsHelper.playAmbientSound(
                        level, gen.getBlockPos(),
                        de.mts.syscore.power.registry.PowerSounds.GENERATOR_SPIN.get(), 0.24f, 0.85f);
                var fam = gen.state().spec().family();
                if (fam == de.mts.syscore.power.core.generation.GeneratorFamily.DIESEL_GENSET) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitExhaustSmoke(level, gen.getBlockPos());
                } else if (fam == de.mts.syscore.power.core.generation.GeneratorFamily.SYNC_TURBINE) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitSteamPlume(level, gen.getBlockPos());
                }
            }
            for (var st : runtime.storages.values()) {
                if (st == null || st.isRemoved()) {
                    continue;
                }
                if (st.state().tempC() >= 85.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitThermalSmoke(level, st.getBlockPos());
                }
                if (st.state().spec().family() == de.mts.syscore.power.core.storage.StorageFamily.SMES_MULTIBLOCK
                        && st.state().isFormed() && st.state().canOperate()) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.emitCryoMist(level, st.getBlockPos());
                }
            }
        }
        if (nowTick % 60L == 0L) {
            for (var sw : runtime.smallWindTurbines.values()) {
                if (sw != null && !sw.isRemoved() && sw.state().rotorRpm() > 2.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.playAmbientSound(
                            level, sw.getBlockPos().above(2),
                            de.mts.syscore.power.registry.PowerSounds.WIND_BLADE_WHOOSH.get(), 0.16f, 0.9f);
                }
            }
            for (var lw : runtime.largeWindTurbines.values()) {
                if (lw != null && !lw.isRemoved() && lw.state().isFormed() && lw.state().rotorRpm() > 2.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.playAmbientSound(
                            level, lw.resolveRotorHubPos(),
                            de.mts.syscore.power.registry.PowerSounds.WIND_BLADE_WHOOSH.get(), 0.25f, 0.65f);
                }
            }
            int solarHumEmitted = 0;
            for (var sp : runtime.solarPanels.values()) {
                if (solarHumEmitted >= 2) {
                    break;
                }
                if (sp != null && !sp.isRemoved() && sp.state().availableOutputWatts() > 0.0) {
                    de.mts.syscore.power.platform.effects.PowerEffectsHelper.playAmbientSound(
                            level, sp.getBlockPos(),
                            de.mts.syscore.power.registry.PowerSounds.SOLAR_INVERTER_HUM.get(), 0.10f, 1.35f);
                    solarHumEmitted++;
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
        runtime.scheduler.clear();
        for (ServerLevel sl : event.getServer().getAllLevels()) {
            ensureDimension(sl.dimension());
        }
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
            for (var entry : dim.generators.entrySet()) {
                if (entry.getValue() != null) {
                    dim.generatorProtection.monitor(entry.getKey(), entry.getValue().state());
                }
            }
            for (var entry : dim.storages.entrySet()) {
                if (entry.getValue() != null) {
                    dim.storageProtection.monitor(entry.getKey(), entry.getValue().state());
                }
            }
            for (var entry : dim.smallWindTurbines.entrySet()) {
                if (entry.getValue() != null) {
                    dim.windProtection.monitor(entry.getKey(), entry.getValue().state());
                }
            }
            for (var entry : dim.largeWindTurbines.entrySet()) {
                if (entry.getValue() != null) {
                    dim.windProtection.monitor(entry.getKey(), entry.getValue().state());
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
            dim.frequencyDynamics.reset();
        }
        PowerGridNetworkBridge.clearAll();
        de.mts.syscore.power.api.platform.GridEndpointRegistry.clearAll();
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
     */
    public void tickDimension(ResourceKey<Level> dim, long nowTick, List<GridProtectionSolver.LoadSample> samples) {
        DimensionRuntime dr = dimensionOf(dim);
        double hz = frequencyProvider != null
                ? frequencyProvider.getGridFrequencyHz()
                : (hasActiveDynamicGrid(dr)
                ? (dr.frequencyDynamics.isBlackout() ? NOMINAL_HZ : dr.frequencyDynamics.getGridFrequencyHz())
                : SwitchboardBlockEntity.currentGridFrequencyHz(NOMINAL_HZ));
        dr.solver.tick(nowTick, hz, samples);
    }

    /** Test seam: the solver of one dimension (creates it if absent). */
    public GridProtectionSolver solverOf(ResourceKey<Level> dim) {
        return dimensionOf(dim).solver;
    }
}