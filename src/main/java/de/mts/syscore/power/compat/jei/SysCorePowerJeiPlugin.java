package de.mts.syscore.power.compat.jei;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.client.screen.BasePowerHmiScreen;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.InfoPageDescriptor;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MediaDescriptor;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MultiblockDescriptor;
import de.mts.syscore.power.registry.PowerBlocks;
import de.mts.syscore.power.registry.PowerItems;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * Optional JEI plugin for SysCore: Power &amp; Grid.
 * Loaded reflectively only by JEI via {@link JeiPlugin}; core and server packages never reference JEI.
 */
@JeiPlugin
public final class SysCorePowerJeiPlugin implements IModPlugin {

    private static final Identifier PLUGIN_UID =
            Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "jei_plugin");

    @Override
    public Identifier getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper guiHelper = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new PowerMultiblockJeiCategory(guiHelper),
                new PowerGridMediaJeiCategory(guiHelper)
        );
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        List<MultiblockDescriptor> multiblocks = SysCorePowerEmiBridge.collectAllMultiblocks();
        registration.addRecipes(PowerMultiblockJeiCategory.RECIPE_TYPE, multiblocks);

        List<MediaDescriptor> media = SysCorePowerEmiBridge.collectAllMedia();
        registration.addRecipes(PowerGridMediaJeiCategory.RECIPE_TYPE, media);

        for (InfoPageDescriptor page : SysCorePowerEmiBridge.collectAllInfoPages()) {
            ItemStack stack = PowerMultiblockJeiCategory.resolveItemStack(page.itemId(), 1);
            if (!stack.isEmpty()) {
                Component text = page.formatArgs().isEmpty()
                        ? Component.translatable(page.infoTranslationKey())
                        : Component.translatable(page.infoTranslationKey(), page.formatArgs().toArray());
                registration.addItemStackInfo(stack, text);
            }
        }
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        // Multiblock controllers
        for (Block b : PowerBlocks.TRANSFORMER_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        for (Block b : PowerBlocks.FE_CONVERTER_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        for (Block b : PowerBlocks.SYNC_TURBINE_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        for (Block b : PowerBlocks.BESS_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        for (Block b : PowerBlocks.SMES_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        for (Block b : PowerBlocks.LARGE_WIND_TURBINE_CONTROLLERS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }
        // Multiblock structure parts & ports
        registration.addCraftingStation(
                PowerMultiblockJeiCategory.RECIPE_TYPE,
                PowerBlocks.TRANSFORMER_TANK_CASING.get(),
                PowerBlocks.TRANSFORMER_CORE_BLOCK.get(),
                PowerBlocks.TRANSFORMER_RADIATOR.get(),
                PowerBlocks.TRANSFORMER_CONSERVATOR.get(),
                PowerBlocks.CONVERTER_CASING.get(),
                PowerBlocks.CONVERTER_POWER_MODULE.get(),
                PowerBlocks.CONVERTER_HEATSINK.get(),
                PowerBlocks.FE_CONVERTER_PORT.get(),
                PowerBlocks.TURBINE_CASING.get(),
                PowerBlocks.TURBINE_ROTOR_HOUSING.get(),
                PowerBlocks.BESS_CASING.get(),
                PowerBlocks.BESS_RACK_BLOCK.get(),
                PowerBlocks.SMES_CRYO_CASING.get(),
                PowerBlocks.WIND_TURBINE_TOWER.get(),
                PowerBlocks.WIND_TURBINE_NACELLE.get()
        );
        for (Block b : PowerBlocks.TRANSFORMER_BUSHINGS.values().stream().map(h -> (Block) h.get()).toList()) {
            registration.addCraftingStation(PowerMultiblockJeiCategory.RECIPE_TYPE, b);
        }

        // Media catalysts
        for (MediaDescriptor m : SysCorePowerEmiBridge.collectAllMedia()) {
            ItemStack bucket = PowerMultiblockJeiCategory.resolveItemStack(m.bucketItemId(), 1);
            if (!bucket.isEmpty()) {
                registration.addCraftingStation(PowerGridMediaJeiCategory.RECIPE_TYPE, bucket.getItem());
            }
            for (String catId : m.catalystItemIds()) {
                ItemStack cat = PowerMultiblockJeiCategory.resolveItemStack(catId, 1);
                if (!cat.isEmpty()) {
                    registration.addCraftingStation(PowerGridMediaJeiCategory.RECIPE_TYPE, cat.getItem());
                }
            }
        }
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.SwitchboardScreen.class);
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.TransformerScreen.class);
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.FeConverterScreen.class);
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.GeneratorScreen.class);
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.EnergyStorageScreen.class);
        registerHmiBounds(registration, de.mts.syscore.power.client.screen.RenewableScreen.class);
    }

    private static <S extends BasePowerHmiScreen<?>> void registerHmiBounds(
            IGuiHandlerRegistration registration, Class<S> screenClass) {
        registration.addGuiContainerHandler(screenClass, new IGuiContainerHandler<>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(S screen) {
                return List.of(screen.panelBounds());
            }
        });
    }
}
