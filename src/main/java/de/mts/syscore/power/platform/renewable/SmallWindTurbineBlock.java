package de.mts.syscore.power.platform.renewable;

import de.mts.syscore.api.conduit.CableTrayDockingProfile;
import de.mts.syscore.api.conduit.ICableTrayDockable;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.RenewableMenu;
import de.mts.syscore.power.registry.PowerBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 1x3x1 compound small vertical wind turbine (PT1 / 230 V AC).
 * Only the {@code BASE} block owns a {@link SmallWindTurbineBlockEntity}; mast and rotor
 * delegate interactions and drop nothing independently.
 */
public class SmallWindTurbineBlock extends Block implements EntityBlock, ICableTrayDockable {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<WindTurbinePart> PART = EnumProperty.create("part", WindTurbinePart.class);
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");

    private static final VoxelShape BASE_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape MAST_SHAPE = Block.box(5, 0, 5, 11, 16, 11);
    private static final VoxelShape ROTOR_SHAPE = Block.box(2, 0, 2, 14, 16, 14);

    public SmallWindTurbineBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, WindTurbinePart.BASE)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.IDLE)
                .setValue(LOTO_LOCKED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, POWER_VISUAL_STATE, LOTO_LOCKED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(PART)) {
            case BASE -> BASE_SHAPE;
            case MAST -> MAST_SHAPE;
            case ROTOR -> ROTOR_SHAPE;
        };
    }

    @Override
    public CableTrayDockingProfile dockingProfile(BlockState state) {
        return CableTrayDockingProfile.FULL_BLOCK;
    }

    @Override
    public Direction backDirection(BlockState state) {
        return state.getValue(FACING).getOpposite();
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() >= level.getMaxY() - 2) {
            return null;
        }
        if (!level.getBlockState(pos.above(1)).canBeReplaced(context)
                || !level.getBlockState(pos.above(2)).canBeReplaced(context)) {
            return null;
        }
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(PART, WindTurbinePart.BASE);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && state.getValue(PART) == WindTurbinePart.BASE) {
            level.setBlock(pos.above(1), state.setValue(PART, WindTurbinePart.MAST), Block.UPDATE_ALL);
            level.setBlock(pos.above(2), state.setValue(PART, WindTurbinePart.ROTOR), Block.UPDATE_ALL);
        }
    }

    public static BlockPos basePosOf(BlockPos pos, BlockState state) {
        return switch (state.getValue(PART)) {
            case BASE -> pos;
            case MAST -> pos.below(1);
            case ROTOR -> pos.below(2);
        };
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && state.getValue(PART) != WindTurbinePart.BASE) {
            BlockPos basePos = basePosOf(pos, state);
            BlockState baseState = level.getBlockState(basePos);
            if (baseState.getBlock() == this && baseState.getValue(PART) == WindTurbinePart.BASE) {
                if (player.isCreative()) {
                    removeCompoundQuietly(level, basePos);
                } else {
                    level.destroyBlock(basePos, true, player);
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        BlockPos basePos = basePosOf(pos, state);
        removeCompoundQuietly(level, basePos);
    }

    private void removeCompoundQuietly(Level level, BlockPos basePos) {
        for (int dy = 0; dy <= 2; dy++) {
            BlockPos p = basePos.above(dy);
            BlockState s = level.getBlockState(p);
            if (s.getBlock() == this) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            }
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   @Nullable Orientation orientation, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, orientation, movedByPiston);
        if (!level.isClientSide()) {
            BlockPos basePos = basePosOf(pos, state);
            if (level.getBlockEntity(basePos) instanceof SmallWindTurbineBlockEntity be) {
                be.refreshWindFromWorld(level.getGameTime());
                be.syncVisualAndClients();
            }
        }
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == WindTurbinePart.BASE
                ? new SmallWindTurbineBlockEntity(PowerBlockEntities.SMALL_WIND_TURBINE_BE.get(), pos, state)
                : null;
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
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        BlockPos basePos = basePosOf(pos, state);
        if (!(level.getBlockEntity(basePos) instanceof SmallWindTurbineBlockEntity be)) {
            return InteractionResult.PASS;
        }
        be.refreshWindFromWorld(level.getGameTime());
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
        }
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("hmi.syscore_power.renewable.wind_title");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player p) {
                return new RenewableMenu(containerId, inventory, basePos);
            }
        }, buf -> buf.writeBlockPos(basePos));
        return InteractionResult.SUCCESS_SERVER;
    }

    public static BlockState applyVisualState(BlockState state, PowerVisualState visual, boolean loto) {
        return state.setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(LOTO_LOCKED, loto);
    }
}
