package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Block entity type register of the add-on. */
public final class PowerBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,
                    SysCorePowerConstants.MOD_ID);

    private PowerBlockEntities() {
    }
}