package de.mts.syscore.power.client;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.registry.PowerFluids;
import de.mts.syscore.power.client.screen.SwitchboardClientData;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.platform.network.PowerSwitchboardNetwork;
import de.mts.syscore.power.platform.network.SwitchboardSyncPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import de.mts.syscore.power.client.screen.SwitchboardScreen;
import de.mts.syscore.power.platform.menu.SwitchboardMenu;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.fluid.FluidTintSources;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/** Client entry point: fluid models and fog tint for the add-on fluids. */
@Mod(value = SysCorePowerConstants.MOD_ID, dist = Dist.CLIENT)
public final class SysCorePowerClient {

    public SysCorePowerClient(IEventBus modEventBus) {
        modEventBus.addListener(this::onRegisterFluidModels);
        modEventBus.addListener(this::onRegisterClientExtensions);
        modEventBus.addListener(this::onRegisterMenuScreens);
        // Client-side sync handler bridge: the payload registration itself lives in
        // the common PowerSwitchboardNetwork (dedicated-server safe, no client imports).
        PowerSwitchboardNetwork.setClientSyncHandler(SysCorePowerClient::onSwitchboardSync);
        de.mts.syscore.power.platform.network.PowerPhase3Network.setTransformerSyncHandler(
                payload -> de.mts.syscore.power.client.screen.TransformerClientData.set(
                        de.mts.syscore.power.client.screen.TransformerClientData.fromPayload(payload)));
        de.mts.syscore.power.platform.network.PowerPhase3Network.setFeConverterSyncHandler(
                payload -> de.mts.syscore.power.client.screen.FeConverterClientData.set(
                        de.mts.syscore.power.client.screen.FeConverterClientData.fromPayload(payload)));
        de.mts.syscore.power.platform.network.PowerPhase4Network.setGeneratorSyncHandler(
                payload -> de.mts.syscore.power.client.screen.GeneratorClientData.set(
                        de.mts.syscore.power.client.screen.GeneratorClientData.fromPayload(payload)));
        de.mts.syscore.power.platform.network.PowerPhase4Network.setStorageSyncHandler(
                payload -> de.mts.syscore.power.client.screen.EnergyStorageClientData.set(
                        de.mts.syscore.power.client.screen.EnergyStorageClientData.fromPayload(payload)));
        de.mts.syscore.power.platform.network.PowerPhase5Network.setRenewableSyncHandler(
                payload -> de.mts.syscore.power.client.screen.RenewableClientData.set(
                        de.mts.syscore.power.client.screen.RenewableClientData.fromPayload(payload)));
    }

    /** Applies an incoming switchboard sync snapshot to the client data bridge. */
    private static void onSwitchboardSync(SwitchboardSyncPayload payload) {
        List<de.mts.syscore.power.core.cabinet.TerminalModuleKind> modules = new ArrayList<>();
        if (payload.modules() != null) {
            for (String name : payload.modules()) {
                try {
                    modules.add(TerminalModuleKind.valueOf(name));
                } catch (IllegalArgumentException ignored) {
                    // Unknown module kind: skip.
                }
            }
        }
        SwitchboardClientData.set(payload.pos(), SwitchboardClientData.fromSyncPayload(payload, modules));
    }

    /**
     * Registers the switchboard HMI screen for its container menu type.
     * The {@code ScreenConstructor} bridge is required because the vanilla
     * interface is package-private in this Minecraft version.
     */
    private void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(SwitchboardMenu.MENU_TYPE.get(),
                (SwitchboardMenu menu, net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) -> new SwitchboardScreen(menu, playerInventory, title));
        event.register(de.mts.syscore.power.platform.menu.TransformerMenu.MENU_TYPE.get(),
                (de.mts.syscore.power.platform.menu.TransformerMenu menu,
                 net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) ->
                        new de.mts.syscore.power.client.screen.TransformerScreen(menu, playerInventory, title));
        event.register(de.mts.syscore.power.platform.menu.FeConverterMenu.MENU_TYPE.get(),
                (de.mts.syscore.power.platform.menu.FeConverterMenu menu,
                 net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) ->
                        new de.mts.syscore.power.client.screen.FeConverterScreen(menu, playerInventory, title));
        event.register(de.mts.syscore.power.platform.menu.GeneratorMenu.MENU_TYPE.get(),
                (de.mts.syscore.power.platform.menu.GeneratorMenu menu,
                 net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) ->
                        new de.mts.syscore.power.client.screen.GeneratorScreen(menu, playerInventory, title));
        event.register(de.mts.syscore.power.platform.menu.EnergyStorageMenu.MENU_TYPE.get(),
                (de.mts.syscore.power.platform.menu.EnergyStorageMenu menu,
                 net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) ->
                        new de.mts.syscore.power.client.screen.EnergyStorageScreen(menu, playerInventory, title));
        event.register(de.mts.syscore.power.platform.menu.RenewableMenu.MENU_TYPE.get(),
                (de.mts.syscore.power.platform.menu.RenewableMenu menu,
                 net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.network.chat.Component title) ->
                        new de.mts.syscore.power.client.screen.RenewableScreen(menu, playerInventory, title));
    }

    private void onRegisterFluidModels(RegisterFluidModelsEvent event) {
        Material waterStill = new Material(Identifier.withDefaultNamespace("block/water_still"));
        Material waterFlow = new Material(Identifier.withDefaultNamespace("block/water_flow"));
        Material moltenStill = new Material(Identifier.fromNamespaceAndPath("syscore", "block/molten_still"));
        Material moltenFlow = new Material(Identifier.fromNamespaceAndPath("syscore", "block/molten_flow"));
        for (PowerFluids.Entry entry : PowerFluids.entries().values()) {
            int argb = 0xFF000000 | entry.spec().baseRgb();
            boolean molten = entry.spec().molten();
            FluidModel.Unbaked model = new FluidModel.Unbaked(
                    molten ? moltenStill : waterStill,
                    molten ? moltenFlow : waterFlow,
                    null,
                    FluidTintSources.constant(argb));
            event.register(model, entry.source(), entry.flowing());
        }
    }

    private void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        for (PowerFluids.Entry entry : PowerFluids.entries().values()) {
            final float r = ((entry.spec().baseRgb() >> 16) & 0xFF) / 255.0f;
            final float g = ((entry.spec().baseRgb() >> 8) & 0xFF) / 255.0f;
            final float b = (entry.spec().baseRgb() & 0xFF) / 255.0f;
            event.registerFluidType(new IClientFluidTypeExtensions() {
                @Override
                public void modifyFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance,
                                           float darkenWorldAmount, Vector4f fluidFogColor) {
                    fluidFogColor.set(r, g, b, 1.0f);
                }
            }, entry.fluidType());
        }
    }
}
