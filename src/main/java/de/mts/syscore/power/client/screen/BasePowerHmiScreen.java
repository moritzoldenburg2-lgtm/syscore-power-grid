package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.platform.client.ui.SysCoreUiTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

/**
 * Abstract base class for SysCore Power HMI screens.
 * <p>
 * Provides the standard Industrial Slate panel rendering with micro-bevel,
 * HMI header (title, badge, 4x4 status LED, optional LOTO indicator),
 * and abstract hooks for concrete screen implementations.
 * </p>
 *
 * @param <T> the container menu type
 */
public abstract class BasePowerHmiScreen<T extends AbstractContainerMenu>
        extends AbstractContainerScreen<T> {

    /** Width of the HMI panel (176px standard). */
    protected static final int PANEL_WIDTH = 176;

    /** Height of the HMI panel (160px for the main content area). */
    protected static final int PANEL_HEIGHT = 160;

    /** Y-offset of the panel from the top of the screen. */
    protected static final int PANEL_Y_OFFSET = 10;

    public BasePowerHmiScreen(T menu, AbstractContainerMenu playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = PANEL_WIDTH;
        this.imageHeight = PANEL_HEIGHT;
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
        // Draw the background panel with micro-bevel
        int panelX = (this.width - PANEL_WIDTH) / 2;
        int panelY = PANEL_Y_OFFSET;
        SysCoreHmiWidgets.drawPanelWithMicroBevel(gui, panelX, panelY, PANEL_WIDTH, PANEL_HEIGHT);

        // Draw the HMI header
        String title = hmiTitle();
        String badge = hmiBadge();
        MachineState state = hmiMachineState();
        Boolean loto = hmiLoto();
        SysCoreHmiWidgets.drawHmiHeader(gui, gui.minecraft().font, panelX, panelY, PANEL_WIDTH,
                title, badge, state, loto);

        // Call the abstract hook for concrete screen content
        drawHmiContent(gui, panelX, panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6);
    }

    /**
     * Draws the concrete screen content below the header.
     * Override in subclasses to render telemetry, buttons, etc.
     */
    protected abstract void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY);

    @Override
    public void extractBackground(GuiGraphicsExtractor gui) {
        // No default background – the panel is drawn in extractRenderState
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
