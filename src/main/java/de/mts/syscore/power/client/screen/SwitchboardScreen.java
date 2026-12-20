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
import de.mts.syscore.power.platform.menu.SwitchboardMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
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
 * {@code Button} instances). Click handling is delegated to {@link #mouseClicked};
 * hit-rects are built ONLY in {@link #init()} / {@link #refreshWidgets(SwitchboardClientData)},
 * never during rendering.
 * </p>
 */
public class SwitchboardScreen extends BasePowerHmiScreen<SwitchboardMenu> {

    /** Industrial Slate colours. */
    private static final int BTN_COLOUR = 0xFF3A4150;
    private static final int BTN_HOVER = 0xFF4B5563;
    private static final int TEXT_PRIMARY = 0xFFE5E7EB;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int ACCENT_COPPER = 0xFFB87333;
    private static final int MICRO_BEVEL = 0xFF1F242E;

    /** Enlarged panel: 220x196 px for the two-column collision-free layout. */
    private static final int PANEL_W = 220;
    private static final int PANEL_H = 196;

    /** Button height for control buttons. */
    private static final int BTN_H = 14;

    /** GLFW key codes for Enter (both main and keypad). */
    private static final int KEY_ENTER = 257;
    private static final int KEY_ENTER_KP = 335;

    /** Last known SwitchboardClientData reference — used to detect sync updates. */
    @Nullable
    private SwitchboardClientData lastData;

    /** Watt-trip limit edit box. */
    @Nullable
    private EditBox wattTripEdit;

    /** Cached widget hit-rects: [x, y, w, h, actionType, (slotIndex)]. */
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
        super(menu, playerInventory, title, PANEL_W, PANEL_H);
    }

    @Override
    protected int panelWidth() {
        return PANEL_W;
    }

    @Override
    protected int panelHeight() {
        return PANEL_H;
    }

    @Override
    protected void init() {
        super.init();
        refreshWidgets(SwitchboardClientData.get());
        // Register the HMI content (telemetry, slate buttons, two-column layout)
        // as a Renderable so it is drawn in the vanilla widget pass — on top of
        // the panel chrome, never overdrawn. Idempotent via the base-class guard.
        registerHmiContentWidget();
    }

    /**
     * (Re)builds all widget hit-rects for the current data snapshot.
     * <p>
     * Two-column layout inside PANEL_W=220:
     * left column = telemetry HUD + module slots, right column = role/breaker/UFLS
     * buttons + watt edit/apply/LOTO row. No overlaps, no overflow.
     * </p>
     */
    private void refreshWidgets(SwitchboardClientData data) {
        widgetRects.clear();

        int centerX = (this.width - PANEL_W) / 2;
        int panelY = PANEL_Y_OFFSET;
        int contentY = panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6;

        int rightX = centerX + 112;
        int rightW = 100;

        // --- Right column: role buttons (3 stacked, full right width) ---
        int y = contentY;
        widgetRects.add(new int[]{rightX, y, rightW, BTN_H, ACT_ROLE_FEEDER});
        y += BTN_H + 2;
        widgetRects.add(new int[]{rightX, y, rightW, BTN_H, ACT_ROLE_OUTGOING});
        y += BTN_H + 2;
        widgetRects.add(new int[]{rightX, y, rightW, BTN_H, ACT_ROLE_BUS_COUPLER});

        // --- Breaker buttons (OPEN / CLOSED / RESET, 3 across) ---
        y += BTN_H + 4;
        int bw = 32;
        widgetRects.add(new int[]{rightX, y, bw, BTN_H, ACT_BREAKER_OPEN});
        widgetRects.add(new int[]{rightX + bw + 2, y, bw, BTN_H, ACT_BREAKER_CLOSE});
        widgetRects.add(new int[]{rightX + 2 * (bw + 2), y, bw, BTN_H, ACT_BREAKER_RESET});

        // --- UFLS priority buttons (P1..P4, 2x2 grid — no overflow) ---
        y += BTN_H + 4;
        int uw = 49;
        widgetRects.add(new int[]{rightX, y, uw, BTN_H, ACT_UFLS_P1});
        widgetRects.add(new int[]{rightX + uw + 2, y, uw, BTN_H, ACT_UFLS_P2});
        y += BTN_H + 2;
        widgetRects.add(new int[]{rightX, y, uw, BTN_H, ACT_UFLS_P3});
        widgetRects.add(new int[]{rightX + uw + 2, y, uw, BTN_H, ACT_UFLS_P4});

        // --- Watt edit + APPLY + [LOTO] row (no overlap) ---
        y += BTN_H + 4;
        if (wattTripEdit != null) {
            removeWidget(wattTripEdit);
        }
        wattTripEdit = new EditBox(font, rightX, y, 52, BTN_H, Component.literal("Watt Trip Limit"));
        wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
        addRenderableWidget(wattTripEdit);
        widgetRects.add(new int[]{rightX + 54, y, 44, BTN_H, ACT_APPLY_WATT});
        widgetRects.add(new int[]{rightX, y + BTN_H + 2, rightW, BTN_H, ACT_LOTO});

        // --- Left column: module slot remove buttons (4 slots) ---
        // x = centerX + 94 keeps the [X] buttons inside the LEFT column (slot labels
        // end around centerX + 8..90); the old centerX + PANEL_W - 22 overlapped the
        // right-column APPLY/LOTO buttons.
        int slotY = contentY + 96;
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            widgetRects.add(new int[]{centerX + 94, slotY + i * 12, 14, 11, ACT_REMOVE_SLOT, i});
        }

        this.lastData = data;
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        SwitchboardClientData data = SwitchboardClientData.get();

        // Detect sync update and refresh widget rects (never add rects here!).
        if (lastData != data) {
            refreshWidgets(data);
        }

        // --- Left column: telemetry HUD ---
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
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + 8, contentY, "TELEMETRY",
                telemetryLines.toArray(new String[0]));

        // --- Left column: terminal module slots with [X] remove buttons ---
        int slotY = contentY + 96;
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            String label;
            if (i < data.installedModules().size()) {
                TerminalModuleKind kind = data.installedModules().get(i);
                label = "Slot " + (i + 1) + ": " + kind.name();
            } else {
                label = "Slot " + (i + 1) + ": [EMPTY]";
            }
            gui.text(font, label, panelX + 8, slotY + i * 12, TEXT_SECONDARY, false);
            // [X] remove button (rect exists only for installed slots)
            if (i < data.installedModules().size()) {
                for (int[] rect : widgetRects) {
                    if (rect[4] == ACT_REMOVE_SLOT && rect.length > 5 && rect[5] == i) {
                        boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
                        drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], "X", false, hovered);
                        break;
                    }
                }
            }
        }

        // --- Right column: all custom buttons ---
        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            switch (rect[4]) {
                case ACT_ROLE_FEEDER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "FEEDER", data.role() == CabinetRole.FEEDER, hovered);
                case ACT_ROLE_OUTGOING -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "OUTGOING", data.role() == CabinetRole.OUTGOING, hovered);
                case ACT_ROLE_BUS_COUPLER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "BUS_COUPLER", data.role() == CabinetRole.BUS_COUPLER, hovered);
                case ACT_BREAKER_OPEN -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "OPEN", data.breakerPosition() == BreakerPosition.OPEN, hovered);
                case ACT_BREAKER_CLOSE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "CLOSED", data.breakerPosition() == BreakerPosition.CLOSED, hovered);
                case ACT_BREAKER_RESET -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "RESET", data.breakerPosition() == BreakerPosition.TRIPPED, hovered);
                case ACT_UFLS_P1 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P1", data.uflsPriority() == UflsPriority.P1, hovered);
                case ACT_UFLS_P2 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P2", data.uflsPriority() == UflsPriority.P2, hovered);
                case ACT_UFLS_P3 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P3", data.uflsPriority() == UflsPriority.P3, hovered);
                case ACT_UFLS_P4 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P4", data.uflsPriority() == UflsPriority.P4, hovered);
                case ACT_APPLY_WATT -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "APPLY", false, hovered);
                case ACT_LOTO -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        data.lotoLocked() ? "[LOTO] LOCKED" : "[LOTO] UNLOCKED", data.lotoLocked(), hovered);
                default -> {
                    // ACT_REMOVE_SLOT already drawn above.
                }
            }
        }

        // --- Watt edit label: directly above the wattTripEdit box, clear of P3/P4 ---
        if (wattTripEdit != null) {
            gui.text(font, "WATT LIMIT", wattTripEdit.getX(), wattTripEdit.getY() - 10,
                    TEXT_SECONDARY, false);
        }
    }

    /**
     * Draws one Industrial Slate custom button: fill, hover state, 1px micro-bevel
     * frame and a centred label.
     */
    private void drawSlateButton(GuiGraphicsExtractor gui, int x, int y, int w, int h,
                                 String label, boolean active, boolean hovered) {
        int fill = hovered ? BTN_HOVER : BTN_COLOUR;
        gui.fill(x + 1, y, x + w - 1, y + h, fill);
        gui.fill(x, y + 1, x + w, y + h - 1, fill);
        // 1px frame (micro-bevel, no #000000)
        gui.fill(x, y, x + w, y + 1, MICRO_BEVEL);
        gui.fill(x, y + h - 1, x + w, y + h, MICRO_BEVEL);
        gui.fill(x, y, x + 1, y + h, MICRO_BEVEL);
        gui.fill(x + w - 1, y, x + w, y + h, MICRO_BEVEL);
        // Centred label
        int textX = x + (w - font.width(label)) / 2;
        int textY = y + (h - 8) / 2;
        gui.text(font, label, textX, textY, active ? ACCENT_COPPER : TEXT_PRIMARY, false);
    }

    /** Current mouse position in GUI coordinates (cached per frame). */
    private double guiMouseX;
    private double guiMouseY;

    /** Local hover test (the vanilla isHovered helper is private in this MC version). */
    private boolean isRectHovered(int x, int y, int w, int h) {
        return guiMouseX >= x && guiMouseX < x + w && guiMouseY >= y && guiMouseY < y + h;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        this.guiMouseX = mouseX;
        this.guiMouseY = mouseY;
        super.extractRenderState(gui, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean consumed) {
        // Process pending actions before vanilla handles the click
        processPendingActions();

        if (event.button() != 0) {
            return super.mouseClicked(event, consumed);
        }

        int mouseX = (int) event.x();
        int mouseY = (int) event.y();

        // Check widget hit-rects (built in init()/refreshWidgets only)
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
            case ACT_APPLY_WATT -> submitWattLimit(pos);
            case ACT_REMOVE_SLOT -> {
                // Remove module from slot (index stored in rect[5])
                int slotIndex = rect.length > 5 ? rect[5] : -1;
                if (slotIndex >= 0 && slotIndex < data.installedModules().size()) {
                    SwitchboardClientData.addPendingAction(
                            new SwitchboardAction.RemoveModule(pos, slotIndex));
                }
            }
        }

        // Send immediately: every click must hit the server right away,
        // not only on the next interaction.
        processPendingActions();
    }

    /**
     * Parses the watt-trip edit box and queues a SET_WATT_LIMIT action.
     * Called ONLY on explicit confirmation (Apply button or Enter key).
     */
    private void submitWattLimit(BlockPos pos) {
        if (wattTripEdit == null) {
            return;
        }
        try {
            long limit = Long.parseLong(wattTripEdit.getValue().trim());
            if (limit > 0) {
                SwitchboardClientData.addPendingAction(
                        new SwitchboardAction.SetWattLimit(pos, limit));
            }
        } catch (NumberFormatException ignored) {
            // Ignore invalid input
        }
        // Send immediately on explicit confirmation (Apply / Enter).
        processPendingActions();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Enter (main or keypad) confirms the watt-trip edit box.
        if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
            submitWattLimit(SwitchboardClientData.targetPos());
            return true;
        }
        return super.keyPressed(event);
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
        SwitchboardClientData data = SwitchboardClientData.get();
        IPowerTier tier = PowerTiers.byLevel(data.tierLevel()).orElse(PowerTiers.PT1);
        return tier.code() + " | " + tier.defaultVoltage().shortLabel();
    }

    @Override
    protected MachineState hmiMachineState() {
        SwitchboardClientData data = SwitchboardClientData.get();
        if (data.lockoutReason() != null && data.lockoutReason() != LockoutReason.NONE) {
            return MachineState.LOCKOUT;
        }
        if (data.breakerPosition() == BreakerPosition.TRIPPED) {
            return MachineState.LOCKOUT;
        }
        if (data.visualState() == PowerVisualState.OFF) {
            return MachineState.IDLE;
        }
        return MachineState.RUNNING;
    }

    @Override
    protected Boolean hmiLoto() {
        return SwitchboardClientData.get().lotoLocked();
    }
}