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
        de.mts.syscore.power.registry.PowerSounds.SOUNDS.register(modEventBus);
        de.mts.syscore.power.platform.menu.SwitchboardMenu.MENU_TYPES.register(modEventBus);
        de.mts.syscore.power.platform.menu.TransformerMenu.bootstrap();
        de.mts.syscore.power.platform.menu.FeConverterMenu.bootstrap();
        de.mts.syscore.power.platform.menu.GeneratorMenu.bootstrap();
        de.mts.syscore.power.platform.menu.EnergyStorageMenu.bootstrap();
        de.mts.syscore.power.platform.menu.RenewableMenu.bootstrap();

        de.mts.syscore.power.platform.protection.PowerProtectionRuntime.bootstrap();
        de.mts.syscore.power.platform.multiblock.PowerMultiblockManager.bootstrap();

        modEventBus.addListener(this::onCommonSetup);
        // RegisterCapabilitiesEvent ist ein MOD-Bus-Event (nicht NeoForge.EVENT_BUS!)
        modEventBus.addListener(PowerCabinetCapabilities::onRegisterCapabilities);
        modEventBus.addListener(PowerSwitchboardNetwork::register);
        modEventBus.addListener(de.mts.syscore.power.platform.network.PowerPhase3Network::register);
        modEventBus.addListener(de.mts.syscore.power.platform.network.PowerPhase4Network::register);
        modEventBus.addListener(de.mts.syscore.power.platform.network.PowerPhase5Network::register);
        modEventBus.addListener(de.mts.syscore.power.gametest.PowerGameTests::onRegisterTestFunctions);
        modEventBus.addListener(de.mts.syscore.power.gametest.PowerGameTests::onRegisterGameTests);
        modEventBus.addListener(this::onRegisterMultiblockBlueprints);
        // Also subscribe on syscore-core's mod bus where SysCoreMod posts RegisterMultiblockBlueprintsEvent.
        net.neoforged.fml.ModList.get().getModContainerById("syscore").ifPresent(container -> {
            IEventBus coreBus = container.getEventBus();
            if (coreBus != null && coreBus != modEventBus) {
                coreBus.addListener(this::onRegisterMultiblockBlueprints);
            }
        });

        // Game bus: clear the static E-Stop circuit registry on server stop so no
        // stale Level references leak across world unload/reload.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent event) ->
                de.mts.syscore.power.platform.cabinet.PowerEStopBridge.clearAll());
    }

    private void onRegisterMultiblockBlueprints(
            de.mts.syscore.api.platform.RegisterMultiblockBlueprintsEvent event) {
        var registry = de.mts.syscore.api.multiblock.MultiblockBlueprintRegistry.instance();
        for (var bp : de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints.all()) {
            if (registry.get(bp.id()).isEmpty()) {
                event.register(bp.id(), bp);
            }
        }
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            PowerCableBootstrap.registerCables();
            var registry = de.mts.syscore.api.multiblock.MultiblockBlueprintRegistry.instance();
            if (!registry.isFrozen()) {
                de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints.registerAll(registry);
            }
        });
    }
}
