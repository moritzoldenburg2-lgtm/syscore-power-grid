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
public class SwitchboardDoorBlock extends Block {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
    public static final EnumProperty<SwitchboardDoorVariant> DOOR_VARIANT =
            EnumProperty.create("door_variant", SwitchboardDoorVariant.class);
    /** True for the upper half of a tall door. */
    public static final BooleanProperty UPPER = BooleanProperty.create("upper");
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
        SHAPES.put(Direction.UP, DOOR_SHAPE_NORTH);
        SHAPES.put(Direction.DOWN, DOOR_SHAPE_NORTH);
    }

    public SwitchboardDoorBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(DOOR_VARIANT, SwitchboardDoorVariant.SOLID)
                .setValue(UPPER, false)
                .setValue(HINGE_LEFT, false)
                .setValue(OPEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, DOOR_VARIANT, UPPER, HINGE_LEFT, OPEN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level,
                                  net.minecraft.core.BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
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
        }
    }

    /** Auto left/right hinge: hinge on the side without a neighbouring door. */
    public void updateHinge(Level level, net.minecraft.core.BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SwitchboardDoorBlock)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        Direction left = facing.getClockWise();
        Direction right = facing.getCounterClockWise();
        boolean leftDoor = isDoor(level, pos.relative(left), facing);
        boolean rightDoor = isDoor(level, pos.relative(right), facing);
        boolean hingeLeft = !leftDoor && rightDoor;
        if (state.getValue(HINGE_LEFT) != hingeLeft) {
            level.setBlock(pos, state.setValue(HINGE_LEFT, hingeLeft), Block.UPDATE_ALL);
        }
    }

    private boolean isDoor(Level level, net.minecraft.core.BlockPos pos, Direction facing) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof SwitchboardDoorBlock
                && s.getValue(FACING) == facing
                && s.getValue(UPPER) == level.getBlockState(pos).getValue(UPPER);
    }
}