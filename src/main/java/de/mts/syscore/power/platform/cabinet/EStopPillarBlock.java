package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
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
 * Emergency stop pillar block: a slim column with a red mushroom button.
 * BlockState {@code estop_pressed} switches between the latched (2 px sunken)
 * and released model.
 */
public class EStopPillarBlock extends Block implements net.neoforged.neoforge.common.extensions.IBlockExtension {

    public static final BooleanProperty ESTOP_PRESSED = BooleanProperty.create("estop_pressed");
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

    /** Slim column 6x6 px centred, full height. */
    private static final VoxelShape PILLAR_SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    static {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            SHAPES.put(dir, PILLAR_SHAPE);
        }
    }

    public EStopPillarBlockEntity newBlockEntity(net.minecraft.core.BlockPos pos, BlockState state) {
        return new EStopPillarBlockEntity(pos, state);
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    public EStopPillarBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(ESTOP_PRESSED, false)
                .setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ESTOP_PRESSED, FACING);
    }

    @Override
    protected VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level,
                                  net.minecraft.core.BlockPos pos, CollisionContext context) {
        return PILLAR_SHAPE;
    }

    /**
     * Pressing the pillar (empty hand or any item): latches the button and triggers the
     * coupled switch zone via the platform EStopCircuit.
     */
    @Override
    public net.minecraft.world.InteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,
                                                           BlockState state,
                                                           net.minecraft.world.level.Level level,
                                                           net.minecraft.core.BlockPos pos,
                                                           net.minecraft.world.entity.player.Player player,
                                                           net.minecraft.world.InteractionHand hand,
                                                           net.minecraft.world.phys.BlockHitResult hit) {
        if (level.isClientSide()) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        // Shift-click with an item in hand: couple the pillar with the switchboard in
        // front of the pillar (facing direction).
        if (player.isShiftKeyDown() && !stack.isEmpty()) {
            BlockPos cabinetPos = pos.relative(state.getValue(FACING));
            if (level.getBlockState(cabinetPos).getBlock() instanceof SwitchboardBlock) {
                PowerEStopBridge.couple(level, pos, cabinetPos);
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".estop.coupled"));
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".estop.coupled"), true);
                return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
            }
            return net.minecraft.world.InteractionResult.FAIL;
        }
        if (state.getValue(ESTOP_PRESSED)) {
            return net.minecraft.world.InteractionResult.FAIL;
        }
        level.setBlock(pos, state.setValue(ESTOP_PRESSED, true), Block.UPDATE_ALL);
        level.playSound(null, pos,
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 0.6f);
        if (level.getBlockEntity(pos) instanceof EStopPillarBlockEntity pillar) {
            de.mts.syscore.power.platform.cabinet.PowerEStopBridge.trigger(level, pos, pillar);
        }
        return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
    }

    /**
     * Shift + empty-hand click on a latched pillar resets the button (maintenance reset).
     */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,
                                                                   net.minecraft.world.level.Level level,
                                                                   net.minecraft.core.BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player,
                                                                   net.minecraft.world.phys.BlockHitResult hit) {
        if (level.isClientSide()) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        if (!state.getValue(ESTOP_PRESSED)) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (!player.isShiftKeyDown()) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        level.setBlock(pos, state.setValue(ESTOP_PRESSED, false), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof EStopPillarBlockEntity pillar) {
            pillar.reset();
        }
        return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
    }
}