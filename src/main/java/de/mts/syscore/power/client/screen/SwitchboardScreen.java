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

    /** Industrial Slate MASTER palette (DESIGN_RULES.md section 4 — strict). */
    private static final int BTN_DEFAULT = 0xFF414D61;   // SURFACE_ELEVATED
    private static final int BTN_HOVER = 0xFF4C5A70;     // hover fill
    private static final int BTN_ACTIVE = 0xFF234B82;    // ACCENT_DEEP
    private static final int FRAME_BEVEL_LIGHT = 0xFF5B6B85; // BEVEL_HIGHLIGHT (top/left)
    private static final int FRAME_BEVEL_DARK = 0xFF191F28;  // BORDER_DEEP (bottom/right)
    private static final int HOVER_FRAME = 0xFF3B8DF8;   // ACCENT_CORE
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_HOVER = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;   // ACCENT_GLOW

    /** Enlarged panel: 248x196 px for collision-free EN/DE layout. */
    public static final int PANEL_W = 248;
    public static final int PANEL_H = 196;

    /** Button height for control buttons. */
    private static final int BTN_H = 14;

    /** Right column geometry inside the panel (8px outer padding respected). */
    public static final int RIGHT_COL_OFFSET_X = 116;
    public static final int PANEL_PADDING = 8;

    /** GLFW key codes. */
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_ENTER_KP = 335;

    // ---------------------------------------------------------------------
    // Translatable labels — single source for rendering and width checks.
    // ---------------------------------------------------------------------
    static final Component LBL_TITLE = Component.translatable("hmi.syscore_power.switchboard.title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.switchboard.telemetry");
    static final Component LBL_ROLE_FEEDER = Component.translatable("hmi.syscore_power.switchboard.role.feeder");
    static final Component LBL_ROLE_OUTGOING = Component.translatable("hmi.syscore_power.switchboard.role.outgoing");
    static final Component LBL_ROLE_BUS_COUPLER = Component.translatable("hmi.syscore_power.switchboard.role.bus_coupler");
    static final Component LBL_OPEN = Component.translatable("hmi.syscore_power.switchboard.open");
    static final Component LBL_CLOSE = Component.translatable("hmi.syscore_power.switchboard.close");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.switchboard.reset");
    static final Component LBL_WATT_LIMIT = Component.translatable("hmi.syscore_power.switchboard.watt_limit");
    static final Component LBL_APPLY = Component.translatable("hmi.syscore_power.switchboard.apply");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.switchboard.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.switchboard.loto_unlocked");
    static final Component LBL_SLOT_EMPTY = Component.translatable("hmi.syscore_power.switchboard.slot_empty");
    static final Component LBL_N1_OK = Component.translatable("hmi.syscore_power.switchboard.n1_ok");
    static final Component LBL_N1_RADIAL = Component.translatable("hmi.syscore_power.switchboard.n1_radial");

    @Nullable
    private SwitchboardClientData lastData;

    @Nullable
    private EditBox wattTripEdit;

    /** Cached widget hit-rects: [x, y, w, h, actionType, (slotIndex)]. */
    private final List<int[]> widgetRects = new ArrayList<>();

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

    static int buttonWidth(Font font, Component label) {
        return font.width(label) + 6;
    }

    /** Fits 3 button widths inside {@code availableWidth} without exceeding it. */
    static int[] fitBreakerWidths(int availableWidth, int minW, int reqOpen, int reqClose, int reqReset) {
        int usable = Math.max(3, availableWidth - 4);
        int o = Math.max(minW, reqOpen);
        int c = Math.max(minW, reqClose);
        int r = Math.max(minW, reqReset);
        int sum = o + c + r;
        if (sum <= usable) {
            return new int[]{o, c, r};
        }
        // Redistribute based on raw requested widths first so shorter labels yield space.
        int base = usable / 3;
        int[] raw = {Math.max(1, reqOpen), Math.max(1, reqClose), Math.max(1, reqReset)};
        int rawSum = raw[0] + raw[1] + raw[2];
        if (rawSum <= usable) {
            int extra = usable - rawSum;
            return new int[]{
                    raw[0] + extra / 3,
                    raw[1] + (extra + 1) / 3,
                    raw[2] + (extra + 2) / 3
            };
        }
        // Fallback: proportional shrink that still fits exactly within usable.
        int fw0 = Math.max(1, raw[0] * usable / rawSum);
        int fw1 = Math.max(1, raw[1] * usable / rawSum);
        int fw2 = Math.max(1, usable - fw0 - fw1);
        if (fw0 + fw1 + fw2 > usable) {
            return new int[]{base, base, usable - 2 * base};
        }
        return new int[]{fw0, fw1, fw2};
    }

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

    static HmiLayout layout(Font font, int screenWidth, int panelY) {
        int centerX = (screenWidth - PANEL_W) / 2;
        int contentY = panelY + SysCoreHmiWidgets.HEADER_HEIGHT + 6;

        int rightX = centerX + RIGHT_COL_OFFSET_X;
        int rightW = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 124 px

        int roleY = contentY;

        int bw = (rightW - 4) / 3; // 40 px baseline
        int breakerY = roleY + 3 * (BTN_H + 2) + 4;
        int[] brkWidths = fitBreakerWidths(
                rightW, bw,
                buttonWidth(font, LBL_OPEN),
                buttonWidth(font, LBL_CLOSE),
                buttonWidth(font, LBL_RESET));
        int openW = brkWidths[0];
        int closeW = brkWidths[1];
        int resetW = brkWidths[2];
        int openX = rightX;
        int closeX = openX + openW + 2;
        int resetX = closeX + closeW + 2;

        int uflsY = breakerY + BTN_H + 4;
        int uflsW = (rightW - 2) / 2;

        int wattLabelY = uflsY + 2 * BTN_H + 2 + 4;

        int applyW = Math.min(rightW - 42, Math.max(40, buttonWidth(font, LBL_APPLY)));
        int editX = rightX;
        int editW = rightW - applyW - 2;
        int editY = wattLabelY + 11;
        int applyX = editX + editW + 2;

        int lotoY = editY + BTN_H + 2;
        int slotY = contentY + 96;

        return new HmiLayout(centerX, contentY, rightX, rightW, roleY,
                breakerY, openX, closeX, resetX, openW, closeW, resetW,
                uflsY, uflsW, wattLabelY, editX, editY, editW, applyX, applyW, lotoY, slotY);
    }

    static HmiLayout layout(Font font, int screenWidth) {
        return layout(font, screenWidth, (240 - PANEL_H) / 2);
    }

    private SwitchboardClientData currentData() {
        return SwitchboardClientData.get(menu != null ? menu.pos() : null);
    }

    @Override
    public void init() {
        super.init();
        SwitchboardClientData data = currentData();
        HmiLayout lay = layout(font, this.width, panelY());
        wattTripEdit = new EditBox(font, lay.editX(), lay.editY(), lay.editW(), BTN_H, LBL_WATT_LIMIT);
        wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
        addRenderableWidget(wattTripEdit);
        refreshWidgets(data);
        registerHmiContentWidget();
    }

    private void refreshWidgets(SwitchboardClientData data) {
        widgetRects.clear();

        HmiLayout lay = layout(font, this.width, panelY());

        int y = lay.roleY();
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_FEEDER});
        y += BTN_H + 2;
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_OUTGOING});
        y += BTN_H + 2;
        widgetRects.add(new int[]{lay.rightX(), y, lay.rightW(), BTN_H, ACT_ROLE_BUS_COUPLER});

        widgetRects.add(new int[]{lay.openX(), lay.breakerY(), lay.openW(), BTN_H, ACT_BREAKER_OPEN});
        widgetRects.add(new int[]{lay.closeX(), lay.breakerY(), lay.closeW(), BTN_H, ACT_BREAKER_CLOSE});
        widgetRects.add(new int[]{lay.resetX(), lay.breakerY(), lay.resetW(), BTN_H, ACT_BREAKER_RESET});

        widgetRects.add(new int[]{lay.rightX(), lay.uflsY(), lay.uflsW(), BTN_H, ACT_UFLS_P1});
        widgetRects.add(new int[]{lay.rightX() + lay.uflsW() + 2, lay.uflsY(), lay.uflsW(), BTN_H, ACT_UFLS_P2});
        widgetRects.add(new int[]{lay.rightX(), lay.uflsY() + BTN_H + 2, lay.uflsW(), BTN_H, ACT_UFLS_P3});
        widgetRects.add(new int[]{lay.rightX() + lay.uflsW() + 2, lay.uflsY() + BTN_H + 2, lay.uflsW(), BTN_H, ACT_UFLS_P4});

        if (wattTripEdit != null) {
            wattTripEdit.setX(lay.editX());
            wattTripEdit.setY(lay.editY());
            wattTripEdit.setWidth(lay.editW());
            if (!wattTripEdit.isFocused()) {
                wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
            }
        }
        widgetRects.add(new int[]{lay.applyX(), lay.editY(), lay.applyW(), BTN_H, ACT_APPLY_WATT});
        widgetRects.add(new int[]{lay.rightX(), lay.lotoY(), lay.rightW(), BTN_H, ACT_LOTO});

        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            widgetRects.add(new int[]{lay.centerX() + 98, lay.slotY() + i * 12, 14, 11, ACT_REMOVE_SLOT, i});
        }

        this.lastData = data;
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        SwitchboardClientData data = currentData();
        HmiLayout lay = layout(font, this.width, panelY());

        if (lastData != data) {
            refreshWidgets(data);
        }

        List<String> telemetryLines = new ArrayList<>();
        telemetryLines.add(String.format(java.util.Locale.ROOT, "V: %.1f V", data.volts()));
        telemetryLines.add(String.format(java.util.Locale.ROOT, "A: %.2f A", data.amps()));
        telemetryLines.add(String.format(java.util.Locale.ROOT, "W: %.1f / %.0f W", data.watts(), data.maxWatts()));
        telemetryLines.add(String.format(java.util.Locale.ROOT, "Hz: %.2f", data.frequencyHz()));
        telemetryLines.add(Component.translatable("hmi.syscore_power.switchboard.load",
                String.format(java.util.Locale.ROOT, "%.1f", data.loadPercent())).getString());
        telemetryLines.add(data.n1Redundant() ? LBL_N1_OK.getString() : LBL_N1_RADIAL.getString());
        if (data.lockoutReason() != null && data.lockoutReason() != LockoutReason.NONE) {
            telemetryLines.add(Component.translatable("hmi.syscore_power.switchboard.lockout",
                    HmiLockoutFormatter.format(data.lockoutReason())).getString());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), telemetryLines.toArray(new String[0]));

        var moduleKeys = data.effectiveModuleKeys();
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            String value;
            if (i < moduleKeys.size()) {
                var key = moduleKeys.get(i);
                var desc = de.mts.syscore.power.api.cabinet.TerminalModuleRegistry.get(key).orElse(null);
                value = desc != null
                        ? Component.translatable(desc.translationKey()).getString()
                        : key.path();
            } else {
                value = LBL_SLOT_EMPTY.getString();
            }
            String label = Component.translatable("hmi.syscore_power.switchboard.slot", i + 1, value).getString();
            label = font.plainSubstrByWidth(label, 86);
            gui.text(font, label, panelX + PANEL_PADDING, lay.slotY() + i * 12, TEXT_SECONDARY, false);
            if (i < moduleKeys.size()) {
                for (int[] rect : widgetRects) {
                    if (rect[4] == ACT_REMOVE_SLOT && rect.length > 5 && rect[5] == i) {
                        boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
                        drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], "X", false, hovered);
                        break;
                    }
                }
            }
        }

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            switch (rect[4]) {
                case ACT_ROLE_FEEDER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_ROLE_FEEDER.getString(), data.role() == CabinetRole.FEEDER, hovered);
                case ACT_ROLE_OUTGOING -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_ROLE_OUTGOING.getString(), data.role() == CabinetRole.OUTGOING, hovered);
                case ACT_ROLE_BUS_COUPLER -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_ROLE_BUS_COUPLER.getString(), data.role() == CabinetRole.BUS_COUPLER, hovered);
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
                        data.lotoLocked() ? LBL_LOTO_LOCKED.getString() : LBL_LOTO_UNLOCKED.getString(),
                        data.lotoLocked(), hovered);
                default -> {
                    // ACT_REMOVE_SLOT already drawn above.
                }
            }
        }

        gui.text(font, LBL_WATT_LIMIT.getString(), lay.editX(), lay.wattLabelY(), TEXT_SECONDARY, false);
    }

    /**
     * Draws one Industrial Slate button strictly per DESIGN_RULES.md section 4:
     * Default: #414D61 fill, top/left #5B6B85, bottom/right #191F28, text #F0F5FA.
     * Hover:   #4C5A70 fill, 1px border #3B8DF8 all around, text #FFFFFF.
     * Active:  #234B82 fill, inverted top/left #191F28, bottom/right #3B8DF8, text #79BAFF.
     */
    private void drawSlateButton(GuiGraphicsExtractor gui, int x, int y, int w, int h,
                                 String label, boolean active, boolean hovered) {
        int fill = hovered ? BTN_HOVER : (active ? BTN_ACTIVE : BTN_DEFAULT);
        int textColor = hovered ? TEXT_HOVER : (active ? TEXT_ACTIVE : TEXT_PRIMARY);

        gui.fill(x + 1, y, x + w - 1, y + h, fill);
        gui.fill(x, y + 1, x + w, y + h - 1, fill);
        if (hovered) {
            gui.fill(x, y, x + w, y + 1, HOVER_FRAME);
            gui.fill(x, y + h - 1, x + w, y + h, HOVER_FRAME);
            gui.fill(x, y, x + 1, y + h, HOVER_FRAME);
            gui.fill(x + w - 1, y, x + w, y + h, HOVER_FRAME);
        } else if (active) {
            gui.fill(x, y, x + w, y + 1, FRAME_BEVEL_DARK);
            gui.fill(x, y, x + 1, y + h, FRAME_BEVEL_DARK);
            gui.fill(x, y + h - 1, x + w, y + h, HOVER_FRAME);
            gui.fill(x + w - 1, y, x + w, y + h, HOVER_FRAME);
        } else {
            gui.fill(x, y, x + w, y + 1, FRAME_BEVEL_LIGHT);
            gui.fill(x, y, x + 1, y + h, FRAME_BEVEL_LIGHT);
            gui.fill(x, y + h - 1, x + w, y + h, FRAME_BEVEL_DARK);
            gui.fill(x + w - 1, y, x + w, y + h, FRAME_BEVEL_DARK);
        }

        String fitted = font.plainSubstrByWidth(label, Math.max(4, w - 4));
        int textX = x + (w - font.width(fitted)) / 2;
        int textY = y + (h - 8) / 2;
        gui.text(font, fitted, textX, textY, textColor, false);
    }

    private double guiMouseX;
    private double guiMouseY;

    private boolean isRectHovered(int x, int y, int w, int h) {
        return guiMouseX >= x && guiMouseX < x + w && guiMouseY >= y && guiMouseY < y + h;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        this.guiMouseX = mouseX;
        this.guiMouseY = mouseY;
        super.extractRenderState(gui, mouseX, mouseY, partialTick);
    }

    private BlockPos resolveTargetPos() {
        if (menu != null && menu.pos() != null) {
            return menu.pos();
        }
        return SwitchboardClientData.targetPos();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean consumed) {
        processPendingActions();

        if (event.button() != 0) {
            return super.mouseClicked(event, consumed);
        }

        int mouseX = (int) event.x();
        int mouseY = (int) event.y();

        for (int[] rect : widgetRects) {
            int x = rect[0], y = rect[1], w = rect[2], h = rect[3], actionType = rect[4];
            if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
                handleWidgetClick(actionType, rect);
                return true;
            }
        }

        return super.mouseClicked(event, consumed);
    }

    private void handleWidgetClick(int actionType, int[] rect) {
        SwitchboardClientData data = currentData();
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
            case ACT_UFLS_P1 -> toggleUfls(pos, data, UflsPriority.P1);
            case ACT_UFLS_P2 -> toggleUfls(pos, data, UflsPriority.P2);
            case ACT_UFLS_P3 -> toggleUfls(pos, data, UflsPriority.P3);
            case ACT_UFLS_P4 -> toggleUfls(pos, data, UflsPriority.P4);
            case ACT_LOTO -> SwitchboardClientData.addPendingAction(
                    new SwitchboardAction.ToggleLoto(pos));
            case ACT_APPLY_WATT -> submitWattLimit(pos);
            case ACT_REMOVE_SLOT -> {
                int slotIndex = rect.length > 5 ? rect[5] : -1;
                if (slotIndex >= 0 && slotIndex < data.effectiveModuleKeys().size()) {
                    SwitchboardClientData.addPendingAction(
                            new SwitchboardAction.RemoveModule(pos, slotIndex));
                }
            }
        }

        processPendingActions();
    }

    private void toggleUfls(BlockPos pos, SwitchboardClientData data, UflsPriority clicked) {
        UflsPriority target = data.uflsPriority() == clicked ? UflsPriority.NONE : clicked;
        SwitchboardClientData.addPendingAction(new SwitchboardAction.SetUfls(pos, target));
    }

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
        processPendingActions();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (wattTripEdit != null && wattTripEdit.isFocused()) {
            if (event.key() == KEY_ESCAPE) {
                wattTripEdit.setFocused(false);
                return super.keyPressed(event);
            }
            if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
                submitWattLimit(resolveTargetPos());
                wattTripEdit.setFocused(false);
                return true;
            }
            wattTripEdit.keyPressed(event);
            return true;
        }
        if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
            submitWattLimit(resolveTargetPos());
            return true;
        }
        return super.keyPressed(event);
    }

    private void processPendingActions() {
        for (SwitchboardAction action : SwitchboardClientData.consumePendingActions()) {
            action.send();
        }
    }

    @Override
    protected String hmiTitle() {
        return LBL_TITLE.getString();
    }

    @Override
    protected String hmiBadge() {
        SwitchboardClientData data = currentData();
        IPowerTier tier = PowerTiers.byLevel(data.tierLevel()).orElse(PowerTiers.PT1);
        return tier.code() + " | " + tier.defaultVoltage().shortLabel();
    }

    @Override
    protected MachineState hmiMachineState() {
        SwitchboardClientData data = currentData();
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
        return currentData().lotoLocked();
    }
}