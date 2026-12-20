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
        // 1) Vanilla background/labels first so widgets stay visible.
        super.extractRenderState(gui, mouseX, mouseY, partialTick);

        int panelX = (this.width - panelWidth()) / 2;
        int panelY = PANEL_Y_OFFSET;

        // 2) Panel background with micro-bevel.
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, panelX, panelY, panelWidth(), panelHeight());

        // 3) HMI header.
        String title = hmiTitle();
        String badge = hmiBadge();
        MachineState state = hmiMachineState();
        Boolean loto = hmiLoto();
        SysCoreHmiWidgets.drawHmiHeader(gui, font, panelX, panelY, panelWidth(),
                title, badge, state, loto);

        // 4) Concrete screen content (never overdraws the panel/header).
        drawHmiContent(gui, panelX, panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6);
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