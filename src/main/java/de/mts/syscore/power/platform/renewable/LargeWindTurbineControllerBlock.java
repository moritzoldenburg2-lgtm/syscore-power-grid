package de.mts.syscore.power.platform.renewable;

import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.RenewableMenu;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlock;
import de.mts.syscore.power.registry.PowerBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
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
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

/** Controller block for 3x5x3 large multiblock wind turbines (PT3..PT5). */
public class LargeWindTurbineControllerBlock extends Block implements EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");

    private final IPowerTier tier;

    public LargeWindTurbineControllerBlock(IPowerTier tier, Properties props) {
        super(props);
        this.tier = tier;
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(FORMED, false)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.OFF)
                .setValue(LOTO_LOCKED, false));
    }

    public IPowerTier tier() {
        return tier;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FORMED, POWER_VISUAL_STATE, LOTO_LOCKED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LargeWindTurbineControllerBlockEntity(
                PowerBlockEntities.LARGE_WIND_TURBINE_BE.get(), pos, state, tier);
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
        if (!(level.getBlockEntity(pos) instanceof LargeWindTurbineControllerBlockEntity be)) {
            return InteractionResult.PASS;
        }
        if (be.isEnergized() && !be.isLotoLocked() && !TransformerBushingBlock.isInsulatedTool(stack)) {
            if (level instanceof ServerLevel sl) {
                player.hurtServer(sl, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.renewable.hv_shock"));
            return InteractionResult.FAIL;
        }
        be.revalidateStructure();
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
                return new RenewableMenu(containerId, inventory, pos);
            }
        }, buf -> buf.writeBlockPos(pos));
        return InteractionResult.SUCCESS_SERVER;
    }

    public static BlockState applyState(BlockState state, boolean formed, PowerVisualState visual, boolean loto) {
        return state.setValue(FORMED, formed)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(LOTO_LOCKED, loto);
    }
}
