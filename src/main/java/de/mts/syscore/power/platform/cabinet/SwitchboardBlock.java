package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.conduit.CableTrayDockingProfile;
import de.mts.syscore.api.conduit.ICableTrayDockable;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.ConnectedBusShape;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardBreakerPosition;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardBusShape;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardDoorVariant;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * Switchboard cabinet block (PT1..PT8).
 *
 * <p>LV tiers (PT1..PT3) are half-block cabinets (VoxelShape z = 8..16 in local facing
 * orientation) with optional door BlockStates; HV tiers (PT4..PT8) are full-block
 * cabinets (VoxelShape 0..16). All visual axes are carried in BlockStates (zero BER
 * overhead); the bay logic lives in {@link SwitchboardBlockEntity}.
 */
public class SwitchboardBlock extends Block implements ICableTrayDockable,
        net.neoforged.neoforge.common.extensions.IBlockExtension,
        net.minecraft.world.level.block.EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<SwitchboardBusShape> CONNECTED_BUS =
            EnumProperty.create("connected_bus", SwitchboardBusShape.class);
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final EnumProperty<SwitchboardBreakerPosition> BREAKER_POSITION =
            EnumProperty.create("breaker_position", SwitchboardBreakerPosition.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");
    public static final EnumProperty<SwitchboardDoorVariant> DOOR_VARIANT =
            EnumProperty.create("door_variant", SwitchboardDoorVariant.class);
    public static final BooleanProperty DOOR_OPEN = BooleanProperty.create("door_open");

    /** LV cabinets: 0.5-block depth (z = 8..16 local, front towards north). */
    private static final VoxelShape LV_SHAPE_NORTH = Block.box(0, 0, 8, 16, 16, 16);
    private static final VoxelShape LV_SHAPE_SOUTH = Block.box(0, 0, 0, 16, 16, 8);
    private static final VoxelShape LV_SHAPE_WEST = Block.box(8, 0, 0, 16, 16, 16);
    private static final VoxelShape LV_SHAPE_EAST = Block.box(0, 0, 0, 8, 16, 16);
    /** LV cabinets with closed integrated door (z = 6..16 local, front towards north). */
    private static final VoxelShape LV_DOOR_CLOSED_NORTH = Block.box(0, 0, 6, 16, 16, 16);
    private static final VoxelShape LV_DOOR_CLOSED_SOUTH = Block.box(0, 0, 0, 16, 16, 10);
    private static final VoxelShape LV_DOOR_CLOSED_WEST = Block.box(6, 0, 0, 16, 16, 16);
    private static final VoxelShape LV_DOOR_CLOSED_EAST = Block.box(0, 0, 0, 10, 16, 16);
    /** HV cabinets: full block depth. */
    private static final VoxelShape HV_SHAPE = Block.box(0, 0, 0, 16, 16, 16);

    private static final Map<Direction, VoxelShape> LV_SHAPES = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> LV_DOOR_CLOSED_SHAPES = new EnumMap<>(Direction.class);

    static {
        LV_SHAPES.put(Direction.NORTH, LV_SHAPE_NORTH);
        LV_SHAPES.put(Direction.SOUTH, LV_SHAPE_SOUTH);
        LV_SHAPES.put(Direction.WEST, LV_SHAPE_WEST);
        LV_SHAPES.put(Direction.EAST, LV_SHAPE_EAST);

        LV_DOOR_CLOSED_SHAPES.put(Direction.NORTH, LV_DOOR_CLOSED_NORTH);
        LV_DOOR_CLOSED_SHAPES.put(Direction.SOUTH, LV_DOOR_CLOSED_SOUTH);
        LV_DOOR_CLOSED_SHAPES.put(Direction.WEST, LV_DOOR_CLOSED_WEST);
        LV_DOOR_CLOSED_SHAPES.put(Direction.EAST, LV_DOOR_CLOSED_EAST);
    }

    private final IPowerTier tier;
    private final CabinetClass cabinetClass;
    private final VoltageTier voltage;
    private final boolean halfBlock;

    public SwitchboardBlock(IPowerTier tier, Properties props) {
        super(props);
        this.tier = tier;
        this.cabinetClass = CabinetClass.of(tier.defaultVoltage());
        this.voltage = tier.defaultVoltage();
        this.halfBlock = cabinetClass == CabinetClass.HALF_BLOCK_LV;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(CONNECTED_BUS, SwitchboardBusShape.SINGLE)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.OFF)
                .setValue(BREAKER_POSITION, SwitchboardBreakerPosition.OPEN)
                .setValue(LOTO_LOCKED, false)
                .setValue(DOOR_VARIANT, SwitchboardDoorVariant.NONE)
                .setValue(DOOR_OPEN, false));
    }

    public IPowerTier tier() {
        return tier;
    }

    public CabinetClass cabinetClass() {
        return cabinetClass;
    }

    public VoltageTier voltage() {
        return voltage;
    }

    public boolean isHalfBlock() {
        return halfBlock;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, CONNECTED_BUS, POWER_VISUAL_STATE, BREAKER_POSITION, LOTO_LOCKED,
                DOOR_VARIANT, DOOR_OPEN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level,
                                  net.minecraft.core.BlockPos pos, CollisionContext context) {
        if (!halfBlock) {
            return HV_SHAPE;
        }
        boolean doorClosed = state.getValue(DOOR_VARIANT) != SwitchboardDoorVariant.NONE
                && !state.getValue(DOOR_OPEN);
        return doorClosed
                ? LV_DOOR_CLOSED_SHAPES.get(state.getValue(FACING))
                : LV_SHAPES.get(state.getValue(FACING));
    }

    @Override
    public CableTrayDockingProfile dockingProfile(BlockState state) {
        return halfBlock ? CableTrayDockingProfile.BACK_HALF_BLOCK : CableTrayDockingProfile.FULL_BLOCK;
    }

    @Override
    public Direction backDirection(BlockState state) {
        // FACING points away from the back wall towards the front.
        return state.getValue(FACING).getOpposite();
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /**
     * Creates the bay block entity. The tier is derived from this block instance
     * (the state-based fallback in the BlockEntity would lose the per-tier instance).
     */
    @Override
    public SwitchboardBlockEntity newBlockEntity(net.minecraft.core.BlockPos pos, BlockState state) {
        return new SwitchboardBlockEntity(
                de.mts.syscore.power.registry.PowerBlocks.SWITCHBOARD_BE.get(), pos, state, tier);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void onPlace(BlockState state, Level level, net.minecraft.core.BlockPos pos,
                           BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide()) {
            updateConnectedBus(level, pos);
            updateNeighbourBus(level, pos);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, net.minecraft.server.level.ServerLevel level,
                                               net.minecraft.core.BlockPos pos, boolean movedByPiston) {
        if (level.getBlockEntity(pos) instanceof SwitchboardBlockEntity be) {
            be.dropInstalledContentsAndDecouple(level, pos, state);
        }
        PowerEStopBridge.decouple(level, pos);
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        // The block at pos is already AIR here — NEVER re-read it from the level.
        // Use the FACING carried by the removal parameter for neighbour lookup.
        updateNeighbourBus(level, pos, state.getValue(FACING));
    }

    /**
     * Updates the connected-bus shape of same-tier cabinet neighbours using an
     * explicit facing (required after removal, when {@code pos} is already AIR).
     */
    private void updateNeighbourBus(Level level, net.minecraft.core.BlockPos pos, Direction facing) {
        for (Direction side : new Direction[] {facing.getClockWise(), facing.getCounterClockWise()}) {
            net.minecraft.core.BlockPos neighbourPos = pos.relative(side);
            if (level.getBlockState(neighbourPos).getBlock() instanceof SwitchboardBlock other) {
                other.updateConnectedBus(level, neighbourPos);
            }
        }
    }

    /** Recomputes CONNECTED_BUS for the cabinet at {@code pos} from its side neighbours. */
    public void updateConnectedBus(Level level, net.minecraft.core.BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SwitchboardBlock)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        boolean leftMatch = isSameTierCabinet(level, pos.relative(facing.getClockWise()), facing);
        boolean rightMatch = isSameTierCabinet(level, pos.relative(facing.getCounterClockWise()), facing);
        SwitchboardBusShape shape = SwitchboardBusShape.of(
                ConnectedBusShape.compute(leftMatch, rightMatch));
        if (state.getValue(CONNECTED_BUS) != shape) {
            level.setBlock(pos, state.setValue(CONNECTED_BUS, shape), Block.UPDATE_ALL);
        }
    }

    private void updateNeighbourBus(Level level, net.minecraft.core.BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SwitchboardBlock block)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        for (Direction side : new Direction[] {facing.getClockWise(), facing.getCounterClockWise()}) {
            net.minecraft.core.BlockPos neighbourPos = pos.relative(side);
            if (level.getBlockState(neighbourPos).getBlock() instanceof SwitchboardBlock other) {
                other.updateConnectedBus(level, neighbourPos);
            }
        }
    }

    private boolean isSameTierCabinet(Level level, net.minecraft.core.BlockPos pos, Direction facing) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof SwitchboardBlock other
                && other.tier == this.tier
                && s.getValue(FACING) == facing;
    }

    /**
     * Bare-hand interaction with an HV cabinet:
     * <ul>
     *   <li>A closed door blocks manual switching (open the door first).</li>
     *   <li>An open, conducting HV cell (&ge; 20 kV) without LOTO causes contact damage
     *       unless the player holds an insulated tool.</li>
     * </ul>
     */
    @Override
    public net.minecraft.world.InteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,
                                                           BlockState state,
                                                           net.minecraft.world.level.Level level,
                                                           net.minecraft.core.BlockPos pos,
                                                           net.minecraft.world.entity.player.Player player,
                                                           net.minecraft.world.InteractionHand hand,
                                                           net.minecraft.world.phys.BlockHitResult hit) {
        if (stack.getItem() instanceof SwitchboardDoorItem) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        boolean hv = !halfBlock;
        boolean loto = state.getValue(LOTO_LOCKED);
        boolean conducting = state.getValue(BREAKER_POSITION) == SwitchboardBreakerPosition.CLOSED;
        boolean doorClosed = state.getValue(DOOR_VARIANT) != SwitchboardDoorVariant.NONE
                && !state.getValue(DOOR_OPEN);
        boolean doorOpen = state.getValue(DOOR_VARIANT) != SwitchboardDoorVariant.NONE
                && state.getValue(DOOR_OPEN);
        boolean bareHand = stack.isEmpty();
        boolean shift = player.isShiftKeyDown();

        // Fetch the bay block entity early so door handling can stay in sync with the bay.
        SwitchboardBlockEntity be = level.getBlockEntity(pos) instanceof SwitchboardBlockEntity entity
                ? entity : null;

        // Closed door: bare hand without sneak opens it; everything else is blocked.
        if (doorClosed) {
            if (bareHand && !shift && be != null) {
                be.setDoor(be.bay().doorVariant(), true);
                return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".switchboard.door_closed"));
            return net.minecraft.world.InteractionResult.FAIL;
        }

        // Shift + bare hand on an open door: close it again.
        if (doorOpen && bareHand && shift && be != null) {
            be.setDoor(be.bay().doorVariant(), false);
            return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
        }

        // HV touch protection: open live cell (>= 20 kV) without LOTO and without insulated tool.
        if (hv && conducting && !loto && be != null && be.telemetry().volts() >= 20_000.0 && !isInsulatedTool(stack)) {
            if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                player.hurtServer(serverLevel, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".switchboard.hv_shock"));
            return net.minecraft.world.InteractionResult.FAIL;
        }

        // Server-authoritative interaction: module install or HMI menu with initial sync.
        if (be != null) {
            // Held item is a terminal module (built-in or external add-on): install it directly into the cabinet.
            de.mts.syscore.api.key.Key moduleKey = null;
            if (stack.getItem() instanceof de.mts.syscore.power.api.platform.ITerminalModuleItem modItem) {
                moduleKey = modItem.moduleKey();
            } else if (stack.getItem() instanceof de.mts.syscore.power.core.cabinet.ITerminalModule module) {
                moduleKey = module.moduleKey();
            } else {
                moduleKey = de.mts.syscore.power.api.platform.TerminalModuleItemRegistry
                        .findKeyForItem(stack.getItem()).orElse(null);
            }
            if (moduleKey != null) {
                de.mts.syscore.power.core.cabinet.InstallResult result = be.installModuleWithResult(moduleKey);
                if (result.isSuccess()) {
                    // Resolve display key BEFORE shrinking stack (otherwise last item becomes Items.AIR).
                    var desc = de.mts.syscore.power.api.cabinet.TerminalModuleRegistry.get(moduleKey).orElse(null);
                    net.minecraft.network.chat.Component moduleName = desc != null
                            ? Component.translatable(desc.translationKey())
                            : Component.translatable("item." + moduleKey.namespace() + "." + moduleKey.path());
                    if (!player.isCreative()) {
                        stack.shrink(1);
                    }
                    net.minecraft.network.chat.Component msg = net.minecraft.network.chat.Component.translatable(
                            "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".switchboard.module_installed",
                            moduleName,
                            be.installedModuleKeys().size(),
                            SwitchboardBlockEntity.SLOT_COUNT);
                    sendFeedback(player, msg);
                    level.playSound(null, pos, net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_CLOSE,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.4f);
                    return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
                }

                String failKey = switch (result) {
                    case MODULE_FULL -> "module_full";
                    case WRONG_CLASS -> "module_wrong_class";
                    case WRONG_VOLTAGE -> "module_wrong_voltage";
                    case OK -> throw new IllegalStateException("unreachable");
                };
                net.minecraft.network.chat.Component failMsg = Component.translatable(
                        "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".switchboard." + failKey,
                        be.installedModuleKeys().size(), SwitchboardBlockEntity.SLOT_COUNT);
                sendFeedback(player, failMsg);
                level.playSound(null, pos, net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.7f, 0.5f);
                return net.minecraft.world.InteractionResult.FAIL;
            }
            // Initial state sync before the menu opens.
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
            }
            // Send the cabinet position in the open-container buffer so the client
            // menu factory can bind the menu to this exact cabinet.
            java.util.OptionalInt containerId = player.openMenu(new net.minecraft.world.MenuProvider() {
                @Override
                public net.minecraft.network.chat.Component getDisplayName() {
                    return net.minecraft.network.chat.Component.translatable(
                            "hmi." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".switchboard.title");
                }

                @Override
                public net.minecraft.world.inventory.AbstractContainerMenu createMenu(
                        int containerId,
                        net.minecraft.world.entity.player.Inventory inventory,
                        net.minecraft.world.entity.player.Player player) {
                    return new de.mts.syscore.power.platform.menu.SwitchboardMenu(containerId, inventory, pos);
                }
            }, buf -> buf.writeBlockPos(pos));
            if (containerId.isPresent()) {
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
        }
        return net.minecraft.world.InteractionResult.PASS;
    }

    /** Sends localized feedback to the player: actionbar overlay for server players, chat otherwise. */
    private static void sendFeedback(net.minecraft.world.entity.player.Player player,
                                     net.minecraft.network.chat.Component message) {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            // MC 26.1.2: Player has no displayClientMessage; the actionbar overlay is
            // ServerPlayer.sendOverlayMessage(Component) (single argument).
            serverPlayer.sendOverlayMessage(message);
        } else {
            player.sendSystemMessage(message);
        }
    }

    /** True when the held item is an insulated tool (SysCore rubber/insulation family). */
    private static boolean isInsulatedTool(net.minecraft.world.item.ItemStack stack) {
        String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("insulated") || path.contains("rubber_gloves") || path.contains("insulation");
    }

    // ---- state sync helpers used by the block entity ----

    /** Applies the bay's visual state to the BlockState. */
    public static BlockState applyVisualState(BlockState state, PowerVisualState visual,
                                              BreakerPosition breaker, boolean loto) {
        return state.setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(BREAKER_POSITION, SwitchboardBreakerPosition.of(breaker))
                .setValue(LOTO_LOCKED, loto);
    }

    /** Applies door state. */
    public static BlockState applyDoor(BlockState state, DoorVariant variant, boolean open) {
        return state.setValue(DOOR_VARIANT, SwitchboardDoorVariant.of(variant)).setValue(DOOR_OPEN, open);
    }
}