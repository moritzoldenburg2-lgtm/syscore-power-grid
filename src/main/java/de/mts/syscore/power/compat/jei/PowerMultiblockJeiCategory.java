package de.mts.syscore.power.compat.jei;

import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.BomEntry;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MultiblockDescriptor;
import de.mts.syscore.power.registry.PowerBlocks;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Industrial Slate JEI category displaying all 28 SysCore: Power &amp; Grid multiblock
 * blueprints with exact Bill of Materials (BOM), dimensions, voltage ratings, and required media.
 */
public final class PowerMultiblockJeiCategory implements IRecipeCategory<MultiblockDescriptor> {

    public static final int WIDTH = 176;
    public static final int HEIGHT = 104;

    public static final IRecipeType<MultiblockDescriptor> RECIPE_TYPE =
            IRecipeType.create(SysCorePowerConstants.MOD_ID, "multiblock_blueprints", MultiblockDescriptor.class);

    private static final int COLOR_BORDER_DEEP = 0xFF191F28;
    private static final int COLOR_SLOT_BG = 0xFF262E3B;
    private static final int COLOR_SLOT_LIGHT = 0xFF4D5B72;
    private static final int COLOR_HEADER = 0xFF414D61;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int COLOR_TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int COLOR_ACCENT_CORE = 0xFF3B8DF8;
    private static final int COLOR_ACCENT_GLOW = 0xFF79BAFF;
    private static final int COLOR_AMBER = 0xFFE0A82E;

    private final Component title;
    private final IDrawable icon;

    public PowerMultiblockJeiCategory(IGuiHelper guiHelper) {
        this.title = Component.translatable("jei.syscore_power.category.multiblocks");
        this.icon = guiHelper.createDrawableItemLike(PowerBlocks.TRANSFORMER_CONTROLLERS.get(4).get());
    }

    @Override
    public IRecipeType<MultiblockDescriptor> getRecipeType() {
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
    public Identifier getIdentifier(MultiblockDescriptor recipe) {
        Identifier parsed = Identifier.tryParse(recipe.blueprintId());
        return parsed != null ? parsed : Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "multiblock");
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, MultiblockDescriptor recipe, IFocusGroup focuses) {
        ItemStack controllerStack = resolveItemStack(recipe.controllerId(), 1);
        if (!controllerStack.isEmpty()) {
            builder.addOutputSlot(148, 22).add(controllerStack);
        }

        List<BomEntry> bom = recipe.bom();
        int slotIdx = 0;
        for (BomEntry entry : bom) {
            if (slotIdx >= 12) {
                break;
            }
            List<ItemStack> stacks = resolveAcceptedStacks(entry);
            if (stacks.isEmpty()) {
                continue;
            }
            int sx = 10 + (slotIdx % 6) * 20;
            int sy = 56 + (slotIdx / 6) * 20;
            builder.addInputSlot(sx, sy).addItemStacks(stacks);
            slotIdx++;
        }
    }

    @Override
    public void draw(MultiblockDescriptor recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphicsExtractor gui, double mouseX, double mouseY) {
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, 0, 0, WIDTH, HEIGHT);

        // Header bar (18 px)
        gui.fill(1, 1, WIDTH - 1, 18, COLOR_HEADER);
        gui.fill(1, 18, WIDTH - 1, 19, COLOR_BORDER_DEEP);
        gui.fill(WIDTH - 9, 7, WIDTH - 5, 11, COLOR_AMBER);

        Font font = Minecraft.getInstance().font;
        Identifier ctrlId = Identifier.tryParse(recipe.controllerId());
        String nameKey = ctrlId != null
                ? "block." + ctrlId.getNamespace() + "." + ctrlId.getPath()
                : recipe.blueprintId();
        // Dimensions badge right-aligned before amber LED
        String dim = recipe.widthX() + "x" + recipe.heightY() + "x" + recipe.depthZ();
        int dimW = font.width(dim);
        gui.text(font, dim, WIDTH - 14 - dimW, 5, COLOR_ACCENT_GLOW, false);

        // Title truncated cleanly with ellipsis and padding before dimension badge
        String rawTitle = Component.translatable(nameKey).getString();
        int maxTitleW = Math.max(24, WIDTH - 24 - dimW);
        String displayTitle = rawTitle;
        if (font.width(displayTitle) > maxTitleW) {
            int ellW = font.width("...");
            displayTitle = font.plainSubstrByWidth(displayTitle, Math.max(8, maxTitleW - ellW)).trim() + "...";
        }
        gui.text(font, displayTitle, 6, 5, COLOR_TEXT_PRIMARY, false);

        // Metadata lines (left of controller output slot)
        String line1 = recipe.tierCode() + " | " + recipe.voltageSummary()
                + " | " + SysCorePowerEmiBridge.formatWatts(recipe.nominalWatts());
        gui.text(font, font.plainSubstrByWidth(line1, 134), 6, 23, COLOR_TEXT_PRIMARY, false);

        String mediumText = Component.translatable("jei.syscore_power.medium." + recipe.mediumKey()).getString();
        String line2 = recipe.minMediumMb() > 0
                ? mediumText + " (>= " + recipe.minMediumMb() + " mB)"
                : mediumText;
        gui.text(font, font.plainSubstrByWidth(line2, 134), 6, 34, COLOR_TEXT_SECONDARY, false);

        String bomLabel = Component.translatable("jei.syscore_power.bom_label").getString();
        gui.text(font, bomLabel, 6, 45, COLOR_ACCENT_CORE, false);

        // Controller output slot frame (with amber output accent)
        drawSlot(gui, 147, 21, true);

        // BOM grid frames (2x6)
        int totalSlots = Math.min(12, recipe.bom().size());
        for (int i = 0; i < totalSlots; i++) {
            int sx = 9 + (i % 6) * 20;
            int sy = 55 + (i / 6) * 20;
            drawSlot(gui, sx, sy, false);
        }
    }

    static void drawSlot(GuiGraphicsExtractor gui, int x, int y, boolean outputAccent) {
        gui.fill(x, y, x + 18, y + 18, COLOR_SLOT_BG);
        gui.fill(x, y, x + 18, y + 1, COLOR_BORDER_DEEP);
        gui.fill(x, y, x + 1, y + 18, COLOR_BORDER_DEEP);
        gui.fill(x, y + 17, x + 18, y + 18, outputAccent ? COLOR_AMBER : COLOR_SLOT_LIGHT);
        gui.fill(x + 17, y, x + 18, y + 18, outputAccent ? COLOR_AMBER : COLOR_SLOT_LIGHT);
    }

    static List<ItemStack> resolveAcceptedStacks(BomEntry entry) {
        List<ItemStack> out = new ArrayList<>();
        ItemStack preferred = resolveItemStack(entry.displayBlockId(), entry.count());
        if (!preferred.isEmpty()) {
            out.add(preferred);
        }
        for (String id : entry.acceptedBlockIds()) {
            if (id.equals(entry.displayBlockId())) {
                continue;
            }
            ItemStack s = resolveItemStack(id, entry.count());
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    static ItemStack resolveItemStack(String idStr, int count) {
        Identifier id = Identifier.tryParse(idStr);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.getValue(id);
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, Math.max(1, count));
    }
}
