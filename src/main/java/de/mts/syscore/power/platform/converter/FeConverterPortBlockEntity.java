package de.mts.syscore.power.platform.converter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import org.jetbrains.annotations.Nullable;

/**
 * Block entity exposing NeoForge {@link EnergyHandler} on a formed FE converter port,
 * delegating all storage/transfer directly to the bound {@link FeConverterControllerBlockEntity}.
 */
public class FeConverterPortBlockEntity extends BlockEntity {

    @Nullable
    private BlockPos boundControllerPos;

    public FeConverterPortBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public @Nullable BlockPos boundControllerPos() {
        return boundControllerPos;
    }

    public void bindController(BlockPos controllerPos) {
        if (controllerPos == null) {
            return;
        }
        boolean changed = !controllerPos.equals(this.boundControllerPos);
        this.boundControllerPos = controllerPos.immutable();
        if (changed) {
            setChanged();
            if (level != null && !level.isClientSide()) {
                level.invalidateCapabilities(worldPosition);
            }
        }
    }

    public void unbindController(BlockPos controllerPos) {
        if (this.boundControllerPos != null && this.boundControllerPos.equals(controllerPos)) {
            this.boundControllerPos = null;
            setChanged();
            if (level != null && !level.isClientSide()) {
                level.invalidateCapabilities(worldPosition);
            }
        }
    }

    public @Nullable EnergyHandler resolveEnergyHandler(@Nullable Direction side) {
        if (level == null || boundControllerPos == null) {
            return null;
        }
        if (level.getBlockEntity(boundControllerPos) instanceof FeConverterControllerBlockEntity controller
                && controller.state().isFormed()) {
            return controller.energyHandler();
        }
        return null;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (boundControllerPos != null) {
            output.putLong("boundController", boundControllerPos.asLong());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        long packed = input.getLongOr("boundController", Long.MIN_VALUE);
        this.boundControllerPos = packed == Long.MIN_VALUE ? null : BlockPos.of(packed);
    }
}
