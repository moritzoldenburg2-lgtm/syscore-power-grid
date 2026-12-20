package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import de.mts.syscore.power.platform.menu.SwitchboardMenu;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Switchboard HMI screen for the SysCore Power switchboard cabinet.
 * <p>
 * Renders live telemetry, terminal module slots, role switcher, breaker controls,
 * watt-trip limit input, UFLS priority buttons, and LOTO toggle.
 * </p>
 * <p>
 * All interactive controls use Industrial Slate custom-drawn widgets (no vanilla
 * {@code Button} instances). Click handling is delegated to {@link #mouseClicked}.
 * </p>
 */
public class SwitchboardScreen extends BasePowerHmiScreen<SwitchboardMenu> {

    /** Industrial Slate colours. */
    private static final int PANEL_COLOUR = 0xFF2B303B;
    private static final int BTN_COLOUR = 0xFF3A4150;
    private static final int BTN_HOVER = 0xFF4B5563;
    private static final int TEXT_PRIMARY = 0xFFE5E7EB;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int ACCENT_COPPER = 0xFFB87333;
    private static final int MICRO_BEVEL = 0xFF1F242E;

    /** Width of the HMI panel (176px standard). */
    protected static final int PANEL_WIDTH = 176;

    /** Button width for control buttons. */
    private static final int BTN_W = 44;

    /** Button height for control buttons. */
    private static final int BTN_H = 16;

    /** Spacing between button rows. */
    private static final int BTN_ROW_SPACING = 22;

    /** Telemetry HUD box height per line. */
    private static final int HUD_LINE_H = 10;

    /** X-offset for the telemetry HUD box. */
    private static final int HUD_X_OFFSET = 10;

    /** Y-offset for the telemetry HUD box below header. */
    private static final int HUD_Y_OFFSET = SysCoreHmiWidgets.HEADER_HEIGHT + 16;

    /** Y-offset for controls below header. */
    private static final int CONTROLS_Y_OFFSET = SysCoreHmiWidgets.HEADER_HEIGHT + 16;

    /** Y-offset for terminal module slots. */
    private static final int MODULE_Y_OFFSET = 100;

    /** Last known SwitchboardClientData reference — used to detect sync updates. */
    @Nullable
    private SwitchboardClientData lastData;

    /** Watt-trip limit edit box. */
    @Nullable
    private EditBox wattTripEdit;

    /** Cached widget hit-rects for click detection: [x, y, w, h, actionType, ...]. */
    private final List<int[]> widgetRects = new ArrayList<>();

    /**
     * Action type constants for widget hit-rects.
     */
    private static final int ACT_ROLE_FEEDER = 1, ACT_ROLE_OUTGOING = 2, ACT_ROLE_BUS_COUPLER = 3;
    private static final int ACT_BREAKER_OPEN = 10, ACT_BREAKER_CLOSE = 11, ACT_BREAKER_RESET = 12;
    private static final int ACT_UFLS_P1 = 20, ACT_UFLS_P2 = 21, ACT_UFLS_P3 = 22, ACT_UFLS_P4 = 23;
    private static final int ACT_LOTO = 30;
    private static final int ACT_APPLY_WATT = 40;
    private static final int ACT_REMOVE_SLOT = 50;

    public SwitchboardScreen(SwitchboardMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected void init() {
        super.init();
        createButtons();
    }

    /**
     * Creates all control buttons for the screen and mounts them via
     * {@link #addRenderableWidget(Button)}.
     */
    private void createButtons() {
        SwitchboardClientData data = SwitchboardClientData.get();
        int centerX = (this.width - PANEL_WIDTH) / 2;
        int startY = CONTROLS_Y_OFFSET + 4;

        widgetRects.clear();

        // Role buttons (FEEDER, OUTGOING, BUS_COUPLER)
        int roleY = startY;
        addRoleButton("FEEDER", CabinetRole.FEEDER, centerX, roleY, data.role() == CabinetRole.FEEDER, ACT_ROLE_FEEDER);
        addRoleButton("OUTGOING", CabinetRole.OUTGOING, centerX + BTN_W + 4, roleY, data.role() == CabinetRole.OUTGOING, ACT_ROLE_OUTGOING);
        addRoleButton("BUS_COUPLER", CabinetRole.BUS_COUPLER, centerX + 2 * (BTN_W + 4), roleY, data.role() == CabinetRole.BUS_COUPLER, ACT_ROLE_BUS_COUPLER);

        // Breaker buttons (OPEN, CLOSED, RESET TRIP)
        int breakerY = roleY + BTN_ROW_SPACING + 4;
        addBreakerButton("OPEN", centerX, breakerY, ACT_BREAKER_OPEN);
        addBreakerButton("CLOSED", centerX + BTN_W + 4, breakerY, ACT_BREAKER_CLOSE);
        addBreakerButton("RESET", centerX + 2 * (BTN_W + 4), breakerY, ACT_BREAKER_RESET);

        // UFLS priority buttons (P1, P2, P3, P4)
        int uflsY = breakerY + BTN_ROW_SPACING + 4;
        addUflsButton("P1", UflsPriority.P1, centerX, uflsY, data.uflsPriority() == UflsPriority.P1, ACT_UFLS_P1);
        addUflsButton("P2", UflsPriority.P2, centerX + BTN_W + 4, uflsY, data.uflsPriority() == UflsPriority.P2, ACT_UFLS_P2);
        addUflsButton("P3", UflsPriority.P3, centerX + 2 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P3, ACT_UFLS_P3);
        addUflsButton("P4", UflsPriority.P4, centerX + 3 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P4, ACT_UFLS_P4);

        // Watt-trip limit edit box
        int editX = centerX;
        int editY = uflsY + BTN_ROW_SPACING + 4;
        if (wattTripEdit != null) {
            removeWidget(wattTripEdit);
        }
        wattTripEdit = new EditBox(font, editX, editY, 80, 16, Component.literal("Watt Trip Limit"));
        wattTripEdit.setResponder(value -> {
            // Only send on Enter key or Apply button click — not on every keystroke.
        });
        wattTripEdit.setBidiOrder();
        wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
        addRenderableWidget(wattTripEdit);

        // Apply button next to edit box
        int applyX = editX + 84;
        widgetRects.add(new int[]{applyX, editY, 40, BTN_H, ACT_APPLY_WATT});

        // LOTO toggle button
        int lotoX = centerX + 80 + 4;
        widgetRects.add(new int[]{lotoX, editY, 80, 16, ACT_LOTO});
        // LOTO label text will be drawn in render()

        // Store last data for sync detection
        this.lastData = data;
    }

    private void addRoleButton(String label, CabinetRole role, int x, int y, boolean active, int actionType) {
        widgetRects.add(new int[]{x, y, BTN_W, BTN_H, actionType});
    }

    private void addBreakerButton(String label, int x, int y, int actionType) {
        widgetRects.add(new int[]{x, y, BTN_W, BTN_H, actionType});
    }

    private void addUflsButton(String label, UflsPriority priority, int x, int y, boolean active, int actionType) {
        widgetRects.add(new int[]{x, y, BTN_W, BTN_H, actionType});
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        SwitchboardClientData data = SwitchboardClientData.get();

        // Detect sync update and refresh widgets if needed
        if (lastData != data) {
            refreshWidgets(data);
            lastData = data;
        }

        // Draw telemetry HUD box
        String title = "TELEMETRY";
        List<String> telemetryLines = new ArrayList<>();
        telemetryLines.add(String.format("V: %.1f V", data.volts()));
        telemetryLines.add(String.format("A: %.2f A", data.amps()));
        telemetryLines.add(String.format("W: %.1f / %.0f W", data.watts(), data.maxWatts()));
        telemetryLines.add(String.format("Hz: %.2f", data.frequencyHz()));
        telemetryLines.add(String.format("Load: %.1f%%", data.loadPercent()));
        telemetryLines.add(data.n1Redundant() ? "N-1: OK" : "N-1: VERLETZT");
        if (data.lockoutReason() != null && data.lockoutReason() != LockoutReason.NONE) {
            telemetryLines.add("Lockout: " + data.lockoutReason().name());
        }

        int hudX = panelX + HUD_X_OFFSET;
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, hudX, contentY + HUD_Y_OFFSET, title,
                telemetryLines.toArray(new String[0]));

        // Draw terminal module slots
        int moduleY = contentY + MODULE_Y_OFFSET - (SysCoreHmiWidgets.HEADER_HEIGHT + 6);
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            if (i < data.installedModules().size()) {
                TerminalModuleKind kind = data.installedModules().get(i);
                String label = "Slot " + (i + 1) + ": " + kind.name();
                gui.text(font, label, panelX + 10, moduleY + i * HUD_LINE_H,
                        TEXT_SECONDARY, false);
                // Draw remove 'X' widget for each installed module
                int removeX = panelX + PANEL_WIDTH - 20;
                int removeY = moduleY + i * HUD_LINE_H - 2;
                widgetRects.add(new int[]{removeX, removeY, 12, 12, ACT_REMOVE_SLOT, i});
                // Draw 'X' character
                gui.text(font, "X", removeX + 3, removeY, TEXT_PRIMARY, false);
            } else {
                String label = "Slot " + (i + 1) + ": [EMPTY]";
                gui.text(font, label, panelX + 10, moduleY + i * HUD_LINE_H,
                        TEXT_MUTED, false);
            }
        }

        // Draw LOTO button text
        int lotoX = (int) widgetRects.stream()
                .filter(r -> r[4] == ACT_LOTO)
                .findFirst()
                .map(r -> r[0])
                .orElse(0);
        int lotoY = widgetRects.stream()
                .filter(r -> r[4] == ACT_LOTO)
                .findFirst()
                .map(r -> r[1])
                .orElse(0);
        if (lotoX > 0) {
            gui.text(font, Component.literal(data.lotoLocked() ? "[LOTO] LOCKED" : "[LOTO] UNLOCKED"),
                    lotoX, lotoY, TEXT_PRIMARY, false);
        }

        // Draw watt-trip edit box label
        int editX = (int) widgetRects.stream()
                .filter(r -> r[4] == ACT_APPLY_WATT)
                .findFirst()
                .map(r -> r[0] - 84)
                .orElse(0);
        int editY = (int) widgetRects.stream()
                .filter(r -> r[4] == ACT_APPLY_WATT)
                .findFirst()
                .map(r -> r[1])
                .orElse(0);
        if (editX > 0) {
            gui.text(font, Component.literal("WATT LIMIT"), editX, editY - 12, TEXT_SECONDARY, false);
        }
    }

    /**
     * Refreshes widget states when a new sync payload arrives.
     */
    private void refreshWidgets(SwitchboardClientData data) {
        if (wattTripEdit != null) {
            wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
        }
        // Rebuild widget rects for role/breaker/ufls buttons
        widgetRects.clear();
        int centerX = (this.width - PANEL_WIDTH) / 2;
        int startY = CONTROLS_Y_OFFSET + 4;

        int roleY = startY;
        addRoleButton("FEEDER", CabinetRole.FEEDER, centerX, roleY, data.role() == CabinetRole.FEEDER, ACT_ROLE_FEEDER);
        addRoleButton("OUTGOING", CabinetRole.OUTGOING, centerX + BTN_W + 4, roleY, data.role() == CabinetRole.OUTGOING, ACT_ROLE_OUTGOING);
        addRoleButton("BUS_COUPLER", CabinetRole.BUS_COUPLER, centerX + 2 * (BTN_W + 4), roleY, data.role() == CabinetRole.BUS_COUPLER, ACT_ROLE_BUS_COUPLER);

        int breakerY = roleY + BTN_ROW_SPACING + 4;
        addBreakerButton("OPEN", centerX, breakerY, ACT_BREAKER_OPEN);
        addBreakerButton("CLOSED", centerX + BTN_W + 4, breakerY, ACT_BREAKER_CLOSE);
        addBreakerButton("RESET", centerX + 2 * (BTN_W + 4), breakerY, ACT_BREAKER_RESET);

        int uflsY = breakerY + BTN_ROW_SPACING + 4;
        addUflsButton("P1", UflsPriority.P1, centerX, uflsY, data.uflsPriority() == UflsPriority.P1, ACT_UFLS_P1);
        addUflsButton("P2", UflsPriority.P2, centerX + BTN_W + 4, uflsY, data.uflsPriority() == UflsPriority.P2, ACT_UFLS_P2);
        addUflsButton("P3", UflsPriority.P3, centerX + 2 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P3, ACT_UFLS_P3);
        addUflsButton("P4", UflsPriority.P4, centerX + 3 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P4, ACT_UFLS_P4);

        int editX = centerX;
        int editY = uflsY + BTN_ROW_SPACING + 4;
        widgetRects.add(new int[]{editX + 84, editY, 40, BTN_H, ACT_APPLY_WATT});
        int lotoX = centerX + 80 + 4;
        widgetRects.add(new int[]{lotoX, editY, 80, 16, ACT_LOTO});
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean consumed) {
        // Process pending actions before vanilla handles the click
        processPendingActions();

        if (event.button() != 0 || !event.pressed()) {
            return super.mouseClicked(event, consumed);
        }

        int mouseX = (int) event.x();
        int mouseY = (int) event.y();

        // Check widget hit-rects
        for (int[] rect : widgetRects) {
            int x = rect[0], y = rect[1], w = rect[2], h = rect[3], actionType = rect[4];
            if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
                handleWidgetClick(actionType, rect);
                return true;
            }
        }

        return super.mouseClicked(event, consumed);
    }

    /**
     * Handles a widget click based on action type.
     */
    private void handleWidgetClick(int actionType, int[] rect) {
        SwitchboardClientData data = SwitchboardClientData.get();
        BlockPos pos = SwitchboardClientData.targetPos();

        switch (actionType) {
            case ACT_ROLE_FEEDER -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetRole(pos, CabinetRole.FEEDER));
            case ACT_ROLE_OUTGOING -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetRole(pos, CabinetRole.OUTGOING));
            case ACT_ROLE_BUS_COUPLER -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetRole(pos, CabinetRole.BUS_COUPLER));
            case ACT_BREAKER_OPEN -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.OpenBreaker(pos));
            case ACT_BREAKER_CLOSE -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.CloseBreaker(pos));
            case ACT_BREAKER_RESET -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.ResetTrip(pos));
            case ACT_UFLS_P1 -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetUfls(pos, UflsPriority.P1));
            case ACT_UFLS_P2 -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetUfls(pos, UflsPriority.P2));
            case ACT_UFLS_P3 -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetUfls(pos, UflsPriority.P3));
            case ACT_UFLS_P4 -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.SetUfls(pos, UflsPriority.P4));
            case ACT_LOTO -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.ToggleLoto(pos));
            case ACT_APPLY_WATT -> {
                // Send watt limit on Apply button click
                if (wattTripEdit != null) {
                    try {
                        long limit = Long.parseLong(wattTripEdit.getValue().trim());
                        if (limit > 0) {
                            SwitchboardClientData.addPendingAction(
                                    new SwitchboardAction.SetWattLimit(pos, limit));
                        }
                    } catch (NumberFormatException ignored) {
                        // Ignore invalid input
                    }
                }
            }
            case ACT_REMOVE_SLOT -> {
                // Remove module from slot (index stored in rect[5])
                int slotIndex = rect.length > 5 ? rect[5] : -1;
                if (slotIndex >= 0 && slotIndex < data.installedModules().size()) {
                    // Queue a remove action — server handles module removal
                    SwitchboardClientData.addPendingAction(
                            new SwitchboardAction.RemoveModule(pos, slotIndex));
                }
            }
        }
    }

    /**
     * Drains and sends all pending actions.
     */
    private void processPendingActions() {
        for (SwitchboardAction action : SwitchboardClientData.consumePendingActions()) {
            action.send();
        }
    }

    @Override
    protected String hmiTitle() {
        return "SWITCHBOARD";
    }

    @Override
    protected String hmiBadge() {
        return "PT3 | 1 kV LV";
    }

    @Override
    protected MachineState hmiMachineState() {
        return MachineState.IDLE;
    }

    @Override
    protected Boolean hmiLoto() {
        return SwitchboardClientData.get().lotoLocked();
    }
}
