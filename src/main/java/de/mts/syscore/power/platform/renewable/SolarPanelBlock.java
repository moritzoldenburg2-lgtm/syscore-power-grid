package de.mts.syscore.power.platform.renewable;

import de.mts.syscore.api.conduit.CableTrayDockingProfile;
import de.mts.syscore.api.conduit.ICableTrayDockable;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.renewable.SolarTierSpec;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.RenewableMenu;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlock;
import de.mts.syscore.power.registry.PowerBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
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

/** 6 px flat solar panel block with connected horizontal borders for T1..T4 solar arrays. */
public class SolarPanelBlock extends Block implements EntityBlock, ICableTrayDockable {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");

    private static final VoxelShape PANEL_SHAPE = Block.box(0, 0, 0, 16, 6, 16);

    private final SolarTierSpec solarTierSpec;

    public SolarPanelBlock(SolarTierSpec solarTierSpec, Properties props) {
        super(props);
        this.solarTierSpec = solarTierSpec;
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(NORTH, false)
                .setValue(EAST, false)
                .setValue(SOUTH, false)
                .setValue(WEST, false)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.IDLE)
                .setValue(LOTO_LOCKED, false));
    }

    public SolarTierSpec solarTierSpec() {
        return solarTierSpec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, NORTH, EAST, SOUTH, WEST, POWER_VISUAL_STATE, LOTO_LOCKED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return PANEL_SHAPE;
    }

    @Override
    public CableTrayDockingProfile dockingProfile(BlockState state) {
        return CableTrayDockingProfile.FULL_BLOCK;
    }

    @Override
    public Direction backDirection(BlockState state) {
        return state.getValue(FACING).getOpposite();
    }

    private boolean connectsTo(BlockState neighbor) {
        return neighbor.getBlock() instanceof SolarPanelBlock other && other.solarTierSpec == this.solarTierSpec;
    }

    private BlockState withConnections(LevelReader level, BlockPos pos, BlockState state) {
        return state
                .setValue(NORTH, connectsTo(level.getBlockState(pos.north())))
                .setValue(EAST, connectsTo(level.getBlockState(pos.east())))
                .setValue(SOUTH, connectsTo(level.getBlockState(pos.south())))
                .setValue(WEST, connectsTo(level.getBlockState(pos.west())));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState base = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        return withConnections(context.getLevel(), context.getClickedPos(), base);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && oldState.getBlock() != this) {
            BlockState updated = withConnections(level, pos, state);
            if (updated != state) {
                level.setBlock(pos, updated, Block.UPDATE_ALL);
            }
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos nb = pos.relative(dir);
                BlockState ns = level.getBlockState(nb);
                if (connectsTo(ns)) {
                    BlockState nUpdated = withConnections(level, nb, ns);
                    if (nUpdated != ns) {
                        level.setBlock(nb, nUpdated, Block.UPDATE_ALL);
                    }
                }
            }
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks,
                                     BlockPos pos, Direction directionToNeighbour, BlockPos neighbourPos,
                                     BlockState neighbourState, RandomSource random) {
        boolean connected = connectsTo(neighbourState);
        return switch (directionToNeighbour) {
            case NORTH -> state.setValue(NORTH, connected);
            case EAST -> state.setValue(EAST, connected);
            case SOUTH -> state.setValue(SOUTH, connected);
            case WEST -> state.setValue(WEST, connected);
            default -> super.updateShape(state, level, ticks, pos, directionToNeighbour,
                    neighbourPos, neighbourState, random);
        };
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos nb = pos.relative(dir);
            BlockState ns = level.getBlockState(nb);
            if (connectsTo(ns)) {
                BlockState nUpdated = withConnections(level, nb, ns);
                if (nUpdated != ns) {
                    level.setBlock(nb, nUpdated, Block.UPDATE_ALL);
                }
            }
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   @Nullable Orientation orientation, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, orientation, movedByPiston);
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof SolarPanelBlockEntity be) {
            be.refreshEnvironmentFromWorld();
            be.syncVisualAndClients();
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SolarPanelBlockEntity(PowerBlockEntities.SOLAR_PANEL_BE.get(), pos, state, solarTierSpec);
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
        if (!(level.getBlockEntity(pos) instanceof SolarPanelBlockEntity be)) {
            return InteractionResult.PASS;
        }
        if (be.isEnergized() && !be.isLotoLocked() && !TransformerBushingBlock.isInsulatedTool(stack)) {
            if (level instanceof ServerLevel sl) {
                player.hurtServer(sl, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.renewable.hv_shock"));
            return InteractionResult.FAIL;
        }
        be.refreshEnvironmentFromWorld();
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
        }
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("hmi.syscore_power.renewable.solar_title");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player p) {
                return new RenewableMenu(containerId, inventory, pos);
            }
        }, buf -> buf.writeBlockPos(pos));
        return InteractionResult.SUCCESS_SERVER;
    }

    public static BlockState applyVisualState(BlockState state, PowerVisualState visual, boolean loto) {
        return state.setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(LOTO_LOCKED, loto);
    }
}
