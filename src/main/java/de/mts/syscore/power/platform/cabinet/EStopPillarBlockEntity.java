package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.ArrayList;
import java.util.List;

/**
 * Block entity of the emergency stop pillar ({@code e_stop_pillar}).
 *
 * <p>Holds the pressed state and the list of coupled switch positions. Pressing the
 * pillar triggers the {@link de.mts.syscore.power.core.protection.EStopCircuit} of the
 * platform grid service, which trips all coupled bays with {@code E_STOP}.
 */
public class EStopPillarBlockEntity extends BlockEntity {

    private boolean pressed;
    private final List<BlockPos> coupledSwitches = new ArrayList<>();

    public EStopPillarBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Supplier-compatible constructor for the BlockEntityType registration. */
    public EStopPillarBlockEntity(BlockPos pos, BlockState state) {
        this(de.mts.syscore.power.registry.PowerBlockEntities.E_STOP_PILLAR_BE.get(), pos, state);
    }

    public boolean isPressed() {
        return pressed;
    }

    public void setPressed(boolean pressed) {
        this.pressed = pressed;
        setChanged();
        if (level != null && !level.isClientSide()) {
            de.mts.syscore.api.power.DirtyIndex.markDirty(level, worldPosition);
        }
    }

    public List<BlockPos> coupledSwitches() {
        return List.copyOf(coupledSwitches);
    }

    /** Couples a switch position into this pillar's zone. */
    public void couple(BlockPos switchPos) {
        if (!coupledSwitches.contains(switchPos)) {
            coupledSwitches.add(switchPos.immutable());
            setChanged();
        }
    }

    /** Removes a coupled switch position. */
    public void decouple(BlockPos switchPos) {
        if (coupledSwitches.remove(switchPos)) {
            setChanged();
        }
    }

    /**
     * Presses the pillar: marks the state and returns the coupled switches for the
     * platform-side EStopCircuit trigger.
     */
    public List<BlockPos> press() {
        setPressed(true);
        return coupledSwitches();
    }

    /** Resets the pillar after maintenance. */
    public void reset() {
        setPressed(false);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("pressed", pressed);
        var list = output.list("coupled", com.mojang.serialization.Codec.LONG);
        for (BlockPos pos : coupledSwitches) {
            list.add(pos.asLong());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        pressed = input.getBooleanOr("pressed", false);
        coupledSwitches.clear();
        input.list("coupled", com.mojang.serialization.Codec.LONG).ifPresent(list -> {
            for (long packed : list) {
                coupledSwitches.add(BlockPos.of(packed));
            }
        });
    }
}