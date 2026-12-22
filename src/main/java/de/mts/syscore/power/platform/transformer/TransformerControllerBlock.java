package de.mts.syscore.power.platform.transformer;

import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.transformer.CoolingMediumRequirement;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.TransformerMenu;
import de.mts.syscore.power.registry.PowerBlockEntities;
import de.mts.syscore.power.registry.PowerFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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

/** Controller block for a multiblock power transformer (PT1..PT8). */
public class TransformerControllerBlock extends Block implements EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");

    private final IPowerTier tier;

    public TransformerControllerBlock(IPowerTier tier, Properties props) {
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
        return new TransformerControllerBlockEntity(
                PowerBlockEntities.TRANSFORMER_CONTROLLER_BE.get(), pos, state, tier);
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
        if (!(level.getBlockEntity(pos) instanceof TransformerControllerBlockEntity be)) {
            return InteractionResult.PASS;
        }

        // Bucket fill / drain for mandatory cooling fluids (PT3..PT6 oil, PT7..PT8 SF6).
        // Allowed safely whenever the transformer is de-energized or LOTO-locked so topping up never shocks mid-fill.
        CoolingMediumRequirement cooling = be.state().spec().cooling();
        if (cooling.requiresFluid() && !stack.isEmpty() && (!be.isEnergized() || be.isLotoLocked())) {
            String fluidKey = cooling == CoolingMediumRequirement.TRANSFORMER_OIL ? "transformer_oil" : "sf6_gas";
            PowerFluids.Entry entry = PowerFluids.entries().get(fluidKey);
            if (entry != null) {
                Item fullBucket = entry.bucket().get();
                if (stack.is(fullBucket)) {
                    if (be.state().fluidCapacityMb() - be.state().fluidAmountMb() >= 1_000) {
                        be.fillFluidMb(1_000);
                        if (!player.isCreative()) {
                            stack.shrink(1);
                            player.getInventory().placeItemBackInInventory(new ItemStack(Items.BUCKET));
                        }
                        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 1.0f);
                        sendOverlay(player, Component.translatable("block.syscore_power.transformer.fluid_filled",
                                be.state().fluidAmountMb(), be.state().fluidCapacityMb()));
                        return InteractionResult.SUCCESS_SERVER;
                    }
                    sendOverlay(player, Component.translatable("block.syscore_power.transformer.fluid_full",
                            be.state().fluidAmountMb(), be.state().fluidCapacityMb()));
                    return InteractionResult.FAIL;
                }
                if (stack.is(Items.BUCKET) && be.state().fluidAmountMb() >= 1_000) {
                    be.drainFluidMb(1_000);
                    if (!player.isCreative()) {
                        stack.shrink(1);
                        player.getInventory().placeItemBackInInventory(new ItemStack(fullBucket));
                    }
                    level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8f, 1.0f);
                    sendOverlay(player, Component.translatable("block.syscore_power.transformer.fluid_drained",
                            be.state().fluidAmountMb(), be.state().fluidCapacityMb()));
                    return InteractionResult.SUCCESS_SERVER;
                }
            }
        }

        // HV touch protection: only when actually energized at >= 20 kV without LOTO and without insulated tool.
        if (be.isEnergized() && !be.isLotoLocked() && !TransformerBushingBlock.isInsulatedTool(stack)) {
            if (level instanceof ServerLevel serverLevel) {
                player.hurtServer(serverLevel, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.transformer.hv_shock"));
            return InteractionResult.FAIL;
        }

        // Revalidate once on interaction (event-driven, zero tick polling) and open HMI.
        be.revalidateStructure();
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
        }
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("hmi.syscore_power.transformer.title");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player p) {
                return new TransformerMenu(containerId, inventory, pos);
            }
        }, buf -> buf.writeBlockPos(pos));
        return InteractionResult.SUCCESS_SERVER;
    }

    private static void sendOverlay(Player player, Component msg) {
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.sendOverlayMessage(msg);
        } else {
            player.sendSystemMessage(msg);
        }
    }

    public static BlockState applyState(BlockState state, boolean formed, PowerVisualState visual, boolean loto) {
        return state.setValue(FORMED, formed)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(LOTO_LOCKED, loto);
    }
}
