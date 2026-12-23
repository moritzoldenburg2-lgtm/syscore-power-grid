package de.mts.syscore.power.compat.jei;

import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MediaDescriptor;
import de.mts.syscore.power.registry.PowerFluids;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.List;

/**
 * Industrial Slate JEI category summarizing coolants, dielectric oils, cryogens, electrolytes,
 * and generator fuels with minimum fill thresholds and depletion lockout behavior.
 */
public final class PowerGridMediaJeiCategory implements IRecipeCategory<MediaDescriptor> {

    public static final int WIDTH = 176;
    public static final int HEIGHT = 64;

    public static final IRecipeType<MediaDescriptor> RECIPE_TYPE =
            IRecipeType.create(SysCorePowerConstants.MOD_ID, "grid_media", MediaDescriptor.class);

    private static final int COLOR_BORDER_DEEP = 0xFF191F28;
    private static final int COLOR_HEADER = 0xFF414D61;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int COLOR_TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int COLOR_ACCENT_CORE = 0xFF3B8DF8;
    private static final int COLOR_WARN = 0xFFE54845;

    private final Component title;
    private final IDrawable icon;

    public PowerGridMediaJeiCategory(IGuiHelper guiHelper) {
        this.title = Component.translatable("jei.syscore_power.category.media");
        this.icon = guiHelper.createDrawableItemLike(PowerFluids.entries().get("transformer_oil").bucket().get());
    }

    @Override
    public IRecipeType<MediaDescriptor> getRecipeType() {
        return RECIPE_TYPE;
    }

    @Override
    public Component getTitle() {
        return title;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public boolean needsRecipeBorder() {
        return false;
    }

    @Override
    public Identifier getIdentifier(MediaDescriptor recipe) {
        return Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "media_" + recipe.id());
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, MediaDescriptor recipe, IFocusGroup focuses) {
        ItemStack bucket = PowerMultiblockJeiCategory.resolveItemStack(recipe.bucketItemId(), 1);
        if (!bucket.isEmpty()) {
            builder.addInputSlot(8, 26).add(bucket);
        }
        Identifier fluidId = Identifier.tryParse(recipe.fluidId());
        if (fluidId != null) {
            Fluid fluid = BuiltInRegistries.FLUID.getValue(fluidId);
            if (fluid != Fluids.EMPTY && !"generator_fuel".equals(recipe.id())) {
                builder.addInvisibleIngredients(mezz.jei.api.recipe.RecipeIngredientRole.INPUT)
                        .add(fluid, Math.max(1000L, recipe.minFillMb()));
            }
        }
        List<String> catalysts = recipe.catalystItemIds();
        for (int i = 0; i < Math.min(4, catalysts.size()); i++) {
            ItemStack st = PowerMultiblockJeiCategory.resolveItemStack(catalysts.get(i), 1);
            if (!st.isEmpty()) {
                builder.addOutputSlot(92 + i * 20, 26).add(st);
            }
        }
    }

    @Override
    public void draw(MediaDescriptor recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphicsExtractor gui, double mouseX, double mouseY) {
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, 0, 0, WIDTH, HEIGHT);

        gui.fill(1, 1, WIDTH - 1, 18, COLOR_HEADER);
        gui.fill(1, 18, WIDTH - 1, 19, COLOR_BORDER_DEEP);
        gui.fill(WIDTH - 9, 7, WIDTH - 5, 11, COLOR_ACCENT_CORE);

        Font font = Minecraft.getInstance().font;
        String heading = "generator_fuel".equals(recipe.id())
                ? Component.translatable("jei.syscore_power.media.title.fuel").getString()
                : Component.translatable("fluid." + SysCorePowerConstants.MOD_ID + "." + recipe.id()).getString();
        gui.text(font, font.plainSubstrByWidth(heading + " [" + recipe.tierRange() + "]", 158),
                6, 5, COLOR_TEXT_PRIMARY, false);

        PowerMultiblockJeiCategory.drawSlot(gui, 7, 25, false);
        int count = Math.min(4, recipe.catalystItemIds().size());
        for (int i = 0; i < count; i++) {
            PowerMultiblockJeiCategory.drawSlot(gui, 91 + i * 20, 25, true);
        }

        String minLine = Component.translatable("jei.syscore_power.media.min", recipe.minFillMb()).getString();
        gui.text(font, font.plainSubstrByWidth(minLine, 60), 29, 24, COLOR_TEXT_PRIMARY, false);
        String roleLine = Component.translatable(recipe.roleKey()).getString();
        gui.text(font, font.plainSubstrByWidth(roleLine, 60), 29, 34, COLOR_TEXT_SECONDARY, false);

        String tripName = Component.translatable(recipe.lockoutKey()).getString();
        String tripLine = Component.translatable("jei.syscore_power.media.trip", tripName).getString();
        gui.text(font, font.plainSubstrByWidth(tripLine, WIDTH - 12), 6, 49, COLOR_WARN, false);
    }
}
