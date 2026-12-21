package de.mts.syscore.power;

import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.platform.PowerCableBootstrap;
import de.mts.syscore.power.platform.cabinet.PowerCabinetCapabilities;
import de.mts.syscore.power.platform.network.PowerSwitchboardNetwork;
import de.mts.syscore.power.registry.PowerBlockEntities;
import de.mts.syscore.power.registry.PowerBlocks;
import de.mts.syscore.power.registry.PowerCreativeTabs;
import de.mts.syscore.power.registry.PowerFluids;
import de.mts.syscore.power.registry.PowerGridToolActions;
import de.mts.syscore.power.registry.PowerItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Entry point of SysCore: Power &amp; Grid (Phase 1: content foundation). */
@Mod(SysCorePowerConstants.MOD_ID)
public final class SysCorePowerMod {

    public SysCorePowerMod(IEventBus modEventBus) {
        PowerGridLockouts.bootstrap();
        PowerGridToolActions.bootstrap();

        PowerBlocks.BLOCKS.register(modEventBus);
        PowerItems.ITEMS.register(modEventBus);
        PowerFluids.FLUID_TYPES.register(modEventBus);
        PowerFluids.FLUIDS.register(modEventBus);
        PowerCreativeTabs.TABS.register(modEventBus);
        PowerBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        de.mts.syscore.power.platform.menu.SwitchboardMenu.MENU_TYPES.register(modEventBus);

        de.mts.syscore.power.platform.protection.PowerProtectionRuntime.bootstrap();

        modEventBus.addListener(this::onCommonSetup);
        // RegisterCapabilitiesEvent ist ein MOD-Bus-Event (nicht NeoForge.EVENT_BUS!)
        modEventBus.addListener(PowerCabinetCapabilities::onRegisterCapabilities);
        modEventBus.addListener(PowerSwitchboardNetwork::register);

        // Game bus: clear the static E-Stop circuit registry on server stop so no
        // stale Level references leak across world unload/reload.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent event) ->
                de.mts.syscore.power.platform.cabinet.PowerEStopBridge.clearAll());
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(PowerCableBootstrap::registerCables);
    }
}
