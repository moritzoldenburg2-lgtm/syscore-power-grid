package de.mts.syscore.power.platform.transformer;

import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

/**
 * Block entity for a voltage-scaled bushing. When bound to a formed transformer or
 * FE converter controller, delegates {@link IPowerEndpoint} directly to it.
 */
public class TransformerBushingBlockEntity extends BlockEntity implements IPowerEndpoint {

    public enum BushingRole {
        NONE,
        TRANSFORMER_PRIMARY,
        TRANSFORMER_SECONDARY,
        CONVERTER_GRID
    }

    @Nullable
    private BlockPos boundControllerPos;
    private BushingRole role = BushingRole.NONE;

    public TransformerBushingBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public @Nullable BlockPos boundControllerPos() {
        return boundControllerPos;
    }

    public BushingRole role() {
        return role;
    }

    public void bindController(BlockPos controllerPos, BushingRole newRole) {
        if (controllerPos == null || newRole == null) {
            return;
        }
        boolean changed = !controllerPos.equals(this.boundControllerPos) || this.role != newRole;
        this.boundControllerPos = controllerPos.immutable();
        this.role = newRole;
        if (changed) {
            setChanged();
            if (level != null && !level.isClientSide()) {
                DirtyIndex.markDirty(level, worldPosition);
                level.invalidateCapabilities(worldPosition);
            }
        }
    }

    public void unbindController(BlockPos controllerPos) {
        if (this.boundControllerPos != null && this.boundControllerPos.equals(controllerPos)) {
            this.boundControllerPos = null;
            this.role = BushingRole.NONE;
            setChanged();
            if (level != null && !level.isClientSide()) {
                DirtyIndex.markDirty(level, worldPosition);
                level.invalidateCapabilities(worldPosition);
            }
        }
    }

    public boolean isBoundControllerLotoLocked() {
        if (level == null || boundControllerPos == null) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(boundControllerPos);
        if (be instanceof TransformerControllerBlockEntity tr) {
            return tr.isLotoLocked();
        }
        if (be instanceof FeConverterControllerBlockEntity cv) {
            return cv.isLotoLocked();
        }
        return false;
    }

    @Override
    public VoltageTier voltageTier() {
        if (getBlockState().getBlock() instanceof TransformerBushingBlock b) {
            return b.voltageTier();
        }
        return VoltageTier.AC_230V;
    }

    @Override
    public boolean canConnect(Direction side) {
        return true;
    }

    @Override
    public boolean isConducting() {
        if (level == null || boundControllerPos == null) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(boundControllerPos);
        if (be instanceof TransformerControllerBlockEntity tr) {
            return tr.state().canOperate();
        }
        if (be instanceof FeConverterControllerBlockEntity cv) {
            return cv.state().canOperate();
        }
        return false;
    }

    @Override
    public long maxRatedWatts() {
        if (level == null || boundControllerPos == null) {
            return voltageTier().maxWatts();
        }
        BlockEntity be = level.getBlockEntity(boundControllerPos);
        if (be instanceof TransformerControllerBlockEntity tr) {
            return tr.state().tier().nominalWatts();
        }
        if (be instanceof FeConverterControllerBlockEntity cv) {
            return cv.state().tier().nominalWatts();
        }
        return voltageTier().maxWatts();
    }

    @Override
    public long currentLoadWatts() {
        if (level == null || boundControllerPos == null) {
            return 0L;
        }
        BlockEntity be = level.getBlockEntity(boundControllerPos);
        if (be instanceof TransformerControllerBlockEntity tr) {
            return Math.round(role == BushingRole.TRANSFORMER_PRIMARY
                    ? tr.state().lastInputWatts()
                    : tr.state().lastOutputWatts());
        }
        if (be instanceof FeConverterControllerBlockEntity cv) {
            return Math.round(cv.state().lastWatts());
        }
        return 0L;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (boundControllerPos != null) {
            output.putLong("boundController", boundControllerPos.asLong());
            output.putString("role", role.name());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        long packed = input.getLongOr("boundController", Long.MIN_VALUE);
        if (packed != Long.MIN_VALUE) {
            this.boundControllerPos = BlockPos.of(packed);
            String rawRole = input.getString("role").orElse(BushingRole.NONE.name());
            try {
                this.role = BushingRole.valueOf(rawRole);
            } catch (IllegalArgumentException ignored) {
                this.role = BushingRole.NONE;
            }
        } else {
            this.boundControllerPos = null;
            this.role = BushingRole.NONE;
        }
    }
}
