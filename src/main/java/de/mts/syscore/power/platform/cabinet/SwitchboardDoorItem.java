package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardDoorVariant;
import de.mts.syscore.power.registry.PowerBlocks;
import de.mts.syscore.power.registry.PowerItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Polymorphic switchboard door item.
 *
 * <ul>
 *   <li>Right-click on a {@code HALF_BLOCK_LV} cabinet: mounts the door directly into the
 *       cabinet BlockState ({@code DOOR_VARIANT}, {@code DOOR_OPEN = false}).</li>
 *   <li>Right-click on a {@code FULL_BLOCK_HV} cabinet: places the 2 px thin
 *       {@link SwitchboardDoorBlock} in the block in front of the cabinet
 *       (z = 14..16 local). Tall doors are a 2-block LOWER/UPPER compound.</li>
 *   <li>Right-click on an existing door block: toggles open/closed.</li>
 * </ul>
 */
public class SwitchboardDoorItem extends Item {

    public enum DoorSize {
        SMALL,
        TALL
    }

    private final DoorSize size;
    private final DoorVariant variant;

    public SwitchboardDoorItem(Properties props, DoorSize size, DoorVariant variant) {
        super(props);
        this.size = size;
        this.variant = variant;
    }

    public DoorSize size() {
        return size;
    }

    public DoorVariant variant() {
        return variant;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction side = context.getClickedFace();
        Player player = context.getPlayer();
        BlockState state = level.getBlockState(pos);
        BlockPos target = pos.relative(side);

        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        // 1) Mount into LV half-block cabinet BlockState.
        if (state.getBlock() instanceof SwitchboardBlock cabinet && cabinet.isHalfBlock()) {
            if (size == DoorSize.TALL) {
                // Tall doors do not fit LV half-block cabinets.
                if (player != null) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                            "block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".door.too_tall"));
                }
                return InteractionResult.FAIL;
            }
            if (state.getValue(SwitchboardBlock.DOOR_VARIANT) != SwitchboardDoorVariant.NONE) {
                return InteractionResult.FAIL;
            }
            BlockState updated = SwitchboardBlock.applyDoor(state, variant, false);
            level.setBlock(pos, updated, net.minecraft.world.level.block.Block.UPDATE_ALL);
            // Synchronize bay + blockstate + client sync via the block entity.
            if (level.getBlockEntity(pos) instanceof SwitchboardBlockEntity be) {
                be.setDoor(variant, false);
            }
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.8f, 1.0f);
            if (player != null && !player.isCreative()) {
                context.getItemInHand().shrink(1);
            }
            return InteractionResult.SUCCESS;
        }

        // 2) Place the thin door block in front of an HV full-block cabinet.
        if (state.getBlock() instanceof SwitchboardBlock cabinet && !cabinet.isHalfBlock()) {
            Direction facing = state.getValue(SwitchboardBlock.FACING);
            if (side != facing) {
                return InteractionResult.PASS;
            }
            // Target (and for TALL also the block above) must be free/replaceable.
            if (!level.getBlockState(target).canBeReplaced()) {
                return InteractionResult.FAIL;
            }
            if (size == DoorSize.TALL && !level.getBlockState(target.above()).canBeReplaced()) {
                return InteractionResult.FAIL;
            }
            return placeDoorBlock(level, target, facing, player, context.getItemInHand());
        }

        // 3) Toggle an existing door block (tall doors toggle BOTH halves in sync).
        if (state.getBlock() instanceof SwitchboardDoorBlock) {
            boolean open = state.getValue(SwitchboardDoorBlock.OPEN);
            boolean targetOpen = !open;
            level.setBlock(pos, state.setValue(SwitchboardDoorBlock.OPEN, targetOpen),
                    net.minecraft.world.level.block.Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof SwitchboardDoorBlockEntity doorBe) {
                doorBe.setOpen(targetOpen);
            }
            // Tall compound: toggle the other half synchronously.
            BlockPos otherHalf = state.getValue(SwitchboardDoorBlock.UPPER) ? pos.below() : pos.above();
            BlockState otherState = level.getBlockState(otherHalf);
            if (otherState.getBlock() instanceof SwitchboardDoorBlock
                    && otherState.getValue(SwitchboardDoorBlock.UPPER) != state.getValue(SwitchboardDoorBlock.UPPER)
                    && otherState.getValue(SwitchboardDoorBlock.FACING) == state.getValue(SwitchboardDoorBlock.FACING)
                    && otherState.getValue(SwitchboardDoorBlock.DOOR_VARIANT) == state.getValue(SwitchboardDoorBlock.DOOR_VARIANT)) {
                level.setBlock(otherHalf, otherState.setValue(SwitchboardDoorBlock.OPEN, targetOpen),
                        net.minecraft.world.level.block.Block.UPDATE_ALL);
                if (level.getBlockEntity(otherHalf) instanceof SwitchboardDoorBlockEntity otherBe) {
                    otherBe.setOpen(targetOpen);
                }
            }
            // Synchronize the cabinet behind the door — ONLY when it actually carries a
            // bay door variant. NEVER write door_variant onto plain HV full-block cabinets.
            BlockPos behind = pos.relative(state.getValue(SwitchboardDoorBlock.FACING).getOpposite());
            if (level.getBlockState(behind).getBlock() instanceof SwitchboardBlock
                    && level.getBlockEntity(behind) instanceof SwitchboardBlockEntity be) {
                DoorVariant bayDoor = be.bay().doorVariant();
                if (bayDoor != DoorVariant.NONE) {
                    be.setDoor(bayDoor, targetOpen);
                }
            }
            level.playSound(null, pos,
                    open ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN,
                    SoundSource.BLOCKS, 0.8f, 1.0f);
            return InteractionResult.SUCCESS;
        }

        return InteractionResult.PASS;
    }

    private InteractionResult placeDoorBlock(Level level, BlockPos target, Direction facing,
                                             Player player, ItemStack stack) {
        BlockState doorState = PowerItems.SWITCHBOARD_DOOR_BLOCK.get().defaultBlockState()
                .setValue(SwitchboardDoorBlock.FACING, facing)
                .setValue(SwitchboardDoorBlock.DOOR_VARIANT,
                        SwitchboardDoorVariant.of(variant))
                .setValue(SwitchboardDoorBlock.TALL, size == DoorSize.TALL)
                .setValue(SwitchboardDoorBlock.OPEN, false);
        if (size == DoorSize.TALL) {
            BlockState upperState = doorState.setValue(SwitchboardDoorBlock.UPPER, true);
            if (!level.setBlock(target, doorState, net.minecraft.world.level.block.Block.UPDATE_ALL)
                    || !level.setBlock(target.above(), upperState, net.minecraft.world.level.block.Block.UPDATE_ALL)) {
                return InteractionResult.FAIL;
            }
            ((SwitchboardDoorBlock) PowerItems.SWITCHBOARD_DOOR_BLOCK.get()).updateHinge(level, target);
            ((SwitchboardDoorBlock) PowerItems.SWITCHBOARD_DOOR_BLOCK.get()).updateHinge(level, target.above());
        } else {
            if (!level.setBlock(target, doorState, net.minecraft.world.level.block.Block.UPDATE_ALL)) {
                return InteractionResult.FAIL;
            }
            ((SwitchboardDoorBlock) PowerItems.SWITCHBOARD_DOOR_BLOCK.get()).updateHinge(level, target);
        }
        level.playSound(null, target, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.8f, 1.0f);
        if (player != null && !player.isCreative()) {
            stack.shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}