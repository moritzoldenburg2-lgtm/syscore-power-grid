package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.platform.menu.GeneratorMenu;
import de.mts.syscore.power.platform.network.GeneratorActionPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Industrial Slate HMI screen for diesel gensets, sync turbines (with 56x56 synchronoscope), and condensers. */
public class GeneratorScreen extends BasePowerHmiScreen<GeneratorMenu> {

    public static final int PANEL_W = 276;
    public static final int PANEL_H = 216;
    public static final int RIGHT_COL_OFFSET_X = 140;
    public static final int PANEL_PADDING = 8;
    public static final int SYNC_SCOPE_SIZE = 56;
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
    private static final int SYNC_OK_GREEN = 0xFF36B34E;
    private static final int SYNC_FAULT_RED = 0xFFE54845;
    private static final int NEEDLE_GLOW = 0xFF79BAFF;
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_HOVER = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;

    private static final int ACT_START = 1;
    private static final int ACT_STOP = 2;
    private static final int ACT_COUPLE = 3;
    private static final int ACT_DECOUPLE = 4;
    private static final int ACT_TRIM_MINUS = 5;
    private static final int ACT_AUTO_SYNC = 6;
    private static final int ACT_TRIM_PLUS = 7;
    private static final int ACT_GOV = 8;
    private static final int ACT_RESET = 9;
    private static final int ACT_LOTO = 10;

    static final Component LBL_TITLE = Component.translatable("hmi.syscore_power.generator.title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.generator.telemetry");
    static final Component LBL_FORMED = Component.translatable("hmi.syscore_power.generator.formed");
    static final Component LBL_INCOMPLETE = Component.translatable("hmi.syscore_power.generator.incomplete");
    static final Component LBL_START = Component.translatable("hmi.syscore_power.generator.start");
    static final Component LBL_STOP = Component.translatable("hmi.syscore_power.generator.stop");
    static final Component LBL_COUPLE = Component.translatable("hmi.syscore_power.generator.couple");
    static final Component LBL_DECOUPLE = Component.translatable("hmi.syscore_power.generator.decouple");
    static final Component LBL_AUTO = Component.translatable("hmi.syscore_power.generator.auto");
    static final Component LBL_DROOP = Component.translatable("hmi.syscore_power.generator.droop");
    static final Component LBL_ISOCHRON = Component.translatable("hmi.syscore_power.generator.isochron");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.generator.reset");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.generator.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.generator.loto_unlocked");

    private final List<int[]> widgetRects = new ArrayList<>();
    private double guiMouseX;
    private double guiMouseY;

    public GeneratorScreen(GeneratorMenu menu, Inventory playerInventory, Component title) {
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
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 128
        int halfW = (rw - 2) / 2; // 63

        int rowY = contentY + 62;
        widgetRects.add(new int[]{rx, rowY, halfW, BTN_H, ACT_START, 0});
        widgetRects.add(new int[]{rx + halfW + 2, rowY, rw - halfW - 2, BTN_H, ACT_STOP, 0});

        rowY += BTN_H + 2;
        widgetRects.add(new int[]{rx, rowY, halfW, BTN_H, ACT_COUPLE, 0});
        widgetRects.add(new int[]{rx + halfW + 2, rowY, rw - halfW - 2, BTN_H, ACT_DECOUPLE, 0});

        rowY += BTN_H + 2;
        int thirdW = 28;
        int midW = rw - 2 * (thirdW + 2);
        widgetRects.add(new int[]{rx, rowY, thirdW, BTN_H, ACT_TRIM_MINUS, 0});
        widgetRects.add(new int[]{rx + thirdW + 2, rowY, midW, BTN_H, ACT_AUTO_SYNC, 0});
        widgetRects.add(new int[]{rx + thirdW + 2 + midW + 2, rowY, thirdW, BTN_H, ACT_TRIM_PLUS, 0});

        rowY += BTN_H + 2;
        widgetRects.add(new int[]{rx, rowY, halfW, BTN_H, ACT_GOV, GovernorMode.DROOP.ordinal()});
        widgetRects.add(new int[]{rx + halfW + 2, rowY, rw - halfW - 2, BTN_H, ACT_GOV, GovernorMode.ISOCHRONOUS.ordinal()});

        rowY += BTN_H + 4;
        widgetRects.add(new int[]{rx, rowY, rw, BTN_H, ACT_RESET, 0});

        rowY += BTN_H + 4;
        widgetRects.add(new int[]{rx, rowY, rw, BTN_H, ACT_LOTO, 0});
    }

    @Override
    protected String hmiTitle() {
        return LBL_TITLE.getString();
    }

    private GeneratorClientData currentData() {
        return GeneratorClientData.get(menu != null ? menu.pos() : null);
    }

    @Override
    protected String hmiBadge() {
        GeneratorClientData d = currentData();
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
        GeneratorClientData d = currentData();

        List<String> lines = new ArrayList<>();
        lines.add(d.formed() ? LBL_FORMED.getString() : LBL_INCOMPLETE.getString());
        lines.add(String.format(Locale.ROOT, "P: %.0f / %d W", d.outputWatts(), d.ratedWatts()));
        lines.add(String.format(Locale.ROOT, "Rotor: %.2f Hz", d.rotorHz()));
        lines.add(String.format(Locale.ROOT, "Bus: %.2f Hz", d.busFrequencyHz()));
        lines.add(String.format(Locale.ROOT, "Trim: %+.2f Hz", d.speedTrimHz()));
        lines.add(String.format(Locale.ROOT, "H: %.1f s", d.inertia()));
        if (d.fuelCapacityMb() > 0) {
            lines.add(String.format(Locale.ROOT, "Fuel: %d/%d mB", d.fuelAmountMb(), d.fuelCapacityMb()));
        }
        if (d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE) {
            lines.add(Component.translatable("hmi.syscore_power.generator.lockout",
                    HmiLockoutFormatter.format(d.lockoutReason())).getString());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), lines.toArray(new String[0]));

        if (d.fuelCapacityMb() > 0) {
            int barX = panelX + PANEL_PADDING;
            int barY = contentY + 136;
            int barW = 124;
            int barH = 8;
            gui.fill(barX, barY, barX + barW, barY + barH, FRAME_BEVEL_DARK);
            gui.fill(barX + 1, barY + 1, barX + barW - 1, barY + barH - 1, BAR_BG);
            int fillW = (int) Math.round((barW - 2) * Math.min(1.0, (double) d.fuelAmountMb() / d.fuelCapacityMb()));
            if (fillW > 0) {
                gui.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1,
                        d.fuelAmountMb() > 500 ? BAR_FILL_OK : BAR_FILL_WARN);
            }
        }

        // Right column top: 56x56 Synchronoscope dial for rotating sync machines.
        int rx = panelX + RIGHT_COL_OFFSET_X;
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING;
        int sx = rx + (rw - SYNC_SCOPE_SIZE) / 2;
        if (d.family().hasSynchronoscope()) {
            drawSynchronoscope(gui, sx, contentY, d);
        } else {
            String status = d.coupled() ? "ONLINE" : (d.running() ? "SPINUP" : "STOPPED");
            gui.fill(rx, contentY + 12, rx + rw, contentY + 46, FRAME_BEVEL_DARK);
            gui.fill(rx + 1, contentY + 13, rx + rw - 1, contentY + 45, BAR_BG);
            gui.text(font, status, rx + (rw - font.width(status)) / 2, contentY + 25,
                    d.coupled() ? SYNC_OK_GREEN : TEXT_SECONDARY, false);
        }

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            int kind = rect[4];
            int val = rect[5];
            switch (kind) {
                case ACT_START -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_START.getString(), d.running(), hovered);
                case ACT_STOP -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_STOP.getString(), !d.running(), hovered);
                case ACT_COUPLE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_COUPLE.getString(), d.coupled(), hovered);
                case ACT_DECOUPLE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_DECOUPLE.getString(), !d.coupled(), hovered);
                case ACT_TRIM_MINUS -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], "-", false, hovered);
                case ACT_AUTO_SYNC -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_AUTO.getString(), d.autoSyncEnabled(), hovered);
                case ACT_TRIM_PLUS -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], "+", false, hovered);
                case ACT_GOV -> {
                    GovernorMode m = GovernorMode.fromOrdinalSafe(val);
                    String label = m == GovernorMode.DROOP ? LBL_DROOP.getString() : LBL_ISOCHRON.getString();
                    drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], label, d.governorMode() == m, hovered);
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

    /** Renders the 56x56 Industrial Slate synchronoscope (47.50..52.50 Hz scale, green +-0.15 Hz window). */
    private void drawSynchronoscope(GuiGraphicsExtractor gui, int x, int y, GeneratorClientData d) {
        int s = SYNC_SCOPE_SIZE;
        gui.fill(x + 1, y, x + s - 1, y + s, FRAME_BEVEL_DARK);
        gui.fill(x, y + 1, x + s, y + s - 1, FRAME_BEVEL_DARK);
        gui.fill(x + 1, y + 1, x + s - 1, y + s - 1, BAR_BG);

        double targetHz = d.busVolts() > 0.0 && d.busFrequencyHz() > 0.0
                ? d.busFrequencyHz() : GeneratorSpec.NOMINAL_HZ;
        double minHz = GeneratorSpec.BLACKOUT_THRESHOLD_HZ; // 47.50
        double maxHz = GeneratorSpec.OVERSPEED_THRESHOLD_HZ; // 52.50
        double span = maxHz - minHz;

        // Horizontal frequency band inside dial (y + 18 .. y + 36)
        int bandX = x + 4;
        int bandW = s - 8;
        int bandY = y + 20;
        int bandH = 14;
        gui.fill(bandX, bandY, bandX + bandW, bandY + bandH, FRAME_BEVEL_DARK);

        // Green +-0.15 Hz target window
        double winLo = Math.max(minHz, targetHz - GeneratorSpec.SYNC_WINDOW_HZ);
        double winHi = Math.min(maxHz, targetHz + GeneratorSpec.SYNC_WINDOW_HZ);
        int wx1 = bandX + (int) Math.round((winLo - minHz) / span * bandW);
        int wx2 = bandX + (int) Math.round((winHi - minHz) / span * bandW);
        gui.fill(wx1, bandY + 1, Math.max(wx1 + 2, wx2), bandY + bandH - 1, SYNC_OK_GREEN);

        // Live rotor needle
        double clampedRotor = Math.max(minHz, Math.min(maxHz, d.rotorHz()));
        int needleX = bandX + (int) Math.round((clampedRotor - minHz) / span * (bandW - 1));
        boolean inWindow = Math.abs(d.rotorHz() - targetHz) <= GeneratorSpec.SYNC_WINDOW_HZ + 1e-6;
        int needleCol = d.coupled() ? SYNC_OK_GREEN : (inWindow ? NEEDLE_GLOW : SYNC_FAULT_RED);
        gui.fill(needleX, bandY - 2, needleX + 2, bandY + bandH + 2, needleCol);

        // Top & bottom labels
        String title = "SYNC";
        gui.text(font, title, x + (s - font.width(title)) / 2, y + 5, TEXT_SECONDARY, false);
        String diffTxt = String.format(Locale.ROOT, "%+.2f", d.rotorHz() - targetHz);
        gui.text(font, diffTxt, x + (s - font.width(diffTxt)) / 2, y + s - 13,
                inWindow ? SYNC_OK_GREEN : TEXT_PRIMARY, false);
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
                        case ACT_START -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.START, 0, 0.0));
                        case ACT_STOP -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.STOP, 0, 0.0));
                        case ACT_COUPLE -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.COUPLE, 0, 0.0));
                        case ACT_DECOUPLE -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.DECOUPLE, 0, 0.0));
                        case ACT_TRIM_MINUS -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.ADJUST_TRIM, 0, -0.05));
                        case ACT_AUTO_SYNC -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.TOGGLE_AUTO_SYNC, 0, 0.0));
                        case ACT_TRIM_PLUS -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.ADJUST_TRIM, 0, 0.05));
                        case ACT_GOV -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.SET_GOVERNOR, rect[5], 0.0));
                        case ACT_RESET -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.RESET_LOCKOUT, 0, 0.0));
                        case ACT_LOTO -> ClientPacketDistributor.sendToServer(
                                new GeneratorActionPayload(target, GeneratorActionPayload.Action.TOGGLE_LOTO, 0, 0.0));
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
