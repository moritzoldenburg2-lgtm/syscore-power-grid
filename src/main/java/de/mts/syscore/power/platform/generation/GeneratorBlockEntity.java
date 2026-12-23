package de.mts.syscore.power.platform.generation;

import com.mojang.serialization.Codec;
import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.MultiblockValidationResult;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.ILotoLockable;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.IPowerSource;
import de.mts.syscore.api.power.ITelemetryProvider;
import de.mts.syscore.api.power.SourcePriority;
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
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.network.GeneratorSyncPayload;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.registry.PowerFluids;
import de.mts.syscore.power.registry.PowerGridToolActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Block entity for diesel gensets, synchronous turbine controllers, and synchronous condensers. */
public class GeneratorBlockEntity extends BlockEntity
        implements IPowerEndpoint, ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode,
        PowerMultiblockManager.IMultiblockController {

    private final GeneratorState state;
    @Nullable
    private final IMultiblockBlueprint blueprint;
    @Nullable
    private BlockPos boundGridBushing;
    private double liveBusVolts;
    private double liveBusFrequencyHz = GeneratorSpec.NOMINAL_HZ;
    private String lastFuelFluidId = "";

    private final SnapshotJournal<Integer> fuelJournal = new SnapshotJournal<>() {
        @Override
        protected Integer createSnapshot() {
            return state.fuelAmountMb();
        }

        @Override
        protected void revertToSnapshot(Integer snapshot) {
            state.setFuelAmountMb(snapshot);
        }

        @Override
        protected void onRootCommit(Integer originalState) {
            if (originalState == null || originalState != state.fuelAmountMb()) {
                markDirtyAndSync();
            }
        }
    };

    private final ResourceHandler<FluidResource> fluidHandler = new ResourceHandler<>() {
        @Override
        public int size() {
            return 1;
        }

        @Override
        public FluidResource getResource(int index) {
            if (index != 0 || state.fuelAmountMb() <= 0) {
                return FluidResource.EMPTY;
            }
            if (!lastFuelFluidId.isEmpty()) {
                Identifier id = Identifier.tryParse(lastFuelFluidId);
                if (id != null) {
                    Fluid resolved = BuiltInRegistries.FLUID.getValue(id);
                    if (resolved != null && resolved != Fluids.EMPTY) {
                        return FluidResource.of(resolved);
                    }
                }
            }
            PowerFluids.Entry oil = PowerFluids.entries().get("transformer_oil");
            return oil == null ? FluidResource.EMPTY : FluidResource.of(oil.source().get());
        }

        @Override
        public long getAmountAsLong(int index) {
            return index == 0 ? state.fuelAmountMb() : 0L;
        }

        @Override
        public long getCapacityAsLong(int index, FluidResource resource) {
            return index == 0 ? state.spec().fuelCapacityMb() : 0L;
        }

        @Override
        public boolean isValid(int index, FluidResource resource) {
            if (index != 0 || resource == null || resource.isEmpty() || !state.spec().requiresFuel()) {
                return false;
            }
            Fluid fluid = resource.getFluid();
            return GeneratorBlock.isAcceptedFuelFluid(fluid);
        }

        @Override
        public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (!isValid(index, resource) || amount <= 0) {
                return 0;
            }
            int accepted = Math.min(amount, state.spec().fuelCapacityMb() - state.fuelAmountMb());
            if (accepted <= 0) {
                return 0;
            }
            fuelJournal.updateSnapshots(transaction);
            state.addFuelMb(accepted);
            Identifier id = BuiltInRegistries.FLUID.getKey(resource.getFluid());
            if (id != null) {
                lastFuelFluidId = id.toString();
            }
            return accepted;
        }

        @Override
        public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
            return 0;
        }
    };

    public GeneratorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, familyOf(blockState), tierOf(blockState));
    }

    public GeneratorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState,
                                GeneratorFamily family, IPowerTier tier) {
        super(type, pos, blockState);
        this.state = new GeneratorState(GeneratorSpec.of(family, tier));
        this.blueprint = family.isMultiblock()
                ? PowerMultiblockBlueprints.syncTurbine(tier.tierLevel())
                : null;
    }

    private static GeneratorFamily familyOf(BlockState blockState) {
        return blockState.getBlock() instanceof GeneratorBlock g ? g.family() : GeneratorFamily.DIESEL_GENSET;
    }

    private static IPowerTier tierOf(BlockState blockState) {
        return blockState.getBlock() instanceof GeneratorBlock g ? g.tier() : PowerTiers.PT1;
    }

    public GeneratorState state() {
        return state;
    }

    public @Nullable BlockPos boundGridBushingPos() {
        return boundGridBushing;
    }

    public double liveBusVolts() {
        return liveBusVolts;
    }

    public double liveBusFrequencyHz() {
        return liveBusFrequencyHz;
    }

    public void setLiveBusTelemetry(double volts, double frequencyHz) {
        this.liveBusVolts = Math.max(0.0, volts);
        this.liveBusFrequencyHz = Math.max(0.0, frequencyHz);
        state.setLiveBusTelemetry(this.liveBusVolts, this.liveBusFrequencyHz);
    }

    public boolean isEnergized() {
        if (state.isLotoLocked() || !state.isFormed()) {
            return false;
        }
        if (liveBusVolts >= 20_000.0) {
            return true;
        }
        return state.spec().gridVoltage().nominalVolts() >= 20_000 && state.canOperate();
    }

    public @Nullable ResourceHandler<FluidResource> fluidHandler(@Nullable Direction side) {
        return state.spec().requiresFuel() ? fluidHandler : null;
    }

    public @Nullable IPowerSource asPowerSource() {
        if (!state.spec().family().producesActivePower()) {
            return null;
        }
        return new IPowerSource() {
            @Override
            public VoltageTier voltageTier() {
                return state.gridVoltage();
            }

            @Override
            public boolean canConnect(Direction side) {
                return true;
            }

            @Override
            public boolean isConducting() {
                return state.canOperate();
            }

            @Override
            public long maxRatedWatts() {
                return state.spec().ratedWatts();
            }

            @Override
            public long currentLoadWatts() {
                return Math.round(state.lastOutputWatts());
            }

            @Override
            public SourcePriority priority() {
                return state.sourcePriority();
            }

            @Override
            public long availableWatts() {
                return Math.round(state.availableOutputWatts());
            }

            @Override
            public boolean supportsDroopSharing() {
                return state.supportsDroopSharing();
            }
        };
    }

    // ---- IPowerEndpoint ----

    @Override
    public VoltageTier voltageTier() {
        return state.gridVoltage();
    }

    @Override
    public boolean canConnect(Direction side) {
        return !state.spec().family().isMultiblock();
    }

    @Override
    public boolean isConducting() {
        return state.canOperate();
    }

    @Override
    public long maxRatedWatts() {
        return state.spec().family().producesActivePower()
                ? state.spec().ratedWatts()
                : Math.max(1L, Math.round(state.spec().condenserParasiticWatts()));
    }

    @Override
    public long currentLoadWatts() {
        return Math.round(state.lastOutputWatts());
    }

    // ---- IMultiblockController ----

    @Override
    public BlockPos controllerPos() {
        return worldPosition;
    }

    @Override
    public MultiblockPattern pattern() {
        return blueprint != null ? blueprint.pattern()
                : PowerMultiblockBlueprints.syncTurbine(3).pattern();
    }

    @Override
    public DirectionAxis facingAxis() {
        BlockState bs = getBlockState();
        Direction facing = bs.hasProperty(GeneratorBlock.FACING)
                ? bs.getValue(GeneratorBlock.FACING) : Direction.NORTH;
        return PowerMultiblockManager.toDirectionAxis(facing);
    }

    @Override
    public void revalidateStructure() {
        if (blueprint == null || level == null || level.isClientSide()) {
            return;
        }
        DirectionAxis facing = facingAxis();
        NodePos origin = PowerMultiblockManager.toNodePos(worldPosition);
        java.util.function.Function<NodePos, String> lookup = node -> {
            BlockPos bp = PowerMultiblockManager.toBlockPos(node);
            return BuiltInRegistries.BLOCK.getKey(level.getBlockState(bp).getBlock()).toString();
        };
        MultiblockValidationResult result = blueprint.validator().validate(blueprint.pattern(), origin, facing, lookup);
        BlockPos bushingPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.turbineGridBushingOffset(), facing)));
        boolean valid = result.valid();
        state.setFormed(valid);

        unbindStaleBushing(valid ? bushingPos : null);
        if (valid && level.getBlockEntity(bushingPos) instanceof TransformerBushingBlockEntity bushing) {
            bushing.bindController(worldPosition, TransformerBushingBlockEntity.BushingRole.GENERATOR_GRID);
            boundGridBushing = bushingPos;
        }
        markDirtyAndSync();
    }

    private void unbindStaleBushing(@Nullable BlockPos keep) {
        if (boundGridBushing != null && !boundGridBushing.equals(keep)) {
            if (level != null && level.getBlockEntity(boundGridBushing) instanceof TransformerBushingBlockEntity b) {
                b.unbindController(worldPosition);
            }
            boundGridBushing = null;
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
        double volts = state.canOperate() ? state.gridVoltage().nominalVolts() : 0.0;
        double amps = volts > 0.0 ? state.lastOutputWatts() / volts : 0.0;
        long cap = Math.max(1L, maxRatedWatts());
        double loadPct = Math.min(100.0, state.lastOutputWatts() / cap * 100.0);
        return new TelemetrySnapshot(
                volts, amps, state.lastOutputWatts(), cap,
                liveBusFrequencyHz, loadPct, false,
                reason == null ? LockoutReason.NONE : reason);
    }

    // ---- IToolInteractable ----

    @Override
    public boolean supports(ToolAction action) {
        return action == ToolAction.CONFIGURE
                || action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.DIAGNOSTIC_MEASURE
                || action == PowerGridToolActions.CLAMP_MEASURE;
    }

    @Override
    public int priority(ToolAction action) {
        return action == ToolAction.CONFIGURE ? 10 : 0;
    }

    @Override
    public InteractionResult onToolAction(ToolContext context) {
        ToolAction action = context.action();
        if (action == ToolAction.DIAGNOSTIC_MEASURE || action == PowerGridToolActions.CLAMP_MEASURE) {
            if (context.level() != null && context.level().isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (context.player() != null) {
                LockoutReason reason = state.lockoutReason();
                String status = state.isLotoLocked() ? "LOTO"
                        : (!state.isFormed() ? "UNFORMED"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path()
                        : (state.isCoupled() ? "COUPLED" : "STANDBY")));
                String text = String.format(Locale.ROOT,
                        "[%s] %.2f Hz (Bus %.2f Hz) | %.0f W | Fuel %d/%d mB | H=%.1f | %s",
                        state.tier().code(), state.rotorHz(), liveBusFrequencyHz,
                        state.lastOutputWatts(), state.fuelAmountMb(), state.spec().fuelCapacityMb(),
                        state.spec().inertia(), status);
                Component msg = Component.literal(text);
                if (context.player() instanceof ServerPlayer sp) {
                    sp.sendOverlayMessage(msg);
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
        if (action == ToolAction.CONFIGURE && blueprint != null) {
            if (context.level() != null && !context.level().isClientSide()) {
                revalidateStructure();
            }
            return InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    // ---- Commands ----

    public String lastFuelFluidId() {
        return lastFuelFluidId;
    }

    public void addFuelMb(int amountMb) {
        addFuelMb(amountMb, null);
    }

    public void addFuelMb(int amountMb, @Nullable Fluid fluid) {
        if (state.addFuelMb(amountMb) > 0) {
            if (fluid != null && fluid != Fluids.EMPTY) {
                Identifier id = BuiltInRegistries.FLUID.getKey(fluid);
                if (id != null) {
                    lastFuelFluidId = id.toString();
                }
            }
            markDirtyAndSync();
        }
    }

    public void start() {
        if (state.start()) {
            markDirtyAndSync();
        }
    }

    public void stop() {
        state.stop();
        markDirtyAndSync();
    }

    public void tryCouple() {
        boolean wasCoupled = state.isCoupled();
        LockoutReason prevLockout = state.lockoutReason();
        boolean ok = state.tryCouple(liveBusVolts, liveBusFrequencyHz);
        if (ok && !wasCoupled) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playSyncEngage(level, worldPosition);
        } else if (state.lockoutReason() == de.mts.syscore.power.core.lockout.PowerGridLockouts.SYNC_FAULT
                && prevLockout != de.mts.syscore.power.core.lockout.PowerGridLockouts.SYNC_FAULT) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playArcFlashWithSparks(level, worldPosition);
        }
        markDirtyAndSync();
    }

    public void decouple() {
        boolean wasCoupled = state.isCoupled();
        state.decouple();
        if (wasCoupled) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playBreakerToggle(
                    level, worldPosition, state.tier().tierLevel() >= 4);
        }
        markDirtyAndSync();
    }

    public void setGovernorMode(GovernorMode mode) {
        state.setGovernorMode(mode);
        markDirtyAndSync();
    }

    public void adjustSpeedTrimHz(double delta) {
        state.adjustSpeedTrimHz(delta);
        markDirtyAndSync();
    }

    public void setAutoSyncEnabled(boolean enabled) {
        state.setAutoSyncEnabled(enabled);
        markDirtyAndSync();
    }

    public void resetLockout() {
        if (state.clearLockout()) {
            markDirtyAndSync();
        }
    }

    // ---- IScadaNode ----

    @Override
    public ScadaNodeSnapshot scadaSnapshot() {
        double volts = liveBusVolts;
        double watts = state.lastOutputWatts();
        double amps = volts > 0.0 ? watts / volts : 0.0;
        double hz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(),
                SwitchboardBlockEntity.currentGridFrequencyHz(GeneratorSpec.NOMINAL_HZ))
                : GeneratorSpec.NOMINAL_HZ;
        return new ScadaNodeSnapshot(
                new NodePos(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ()),
                ScadaDeviceKind.GENERATOR,
                state.tier().tierLevel(),
                state.gridVoltage(),
                state.isFormed(),
                state.canOperate(),
                state.isLotoLocked(),
                state.lockoutReason(),
                volts,
                amps,
                watts,
                state.spec().ratedWatts(),
                hz,
                25.0,
                state.spec().fuelCapacityMb() > 0 ? (double) state.fuelAmountMb() / state.spec().fuelCapacityMb() : 0.0,
                false,
                Map.of(
                        "family", state.spec().family().name(),
                        "governor", state.governorMode().name(),
                        "running", Boolean.toString(state.isRunning()),
                        "coupled", Boolean.toString(state.isCoupled()),
                        "rotorHz", String.format(Locale.ROOT, "%.2f", state.rotorHz())));
    }

    @Override
    public ScadaCommandResult executeScadaCommand(ScadaCommand command) {
        if (command == null) {
            return ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
        }
        if (state.isLotoLocked()) {
            return ScadaCommandResult.REJECTED_LOTO_LOCKED;
        }
        return switch (command) {
            case ScadaCommand.SetGeneratorRun r -> {
                if (r.running()) {
                    if (!state.isFormed()) {
                        yield ScadaCommandResult.REJECTED_UNFORMED;
                    }
                    start();
                    yield state.isRunning() ? ScadaCommandResult.APPLIED : ScadaCommandResult.REJECTED_ACTIVE_LOCKOUT;
                }
                stop();
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.SetGeneratorCouple c -> {
                if (c.coupled()) {
                    if (!state.isFormed()) {
                        yield ScadaCommandResult.REJECTED_UNFORMED;
                    }
                    tryCouple();
                    yield state.isCoupled() ? ScadaCommandResult.APPLIED : ScadaCommandResult.REJECTED_ACTIVE_LOCKOUT;
                }
                decouple();
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.SetGeneratorGovernor g -> {
                if (g.governorName() == null) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                try {
                    GovernorMode mode = GovernorMode.valueOf(g.governorName().trim().toUpperCase(Locale.ROOT));
                    setGovernorMode(mode);
                    yield ScadaCommandResult.APPLIED;
                } catch (IllegalArgumentException e) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
            }
            case ScadaCommand.ResetLockout ignored -> {
                resetLockout();
                yield ScadaCommandResult.APPLIED;
            }
            default -> ScadaCommandResult.UNSUPPORTED_COMMAND;
        };
    }

    // ---- Persistence ----

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("governor", state.governorMode().name());
        output.putBoolean("running", state.isRunning());
        output.putBoolean("coupled", state.isCoupled());
        output.putBoolean("loto", state.isLotoLocked());
        output.putBoolean("autoSync", state.isAutoSyncEnabled());
        output.putInt("fuelMb", state.fuelAmountMb());
        if (state.fuelAmountMb() > 0 && !lastFuelFluidId.isEmpty()) {
            output.putString("fuelFluidId", lastFuelFluidId);
        }
        output.putDouble("rotorHz", state.rotorHz());
        output.putDouble("trimHz", state.speedTrimHz());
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
        input.getString("governor").ifPresent(s -> {
            try {
                state.setGovernorMode(GovernorMode.valueOf(s));
            } catch (IllegalArgumentException ignored) {
            }
        });
        state.setFuelAmountMb(input.getIntOr("fuelMb", 0));
        this.lastFuelFluidId = state.fuelAmountMb() > 0 ? input.getStringOr("fuelFluidId", "") : "";
        state.setRotorHz(input.getDoubleOr("rotorHz", 0.0));
        state.setSpeedTrimHz(input.getDoubleOr("trimHz", 0.0));
        state.setAutoSyncEnabled(input.getBooleanOr("autoSync",
                state.spec().family() == GeneratorFamily.DIESEL_GENSET));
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
                state.setLockoutRaw(LockoutReason.valueOf(s));
            } catch (RuntimeException ignored) {
            }
        });
        state.setRunningRaw(input.getBooleanOr("running", false));
        state.setCoupledRaw(input.getBooleanOr("coupled", false));
    }

    // ---- Lifecycle ----

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            if (blueprint != null) {
                PowerMultiblockManager.registerController(level, this);
            }
            PowerProtectionRuntime.registerGenerator(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            unbindStaleBushing(null);
            if (blueprint != null) {
                PowerMultiblockManager.unregisterController(level, pos);
            }
            PowerProtectionRuntime.unregisterGenerator(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, state);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            unbindStaleBushing(null);
            if (blueprint != null) {
                PowerMultiblockManager.unregisterController(level, worldPosition);
            }
            PowerProtectionRuntime.unregisterGenerator(level.dimension(), worldPosition.asLong());
        }
    }

    // ---- Sync ----

    public GeneratorSyncPayload buildSyncPayload() {
        LockoutReason reason = state.lockoutReason();
        double gridHz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(),
                SwitchboardBlockEntity.currentGridFrequencyHz(GeneratorSpec.NOMINAL_HZ))
                : GeneratorSpec.NOMINAL_HZ;
        return new GeneratorSyncPayload(
                worldPosition,
                state.spec().family().ordinal(),
                state.tier().tierLevel(),
                state.gridVoltage().toCode(),
                state.isFormed(),
                state.isRunning(),
                state.isCoupled(),
                state.isLotoLocked(),
                state.isAutoSyncEnabled(),
                state.governorMode().ordinal(),
                state.visualState().ordinal(),
                state.spec().ratedWatts(),
                state.lastOutputWatts(),
                state.rotorHz(),
                gridHz,
                liveBusVolts,
                state.speedTrimHz(),
                state.spec().inertia(),
                state.fuelAmountMb(),
                state.spec().fuelCapacityMb(),
                reason == null ? LockoutReason.NONE.key().toString() : reason.key().toString()
        );
    }

    public void markDirtyAndSync() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirtyIndex.markDirty(level, worldPosition);
        syncVisualAndClients();
    }

    public void syncVisualAndClients() {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockState bs = level.getBlockState(worldPosition);
        if (bs.getBlock() instanceof GeneratorBlock) {
            BlockState updated = GeneratorBlock.applyState(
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
