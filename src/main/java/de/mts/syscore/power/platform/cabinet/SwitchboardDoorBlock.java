package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardDoorVariant;

import java.util.EnumMap;
import java.util.Map;

/**
 * Optional switchboard door block for HV cabinets: a 2 px thin panel placed in the
 * block in front of the cabinet (z = 14..16 local). Tall doors are a 2-block
 * LOWER/UPPER compound with automatic left/right hinge next to neighbouring doors.
 */
public class SwitchboardDoorBlock extends Block implements net.minecraft.world.level.block.EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<SwitchboardDoorVariant> DOOR_VARIANT =
            EnumProperty.create("door_variant", SwitchboardDoorVariant.class);
    /** True for the upper half of a tall door. */
    public static final BooleanProperty UPPER = BooleanProperty.create("upper");
    /** True when this block belongs to a 2-block-tall door compound. */
    public static final BooleanProperty TALL = BooleanProperty.create("tall");
    /** True when this door hinges on the left (auto-detected from neighbours). */
    public static final BooleanProperty HINGE_LEFT = BooleanProperty.create("hinge_left");
    public static final BooleanProperty OPEN = BooleanProperty.create("open");

    /** 2 px thin panel, full width/height (local, front towards north). */
    private static final VoxelShape DOOR_SHAPE_NORTH = Block.box(0, 0, 14, 16, 16, 16);
    private static final VoxelShape DOOR_SHAPE_SOUTH = Block.box(0, 0, 0, 16, 16, 2);
    private static final VoxelShape DOOR_SHAPE_WEST = Block.box(14, 0, 0, 16, 16, 16);
    private static final VoxelShape DOOR_SHAPE_EAST = Block.box(0, 0, 0, 2, 16, 16);

    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    static {
        SHAPES.put(Direction.NORTH, DOOR_SHAPE_NORTH);
        SHAPES.put(Direction.SOUTH, DOOR_SHAPE_SOUTH);
        SHAPES.put(Direction.WEST, DOOR_SHAPE_WEST);
        SHAPES.put(Direction.EAST, DOOR_SHAPE_EAST);
    }

    /**
     * Open door shapes anchored flush to the cabinet face so the swung-open 2 px slab
     * never floats in mid-air (swing depth = 8 px, slab thickness = 2 px).
     */
    private static final Map<Direction, VoxelShape> OPEN_SHAPES_HINGE_LEFT = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> OPEN_SHAPES_HINGE_RIGHT = new EnumMap<>(Direction.class);

    static {
        // NORTH: anchored at cabinet side z=16, swinging forward to z=8..16.
        OPEN_SHAPES_HINGE_LEFT.put(Direction.NORTH, Block.box(0, 0, 8, 2, 16, 16));
        OPEN_SHAPES_HINGE_RIGHT.put(Direction.NORTH, Block.box(14, 0, 8, 16, 16, 16));
        // SOUTH: anchored at cabinet side z=0, swinging forward to z=0..8.
        OPEN_SHAPES_HINGE_LEFT.put(Direction.SOUTH, Block.box(14, 0, 0, 16, 16, 8));
        OPEN_SHAPES_HINGE_RIGHT.put(Direction.SOUTH, Block.box(0, 0, 0, 2, 16, 8));
        // WEST: anchored at cabinet side x=16, swinging forward to x=8..16.
        OPEN_SHAPES_HINGE_LEFT.put(Direction.WEST, Block.box(8, 0, 14, 16, 16, 16));
        OPEN_SHAPES_HINGE_RIGHT.put(Direction.WEST, Block.box(8, 0, 0, 16, 16, 2));
        // EAST: anchored at cabinet side x=0, swinging forward to x=0..8.
        OPEN_SHAPES_HINGE_LEFT.put(Direction.EAST, Block.box(0, 0, 0, 8, 16, 2));
        OPEN_SHAPES_HINGE_RIGHT.put(Direction.EAST, Block.box(0, 0, 14, 8, 16, 16));
    }

    /** Resolves the open shape for a facing + hinge side. */
    private static VoxelShape openShape(Direction facing, boolean hingeLeft) {
        Map<Direction, VoxelShape> map = hingeLeft ? OPEN_SHAPES_HINGE_LEFT : OPEN_SHAPES_HINGE_RIGHT;
        VoxelShape shape = map.get(facing);
        return shape != null ? shape : SHAPES.get(Direction.NORTH);
    }

    public SwitchboardDoorBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(DOOR_VARIANT, SwitchboardDoorVariant.SOLID)
                .setValue(UPPER, false)
                .setValue(TALL, false)
                .setValue(HINGE_LEFT, false)
                .setValue(OPEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, DOOR_VARIANT, UPPER, TALL, HINGE_LEFT, OPEN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level,
                                  net.minecraft.core.BlockPos pos, CollisionContext context) {
        if (state.getValue(OPEN)) {
            return openShape(state.getValue(FACING), state.getValue(HINGE_LEFT));
        }
        VoxelShape shape = SHAPES.get(state.getValue(FACING));
        return shape != null ? shape : SHAPES.get(Direction.NORTH);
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
            updateHinge(level, pos);
            updateNeighbourHinges(level, pos, state.getValue(FACING));
        }
    }

    @Override
    public BlockState playerWillDestroy(Level level, net.minecraft.core.BlockPos pos, BlockState state,
                                        net.minecraft.world.entity.player.Player player) {
        if (!level.isClientSide() && state.getValue(TALL) && state.getValue(UPPER)) {
            net.minecraft.core.BlockPos belowPos = pos.below();
            BlockState belowState = level.getBlockState(belowPos);
            if (belowState.getBlock() instanceof SwitchboardDoorBlock
                    && belowState.getValue(TALL) && !belowState.getValue(UPPER)) {
                if (player.isCreative()) {
                    level.setBlock(belowPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                } else {
                    level.destroyBlock(belowPos, true, player);
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, net.minecraft.server.level.ServerLevel level,
                                               net.minecraft.core.BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        if (state.getValue(TALL)) {
            net.minecraft.core.BlockPos otherPos = state.getValue(UPPER) ? pos.below() : pos.above();
            BlockState otherState = level.getBlockState(otherPos);
            if (otherState.getBlock() instanceof SwitchboardDoorBlock
                    && otherState.getValue(TALL)
                    && otherState.getValue(UPPER) != state.getValue(UPPER)) {
                level.setBlock(otherPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            }
        }
        updateNeighbourHinges(level, pos, state.getValue(FACING));
    }

    private void updateNeighbourHinges(Level level, net.minecraft.core.BlockPos pos, Direction facing) {
        for (Direction side : new Direction[]{facing.getCounterClockWise(), facing.getClockWise()}) {
            net.minecraft.core.BlockPos neighbourPos = pos.relative(side);
            if (level.getBlockState(neighbourPos).getBlock() instanceof SwitchboardDoorBlock) {
                updateHinge(level, neighbourPos);
            }
        }
    }

    /** Auto left/right hinge: hinge on the side without a neighbouring door. */
    public void updateHinge(Level level, net.minecraft.core.BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SwitchboardDoorBlock)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        Direction left = facing.getCounterClockWise();
        Direction right = facing.getClockWise();
        boolean leftDoor = isDoor(level, pos.relative(left), state);
        boolean rightDoor = isDoor(level, pos.relative(right), state);
        boolean hingeLeft = !leftDoor && rightDoor;
        if (state.getValue(HINGE_LEFT) != hingeLeft) {
            level.setBlock(pos, state.setValue(HINGE_LEFT, hingeLeft), Block.UPDATE_ALL);
        }
    }

    /**
     * A neighbour counts as the same door only when it shares facing, door variant and
     * the UPPER half of the compound (a LOWER must not hinge against an UPPER).
     */
    private boolean isDoor(Level level, net.minecraft.core.BlockPos pos, BlockState self) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof SwitchboardDoorBlock
                && s.getValue(FACING) == self.getValue(FACING)
                && s.getValue(DOOR_VARIANT) == self.getValue(DOOR_VARIANT)
                && s.getValue(UPPER) == self.getValue(UPPER);
    }

    /**
     * Creates the door block entity. The type holder is resolved lazily inside the
     * method body (never at class load time).
     */
    @Override
    public SwitchboardDoorBlockEntity newBlockEntity(net.minecraft.core.BlockPos pos, BlockState state) {
        return new SwitchboardDoorBlockEntity(
                de.mts.syscore.power.registry.PowerBlockEntities.SWITCHBOARD_DOOR_BE.get(), pos, state);
    }

    /**
     * Bare-hand interaction: toggles the door (open/closed). Item-in-hand interactions
     * stay with {@code SwitchboardDoorItem}. Tall doors (LOWER + UPPER compound) toggle
     * both halves synchronously. If a switchboard cabinet with a matching bay door sits
     * behind the door, the cabinet BlockState is kept in sync.
     */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level,
                                                                   net.minecraft.core.BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player,
                                                                   net.minecraft.world.phys.BlockHitResult hit) {
        // Door mounting interactions remain owned by SwitchboardDoorItem.
        if (player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND).getItem() instanceof SwitchboardDoorItem) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }

        boolean open = state.getValue(OPEN);
        boolean upper = state.getValue(UPPER);
        boolean targetOpen = !open;

        // Toggle this half.
        level.setBlock(pos, state.setValue(OPEN, targetOpen), Block.UPDATE_ALL);

        // Persist the open state on the BlockEntity. setOpen(...) mirrors the OPEN
        // property idempotently (it only calls setBlock when the state differs), and
        // we call it AFTER the setBlock above, so no double-setBlock loop occurs.
        if (level.getBlockEntity(pos) instanceof SwitchboardDoorBlockEntity doorBe) {
            doorBe.setOpen(targetOpen);
        }

        // Tall door: toggle the other half of the compound in sync.
        if (!upper) {
            net.minecraft.core.BlockPos abovePos = pos.above();
            BlockState aboveState = level.getBlockState(abovePos);
            if (aboveState.getBlock() instanceof SwitchboardDoorBlock
                    && aboveState.getValue(UPPER)
                    && aboveState.getValue(FACING) == state.getValue(FACING)
                    && aboveState.getValue(DOOR_VARIANT) == state.getValue(DOOR_VARIANT)) {
                level.setBlock(abovePos, aboveState.setValue(OPEN, targetOpen), Block.UPDATE_ALL);
                if (level.getBlockEntity(abovePos) instanceof SwitchboardDoorBlockEntity aboveBe) {
                    aboveBe.setOpen(targetOpen);
                }
            }
        } else {
            net.minecraft.core.BlockPos belowPos = pos.below();
            BlockState belowState = level.getBlockState(belowPos);
            if (belowState.getBlock() instanceof SwitchboardDoorBlock
                    && !belowState.getValue(UPPER)
                    && belowState.getValue(FACING) == state.getValue(FACING)
                    && belowState.getValue(DOOR_VARIANT) == state.getValue(DOOR_VARIANT)) {
                level.setBlock(belowPos, belowState.setValue(OPEN, targetOpen), Block.UPDATE_ALL);
                if (level.getBlockEntity(belowPos) instanceof SwitchboardDoorBlockEntity belowBe) {
                    belowBe.setOpen(targetOpen);
                }
            }
        }

        // Keep the cabinet behind the door in sync (FACING points away from the cabinet).
        net.minecraft.core.BlockPos cabinetPos = pos.relative(state.getValue(FACING).getOpposite());
        if (level.getBlockState(cabinetPos).getBlock() instanceof SwitchboardBlock
                && level.getBlockEntity(cabinetPos) instanceof SwitchboardBlockEntity be) {
            de.mts.syscore.power.core.cabinet.DoorVariant bayDoor = be.bay().doorVariant();
            if (bayDoor != de.mts.syscore.power.core.cabinet.DoorVariant.NONE) {
                be.setDoor(bayDoor, targetOpen);
            }
        }

        de.mts.syscore.power.platform.effects.PowerEffectsHelper.playDoorToggle(level, pos, targetOpen);
        return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
    }
}