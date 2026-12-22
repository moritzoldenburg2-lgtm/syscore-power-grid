package de.mts.syscore.power.platform.transformer;

import de.mts.syscore.api.conduit.CableTrayDockingProfile;
import de.mts.syscore.api.conduit.ICableTrayDockable;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.platform.multiblock.PowerMultiblockManager;
import de.mts.syscore.power.registry.PowerBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * Voltage-scaled transformer/converter bushing (6 px up to 16 px height).
 * Exposes {@code POWER_ENDPOINT} through {@link TransformerBushingBlockEntity} and
 * applies HV touch protection at &gt;= 20 kV when energized without LOTO.
 */
public class TransformerBushingBlock extends Block implements ICableTrayDockable, EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;

    private final VoltageTier voltageTier;
    private final int heightPx;
    private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

    public TransformerBushingBlock(VoltageTier voltageTier, int heightPx, Properties props) {
        super(props);
        this.voltageTier = voltageTier;
        this.heightPx = heightPx;
        int h = Math.max(4, Math.min(16, heightPx));
        shapes.put(Direction.UP, Block.box(4, 0, 4, 12, h, 12));
        shapes.put(Direction.DOWN, Block.box(4, 16 - h, 4, 12, 16, 12));
        shapes.put(Direction.NORTH, Block.box(4, 4, 16 - h, 12, 12, 16));
        shapes.put(Direction.SOUTH, Block.box(4, 4, 0, 12, 12, h));
        shapes.put(Direction.WEST, Block.box(16 - h, 4, 4, 16, 12, 12));
        shapes.put(Direction.EAST, Block.box(0, 4, 4, h, 12, 12));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));
    }

    public VoltageTier voltageTier() {
        return voltageTier;
    }

    public int heightPx() {
        return heightPx;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.getOrDefault(state.getValue(FACING), shapes.get(Direction.UP));
    }

    @Override
    public CableTrayDockingProfile dockingProfile(BlockState state) {
        return CableTrayDockingProfile.FULL_BLOCK;
    }

    @Override
    public Direction backDirection(BlockState state) {
        Direction facing = state.getValue(FACING);
        return facing.getAxis().isVertical() ? Direction.SOUTH : facing.getOpposite();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TransformerBushingBlockEntity(PowerBlockEntities.TRANSFORMER_BUSHING_BE.get(), pos, state);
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
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide()) {
            PowerMultiblockManager.notifyBlockChanged(level, pos);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        PowerMultiblockManager.notifyBlockChanged(level, pos);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (voltageTier.nominalVolts() >= 20_000
                && level.getBlockEntity(pos) instanceof TransformerBushingBlockEntity be
                && be.isEnergized()
                && !be.isBoundControllerLotoLocked()
                && !isInsulatedTool(stack)) {
            if (level instanceof ServerLevel serverLevel) {
                player.hurtServer(serverLevel, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.transformer.hv_shock"));
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    public static boolean isInsulatedTool(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("insulated") || path.contains("rubber_gloves") || path.contains("insulation");
    }
}
