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
 * Render order in {@link #extractRenderState}: super (vanilla background/labels)
 * FIRST, then panel background, then header, then the concrete content — so
 * widgets such as {@code EditBox} are never overdrawn by the panel.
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

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        // 1) Vanilla pass FIRST (mandatory super call): draws the vanilla grey
        //    background and the inventory labels.
        super.extractRenderState(gui, mouseX, mouseY, partialTick);

        // 2) Panel + header chrome (panel background with micro-bevel, HMI header).
        //    Safe AFTER super: super does not render any widgets.
        drawHmiChrome(gui, mouseX, mouseY);

        // 3) Concrete screen content LAST — widgets drawn here are never overdrawn
        //    by the panel/header chrome above.
        int panelX = (this.width - panelWidth()) / 2;
        int panelY = PANEL_Y_OFFSET;
        drawHmiContent(gui, panelX, panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6);
    }

    /**
     * Content pass of the MC 26.1.2 render pipeline.
     * <p>
     * {@code AbstractContainerScreen.extractRenderState(...)} only draws the
     * vanilla background and labels; registered widgets (e.g. the {@code EditBox}
     * added via {@code addRenderableWidget}) are rendered by the vanilla pipeline
     * through {@code extractContents(...)}. This override guarantees the correct
     * layering: panel/header chrome FIRST, then the vanilla content pass (slots,
     * labels and all registered widgets) LAST — so the panel can never overdraw
     * any widget or EditBox.
     * </p>
     */
    @Override
    public void extractContents(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        // Chrome first (panel background + header), then vanilla content/widgets.
        drawHmiChrome(gui, mouseX, mouseY);
        super.extractContents(gui, mouseX, mouseY, partialTick);
    }

    /**
     * Renders all registered widgets ({@code renderables}), e.g. the {@code EditBox}
     * added via {@code addRenderableWidget(...)}.
     * <p>
     * The vanilla pipeline renders widgets through {@code renderables} AFTER the
     * screen's {@code extractContents(...)} pass. This override guarantees the
     * final layering: vanilla background/labels &rarr; panel/header chrome &rarr;
     * vanilla content (slots/labels) &rarr; widgets LAST — so no panel or chrome
     * can ever overdraw a widget or EditBox.
     * </p>
     */
    @Override
    public void render(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        // Chrome first so the panel sits under the widgets...
        drawHmiChrome(gui, mouseX, mouseY);
        // ...then the vanilla widget pass (renderables) on top — never overdrawn.
        for (net.minecraft.client.gui.components.Renderable renderable : this.renderables) {
            renderable.render(gui, mouseX, mouseY, partialTick);
        }
    }

    /**
     * Draws the HMI content into the vanilla widget pass by registering a
     * {@code Renderable} once (idempotent via {@link #hmiContentRegistered}).
     * <p>
     * The vanilla pipeline renders registered renderables AFTER
     * {@code extractContents(...)}, so content drawn here is guaranteed to be
     * layered on top of the panel chrome and can never be overdrawn by it.
     * </p>
     */
    protected void registerHmiContentWidget() {
        if (hmiContentRegistered) {
            return;
        }
        hmiContentRegistered = true;
        addRenderableOnly(new net.minecraft.client.gui.components.Renderable() {
            @Override
            public void render(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
                int panelX = (BasePowerHmiScreen.this.width - panelWidth()) / 2;
                int panelY = PANEL_Y_OFFSET;
                drawHmiContent(gui, panelX, panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6);
            }
        });
    }

    /** Guard so the HMI content renderable is registered exactly once. */
    private boolean hmiContentRegistered = false;

    /**
     * Draws the HMI chrome: the Industrial Slate panel background with micro-bevel
     * and the HMI header (title, badge, status LED, optional LOTO indicator).
     * <p>
     * This method draws NO widgets — only static chrome. It is intentionally called
     * AFTER {@code super.extractRenderState(...)} (vanilla background/labels) and
     * BEFORE {@link #drawHmiContent} (concrete widgets), so the layering is:
     * vanilla background &rarr; panel/header chrome &rarr; widgets/content.
     * Because {@code super.extractRenderState(...)} does not render widgets, the
     * panel cannot overdraw any EditBox or custom widget.
     * </p>
     *
     * @param gui    the graphics extractor
     * @param mouseX current mouse x (reserved for chrome hover effects)
     * @param mouseY current mouse y (reserved for chrome hover effects)
     */
    protected void drawHmiChrome(GuiGraphicsExtractor gui, int mouseX, int mouseY) {
        int panelX = (this.width - panelWidth()) / 2;
        int panelY = PANEL_Y_OFFSET;

        // Panel background with micro-bevel.
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, panelX, panelY, panelWidth(), panelHeight());

        // HMI header.
        String title = hmiTitle();
        String badge = hmiBadge();
        MachineState state = hmiMachineState();
        Boolean loto = hmiLoto();
        SysCoreHmiWidgets.drawHmiHeader(gui, font, panelX, panelY, panelWidth(),
                title, badge, state, loto);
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