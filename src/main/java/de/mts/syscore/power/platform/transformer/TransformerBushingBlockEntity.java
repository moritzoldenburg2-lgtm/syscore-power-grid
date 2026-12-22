package de.mts.syscore.power.platform.transformer;

import de.mts.syscore.api.power.DirtyIndex;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.IPowerSource;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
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
 * FE converter controller, delegates {@link IPowerEndpoint} (and {@link IPowerSource}
 * for {@code FE_TO_GRID} converters) directly to it.
 */
public class TransformerBushingBlockEntity extends BlockEntity implements IPowerEndpoint {

    public enum BushingRole {
        NONE,
        TRANSFORMER_PRIMARY,
        TRANSFORMER_SECONDARY,
        CONVERTER_GRID,
        GENERATOR_GRID,
        STORAGE_GRID,
        WIND_TURBINE_GRID
    }

    @Nullable
    private BlockPos boundControllerPos;
    private BushingRole role = BushingRole.NONE;
    private double liveVolts;

    public TransformerBushingBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public @Nullable BlockPos boundControllerPos() {
        return boundControllerPos;
    }

    public BushingRole role() {
        return role;
    }

    public double liveVolts() {
        return liveVolts;
    }

    public void setLiveVolts(double liveVolts) {
        this.liveVolts = Math.max(0.0, liveVolts);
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
            this.liveVolts = 0.0;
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
        if (be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen) {
            return gen.isLotoLocked();
        }
        if (be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.isLotoLocked();
        }
        if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.isLotoLocked();
        }
        return false;
    }

    /** True only when this HV bushing (>= 20 kV) is actually energized and not LOTO-locked. */
    public boolean isEnergized() {
        if (voltageTier().nominalVolts() < 20_000 || isBoundControllerLotoLocked()) {
            return false;
        }
        if (liveVolts >= 20_000.0) {
            return true;
        }
        if (level == null || boundControllerPos == null) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(boundControllerPos);
        if (be instanceof TransformerControllerBlockEntity tr) {
            return tr.isEnergized();
        }
        if (be instanceof FeConverterControllerBlockEntity cv) {
            return cv.isEnergized();
        }
        if (be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen) {
            return gen.isEnergized();
        }
        if (be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.isEnergized();
        }
        if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.isEnergized();
        }
        return false;
    }

    /** Exposes {@link IPowerSource} when bound to an FE_TO_GRID converter, generator, storage, or wind turbine controller. */
    public @Nullable IPowerSource asPowerSource() {
        if (level == null || boundControllerPos == null) {
            return null;
        }
        if (role == BushingRole.GENERATOR_GRID
                && level.getBlockEntity(boundControllerPos) instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen
                && gen.state().spec().family().producesActivePower()) {
            return gen.asPowerSource();
        }
        if (role == BushingRole.STORAGE_GRID
                && level.getBlockEntity(boundControllerPos) instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.asPowerSource();
        }
        if (role == BushingRole.WIND_TURBINE_GRID
                && level.getBlockEntity(boundControllerPos) instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.asPowerSource();
        }
        if (role != BushingRole.CONVERTER_GRID) {
            return null;
        }
        if (!(level.getBlockEntity(boundControllerPos) instanceof FeConverterControllerBlockEntity cv)) {
            return null;
        }
        if (cv.state().direction() != ConverterDirection.FE_TO_GRID) {
            return null;
        }
        return new IPowerSource() {
            @Override
            public VoltageTier voltageTier() {
                return TransformerBushingBlockEntity.this.voltageTier();
            }

            @Override
            public boolean canConnect(Direction side) {
                return TransformerBushingBlockEntity.this.canConnect(side);
            }

            @Override
            public boolean isConducting() {
                return cv.state().canOperate();
            }

            @Override
            public long maxRatedWatts() {
                return cv.state().tier().nominalWatts();
            }

            @Override
            public long currentLoadWatts() {
                return Math.round(cv.state().lastWatts());
            }

            @Override
            public SourcePriority priority() {
                return SourcePriority.FE_INFEED;
            }

            @Override
            public long availableWatts() {
                return Math.round(cv.state().availableGridOutputWatts());
            }

            @Override
            public boolean supportsDroopSharing() {
                return false;
            }
        };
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
        if (be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen) {
            return gen.state().canOperate();
        }
        if (be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.state().canOperate();
        }
        if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.state().canOperate();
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
        if (be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen) {
            return gen.maxRatedWatts();
        }
        if (be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.maxRatedWatts();
        }
        if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.maxRatedWatts();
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
        if (be instanceof de.mts.syscore.power.platform.generation.GeneratorBlockEntity gen) {
            return gen.currentLoadWatts();
        }
        if (be instanceof de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity st) {
            return st.currentLoadWatts();
        }
        if (be instanceof de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity wt) {
            return wt.currentLoadWatts();
        }
        return 0L;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.registerBushing(level.dimension(), worldPosition.asLong(), this);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterBushing(level.dimension(), pos.asLong());
        }
        super.preRemoveSideEffects(pos, state);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide()) {
            PowerProtectionRuntime.unregisterBushing(level.dimension(), worldPosition.asLong());
        }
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
