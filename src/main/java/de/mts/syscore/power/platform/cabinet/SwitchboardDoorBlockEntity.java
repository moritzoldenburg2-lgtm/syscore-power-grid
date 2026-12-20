package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Block entity of the switchboard door block ({@code switchboard_door}).
 *
 * <p>Persists the open state independently of the BlockState so the door keeps
 * its open/closed position across chunk reloads. The cabinet behind the door
 * remains the authoritative source for the bay door variant; this entity only
 * mirrors the {@code OPEN} flag of the physical door block.
 */
public class SwitchboardDoorBlockEntity extends BlockEntity {

    private boolean open;

    public SwitchboardDoorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Supplier-compatible constructor for the BlockEntityType registration. */
    public SwitchboardDoorBlockEntity(BlockPos pos, BlockState state) {
        this(de.mts.syscore.power.registry.PowerBlockEntities.SWITCHBOARD_DOOR_BE.get(), pos, state);
    }

    public boolean isOpen() {
        return open;
    }

    /**
     * Sets the open state and mirrors it into the BlockState ({@code OPEN} property)
     * so visuals and collision update immediately.
     */
    public void setOpen(boolean open) {
        this.open = open;
        setChanged();
        if (level != null && !level.isClientSide() && worldPosition != null) {
            BlockState state = level.getBlockState(worldPosition);
            if (state.getBlock() instanceof SwitchboardDoorBlock
                    && state.getValue(SwitchboardDoorBlock.OPEN) != open) {
                level.setBlock(worldPosition, state.setValue(SwitchboardDoorBlock.OPEN, open),
                        net.minecraft.world.level.block.Block.UPDATE_ALL);
            }
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("open", open);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        open = input.getBooleanOr("open", false);
    }
}