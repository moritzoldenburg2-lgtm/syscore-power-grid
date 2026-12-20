package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlockEntity;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Set;

/** Block entity type register of the add-on. */
public final class PowerBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,
                    SysCorePowerConstants.MOD_ID);

    /**
     * Block entity type of the emergency stop pillar. The block holder is resolved
     * strictly inside the supplier lambda (no holder.get() at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EStopPillarBlockEntity>>
            E_STOP_PILLAR_BE = BLOCK_ENTITIES.register("e_stop_pillar",
            () -> new BlockEntityType<EStopPillarBlockEntity>(
                    EStopPillarBlockEntity::new,
                    Set.of(de.mts.syscore.power.registry.PowerItems.E_STOP_PILLAR.get())));

    /**
     * Block entity type of the switchboard door. The block holder is resolved
     * strictly inside the supplier lambda (no holder.get() at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SwitchboardDoorBlockEntity>>
            SWITCHBOARD_DOOR_BE = BLOCK_ENTITIES.register("switchboard_door",
            () -> new BlockEntityType<SwitchboardDoorBlockEntity>(
                    SwitchboardDoorBlockEntity::new,
                    Set.of(de.mts.syscore.power.registry.PowerItems.SWITCHBOARD_DOOR_BLOCK.get())));

    private PowerBlockEntities() {
    }
}