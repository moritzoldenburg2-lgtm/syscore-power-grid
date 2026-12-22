package de.mts.syscore.power.platform.generation;

import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.GeneratorMenu;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlock;
import de.mts.syscore.power.registry.PowerBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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
import net.minecraft.world.item.BucketItem;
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
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/** Block for diesel gensets (PT1..PT2), synchronous turbine controllers (PT3..PT6), and synchronous condenser (PT4). */
public class GeneratorBlock extends Block implements EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");

    private final GeneratorFamily family;
    private final IPowerTier tier;

    public GeneratorBlock(GeneratorFamily family, IPowerTier tier, Properties props) {
        super(props);
        this.family = family;
        this.tier = tier;
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(FORMED, !family.isMultiblock())
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.OFF)
                .setValue(LOTO_LOCKED, false));
    }

    public GeneratorFamily family() {
        return family;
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
        return new GeneratorBlockEntity(PowerBlockEntities.GENERATOR_BE.get(), pos, state, family, tier);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    /** Matches compatible combustible / turbine fluids while excluding sf6_gas and molten metals. */
    public static boolean isAcceptedFuelFluid(Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) {
            return false;
        }
        Identifier key = BuiltInRegistries.FLUID.getKey(fluid);
        String path = key.getPath().toLowerCase(Locale.ROOT);
        if (path.contains("sf6") || path.startsWith("molten_")) {
            return false;
        }
        return path.equals("lava")
                || path.contains("diesel")
                || path.contains("fuel")
                || path.contains("biodiesel")
                || path.contains("oil")
                || path.contains("steam")
                || path.contains("gas");
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof GeneratorBlockEntity be)) {
            return InteractionResult.PASS;
        }

        // Safe fuel bucket filling before HV shock check.
        if (be.state().spec().requiresFuel() && !stack.isEmpty() && (!be.isEnergized() || be.isLotoLocked())) {
            if (stack.getItem() instanceof BucketItem bucket && isAcceptedFuelFluid(bucket.content)) {
                if (be.state().spec().fuelCapacityMb() - be.state().fuelAmountMb() >= 1_000) {
                    be.addFuelMb(1_000, bucket.content);
                    if (!player.isCreative()) {
                        stack.shrink(1);
                        player.getInventory().placeItemBackInInventory(new ItemStack(Items.BUCKET));
                    }
                    level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 1.0f);
                    sendOverlay(player, Component.translatable("block.syscore_power.generator.fuel_filled",
                            be.state().fuelAmountMb(), be.state().spec().fuelCapacityMb()));
                    return InteractionResult.SUCCESS_SERVER;
                }
                sendOverlay(player, Component.translatable("block.syscore_power.generator.fuel_full",
                        be.state().fuelAmountMb(), be.state().spec().fuelCapacityMb()));
                return InteractionResult.FAIL;
            }
        }

        if (be.isEnergized() && !be.isLotoLocked() && !TransformerBushingBlock.isInsulatedTool(stack)) {
            if (level instanceof ServerLevel serverLevel) {
                player.hurtServer(serverLevel, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.generator.hv_shock"));
            return InteractionResult.FAIL;
        }

        if (be.state().spec().family().isMultiblock()) {
            be.revalidateStructure();
        }
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
        }
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("hmi.syscore_power.generator.title");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player p) {
                return new GeneratorMenu(containerId, inventory, pos);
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
