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

    public SwitchboardBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                                       de.mts.syscore.api.tier.IPowerTier tier) {
        super(type, pos, state);
        this.bay = new CabinetBayState(tier);
    }

    /** Supplier-compatible constructor: derives the tier from the block state. */
    public SwitchboardBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        this(type, pos, state, tierOf(state));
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
        if (installedModules.size() >= SLOT_COUNT) {
            return false;
        }
        if (!bay.installModule(kind)) {
            return false;
        }
        installedModules.add(kind);
        markDirtyAndSync();
        return true;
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
            markDirtyAndSync();
        }
        return ok;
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
                Double.isNaN(liveVolts) ? 50.0 : 50.0,
                bay.wattTripLimit() <= 0 ? 0.0 : Math.min(100.0, liveWatts / bay.wattTripLimit() * 100.0),
                n1Redundant,
                reason);
    }

    // ---- IToolInteractable ----

    @Override
    public boolean supports(ToolAction action) {
        return action == ToolAction.CONFIGURE
                || action == ToolAction.LOTO_TOGGLE
                || action == ToolAction.WRENCH_DISMANTLE
                || action == ToolAction.DIAGNOSTIC_MEASURE;
    }

    @Override
    public int priority(ToolAction action) {
        return action == ToolAction.CONFIGURE ? 10 : 0;
    }

    @Override
    public InteractionResult onToolAction(ToolContext context) {
        if (context.action() == ToolAction.LOTO_TOGGLE) {
            setLotoLocked(!bay.isLotoLocked(),
                    context.player() != null ? context.player().getUUID() : null);
            return InteractionResult.SUCCESS_SERVER;
        }
        if (context.action() == ToolAction.CONFIGURE) {
            // Open the HMI on the server side is not possible; the block item handles screens.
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
                        net.minecraft.world.item.ItemStack drop = new net.minecraft.world.item.ItemStack(doorItem);
                        net.minecraft.world.entity.item.ItemEntity entity = new net.minecraft.world.entity.item.ItemEntity(
                                level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                                worldPosition.getZ() + 0.5, drop);
                        level.addFreshEntity(entity);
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
        bay.setDoorVariant(variant);
        bay.setDoorOpen(open);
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
        var moduleList = output.list("modules", com.mojang.serialization.Codec.STRING);
        for (TerminalModuleKind kind : installedModules) {
            moduleList.add(kind.name());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        // Role / limits
        input.getString("role").ifPresent(s -> bay.setRole(CabinetRole.valueOf(s)));
        long limit = input.getLongOr("wattTripLimit", bay.wattTripLimit());
        if (limit > 0) {
            bay.setWattTripLimit(limit);
        }
        input.getString("ufls").ifPresent(s -> bay.setUflsPriority(UflsPriority.valueOf(s)));
        input.getString("door").ifPresent(s -> bay.setDoorVariant(DoorVariant.valueOf(s)));
        bay.setDoorOpen(input.getBooleanOr("doorOpen", false));
        input.list("modules", com.mojang.serialization.Codec.STRING).ifPresent(list -> {
            for (String s : list) {
                TerminalModuleKind kind = TerminalModuleKind.valueOf(s);
                if (bay.installModule(kind)) {
                    installedModules.add(kind);
                }
            }
        });
        // Breaker position is restored but never conducting across restarts under LOTO.
        input.getString("breaker").ifPresent(s -> {
            BreakerPosition position = BreakerPosition.valueOf(s);
            if (position == BreakerPosition.CLOSED && !bay.isLotoLocked()) {
                bay.closeBreaker();
            }
        });
        if (input.getBooleanOr("loto", false)) {
            bay.setLotoLocked(true, null);
        }
    }

    // ---- HMI sync payload ----

    /**
     * Builds the full HMI sync payload (24-raw-int snapshot in
     * {@code SwitchboardMenu} layout + installed module names) for clients.
     */
    public de.mts.syscore.power.platform.network.SwitchboardSyncPayload buildSyncPayload() {
        int[] s = new int[24];
        s[0] = bay.role().ordinal();
        s[1] = bay.breakerPosition().ordinal();
        s[2] = bay.isLotoLocked() ? 1 : 0;
        long limit = bay.wattTripLimit();
        s[3] = (int) (limit & 0xFFFFFFFFL);
        s[4] = (int) (limit >>> 32);
        s[5] = bay.uflsPriority().ordinal();
        s[6] = bay.doorVariant().ordinal();
        s[7] = bay.isDoorOpen() ? 1 : 0;
        s[8] = bay.visualState().ordinal();
        s[9] = 0; // machineState: derived client-side from visualState
        s[10] = lockoutOrdinal(bay.lockoutReason());
        writeDouble(s, 11, liveVolts);
        writeDouble(s, 13, liveAmps);
        writeDouble(s, 15, liveWatts);
        writeDouble(s, 17, bay.tier().nominalWatts());
        writeDouble(s, 19, 50.0); // grid frequency
        writeDouble(s, 21, bay.wattTripLimit() <= 0 ? 0.0
                : Math.min(100.0, liveWatts / bay.wattTripLimit() * 100.0));
        s[23] = n1Redundant ? 1 : 0;
        List<String> modules = new ArrayList<>(installedModules.size());
        for (TerminalModuleKind kind : installedModules) {
            modules.add(kind.name());
        }
        return new de.mts.syscore.power.platform.network.SwitchboardSyncPayload(
                s, modules, bay.tierLevel(), worldPosition);
    }

    private static void writeDouble(int[] target, int index, double value) {
        long bits = Double.doubleToLongBits(value);
        target[index] = (int) (bits & 0xFFFFFFFFL);
        target[index + 1] = (int) (bits >>> 32);
    }

    /** Stable ordinal of a lockout reason within the core lockout order. */
    private static int lockoutOrdinal(LockoutReason reason) {
        int ordinal = 0;
        for (LockoutReason candidate : de.mts.syscore.power.client.screen.LockoutOrder.ORDER) {
            if (candidate == reason) {
                return ordinal;
            }
            ordinal++;
        }
        return 0;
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
                    bay.visualState(), bay.breakerPosition(), bay.isLotoLocked());
            visual = SwitchboardBlock.applyDoor(visual, bay.doorVariant(), bay.isDoorOpen());
            if (visual != state) {
                level.setBlock(worldPosition, visual, net.minecraft.world.level.block.Block.UPDATE_ALL);
            }
        }
        setChanged();
        // Push the HMI snapshot to all clients tracking this cabinet's chunk.
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.neoforged.neoforge.network.PacketDistributor
                    .sendToPlayersTrackingChunk(serverLevel,
                            new net.minecraft.world.level.ChunkPos(
                                    worldPosition.getX() >> 4, worldPosition.getZ() >> 4),
                            buildSyncPayload());
        }
    }
}