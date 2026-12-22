package de.mts.syscore.power.platform.grid;

import de.mts.syscore.api.MediumType;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.conduit.CableTrayRegistry;
import de.mts.syscore.api.conduit.PowerCableSpec;
import de.mts.syscore.api.platform.SysCoreCapabilities;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.GridTopologyService;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.IPowerSource;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.grid.GridCableSegment;
import de.mts.syscore.power.core.grid.GridNetworkSnapshot;
import de.mts.syscore.power.core.grid.GridPowerSink;
import de.mts.syscore.power.core.grid.GridPowerSource;
import de.mts.syscore.power.core.grid.GridSwitchboardNode;
import de.mts.syscore.power.core.grid.GridTransformerLink;
import de.mts.syscore.power.core.grid.MultiVoltageGridSolver;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimension-isolated server bridge connecting {@link MultiVoltageGridSolver} to
 * live loaded switchboards, transformers, FE converters, bushings, and Core
 * {@code syscore:cable_tray} / {@code syscore:power_cable_230v} conduits.
 *
 * <p>Zero per-tick world polling: topology traversal runs ONLY when
 * {@link GridTopologyService#version(String, MediumType)} changes or the set of
 * registered endpoint positions changes. Uses strictly {@code de.mts.syscore.api.*}
 * and standard Minecraft/NeoForge APIs (zero internal Core imports, zero client imports).
 */
public final class PowerGridNetworkBridge {

    private static final Identifier CABLE_TRAY_ID = Identifier.fromNamespaceAndPath("syscore", "cable_tray");
    private static final Identifier POWER_CABLE_230V_ID = Identifier.fromNamespaceAndPath("syscore", "power_cable_230v");
    private static final PowerCableSpec DEFAULT_230V_SPEC =
            new PowerCableSpec(VoltageTier.AC_230V, 15_000L, 0.002, 0x3B8DF8, false);
    private static final int MAX_TRAYS_PER_SEARCH = 512;
    private static final int MAX_CONDUITS_PER_SEARCH = 512;
    private static final int MAX_TRAY_SLOTS = 8;

    private record LaneKey(BlockPos pos, int slot) {
    }

    private record TrayLane(
            PowerCableSpec spec,
            int disconnectedMask,
            int mask,
            int packedNb,
            boolean hasMuffe
    ) {
        boolean isSideOpen(Direction dir) {
            return (disconnectedMask & (1 << dir.get3DDataValue())) == 0;
        }

        boolean isConnectedOn(Direction dir) {
            return (mask & (1 << dir.get3DDataValue())) != 0;
        }

        int neighborSlot(Direction dir) {
            return (packedNb >>> (dir.get3DDataValue() * 4)) & 0xF;
        }

        boolean isExternalExit(Direction dir) {
            return isSideOpen(dir) && isConnectedOn(dir) && neighborSlot(dir) >= 8;
        }

        boolean canDockOpenEnd(Direction dir) {
            return isSideOpen(dir) && (Integer.bitCount(mask) < 2 || hasMuffe);
        }
    }

    private record CachedTopology(
            long topologyVersion,
            int endpointSignature,
            List<GridCableSegment> cables,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks
    ) {
    }

    private static final ConcurrentHashMap<ResourceKey<Level>, CachedTopology> CACHES = new ConcurrentHashMap<>();
    private static final MultiVoltageGridSolver SOLVER = new MultiVoltageGridSolver();
    private static volatile boolean bootstrapped;

    private PowerGridNetworkBridge() {
    }

    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        NeoForge.EVENT_BUS.addListener(PowerGridNetworkBridge::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(PowerGridNetworkBridge::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> clearAll());
    }

    public static void clearAll() {
        CACHES.clear();
    }

    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
            if (CABLE_TRAY_ID.equals(id) || POWER_CABLE_230V_ID.equals(id)) {
                DirtyIndex.markDirty(level, event.getPos());
            }
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide()) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!level.isLoaded(pos)) {
            return;
        }
        Identifier id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (CABLE_TRAY_ID.equals(id) || POWER_CABLE_230V_ID.equals(id)) {
            DirtyIndex.markDirty(level, pos);
        }
    }

    /**
     * Executes one solve + active FE push pass for a loaded {@link ServerLevel}.
     * Rebuilds the cached cable topology only when {@link GridTopologyService} version
     * or the registered endpoint set changes.
     */
    public static void tickDimension(
            @Nullable ServerLevel level,
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerControllerBlockEntity> transformers,
            Collection<FeConverterControllerBlockEntity> converters,
            Collection<TransformerBushingBlockEntity> bushings
    ) {
        tickDimension(level, bays, transformers, converters, bushings,
                java.util.List.of(), java.util.List.of(), null);
    }

    /**
     * Executes one solve + frequency-dynamics + active FE push pass for a loaded {@link ServerLevel}.
     * Rebuilds the cached cable topology only when {@link GridTopologyService} version
     * or the registered endpoint set changes.
     */
    public static void tickDimension(
            @Nullable ServerLevel level,
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerControllerBlockEntity> transformers,
            Collection<FeConverterControllerBlockEntity> converters,
            Collection<TransformerBushingBlockEntity> bushings,
            Collection<de.mts.syscore.power.platform.generation.GeneratorBlockEntity> generators,
            Collection<de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity> storages,
            @Nullable de.mts.syscore.power.core.generation.GridFrequencyDynamics frequencyDynamics
    ) {
        tickDimension(level, bays, transformers, converters, bushings, generators, storages,
                List.of(), List.of(), List.of(), frequencyDynamics);
    }

    /**
     * Executes one solve + renewable + frequency-dynamics + active FE push pass for a loaded {@link ServerLevel}.
     * Rebuilds the cached cable topology only when {@link GridTopologyService} version
     * or the registered endpoint set changes.
     */
    public static void tickDimension(
            @Nullable ServerLevel level,
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerControllerBlockEntity> transformers,
            Collection<FeConverterControllerBlockEntity> converters,
            Collection<TransformerBushingBlockEntity> bushings,
            Collection<de.mts.syscore.power.platform.generation.GeneratorBlockEntity> generators,
            Collection<de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity> storages,
            Collection<de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity> solarPanels,
            Collection<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity> smallWindTurbines,
            Collection<de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity> largeWindTurbines,
            @Nullable de.mts.syscore.power.core.generation.GridFrequencyDynamics frequencyDynamics
    ) {
        if (level == null) {
            return;
        }
        if (bays.isEmpty() && transformers.isEmpty() && converters.isEmpty()
                && bushings.isEmpty() && generators.isEmpty() && storages.isEmpty()
                && solarPanels.isEmpty() && smallWindTurbines.isEmpty() && largeWindTurbines.isEmpty()) {
            return;
        }

        // Refresh local clamp coupling on 48V exotic UPS / 230V online UPS before signature check.
        for (var st : storages) {
            if (st != null && !st.isRemoved()) {
                st.refreshLocalClampCoupling();
                st.state().clearLiveWatts();
            }
        }

        String dimId = level.dimension().identifier().toString();
        long version = GridTopologyService.instance().version(dimId, MediumType.POWER);
        int signature = computeEndpointSignature(
                bays, transformers, converters, bushings, generators, storages,
                solarPanels, smallWindTurbines, largeWindTurbines);

        CachedTopology cached = CACHES.get(level.dimension());
        if (cached == null || cached.topologyVersion() != version || cached.endpointSignature() != signature) {
            cached = rebuildTopology(level, version, signature, bays, bushings, generators, storages,
                    solarPanels, smallWindTurbines);
            CACHES.put(level.dimension(), cached);
        }

        // Clear live voltage on all bushings before solver commits updated energization.
        for (TransformerBushingBlockEntity b : bushings) {
            if (b != null && !b.isRemoved()) {
                b.setLiveVolts(0.0);
            }
        }
        Map<BlockPos, TransformerBushingBlockEntity> bushingByPos = new HashMap<>();
        for (TransformerBushingBlockEntity b : bushings) {
            if (b != null && !b.isRemoved()) {
                bushingByPos.put(b.getBlockPos(), b);
            }
        }

        GridNetworkSnapshot.Builder builder = GridNetworkSnapshot.builder();
        builder.addCables(cached.cables());

        for (SwitchboardBlockEntity bay : bays) {
            if (bay == null || bay.isRemoved()) {
                continue;
            }
            NodePos pos = PowerMultiblockManager.toNodePos(bay.getBlockPos());
            builder.addSwitchboard(new GridSwitchboardNode(
                    pos, bay.bay(), bay.maxRatedWatts(), bay::feedTelemetry));
        }

        for (TransformerControllerBlockEntity tr : transformers) {
            if (tr == null || tr.isRemoved()) {
                continue;
            }
            BlockPos pPos = tr.boundPrimaryBushingPos();
            BlockPos sPos = tr.boundSecondaryBushingPos();
            if (!tr.state().isFormed() || pPos == null || sPos == null) {
                tr.setLiveEnergization(0.0, 0.0);
                tr.state().clearLiveWatts();
                continue;
            }
            TransformerBushingBlockEntity pBe = bushingByPos.get(pPos);
            TransformerBushingBlockEntity sBe = bushingByPos.get(sPos);
            builder.addTransformer(new GridTransformerLink(
                    tr.getBlockPos().asLong(),
                    PowerMultiblockManager.toNodePos(pPos),
                    PowerMultiblockManager.toNodePos(sPos),
                    tr.state(),
                    (pv, sv) -> {
                        tr.setLiveEnergization(pv, sv);
                        if (pBe != null) {
                            pBe.setLiveVolts(pv);
                        }
                        if (sBe != null) {
                            sBe.setLiveVolts(sv);
                        }
                    }));
        }

        boolean hasActiveStorageOrFeInfeed = false;
        double inverterAndStorageSupplyWatts = 0.0;
        double totalDemandWatts = 0.0;
        double totalAvailableSyncSupplyWatts = 0.0;
        List<de.mts.syscore.power.core.generation.GeneratorState> genStates = new ArrayList<>();
        Map<NodePos, de.mts.syscore.power.core.generation.GeneratorState> gensByNode = new HashMap<>();

        for (FeConverterControllerBlockEntity cv : converters) {
            if (cv == null || cv.isRemoved()) {
                continue;
            }
            BlockPos bPos = cv.boundGridBushingPos();
            if (!cv.state().isFormed() || bPos == null) {
                cv.setLiveGridVolts(0.0);
                cv.state().clearLiveMetrics();
                continue;
            }
            TransformerBushingBlockEntity bBe = bushingByPos.get(bPos);
            NodePos node = PowerMultiblockManager.toNodePos(bPos);
            String id = "fe_conv_" + cv.getBlockPos().getX() + "_" + cv.getBlockPos().getY() + "_" + cv.getBlockPos().getZ();
            ConverterDirection dir = cv.state().direction();
            if (dir == ConverterDirection.FE_TO_GRID) {
                double availOut = cv.state().availableGridOutputWatts();
                if (availOut > 0.0) {
                    hasActiveStorageOrFeInfeed = true;
                    inverterAndStorageSupplyWatts += availOut;
                }
                builder.addSource(GridPowerSource.ofFeConverter(id, node, cv.state(), v -> {
                    cv.setLiveGridVolts(v);
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            } else if (dir == ConverterDirection.GRID_TO_FE) {
                totalDemandWatts += cv.state().demandedGridInputWatts();
                builder.addSink(GridPowerSink.ofFeConverter(id, node, cv.state(), v -> {
                    cv.setLiveGridVolts(v);
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            } else {
                cv.setLiveGridVolts(0.0);
                cv.state().clearLiveMetrics();
            }
        }

        double currentHz = frequencyDynamics != null ? frequencyDynamics.getGridFrequencyHz() : 50.0;
        for (var gen : generators) {
            if (gen == null || gen.isRemoved()) {
                continue;
            }
            boolean isMb = gen.state().spec().family().isMultiblock();
            BlockPos attachPos = isMb ? gen.boundGridBushingPos() : gen.getBlockPos();
            if ((isMb && (!gen.state().isFormed() || attachPos == null))) {
                gen.setLiveBusTelemetry(0.0, currentHz);
                gen.state().clearLiveWatts();
                continue;
            }
            TransformerBushingBlockEntity bBe = isMb ? bushingByPos.get(attachPos) : null;
            NodePos node = PowerMultiblockManager.toNodePos(attachPos);
            genStates.add(gen.state());
            gensByNode.put(node, gen.state());
            if (gen.state().spec().family().producesActivePower()) {
                totalAvailableSyncSupplyWatts += gen.state().availableOutputWatts();
                String id = "gen_" + gen.getBlockPos().asLong();
                builder.addSource(GridPowerSource.ofGenerator(id, node, gen.state(), v -> {
                    gen.setLiveBusTelemetry(v, currentHz);
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            } else {
                totalDemandWatts += gen.state().condenserDemandedWatts();
                String id = "cond_" + gen.getBlockPos().asLong();
                builder.addSink(GridPowerSink.ofCondenser(id, node, gen.state(), v -> {
                    gen.setLiveBusTelemetry(v, currentHz);
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            }
        }

        for (var st : storages) {
            if (st == null || st.isRemoved()) {
                continue;
            }
            var fam = st.state().spec().family();
            BlockPos attachPos;
            if (fam.isMultiblock()) {
                attachPos = st.boundGridBushingPos();
                if (!st.state().isFormed() || attachPos == null) {
                    st.state().setLiveBusVolts(0.0);
                    continue;
                }
            } else if (fam.isLocalClampOnly()) {
                attachPos = st.coupledLocalSwitchboardPos();
                if (attachPos == null || !st.state().isLocalClampCoupled()) {
                    st.state().setLiveBusVolts(0.0);
                    continue;
                }
            } else {
                attachPos = st.getBlockPos();
            }
            TransformerBushingBlockEntity bBe = fam.isMultiblock() ? bushingByPos.get(attachPos) : null;
            NodePos node = PowerMultiblockManager.toNodePos(attachPos);
            String id = "storage_" + st.getBlockPos().asLong();
            if (st.state().canDischarge()) {
                double availDis = st.state().availableDischargeWatts();
                if (availDis > 0.0) {
                    hasActiveStorageOrFeInfeed = true;
                    inverterAndStorageSupplyWatts += availDis;
                }
                builder.addSource(GridPowerSource.ofStorage(id + "_src", node, st.state(), v -> {
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            }
            if (st.state().canCharge()) {
                builder.addSink(GridPowerSink.ofStorage(id + "_sink", node, st.state(), v -> {
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            }
        }

        double renewableAvailableWatts = 0.0;
        double windInertia = 0.0;
        for (var sp : solarPanels) {
            if (sp == null || sp.isRemoved()) {
                continue;
            }
            sp.state().clearLiveWatts();
            if (sp.state().availableOutputWatts() > 0.0) {
                hasActiveStorageOrFeInfeed = true;
                renewableAvailableWatts += sp.state().availableOutputWatts();
            }
            NodePos node = PowerMultiblockManager.toNodePos(sp.getBlockPos());
            String id = "solar_" + sp.getBlockPos().asLong();
            builder.addSource(GridPowerSource.ofSolarPanel(id, node, sp.state(), v -> {
            }));
        }
        for (var sw : smallWindTurbines) {
            if (sw == null || sw.isRemoved()) {
                continue;
            }
            sw.state().clearLiveWatts();
            if (sw.state().availableOutputWatts() > 0.0) {
                hasActiveStorageOrFeInfeed = true;
                renewableAvailableWatts += sw.state().availableOutputWatts();
            }
            windInertia += sw.state().effectiveInertiaContribution();
            NodePos node = PowerMultiblockManager.toNodePos(sw.getBlockPos());
            String id = "small_wind_" + sw.getBlockPos().asLong();
            builder.addSource(GridPowerSource.ofWindTurbine(id, node, sw.state(), v -> {
            }));
        }
        for (var lw : largeWindTurbines) {
            if (lw == null || lw.isRemoved()) {
                continue;
            }
            lw.state().clearLiveWatts();
            BlockPos bPos = lw.boundGridBushingPos();
            if (!lw.state().isFormed() || bPos == null) {
                lw.state().setLiveBusVolts(0.0);
                continue;
            }
            if (lw.state().availableOutputWatts() > 0.0) {
                hasActiveStorageOrFeInfeed = true;
                renewableAvailableWatts += lw.state().availableOutputWatts();
            }
            windInertia += lw.state().effectiveInertiaContribution();
            TransformerBushingBlockEntity bBe = bushingByPos.get(bPos);
            NodePos node = PowerMultiblockManager.toNodePos(bPos);
            String id = "large_wind_" + lw.getBlockPos().asLong();
            builder.addSource(GridPowerSource.ofWindTurbine(id, node, lw.state(), v -> {
                if (bBe != null) {
                    bBe.setLiveVolts(v);
                }
            }));
        }

        // External Core POWER_SOURCE endpoints discovered during topology rebuild.
        for (BlockPos srcPos : cached.externalSources()) {
            if (!level.isLoaded(srcPos)) {
                continue;
            }
            IPowerSource extSrc = queryExternalSource(level, srcPos);
            if (extSrc == null || !extSrc.isConducting()) {
                continue;
            }
            NodePos node = PowerMultiblockManager.toNodePos(srcPos);
            VoltageTier tier = extSrc.voltageTier();
            SourcePriority prio = extSrc.priority();
            boolean droop = extSrc.supportsDroopSharing();
            long avail = extSrc.availableWatts();
            if (avail <= 0L) {
                continue;
            }
            hasActiveStorageOrFeInfeed = true;
            inverterAndStorageSupplyWatts += avail;
            String id = "ext_src_" + srcPos.asLong();
            builder.addSource(new GridPowerSource() {
                @Override
                public String id() {
                    return id;
                }

                @Override
                public NodePos node() {
                    return node;
                }

                @Override
                public VoltageTier voltageTier() {
                    return tier;
                }

                @Override
                public SourcePriority priority() {
                    return prio;
                }

                @Override
                public boolean supportsDroopSharing() {
                    return droop;
                }

                @Override
                public double availableOutputWatts() {
                    return avail;
                }

                @Override
                public double commitSupplyWatts(double requestedOutputWatts) {
                    return Math.min((double) avail, Math.max(0.0, requestedOutputWatts));
                }
            });
        }

        // External Core POWER_ENDPOINT consumers discovered during topology rebuild.
        for (BlockPos sinkPos : cached.externalSinks()) {
            if (!level.isLoaded(sinkPos)) {
                continue;
            }
            IPowerEndpoint extEp = queryExternalEndpoint(level, sinkPos);
            if (extEp == null || !extEp.isConducting()) {
                continue;
            }
            long demand = extEp.currentLoadWatts();
            if (demand <= 0L) {
                continue;
            }
            NodePos node = PowerMultiblockManager.toNodePos(sinkPos);
            VoltageTier tier = extEp.voltageTier();
            String id = "ext_sink_" + sinkPos.asLong();
            builder.addSink(new GridPowerSink() {
                @Override
                public String id() {
                    return id;
                }

                @Override
                public NodePos node() {
                    return node;
                }

                @Override
                public VoltageTier voltageTier() {
                    return tier;
                }

                @Override
                public double demandedInputWatts() {
                    return demand;
                }

                @Override
                public double commitReceiveWatts(double deliveredInputWatts) {
                    return Math.min((double) demand, Math.max(0.0, deliveredInputWatts));
                }
            });
        }

        MultiVoltageGridSolver.SolveSummary solveSummary = SOLVER.solve(builder.build());

        // Detect dual ISOCHRONOUS masters per connected component and step frequency/inertia dynamics.
        if (frequencyDynamics != null) {
            if (!gensByNode.isEmpty()) {
                List<Set<NodePos>> comps = buildConnectedComponents(cached.cables(), transformers);
                frequencyDynamics.detectAndTripDualIsochronousMasters(comps, gensByNode);
            }
            frequencyDynamics.stepFrequency(
                    genStates,
                    windInertia,
                    solveSummary.energizedFirmDemandWatts(),
                    totalAvailableSyncSupplyWatts + renewableAvailableWatts,
                    inverterAndStorageSupplyWatts,
                    hasActiveStorageOrFeInfeed);
            double solvedHz = frequencyDynamics.getGridFrequencyHz();
            for (var gen : generators) {
                if (gen != null && !gen.isRemoved()) {
                    gen.setLiveBusTelemetry(gen.liveBusVolts(), solvedHz);
                }
            }
        }

        // Actively push buffered FE out of every GRID_TO_FE converter port.
        for (FeConverterControllerBlockEntity cv : converters) {
            if (cv != null && !cv.isRemoved() && cv.state().direction() == ConverterDirection.GRID_TO_FE) {
                cv.pushBufferedFeToNeighbors();
            }
        }
    }

    private static List<Set<NodePos>> buildConnectedComponents(
            List<GridCableSegment> cables,
            Collection<TransformerControllerBlockEntity> transformers
    ) {
        Map<NodePos, NodePos> parent = new HashMap<>();
        java.util.function.Function<NodePos, NodePos> find = new java.util.function.Function<>() {
            @Override
            public NodePos apply(NodePos x) {
                NodePos p = parent.getOrDefault(x, x);
                if (!p.equals(x)) {
                    p = apply(p);
                    parent.put(x, p);
                } else {
                    parent.putIfAbsent(x, x);
                }
                return p;
            }
        };
        for (GridCableSegment seg : cables) {
            NodePos ra = find.apply(seg.from());
            NodePos rb = find.apply(seg.to());
            if (!ra.equals(rb)) {
                parent.put(ra, rb);
            }
        }
        for (TransformerControllerBlockEntity tr : transformers) {
            if (tr != null && !tr.isRemoved() && tr.state().canOperate()
                    && tr.boundPrimaryBushingPos() != null && tr.boundSecondaryBushingPos() != null) {
                NodePos ra = find.apply(PowerMultiblockManager.toNodePos(tr.boundPrimaryBushingPos()));
                NodePos rb = find.apply(PowerMultiblockManager.toNodePos(tr.boundSecondaryBushingPos()));
                if (!ra.equals(rb)) {
                    parent.put(ra, rb);
                }
            }
        }
        Map<NodePos, Set<NodePos>> groups = new LinkedHashMap<>();
        for (NodePos node : new ArrayList<>(parent.keySet())) {
            groups.computeIfAbsent(find.apply(node), k -> new LinkedHashSet<>()).add(node);
        }
        return new ArrayList<>(groups.values());
    }

    private static int computeEndpointSignature(
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerControllerBlockEntity> transformers,
            Collection<FeConverterControllerBlockEntity> converters,
            Collection<TransformerBushingBlockEntity> bushings,
            Collection<de.mts.syscore.power.platform.generation.GeneratorBlockEntity> generators,
            Collection<de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity> storages,
            Collection<de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity> solarPanels,
            Collection<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity> smallWindTurbines,
            Collection<de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity> largeWindTurbines
    ) {
        int hash = 17;
        for (SwitchboardBlockEntity b : bays) {
            if (b != null && !b.isRemoved()) {
                hash = 31 * hash + Long.hashCode(b.getBlockPos().asLong());
                hash = 31 * hash + (b.isConducting() ? 1 : 0);
            }
        }
        for (TransformerControllerBlockEntity t : transformers) {
            if (t != null && !t.isRemoved()) {
                hash = 31 * hash + Long.hashCode(t.getBlockPos().asLong());
                hash = 31 * hash + (t.state().isFormed() ? 1 : 0);
                if (t.boundPrimaryBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(t.boundPrimaryBushingPos().asLong());
                }
                if (t.boundSecondaryBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(t.boundSecondaryBushingPos().asLong());
                }
            }
        }
        for (FeConverterControllerBlockEntity c : converters) {
            if (c != null && !c.isRemoved()) {
                hash = 31 * hash + Long.hashCode(c.getBlockPos().asLong());
                hash = 31 * hash + (c.state().isFormed() ? 1 : 0);
                hash = 31 * hash + c.state().direction().ordinal();
                if (c.boundGridBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(c.boundGridBushingPos().asLong());
                }
            }
        }
        for (TransformerBushingBlockEntity b : bushings) {
            if (b != null && !b.isRemoved() && b.boundControllerPos() != null) {
                hash = 31 * hash + Long.hashCode(b.getBlockPos().asLong());
            }
        }
        for (var g : generators) {
            if (g != null && !g.isRemoved()) {
                hash = 31 * hash + Long.hashCode(g.getBlockPos().asLong());
                hash = 31 * hash + (g.state().isFormed() ? 1 : 0);
                hash = 31 * hash + (g.state().isCoupled() ? 2 : 0);
                if (g.boundGridBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(g.boundGridBushingPos().asLong());
                }
            }
        }
        for (var s : storages) {
            if (s != null && !s.isRemoved()) {
                hash = 31 * hash + Long.hashCode(s.getBlockPos().asLong());
                hash = 31 * hash + (s.state().isFormed() ? 1 : 0);
                hash = 31 * hash + (s.state().isLocalClampCoupled() ? 2 : 0);
                if (s.boundGridBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(s.boundGridBushingPos().asLong());
                }
            }
        }
        for (var sp : solarPanels) {
            if (sp != null && !sp.isRemoved()) {
                hash = 31 * hash + Long.hashCode(sp.getBlockPos().asLong());
                hash = 31 * hash + (sp.state().isFeedEnabled() ? 1 : 0);
            }
        }
        for (var sw : smallWindTurbines) {
            if (sw != null && !sw.isRemoved()) {
                hash = 31 * hash + Long.hashCode(sw.getBlockPos().asLong());
                hash = 31 * hash + (sw.state().isRunning() ? 1 : 0);
            }
        }
        for (var lw : largeWindTurbines) {
            if (lw != null && !lw.isRemoved()) {
                hash = 31 * hash + Long.hashCode(lw.getBlockPos().asLong());
                hash = 31 * hash + (lw.state().isFormed() ? 1 : 0);
                if (lw.boundGridBushingPos() != null) {
                    hash = 31 * hash + Long.hashCode(lw.boundGridBushingPos().asLong());
                }
            }
        }
        return hash;
    }

    private static CachedTopology rebuildTopology(
            ServerLevel level,
            long version,
            int signature,
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerBushingBlockEntity> bushings,
            Collection<de.mts.syscore.power.platform.generation.GeneratorBlockEntity> generators,
            Collection<de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity> storages,
            Collection<de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity> solarPanels,
            Collection<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity> smallWindTurbines
    ) {
        Map<BlockPos, IPowerEndpoint> seedEndpoints = new LinkedHashMap<>();
        for (SwitchboardBlockEntity bay : bays) {
            if (bay != null && !bay.isRemoved() && level.isLoaded(bay.getBlockPos())) {
                seedEndpoints.put(bay.getBlockPos().immutable(), bay);
            }
        }
        for (TransformerBushingBlockEntity bushing : bushings) {
            if (bushing != null && !bushing.isRemoved()
                    && bushing.boundControllerPos() != null
                    && level.isLoaded(bushing.getBlockPos())) {
                seedEndpoints.put(bushing.getBlockPos().immutable(), bushing);
            }
        }
        for (var gen : generators) {
            if (gen != null && !gen.isRemoved()
                    && !gen.state().spec().family().isMultiblock()
                    && level.isLoaded(gen.getBlockPos())) {
                seedEndpoints.put(gen.getBlockPos().immutable(), gen);
            }
        }
        for (var st : storages) {
            if (st != null && !st.isRemoved()
                    && !st.state().spec().family().isMultiblock()
                    && !st.state().spec().family().isLocalClampOnly()
                    && level.isLoaded(st.getBlockPos())) {
                seedEndpoints.put(st.getBlockPos().immutable(), st);
            }
        }
        for (var sp : solarPanels) {
            if (sp != null && !sp.isRemoved() && level.isLoaded(sp.getBlockPos())) {
                seedEndpoints.put(sp.getBlockPos().immutable(), sp);
            }
        }
        for (var sw : smallWindTurbines) {
            if (sw != null && !sw.isRemoved() && level.isLoaded(sw.getBlockPos())) {
                seedEndpoints.put(sw.getBlockPos().immutable(), sw);
            }
        }

        List<GridCableSegment> segments = new ArrayList<>();
        Set<String> emittedKeys = new HashSet<>();
        Set<BlockPos> externalSources = new LinkedHashSet<>();
        Set<BlockPos> externalSinks = new LinkedHashSet<>();
        Map<BlockPos, Map<Integer, TrayLane>> trayCache = new HashMap<>();

        // 1. Direct neighbor connections between seed endpoints (switchboard rows, solar clusters, direct ties).
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos pos = entry.getKey();
            IPowerEndpoint ep = entry.getValue();
            BlockState selfState = level.getBlockState(pos);
            for (Direction dir : Direction.values()) {
                BlockPos nbPos = pos.relative(dir);
                if (!level.isLoaded(nbPos)) {
                    continue;
                }
                IPowerEndpoint nbSeed = seedEndpoints.get(nbPos);
                if (nbSeed != null) {
                    if (nbSeed.voltageTier() != ep.voltageTier()) {
                        continue;
                    }
                    // Adjacent switchboards only tie horizontally along the same FACING row.
                    if (ep instanceof SwitchboardBlockEntity && nbSeed instanceof SwitchboardBlockEntity) {
                        if (dir.getAxis().isVertical()) {
                            continue;
                        }
                        BlockState nbState = level.getBlockState(nbPos);
                        if (selfState.hasProperty(SwitchboardBlock.FACING)
                                && nbState.hasProperty(SwitchboardBlock.FACING)
                                && selfState.getValue(SwitchboardBlock.FACING) != nbState.getValue(SwitchboardBlock.FACING)) {
                            continue;
                        }
                    }
                    // Adjacent solar panels couple horizontally as a lossless cluster (no vertical stacking link).
                    if (ep instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity
                            && nbSeed instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity
                            && dir.getAxis().isVertical()) {
                        continue;
                    }
                    long cap = Math.max(1L, Math.min(ep.maxRatedWatts(), nbSeed.maxRatedWatts()));
                    emitSegment(segments, emittedKeys, pos, nbPos, ep.voltageTier(), cap, 0.0, 0);
                    continue;
                }
                // Check external Core POWER_SOURCE / POWER_ENDPOINT directly adjacent.
                BlockEntity nbBe = level.getBlockEntity(nbPos);
                if (!isInternalPowerBe(nbBe)) {
                    IPowerSource extSrc = queryExternalSource(level, nbPos);
                    if (extSrc != null && extSrc.voltageTier() == ep.voltageTier()) {
                        externalSources.add(nbPos.immutable());
                        emitSegment(segments, emittedKeys, pos, nbPos, ep.voltageTier(),
                                Math.max(1L, Math.min(ep.maxRatedWatts(), extSrc.maxRatedWatts())), 0.0, 0);
                        continue;
                    }
                    IPowerEndpoint extEp = queryExternalEndpoint(level, nbPos);
                    if (extEp != null && extEp.voltageTier() == ep.voltageTier()) {
                        externalSinks.add(nbPos.immutable());
                        emitSegment(segments, emittedKeys, pos, nbPos, ep.voltageTier(),
                                Math.max(1L, Math.min(ep.maxRatedWatts(), extEp.maxRatedWatts())), 0.0, 0);
                    }
                }
            }
        }

        // 2. Lane-accurate syscore:cable_tray traversal from every seed endpoint.
        Set<LaneKey> visitedLanes = new HashSet<>();
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos epPos = entry.getKey();
            IPowerEndpoint ep = entry.getValue();
            for (Direction dir : Direction.values()) {
                BlockPos trayPos = epPos.relative(dir);
                if (!level.isLoaded(trayPos) || !isBlockId(level.getBlockState(trayPos), CABLE_TRAY_ID)) {
                    continue;
                }
                Map<Integer, TrayLane> lanes = readTrayLanes(level, trayPos, trayCache);
                Direction backToEp = dir.getOpposite();
                for (var laneEntry : lanes.entrySet()) {
                    int slot = laneEntry.getKey();
                    TrayLane lane = laneEntry.getValue();
                    if (lane.spec().voltageTier() != ep.voltageTier()) {
                        continue;
                    }
                    if (!lane.isExternalExit(backToEp) && !lane.canDockOpenEnd(backToEp)) {
                        continue;
                    }
                    LaneKey start = new LaneKey(trayPos.immutable(), slot);
                    if (!visitedLanes.add(start)) {
                        continue;
                    }
                    traceTrayLaneComponent(
                            level, start, lane.spec(), seedEndpoints, trayCache,
                            visitedLanes, segments, emittedKeys, externalSources, externalSinks);
                }
            }
        }

        // 3. Standalone syscore:power_cable_230v conduit traversal from 230 V seed endpoints.
        PowerCableSpec cable230 = CableTrayRegistry.getPowerCable(POWER_CABLE_230V_ID).orElse(DEFAULT_230V_SPEC);
        Set<BlockPos> visitedConduits = new HashSet<>();
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos epPos = entry.getKey();
            if (entry.getValue().voltageTier() != VoltageTier.AC_230V) {
                continue;
            }
            for (Direction dir : Direction.values()) {
                BlockPos start = epPos.relative(dir);
                if (!level.isLoaded(start) || !isBlockId(level.getBlockState(start), POWER_CABLE_230V_ID)) {
                    continue;
                }
                if (!visitedConduits.add(start.immutable())) {
                    continue;
                }
                traceStandaloneConduitComponent(
                        level, start.immutable(), cable230, seedEndpoints,
                        visitedConduits, segments, emittedKeys, externalSources, externalSinks);
            }
        }

        return new CachedTopology(version, signature, List.copyOf(segments),
                Set.copyOf(externalSources), Set.copyOf(externalSinks));
    }

    private static void traceTrayLaneComponent(
            ServerLevel level,
            LaneKey start,
            PowerCableSpec spec,
            Map<BlockPos, IPowerEndpoint> seedEndpoints,
            Map<BlockPos, Map<Integer, TrayLane>> trayCache,
            Set<LaneKey> visitedGlobal,
            List<GridCableSegment> segments,
            Set<String> emittedKeys,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks
    ) {
        ArrayDeque<LaneKey> queue = new ArrayDeque<>();
        Map<LaneKey, Integer> dist = new HashMap<>();
        Map<BlockPos, Integer> reachedEndpoints = new LinkedHashMap<>();
        queue.add(start);
        dist.put(start, 1);

        while (!queue.isEmpty() && dist.size() < MAX_TRAYS_PER_SEARCH) {
            LaneKey cur = queue.poll();
            int curDist = dist.get(cur);
            TrayLane lane = readTrayLanes(level, cur.pos(), trayCache).get(cur.slot());
            if (lane == null) {
                continue;
            }
            for (Direction dir : Direction.values()) {
                if (!lane.isSideOpen(dir)) {
                    continue;
                }
                BlockPos nbPos = cur.pos().relative(dir);
                if (!level.isLoaded(nbPos)) {
                    continue;
                }
                if (isBlockId(level.getBlockState(nbPos), CABLE_TRAY_ID)) {
                    int nbSlot = lane.neighborSlot(dir);
                    if (lane.isConnectedOn(dir) && nbSlot >= 0 && nbSlot < MAX_TRAY_SLOTS) {
                        TrayLane nbLane = readTrayLanes(level, nbPos, trayCache).get(nbSlot);
                        if (nbLane != null && nbLane.isSideOpen(dir.getOpposite())
                                && nbLane.spec().voltageTier() == spec.voltageTier()) {
                            LaneKey next = new LaneKey(nbPos.immutable(), nbSlot);
                            if (!dist.containsKey(next)) {
                                dist.put(next, curDist + 1);
                                visitedGlobal.add(next);
                                queue.add(next);
                            }
                        }
                    }
                    continue;
                }
                if (lane.isExternalExit(dir) || lane.canDockOpenEnd(dir)) {
                    IPowerEndpoint seed = seedEndpoints.get(nbPos);
                    if (seed != null && seed.voltageTier() == spec.voltageTier() && seed.canConnect(dir.getOpposite())) {
                        reachedEndpoints.merge(nbPos.immutable(), curDist, Math::min);
                        continue;
                    }
                    BlockEntity nbBe = level.getBlockEntity(nbPos);
                    if (!isInternalPowerBe(nbBe)) {
                        IPowerSource extSrc = queryExternalSource(level, nbPos);
                        if (extSrc != null && extSrc.voltageTier() == spec.voltageTier()) {
                            BlockPos imm = nbPos.immutable();
                            externalSources.add(imm);
                            reachedEndpoints.merge(imm, curDist, Math::min);
                            continue;
                        }
                        IPowerEndpoint extEp = queryExternalEndpoint(level, nbPos);
                        if (extEp != null && extEp.voltageTier() == spec.voltageTier()) {
                            BlockPos imm = nbPos.immutable();
                            externalSinks.add(imm);
                            reachedEndpoints.merge(imm, curDist, Math::min);
                        }
                    }
                }
            }
        }

        List<Map.Entry<BlockPos, Integer>> endpoints = new ArrayList<>(reachedEndpoints.entrySet());
        for (int i = 0; i < endpoints.size(); i++) {
            for (int j = i + 1; j < endpoints.size(); j++) {
                BlockPos a = endpoints.get(i).getKey();
                BlockPos b = endpoints.get(j).getKey();
                int approxLen = Math.max(1, endpoints.get(i).getValue() + endpoints.get(j).getValue() - 1);
                emitSegment(segments, emittedKeys, a, b, spec.voltageTier(),
                        spec.maxWatts(), spec.lossPerBlock(), approxLen);
            }
        }
    }

    private static void traceStandaloneConduitComponent(
            ServerLevel level,
            BlockPos start,
            PowerCableSpec spec,
            Map<BlockPos, IPowerEndpoint> seedEndpoints,
            Set<BlockPos> visitedGlobal,
            List<GridCableSegment> segments,
            Set<String> emittedKeys,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks
    ) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, Integer> dist = new HashMap<>();
        Map<BlockPos, Integer> reachedEndpoints = new LinkedHashMap<>();
        queue.add(start);
        dist.put(start, 1);

        while (!queue.isEmpty() && dist.size() < MAX_CONDUITS_PER_SEARCH) {
            BlockPos cur = queue.poll();
            int curDist = dist.get(cur);
            for (Direction dir : Direction.values()) {
                BlockPos nbPos = cur.relative(dir);
                if (!level.isLoaded(nbPos)) {
                    continue;
                }
                if (isBlockId(level.getBlockState(nbPos), POWER_CABLE_230V_ID)) {
                    BlockPos imm = nbPos.immutable();
                    if (!dist.containsKey(imm)) {
                        dist.put(imm, curDist + 1);
                        visitedGlobal.add(imm);
                        queue.add(imm);
                    }
                    continue;
                }
                IPowerEndpoint seed = seedEndpoints.get(nbPos);
                if (seed != null && seed.voltageTier() == VoltageTier.AC_230V) {
                    reachedEndpoints.merge(nbPos.immutable(), curDist, Math::min);
                    continue;
                }
                BlockEntity nbBe = level.getBlockEntity(nbPos);
                if (!isInternalPowerBe(nbBe)) {
                    IPowerSource extSrc = queryExternalSource(level, nbPos);
                    if (extSrc != null && extSrc.voltageTier() == VoltageTier.AC_230V) {
                        BlockPos imm = nbPos.immutable();
                        externalSources.add(imm);
                        reachedEndpoints.merge(imm, curDist, Math::min);
                        continue;
                    }
                    IPowerEndpoint extEp = queryExternalEndpoint(level, nbPos);
                    if (extEp != null && extEp.voltageTier() == VoltageTier.AC_230V) {
                        BlockPos imm = nbPos.immutable();
                        externalSinks.add(imm);
                        reachedEndpoints.merge(imm, curDist, Math::min);
                    }
                }
            }
        }

        List<Map.Entry<BlockPos, Integer>> endpoints = new ArrayList<>(reachedEndpoints.entrySet());
        for (int i = 0; i < endpoints.size(); i++) {
            for (int j = i + 1; j < endpoints.size(); j++) {
                BlockPos a = endpoints.get(i).getKey();
                BlockPos b = endpoints.get(j).getKey();
                int approxLen = Math.max(1, endpoints.get(i).getValue() + endpoints.get(j).getValue() - 1);
                emitSegment(segments, emittedKeys, a, b, VoltageTier.AC_230V,
                        spec.maxWatts(), spec.lossPerBlock(), approxLen);
            }
        }
    }

    private static Map<Integer, TrayLane> readTrayLanes(
            ServerLevel level, BlockPos trayPos, Map<BlockPos, Map<Integer, TrayLane>> cache) {
        Map<Integer, TrayLane> existing = cache.get(trayPos);
        if (existing != null) {
            return existing;
        }
        Map<Integer, TrayLane> lanes = new HashMap<>();
        BlockEntity be = level.getBlockEntity(trayPos);
        if (be != null) {
            CompoundTag tag = be.saveWithoutMetadata(level.registryAccess());
            int disconnected = tag.getIntOr("DisconnectedSides", 0) & 0x3F;
            for (int slot = 0; slot < MAX_TRAY_SLOTS; slot++) {
                String media = tag.getStringOr("StrandMedia_" + slot, "");
                if (!"POWER_230V".equals(media)) {
                    continue;
                }
                String cableIdStr = tag.getStringOr("StrandCable_" + slot, "");
                Identifier cableId = cableIdStr.isEmpty() ? POWER_CABLE_230V_ID : Identifier.tryParse(cableIdStr);
                PowerCableSpec spec = cableId == null
                        ? DEFAULT_230V_SPEC
                        : CableTrayRegistry.getPowerCable(cableId).orElse(DEFAULT_230V_SPEC);
                int mask = tag.getIntOr("StrandMask_" + slot, 0) & 0x3F;
                int packedNb = tag.getIntOr("StrandNb_" + slot, 0xFFFFFF);
                boolean hasMuffe = tag.getBooleanOr("StrandMuffe_" + slot, false);
                lanes.put(slot, new TrayLane(spec, disconnected, mask, packedNb, hasMuffe));
            }
        }
        cache.put(trayPos.immutable(), lanes);
        return lanes;
    }

    private static void emitSegment(
            List<GridCableSegment> out,
            Set<String> emittedKeys,
            BlockPos a,
            BlockPos b,
            VoltageTier tier,
            long maxWatts,
            double lossPerBlock,
            int lengthBlocks
    ) {
        if (a.equals(b)) {
            return;
        }
        long la = a.asLong();
        long lb = b.asLong();
        long lo = Math.min(la, lb);
        long hi = Math.max(la, lb);
        String key = lo + "|" + hi + "|" + tier.name() + "|" + maxWatts;
        if (!emittedKeys.add(key)) {
            return;
        }
        out.add(new GridCableSegment(
                PowerMultiblockManager.toNodePos(a),
                PowerMultiblockManager.toNodePos(b),
                tier, maxWatts, lossPerBlock, lengthBlocks));
    }

    private static boolean isBlockId(BlockState state, Identifier id) {
        return id.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Excludes all add-on-internal power block entities from external Core capability discovery. */
    private static boolean isInternalPowerBe(@Nullable BlockEntity be) {
        return be instanceof SwitchboardBlockEntity
                || be instanceof TransformerBushingBlockEntity
                || be instanceof TransformerControllerBlockEntity
                || be instanceof FeConverterControllerBlockEntity
                || be instanceof de.mts.syscore.power.platform.converter.FeConverterPortBlockEntity
                || be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity
                || be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity
                || be instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity
                || be instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity
                || be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity;
    }

    private static @Nullable IPowerSource queryExternalSource(ServerLevel level, BlockPos pos) {
        IPowerSource src = level.getCapability(SysCoreCapabilities.POWER_SOURCE, pos, null);
        if (src != null) {
            return src;
        }
        for (Direction d : Direction.values()) {
            src = level.getCapability(SysCoreCapabilities.POWER_SOURCE, pos, d);
            if (src != null) {
                return src;
            }
        }
        return null;
    }

    private static @Nullable IPowerEndpoint queryExternalEndpoint(ServerLevel level, BlockPos pos) {
        IPowerEndpoint ep = level.getCapability(SysCoreCapabilities.POWER_ENDPOINT, pos, null);
        if (ep != null) {
            return ep;
        }
        for (Direction d : Direction.values()) {
            ep = level.getCapability(SysCoreCapabilities.POWER_ENDPOINT, pos, d);
            if (ep != null) {
                return ep;
            }
        }
        return null;
    }
}
