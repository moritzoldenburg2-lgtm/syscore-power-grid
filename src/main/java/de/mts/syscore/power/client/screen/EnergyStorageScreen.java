package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.core.storage.StorageSpec;
import de.mts.syscore.power.platform.menu.EnergyStorageMenu;
import de.mts.syscore.power.platform.network.EnergyStorageActionPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Industrial Slate HMI screen for UPS, 48V exotic UPS, battery cabinets, BESS, and SMES. */
public class EnergyStorageScreen extends BasePowerHmiScreen<EnergyStorageMenu> {

    public static final int PANEL_W = 268;
    public static final int PANEL_H = 216;
    public static final int RIGHT_COL_OFFSET_X = 136;
    public static final int PANEL_PADDING = 8;
    private static final int BTN_H = 14;

    private static final int BTN_DEFAULT = 0xFF414D61;
    private static final int BTN_HOVER = 0xFF4C5A70;
    private static final int BTN_ACTIVE = 0xFF234B82;
    private static final int FRAME_BEVEL_LIGHT = 0xFF5B6B85;
    private static final int FRAME_BEVEL_DARK = 0xFF191F28;
    private static final int HOVER_FRAME = 0xFF3B8DF8;
    private static final int PANEL_BASE = 0xFF333D4D;
    private static final int BAR_BG = 0xFF262E3B;
    private static final int BAR_FILL_OK = 0xFF3B8DF8;
    private static final int BAR_FILL_GOOD = 0xFF36B34E;
    private static final int BAR_FILL_WARN = 0xFFE0A82E;
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_HOVER = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;

    private static final int ACT_MODE = 1;
    private static final int ACT_RESET = 2;
    private static final int ACT_LOTO = 3;

    static final Component LBL_TITLE = Component.translatable("hmi.syscore_power.storage.title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.storage.telemetry");
    static final Component LBL_FORMED = Component.translatable("hmi.syscore_power.storage.formed");
    static final Component LBL_INCOMPLETE = Component.translatable("hmi.syscore_power.storage.incomplete");
    static final Component LBL_NO_CLAMP = Component.translatable("hmi.syscore_power.storage.no_clamp");
    static final Component LBL_MODE = Component.translatable("hmi.syscore_power.storage.mode");
    static final Component LBL_MODE_AUTO = Component.translatable("hmi.syscore_power.storage.mode.auto");
    static final Component LBL_MODE_CHARGE = Component.translatable("hmi.syscore_power.storage.mode.charge");
    static final Component LBL_MODE_DISCHARGE = Component.translatable("hmi.syscore_power.storage.mode.discharge");
    static final Component LBL_MODE_STANDBY = Component.translatable("hmi.syscore_power.storage.mode.standby");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.storage.reset");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.storage.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.storage.loto_unlocked");

    private final List<int[]> widgetRects = new ArrayList<>();
    private double guiMouseX;
    private double guiMouseY;

    public EnergyStorageScreen(EnergyStorageMenu menu, Inventory playerInventory, Component title) {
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

        int modeY = contentY + 11;
        widgetRects.add(new int[]{rx, modeY, halfW, BTN_H, ACT_MODE, StorageMode.AUTO_BUFFER.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, modeY, rw - halfW - 2, BTN_H, ACT_MODE, StorageMode.CHARGE_ONLY.ordinal()});
        widgetRects.add(new int[]{rx, modeY + BTN_H + 2, halfW, BTN_H, ACT_MODE, StorageMode.DISCHARGE_ONLY.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, modeY + BTN_H + 2, rw - halfW - 2, BTN_H, ACT_MODE, StorageMode.STANDBY.ordinal()});

        int resetY = modeY + 38;
        widgetRects.add(new int[]{rx, resetY, rw, BTN_H, ACT_RESET, 0});
        widgetRects.add(new int[]{rx, resetY + BTN_H + 4, rw, BTN_H, ACT_LOTO, 0});
    }

    @Override
    protected String hmiTitle() {
        return LBL_TITLE.getString();
    }

    private EnergyStorageClientData currentData() {
        return EnergyStorageClientData.get(menu != null ? menu.pos() : null);
    }

    @Override
    protected String hmiBadge() {
        EnergyStorageClientData d = currentData();
        String v = d.voltageTier() != null ? d.voltageTier().shortLabel() : "--";
        return "PT" + d.tierLevel() + " | " + v;
    }

    @Override
    protected MachineState hmiMachineState() {
        return switch (currentData().visualState()) {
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
        EnergyStorageClientData d = currentData();
        double storedWh = (double) d.storedWt() / StorageSpec.WATT_TICKS_PER_WH;
        double capWh = (double) d.capacityWt() / StorageSpec.WATT_TICKS_PER_WH;

        List<String> lines = new ArrayList<>();
        if (d.family().isLocalClampOnly() && !d.localClampCoupled()) {
            lines.add(LBL_NO_CLAMP.getString());
        } else {
            lines.add(d.formed() ? LBL_FORMED.getString() : LBL_INCOMPLETE.getString());
        }
        lines.add(String.format(Locale.ROOT, "SoC: %.1f%%", d.socFraction() * 100.0));
        lines.add(String.format(Locale.ROOT, "E: %.0f / %.0f Wh", storedWh, capWh));
        lines.add(String.format(Locale.ROOT, "In: %.0f W", d.chargeWatts()));
        lines.add(String.format(Locale.ROOT, "Out: %.0f W", d.dischargeWatts()));
        lines.add(String.format(Locale.ROOT, "Temp: %.1f C", d.tempC()));
        if (d.mediumCapacityMb() > 0) {
            lines.add(String.format(Locale.ROOT, "Med: %d/%d mB", d.mediumAmountMb(), d.mediumCapacityMb()));
        }
        if (d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE) {
            lines.add(Component.translatable("hmi.syscore_power.storage.lockout",
                    HmiLockoutFormatter.format(d.lockoutReason())).getString());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), lines.toArray(new String[0]));

        // SoC progress bar with 20% tick marks.
        int barX = panelX + PANEL_PADDING;
        int barY = contentY + 134;
        int barW = 120;
        int barH = 10;
        gui.fill(barX, barY, barX + barW, barY + barH, FRAME_BEVEL_DARK);
        gui.fill(barX + 1, barY + 1, barX + barW - 1, barY + barH - 1, BAR_BG);
        int fillW = (int) Math.round((barW - 2) * d.socFraction());
        if (fillW > 0) {
            int col = d.socFraction() > 0.25 ? BAR_FILL_GOOD : BAR_FILL_WARN;
            gui.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, col);
        }
        for (int i = 1; i < 5; i++) {
            int tx = barX + (barW * i) / 5;
            gui.fill(tx, barY + 1, tx + 1, barY + barH - 1, PANEL_BASE);
        }

        // Optional electrolyte / SF6 cryo bar below SoC bar.
        if (d.mediumCapacityMb() > 0) {
            int mBarY = barY + 14;
            int mBarH = 8;
            gui.fill(barX, mBarY, barX + barW, mBarY + mBarH, FRAME_BEVEL_DARK);
            gui.fill(barX + 1, mBarY + 1, barX + barW - 1, mBarY + mBarH - 1, BAR_BG);
            int mFillW = (int) Math.round((barW - 2) * Math.min(1.0, (double) d.mediumAmountMb() / d.mediumCapacityMb()));
            int mCol = d.mediumAmountMb() >= d.minRequiredMediumMb() ? BAR_FILL_OK : BAR_FILL_WARN;
            if (mFillW > 0) {
                gui.fill(barX + 1, mBarY + 1, barX + 1 + mFillW, mBarY + mBarH - 1, mCol);
            }
        }

        int rx = panelX + RIGHT_COL_OFFSET_X;
        gui.text(font, LBL_MODE.getString(), rx, contentY, TEXT_SECONDARY, false);

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            int kind = rect[4];
            int val = rect[5];
            switch (kind) {
                case ACT_MODE -> {
                    StorageMode m = StorageMode.fromOrdinalSafe(val);
                    String label = switch (m) {
                        case AUTO_BUFFER -> LBL_MODE_AUTO.getString();
                        case CHARGE_ONLY -> LBL_MODE_CHARGE.getString();
                        case DISCHARGE_ONLY -> LBL_MODE_DISCHARGE.getString();
                        case STANDBY -> LBL_MODE_STANDBY.getString();
                    };
                    drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], label, d.mode() == m, hovered);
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
                                new EnergyStorageActionPayload(target, EnergyStorageActionPayload.Action.SET_MODE, rect[5]));
                        case ACT_RESET -> ClientPacketDistributor.sendToServer(
                                new EnergyStorageActionPayload(target, EnergyStorageActionPayload.Action.RESET_LOCKOUT, 0));
                        case ACT_LOTO -> ClientPacketDistributor.sendToServer(
                                new EnergyStorageActionPayload(target, EnergyStorageActionPayload.Action.TOGGLE_LOTO, 0));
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
