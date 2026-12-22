package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.ILotoLockable;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.ITelemetryProvider;
import de.mts.syscore.api.power.TelemetrySnapshot;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.api.tool.IToolInteractable;
import de.mts.syscore.api.tool.ToolAction;
import de.mts.syscore.api.tool.ToolContext;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Block entity of a switchboard cabinet: holds the pure-Java {@link CabinetBayState},
 * the installed terminal modules and exposes the SysCore capabilities
 * (POWER_ENDPOINT, LOTO_LOCKABLE, TELEMETRY_PROVIDER, TOOL_INTERACTABLE).
 *
 * <p>Every state, breaker, LOTO or terminal change marks the grid dirty via
 * {@link DirtyIndex}.
 */
public class SwitchboardBlockEntity extends BlockEntity implements IPowerEndpoint, ILotoLockable,
        ITelemetryProvider, IToolInteractable {

    /** Number of terminal module slots per bay. */
    public static final int SLOT_COUNT = 4;

    private final CabinetBayState bay;
    private final List<TerminalModuleKind> installedModules = new ArrayList<>();

    /** Live telemetry values fed by the grid solver each tick. */
    private double liveVolts;
    private double liveAmps;
    private double liveWatts;
    private boolean n1Redundant;
    private boolean contentsDropped;

    /**
     * Grid frequency hook: the platform grid solver publishes the solved
     * frequency (via {@code IGridFrequencyProvider}) once per tick.
     * {@code null} or {@code NaN} falls back to nominal 50.0 Hz.
     */
    private static volatile Double gridFrequencyHz;

    /** Platform hook: publishes the solved grid frequency to all bays. */
    public static void setGridFrequencyHz(double hz) {
        gridFrequencyHz = hz;
    }

    private static double currentGridFrequencyHz() {
        return currentGridFrequencyHz(50.0);
    }

    /** Frequency with an explicit fallback (used by the protection runtime). */
    public static double currentGridFrequencyHz(double fallbackHz) {
        Double hz = gridFrequencyHz;
        return hz == null || hz.isNaN() ? fallbackHz : hz;
    }

    public SwitchboardBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                                       de.mts.syscore.api.tier.IPowerTier tier) {
        super(type, pos, state);
        this.bay = new CabinetBayState(tier);
    }

    /** Supplier-compatible constructor: derives the tier from the block state. */
    public SwitchboardBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        this(type, pos, state, tierOf(state));
    }

    /**
     * BlockEntityType supplier factory: MC 26.1.2 requires the
     * {@code (BlockPos, BlockState) -> BlockEntity} shape, so the type holder is
     * resolved lazily inside the lambda (never at class load time).
     */
    public static net.minecraft.world.level.block.entity.BlockEntityType.BlockEntitySupplier<SwitchboardBlockEntity> newSupplier() {
        return (pos, state) -> new SwitchboardBlockEntity(
                de.mts.syscore.power.registry.PowerBlocks.SWITCHBOARD_BE.get(), pos, state);
    }

    private static de.mts.syscore.api.tier.IPowerTier tierOf(BlockState state) {
        if (state.getBlock() instanceof SwitchboardBlock block) {
            return block.tier();
        }
        return PowerTiers.PT1;
    }

    public CabinetBayState bay() {
        return bay;
    }

    public List<TerminalModuleKind> installedModules() {
        return List.copyOf(installedModules);
    }

    // ---- terminal modules ----

    /**
     * Installs a terminal module into the bay (hard compatibility check).
     *
     * @return true if installed
     */
    public boolean installModule(TerminalModuleKind kind) {
        return installModuleWithResult(kind).isSuccess();
    }

    /**
     * Installs a terminal module and reports the exact rejection reason.
     * On success the block entity is marked dirty and a fresh sync payload is sent.
     */
    public de.mts.syscore.power.core.cabinet.InstallResult installModuleWithResult(TerminalModuleKind kind) {
        if (installedModules.size() >= SLOT_COUNT) {
            return de.mts.syscore.power.core.cabinet.InstallResult.MODULE_FULL;
        }
        de.mts.syscore.power.core.cabinet.InstallResult result = bay.installModuleWithResult(kind);
        if (!result.isSuccess()) {
            return result;
        }
        installedModules.add(kind);
        markDirtyAndSync();
        return de.mts.syscore.power.core.cabinet.InstallResult.OK;
    }

    /** Removes a terminal module. */
    public boolean removeModule(TerminalModuleKind kind) {
        if (bay.removeModule(kind)) {
            installedModules.remove(kind);
            markDirtyAndSync();
            return true;
        }
        return false;
    }

    // ---- IPowerEndpoint ----

    @Override
    public VoltageTier voltageTier() {
        return bay.tier().defaultVoltage();
    }

    @Override
    public boolean canConnect(Direction side) {
        return true;
    }

    @Override
    public boolean isConducting() {
        return bay.isConducting();
    }

    @Override
    public long maxRatedWatts() {
        return bay.tier().nominalWatts();
    }

    @Override
    public long currentLoadWatts() {
        return (long) liveWatts;
    }

    // ---- ILotoLockable ----

    @Override
    public boolean isLotoLocked() {
        return bay.isLotoLocked();
    }

    @Override
    public boolean setLotoLocked(boolean locked, @Nullable UUID actorId) {
        boolean ok = bay.setLotoLocked(locked, actorId);
        if (ok) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playLotoLatch(level, worldPosition, locked);
            markDirtyAndSync();
        }
        return ok;
    }

    private double effectiveGridFrequencyHz() {
        double fallback = currentGridFrequencyHz(50.0);
        return level != null ? PowerProtectionRuntime.gridFrequencyHz(level.dimension(), fallback) : fallback;
    }

    // ---- ITelemetryProvider ----

    @Override
    public TelemetrySnapshot telemetry() {
        LockoutReason reason = bay.lockoutReason();
        return new TelemetrySnapshot(
                liveVolts,
                liveAmps,
                liveWatts,
                bay.wattTripLimit(),
                effectiveGridFrequencyHz(),
                bay.wattTripLimit() <= 0 ? 0.0 : Math.min(100.0, liveWatts / bay.wattTripLimit() * 100.0),
                n1Redundant,
                reason == null ? LockoutReason.NONE : reason);
    }

    // ---- IToolInteractable ----

    @Override
    public boolean supports(ToolAction action) {
        return action == ToolAction.CONFIGURE
                || action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.WRENCH_DISMANTLE
                || action == ToolAction.DIAGNOSTIC_MEASURE
                || action == de.mts.syscore.power.registry.PowerGridToolActions.CLAMP_MEASURE;
    }

    @Override
    public int priority(ToolAction action) {
        return action == ToolAction.CONFIGURE ? 10 : 0;
    }

    @Override
    public InteractionResult onToolAction(ToolContext context) {
        if (context.action() == ToolAction.DIAGNOSTIC_MEASURE
                || context.action() == de.mts.syscore.power.registry.PowerGridToolActions.CLAMP_MEASURE) {
            if (context.level() != null && context.level().isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (context.player() != null) {
                LockoutReason reason = bay.lockoutReason();
                String statusBadge = bay.isLotoLocked()
                        ? "LOTO"
                        : (reason != null && reason != LockoutReason.NONE
                                ? "LOCKOUT:" + reason.key().path()
                                : "OK");
                String n1Badge = n1Redundant ? "N-1:OK" : "N-1:RADIAL";
                String line = String.format(
                        java.util.Locale.ROOT,
                        "[%s] %.1f V | %.2f A | %.0f / %d W | %.2f Hz | %s | %s",
                        bay.tier().code(),
                        liveVolts,
                        liveAmps,
                        liveWatts,
                        bay.wattTripLimit(),
                        effectiveGridFrequencyHz(),
                        n1Badge,
                        statusBadge);
                net.minecraft.network.chat.Component msg = net.minecraft.network.chat.Component.literal(line);
                if (context.player() instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                    serverPlayer.sendOverlayMessage(msg);
                } else {
                    context.player().sendSystemMessage(msg);
                }
            }
            return InteractionResult.SUCCESS_SERVER;
        }
        if (context.action() == ToolAction.LOTO_TOGGLE) {
            setLotoLocked(!bay.isLotoLocked(),
                    context.player() != null ? context.player().getUUID() : null);
            return InteractionResult.SUCCESS_SERVER;
        }
        if (context.action() == ToolAction.CONFIGURE) {
            return InteractionResult.PASS;
        }
        if (context.action() == ToolAction.WRENCH_DISMANTLE
                && context.player() != null && context.player().isShiftKeyDown()) {
            // Shift + wrench: first demount a mounted LV door (drop the door item),
            // then let the cabinet itself be dismantled.
            if (bay.doorVariant() != DoorVariant.NONE) {
                DoorVariant variant = bay.doorVariant();
                setDoor(DoorVariant.NONE, false);
                if (level != null && !level.isClientSide()) {
                    net.minecraft.world.item.Item doorItem = switch (variant) {
                        case SOLID -> de.mts.syscore.power.registry.PowerItems.DOOR_SMALL_SOLID.get();
                        case WINDOWED -> de.mts.syscore.power.registry.PowerItems.DOOR_SMALL_WINDOWED.get();
                        case NONE -> null;
                    };
                    if (doorItem != null) {
                        net.minecraft.world.Containers.dropItemStack(
                                level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                                new net.minecraft.world.item.ItemStack(doorItem));
                    }
                }
                return InteractionResult.SUCCESS_SERVER;
            }
        }
        return InteractionResult.PASS;
    }

    // ---- breaker / configuration commands (server side) ----

    /** Closes the breaker; respects door protection and LOTO. */
    public boolean closeBreaker() {
        if (bay.isDoorBlocking()) {
            return false;
        }
        boolean ok = bay.closeBreaker();
        if (ok) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playBreakerToggle(
                    level, worldPosition, bay.tierLevel() >= 4);
            markDirtyAndSync();
        }
        return ok;
    }

    /** Opens the breaker; respects door protection. */
    public boolean openBreaker() {
        if (bay.isDoorBlocking()) {
            return false;
        }
        bay.openBreaker();
        de.mts.syscore.power.platform.effects.PowerEffectsHelper.playBreakerToggle(
                level, worldPosition, bay.tierLevel() >= 4);
        markDirtyAndSync();
        return true;
    }

    /** Resets a trip; respects door protection and LOTO. */
    public boolean resetTrip() {
        if (bay.isDoorBlocking()) {
            return false;
        }
        boolean ok = bay.resetTrip();
        if (ok) {
            bay.clearLockout();
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playBreakerToggle(
                    level, worldPosition, bay.tierLevel() >= 4);
            markDirtyAndSync();
        }
        return ok;
    }

    /** Sets the role and syncs. */
    public void setRole(CabinetRole role) {
        bay.setRole(role);
        markDirtyAndSync();
    }

    /** Sets the watt trip limit and syncs. */
    public void setWattTripLimit(long limit) {
        bay.setWattTripLimit(limit);
        markDirtyAndSync();
    }

    /** Sets the UFLS priority and syncs. */
    public void setUflsPriority(UflsPriority priority) {
        bay.setUflsPriority(priority);
        markDirtyAndSync();
    }

    /** Sets the door variant/open state (LV cabinets) and syncs. */
    public void setDoor(DoorVariant variant, boolean open) {
        boolean wasOpen = bay.isDoorOpen();
        DoorVariant prevVariant = bay.doorVariant();
        bay.setDoorVariant(variant);
        bay.setDoorOpen(open);
        if (variant != DoorVariant.NONE && (wasOpen != open || prevVariant == DoorVariant.NONE)) {
            de.mts.syscore.power.platform.effects.PowerEffectsHelper.playDoorToggle(level, worldPosition, open);
        }
        markDirtyAndSync();
    }

    /** Applies a protection lockout and syncs. */
    public void applyLockout(LockoutReason reason) {
        bay.applyLockout(reason);
        markDirtyAndSync();
    }

    /** Clears the lockout and syncs. */
    public void clearLockout() {
        bay.clearLockout();
        markDirtyAndSync();
    }

    // ---- telemetry feed (called by the grid solver) ----

    /** Feeds live telemetry values into the bay. */
    public void feedTelemetry(double volts, double amps, double watts, boolean n1Redundant) {
        this.liveVolts = volts;
        this.liveAmps = amps;
        this.liveWatts = watts;
        this.n1Redundant = n1Redundant;
    }

    // ---- persistence (MC 26.1.2 ValueInput/ValueOutput) ----

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("tierLevel", bay.tierLevel());
        output.putString("role", bay.role().name());
        output.putString("breaker", bay.breakerPosition().name());
        output.putBoolean("loto", bay.isLotoLocked());
        output.putLong("wattTripLimit", bay.wattTripLimit());
        output.putString("ufls", bay.uflsPriority().name());
        output.putString("door", bay.doorVariant().name());
        output.putBoolean("doorOpen", bay.isDoorOpen());
        // Lockout reason travels as its stable wire key (null-safe: bay.lockoutReason() may be null).
        LockoutReason lockoutReason = bay.lockoutReason();
        if (lockoutReason != null) {
            output.putString("lockoutReason", lockoutReason.key().toString());
        }
        // LOTO actor travels as an optional UUID (ValueOutput has no putUUID in MC 26.1.2;
        // UUIDs are stored via the Codec.STRING channel).
        UUID lotoActor = bay.lotoActorId();
        if (lotoActor != null) {
            output.store("lotoActor", com.mojang.serialization.Codec.STRING, lotoActor.toString());
        }
        var moduleList = output.list("modules", com.mojang.serialization.Codec.STRING);
        for (TerminalModuleKind kind : installedModules) {
            moduleList.add(kind.name());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        // Idempotent loads: clear both module lists BEFORE re-applying the saved list,
        // otherwise repeated loads would create duplicates.
        installedModules.clear();
        for (TerminalModuleKind kind : List.copyOf(bay.modules())) {
            bay.removeModule(kind);
        }
        // Role / limits
        input.getString("role").ifPresent(s -> bay.setRole(CabinetRole.valueOf(s)));
        long limit = input.getLongOr("wattTripLimit", bay.wattTripLimit());
        if (limit > 0) {
            bay.setWattTripLimit(limit);
        }
        input.getString("ufls").ifPresent(s -> bay.setUflsPriority(UflsPriority.valueOf(s)));
        input.getString("door").ifPresent(s -> bay.setDoorVariant(DoorVariant.valueOf(s)));
        bay.setDoorOpen(input.getBooleanOr("doorOpen", false));
        // LOTO BEFORE breaker restore: locking forces the breaker open and blocks closing.
        if (input.getBooleanOr("loto", false)) {
            UUID actorId = input.getString("lotoActor")
                    .flatMap(s -> {
                        try {
                            return java.util.Optional.of(UUID.fromString(s));
                        } catch (IllegalArgumentException e) {
                            return java.util.Optional.<UUID>empty();
                        }
                    })
                    .orElse(null);
            bay.setLotoLocked(true, actorId);
        }
        // Lockout reason via stable wire key; unknown keys (other addons) are ignored.
        input.getString("lockoutReason").ifPresent(s -> {
            try {
                bay.applyLockout(LockoutReason.valueOf(s));
            } catch (RuntimeException e) {
                // Unknown lockout key: ignore, breaker stays as restored below.
            }
        });
        // Modules (type-safe: unknown kinds are skipped).
        input.list("modules", com.mojang.serialization.Codec.STRING).ifPresent(list -> {
            for (String s : list) {
                try {
                    TerminalModuleKind kind = TerminalModuleKind.valueOf(s);
                    if (bay.installModule(kind)) {
                        installedModules.add(kind);
                    }
                } catch (IllegalArgumentException e) {
                    // Unknown module kind: skip.
                }
            }
        });
        // Breaker position is restored but never conducting across restarts under LOTO.
        // TRIPPED must survive restarts.
        input.getString("breaker").ifPresent(s -> {
            BreakerPosition position = BreakerPosition.valueOf(s);
            if (position == BreakerPosition.CLOSED && !bay.isLotoLocked()) {
                bay.closeBreaker();
            } else if (position == BreakerPosition.TRIPPED) {
                bay.tripBreaker();
            }
        });
    }

    /**
     * Registers this bay with the per-dimension protection runtime as soon as it
     * is loaded (covers both fresh placement and world re-load). STRICTLY
     * server-side: the static registry must never be mutated client-side, and
     * registration happens here — NOT in loadAdditional() — so partially decoded
     * block entities are never monitored.
     */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.registerBay(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            dropInstalledContentsAndDecouple(level, pos, state);
        }
        super.preRemoveSideEffects(pos, state);
    }

    /** Idempotent drop of all installed clamps, any mounted LV door, and E-Stop decoupling. */
    void dropInstalledContentsAndDecouple(Level targetLevel, BlockPos pos, BlockState state) {
        if (targetLevel.isClientSide() || contentsDropped) {
            return;
        }
        contentsDropped = true;
        if (!installedModules.isEmpty()) {
            List<TerminalModuleKind> toDrop = new ArrayList<>(installedModules);
            installedModules.clear();
            for (TerminalModuleKind kind : toDrop) {
                bay.removeModule(kind);
                var holder = de.mts.syscore.power.registry.PowerItems.CLAMP_ITEMS.get(kind);
                if (holder != null) {
                    net.minecraft.world.Containers.dropItemStack(
                            targetLevel, pos.getX(), pos.getY(), pos.getZ(),
                            new net.minecraft.world.item.ItemStack(holder.get()));
                }
            }
        }
        DoorVariant doorVariant = bay.doorVariant();
        if (doorVariant == DoorVariant.NONE
                && state.getBlock() instanceof SwitchboardBlock sb && sb.isHalfBlock()) {
            doorVariant = state.getValue(SwitchboardBlock.DOOR_VARIANT).kernel();
        }
        if (doorVariant != DoorVariant.NONE) {
            bay.setDoorVariant(DoorVariant.NONE);
            net.minecraft.world.item.Item doorItem = switch (doorVariant) {
                case SOLID -> de.mts.syscore.power.registry.PowerItems.DOOR_SMALL_SOLID.get();
                case WINDOWED -> de.mts.syscore.power.registry.PowerItems.DOOR_SMALL_WINDOWED.get();
                case NONE -> null;
            };
            if (doorItem != null) {
                net.minecraft.world.Containers.dropItemStack(
                        targetLevel, pos.getX(), pos.getY(), pos.getZ(),
                        new net.minecraft.world.item.ItemStack(doorItem));
            }
        }
        PowerEStopBridge.decouple(targetLevel, pos);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        // Server-side only: the static registry must never be mutated client-side.
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterBay(level.dimension(), worldPosition.asLong());
        }
    }

    // ---- HMI sync payload ----

    /**
     * Builds the typed HMI sync payload for clients. The lockout reason travels
     * as its stable wire key ({@code LockoutReason#key()}), never as a core ordinal.
     */
    public de.mts.syscore.power.platform.network.SwitchboardSyncPayload buildSyncPayload() {
        List<String> modules = new ArrayList<>(installedModules.size());
        for (TerminalModuleKind kind : installedModules) {
            modules.add(kind.name());
        }
        LockoutReason reason = bay.lockoutReason();
        return new de.mts.syscore.power.platform.network.SwitchboardSyncPayload(
                bay.role().ordinal(),
                bay.breakerPosition().ordinal(),
                bay.isLotoLocked(),
                bay.wattTripLimit(),
                bay.uflsPriority().ordinal(),
                bay.doorVariant().ordinal(),
                bay.isDoorOpen(),
                bay.visualState(liveWatts, liveVolts).ordinal(),
                reason == null ? LockoutReason.NONE.key().toString() : reason.key().toString(),
                liveVolts,
                liveAmps,
                liveWatts,
                bay.tier().nominalWatts(),
                effectiveGridFrequencyHz(),
                bay.wattTripLimit() <= 0 ? 0.0
                        : Math.min(100.0, liveWatts / bay.wattTripLimit() * 100.0),
                n1Redundant,
                modules,
                bay.tierLevel(),
                worldPosition);
    }

    // ---- dirty + sync ----

    /** Marks the grid dirty and syncs the visual BlockState to clients. */
    public void markDirtyAndSync() {
        if (level == null || level.isClientSide()) {
            return;
        }
        DirtyIndex.markDirty(level, worldPosition);
        BlockState state = level.getBlockState(worldPosition);
        if (state.getBlock() instanceof SwitchboardBlock block) {
            BlockState visual = SwitchboardBlock.applyVisualState(state,
                    bay.visualState(liveWatts, liveVolts), bay.breakerPosition(), bay.isLotoLocked());
            visual = SwitchboardBlock.applyDoor(visual, bay.doorVariant(), bay.isDoorOpen());
            if (visual != state) {
                level.setBlock(worldPosition, visual, net.minecraft.world.level.block.Block.UPDATE_ALL);
            }
        }
        setChanged();
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.neoforged.neoforge.network.PacketDistributor
                    .sendToPlayersTrackingChunk(serverLevel,
                            new net.minecraft.world.level.ChunkPos(
                                    worldPosition.getX() >> 4, worldPosition.getZ() >> 4),
                            buildSyncPayload());
        }
    }

    /** Updates the visual BlockState and sends tracking packet without invalidating topology caches. */
    public void syncVisualAndClients() {
        if (level == null || level.isClientSide()) {
            return;
        }
        BlockState state = level.getBlockState(worldPosition);
        if (state.getBlock() instanceof SwitchboardBlock block) {
            BlockState visual = SwitchboardBlock.applyVisualState(state,
                    bay.visualState(liveWatts, liveVolts), bay.breakerPosition(), bay.isLotoLocked());
            visual = SwitchboardBlock.applyDoor(visual, bay.doorVariant(), bay.isDoorOpen());
            if (visual != state) {
                level.setBlock(worldPosition, visual, net.minecraft.world.level.block.Block.UPDATE_ALL);
            }
        }
        setChanged();
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.neoforged.neoforge.network.PacketDistributor
                    .sendToPlayersTrackingChunk(serverLevel,
                            new net.minecraft.world.level.ChunkPos(
                                    worldPosition.getX() >> 4, worldPosition.getZ() >> 4),
                            buildSyncPayload());
        }
    }
}