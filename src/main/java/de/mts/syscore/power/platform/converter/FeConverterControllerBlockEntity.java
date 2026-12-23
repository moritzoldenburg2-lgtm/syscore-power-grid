package de.mts.syscore.power.platform.converter;

import com.mojang.serialization.Codec;
import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.MultiblockValidationResult;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.ILotoLockable;
import de.mts.syscore.api.power.ITelemetryProvider;
import de.mts.syscore.api.power.TelemetrySnapshot;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.api.tool.IToolInteractable;
import de.mts.syscore.api.tool.ToolAction;
import de.mts.syscore.api.tool.ToolContext;
import de.mts.syscore.power.api.scada.IScadaNode;
import de.mts.syscore.power.api.scada.ScadaCommand;
import de.mts.syscore.power.api.scada.ScadaCommandResult;
import de.mts.syscore.power.api.scada.ScadaDeviceKind;
import de.mts.syscore.power.api.scada.ScadaNodeSnapshot;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.converter.FeConverterSpec;
import de.mts.syscore.power.core.converter.FeConverterState;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.network.FeConverterSyncPayload;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.registry.PowerFluids;
import de.mts.syscore.power.registry.PowerGridToolActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Block entity of a bidirectional multiblock FE converter controller (PT1..PT8).
 */
public class FeConverterControllerBlockEntity extends BlockEntity
        implements ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode,
        PowerMultiblockManager.IMultiblockController {

    private final FeConverterState state;
    private final IMultiblockBlueprint blueprint;
    @Nullable
    private BlockPos boundGridBushing;
    @Nullable
    private BlockPos boundFePort;
    private double liveGridVolts;

    private final SnapshotJournal<Long> energyJournal = new SnapshotJournal<>() {
        @Override
        protected Long createSnapshot() {
            return state.feBuffer();
        }

        @Override
        protected void revertToSnapshot(Long snapshot) {
            state.setFeBuffer(snapshot);
        }

        @Override
        protected void onRootCommit(Long originalState) {
            if (originalState == null || originalState != state.feBuffer()) {
                markDirtyAndSync();
            }
        }
    };

    private final EnergyHandler energyHandler = new EnergyHandler() {
        @Override
        public long getAmountAsLong() {
            return state.feBuffer();
        }

        @Override
        public long getCapacityAsLong() {
            return state.feCapacity();
        }

        @Override
        public int insert(int maxInsert, TransactionContext transaction) {
            if (!state.canOperate() || state.direction() != ConverterDirection.FE_TO_GRID || maxInsert <= 0) {
                return 0;
            }
            long headroom = state.feCapacity() - state.feBuffer();
            int accepted = (int) Math.min(maxInsert, Math.min(headroom, Integer.MAX_VALUE));
            if (accepted <= 0) {
                return 0;
            }
            energyJournal.updateSnapshots(transaction);
            state.insertFe(accepted);
            return accepted;
        }

        @Override
        public int extract(int maxExtract, TransactionContext transaction) {
            if (!state.canOperate() || state.direction() != ConverterDirection.GRID_TO_FE || maxExtract <= 0) {
                return 0;
            }
            int extracted = (int) Math.min(maxExtract, Math.min(state.feBuffer(), Integer.MAX_VALUE));
            if (extracted <= 0) {
                return 0;
            }
            energyJournal.updateSnapshots(transaction);
            state.extractFe(extracted);
            return extracted;
        }
    };

    private final SnapshotJournal<Integer> sf6Journal = new SnapshotJournal<>() {
        @Override
        protected Integer createSnapshot() {
            return state.sf6AmountMb();
        }

        @Override
        protected void revertToSnapshot(Integer snapshot) {
            state.setSf6AmountMb(snapshot);
        }

        @Override
        protected void onRootCommit(Integer originalState) {
            if (originalState == null || originalState != state.sf6AmountMb()) {
                markDirtyAndSync();
            }
        }
    };

    private final ResourceHandler<FluidResource> sf6Handler = new ResourceHandler<>() {
        @Override
        public int size() {
            return 1;
        }

        @Override
        public FluidResource getResource(int index) {
            if (index != 0 || state.sf6AmountMb() <= 0) {
                return FluidResource.EMPTY;
            }
            Fluid f = sf6Fluid();
            return f == null ? FluidResource.EMPTY : FluidResource.of(f);
        }

        @Override
        public long getAmountAsLong(int index) {
            return index == 0 ? state.sf6AmountMb() : 0L;
        }

        @Override
        public long getCapacityAsLong(int index, FluidResource resource) {
            return index == 0 ? state.spec().sf6CapacityMb() : 0L;
        }

        @Override
        public boolean isValid(int index, FluidResource resource) {
            if (index != 0 || resource == null || resource.isEmpty() || !state.spec().requiresSf6()) {
                return false;
            }
            Fluid f = sf6Fluid();
            return f != null && resource.getFluid() == f;
        }

        @Override
        public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (!isValid(index, resource) || amount <= 0) {
                return 0;
            }
            int accepted = Math.min(amount, state.spec().sf6CapacityMb() - state.sf6AmountMb());
            if (accepted <= 0) {
                return 0;
            }
            sf6Journal.updateSnapshots(transaction);
            state.fillSf6(accepted);
            return accepted;
        }

        @Override
        public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (index != 0 || amount <= 0 || !state.spec().requiresSf6() || state.sf6AmountMb() <= 0) {
                return 0;
            }
            Fluid f = sf6Fluid();
            if (f == null || resource == null || resource.getFluid() != f) {
                return 0;
            }
            int drained = Math.min(amount, state.sf6AmountMb());
            if (drained <= 0) {
                return 0;
            }
            sf6Journal.updateSnapshots(transaction);
            state.drainSf6(drained);
            return drained;
        }
    };

    public FeConverterControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, tierOf(blockState));
    }

    public FeConverterControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState, IPowerTier tier) {
        super(type, pos, blockState);
        this.state = new FeConverterState(tier);
        this.blueprint = PowerMultiblockBlueprints.converter(tier.tierLevel());
    }

    private static IPowerTier tierOf(BlockState blockState) {
        if (blockState.getBlock() instanceof FeConverterControllerBlock block) {
            return block.tier();
        }
        return PowerTiers.PT1;
    }

    public FeConverterState state() {
        return state;
    }

    public IMultiblockBlueprint blueprint() {
        return blueprint;
    }

    public @Nullable BlockPos boundGridBushingPos() {
        return boundGridBushing;
    }

    public @Nullable BlockPos boundFePortPos() {
        return boundFePort;
    }

    public double liveGridVolts() {
        return liveGridVolts;
    }

    public void setLiveGridVolts(double volts) {
        this.liveGridVolts = Math.max(0.0, volts);
    }

    /** True only when this converter is formed, unlocked, HV-rated, and actively energized or supplying. */
    public boolean isEnergized() {
        if (!state.isFormed() || state.isLotoLocked()) {
            return false;
        }
        boolean hv = (state.gridVoltage() != null && state.gridVoltage().nominalVolts() >= 20_000)
                || (state.gridVoltage() == null && state.tier().defaultVoltage().nominalVolts() >= 20_000);
        if (!hv) {
            return false;
        }
        if (liveGridVolts >= 20_000.0 || state.lastWatts() > 0.0) {
            return true;
        }
        return state.canOperate()
                && state.direction() == ConverterDirection.FE_TO_GRID
                && state.feBuffer() > 0L;
    }

    /** Pushes buffered FE in GRID_TO_FE mode out through the bound port into adjacent receivers. */
    public void pushBufferedFeToNeighbors() {
        if (level == null || level.isClientSide() || boundFePort == null || !level.isLoaded(boundFePort)) {
            return;
        }
        if (!state.canOperate() || state.direction() != ConverterDirection.GRID_TO_FE || state.feBuffer() <= 0L) {
            return;
        }
        BlockState portState = level.getBlockState(boundFePort);
        Direction portFacing = portState.hasProperty(FeConverterPortBlock.FACING)
                ? portState.getValue(FeConverterPortBlock.FACING)
                : Direction.NORTH;

        Direction[] order = new Direction[Direction.values().length];
        order[0] = portFacing;
        int idx = 1;
        for (Direction d : Direction.values()) {
            if (d != portFacing) {
                order[idx++] = d;
            }
        }

        long rateCapFe = Math.max(1L, Math.round(
                Math.min((double) state.tier().nominalWatts(), (double) state.maxWattsLimit())
                        / FeConverterSpec.WATTS_PER_FE_PER_TICK * 2.0));

        for (Direction dir : order) {
            if (state.feBuffer() <= 0L) {
                break;
            }
            BlockPos nbPos = boundFePort.relative(dir);
            if (nbPos.equals(worldPosition) || !level.isLoaded(nbPos)) {
                continue;
            }
            if (level.getBlockEntity(nbPos) instanceof FeConverterPortBlockEntity otherPort
                    && worldPosition.equals(otherPort.boundControllerPos())) {
                continue;
            }
            EnergyHandler receiver = level.getCapability(Capabilities.Energy.BLOCK, nbPos, dir.getOpposite());
            if (receiver == null) {
                continue;
            }
            int toPush = (int) Math.min(state.feBuffer(), Math.min(rateCapFe, Integer.MAX_VALUE));
            if (toPush <= 0) {
                break;
            }
            try (Transaction tx = Transaction.openRoot()) {
                int accepted = receiver.insert(toPush, tx);
                if (accepted > 0) {
                    state.extractFe(accepted);
                    tx.commit();
                    setChanged();
                }
            }
        }
    }

    public EnergyHandler energyHandler() {
        return energyHandler;
    }

    public @Nullable ResourceHandler<FluidResource> fluidHandler(@Nullable Direction side) {
        return state.spec().requiresSf6() ? sf6Handler : null;
    }

    private static @Nullable Fluid sf6Fluid() {
        PowerFluids.Entry entry = PowerFluids.entries().get("sf6_gas");
        return entry == null ? null : entry.source().get();
    }

    // ---- IMultiblockController ----

    @Override
    public BlockPos controllerPos() {
        return worldPosition;
    }

    @Override
    public MultiblockPattern pattern() {
        return blueprint.pattern();
    }

    @Override
    public DirectionAxis facingAxis() {
        BlockState bs = getBlockState();
        Direction facing = bs.hasProperty(FeConverterControllerBlock.FACING)
                ? bs.getValue(FeConverterControllerBlock.FACING) : Direction.NORTH;
        return PowerMultiblockManager.toDirectionAxis(facing);
    }

    @Override
    public void revalidateStructure() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirectionAxis facing = facingAxis();
        NodePos origin = PowerMultiblockManager.toNodePos(worldPosition);
        java.util.function.Function<NodePos, String> lookup = node -> {
            BlockPos bp = PowerMultiblockManager.toBlockPos(node);
            return BuiltInRegistries.BLOCK.getKey(level.getBlockState(bp).getBlock()).toString();
        };

        MultiblockValidationResult result = blueprint.validator().validate(blueprint.pattern(), origin, facing, lookup);
        int heatsinks = PowerMultiblockBlueprints.countMatchingBlocks(
                blueprint.pattern(), origin, facing, PowerMultiblockBlueprints.CONVERTER_HEATSINK, lookup);
        state.setHeatsinkCount(heatsinks);

        BlockPos bushingPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.converterGridBushingOffset(), facing)));
        BlockPos portPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.converterFePortOffset(), facing)));

        VoltageTier gridVolt = PowerMultiblockBlueprints.bushingVoltageOf(lookup.apply(PowerMultiblockManager.toNodePos(bushingPos)));
        state.setGridVoltage(gridVolt);

        boolean valid = result.valid() && gridVolt != null;
        state.setFormed(valid);

        unbindStaleParts(valid ? bushingPos : null, valid ? portPos : null);
        if (valid) {
            if (level.getBlockEntity(bushingPos) instanceof TransformerBushingBlockEntity bushing) {
                bushing.bindController(worldPosition, TransformerBushingBlockEntity.BushingRole.CONVERTER_GRID);
            }
            if (level.getBlockEntity(portPos) instanceof FeConverterPortBlockEntity port) {
                port.bindController(worldPosition);
            }
            boundGridBushing = bushingPos;
            boundFePort = portPos;
        }
        markDirtyAndSync();
    }

    private void unbindStaleParts(@Nullable BlockPos keepBushing, @Nullable BlockPos keepPort) {
        if (boundGridBushing != null && !boundGridBushing.equals(keepBushing)) {
            if (level != null && level.getBlockEntity(boundGridBushing) instanceof TransformerBushingBlockEntity b) {
                b.unbindController(worldPosition);
            }
            boundGridBushing = null;
        }
        if (boundFePort != null && !boundFePort.equals(keepPort)) {
            if (level != null && level.getBlockEntity(boundFePort) instanceof FeConverterPortBlockEntity p) {
                p.unbindController(worldPosition);
            }
            boundFePort = null;
        }
    }

    // ---- ILotoLockable ----

    @Override
    public boolean isLotoLocked() {
        return state.isLotoLocked();
    }

    @Override
    public boolean setLotoLocked(boolean locked, @Nullable UUID actorId) {
        boolean ok = state.setLotoLocked(locked, actorId);
        if (ok) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playLotoLatch(level, worldPosition, locked);
            markDirtyAndSync();
        }
        return ok;
    }

    // ---- ITelemetryProvider ----

    @Override
    public TelemetrySnapshot telemetry() {
        LockoutReason reason = state.lockoutReason();
        double volts = state.gridVoltage() != null ? state.gridVoltage().nominalVolts() : 0.0;
        double amps = volts > 0.0 ? state.lastWatts() / volts : 0.0;
        double loadPct = state.maxWattsLimit() <= 0L ? 0.0
                : Math.min(100.0, state.lastWatts() / state.maxWattsLimit() * 100.0);
        double fallbackHz = SwitchboardBlockEntity.currentGridFrequencyHz(50.0);
        double hz = level != null ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), fallbackHz) : fallbackHz;
        return new TelemetrySnapshot(
                volts,
                amps,
                state.lastWatts(),
                state.maxWattsLimit(),
                hz,
                loadPct,
                false,
                reason == null ? LockoutReason.NONE : reason);
    }

    // ---- IToolInteractable ----

    @Override
    public boolean supports(ToolAction action) {
        return action == ToolAction.CONFIGURE
                || action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.DIAGNOSTIC_MEASURE
                || action == PowerGridToolActions.CLAMP_MEASURE
                || action == PowerGridToolActions.INSULATION_TEST;
    }

    @Override
    public int priority(ToolAction action) {
        return action == ToolAction.CONFIGURE ? 10 : 0;
    }

    @Override
    public InteractionResult onToolAction(ToolContext context) {
        ToolAction action = context.action();
        if (action == ToolAction.DIAGNOSTIC_MEASURE
                || action == PowerGridToolActions.CLAMP_MEASURE
                || action == PowerGridToolActions.INSULATION_TEST) {
            if (context.level() != null && context.level().isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (context.player() != null) {
                LockoutReason reason = state.lockoutReason();
                String status = state.isLotoLocked() ? "LOTO"
                        : (!state.isFormed() ? "UNFORMED"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path() : "OK"));
                String msgText = String.format(Locale.ROOT,
                        "[%s] %s | %.0f W (%d FE/t) | %d/%d FE | %.1f C | %s",
                        state.tier().code(), state.direction().name(),
                        state.lastWatts(), state.lastFePerTick(),
                        state.feBuffer(), state.feCapacity(), state.tempC(), status);
                Component msg = Component.literal(msgText);
                if (context.player() instanceof ServerPlayer serverPlayer) {
                    serverPlayer.sendOverlayMessage(msg);
                } else {
                    context.player().sendSystemMessage(msg);
                }
            }
            return InteractionResult.SUCCESS_SERVER;
        }
        if (action == ToolAction.LOTO_TOGGLE) {
            setLotoLocked(!state.isLotoLocked(), context.player() != null ? context.player().getUUID() : null);
            return InteractionResult.SUCCESS_SERVER;
        }
        if (action == ToolAction.CONFIGURE) {
            if (context.level() != null && !context.level().isClientSide()) {
                revalidateStructure();
            }
            return InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    // ---- Commands ----

    public void setDirection(ConverterDirection direction) {
        applyDirectionChange(
                state,
                direction,
                level != null && !level.isClientSide(),
                boundGridBushing,
                boundFePort,
                worldPosition,
                pos -> {
                    if (level != null) {
                        level.invalidateCapabilities(pos);
                    }
                },
                this::markDirtyAndSync);
    }

    static void applyDirectionChange(
            FeConverterState state,
            ConverterDirection direction,
            boolean serverSide,
            @Nullable BlockPos boundGridBushing,
            @Nullable BlockPos boundFePort,
            @Nullable BlockPos controllerPos,
            java.util.function.Consumer<BlockPos> capabilityInvalidator,
            Runnable dirtyAndSync
    ) {
        state.setDirection(direction);
        if (serverSide) {
            if (boundGridBushing != null) {
                capabilityInvalidator.accept(boundGridBushing);
            }
            if (boundFePort != null) {
                capabilityInvalidator.accept(boundFePort);
            }
            if (controllerPos != null) {
                capabilityInvalidator.accept(controllerPos);
            }
        }
        dirtyAndSync.run();
    }

    static ScadaCommandResult dispatchScadaCommand(
            FeConverterState state,
            @Nullable ScadaCommand command,
            java.util.function.Consumer<ConverterDirection> directionSetter,
            java.util.function.LongConsumer wattLimitSetter,
            java.util.function.BooleanSupplier lockoutResetter
    ) {
        if (command == null) {
            return ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
        }
        if (state.isLotoLocked()) {
            return ScadaCommandResult.REJECTED_LOTO_LOCKED;
        }
        return switch (command) {
            case ScadaCommand.SetConverterDirection d -> {
                if (d.directionName() == null) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                try {
                    ConverterDirection dir = ConverterDirection.valueOf(d.directionName().trim().toUpperCase(Locale.ROOT));
                    directionSetter.accept(dir);
                    yield ScadaCommandResult.APPLIED;
                } catch (IllegalArgumentException e) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
            }
            case ScadaCommand.SetWattLimit limit -> {
                if (limit.watts() <= 0L) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                wattLimitSetter.accept(limit.watts());
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.ResetLockout ignored -> {
                lockoutResetter.getAsBoolean();
                yield ScadaCommandResult.APPLIED;
            }
            default -> ScadaCommandResult.UNSUPPORTED_COMMAND;
        };
    }

    public void setMaxWattsLimit(long limit) {
        state.setMaxWattsLimit(limit);
        markDirtyAndSync();
    }

    public boolean resetLockout() {
        boolean ok = state.resetLockout();
        if (ok) {
            markDirtyAndSync();
        }
        return ok;
    }

    public int fillSf6Mb(int amountMb) {
        int filled = state.fillSf6(amountMb);
        if (filled > 0) {
            markDirtyAndSync();
        }
        return filled;
    }

    public int drainSf6Mb(int amountMb) {
        int drained = state.drainSf6(amountMb);
        if (drained > 0) {
            markDirtyAndSync();
        }
        return drained;
    }

    // ---- IScadaNode ----

    @Override
    public ScadaNodeSnapshot scadaSnapshot() {
        VoltageTier vt = state.gridVoltage() != null ? state.gridVoltage() : state.tier().defaultVoltage();
        double watts = state.lastWatts();
        double amps = liveGridVolts > 0.0 ? watts / liveGridVolts : 0.0;
        double hz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), SwitchboardBlockEntity.currentGridFrequencyHz(50.0))
                : 50.0;
        return new ScadaNodeSnapshot(
                new NodePos(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ()),
                ScadaDeviceKind.FE_CONVERTER,
                state.tierLevel(),
                vt,
                state.isFormed(),
                state.canOperate(),
                state.isLotoLocked(),
                state.lockoutReason(),
                liveGridVolts,
                amps,
                watts,
                state.maxWattsLimit(),
                hz,
                state.tempC(),
                state.feCapacity() > 0L ? (double) state.feBuffer() / state.feCapacity() : 0.0,
                false,
                Map.of(
                        "direction", state.direction().name(),
                        "feBuffer", Long.toString(state.feBuffer()),
                        "fePerTick", Long.toString(state.lastFePerTick())));
    }

    @Override
    public ScadaCommandResult executeScadaCommand(ScadaCommand command) {
        return dispatchScadaCommand(
                state,
                command,
                this::setDirection,
                this::setMaxWattsLimit,
                this::resetLockout);
    }

    // ---- Persistence ----

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("direction", state.direction().name());
        output.putBoolean("loto", state.isLotoLocked());
        output.putLong("feBuffer", state.feBuffer());
        output.putLong("maxWattsLimit", state.maxWattsLimit());
        output.putDouble("tempC", state.tempC());
        output.putInt("sf6AmountMb", state.sf6AmountMb());
        UUID actor = state.lotoActorId();
        if (actor != null) {
            output.store("lotoActor", Codec.STRING, actor.toString());
        }
        LockoutReason reason = state.lockoutReason();
        if (reason != null && reason != LockoutReason.NONE) {
            output.putString("lockoutReason", reason.key().toString());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        input.getString("direction").ifPresent(s -> {
            try {
                state.setDirection(ConverterDirection.valueOf(s));
            } catch (IllegalArgumentException ignored) {
            }
        });
        state.setFeBuffer(input.getLongOr("feBuffer", 0L));
        long limit = input.getLongOr("maxWattsLimit", state.maxWattsLimit());
        if (limit > 0L) {
            state.setMaxWattsLimit(limit);
        }
        state.setTempC(input.getDoubleOr("tempC", FeConverterState.AMBIENT_TEMP_C));
        state.setSf6AmountMb(input.getIntOr("sf6AmountMb", 0));
        if (input.getBooleanOr("loto", false)) {
            UUID actor = input.getString("lotoActor").flatMap(s -> {
                try {
                    return Optional.of(UUID.fromString(s));
                } catch (IllegalArgumentException ignored) {
                    return Optional.<UUID>empty();
                }
            }).orElse(null);
            state.setLotoLocked(true, actor);
        }
        input.getString("lockoutReason").ifPresent(s -> {
            try {
                state.applyLockout(LockoutReason.valueOf(s));
            } catch (RuntimeException ignored) {
            }
        });
    }

    // ---- Lifecycle ----

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            PowerMultiblockManager.registerController(level, this);
            PowerProtectionRuntime.registerConverter(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            unbindStaleParts(null, null);
            PowerMultiblockManager.unregisterController(level, pos);
            PowerProtectionRuntime.unregisterConverter(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, state);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            unbindStaleParts(null, null);
            PowerMultiblockManager.unregisterController(level, worldPosition);
            PowerProtectionRuntime.unregisterConverter(level.dimension(), worldPosition.asLong());
        }
    }

    // ---- Sync ----

    public FeConverterSyncPayload buildSyncPayload() {
        LockoutReason reason = state.lockoutReason();
        return new FeConverterSyncPayload(
                worldPosition,
                state.tierLevel(),
                state.isFormed(),
                state.isLotoLocked(),
                state.direction().ordinal(),
                state.visualState().ordinal(),
                state.gridVoltage() != null ? state.gridVoltage().toCode() : 0,
                state.tier().nominalWatts(),
                state.maxWattsLimit(),
                state.lastWatts(),
                state.lastFePerTick(),
                state.feBuffer(),
                state.feCapacity(),
                state.spec().efficiency(),
                state.tempC(),
                state.sf6AmountMb(),
                state.spec().sf6CapacityMb(),
                state.spec().requiredSf6Mb(),
                reason == null ? LockoutReason.NONE.key().toString() : reason.key().toString()
        );
    }

    public void markDirtyAndSync() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirtyIndex.markDirty(level, worldPosition);
        BlockState bs = level.getBlockState(worldPosition);
        if (bs.getBlock() instanceof FeConverterControllerBlock) {
            BlockState updated = FeConverterControllerBlock.applyState(
                    bs, state.isFormed(), state.visualState(), state.isLotoLocked());
            if (updated != bs) {
                level.setBlock(worldPosition, updated, Block.UPDATE_ALL);
            }
        }
        setChanged();
        if (level instanceof ServerLevel serverLevel) {
            PacketDistributor.sendToPlayersTrackingChunk(
                    serverLevel,
                    new ChunkPos(worldPosition.getX() >> 4, worldPosition.getZ() >> 4),
                    buildSyncPayload());
        }
    }

    /** Updates controller visual BlockState and notifies tracking clients without invalidating topology caches. */
    public void syncVisualAndClients() {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockState bs = level.getBlockState(worldPosition);
        if (bs.getBlock() instanceof FeConverterControllerBlock) {
            BlockState updated = FeConverterControllerBlock.applyState(
                    bs, state.isFormed(), state.visualState(), state.isLotoLocked());
            if (updated != bs) {
                level.setBlock(worldPosition, updated, Block.UPDATE_ALL);
            }
        }
        setChanged();
        if (level instanceof ServerLevel serverLevel) {
            PacketDistributor.sendToPlayersTrackingChunk(
                    serverLevel,
                    new ChunkPos(worldPosition.getX() >> 4, worldPosition.getZ() >> 4),
                    buildSyncPayload());
        }
    }
}
