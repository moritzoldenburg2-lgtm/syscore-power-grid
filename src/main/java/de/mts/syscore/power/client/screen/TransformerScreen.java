package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.platform.menu.TransformerMenu;
import de.mts.syscore.power.platform.network.TransformerActionPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Industrial Slate HMI screen for multiblock power transformer controllers (PT1..PT8). */
public class TransformerScreen extends BasePowerHmiScreen<TransformerMenu> {

    public static final int PANEL_W = 268;
    public static final int PANEL_H = 212;
    public static final int RIGHT_COL_OFFSET_X = 136;
    public static final int PANEL_PADDING = 8;
    private static final int BTN_H = 14;

    private static final int BTN_DEFAULT = 0xFF414D61;
    private static final int BTN_HOVER = 0xFF4C5A70;
    private static final int BTN_ACTIVE = 0xFF234B82;
    private static final int FRAME_BEVEL_LIGHT = 0xFF5B6B85;
    private static final int FRAME_BEVEL_DARK = 0xFF191F28;
    private static final int HOVER_FRAME = 0xFF3B8DF8;
    private static final int BAR_BG = 0xFF262E3B;
    private static final int BAR_FILL_OK = 0xFF3B8DF8;
    private static final int BAR_FILL_WARN = 0xFFE0A82E;
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_HOVER = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;

    private static final int ACT_MODE = 1;
    private static final int ACT_TAP = 2;
    private static final int ACT_RESET = 3;
    private static final int ACT_LOTO = 4;

    static final Component LBL_TITLE = Component.translatable("hmi.syscore_power.transformer.title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.transformer.telemetry");
    static final Component LBL_FORMED = Component.translatable("hmi.syscore_power.transformer.formed");
    static final Component LBL_INCOMPLETE = Component.translatable("hmi.syscore_power.transformer.incomplete");
    static final Component LBL_MODE = Component.translatable("hmi.syscore_power.transformer.mode");
    static final Component LBL_MODE_AUTO = Component.translatable("hmi.syscore_power.transformer.mode.auto");
    static final Component LBL_MODE_STEP_UP = Component.translatable("hmi.syscore_power.transformer.mode.step_up");
    static final Component LBL_MODE_STEP_DOWN = Component.translatable("hmi.syscore_power.transformer.mode.step_down");
    static final Component LBL_MODE_ISOLATED = Component.translatable("hmi.syscore_power.transformer.mode.isolated");
    static final Component LBL_TAP = Component.translatable("hmi.syscore_power.transformer.tap");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.transformer.reset");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.transformer.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.transformer.loto_unlocked");

    private final List<int[]> widgetRects = new ArrayList<>();
    private double guiMouseX;
    private double guiMouseY;

    public TransformerScreen(TransformerMenu menu, Inventory playerInventory, Component title) {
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
    public void init() {
        super.init();
        rebuildRects();
        registerHmiContentWidget();
    }

    private void rebuildRects() {
        widgetRects.clear();
        int px = panelX();
        int contentY = panelY() + SysCoreHmiWidgets.HEADER_HEIGHT + 6;
        int rx = px + RIGHT_COL_OFFSET_X;
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 124
        int halfW = (rw - 2) / 2; // 61

        // Modes (2x2)
        int modeY = contentY + 11;
        widgetRects.add(new int[]{rx, modeY, halfW, BTN_H, ACT_MODE, TransformerMode.AUTO_BIDIRECTIONAL.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, modeY, rw - halfW - 2, BTN_H, ACT_MODE, TransformerMode.STEP_UP.ordinal()});
        widgetRects.add(new int[]{rx, modeY + BTN_H + 2, halfW, BTN_H, ACT_MODE, TransformerMode.STEP_DOWN.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, modeY + BTN_H + 2, rw - halfW - 2, BTN_H, ACT_MODE, TransformerMode.ISOLATED.ordinal()});

        // Tap changer (3 + 2 rows -> zero clipping in EN & DE)
        int tapY = modeY + 34 + 11;
        int tw3 = (rw - 4) / 3; // 40
        widgetRects.add(new int[]{rx, tapY, tw3, BTN_H, ACT_TAP, TapSetting.MINUS_5.ordinal()});
        widgetRects.add(new int[]{rx + tw3 + 2, tapY, tw3, BTN_H, ACT_TAP, TapSetting.MINUS_2_5.ordinal()});
        widgetRects.add(new int[]{rx + 2 * (tw3 + 2), tapY, rw - 2 * (tw3 + 2), BTN_H, ACT_TAP, TapSetting.NOMINAL.ordinal()});
        widgetRects.add(new int[]{rx, tapY + BTN_H + 2, halfW, BTN_H, ACT_TAP, TapSetting.PLUS_2_5.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, tapY + BTN_H + 2, rw - halfW - 2, BTN_H, ACT_TAP, TapSetting.PLUS_5.ordinal()});

        int resetY = tapY + 34;
        widgetRects.add(new int[]{rx, resetY, rw, BTN_H, ACT_RESET, 0});
        widgetRects.add(new int[]{rx, resetY + BTN_H + 4, rw, BTN_H, ACT_LOTO, 0});
    }

    @Override
    protected String hmiTitle() {
        return LBL_TITLE.getString();
    }

    private TransformerClientData currentData() {
        return TransformerClientData.get(menu != null ? menu.pos() : null);
    }

    @Override
    protected String hmiBadge() {
        TransformerClientData d = currentData();
        String p = d.primaryVoltage() != null ? d.primaryVoltage().shortLabel() : "--";
        return "PT" + d.tierLevel() + " | " + p;
    }

    @Override
    protected MachineState hmiMachineState() {
        PowerVisualState vs = currentData().visualState();
        return switch (vs) {
            case ONLINE -> MachineState.RUNNING;
            case OVERLOAD -> MachineState.TRIPPED;
            case LOCKOUT -> MachineState.LOCKOUT;
            case IDLE, OFF -> MachineState.IDLE;
        };
    }

    @Override
    protected Boolean hmiLoto() {
        return currentData().lotoLocked();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        this.guiMouseX = mouseX;
        this.guiMouseY = mouseY;
        super.extractRenderState(gui, mouseX, mouseY, partialTick);
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        if (widgetRects.isEmpty()) {
            rebuildRects();
        }
        TransformerClientData d = currentData();
        String pLabel = d.primaryVoltage() != null ? d.primaryVoltage().shortLabel() : "--";
        String sLabel = d.secondaryVoltage() != null ? d.secondaryVoltage().shortLabel() : "--";

        List<String> lines = new ArrayList<>();
        lines.add(d.formed() ? LBL_FORMED.getString() : LBL_INCOMPLETE.getString());
        lines.add(pLabel + " <-> " + sLabel);
        lines.add(String.format(Locale.ROOT, "P: %.0f / %d W", d.outputWatts(), d.ratedWatts()));
        lines.add(String.format(Locale.ROOT, "Eff: %.1f%%", d.efficiency() * 100.0));
        lines.add(String.format(Locale.ROOT, "Loss: %.0f W", d.lossWatts()));
        lines.add(String.format(Locale.ROOT, "Core: %.1f C", d.coreTempC()));
        if (d.fluidCapacityMb() > 0) {
            lines.add(String.format(Locale.ROOT, "Cool: %d/%d mB", d.fluidAmountMb(), d.fluidCapacityMb()));
        }
        if (d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE) {
            lines.add(Component.translatable("hmi.syscore_power.transformer.lockout",
                    HmiLockoutFormatter.format(d.lockoutReason())).getString());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), lines.toArray(new String[0]));

        // Fluid bar below telemetry box for oil/SF6 tiers (36px clear below 8-line box).
        if (d.fluidCapacityMb() > 0) {
            int barX = panelX + PANEL_PADDING;
            int barY = contentY + 132;
            int barW = 120;
            int barH = 8;
            gui.fill(barX, barY, barX + barW, barY + barH, FRAME_BEVEL_DARK);
            gui.fill(barX + 1, barY + 1, barX + barW - 1, barY + barH - 1, BAR_BG);
            int fillW = (int) Math.round((barW - 2) * Math.min(1.0, (double) d.fluidAmountMb() / d.fluidCapacityMb()));
            int fillCol = d.fluidAmountMb() >= d.requiredFluidMb() ? BAR_FILL_OK : BAR_FILL_WARN;
            if (fillW > 0) {
                gui.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, fillCol);
            }
        }

        int rx = panelX + RIGHT_COL_OFFSET_X;
        gui.text(font, LBL_MODE.getString(), rx, contentY, TEXT_SECONDARY, false);
        gui.text(font, LBL_TAP.getString(), rx, contentY + 45, TEXT_SECONDARY, false);

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            int kind = rect[4];
            int val = rect[5];
            switch (kind) {
                case ACT_MODE -> {
                    TransformerMode m = TransformerMode.values()[val];
                    String label = switch (m) {
                        case AUTO_BIDIRECTIONAL -> LBL_MODE_AUTO.getString();
                        case STEP_UP -> LBL_MODE_STEP_UP.getString();
                        case STEP_DOWN -> LBL_MODE_STEP_DOWN.getString();
                        case ISOLATED -> LBL_MODE_ISOLATED.getString();
                    };
                    drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], label, d.mode() == m, hovered);
                }
                case ACT_TAP -> {
                    TapSetting t = TapSetting.values()[val];
                    drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], t.shortLabel(), d.tap() == t, hovered);
                }
                case ACT_RESET -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_RESET.getString(), d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE, hovered);
                case ACT_LOTO -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        d.lotoLocked() ? LBL_LOTO_LOCKED.getString() : LBL_LOTO_UNLOCKED.getString(),
                        d.lotoLocked(), hovered);
                default -> {
                }
            }
        }
    }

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
        gui.text(font, fitted, x + (w - font.width(fitted)) / 2, y + (h - 8) / 2, textColor, false);
    }

    private boolean isRectHovered(int x, int y, int w, int h) {
        return guiMouseX >= x && guiMouseX < x + w && guiMouseY >= y && guiMouseY < y + h;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean consumed) {
        if (event.button() == 0) {
            int mx = (int) event.x();
            int my = (int) event.y();
            BlockPos target = menu != null && menu.pos() != null ? menu.pos() : currentData().pos();
            for (int[] rect : widgetRects) {
                if (mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3]) {
                    switch (rect[4]) {
                        case ACT_MODE -> ClientPacketDistributor.sendToServer(
                                new TransformerActionPayload(target, TransformerActionPayload.Action.SET_MODE, rect[5]));
                        case ACT_TAP -> ClientPacketDistributor.sendToServer(
                                new TransformerActionPayload(target, TransformerActionPayload.Action.SET_TAP, rect[5]));
                        case ACT_RESET -> ClientPacketDistributor.sendToServer(
                                new TransformerActionPayload(target, TransformerActionPayload.Action.RESET_LOCKOUT, 0));
                        case ACT_LOTO -> ClientPacketDistributor.sendToServer(
                                new TransformerActionPayload(target, TransformerActionPayload.Action.TOGGLE_LOTO, 0));
                        default -> {
                        }
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, consumed);
    }
}
