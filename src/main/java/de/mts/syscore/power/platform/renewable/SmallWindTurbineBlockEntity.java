package de.mts.syscore.power.platform.renewable;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.ILotoLockable;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.IPowerSource;
import de.mts.syscore.api.power.ITelemetryProvider;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.TelemetrySnapshot;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tool.IToolInteractable;
import de.mts.syscore.api.tool.ToolAction;
import de.mts.syscore.api.tool.ToolContext;
import de.mts.syscore.power.api.scada.IScadaNode;
import de.mts.syscore.power.api.scada.ScadaCommand;
import de.mts.syscore.power.api.scada.ScadaCommandResult;
import de.mts.syscore.power.api.scada.ScadaDeviceKind;
import de.mts.syscore.power.api.scada.ScadaNodeSnapshot;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.renewable.WindTurbineSpec;
import de.mts.syscore.power.core.renewable.WindTurbineState;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.network.RenewableKind;
import de.mts.syscore.power.platform.network.RenewableSyncPayload;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.registry.PowerGridToolActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

/** Block entity mounted exclusively on the {@code BASE} block of the 1x3x1 small vertical wind turbine. */
public class SmallWindTurbineBlockEntity extends BlockEntity
        implements IPowerEndpoint, ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode {

    private final WindTurbineState state = new WindTurbineState(WindTurbineSpec.smallVertical());
    private boolean needsInitialRefresh = true;

    public SmallWindTurbineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        super(type, pos, blockState);
    }

    public boolean consumeInitialRefresh() {
        if (!needsInitialRefresh) {
            return false;
        }
        needsInitialRefresh = false;
        return true;
    }

    public WindTurbineState state() {
        return state;
    }

    public boolean checkRotorClearance() {
        if (level == null || level.isClientSide()) {
            return true;
        }
        BlockState bs = getBlockState();
        Direction facing = bs.hasProperty(SmallWindTurbineBlock.FACING)
                ? bs.getValue(SmallWindTurbineBlock.FACING) : Direction.NORTH;
        Direction right = facing.getClockWise();
        BlockPos rotorPos = worldPosition.above(2);
        BlockPos planeCenter = rotorPos.relative(facing);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                BlockPos check = planeCenter.relative(right, dx).above(dy);
                if (!level.isLoaded(check)) {
                    continue;
                }
                BlockState cs = level.getBlockState(check);
                if (!cs.isAir() && !cs.canBeReplaced()) {
                    return false;
                }
            }
        }
        return true;
    }

    public void refreshWindFromWorld(long nowTick) {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockPos skyCheckPos = worldPosition.above(3);
        boolean hasSky = level.dimensionType().hasSkyLight() && level.canSeeSky(skyCheckPos);
        boolean clear = checkRotorClearance();
        boolean raining = level.isRaining();
        boolean thundering = level.isThundering();
        double gust = deterministicGustFactor(nowTick, worldPosition, thundering);
        state.stepWind(hasSky, clear, worldPosition.above(2).getY(), raining, thundering, gust);
    }

    public static double deterministicGustFactor(long nowTick, BlockPos pos, boolean thundering) {
        double phase = (nowTick * 0.045) + (pos.getX() * 0.13) + (pos.getZ() * 0.17);
        double amp = thundering ? 0.18 : 0.08;
        return 1.0 + Math.sin(phase) * amp;
    }

    public IPowerSource asPowerSource() {
        return new IPowerSource() {
            @Override
            public VoltageTier voltageTier() {
                return state.voltageTier();
            }

            @Override
            public boolean canConnect(Direction side) {
                return side != Direction.UP;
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

    // ---- IPowerEndpoint ----

    @Override
    public VoltageTier voltageTier() {
        return state.voltageTier();
    }

    @Override
    public boolean canConnect(Direction side) {
        return side != Direction.UP;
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
        return action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.DIAGNOSTIC_MEASURE
                || action == PowerGridToolActions.CLAMP_MEASURE;
    }

    @Override
    public int priority(ToolAction action) {
        return 0;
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
                        : (!state.isRunning() ? "OFF"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path()
                        : (!state.isRotorClear() ? "OBSTRUCTED" : "ONLINE")));
                String text = String.format(Locale.ROOT,
                        "[WIND PT1] %.0f / %.0f W | %.1f RPM | Brake %s | %.2f Hz | %s",
                        state.lastSuppliedWatts(), (double) state.spec().nominalWatts(),
                        state.rotorRpm(), state.isStormBrakeEnabled() ? "ON" : "OFF",
                        effectiveHz(), status);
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
        return new RenewableSyncPayload(
                worldPosition,
                RenewableKind.SMALL_WIND,
                state.powerTier().tierLevel(),
                state.voltageTier().nominalVolts(),
                state.isFormed(),
                state.isRunning(),
                state.isStormBrakeEnabled(),
                state.isLotoLocked(),
                state.hasSkyAccess(),
                state.isRotorClear(),
                worldPosition.above(2).getY(),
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
            syncCompoundVisuals();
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
        syncCompoundVisuals();
        if (level instanceof ServerLevel sl) {
            PacketDistributor.sendToPlayersTrackingChunk(sl, ChunkPos.containing(worldPosition), buildSyncPayload());
        }
    }

    private void syncCompoundVisuals() {
        if (level == null) {
            return;
        }
        for (int dy = 0; dy <= 2; dy++) {
            BlockPos p = worldPosition.above(dy);
            if (!level.isLoaded(p)) {
                continue;
            }
            BlockState current = level.getBlockState(p);
            if (current.getBlock() instanceof SmallWindTurbineBlock) {
                BlockState updated = SmallWindTurbineBlock.applyVisualState(
                        current, state.visualState(), state.isLotoLocked());
                if (updated != current) {
                    level.setBlock(p, updated, Block.UPDATE_ALL);
                }
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            this.needsInitialRefresh = true;
            PowerProtectionRuntime.registerSmallWindTurbine(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState blockState) {
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterSmallWindTurbine(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, blockState);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterSmallWindTurbine(level.dimension(), worldPosition.asLong());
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
    }
}
