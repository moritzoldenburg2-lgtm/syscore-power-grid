package de.mts.syscore.power.platform.renewable;

import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.MultiblockValidationResult;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.ILotoLockable;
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
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.core.renewable.WindTurbineSpec;
import de.mts.syscore.power.core.renewable.WindTurbineState;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.network.RenewableKind;
import de.mts.syscore.power.platform.network.RenewableSyncPayload;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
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
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Controller block entity for 3x5x3 large multiblock wind turbines (PT3..PT5). */
public class LargeWindTurbineControllerBlockEntity extends BlockEntity
        implements ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode,
        PowerMultiblockManager.IMultiblockController {

    private final WindTurbineState state;
    private final IMultiblockBlueprint blueprint;
    @Nullable
    private BlockPos boundGridBushing;

    public LargeWindTurbineControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, tierOf(blockState));
    }

    public LargeWindTurbineControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState,
                                                 IPowerTier tier) {
        super(type, pos, blockState);
        this.state = new WindTurbineState(WindTurbineSpec.largeMultiblock(tier));
        this.blueprint = PowerMultiblockBlueprints.largeWindTurbine(tier.tierLevel());
    }

    private static IPowerTier tierOf(BlockState bs) {
        return bs.getBlock() instanceof LargeWindTurbineControllerBlock b ? b.tier() : PowerTiers.PT3;
    }

    public WindTurbineState state() {
        return state;
    }

    public @Nullable BlockPos boundGridBushingPos() {
        return boundGridBushing;
    }

    public boolean isEnergized() {
        return state.isEnergized();
    }

    public long maxRatedWatts() {
        return state.spec().nominalWatts();
    }

    public long currentLoadWatts() {
        return Math.round(state.lastSuppliedWatts());
    }

    public IPowerSource asPowerSource() {
        return new IPowerSource() {
            @Override
            public VoltageTier voltageTier() {
                return state.voltageTier();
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
                return state.spec().nominalWatts();
            }

            @Override
            public long currentLoadWatts() {
                return Math.round(state.lastSuppliedWatts());
            }

            @Override
            public SourcePriority priority() {
                return state.priority();
            }

            @Override
            public long availableWatts() {
                return Math.round(state.availableOutputWatts());
            }

            @Override
            public boolean supportsDroopSharing() {
                return false;
            }
        };
    }

    public BlockPos resolveRotorHubPos() {
        DirectionAxis facing = facingAxis();
        NodePos origin = PowerMultiblockManager.toNodePos(worldPosition);
        return PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.windTurbineRotorHubOffset(), facing)));
    }

    public boolean checkRotorClearance() {
        if (level == null || level.isClientSide()) {
            return true;
        }
        BlockState bs = getBlockState();
        Direction facing = bs.hasProperty(LargeWindTurbineControllerBlock.FACING)
                ? bs.getValue(LargeWindTurbineControllerBlock.FACING) : Direction.NORTH;
        Direction right = facing.getClockWise();
        BlockPos hub = resolveRotorHubPos();
        // 3x3x2 swept air volume immediately in front of the rotor hub.
        for (int depth = 1; depth <= 2; depth++) {
            BlockPos plane = hub.relative(facing, depth);
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    BlockPos check = plane.relative(right, dx).above(dy);
                    if (!level.isLoaded(check)) {
                        continue;
                    }
                    BlockState cs = level.getBlockState(check);
                    if (!cs.isAir() && !cs.canBeReplaced()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public void refreshWindFromWorld(long nowTick) {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockPos hub = resolveRotorHubPos();
        boolean hasSky = level.dimensionType().hasSkyLight() && level.canSeeSky(hub.above());
        boolean clear = checkRotorClearance();
        boolean raining = level.isRaining();
        boolean thundering = level.isThundering();
        double gust = SmallWindTurbineBlockEntity.deterministicGustFactor(nowTick, worldPosition, thundering);
        state.stepWind(hasSky, clear, hub.getY(), raining, thundering, gust);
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
        Direction facing = bs.hasProperty(LargeWindTurbineControllerBlock.FACING)
                ? bs.getValue(LargeWindTurbineControllerBlock.FACING) : Direction.NORTH;
        return PowerMultiblockManager.toDirectionAxis(facing);
    }

    @Override
    public void revalidateStructure() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirectionAxis facing = facingAxis();
        NodePos origin = PowerMultiblockManager.toNodePos(worldPosition);
        Function<NodePos, String> lookup = node -> {
            BlockPos bp = PowerMultiblockManager.toBlockPos(node);
            return BuiltInRegistries.BLOCK.getKey(level.getBlockState(bp).getBlock()).toString();
        };
        MultiblockValidationResult result = blueprint.validator().validate(blueprint.pattern(), origin, facing, lookup);
        BlockPos bushingPos = PowerMultiblockManager.toBlockPos(PowerMultiblockBlueprints.addOffset(
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.windTurbineGridBushingOffset(), facing)));
        boolean valid = result.valid();
        state.setFormed(valid);

        unbindStaleBushing(valid ? bushingPos : null);
        if (valid && level.getBlockEntity(bushingPos) instanceof TransformerBushingBlockEntity bushing) {
            bushing.bindController(worldPosition, TransformerBushingBlockEntity.BushingRole.WIND_TURBINE_GRID);
            boundGridBushing = bushingPos;
        }
        if (valid) {
            refreshWindFromWorld(level.getGameTime());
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

    private double effectiveHz() {
        double fallback = SwitchboardBlockEntity.currentGridFrequencyHz(50.0);
        return level != null ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), fallback) : fallback;
    }

    @Override
    public TelemetrySnapshot telemetry() {
        LockoutReason reason = state.lockoutReason();
        double volts = state.canOperate() && state.availableOutputWatts() > 0.0
                ? state.voltageTier().nominalVolts()
                : state.liveBusVolts();
        double watts = state.lastSuppliedWatts();
        double amps = volts > 0.0 ? watts / volts : 0.0;
        long cap = Math.max(1L, state.spec().nominalWatts());
        double loadPct = Math.min(100.0, watts / cap * 100.0);
        return new TelemetrySnapshot(
                volts, amps, watts, cap, effectiveHz(), loadPct, false,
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
                        : (!state.isRunning() ? "OFF"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path()
                        : (!state.isRotorClear() ? "OBSTRUCTED" : "ONLINE"))));
                String text = String.format(Locale.ROOT,
                        "[WIND %s] %.0f / %.0f W | %.1f RPM | H=%.1f | %.2f Hz | %s",
                        state.powerTier().code(), state.lastSuppliedWatts(),
                        (double) state.spec().nominalWatts(), state.rotorRpm(),
                        state.spec().inertia(), effectiveHz(), status);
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
        if (action == ToolAction.CONFIGURE) {
            if (context.level() != null && !context.level().isClientSide()) {
                revalidateStructure();
            }
            return InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    // ---- Commands ----

    public void setRunning(boolean running) {
        if (state.isRunning() != running) {
            state.setRunning(running);
            if (running && level != null && !level.isClientSide()) {
                refreshWindFromWorld(level.getGameTime());
            }
            markDirtyAndSync();
        }
    }

    public void setStormBrakeEnabled(boolean enabled) {
        if (state.isStormBrakeEnabled() != enabled) {
            state.setStormBrakeEnabled(enabled);
            if (level != null && !level.isClientSide()) {
                refreshWindFromWorld(level.getGameTime());
            }
            markDirtyAndSync();
        }
    }

    public void resetLockout() {
        if (state.clearLockout()) {
            if (level != null && !level.isClientSide()) {
                refreshWindFromWorld(level.getGameTime());
            }
            markDirtyAndSync();
        }
    }

    // ---- IScadaNode ----

    @Override
    public ScadaNodeSnapshot scadaSnapshot() {
        double volts = state.canOperate() && state.availableOutputWatts() > 0.0
                ? state.voltageTier().nominalVolts()
                : state.liveBusVolts();
        double watts = state.lastSuppliedWatts();
        double amps = volts > 0.0 ? watts / volts : 0.0;
        return new ScadaNodeSnapshot(
                new NodePos(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ()),
                ScadaDeviceKind.WIND_TURBINE,
                state.powerTier().tierLevel(),
                state.voltageTier(),
                state.isFormed(),
                state.canOperate(),
                state.isLotoLocked(),
                state.lockoutReason(),
                volts,
                amps,
                watts,
                state.spec().nominalWatts(),
                effectiveHz(),
                25.0,
                0.0,
                false,
                Map.of(
                        "running", Boolean.toString(state.isRunning()),
                        "stormBrake", Boolean.toString(state.isStormBrakeEnabled()),
                        "rotorClear", Boolean.toString(state.isRotorClear()),
                        "rpm", String.format(Locale.ROOT, "%.1f", state.rotorRpm())));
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
            case ScadaCommand.SetRenewableEnabled r -> {
                if (r.enabled() && !state.isFormed()) {
                    yield ScadaCommandResult.REJECTED_UNFORMED;
                }
                setRunning(r.enabled());
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.SetWindStormBrake b -> {
                setStormBrakeEnabled(b.enabled());
                yield ScadaCommandResult.APPLIED;
            }
            case ScadaCommand.ResetLockout ignored -> {
                resetLockout();
                yield ScadaCommandResult.APPLIED;
            }
            default -> ScadaCommandResult.UNSUPPORTED_COMMAND;
        };
    }

    // ---- Sync & Lifecycle ----

    public RenewableSyncPayload buildSyncPayload() {
        LockoutReason reason = state.lockoutReason();
        String lockoutPath = reason == null || reason == LockoutReason.NONE ? "" : reason.key().path();
        int hubY = resolveRotorHubPos().getY();
        return new RenewableSyncPayload(
                worldPosition,
                RenewableKind.LARGE_WIND,
                state.powerTier().tierLevel(),
                state.voltageTier().nominalVolts(),
                state.isFormed(),
                state.isRunning(),
                state.isStormBrakeEnabled(),
                state.isLotoLocked(),
                state.hasSkyAccess(),
                state.isRotorClear(),
                hubY,
                state.windFactor(),
                state.rotorRpm(),
                state.spec().nominalRpm(),
                state.spec().maxSafeRpm(),
                state.availableOutputWatts(),
                state.lastSuppliedWatts(),
                state.spec().nominalWatts(),
                state.spec().inertia(),
                state.liveBusVolts(),
                effectiveHz(),
                lockoutPath,
                state.visualState().ordinal());
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            BlockState current = getBlockState();
            if (current.getBlock() instanceof LargeWindTurbineControllerBlock) {
                BlockState updated = LargeWindTurbineControllerBlock.applyState(
                        current, state.isFormed(), state.visualState(), state.isLotoLocked());
                if (updated != current) {
                    level.setBlock(worldPosition, updated, Block.UPDATE_ALL);
                }
            }
            DirtyIndex.markDirty(level, worldPosition);
            if (level instanceof ServerLevel sl) {
                PacketDistributor.sendToPlayersTrackingChunk(sl, ChunkPos.containing(worldPosition), buildSyncPayload());
            }
        }
    }

    public void syncVisualAndClients() {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockState current = getBlockState();
        if (current.getBlock() instanceof LargeWindTurbineControllerBlock) {
            BlockState updated = LargeWindTurbineControllerBlock.applyState(
                    current, state.isFormed(), state.visualState(), state.isLotoLocked());
            if (updated != current) {
                level.setBlock(worldPosition, updated, Block.UPDATE_ALL);
            }
        }
        if (level instanceof ServerLevel sl) {
            PacketDistributor.sendToPlayersTrackingChunk(sl, ChunkPos.containing(worldPosition), buildSyncPayload());
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            PowerMultiblockManager.registerController(level, this);
            PowerProtectionRuntime.registerLargeWindTurbine(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState blockState) {
        if (level != null && !level.isClientSide()) {
            unbindStaleBushing(null);
            PowerMultiblockManager.unregisterController(level, pos);
            PowerProtectionRuntime.unregisterLargeWindTurbine(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, blockState);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            unbindStaleBushing(null);
            PowerMultiblockManager.unregisterController(level, worldPosition);
            PowerProtectionRuntime.unregisterLargeWindTurbine(level.dimension(), worldPosition.asLong());
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("running", state.isRunning());
        output.putBoolean("stormBrake", state.isStormBrakeEnabled());
        output.putBoolean("lotoLocked", state.isLotoLocked());
        if (state.lotoActorId() != null) {
            output.putString("lotoActor", state.lotoActorId().toString());
        }
        if (state.lockoutReason() != null && state.lockoutReason() != LockoutReason.NONE) {
            output.putString("lockout", state.lockoutReason().key().toString());
        }
        if (boundGridBushing != null) {
            output.putLong("boundBushing", boundGridBushing.asLong());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        state.setRunning(input.getBooleanOr("running", true));
        state.setStormBrakeEnabled(input.getBooleanOr("stormBrake", true));
        boolean loto = input.getBooleanOr("lotoLocked", false);
        UUID actor = null;
        String rawActor = input.getStringOr("lotoActor", "");
        if (!rawActor.isEmpty()) {
            try {
                actor = UUID.fromString(rawActor);
            } catch (IllegalArgumentException ignored) {
            }
        }
        state.setLotoLocked(loto, actor);
        String rawLockout = input.getStringOr("lockout", "");
        if (!rawLockout.isEmpty()) {
            try {
                LockoutReason resolved = LockoutReason.valueOf(
                        rawLockout.contains(":") ? rawLockout : PowerGridLockouts.NAMESPACE + ":" + rawLockout);
                state.setLockoutRaw(resolved == LockoutReason.NONE ? null : resolved);
            } catch (RuntimeException ignored) {
                state.setLockoutRaw(PowerGridLockouts.OVERSPEED_BRAKE);
            }
        } else {
            state.setLockoutRaw(null);
        }
        long packedBushing = input.getLongOr("boundBushing", Long.MIN_VALUE);
        this.boundGridBushing = packedBushing != Long.MIN_VALUE ? BlockPos.of(packedBushing) : null;
    }
}
