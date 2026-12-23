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

    public SysCorePowerClient(IEventBus modEventBus, net.neoforged.fml.ModContainer modContainer) {
        modContainer.registerConfig(
                net.neoforged.fml.config.ModConfig.Type.CLIENT,
                SysCorePowerClientConfig.SPEC,
                "syscore_power-client.toml");
        de.mts.syscore.power.platform.effects.PowerEffectsHelper.setParticlesEnabledSupplier(
                SysCorePowerClientConfig::industrialParticlesEnabled);

        modEventBus.addListener(this::onRegisterFluidModels);
        modEventBus.addListener(this::onRegisterClientExtensions);
        modEventBus.addListener(this::onRegisterMenuScreens);
        modEventBus.addListener(this::onRegisterRenderers);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(this::onPlaySound);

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

    private void onRegisterRenderers(
            net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                de.mts.syscore.power.registry.PowerBlockEntities.LARGE_WIND_TURBINE_BE.get(),
                de.mts.syscore.power.client.render.LargeWindTurbineRenderer::new);
        event.registerBlockEntityRenderer(
                de.mts.syscore.power.registry.PowerBlockEntities.SMALL_WIND_TURBINE_BE.get(),
                de.mts.syscore.power.client.render.SmallWindTurbineRenderer::new);
        event.registerBlockEntityRenderer(
                de.mts.syscore.power.registry.PowerBlockEntities.GENERATOR_BE.get(),
                de.mts.syscore.power.client.render.GeneratorKineticRenderer::new);
        event.registerBlockEntityRenderer(
                de.mts.syscore.power.registry.PowerBlockEntities.SWITCHBOARD_DOOR_BE.get(),
                de.mts.syscore.power.client.render.SwitchboardDoorRenderer::new);
    }

    private void onPlaySound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        net.minecraft.client.resources.sounds.SoundInstance s = event.getSound();
        if (s == null || s.getIdentifier() == null) {
            return;
        }
        if (!SysCorePowerConstants.MOD_ID.equals(s.getIdentifier().getNamespace())) {
            return;
        }
        double scale = SysCorePowerClientConfig.soundscapeVolume();
        if (scale <= 0.001) {
            event.setSound(null);
            return;
        }
        if (scale < 0.999) {
            final net.minecraft.client.resources.sounds.SoundInstance delegate = s;
            final float factor = (float) scale;
            event.setSound(new net.minecraft.client.resources.sounds.SoundInstance() {
                @Override
                public Identifier getIdentifier() {
                    return delegate.getIdentifier();
                }

                @Override
                public net.minecraft.client.sounds.WeighedSoundEvents resolve(
                        net.minecraft.client.sounds.SoundManager soundManager) {
                    return delegate.resolve(soundManager);
                }

                @Override
                public net.minecraft.client.resources.sounds.Sound getSound() {
                    return delegate.getSound();
                }

                @Override
                public net.minecraft.sounds.SoundSource getSource() {
                    return delegate.getSource();
                }

                @Override
                public boolean isLooping() {
                    return delegate.isLooping();
                }

                @Override
                public boolean isRelative() {
                    return delegate.isRelative();
                }

                @Override
                public int getDelay() {
                    return delegate.getDelay();
                }

                @Override
                public float getVolume() {
                    return delegate.getVolume() * factor;
                }

                @Override
                public float getPitch() {
                    return delegate.getPitch();
                }

                @Override
                public double getX() {
                    return delegate.getX();
                }

                @Override
                public double getY() {
                    return delegate.getY();
                }

                @Override
                public double getZ() {
                    return delegate.getZ();
                }

                @Override
                public Attenuation getAttenuation() {
                    return delegate.getAttenuation();
                }

                @Override
                public boolean canStartSilent() {
                    return delegate.canStartSilent();
                }

                @Override
                public boolean canPlaySound() {
                    return delegate.canPlaySound();
                }
            });
        }
    }

    /** Applies an incoming switchboard sync snapshot to the client data bridge. */
    private static void onSwitchboardSync(SwitchboardSyncPayload payload) {
        List<TerminalModuleKind> modules = new ArrayList<>();
        List<de.mts.syscore.api.key.Key> moduleKeys = new ArrayList<>();
        if (payload.modules() != null) {
            for (String name : payload.modules()) {
                de.mts.syscore.power.api.cabinet.TerminalModuleRegistry.resolve(name).ifPresent(desc -> {
                    moduleKeys.add(desc.id());
                    TerminalModuleKind.fromKey(desc.id()).ifPresent(modules::add);
                });
            }
        }
        SwitchboardClientData.set(payload.pos(),
                SwitchboardClientData.fromSyncPayloadWithKeys(payload, modules, moduleKeys));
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
