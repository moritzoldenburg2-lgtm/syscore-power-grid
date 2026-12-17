package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Block register (Phase 1: liquid blocks of the add-on fluids only). */
public final class PowerBlocks {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SysCorePowerConstants.MOD_ID);

    private PowerBlocks() {
    }
}
