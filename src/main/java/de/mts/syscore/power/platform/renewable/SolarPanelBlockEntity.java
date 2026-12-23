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
import de.mts.syscore.power.core.renewable.SolarPanelState;
import de.mts.syscore.power.core.renewable.SolarTierSpec;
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

/** Block entity for T1..T4 solar panel modules (dedicated-server safe, zero client imports). */
public class SolarPanelBlockEntity extends BlockEntity
        implements IPowerEndpoint, ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode {

    private final SolarPanelState state;
    private boolean needsInitialRefresh = true;

    public SolarPanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, specOf(blockState));
    }

    public SolarPanelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState, SolarTierSpec spec) {
        super(type, pos, blockState);
        this.state = new SolarPanelState(spec);
    }

    public boolean consumeInitialRefresh() {
        if (!needsInitialRefresh) {
            return false;
        }
        needsInitialRefresh = false;
        return true;
    }

    private static SolarTierSpec specOf(BlockState bs) {
        return bs.getBlock() instanceof SolarPanelBlock b ? b.solarTierSpec() : SolarTierSpec.T1;
    }

    public SolarPanelState state() {
        return state;
    }

    public boolean isEnergized() {
        return state.isEnergized();
    }

    public void refreshEnvironmentFromWorld() {
        if (level == null || level.isClientSide()) {
            return;
        }
        boolean hasSky = level.dimensionType().hasSkyLight() && level.canSeeSky(worldPosition.above());
        double sunFactor = hasSky ? SolarTierSpec.computeSunFactorFromClockTicks(level.getDefaultClockTime()) : 0.0;
        boolean raining = level.isRaining();
        boolean thundering = level.isThundering();
        state.stepEnvironment(hasSky, sunFactor, raining, thundering, worldPosition.getY());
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
                return state.spec().peakWatts();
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
        return state.spec().peakWatts();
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
        long cap = Math.max(1L, state.spec().peakWatts());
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
                refreshEnvironmentFromWorld();
                LockoutReason reason = state.lockoutReason();
                String status = state.isLotoLocked() ? "LOTO"
                        : (!state.isFeedEnabled() ? "OFF"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path()
                        : (state.hasSkyAccess() ? "ONLINE" : "SHADED")));
                String text = String.format(Locale.ROOT,
                        "[PV T%d] %.0f / %.0f W (avail %.0f W) | %.0f%% | %.2f Hz | %s",
                        state.spec().solarTier(), state.lastSuppliedWatts(),
                        (double) state.spec().peakWatts(), state.availableOutputWatts(),
                        state.effectiveFactor() * 100.0, effectiveHz(), status);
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

    public void setFeedEnabled(boolean enabled) {
        if (state.isFeedEnabled() != enabled) {
            state.setFeedEnabled(enabled);
            if (enabled) {
                refreshEnvironmentFromWorld();
            }
            markDirtyAndSync();
        }
    }

    public void resetLockout() {
        if (state.clearLockout()) {
            refreshEnvironmentFromWorld();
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
                ScadaDeviceKind.SOLAR_PANEL,
                state.spec().solarTier(),
                state.voltageTier(),
                true,
                state.canOperate(),
                state.isLotoLocked(),
                state.lockoutReason(),
                volts,
                amps,
                watts,
                state.spec().peakWatts(),
                effectiveHz(),
                25.0,
                state.effectiveFactor(),
                false,
                Map.of(
                        "feedEnabled", Boolean.toString(state.isFeedEnabled()),
                        "hasSky", Boolean.toString(state.hasSkyAccess())));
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
                setFeedEnabled(r.enabled());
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
                RenewableKind.SOLAR_PANEL,
                state.spec().solarTier(),
                state.voltageTier().nominalVolts(),
                true,
                state.isFeedEnabled(),
                false,
                state.isLotoLocked(),
                state.hasSkyAccess(),
                true,
                worldPosition.getY(),
                state.effectiveFactor(),
                0.0,
                0.0,
                0.0,
                state.availableOutputWatts(),
                state.lastSuppliedWatts(),
                state.spec().peakWatts(),
                0.0,
                state.liveBusVolts(),
                effectiveHz(),
                lockoutPath,
                state.visualState().ordinal());
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            BlockState current = getBlockState();
            if (current.getBlock() instanceof SolarPanelBlock) {
                BlockState updated = SolarPanelBlock.applyVisualState(
                        current, state.visualState(), state.isLotoLocked());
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
        if (current.getBlock() instanceof SolarPanelBlock) {
            BlockState updated = SolarPanelBlock.applyVisualState(
                    current, state.visualState(), state.isLotoLocked());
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
            this.needsInitialRefresh = true;
            PowerProtectionRuntime.registerSolarPanel(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState blockState) {
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterSolarPanel(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, blockState);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterSolarPanel(level.dimension(), worldPosition.asLong());
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("feedEnabled", state.isFeedEnabled());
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
        state.setFeedEnabled(input.getBooleanOr("feedEnabled", true));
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
                state.setLockoutRaw(PowerGridLockouts.OVERLOAD_TRIP);
            }
        } else {
            state.setLockoutRaw(null);
        }
    }
}
