package de.mts.syscore.power.platform.transformer;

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
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.core.transformer.CoolingMediumRequirement;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.core.transformer.TransformerState;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.network.TransformerSyncPayload;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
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

/**
 * Block entity of a multiblock power transformer controller (PT1..PT8).
 */
public class TransformerControllerBlockEntity extends BlockEntity
        implements ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode,
        PowerMultiblockManager.IMultiblockController {

    private final TransformerState state;
    private final IMultiblockBlueprint blueprint;
    @Nullable
    private BlockPos boundPrimaryBushing;
    @Nullable
    private BlockPos boundSecondaryBushing;
    private double livePrimaryVolts;
    private double liveSecondaryVolts;

    private final SnapshotJournal<Integer> fluidJournal = new SnapshotJournal<>() {
        @Override
        protected Integer createSnapshot() {
            return state.fluidAmountMb();
        }

        @Override
        protected void revertToSnapshot(Integer snapshot) {
            state.setFluidAmountMb(snapshot);
        }

        @Override
        protected void onRootCommit(Integer originalState) {
            if (originalState == null || originalState != state.fluidAmountMb()) {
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
            if (index != 0 || state.fluidAmountMb() <= 0) {
                return FluidResource.EMPTY;
            }
            Fluid f = expectedCoolingFluid();
            return f == null ? FluidResource.EMPTY : FluidResource.of(f);
        }

        @Override
        public long getAmountAsLong(int index) {
            return index == 0 ? state.fluidAmountMb() : 0L;
        }

        @Override
        public long getCapacityAsLong(int index, FluidResource resource) {
            return index == 0 ? state.fluidCapacityMb() : 0L;
        }

        @Override
        public boolean isValid(int index, FluidResource resource) {
            if (index != 0 || resource == null || resource.isEmpty()) {
                return false;
            }
            Fluid expected = expectedCoolingFluid();
            return expected != null && resource.getFluid() == expected;
        }

        @Override
        public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (!isValid(index, resource) || amount <= 0 || state.fluidCapacityMb() <= 0) {
                return 0;
            }
            int accepted = Math.min(amount, state.fluidCapacityMb() - state.fluidAmountMb());
            if (accepted <= 0) {
                return 0;
            }
            fluidJournal.updateSnapshots(transaction);
            state.fillFluid(accepted);
            return accepted;
        }

        @Override
        public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (index != 0 || amount <= 0 || state.fluidAmountMb() <= 0) {
                return 0;
            }
            Fluid expected = expectedCoolingFluid();
            if (expected == null || resource == null || resource.getFluid() != expected) {
                return 0;
            }
            int drained = Math.min(amount, state.fluidAmountMb());
            if (drained <= 0) {
                return 0;
            }
            fluidJournal.updateSnapshots(transaction);
            state.drainFluid(drained);
            return drained;
        }
    };

    public TransformerControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, tierOf(blockState));
    }

    public TransformerControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState, IPowerTier tier) {
        super(type, pos, blockState);
        this.state = new TransformerState(tier);
        this.blueprint = PowerMultiblockBlueprints.transformer(tier.tierLevel());
    }

    private static IPowerTier tierOf(BlockState blockState) {
        if (blockState.getBlock() instanceof TransformerControllerBlock block) {
            return block.tier();
        }
        return PowerTiers.PT1;
    }

    public TransformerState state() {
        return state;
    }

    public IMultiblockBlueprint blueprint() {
        return blueprint;
    }

    public @Nullable BlockPos boundPrimaryBushingPos() {
        return boundPrimaryBushing;
    }

    public @Nullable BlockPos boundSecondaryBushingPos() {
        return boundSecondaryBushing;
    }

    public void setLiveEnergization(double primaryVolts, double secondaryVolts) {
        this.livePrimaryVolts = Math.max(0.0, primaryVolts);
        this.liveSecondaryVolts = Math.max(0.0, secondaryVolts);
    }

    /** True only when this transformer is formed, unlocked, and actively energized at HV (>= 20 kV). */
    public boolean isEnergized() {
        if (!state.isFormed() || state.isLotoLocked()) {
            return false;
        }
        if (livePrimaryVolts >= 20_000.0 || liveSecondaryVolts >= 20_000.0) {
            return true;
        }
        boolean hasHvSide = (state.primaryVoltage() != null && state.primaryVoltage().nominalVolts() >= 20_000)
                || (state.secondaryVoltage() != null && state.secondaryVoltage().nominalVolts() >= 20_000)
                || state.tier().defaultVoltage().nominalVolts() >= 20_000;
        return hasHvSide && (state.lastInputWatts() > 0.0 || state.lastOutputWatts() > 0.0);
    }

    public @Nullable Fluid expectedCoolingFluid() {
        CoolingMediumRequirement req = state.spec().cooling();
        if (!req.requiresFluid()) {
            return null;
        }
        String key = req == CoolingMediumRequirement.TRANSFORMER_OIL ? "transformer_oil" : "sf6_gas";
        PowerFluids.Entry entry = PowerFluids.entries().get(key);
        return entry == null ? null : entry.source().get();
    }

    public @Nullable ResourceHandler<FluidResource> fluidHandler(@Nullable Direction side) {
        return state.spec().cooling().requiresFluid() ? fluidHandler : null;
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
        Direction facing = bs.hasProperty(TransformerControllerBlock.FACING)
                ? bs.getValue(TransformerControllerBlock.FACING) : Direction.NORTH;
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
        int radiators = PowerMultiblockBlueprints.countMatchingBlocks(
                blueprint.pattern(), origin, facing, PowerMultiblockBlueprints.TRANSFORMER_RADIATOR, lookup);
        state.setRadiatorCount(radiators);

        BlockPos primaryPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.primaryBushingOffset(state.tierLevel()), facing)));
        BlockPos secondaryPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.secondaryBushingOffset(state.tierLevel()), facing)));

        VoltageTier pVolt = PowerMultiblockBlueprints.bushingVoltageOf(lookup.apply(PowerMultiblockManager.toNodePos(primaryPos)));
        VoltageTier sVolt = PowerMultiblockBlueprints.bushingVoltageOf(lookup.apply(PowerMultiblockManager.toNodePos(secondaryPos)));
        state.setPrimaryVoltage(pVolt);
        state.setSecondaryVoltage(sVolt);

        boolean valid = result.valid() && pVolt != null && sVolt != null && pVolt != sVolt;
        state.setFormed(valid);

        unbindStaleBushings(valid ? primaryPos : null, valid ? secondaryPos : null);
        if (valid) {
            bindBushing(primaryPos, TransformerBushingBlockEntity.BushingRole.TRANSFORMER_PRIMARY);
            bindBushing(secondaryPos, TransformerBushingBlockEntity.BushingRole.TRANSFORMER_SECONDARY);
            boundPrimaryBushing = primaryPos;
            boundSecondaryBushing = secondaryPos;
        }
        markDirtyAndSync();
    }

    private void bindBushing(BlockPos pos, TransformerBushingBlockEntity.BushingRole role) {
        if (level != null && level.getBlockEntity(pos) instanceof TransformerBushingBlockEntity bushing) {
            bushing.bindController(worldPosition, role);
        }
    }

    private void unbindStaleBushings(@Nullable BlockPos keepPrimary, @Nullable BlockPos keepSecondary) {
        if (boundPrimaryBushing != null && !boundPrimaryBushing.equals(keepPrimary)) {
            if (level != null && level.getBlockEntity(boundPrimaryBushing) instanceof TransformerBushingBlockEntity b) {
                b.unbindController(worldPosition);
            }
            boundPrimaryBushing = null;
        }
        if (boundSecondaryBushing != null && !boundSecondaryBushing.equals(keepSecondary)) {
            if (level != null && level.getBlockEntity(boundSecondaryBushing) instanceof TransformerBushingBlockEntity b) {
                b.unbindController(worldPosition);
            }
            boundSecondaryBushing = null;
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
        double volts = state.secondaryVoltage() != null ? state.effectiveSecondaryVolts() : 0.0;
        double amps = volts > 0.0 ? state.lastOutputWatts() / volts : 0.0;
        double loadPct = state.wattTripLimit() <= 0L ? 0.0
                : Math.min(100.0, state.lastOutputWatts() / state.wattTripLimit() * 100.0);
        double fallbackHz = SwitchboardBlockEntity.currentGridFrequencyHz(50.0);
        double hz = level != null ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), fallbackHz) : fallbackHz;
        return new TelemetrySnapshot(
                volts,
                amps,
                state.lastOutputWatts(),
                state.wattTripLimit(),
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
                String pLabel = state.primaryVoltage() != null ? state.primaryVoltage().shortLabel() : "--";
                String sLabel = state.secondaryVoltage() != null ? state.secondaryVoltage().shortLabel() : "--";
                String msgText = String.format(Locale.ROOT,
                        "[%s] %s <-> %s | %.0f / %d W | %.1f C | %d/%d mB | %s",
                        state.tier().code(), pLabel, sLabel,
                        state.lastOutputWatts(), state.tier().nominalWatts(),
                        state.coreTempC(), state.fluidAmountMb(), state.fluidCapacityMb(), status);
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

    public void setMode(TransformerMode mode) {
        state.setMode(mode);
        markDirtyAndSync();
    }

    public void setTap(TapSetting tap) {
        state.setTap(tap);
        markDirtyAndSync();
    }

    public boolean resetLockout() {
        boolean ok = state.resetLockout();
        if (ok) {
            markDirtyAndSync();
        }
        return ok;
    }

    public int fillFluidMb(int amountMb) {
        int filled = state.fillFluid(amountMb);
        if (filled > 0) {
            markDirtyAndSync();
        }
        return filled;
    }

    public int drainFluidMb(int amountMb) {
        int drained = state.drainFluid(amountMb);
        if (drained > 0) {
            markDirtyAndSync();
        }
        return drained;
    }

    // ---- IScadaNode ----

    @Override
    public ScadaNodeSnapshot scadaSnapshot() {
        double volts = state.primaryVoltage() != null ? state.primaryVoltage().nominalVolts() : livePrimaryVolts;
        double watts = state.lastOutputWatts();
        double amps = volts > 0.0 ? watts / volts : 0.0;
        double hz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), SwitchboardBlockEntity.currentGridFrequencyHz(50.0))
                : 50.0;
        VoltageTier vt = state.primaryVoltage() != null ? state.primaryVoltage() : state.tier().defaultVoltage();
        return new ScadaNodeSnapshot(
                new NodePos(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ()),
                ScadaDeviceKind.TRANSFORMER,
                state.tierLevel(),
                vt,
                state.isFormed(),
                state.canOperate(),
                state.isLotoLocked(),
                state.lockoutReason(),
                volts,
                amps,
                watts,
                state.wattTripLimit(),
                hz,
                state.coreTempC(),
                0.0,
                false,
                Map.of(
                        "mode", state.mode().name(),
                        "tap", state.tap().name(),
                        "secondaryVolts", Double.toString(liveSecondaryVolts),
                        "fluidMb", Integer.toString(state.fluidAmountMb())));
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
            case ScadaCommand.SetTransformerMode m -> {
                if (m.modeName() == null) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                try {
                    TransformerMode mode = TransformerMode.valueOf(m.modeName().trim().toUpperCase(Locale.ROOT));
                    state.setMode(mode);
                    markDirtyAndSync();
                    yield ScadaCommandResult.APPLIED;
                } catch (IllegalArgumentException e) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
            }
            case ScadaCommand.SetTransformerTap t -> {
                TapSetting[] values = TapSetting.values();
                if (t.tapOrdinal() < 0 || t.tapOrdinal() >= values.length) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                state.setTap(values[t.tapOrdinal()]);
                markDirtyAndSync();
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.SetWattLimit limit -> {
                if (limit.watts() <= 0L) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                state.setWattTripLimit(limit.watts());
                markDirtyAndSync();
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.ResetLockout ignored -> {
                state.resetLockout();
                markDirtyAndSync();
                yield ScadaCommandResult.APPLIED;
            }
            default -> ScadaCommandResult.UNSUPPORTED_COMMAND;
        };
    }

    // ---- Persistence ----

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("mode", state.mode().name());
        output.putString("tap", state.tap().name());
        output.putBoolean("loto", state.isLotoLocked());
        output.putLong("wattTripLimit", state.wattTripLimit());
        output.putInt("fluidAmountMb", state.fluidAmountMb());
        output.putDouble("coreTempC", state.coreTempC());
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
        input.getString("mode").ifPresent(s -> {
            try {
                state.setMode(TransformerMode.valueOf(s));
            } catch (IllegalArgumentException ignored) {
            }
        });
        input.getString("tap").ifPresent(s -> {
            try {
                state.setTap(TapSetting.valueOf(s));
            } catch (IllegalArgumentException ignored) {
            }
        });
        long limit = input.getLongOr("wattTripLimit", state.wattTripLimit());
        if (limit > 0L) {
            state.setWattTripLimit(limit);
        }
        state.setFluidAmountMb(input.getIntOr("fluidAmountMb", 0));
        state.setCoreTempC(input.getDoubleOr("coreTempC", TransformerState.AMBIENT_TEMP_C));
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
            PowerProtectionRuntime.registerTransformer(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            unbindStaleBushings(null, null);
            PowerMultiblockManager.unregisterController(level, pos);
            PowerProtectionRuntime.unregisterTransformer(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, state);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            unbindStaleBushings(null, null);
            PowerMultiblockManager.unregisterController(level, worldPosition);
            PowerProtectionRuntime.unregisterTransformer(level.dimension(), worldPosition.asLong());
        }
    }

    // ---- Sync ----

    public TransformerSyncPayload buildSyncPayload() {
        LockoutReason reason = state.lockoutReason();
        return new TransformerSyncPayload(
                worldPosition,
                state.tierLevel(),
                state.isFormed(),
                state.isLotoLocked(),
                state.mode().ordinal(),
                state.tap().ordinal(),
                state.visualState().ordinal(),
                state.primaryVoltage() != null ? state.primaryVoltage().toCode() : 0,
                state.secondaryVoltage() != null ? state.secondaryVoltage().toCode() : 0,
                state.tier().nominalWatts(),
                state.wattTripLimit(),
                state.lastInputWatts(),
                state.lastOutputWatts(),
                state.lastLossWatts(),
                state.spec().efficiency(),
                state.coreTempC(),
                state.fluidAmountMb(),
                state.fluidCapacityMb(),
                state.spec().requiredFluidMb(),
                state.spec().cooling().fluidId(),
                reason == null ? LockoutReason.NONE.key().toString() : reason.key().toString()
        );
    }

    public void markDirtyAndSync() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirtyIndex.markDirty(level, worldPosition);
        BlockState bs = level.getBlockState(worldPosition);
        if (bs.getBlock() instanceof TransformerControllerBlock) {
            BlockState updated = TransformerControllerBlock.applyState(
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
        if (bs.getBlock() instanceof TransformerControllerBlock) {
            BlockState updated = TransformerControllerBlock.applyState(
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
