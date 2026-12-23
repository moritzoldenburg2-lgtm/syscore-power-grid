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
import de.mts.syscore.power.api.PowerSupplySlice;
import de.mts.syscore.power.api.platform.GridEndpointRegistry;
import de.mts.syscore.power.api.platform.ICableTrayPowerView;
import de.mts.syscore.power.api.platform.IPowerConsumer;
import de.mts.syscore.power.api.platform.SysCorePowerCapabilities;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.grid.GridCableSegment;
import de.mts.syscore.power.core.grid.GridNetworkSnapshot;
import de.mts.syscore.power.core.grid.GridPowerSink;
import de.mts.syscore.power.core.grid.GridPowerSource;
import de.mts.syscore.power.core.grid.GridSwitchboardNode;
import de.mts.syscore.power.core.grid.GridTopologyCompressor;
import de.mts.syscore.power.core.grid.GridTransformerLink;
import de.mts.syscore.power.core.grid.MultiVoltageGridSolver;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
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
import java.util.EnumMap;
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
 * live loaded switchboards, transformers, FE converters, bushings, generators,
 * energy storages, renewables, external {@link IPowerConsumer}/{@link IPowerSource}
 * endpoints, and Core {@code syscore:cable_tray} / {@code syscore:power_cable_230v}
 * conduits compressed in O(V+E) via {@link GridTopologyCompressor}.
 */
public final class PowerGridNetworkBridge {

    private static final Identifier CABLE_TRAY_ID = Identifier.fromNamespaceAndPath("syscore", "cable_tray");
    private static final Identifier POWER_CABLE_230V_ID = LegacyCoreTrayNbtReader.POWER_CABLE_230V_ID;
    private static final PowerCableSpec DEFAULT_230V_SPEC = LegacyCoreTrayNbtReader.DEFAULT_230V_SPEC;
    private static final int MAX_TRAYS_PER_SEARCH = 8_192;
    private static final int MAX_CONDUITS_PER_SEARCH = 8_192;

    private record LaneKey(BlockPos pos, int slot) {
    }

    private record OvervoltageContact(
            BlockPos consumerPos,
            @Nullable Direction side,
            NodePos junctionNode,
            VoltageTier appliedTier
    ) {
    }

    private record CachedTopology(
            long topologyVersion,
            int endpointSignature,
            List<GridCableSegment> cables,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks,
            List<OvervoltageContact> overvoltageContacts
    ) {
    }

    private static final class PendingConsumerSlice {
        final IPowerConsumer consumer;
        long demandedWatts;
        double deliveredWatts;
        double busVolts;
        boolean n1Redundant;

        PendingConsumerSlice(IPowerConsumer consumer, long demandedWatts) {
            this.consumer = consumer;
            this.demandedWatts = Math.max(0L, demandedWatts);
        }

        void record(double demanded, double delivered, double volts, boolean energized, boolean n1) {
            this.demandedWatts = Math.max(0L, Math.round(demanded));
            this.deliveredWatts = Math.max(0.0, delivered);
            this.busVolts = energized ? Math.max(0.0, volts) : 0.0;
            this.n1Redundant = energized && n1;
        }
    }

    private static final class PendingOvervoltageProbe {
        final OvervoltageContact contact;
        double appliedVolts;

        PendingOvervoltageProbe(OvervoltageContact contact) {
            this.contact = contact;
        }
    }

    private static final ConcurrentHashMap<ResourceKey<Level>, CachedTopology> CACHES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceKey<Level>, Set<BlockPos>> DISCOVERED_EXTERNAL_SEEDS =
            new ConcurrentHashMap<>();
    private static final MultiVoltageGridSolver SOLVER = new MultiVoltageGridSolver();
    private static volatile boolean bootstrapped;

    private PowerGridNetworkBridge() {
    }

    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        NeoForge.EVENT_BUS.addListener(PowerGridNetworkBridge::onEntityPlace);
        NeoForge.EVENT_BUS.addListener(PowerGridNetworkBridge::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(PowerGridNetworkBridge::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> clearAll());
    }

    public static void clearAll() {
        CACHES.clear();
        DISCOVERED_EXTERNAL_SEEDS.clear();
    }

    private static void onEntityPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        discoverAround(level, event.getPos());
    }

    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = event.getPos();
        Identifier id = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        if (CABLE_TRAY_ID.equals(id) || POWER_CABLE_230V_ID.equals(id)) {
            DirtyIndex.markDirty(level, pos);
            discoverAround(level, pos);
        } else if (event.getState().hasBlockEntity()) {
            tryDiscoverSeed(level, pos);
        }
    }

    private static void discoverAround(ServerLevel level, BlockPos center) {
        tryDiscoverSeed(level, center);
        for (Direction dir : Direction.values()) {
            tryDiscoverSeed(level, center.relative(dir));
        }
    }

    private static void tryDiscoverSeed(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.hasBlockEntity()) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || isInternalPowerBe(be)) {
            return;
        }
        if (hasExternalPowerCapability(level, pos)) {
            BlockPos imm = pos.immutable();
            Set<BlockPos> seeds = DISCOVERED_EXTERNAL_SEEDS.computeIfAbsent(
                    level.dimension(), d -> ConcurrentHashMap.newKeySet());
            if (seeds.add(imm)) {
                PowerProtectionRuntime.ensureDimension(level.dimension());
                DirtyIndex.markDirty(level, imm);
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
     */
    public static void tickDimension(
            @Nullable ServerLevel level,
            Collection<SwitchboardBlockEntity> bays,
            Collection<TransformerControllerBlockEntity> transformers,
            Collection<FeConverterControllerBlockEntity> converters,
            Collection<TransformerBushingBlockEntity> bushings
    ) {
        tickDimension(level, bays, transformers, converters, bushings,
                List.of(), List.of(), null);
    }

    /**
     * Executes one solve + frequency-dynamics + active FE push pass for a loaded {@link ServerLevel}.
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
     * Executes one solve + renewable + frequency-dynamics + consumer-dispatch + active FE push pass.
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
        ResourceKey<Level> dim = level.dimension();
        Set<BlockPos> registeredExternal = GridEndpointRegistry.registeredPositions(dim);
        Set<BlockPos> discoveredRaw = DISCOVERED_EXTERNAL_SEEDS.get(dim);
        if (bays.isEmpty() && transformers.isEmpty() && converters.isEmpty()
                && bushings.isEmpty() && generators.isEmpty() && storages.isEmpty()
                && solarPanels.isEmpty() && smallWindTurbines.isEmpty() && largeWindTurbines.isEmpty()
                && registeredExternal.isEmpty()
                && (discoveredRaw == null || discoveredRaw.isEmpty())) {
            return;
        }

        // Refresh local clamp coupling on 48V exotic UPS / 230V online UPS before signature check.
        for (var st : storages) {
            if (st != null && !st.isRemoved()) {
                st.refreshLocalClampCoupling();
                st.state().clearLiveWatts();
            }
        }

        Set<BlockPos> discoveredExternal = pruneDiscoveredSeeds(level, discoveredRaw);

        String dimId = dim.identifier().toString();
        long version = GridTopologyService.instance().version(dimId, MediumType.POWER);
        int signature = computeEndpointSignature(
                bays, transformers, converters, bushings, generators, storages,
                solarPanels, smallWindTurbines, largeWindTurbines,
                registeredExternal, discoveredExternal);

        CachedTopology cached = CACHES.get(dim);
        if (cached == null || cached.topologyVersion() != version || cached.endpointSignature() != signature) {
            cached = rebuildTopology(level, version, signature, bays, bushings, generators, storages,
                    solarPanels, smallWindTurbines, registeredExternal, discoveredExternal);
            CACHES.put(dim, cached);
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

        Map<NodePos, CabinetBayState> bayStatesByNode = new HashMap<>();
        for (SwitchboardBlockEntity bay : bays) {
            if (bay == null || bay.isRemoved()) {
                continue;
            }
            NodePos pos = PowerMultiblockManager.toNodePos(bay.getBlockPos());
            bayStatesByNode.put(pos, bay.bay());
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
            if (isMb && (!gen.state().isFormed() || attachPos == null)) {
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
            VoltageTier effectiveBusVoltage = st.state().gridVoltage();
            if (fam.isLocalClampOnly()) {
                SwitchboardBlockEntity coupledSw = level.getBlockEntity(attachPos) instanceof SwitchboardBlockEntity sw
                        ? sw : null;
                effectiveBusVoltage = coupledSw != null ? coupledSw.voltageTier() : VoltageTier.AC_230V;
            }
            NodePos node = PowerMultiblockManager.toNodePos(attachPos);
            String id = "storage_" + st.getBlockPos().asLong();
            if (st.state().canDischarge()) {
                double availDis = st.state().availableDischargeWatts();
                if (availDis > 0.0) {
                    hasActiveStorageOrFeInfeed = true;
                    inverterAndStorageSupplyWatts += availDis;
                }
                builder.addSource(GridPowerSource.ofStorage(id + "_src", node, effectiveBusVoltage, st.state(), v -> {
                    if (bBe != null) {
                        bBe.setLiveVolts(v);
                    }
                }));
            }
            if (st.state().canCharge()) {
                builder.addSink(GridPowerSink.ofStorage(id + "_sink", node, effectiveBusVoltage, st.state(), v -> {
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

        // External downstream consumers (POWER_CONSUMER prioritized over POWER_ENDPOINT).
        Set<BlockPos> externalSinkCandidates = new LinkedHashSet<>(cached.externalSinks());
        externalSinkCandidates.addAll(registeredExternal);
        externalSinkCandidates.addAll(discoveredExternal);
        List<PendingConsumerSlice> pendingConsumers = new ArrayList<>();
        List<IPowerConsumer> deenergizedConsumers = new ArrayList<>();

        for (BlockPos sinkPos : externalSinkCandidates) {
            if (!level.isLoaded(sinkPos)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(sinkPos);
            if (isInternalPowerBe(be)) {
                continue;
            }
            IPowerConsumer consumer = queryExternalConsumer(level, sinkPos);
            if (consumer != null) {
                if (!consumer.isConducting()) {
                    deenergizedConsumers.add(consumer);
                    continue;
                }
                long demand = Math.max(0L, consumer.demandedWatts());
                boolean firm = consumer.isFirmLoad();
                int maxRank = consumer.maxSourcePriorityRank();
                NodePos node = PowerMultiblockManager.toNodePos(sinkPos);
                VoltageTier tier = consumer.voltageTier();
                PendingConsumerSlice pending = new PendingConsumerSlice(consumer, demand);
                pendingConsumers.add(pending);
                String id = "ext_consumer_" + sinkPos.asLong();
                builder.addSink(GridPowerSink.ofConsumer(
                        id, node, tier, demand, firm, maxRank, pending::record));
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

        // Zero-watt overvoltage probe sinks attached to higher-voltage tray lane junctions.
        List<PendingOvervoltageProbe> overvoltageProbes = new ArrayList<>();
        for (int i = 0; i < cached.overvoltageContacts().size(); i++) {
            OvervoltageContact oc = cached.overvoltageContacts().get(i);
            PendingOvervoltageProbe probe = new PendingOvervoltageProbe(oc);
            overvoltageProbes.add(probe);
            builder.addSink(GridPowerSink.ofConsumer(
                    "ov_probe_" + i,
                    oc.junctionNode(),
                    oc.appliedTier(),
                    0L,
                    false,
                    Integer.MAX_VALUE,
                    (dem, del, volts, energized, n1) -> probe.appliedVolts = energized ? volts : 0.0));
        }

        MultiVoltageGridSolver.SolveSummary solveSummary = SOLVER.solve(builder.build());

        // Detect dual ISOCHRONOUS masters per connected component and step frequency/inertia dynamics.
        double solvedHz = hasActiveStorageOrFeInfeed || !genStates.isEmpty() ? 50.0 : 0.0;
        if (frequencyDynamics != null) {
            if (!gensByNode.isEmpty()) {
                List<Set<NodePos>> comps = buildConnectedComponents(
                        cached.cables(),
                        transformers,
                        collectNonConductingNodes(bayStatesByNode),
                        gensByNode.keySet());
                frequencyDynamics.detectAndTripDualIsochronousMasters(comps, gensByNode);
            }
            frequencyDynamics.stepFrequency(
                    genStates,
                    windInertia,
                    solveSummary.energizedFirmDemandWatts(),
                    totalAvailableSyncSupplyWatts + renewableAvailableWatts,
                    inverterAndStorageSupplyWatts,
                    hasActiveStorageOrFeInfeed);
            solvedHz = frequencyDynamics.getGridFrequencyHz();
            for (var gen : generators) {
                if (gen != null && !gen.isRemoved()) {
                    gen.setLiveBusTelemetry(gen.liveBusVolts(), solvedHz);
                }
            }
        }

        // Tick-coherent PowerSupplySlice dispatch after frequency calculation.
        for (IPowerConsumer consumer : deenergizedConsumers) {
            consumer.acceptPowerSupply(PowerSupplySlice.DEENERGIZED);
        }
        for (PendingConsumerSlice pending : pendingConsumers) {
            PowerSupplySlice slice = pending.busVolts > 0.0
                    ? PowerSupplySlice.fromResolved(
                    pending.demandedWatts,
                    pending.deliveredWatts,
                    pending.busVolts,
                    solvedHz,
                    pending.n1Redundant)
                    : PowerSupplySlice.DEENERGIZED;
            pending.consumer.acceptPowerSupply(slice);
        }

        // Dispatch overvoltage fault notifications only when the higher-voltage lane is energized.
        for (PendingOvervoltageProbe probe : overvoltageProbes) {
            if (probe.appliedVolts <= 0.0) {
                continue;
            }
            OvervoltageContact oc = probe.contact;
            if (!level.isLoaded(oc.consumerPos())) {
                continue;
            }
            IPowerConsumer consumer = queryExternalConsumer(level, oc.consumerPos(), oc.side());
            if (consumer != null) {
                consumer.onOvervoltageFault(oc.appliedTier(), probe.appliedVolts);
            }
        }

        // Actively push buffered FE out of every GRID_TO_FE converter port.
        for (FeConverterControllerBlockEntity cv : converters) {
            if (cv != null && !cv.isRemoved() && cv.state().direction() == ConverterDirection.GRID_TO_FE) {
                cv.pushBufferedFeToNeighbors();
            }
        }
    }

    private static Set<BlockPos> pruneDiscoveredSeeds(ServerLevel level, @Nullable Set<BlockPos> rawSeeds) {
        if (rawSeeds == null || rawSeeds.isEmpty()) {
            return Set.of();
        }
        Set<BlockPos> active = new LinkedHashSet<>();
        for (BlockPos pos : List.copyOf(rawSeeds)) {
            if (!level.isLoaded(pos)) {
                rawSeeds.remove(pos);
                continue;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null || isInternalPowerBe(be) || !hasExternalPowerCapability(level, pos)) {
                rawSeeds.remove(pos);
                continue;
            }
            active.add(pos);
        }
        return active;
    }

    static Set<NodePos> collectNonConductingNodes(Map<NodePos, CabinetBayState> bayStatesByNode) {
        if (bayStatesByNode == null || bayStatesByNode.isEmpty()) {
            return Set.of();
        }
        Set<NodePos> blocked = new HashSet<>();
        for (var entry : bayStatesByNode.entrySet()) {
            CabinetBayState bay = entry.getValue();
            if (bay != null && !bay.isConducting()) {
                blocked.add(entry.getKey());
            }
        }
        return blocked;
    }

    private static List<Set<NodePos>> buildConnectedComponents(
            List<GridCableSegment> cables,
            Collection<TransformerControllerBlockEntity> transformers,
            Set<NodePos> nonConductingNodes,
            Collection<NodePos> seedGeneratorNodes
    ) {
        List<NodePos[]> transformerLinks = new ArrayList<>();
        for (TransformerControllerBlockEntity tr : transformers) {
            if (tr != null && !tr.isRemoved() && tr.state().canOperate()
                    && tr.boundPrimaryBushingPos() != null && tr.boundSecondaryBushingPos() != null) {
                transformerLinks.add(new NodePos[]{
                        PowerMultiblockManager.toNodePos(tr.boundPrimaryBushingPos()),
                        PowerMultiblockManager.toNodePos(tr.boundSecondaryBushingPos())
                });
            }
        }
        return buildConnectedComponents(cables, transformerLinks, nonConductingNodes, seedGeneratorNodes);
    }

    static List<Set<NodePos>> buildConnectedComponents(
            List<GridCableSegment> cables,
            List<NodePos[]> activeTransformerLinks,
            Set<NodePos> nonConductingNodes,
            Collection<NodePos> seedGeneratorNodes
    ) {
        Set<NodePos> blocked = nonConductingNodes == null ? Set.of() : nonConductingNodes;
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
        if (seedGeneratorNodes != null) {
            for (NodePos genNode : seedGeneratorNodes) {
                if (genNode != null && !blocked.contains(genNode)) {
                    parent.putIfAbsent(genNode, genNode);
                }
            }
        }
        for (GridCableSegment seg : cables) {
            if (blocked.contains(seg.from()) || blocked.contains(seg.to())) {
                continue;
            }
            NodePos ra = find.apply(seg.from());
            NodePos rb = find.apply(seg.to());
            if (!ra.equals(rb)) {
                parent.put(ra, rb);
            }
        }
        for (NodePos[] link : activeTransformerLinks) {
            if (link == null || link.length < 2 || link[0] == null || link[1] == null) {
                continue;
            }
            if (blocked.contains(link[0]) || blocked.contains(link[1])) {
                continue;
            }
            NodePos ra = find.apply(link[0]);
            NodePos rb = find.apply(link[1]);
            if (!ra.equals(rb)) {
                parent.put(ra, rb);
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
            Collection<de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity> largeWindTurbines,
            Set<BlockPos> registeredExternal,
            Set<BlockPos> discoveredExternal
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
        // Order-independent hash for external endpoint sets.
        long regXor = 0L;
        long regSum = 0L;
        for (BlockPos p : registeredExternal) {
            long l = p.asLong();
            regXor ^= l;
            regSum += l;
        }
        hash = 31 * hash + Long.hashCode(regXor ^ Long.rotateLeft(regSum, 17));
        long discXor = 0L;
        long discSum = 0L;
        for (BlockPos p : discoveredExternal) {
            long l = p.asLong();
            discXor ^= l;
            discSum += l;
        }
        hash = 31 * hash + Long.hashCode(discXor ^ Long.rotateLeft(discSum, 23));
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
            Collection<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity> smallWindTurbines,
            Set<BlockPos> registeredExternal,
            Set<BlockPos> discoveredExternal
    ) {
        Map<BlockPos, IPowerEndpoint> seedEndpoints = new LinkedHashMap<>();
        Set<BlockPos> externalSources = new LinkedHashSet<>();
        Set<BlockPos> externalSinks = new LinkedHashSet<>();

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

        // Seed external registered/discovered endpoints for external-only islands.
        Set<BlockPos> externalSeeds = new LinkedHashSet<>(registeredExternal);
        externalSeeds.addAll(discoveredExternal);
        for (BlockPos extPos : externalSeeds) {
            if (!level.isLoaded(extPos) || seedEndpoints.containsKey(extPos)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(extPos);
            if (isInternalPowerBe(be)) {
                continue;
            }
            IPowerSource src = queryExternalSource(level, extPos);
            if (src != null) {
                BlockPos imm = extPos.immutable();
                externalSources.add(imm);
                seedEndpoints.put(imm, src);
            }
            IPowerConsumer consumer = queryExternalConsumer(level, extPos);
            if (consumer != null) {
                BlockPos imm = extPos.immutable();
                externalSinks.add(imm);
                seedEndpoints.putIfAbsent(imm, consumer);
                continue;
            }
            IPowerEndpoint ep = queryExternalEndpoint(level, extPos);
            if (ep != null) {
                BlockPos imm = extPos.immutable();
                externalSinks.add(imm);
                seedEndpoints.putIfAbsent(imm, ep);
            }
        }

        Map<VoltageTier, GridTopologyCompressor.Builder> compressors = new EnumMap<>(VoltageTier.class);
        Map<BlockPos, @Nullable ICableTrayPowerView> trayCache = new HashMap<>();
        List<OvervoltageContact> overvoltageContacts = new ArrayList<>();
        Set<String> recordedOvervoltage = new HashSet<>();

        // 1. Direct neighbor connections between seed endpoints (switchboard rows, solar clusters, direct ties).
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos pos = entry.getKey();
            IPowerEndpoint ep = entry.getValue();
            BlockState selfState = level.getBlockState(pos);
            for (Direction dir : Direction.values()) {
                if (!ep.canConnect(dir)) {
                    continue;
                }
                BlockPos nbPos = pos.relative(dir);
                if (!level.isLoaded(nbPos)) {
                    continue;
                }
                Direction sideOnNeighbor = dir.getOpposite();
                IPowerEndpoint nbSeed = seedEndpoints.get(nbPos);
                if (nbSeed != null) {
                    if (nbSeed.voltageTier() != ep.voltageTier() || !nbSeed.canConnect(sideOnNeighbor)) {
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
                    // Adjacent solar panels couple horizontally as a lossless cluster.
                    if (ep instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity
                            && nbSeed instanceof de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity
                            && dir.getAxis().isVertical()) {
                        continue;
                    }
                    long cap = Math.max(1L, Math.min(ep.maxRatedWatts(), nbSeed.maxRatedWatts()));
                    compressors.computeIfAbsent(ep.voltageTier(), GridTopologyCompressor::builder)
                            .addDirectTerminalEdge(
                                    PowerMultiblockManager.toNodePos(pos),
                                    PowerMultiblockManager.toNodePos(nbPos),
                                    cap, 0.0, 0);
                    continue;
                }
                // Check external Core POWER_SOURCE / POWER_CONSUMER / POWER_ENDPOINT directly adjacent.
                BlockEntity nbBe = level.getBlockEntity(nbPos);
                if (!isInternalPowerBe(nbBe)) {
                    IPowerSource extSrc = queryExternalSource(level, nbPos, sideOnNeighbor);
                    if (extSrc != null && extSrc.voltageTier() == ep.voltageTier() && extSrc.canConnect(sideOnNeighbor)) {
                        BlockPos imm = nbPos.immutable();
                        externalSources.add(imm);
                        compressors.computeIfAbsent(ep.voltageTier(), GridTopologyCompressor::builder)
                                .addDirectTerminalEdge(
                                        PowerMultiblockManager.toNodePos(pos),
                                        PowerMultiblockManager.toNodePos(imm),
                                        Math.max(1L, Math.min(ep.maxRatedWatts(), extSrc.maxRatedWatts())),
                                        0.0, 0);
                        continue;
                    }
                    IPowerConsumer extConsumer = queryExternalConsumer(level, nbPos, sideOnNeighbor);
                    if (extConsumer != null && extConsumer.voltageTier() == ep.voltageTier() && extConsumer.canConnect(sideOnNeighbor)) {
                        BlockPos imm = nbPos.immutable();
                        externalSinks.add(imm);
                        compressors.computeIfAbsent(ep.voltageTier(), GridTopologyCompressor::builder)
                                .addDirectTerminalEdge(
                                        PowerMultiblockManager.toNodePos(pos),
                                        PowerMultiblockManager.toNodePos(imm),
                                        Math.max(1L, Math.min(ep.maxRatedWatts(), extConsumer.maxRatedWatts())),
                                        0.0, 0);
                        continue;
                    }
                    IPowerEndpoint extEp = queryExternalEndpoint(level, nbPos, sideOnNeighbor);
                    if (extEp != null && extEp.voltageTier() == ep.voltageTier() && extEp.canConnect(sideOnNeighbor)) {
                        BlockPos imm = nbPos.immutable();
                        externalSinks.add(imm);
                        compressors.computeIfAbsent(ep.voltageTier(), GridTopologyCompressor::builder)
                                .addDirectTerminalEdge(
                                        PowerMultiblockManager.toNodePos(pos),
                                        PowerMultiblockManager.toNodePos(imm),
                                        Math.max(1L, Math.min(ep.maxRatedWatts(), extEp.maxRatedWatts())),
                                        0.0, 0);
                    }
                }
            }
        }

        // 2. Lane-accurate syscore:cable_tray traversal into per-tier O(V+E) compressors.
        Set<LaneKey> visitedLanes = new HashSet<>();
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos epPos = entry.getKey();
            IPowerEndpoint ep = entry.getValue();
            for (Direction dir : Direction.values()) {
                if (!ep.canConnect(dir)) {
                    continue;
                }
                BlockPos trayPos = epPos.relative(dir);
                if (!level.isLoaded(trayPos) || !isBlockId(level.getBlockState(trayPos), CABLE_TRAY_ID)) {
                    continue;
                }
                ICableTrayPowerView view = readTrayView(level, trayPos, trayCache);
                if (view == null) {
                    continue;
                }
                Direction backToEp = dir.getOpposite();
                int discMask = view.disconnectedSidesMask();
                for (ICableTrayPowerView.LaneView lane : view.powerLanes()) {
                    int slot = lane.slot();
                    if (lane.spec().voltageTier() != ep.voltageTier()) {
                        continue;
                    }
                    if (!lane.isExternalExit(backToEp, discMask) && !lane.canDockOpenEnd(backToEp, discMask)) {
                        continue;
                    }
                    LaneKey start = new LaneKey(trayPos.immutable(), slot);
                    if (!visitedLanes.add(start)) {
                        continue;
                    }
                    GridTopologyCompressor.Builder comp =
                            compressors.computeIfAbsent(lane.spec().voltageTier(), GridTopologyCompressor::builder);
                    traceTrayLaneComponent(
                            level, start, lane.spec().voltageTier(), seedEndpoints, trayCache,
                            visitedLanes, comp, externalSources, externalSinks,
                            overvoltageContacts, recordedOvervoltage);
                }
            }
        }

        // 3. Standalone syscore:power_cable_230v conduit traversal into 230 V O(V+E) compressor.
        PowerCableSpec cable230 = CableTrayRegistry.getPowerCable(POWER_CABLE_230V_ID).orElse(DEFAULT_230V_SPEC);
        Set<BlockPos> visitedConduits = new HashSet<>();
        for (var entry : seedEndpoints.entrySet()) {
            BlockPos epPos = entry.getKey();
            IPowerEndpoint ep = entry.getValue();
            if (ep.voltageTier() != VoltageTier.AC_230V) {
                continue;
            }
            for (Direction dir : Direction.values()) {
                if (!ep.canConnect(dir)) {
                    continue;
                }
                BlockPos start = epPos.relative(dir);
                if (!level.isLoaded(start) || !isBlockId(level.getBlockState(start), POWER_CABLE_230V_ID)) {
                    continue;
                }
                BlockPos immStart = start.immutable();
                if (!visitedConduits.add(immStart)) {
                    continue;
                }
                GridTopologyCompressor.Builder comp =
                        compressors.computeIfAbsent(VoltageTier.AC_230V, GridTopologyCompressor::builder);
                traceStandaloneConduitComponent(
                        level, immStart, cable230, seedEndpoints,
                        visitedConduits, comp, externalSources, externalSinks);
            }
        }

        List<GridCableSegment> compressedSegments = new ArrayList<>();
        for (GridTopologyCompressor.Builder comp : compressors.values()) {
            compressedSegments.addAll(comp.compress());
        }

        return new CachedTopology(
                version,
                signature,
                List.copyOf(compressedSegments),
                Set.copyOf(externalSources),
                Set.copyOf(externalSinks),
                List.copyOf(overvoltageContacts));
    }

    private static @Nullable ICableTrayPowerView.LaneView findLane(
            @Nullable ICableTrayPowerView view, int slot) {
        if (view == null) {
            return null;
        }
        for (ICableTrayPowerView.LaneView lv : view.powerLanes()) {
            if (lv.slot() == slot) {
                return lv;
            }
        }
        return null;
    }

    private static void traceTrayLaneComponent(
            ServerLevel level,
            LaneKey start,
            VoltageTier tier,
            Map<BlockPos, IPowerEndpoint> seedEndpoints,
            Map<BlockPos, @Nullable ICableTrayPowerView> trayCache,
            Set<LaneKey> visitedGlobal,
            GridTopologyCompressor.Builder compressor,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks,
            List<OvervoltageContact> overvoltageContacts,
            Set<String> recordedOvervoltage
    ) {
        ArrayDeque<LaneKey> queue = new ArrayDeque<>();
        Set<LaneKey> localVisited = new HashSet<>();
        queue.add(start);
        localVisited.add(start);

        while (!queue.isEmpty() && localVisited.size() < MAX_TRAYS_PER_SEARCH) {
            LaneKey cur = queue.poll();
            ICableTrayPowerView curView = readTrayView(level, cur.pos(), trayCache);
            ICableTrayPowerView.LaneView lane = findLane(curView, cur.slot());
            if (curView == null || lane == null || lane.spec().voltageTier() != tier) {
                continue;
            }
            int curDiscMask = curView.disconnectedSidesMask();
            NodePos curJunction = GridTopologyCompressor.virtualJunctionPos(
                    cur.pos().getX(), cur.pos().getY(), cur.pos().getZ(), cur.slot());

            for (Direction dir : Direction.values()) {
                if (!lane.isSideOpen(dir, curDiscMask)) {
                    continue;
                }
                BlockPos nbPos = cur.pos().relative(dir);
                if (!level.isLoaded(nbPos)) {
                    continue;
                }
                if (isBlockId(level.getBlockState(nbPos), CABLE_TRAY_ID)) {
                    int nbSlot = lane.neighborSlot(dir);
                    if (lane.isConnectedOn(dir) && nbSlot >= 0 && nbSlot < 8) {
                        ICableTrayPowerView nbView = readTrayView(level, nbPos, trayCache);
                        ICableTrayPowerView.LaneView nbLane = findLane(nbView, nbSlot);
                        if (nbView != null && nbLane != null
                                && nbLane.isSideOpen(dir.getOpposite(), nbView.disconnectedSidesMask())
                                && nbLane.spec().voltageTier() == tier) {
                            BlockPos immNb = nbPos.immutable();
                            LaneKey next = new LaneKey(immNb, nbSlot);
                            NodePos nbJunction = GridTopologyCompressor.virtualJunctionPos(
                                    immNb.getX(), immNb.getY(), immNb.getZ(), nbSlot);
                            compressor.addSpliceConduitEdge(
                                    curJunction,
                                    nbJunction,
                                    lane.spec().maxWatts(),
                                    lane.spec().lossPerBlock(),
                                    nbLane.spec().maxWatts(),
                                    nbLane.spec().lossPerBlock());
                            if (localVisited.add(next)) {
                                visitedGlobal.add(next);
                                queue.add(next);
                            }
                        }
                    }
                    continue;
                }
                if (!lane.isExternalExit(dir, curDiscMask) && !lane.canDockOpenEnd(dir, curDiscMask)) {
                    continue;
                }
                BlockPos immNb = nbPos.immutable();
                NodePos nbNode = PowerMultiblockManager.toNodePos(immNb);
                IPowerEndpoint seed = seedEndpoints.get(immNb);
                if (seed != null && seed.voltageTier() == tier && seed.canConnect(dir.getOpposite())) {
                    compressor.addDockingEdge(
                            nbNode, curJunction, lane.spec().maxWatts(), lane.spec().lossPerBlock(), 0.5);
                    continue;
                }
                BlockEntity nbBe = level.getBlockEntity(immNb);
                if (isInternalPowerBe(nbBe)) {
                    continue;
                }
                Direction attachSide = dir.getOpposite();
                IPowerSource extSrc = queryExternalSource(level, immNb, attachSide);
                if (extSrc != null && extSrc.voltageTier() == tier && extSrc.canConnect(attachSide)) {
                    externalSources.add(immNb);
                    compressor.addDockingEdge(
                            nbNode, curJunction, lane.spec().maxWatts(), lane.spec().lossPerBlock(), 0.5);
                    continue;
                }
                IPowerConsumer extConsumer = queryExternalConsumer(level, immNb, attachSide);
                if (extConsumer != null && extConsumer.canConnect(attachSide)) {
                    if (extConsumer.voltageTier() == tier) {
                        externalSinks.add(immNb);
                        compressor.addDockingEdge(
                                nbNode, curJunction, lane.spec().maxWatts(), lane.spec().lossPerBlock(), 0.5);
                    } else if (extConsumer.voltageTier().nominalVolts() < tier.nominalVolts()) {
                        // Keep this live stub unpruned so the 0 W probe detects overvoltage when energized.
                        compressor.addTerminal(curJunction);
                        String ovKey = immNb.asLong() + "|" + tier.name() + "|" + curJunction.y();
                        if (recordedOvervoltage.add(ovKey)) {
                            overvoltageContacts.add(new OvervoltageContact(
                                    immNb, attachSide, curJunction, tier));
                        }
                    }
                    continue;
                }
                IPowerEndpoint extEp = queryExternalEndpoint(level, immNb, attachSide);
                if (extEp != null && extEp.voltageTier() == tier && extEp.canConnect(attachSide)) {
                    externalSinks.add(immNb);
                    compressor.addDockingEdge(
                            nbNode, curJunction, lane.spec().maxWatts(), lane.spec().lossPerBlock(), 0.5);
                }
            }
        }
    }

    @FunctionalInterface
    interface ExternalConduitDockProbe {
        boolean tryDockExternal(BlockPos neighborPos, Direction attachSideOnNeighbor,
                                NodePos curConduitNode, GridTopologyCompressor.Builder compressor);
    }

    static void traceStandaloneConduitGraph(
            BlockPos start,
            PowerCableSpec spec,
            java.util.function.Predicate<BlockPos> isLoaded,
            java.util.function.Predicate<BlockPos> isStandalone230vConduit,
            Map<BlockPos, IPowerEndpoint> seedEndpoints,
            java.util.function.Predicate<BlockPos> isInternalPowerPos,
            @Nullable ExternalConduitDockProbe externalProbe,
            Set<BlockPos> visitedGlobal,
            GridTopologyCompressor.Builder compressor
    ) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> localVisited = new HashSet<>();
        queue.add(start);
        localVisited.add(start);

        while (!queue.isEmpty() && localVisited.size() < MAX_CONDUITS_PER_SEARCH) {
            BlockPos cur = queue.poll();
            NodePos curNode = PowerMultiblockManager.toNodePos(cur);
            for (Direction dir : Direction.values()) {
                BlockPos nbPos = cur.relative(dir);
                if (!isLoaded.test(nbPos)) {
                    continue;
                }
                BlockPos immNb = nbPos.immutable();
                NodePos nbNode = PowerMultiblockManager.toNodePos(immNb);
                if (isStandalone230vConduit.test(immNb)) {
                    compressor.addConduitEdge(curNode, nbNode, spec.maxWatts(), spec.lossPerBlock(), 1.0);
                    if (localVisited.add(immNb)) {
                        visitedGlobal.add(immNb);
                        queue.add(immNb);
                    }
                    continue;
                }
                Direction attachSide = dir.getOpposite();
                IPowerEndpoint seed = seedEndpoints.get(immNb);
                if (seed != null) {
                    if (seed.voltageTier() == VoltageTier.AC_230V && seed.canConnect(attachSide)) {
                        compressor.addDockingEdge(nbNode, curNode, spec.maxWatts(), spec.lossPerBlock(), 0.5);
                    }
                    continue;
                }
                if (isInternalPowerPos.test(immNb)) {
                    continue;
                }
                if (externalProbe != null) {
                    externalProbe.tryDockExternal(immNb, attachSide, curNode, compressor);
                }
            }
        }
    }

    private static void traceStandaloneConduitComponent(
            ServerLevel level,
            BlockPos start,
            PowerCableSpec spec,
            Map<BlockPos, IPowerEndpoint> seedEndpoints,
            Set<BlockPos> visitedGlobal,
            GridTopologyCompressor.Builder compressor,
            Set<BlockPos> externalSources,
            Set<BlockPos> externalSinks
    ) {
        traceStandaloneConduitGraph(
                start,
                spec,
                level::isLoaded,
                pos -> isBlockId(level.getBlockState(pos), POWER_CABLE_230V_ID),
                seedEndpoints,
                pos -> isInternalPowerBe(level.getBlockEntity(pos)),
                (immNb, attachSide, curNode, comp) -> {
                    NodePos nbNode = PowerMultiblockManager.toNodePos(immNb);
                    IPowerSource extSrc = queryExternalSource(level, immNb, attachSide);
                    if (extSrc != null && extSrc.voltageTier() == VoltageTier.AC_230V && extSrc.canConnect(attachSide)) {
                        externalSources.add(immNb);
                        comp.addDockingEdge(nbNode, curNode, spec.maxWatts(), spec.lossPerBlock(), 0.5);
                        return true;
                    }
                    IPowerConsumer extConsumer = queryExternalConsumer(level, immNb, attachSide);
                    if (extConsumer != null && extConsumer.voltageTier() == VoltageTier.AC_230V && extConsumer.canConnect(attachSide)) {
                        externalSinks.add(immNb);
                        comp.addDockingEdge(nbNode, curNode, spec.maxWatts(), spec.lossPerBlock(), 0.5);
                        return true;
                    }
                    IPowerEndpoint extEp = queryExternalEndpoint(level, immNb, attachSide);
                    if (extEp != null && extEp.voltageTier() == VoltageTier.AC_230V && extEp.canConnect(attachSide)) {
                        externalSinks.add(immNb);
                        comp.addDockingEdge(nbNode, curNode, spec.maxWatts(), spec.lossPerBlock(), 0.5);
                        return true;
                    }
                    return false;
                },
                visitedGlobal,
                compressor);
    }

    private static @Nullable ICableTrayPowerView readTrayView(
            ServerLevel level, BlockPos trayPos, Map<BlockPos, @Nullable ICableTrayPowerView> cache) {
        if (cache.containsKey(trayPos)) {
            return cache.get(trayPos);
        }
        ICableTrayPowerView view = level.getCapability(SysCorePowerCapabilities.CABLE_TRAY_VIEW, trayPos, null);
        if (view == null) {
            view = LegacyCoreTrayNbtReader.read(level, trayPos);
        }
        cache.put(trayPos.immutable(), view);
        return view;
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

    private static boolean hasExternalPowerCapability(ServerLevel level, BlockPos pos) {
        return queryExternalSource(level, pos) != null
                || queryExternalConsumer(level, pos) != null
                || queryExternalEndpoint(level, pos) != null;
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

    private static @Nullable IPowerSource queryExternalSource(ServerLevel level, BlockPos pos, Direction side) {
        IPowerSource src = level.getCapability(SysCoreCapabilities.POWER_SOURCE, pos, side);
        return src != null ? src : queryExternalSource(level, pos);
    }

    private static @Nullable IPowerConsumer queryExternalConsumer(ServerLevel level, BlockPos pos) {
        IPowerConsumer consumer = level.getCapability(SysCorePowerCapabilities.POWER_CONSUMER, pos, null);
        if (consumer != null) {
            return consumer;
        }
        for (Direction d : Direction.values()) {
            consumer = level.getCapability(SysCorePowerCapabilities.POWER_CONSUMER, pos, d);
            if (consumer != null) {
                return consumer;
            }
        }
        return null;
    }

    private static @Nullable IPowerConsumer queryExternalConsumer(ServerLevel level, BlockPos pos, @Nullable Direction side) {
        if (side != null) {
            IPowerConsumer consumer = level.getCapability(SysCorePowerCapabilities.POWER_CONSUMER, pos, side);
            if (consumer != null) {
                return consumer;
            }
        }
        return queryExternalConsumer(level, pos);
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

    private static @Nullable IPowerEndpoint queryExternalEndpoint(ServerLevel level, BlockPos pos, Direction side) {
        IPowerEndpoint ep = level.getCapability(SysCoreCapabilities.POWER_ENDPOINT, pos, side);
        return ep != null ? ep : queryExternalEndpoint(level, pos);
    }
}
