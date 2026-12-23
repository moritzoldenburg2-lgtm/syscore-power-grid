package de.mts.syscore.power.platform.storage;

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
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.core.storage.EnergyStorageState;
import de.mts.syscore.power.core.storage.StorageFamily;
import de.mts.syscore.power.core.storage.StorageMediumRequirement;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.core.storage.StorageSpec;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.platform.network.EnergyStorageSyncPayload;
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

/** Block entity for UPS, 48V exotic UPS, battery cabinets, BESS controllers, and SMES controllers. */
public class EnergyStorageBlockEntity extends BlockEntity
        implements IPowerEndpoint, ILotoLockable, ITelemetryProvider, IToolInteractable, IScadaNode,
        PowerMultiblockManager.IMultiblockController {

    private final EnergyStorageState state;
    @Nullable
    private final IMultiblockBlueprint blueprint;
    @Nullable
    private BlockPos boundGridBushing;
    @Nullable
    private BlockPos coupledLocalSwitchboardPos;

    private final SnapshotJournal<Integer> mediumJournal = new SnapshotJournal<>() {
        @Override
        protected Integer createSnapshot() {
            return state.mediumAmountMb();
        }

        @Override
        protected void revertToSnapshot(Integer snapshot) {
            state.setMediumAmountMb(snapshot);
        }

        @Override
        protected void onRootCommit(Integer originalState) {
            if (originalState == null || originalState != state.mediumAmountMb()) {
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
            if (index != 0 || state.mediumAmountMb() <= 0) {
                return FluidResource.EMPTY;
            }
            Fluid f = expectedMediumFluid();
            return f == null ? FluidResource.EMPTY : FluidResource.of(f);
        }

        @Override
        public long getAmountAsLong(int index) {
            return index == 0 ? state.mediumAmountMb() : 0L;
        }

        @Override
        public long getCapacityAsLong(int index, FluidResource resource) {
            return index == 0 ? state.spec().mediumCapacityMb() : 0L;
        }

        @Override
        public boolean isValid(int index, FluidResource resource) {
            if (index != 0 || resource == null || resource.isEmpty()) {
                return false;
            }
            Fluid expected = expectedMediumFluid();
            return expected != null && resource.getFluid() == expected;
        }

        @Override
        public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (!isValid(index, resource) || amount <= 0 || state.spec().mediumCapacityMb() <= 0) {
                return 0;
            }
            int accepted = Math.min(amount, state.spec().mediumCapacityMb() - state.mediumAmountMb());
            if (accepted <= 0) {
                return 0;
            }
            mediumJournal.updateSnapshots(transaction);
            state.addMediumMb(accepted);
            return accepted;
        }

        @Override
        public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
            if (index != 0 || amount <= 0 || state.mediumAmountMb() <= 0) {
                return 0;
            }
            Fluid expected = expectedMediumFluid();
            if (expected == null || resource == null || resource.getFluid() != expected) {
                return 0;
            }
            int drained = Math.min(amount, state.mediumAmountMb());
            if (drained <= 0) {
                return 0;
            }
            mediumJournal.updateSnapshots(transaction);
            state.drainMediumMb(drained);
            return drained;
        }
    };

    public EnergyStorageBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState) {
        this(type, pos, blockState, familyOf(blockState), tierOf(blockState));
    }

    public EnergyStorageBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState,
                                    StorageFamily family, IPowerTier tier) {
        super(type, pos, blockState);
        StorageSpec spec = specFor(family, tier);
        this.state = new EnergyStorageState(spec);
        this.blueprint = switch (family) {
            case BESS_MULTIBLOCK -> PowerMultiblockBlueprints.bess(tier.tierLevel());
            case SMES_MULTIBLOCK -> PowerMultiblockBlueprints.smes(tier.tierLevel());
            default -> null;
        };
    }

    private static StorageFamily familyOf(BlockState bs) {
        return bs.getBlock() instanceof EnergyStorageBlock b ? b.family() : StorageFamily.ONLINE_UPS_230V;
    }

    private static IPowerTier tierOf(BlockState bs) {
        return bs.getBlock() instanceof EnergyStorageBlock b ? b.tier() : PowerTiers.PT1;
    }

    private static StorageSpec specFor(StorageFamily family, IPowerTier tier) {
        return switch (family) {
            case ONLINE_UPS_230V -> StorageSpec.onlineUps230v();
            case EXOTIC_UPS_48V -> StorageSpec.exoticUps48v();
            case CABINET_BATTERY -> StorageSpec.cabinetBattery(tier);
            case BESS_MULTIBLOCK -> StorageSpec.bess(tier);
            case SMES_MULTIBLOCK -> StorageSpec.smes(tier);
        };
    }

    public EnergyStorageState state() {
        return state;
    }

    public @Nullable BlockPos boundGridBushingPos() {
        return boundGridBushing;
    }

    public @Nullable BlockPos coupledLocalSwitchboardPos() {
        return coupledLocalSwitchboardPos;
    }

    public @Nullable Fluid expectedMediumFluid() {
        StorageMediumRequirement req = state.spec().medium();
        if (!req.isRequired()) {
            return null;
        }
        PowerFluids.Entry entry = PowerFluids.entries().get(req.fluidPath());
        return entry == null ? null : entry.source().get();
    }

    public @Nullable ResourceHandler<FluidResource> fluidHandler(@Nullable Direction side) {
        return state.spec().medium().isRequired() ? fluidHandler : null;
    }

    public boolean isEnergized() {
        return state.isEnergized();
    }

    /**
     * Checks direct adjacent switchboards for local clamp coupling:
     * <ul>
     *   <li>{@link StorageFamily#EXOTIC_UPS_48V}: strictly requires an adjacent conducting PT1 (230V)
     *       switchboard with {@link TerminalModuleKind#EXOTIC_48V_CONVERTER_CLAMP}.</li>
     *   <li>{@link StorageFamily#ONLINE_UPS_230V}: tracks presence of {@link TerminalModuleKind#IT_UPS_FEED_CLAMP}
     *       on adjacent 230V switchboards.</li>
     * </ul>
     */
    public void refreshLocalClampCoupling() {
        if (level == null || level.isClientSide()) {
            return;
        }
        StorageFamily fam = state.spec().family();
        if (fam == StorageFamily.EXOTIC_UPS_48V) {
            BlockPos found = null;
            for (Direction dir : Direction.values()) {
                BlockPos nb = worldPosition.relative(dir);
                if (!level.isLoaded(nb)) {
                    continue;
                }
                if (level.getBlockEntity(nb) instanceof SwitchboardBlockEntity sb
                        && sb.bay().tierLevel() == 1
                        && sb.bay().isConducting()
                        && sb.bay().hasModule(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP)) {
                    found = nb.immutable();
                    break;
                }
            }
            this.coupledLocalSwitchboardPos = found;
            state.setLocalClampCoupled(found != null);
        } else if (fam == StorageFamily.ONLINE_UPS_230V) {
            boolean foundIt = false;
            for (Direction dir : Direction.values()) {
                BlockPos nb = worldPosition.relative(dir);
                if (!level.isLoaded(nb)) {
                    continue;
                }
                if (level.getBlockEntity(nb) instanceof SwitchboardBlockEntity sb
                        && sb.bay().tierLevel() == 1
                        && sb.bay().hasModule(TerminalModuleKind.IT_UPS_FEED_CLAMP)) {
                    foundIt = true;
                    break;
                }
            }
            state.setPreferredItClampPresent(foundIt);
        }
    }

    /** Returns null for {@link StorageFamily#EXOTIC_UPS_48V} (no 48V cable network). */
    public @Nullable IPowerEndpoint asCableEndpoint() {
        if (state.spec().family().isLocalClampOnly() || state.spec().family().isMultiblock()) {
            return null;
        }
        return this;
    }

    /** Returns null for {@link StorageFamily#EXOTIC_UPS_48V} (no 48V cable network). */
    public @Nullable IPowerSource asPowerSource() {
        if (state.spec().family().isLocalClampOnly()) {
            return null;
        }
        return new IPowerSource() {
            @Override
            public VoltageTier voltageTier() {
                return state.gridVoltage();
            }

            @Override
            public boolean canConnect(Direction side) {
                return !state.spec().family().isLocalClampOnly();
            }

            @Override
            public boolean isConducting() {
                return state.canDischarge();
            }

            @Override
            public long maxRatedWatts() {
                return state.spec().maxDischargeWatts();
            }

            @Override
            public long currentLoadWatts() {
                return Math.round(state.lastDischargeWatts());
            }

            @Override
            public SourcePriority priority() {
                return state.spec().dischargePriority();
            }

            @Override
            public long availableWatts() {
                return Math.round(state.availableDischargeWatts());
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
        return state.gridVoltage();
    }

    @Override
    public boolean canConnect(Direction side) {
        return !state.spec().family().isLocalClampOnly() && !state.spec().family().isMultiblock();
    }

    @Override
    public boolean isConducting() {
        return state.canOperate();
    }

    @Override
    public long maxRatedWatts() {
        return Math.max(state.spec().maxChargeWatts(), state.spec().maxDischargeWatts());
    }

    @Override
    public long currentLoadWatts() {
        return Math.round(Math.max(state.lastChargeWatts(), state.lastDischargeWatts()));
    }

    // ---- IMultiblockController ----

    @Override
    public BlockPos controllerPos() {
        return worldPosition;
    }

    @Override
    public MultiblockPattern pattern() {
        return blueprint != null ? blueprint.pattern()
                : PowerMultiblockBlueprints.bess(4).pattern();
    }

    @Override
    public DirectionAxis facingAxis() {
        BlockState bs = getBlockState();
        Direction facing = bs.hasProperty(EnergyStorageBlock.FACING)
                ? bs.getValue(EnergyStorageBlock.FACING) : Direction.NORTH;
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
                origin, MultiblockPattern.rotateOffset(PowerMultiblockBlueprints.storageGridBushingOffset(), facing)));
        boolean valid = result.valid();
        state.setFormed(valid);

        unbindStaleBushing(valid ? bushingPos : null);
        if (valid && level.getBlockEntity(bushingPos) instanceof TransformerBushingBlockEntity bushing) {
            bushing.bindController(worldPosition, TransformerBushingBlockEntity.BushingRole.STORAGE_GRID);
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
        double activeWatts = Math.max(state.lastChargeWatts(), state.lastDischargeWatts());
        double volts = state.liveBusVolts();
        double amps = volts > 0.0 ? activeWatts / volts : 0.0;
        long cap = Math.max(1L, maxRatedWatts());
        double loadPct = Math.min(100.0, activeWatts / cap * 100.0);
        double hz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(),
                SwitchboardBlockEntity.currentGridFrequencyHz(50.0))
                : 50.0;
        return new TelemetrySnapshot(
                volts, amps, activeWatts, cap, hz, loadPct, false,
                reason == null ? LockoutReason.NONE : reason);
    }

    // ---- IToolInteractable ----

    @Override
    public boolean supports(ToolAction action) {
        return action == ToolAction.CONFIGURE
                || action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.DIAGNOSTIC_MEASURE
                || action == PowerGridToolActions.BATTERY_ANALYSE;
    }

    @Override
    public int priority(ToolAction action) {
        return action == ToolAction.CONFIGURE ? 10 : 0;
    }

    @Override
    public InteractionResult onToolAction(ToolContext context) {
        ToolAction action = context.action();
        if (action == ToolAction.DIAGNOSTIC_MEASURE || action == PowerGridToolActions.BATTERY_ANALYSE) {
            if (context.level() != null && context.level().isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (context.player() != null) {
                LockoutReason reason = state.lockoutReason();
                String status = state.isLotoLocked() ? "LOTO"
                        : (!state.isFormed() ? "UNFORMED"
                        : (reason != null && reason != LockoutReason.NONE ? "LOCKOUT:" + reason.key().path()
                        : (state.spec().family().isLocalClampOnly() && !state.isLocalClampCoupled() ? "NO_CLAMP" : "OK")));
                double wh = (double) state.storedWt() / StorageSpec.WATT_TICKS_PER_WH;
                double capWh = state.spec().capacityWh();
                String text = String.format(Locale.ROOT,
                        "[%s] SoC %.1f%% (%.1f/%.0f Wh) | In %.0f W Out %.0f W | %.1f C | %s",
                        state.tier().code(), state.socPercent(), wh, capWh,
                        state.lastChargeWatts(), state.lastDischargeWatts(),
                        state.tempC(), status);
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

    public void setMode(StorageMode mode) {
        state.setMode(mode);
        markDirtyAndSync();
    }

    public void resetLockout() {
        if (state.clearLockout()) {
            markDirtyAndSync();
        }
    }

    public void addMediumMb(int amountMb) {
        if (state.addMediumMb(amountMb) > 0) {
            markDirtyAndSync();
        }
    }

    public void drainMediumMb(int amountMb) {
        if (state.drainMediumMb(amountMb) > 0) {
            markDirtyAndSync();
        }
    }

    // ---- IScadaNode ----

    @Override
    public ScadaNodeSnapshot scadaSnapshot() {
        double volts = state.liveBusVolts();
        double watts = state.lastDischargeWatts() > 0.0 ? state.lastDischargeWatts() : -state.lastChargeWatts();
        double amps = volts > 0.0 ? Math.abs(watts) / volts : 0.0;
        double hz = level != null
                ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), SwitchboardBlockEntity.currentGridFrequencyHz(50.0))
                : 50.0;
        return new ScadaNodeSnapshot(
                new NodePos(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ()),
                ScadaDeviceKind.ENERGY_STORAGE,
                state.tier().tierLevel(),
                state.gridVoltage(),
                state.isFormed(),
                state.isEnergized(),
                state.isLotoLocked(),
                state.lockoutReason(),
                volts,
                amps,
                watts,
                state.spec().maxDischargeWatts(),
                hz,
                state.tempC(),
                state.socFraction(),
                false,
                Map.of(
                        "family", state.spec().family().name(),
                        "mode", state.mode().name(),
                        "storedWt", Long.toString(state.storedWt())));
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
            case ScadaCommand.SetStorageMode m -> {
                if (m.modeName() == null) {
                    yield ScadaCommandResult.REJECTED_INVALID_ARGUMENT;
                }
                try {
                    StorageMode mode = StorageMode.valueOf(m.modeName().trim().toUpperCase(Locale.ROOT));
                    setMode(mode);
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
        output.putString("mode", state.mode().name());
        output.putLong("storedWt", state.storedWt());
        output.putInt("mediumMb", state.mediumAmountMb());
        output.putDouble("tempC", state.tempC());
        output.putBoolean("loto", state.isLotoLocked());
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
                state.setMode(StorageMode.valueOf(s));
            } catch (IllegalArgumentException ignored) {
            }
        });
        state.setStoredWt(input.getLongOr("storedWt", 0L));
        state.setMediumAmountMb(input.getIntOr("mediumMb", 0));
        state.setTempC(input.getDoubleOr("tempC", EnergyStorageState.AMBIENT_TEMP_C));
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
    }

    // ---- Lifecycle ----

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            if (blueprint != null) {
                PowerMultiblockManager.registerController(level, this);
            }
            refreshLocalClampCoupling();
            PowerProtectionRuntime.registerStorage(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            unbindStaleBushing(null);
            if (blueprint != null) {
                PowerMultiblockManager.unregisterController(level, pos);
            }
            PowerProtectionRuntime.unregisterStorage(level.dimension(), pos.asLong());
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
            PowerProtectionRuntime.unregisterStorage(level.dimension(), worldPosition.asLong());
        }
    }

    // ---- Sync ----

    public EnergyStorageSyncPayload buildSyncPayload() {
        LockoutReason reason = state.lockoutReason();
        return new EnergyStorageSyncPayload(
                worldPosition,
                state.spec().family().ordinal(),
                state.tier().tierLevel(),
                state.gridVoltage().toCode(),
                state.isFormed(),
                state.isLotoLocked(),
                state.isLocalClampCoupled(),
                state.mode().ordinal(),
                state.visualState().ordinal(),
                state.socLevel(),
                state.storedWt(),
                state.spec().capacityWt(),
                state.spec().maxChargeWatts(),
                state.spec().maxDischargeWatts(),
                state.lastChargeWatts(),
                state.lastDischargeWatts(),
                state.spec().roundTripEfficiency(),
                state.tempC(),
                state.mediumAmountMb(),
                state.spec().mediumCapacityMb(),
                state.spec().minRequiredMediumMb(),
                state.spec().medium().fluidPath(),
                state.estimatedRemainingTicks(),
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
        if (bs.getBlock() instanceof EnergyStorageBlock) {
            BlockState updated = EnergyStorageBlock.applyState(
                    bs, state.isFormed(), state.visualState(), state.isLotoLocked(), state.socLevel());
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
