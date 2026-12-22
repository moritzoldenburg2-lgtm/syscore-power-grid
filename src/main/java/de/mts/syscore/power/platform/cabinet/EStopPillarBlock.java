package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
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
public class EStopPillarBlock extends Block implements net.neoforged.neoforge.common.extensions.IBlockExtension,
        net.minecraft.world.level.block.EntityBlock {

    public static final BooleanProperty ESTOP_PRESSED = BooleanProperty.create("estop_pressed");
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

    /** Slim column 6x6 px centred, full height. */
    private static final VoxelShape PILLAR_SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    /** Returns the interaction result for an empty hand — always TRY_WITH_EMPTY_HAND. */
    static InteractionResult emptyHandResult() {
        return InteractionResult.TRY_WITH_EMPTY_HAND;
    }

    /** Returns true if the given block entity can be reset with an empty hand. */
    static boolean canResetWithEmptyHand(BlockEntity be, ItemStack stack) {
        if (!stack.isEmpty()) {
            return false;
        }
        if (be instanceof EStopPillarBlockEntity pillar && pillar.isPressed()) {
            return true;
        }
        return false;
    }

    static {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            SHAPES.put(dir, PILLAR_SHAPE);
        }
    }

    @Override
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
        if (stack.isEmpty() || !player.isShiftKeyDown()) {
            return net.minecraft.world.InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        // Shift + item: couple the pillar with the switchboard row behind or adjacent to it.
        net.minecraft.core.BlockPos behind = pos.relative(state.getValue(FACING).getOpposite());
        for (net.minecraft.core.BlockPos candidate : new net.minecraft.core.BlockPos[]{
                behind, pos.relative(Direction.NORTH), pos.relative(Direction.SOUTH),
                pos.relative(Direction.EAST), pos.relative(Direction.WEST)}) {
            if (level.getBlockState(candidate).getBlock() instanceof SwitchboardBlock) {
                if (level.isClientSide()) {
                    return net.minecraft.world.InteractionResult.SUCCESS;
                }
                PowerEStopBridge.couple(level, pos, candidate);
                net.minecraft.network.chat.Component msg = net.minecraft.network.chat.Component.translatable(
                        "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".estop.coupled");
                if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                    serverPlayer.sendOverlayMessage(msg);
                } else {
                    player.sendSystemMessage(msg);
                }
                return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
            }
        }
        return net.minecraft.world.InteractionResult.TRY_WITH_EMPTY_HAND;
    }

    /**
     * Empty-hand interaction: triggers the E-Stop when released; Shift + empty hand resets
     * when latched.
     */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,
                                                                   net.minecraft.world.level.Level level,
                                                                   net.minecraft.core.BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player,
                                                                   net.minecraft.world.phys.BlockHitResult hit) {
        if (!state.getValue(ESTOP_PRESSED)) {
            if (level.isClientSide()) {
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
            level.setBlock(pos, state.setValue(ESTOP_PRESSED, true), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof EStopPillarBlockEntity pillar) {
                pillar.press();
                PowerEStopBridge.trigger(level, pos, pillar);
            }
            level.playSound(null, pos,
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                    net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 0.6f);
            return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
        }
        if (!player.isShiftKeyDown()) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        level.setBlock(pos, state.setValue(ESTOP_PRESSED, false), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof EStopPillarBlockEntity pillar) {
            pillar.reset();
        }
        level.playSound(null, pos,
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 1.1f);
        return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
    }
}