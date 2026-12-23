package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Abstract base class for SysCore Power HMI screens.
 * <p>
 * Provides the standard Industrial Slate panel rendering with micro-bevel,
 * HMI header (title, badge, 4x4 status LED, optional LOTO indicator),
 * and abstract hooks for concrete screen implementations.
 * </p>
 * <p>
 * Render order: {@link #extractRenderState} draws super (vanilla background/labels)
 * FIRST, then panel background and header. The concrete content is drawn exclusively
 * via the {@code Renderable} registered in {@link #registerHmiContentWidget()}, which
 * the vanilla pipeline renders in the widget pass — so widgets such as {@code EditBox}
 * are never overdrawn by the panel.
 * </p>
 *
 * @param <T> the container menu type
 */
public abstract class BasePowerHmiScreen<T extends AbstractContainerMenu>
        extends AbstractContainerScreen<T> {

    /** Width of the HMI panel (176px standard; subclasses may widen via {@link #panelWidth()}). */
    protected static final int PANEL_WIDTH = 176;

    /** Height of the HMI panel (160px for the main content area). */
    protected static final int PANEL_HEIGHT = 160;

    /** Y-offset of the panel from the top of the screen. */
    protected static final int PANEL_Y_OFFSET = 10;

    public BasePowerHmiScreen(T menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, PANEL_WIDTH, PANEL_HEIGHT);
    }

    public BasePowerHmiScreen(T menu, Inventory playerInventory, Component title, int width, int height) {
        super(menu, playerInventory, title, width, height);
    }

    /** Effective panel width (defaults to {@link #PANEL_WIDTH}). */
    protected int panelWidth() {
        return PANEL_WIDTH;
    }

    /** Effective panel height (defaults to {@link #PANEL_HEIGHT}). */
    protected int panelHeight() {
        return PANEL_HEIGHT;
    }

    /** Horizontal origin of the centered HMI panel. */
    protected int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    /** Vertical origin of the centered HMI panel. */
    protected int panelY() {
        return (this.height - panelHeight()) / 2;
    }

    /** Exact screen-space bounds of the Industrial Slate HMI panel for JEI/EMI exclusion zones. */
    public net.minecraft.client.renderer.Rect2i panelBounds() {
        return new net.minecraft.client.renderer.Rect2i(panelX(), panelY(), panelWidth(), panelHeight());
    }

    /** Clamps telemetry box lines so {@code SysCoreHmiWidgets.drawTelemetryHudBox} never exceeds {@code maxBoxWidth}. */
    protected String[] fitTelemetryLines(java.util.List<String> lines, int maxBoxWidth) {
        int maxTextW = Math.max(24, maxBoxWidth - 12);
        String[] result = new String[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (font.width(line) <= maxTextW) {
                result[i] = line;
            } else {
                int ellipsisW = font.width("..");
                result[i] = font.plainSubstrByWidth(line, Math.max(8, maxTextW - ellipsisW)) + "..";
            }
        }
        return result;
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor gui, int mouseX, int mouseY) {
        // Suppress vanilla grey container/inventory labels over the Industrial Slate panel.
    }

    /**
     * Returns the HMI title text.
     */
    protected abstract String hmiTitle();

    /**
     * Returns the HMI badge text (e.g., "PT3 | 1 kV LV").
     */
    protected abstract String hmiBadge();

    /**
     * Returns the current machine state.
     */
    protected abstract MachineState hmiMachineState();

    /**
     * Returns the LOTO state, or null to hide the LOTO indicator.
     */
    protected abstract Boolean hmiLoto();

    /**
     * Draws the HMI chrome: the Industrial Slate panel background with micro-bevel
     * and the HMI header (title, badge, status LED, optional LOTO indicator).
     */
    protected void drawHmiChrome(GuiGraphicsExtractor gui, int mouseX, int mouseY) {
        int px = panelX();
        int py = panelY();

        // Panel background with micro-bevel.
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, px, py, panelWidth(), panelHeight());

        // HMI header.
        String title = hmiTitle();
        String badge = hmiBadge();
        MachineState state = hmiMachineState();
        Boolean loto = hmiLoto();
        SysCoreHmiWidgets.drawHmiHeader(gui, font, px, py, panelWidth(),
                title, badge, state, loto);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        // Mandatory vanilla pass: grey background/labels + widget pass.
        super.extractRenderState(gui, mouseX, mouseY, partialTick);
    }

    /**
     * Content pass of the MC 26.1.2 render pipeline: panel/header chrome FIRST,
     * then the vanilla content pass (slots and registered widgets) LAST.
     */
    @Override
    public void extractContents(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        drawHmiChrome(gui, mouseX, mouseY);
        super.extractContents(gui, mouseX, mouseY, partialTick);
    }

    /**
     * Registers the concrete HMI content as a {@code Renderable} rendered in the
     * vanilla widget pass after the panel chrome.
     */
    protected void registerHmiContentWidget() {
        addRenderableOnly(new net.minecraft.client.gui.components.Renderable() {
            @Override
            public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
                drawHmiContent(gui, panelX(), panelY() + SysCoreHmiWidgets.HEADER_HEIGHT + 6);
            }
        });
    }

    /**
     * Draws the concrete screen content below the header.
     * Override in subclasses to render telemetry, buttons, etc.
     */
    protected abstract void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY);

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}