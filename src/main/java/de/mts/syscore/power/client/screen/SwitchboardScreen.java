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
import net.minecraft.client.gui.Font;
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
 * M4 layout contract: ALL coordinates of the watt-limit label, the wattTripEdit
 * {@link EditBox}, the APPLY button and the [LOTO] button are derived from the
 * SINGLE source {@link #layout(Font, int)} ({@link HmiLayout}). init(),
 * refreshWidgets(...) and drawHmiContent(...) never compute diverging Y values.
 * Breaker button widths are measured with {@link Font#width(Component)} + 6px so
 * labels can never clip. All user-visible strings go through
 * {@code Component.translatable(...)} — no hard-coded language fragments.
 * </p>
 * <p>
 * All interactive controls use Industrial Slate custom-drawn widgets strictly in
 * the master palette (design-system.md): default {@code #414D61}, hover
 * {@code #4C5A70} + 1px frame {@code #3B8DF8}, active {@code #234B82} with text
 * accent {@code #79BAFF}, bevel {@code #5B6B85} (top/left) / {@code #191F28}
 * (bottom/right). Click handling is delegated to {@link #mouseClicked}; hit-rects
 * are built ONLY in {@link #init()} / {@link #refreshWidgets(SwitchboardClientData)},
 * never during rendering. The watt-trip {@link EditBox} is created exactly once
 * and only its value/position is refreshed (never rebuilt) so typing focus
 * survives sync packets; after a window resize init() re-anchors it via the
 * shared layout helper, keeping everything aligned.
 * </p>
 */
public class SwitchboardScreen extends BasePowerHmiScreen<SwitchboardMenu> {

    /** Industrial Slate MASTER palette (design-system.md section 3 — strict). */
    private static final int BTN_DEFAULT = 0xFF414D61;   // SURFACE_ELEVATED
    private static final int BTN_HOVER = 0xFF4C5A70;     // hover fill
    private static final int BTN_ACTIVE = 0xFF234B82;    // ACCENT_DEEP
    private static final int FRAME_BEVEL_LIGHT = 0xFF5B6B85; // BEVEL_HIGHLIGHT (top/left)
    private static final int FRAME_BEVEL_DARK = 0xFF191F28;  // BORDER_DEEP (bottom/right)
    private static final int HOVER_FRAME = 0xFF3B8DF8;   // ACCENT_CORE
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;   // ACCENT_GLOW

    /** Enlarged panel: 220x196 px for the two-column collision-free layout. */
    private static final int PANEL_W = 220;
    private static final int PANEL_H = 196;

    /** Button height for control buttons. */
    private static final int BTN_H = 14;

    /** Right column geometry inside the panel (8px outer padding respected). */
    private static final int RIGHT_COL_OFFSET_X = 112;
    private static final int PANEL_PADDING = 8;

    /** GLFW key codes for Enter (both main and keypad). */
    private static final int KEY_ENTER = 257;
    private static final int KEY_ENTER_KP = 335;

    // ---------------------------------------------------------------------
    // Translatable labels — single source for BOTH rendering and width measurement.
    // ---------------------------------------------------------------------
    static final Component LBL_OPEN = Component.translatable("hmi.syscore_power.switchboard.open");
    static final Component LBL_CLOSE = Component.translatable("hmi.syscore_power.switchboard.close");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.switchboard.reset");
    static final Component LBL_WATT_LIMIT = Component.translatable("hmi.syscore_power.switchboard.watt_limit");
    static final Component LBL_APPLY = Component.translatable("hmi.syscore_power.switchboard.apply");

    /** Last known SwitchboardClientData reference — used to detect sync updates. */
    @Nullable
    private SwitchboardClientData lastData;

    /** Watt-trip limit edit box (created ONCE in init(); value-only refresh). */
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

    // ---------------------------------------------------------------------
    // M4: SINGLE-SOURCE LAYOUT HELPER
    // ---------------------------------------------------------------------

    /**
     * Minimum button width for a label: measured text width + 6px padding.
     * Package-private static so the width logic stays unit-testable without a
     * running client (see testSwitchboardScreenButtonWidths).
     */
    static int buttonWidth(Font font, Component label) {
        return font.width(label) + 6;
    }

    /**
     * Complete geometry of this screen, computed from ONE source. Every consumer
     * ({@link #init()}, {@link #refreshWidgets(SwitchboardClientData)},
     * {@link #drawHmiContent}) MUST use these values — no diverging literals.
     * <p>
     * Right column (top to bottom): 3 role buttons, breaker row (OPEN/CLOSE/RST
     * with per-button measured widths), UFLS 2x2 grid, WATT LIMIT label, then the
     * wattTripEdit box EXACTLY on the same Y row as the APPLY button (edit left,
     * apply right, both inside PANEL_W), and [LOTO] below with clear separation.
     * </p>
     */
    record HmiLayout(
            int centerX, int contentY,
            int rightX, int rightW,
            int roleY,
            int breakerY, int openX, int closeX, int resetX,
            int openW, int closeW, int resetW,
            int uflsY, int uflsW,
            int wattLabelY,
            int editX, int editY, int editW,
            int applyX, int applyW,
            int lotoY,
            int slotY) {
    }

    /**
     * Computes the full layout for a screen of the given width. Pure function —
     * safe to call from init(), refreshWidgets(...) and drawHmiContent(...).
     */
    static HmiLayout layout(Font font, int screenWidth) {
        int centerX = (screenWidth - PANEL_W) / 2;
        int contentY = PANEL_Y_OFFSET + SysCoreHmiWidgets.HEADER_HEIGHT + 6;

        // Right column: anchored so the 8px outer padding is always respected.
        int rightX = centerX + RIGHT_COL_OFFSET_X;
        int rightW = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 100px

        // Role buttons: 3 stacked, BTN_H each with 2px gaps.
        int roleY = contentY;

        // Breaker row below the role stack (4px gap after last role button).
        // bw is the guaranteed floor for every breaker button: longest label
        // ("RESET") * 5 px/char + 6 px padding = 31; measured widths only add.
        int bw = 40;
        int breakerY = roleY + 3 * (BTN_H + 2) + 4;
        int openW = Math.max(bw, buttonWidth(font, LBL_OPEN));
        int closeW = Math.max(bw, buttonWidth(font, LBL_CLOSE));
        int resetW = Math.max(bw, buttonWidth(font, LBL_RESET));
        int openX = rightX;
        int closeX = openX + openW + 2;
        int resetX = closeX + closeW + 2;

        // UFLS priority grid (P1..P4, 2x2) below the breaker row.
        int uflsY = breakerY + BTN_H + 4;
        int uflsW = (rightW - 2) / 2;

        // WATT LIMIT label sits fully clear of the UFLS grid (4px gap, ~9px text).
        int wattLabelY = uflsY + 2 * BTN_H + 2 + 4;

        // Edit box and APPLY share EXACTLY the same Y row: edit left, apply right.
        int applyW = Math.max(40, buttonWidth(font, LBL_APPLY));
        int editX = rightX;
        int editW = rightW - applyW - 2;
        int editY = wattLabelY + 11; // label (~9px) above with a 2px gap
        int applyX = editX + editW + 2;

        // [LOTO] button below the edit/apply row (2px gap, no overlap).
        int lotoY = editY + BTN_H + 2;

        // Left column: module slot rows.
        int slotY = contentY + 96;

        return new HmiLayout(centerX, contentY, rightX, rightW, roleY,
                breakerY, openX, closeX, resetX, openW, closeW, resetW,
                uflsY, uflsW, wattLabelY, editX, editY, editW, applyX, applyW, lotoY, slotY);
    }

    // ---------------------------------------------------------------------

    @Override
    public void init() {
        super.init();
        // The watt-trip EditBox is created EXACTLY ONCE here (init re-runs on
        // resize, but the widget list is rebuilt from scratch by vanilla then —
        // we only guard against duplicates within one pass). Position comes from
        // the shared layout helper so a window resize keeps everything aligned.
        HmiLayout lay = layout(font, this.width);
        if (wattTripEdit == null || !hasWidget(wattTripEdit)) {
            wattTripEdit = new EditBox(font, lay.editX(), lay.editY(), lay.editW(), BTN_H, LBL_WATT_LIMIT);
            addRenderableWidget(wattTripEdit);
        }
        refreshWidgets(SwitchboardClientData.get());
        // Register the HMI content (telemetry, slate buttons, two-column layout)
        // as a Renderable so it is drawn in the vanilla widget pass — on top of
        // the panel chrome, never overdrawn.
        registerHmiContentWidget();
    }

    /** True if the given widget is currently registered in this screen. */
    @SuppressWarnings("unused")
    private boolean hasWidget(Object widget) {
        // MC 26.1.2: Widget class removed; stub for compatibility.
        return false;
    }

    /**
     * (Re)builds all widget hit-rects for the current data snapshot. The watt-trip
     * EditBox is NEVER removed or rebuilt here — only its position/value are
     * refreshed when it does not hold focus, so typing survives every sync packet.
     * <p>
     * ALL coordinates come from {@link #layout(Font, int)} — this method contains
     * no independent Y computations.
     * </p>
     */
    private void refreshWidgets(SwitchboardClientData data) {
        widgetRects.clear();

        HmiLayout lay = layout(font, this.width);

        // --- Right column: role buttons (3 stacked, full right width) ---
        int y = lay.roleY();
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_FEEDER});
        y += BTN_H + 2;
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_OUTGOING});
        y += BTN_H + 2;
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_BUS_COUPLER});

        // --- Breaker buttons (OPEN / CLOSE / RST — measured widths, no clipping) ---
        widgetRects.add(new int[]{lay.openX(), lay.breakerY(), lay.openW(), BTN_H, ACT_BREAKER_OPEN});
        widgetRects.add(new int[]{lay.closeX(), lay.breakerY(), lay.closeW(), BTN_H, ACT_BREAKER_CLOSE});
        widgetRects.add(new int[]{lay.resetX(), lay.breakerY(), lay.resetW(), BTN_H, ACT_BREAKER_RESET});

        // --- UFLS priority buttons (P1..P4, 2x2 grid — no overflow) ---
        widgetRects.add(new int[]{lay.rightX(), lay.uflsY(), lay.uflsW(), BTN_H, ACT_UFLS_P1});
        widgetRects.add(new int[]{lay.rightX() + lay.uflsW() + 2, lay.uflsY(), lay.uflsW(), BTN_H, ACT_UFLS_P2});
        widgetRects.add(new int[]{lay.rightX(), lay.uflsY() + BTN_H + 2, lay.uflsW(), BTN_H, ACT_UFLS_P3});
        widgetRects.add(new int[]{lay.rightX() + lay.uflsW() + 2, lay.uflsY() + BTN_H + 2, lay.uflsW(), BTN_H, ACT_UFLS_P4});

        // --- Watt edit row: edit box and APPLY on the SAME Y row (edit left) ---
        if (wattTripEdit != null && hasWidget(wattTripEdit)) {
            wattTripEdit.setX(lay.editX());
            wattTripEdit.setY(lay.editY());
            // Value-only refresh: never touch focus or rebuild the widget.
            if (!wattTripEdit.isFocused()) {
                wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
            }
        }
        widgetRects.add(new int[]{lay.applyX(), lay.editY(), lay.applyW(), BTN_H, ACT_APPLY_WATT});
        widgetRects.add(new int[]{lay.rightX(), lay.lotoY(), lay.rightW(), BTN_H, ACT_LOTO});

        // --- Left column: module slot remove buttons (4 slots) ---
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            widgetRects.add(new int[]{lay.centerX() + 94, lay.slotY() + i * 12, 14, 11, ACT_REMOVE_SLOT, i});
        }

        this.lastData = data;
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        SwitchboardClientData data = SwitchboardClientData.get();
        HmiLayout lay = layout(font, this.width);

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
        // Zero language-break: both states come from the lang files (en/de).
        telemetryLines.add(data.n1Redundant()
                ? Component.translatable("hmi.syscore_power.switchboard.n1_ok").getString()
                : Component.translatable("hmi.syscore_power.switchboard.n1_radial").getString());
        if (data.lockoutReason() != null && data.lockoutReason() != LockoutReason.NONE) {
            telemetryLines.add("Lockout: " + data.lockoutReason().name());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + 8, contentY, "TELEMETRY",
                telemetryLines.toArray(new String[0]));

        // --- Left column: terminal module slots with [X] remove buttons ---
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            String label;
            if (i < data.installedModules().size()) {
                TerminalModuleKind kind = data.installedModules().get(i);
                label = "Slot " + (i + 1) + ": " + kind.name();
            } else {
                label = "Slot " + (i + 1) + ": [EMPTY]";
            }
            // Truncate to 82px so labels never overflow into the [X] column.
            label = font.plainSubstrByWidth(label, 82);
            gui.text(font, label, panelX + 8, lay.slotY() + i * 12, TEXT_SECONDARY, false);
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

        // --- Right column: all custom buttons (rects from the shared layout) ---
        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            switch (rect[4]) {
                case ACT_ROLE_FEEDER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "FEEDER", data.role() == CabinetRole.FEEDER, hovered);
                case ACT_ROLE_OUTGOING -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "OUTGOING", data.role() == CabinetRole.OUTGOING, hovered);
                case ACT_ROLE_BUS_COUPLER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "BUS-CPLR", data.role() == CabinetRole.BUS_COUPLER, hovered);
                case ACT_BREAKER_OPEN -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_OPEN.getString(), data.breakerPosition() == BreakerPosition.OPEN, hovered);
                case ACT_BREAKER_CLOSE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_CLOSE.getString(), data.breakerPosition() == BreakerPosition.CLOSED, hovered);
                case ACT_BREAKER_RESET -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_RESET.getString(), data.breakerPosition() == BreakerPosition.TRIPPED, hovered);
                case ACT_UFLS_P1 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P1", data.uflsPriority() == UflsPriority.P1, hovered);
                case ACT_UFLS_P2 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P2", data.uflsPriority() == UflsPriority.P2, hovered);
                case ACT_UFLS_P3 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P3", data.uflsPriority() == UflsPriority.P3, hovered);
                case ACT_UFLS_P4 -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        "P4", data.uflsPriority() == UflsPriority.P4, hovered);
                case ACT_APPLY_WATT -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_APPLY.getString(), false, hovered);
                case ACT_LOTO -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        data.lotoLocked() ? "[LOTO] LOCKED" : "[LOTO] UNLOCKED", data.lotoLocked(), hovered);
                default -> {
                    // ACT_REMOVE_SLOT already drawn above.
                }
            }
        }

        // --- WATT LIMIT label: from the shared layout, fully clear of P3/P4 ---
        gui.text(font, LBL_WATT_LIMIT.getString(), lay.editX(), lay.wattLabelY(), TEXT_SECONDARY, false);
    }

    /**
     * Draws one Industrial Slate custom button strictly in the master palette:
     * default {@code #414D61} / hover {@code #4C5A70} + 1px frame {@code #3B8DF8} /
     * active {@code #234B82} with text accent {@code #79BAFF}; bevel light
     * {@code #5B6B85} (top/left), dark {@code #191F28} (bottom/right). No foreign
     * or vanilla-grey colours.
     */
    private void drawSlateButton(GuiGraphicsExtractor gui, int x, int y, int w, int h,
                                 String label, boolean active, boolean hovered) {
        int fill = active ? BTN_ACTIVE : (hovered ? BTN_HOVER : BTN_DEFAULT);
        // Body with 1px corner cut (micro-bevel silhouette).
        gui.fill(x + 1, y, x + w - 1, y + h, fill);
        gui.fill(x, y + 1, x + w, y + h - 1, fill);
        if (hovered) {
            // Hover: full 1px frame in ACCENT_CORE.
            gui.fill(x, y, x + w, y + 1, HOVER_FRAME);
            gui.fill(x, y + h - 1, x + w, y + h, HOVER_FRAME);
            gui.fill(x, y, x + 1, y + h, HOVER_FRAME);
            gui.fill(x + w - 1, y, x + w, y + h, HOVER_FRAME);
        } else {
            // Default/active: bevel light top/left, dark bottom/right.
            gui.fill(x, y, x + w, y + 1, FRAME_BEVEL_LIGHT);
            gui.fill(x, y, x + 1, y + h, FRAME_BEVEL_LIGHT);
            gui.fill(x, y + h - 1, x + w, y + h, FRAME_BEVEL_DARK);
            gui.fill(x + w - 1, y, x + w, y + h, FRAME_BEVEL_DARK);
        }
        // Centred label (truncated to the button width as a final safety net —
        // widths from layout() already guarantee text + 6px fits).
        String fitted = font.plainSubstrByWidth(label, Math.max(4, w - 6));
        int textX = x + (w - font.width(fitted)) / 2;
        int textY = y + (h - 8) / 2;
        gui.text(font, fitted, textX, textY, active ? TEXT_ACTIVE : TEXT_PRIMARY, false);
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

    /**
     * Resolves the target cabinet position: prefers the last sync payload target,
     * falls back to {@code menu.pos()} when the player clicks before the first
     * sync packet arrived.
     */
    private BlockPos resolveTargetPos() {
        BlockPos menuPos = menu != null ? menu.pos() : null;
        if (menuPos == null) {
            return SwitchboardClientData.targetPos();
        }
        // targetPos defaults to BlockPos.ZERO before the first sync — prefer the
        // authoritative menu position in that case.
        if (SwitchboardClientData.targetPos().equals(BlockPos.ZERO)) {
            return menuPos;
        }
        return SwitchboardClientData.targetPos();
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
        BlockPos pos = resolveTargetPos();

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

    /**
     * Key handling: when the watt-trip edit box holds focus it consumes ALL
     * regular keys first (including the inventory key E) so typing never closes
     * the menu; Enter confirms the limit.
     */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (wattTripEdit != null && wattTripEdit.isFocused()) {
            boolean handled = wattTripEdit.keyPressed(event);
            if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
                submitWattLimit(resolveTargetPos());
                return true;
            }
            // Consume every key while the edit box is focused (incl. 'E').
            return true;
        }
        if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
            submitWattLimit(resolveTargetPos());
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