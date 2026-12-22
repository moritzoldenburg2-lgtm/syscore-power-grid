package de.mts.syscore.power.platform.storage;

import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.storage.StorageFamily;
import de.mts.syscore.power.core.storage.StorageMediumRequirement;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState;
import de.mts.syscore.power.platform.menu.EnergyStorageMenu;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlock;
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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;

/** Block for UPS, 48V exotic UPS, battery cabinets, BESS controllers, and SMES controllers. */
public class EnergyStorageBlock extends Block implements EntityBlock {

    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    public static final EnumProperty<SwitchboardVisualState> POWER_VISUAL_STATE =
            EnumProperty.create("power_visual_state", SwitchboardVisualState.class);
    public static final BooleanProperty LOTO_LOCKED = BooleanProperty.create("loto_locked");
    public static final IntegerProperty SOC_LEVEL = IntegerProperty.create("soc_level", 0, 4);

    // Compact wall-mount silhouette [2, 1, 6]..[14, 15, 16] rotated per FACING.
    private static final VoxelShape EXOTIC_NORTH = Block.box(2, 1, 6, 14, 15, 16);
    private static final VoxelShape EXOTIC_SOUTH = Block.box(2, 1, 0, 14, 15, 10);
    private static final VoxelShape EXOTIC_WEST = Block.box(6, 1, 2, 16, 15, 14);
    private static final VoxelShape EXOTIC_EAST = Block.box(0, 1, 2, 10, 15, 14);

    private final StorageFamily family;
    private final IPowerTier tier;

    public EnergyStorageBlock(StorageFamily family, IPowerTier tier, Properties props) {
        super(props);
        this.family = family;
        this.tier = tier;
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(FORMED, !family.isMultiblock())
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.OFF)
                .setValue(LOTO_LOCKED, false)
                .setValue(SOC_LEVEL, 0));
    }

    public StorageFamily family() {
        return family;
    }

    public IPowerTier tier() {
        return tier;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FORMED, POWER_VISUAL_STATE, LOTO_LOCKED, SOC_LEVEL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (family == StorageFamily.EXOTIC_UPS_48V) {
            return switch (state.getValue(FACING)) {
                case SOUTH -> EXOTIC_SOUTH;
                case WEST -> EXOTIC_WEST;
                case EAST -> EXOTIC_EAST;
                default -> EXOTIC_NORTH;
            };
        }
        return Shapes.block();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergyStorageBlockEntity(PowerBlockEntities.ENERGY_STORAGE_BE.get(), pos, state, family, tier);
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
        if (!(level.getBlockEntity(pos) instanceof EnergyStorageBlockEntity be)) {
            return InteractionResult.PASS;
        }

        // Safe electrolyte / cryo SF6 bucket interaction before HV touch shock check.
        StorageMediumRequirement req = be.state().spec().medium();
        if (req.isRequired() && !stack.isEmpty() && (!be.isEnergized() || be.isLotoLocked())) {
            PowerFluids.Entry entry = PowerFluids.entries().get(req.fluidPath());
            if (entry != null) {
                Item fullBucket = entry.bucket().get();
                if (stack.is(fullBucket)) {
                    if (be.state().spec().mediumCapacityMb() - be.state().mediumAmountMb() >= 1_000) {
                        be.addMediumMb(1_000);
                        if (!player.isCreative()) {
                            stack.shrink(1);
                            player.getInventory().placeItemBackInInventory(new ItemStack(Items.BUCKET));
                        }
                        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 1.0f);
                        sendOverlay(player, Component.translatable("block.syscore_power.storage.medium_filled",
                                be.state().mediumAmountMb(), be.state().spec().mediumCapacityMb()));
                        return InteractionResult.SUCCESS_SERVER;
                    }
                    sendOverlay(player, Component.translatable("block.syscore_power.storage.medium_full",
                            be.state().mediumAmountMb(), be.state().spec().mediumCapacityMb()));
                    return InteractionResult.FAIL;
                }
                if (stack.is(Items.BUCKET) && be.state().mediumAmountMb() >= 1_000) {
                    be.drainMediumMb(1_000);
                    if (!player.isCreative()) {
                        stack.shrink(1);
                        player.getInventory().placeItemBackInInventory(new ItemStack(fullBucket));
                    }
                    level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8f, 1.0f);
                    sendOverlay(player, Component.translatable("block.syscore_power.storage.medium_drained",
                            be.state().mediumAmountMb(), be.state().spec().mediumCapacityMb()));
                    return InteractionResult.SUCCESS_SERVER;
                }
            }
        }

        if (be.isEnergized() && !be.isLotoLocked() && !TransformerBushingBlock.isInsulatedTool(stack)) {
            if (level instanceof ServerLevel serverLevel) {
                player.hurtServer(serverLevel, player.damageSources().generic(), 4.0f);
            }
            player.sendSystemMessage(Component.translatable("block.syscore_power.storage.hv_shock"));
            return InteractionResult.FAIL;
        }

        if (be.state().spec().family().isMultiblock()) {
            be.revalidateStructure();
        }
        be.refreshLocalClampCoupling();
        if (player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, be.buildSyncPayload());
        }
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("hmi.syscore_power.storage.title");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player p) {
                return new EnergyStorageMenu(containerId, inventory, pos);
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

    public static BlockState applyState(BlockState state, boolean formed, PowerVisualState visual,
                                        boolean loto, int socLevel) {
        int clampedSoc = Math.max(0, Math.min(4, socLevel));
        return state.setValue(FORMED, formed)
                .setValue(POWER_VISUAL_STATE, SwitchboardVisualState.of(visual))
                .setValue(LOTO_LOCKED, loto)
                .setValue(SOC_LEVEL, clampedSoc);
    }
}
