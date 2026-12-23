package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.platform.menu.RenewableMenu;
import de.mts.syscore.power.platform.network.RenewableActionPayload;
import de.mts.syscore.power.platform.network.RenewableKind;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Industrial Slate HMI screen for solar panels (T1..T4) and small/large wind turbines. */
public class RenewableScreen extends BasePowerHmiScreen<RenewableMenu> {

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
    private static final int BAR_FILL_GOOD = 0xFF36B34E;
    private static final int BAR_FILL_WARN = 0xFFE0A82E;
    private static final int TEXT_PRIMARY = 0xFFF0F5FA;
    private static final int TEXT_HOVER = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFFA9B7CC;
    private static final int TEXT_ACTIVE = 0xFF79BAFF;

    private static final int ACT_ENABLE = 1;
    private static final int ACT_BRAKE = 2;
    private static final int ACT_RESET = 3;
    private static final int ACT_LOTO = 4;
    private static final int ACT_REVALIDATE = 5;

    static final Component LBL_SOLAR_TITLE = Component.translatable("hmi.syscore_power.renewable.solar_title");
    static final Component LBL_WIND_TITLE = Component.translatable("hmi.syscore_power.renewable.wind_title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.renewable.telemetry");
    static final Component LBL_CONTROLS = Component.translatable("hmi.syscore_power.renewable.controls");
    static final Component LBL_FORMED = Component.translatable("hmi.syscore_power.renewable.formed");
    static final Component LBL_INCOMPLETE = Component.translatable("hmi.syscore_power.renewable.incomplete");
    static final Component LBL_SKY_OK = Component.translatable("hmi.syscore_power.renewable.sky_ok");
    static final Component LBL_SKY_BLOCKED = Component.translatable("hmi.syscore_power.renewable.sky_blocked");
    static final Component LBL_ROTOR_OK = Component.translatable("hmi.syscore_power.renewable.rotor_ok");
    static final Component LBL_ROTOR_BLOCKED = Component.translatable("hmi.syscore_power.renewable.rotor_blocked");
    static final Component LBL_FEED_ON = Component.translatable("hmi.syscore_power.renewable.feed_on");
    static final Component LBL_FEED_OFF = Component.translatable("hmi.syscore_power.renewable.feed_off");
    static final Component LBL_BRAKE_ON = Component.translatable("hmi.syscore_power.renewable.brake_on");
    static final Component LBL_BRAKE_OFF = Component.translatable("hmi.syscore_power.renewable.brake_off");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.renewable.reset");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.renewable.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.renewable.loto_unlocked");
    static final Component LBL_REVALIDATE = Component.translatable("hmi.syscore_power.renewable.revalidate");

    private final List<int[]> widgetRects = new ArrayList<>();
    private RenewableKind lastBuiltKind;
    private double guiMouseX;
    private double guiMouseY;

    public RenewableScreen(RenewableMenu menu, Inventory playerInventory, Component title) {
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

    private RenewableClientData currentData() {
        return RenewableClientData.get(menu != null ? menu.pos() : null);
    }

    private void rebuildRects() {
        widgetRects.clear();
        RenewableKind kind = currentData().kind();
        lastBuiltKind = kind;
        int px = panelX();
        int contentY = panelY() + SysCoreHmiWidgets.HEADER_HEIGHT + 6;
        int rx = px + RIGHT_COL_OFFSET_X;
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 124
        int y = contentY + 11;

        widgetRects.add(new int[]{rx, y, rw, BTN_H, ACT_ENABLE});
        y += BTN_H + 4;
        if (kind.isWind()) {
            widgetRects.add(new int[]{rx, y, rw, BTN_H, ACT_BRAKE});
            y += BTN_H + 4;
        }
        widgetRects.add(new int[]{rx, y, rw, BTN_H, ACT_RESET});
        y += BTN_H + 4;
        widgetRects.add(new int[]{rx, y, rw, BTN_H, ACT_LOTO});
        y += BTN_H + 4;
        if (kind.isMultiblock()) {
            widgetRects.add(new int[]{rx, y, rw, BTN_H, ACT_REVALIDATE});
        }
    }

    @Override
    protected String hmiTitle() {
        return currentData().kind().isSolar() ? LBL_SOLAR_TITLE.getString() : LBL_WIND_TITLE.getString();
    }

    @Override
    protected String hmiBadge() {
        RenewableClientData d = currentData();
        return (d.kind().isSolar() ? "T" : "PT") + d.tierLevel() + " | " + d.voltageLabel();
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
        RenewableClientData d = currentData();
        if (widgetRects.isEmpty() || lastBuiltKind != d.kind()) {
            rebuildRects();
        }

        List<String> lines = buildTelemetryLines(d);
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), fitTelemetryLines(lines, RIGHT_COL_OFFSET_X - PANEL_PADDING - 8));

        // Output bar at contentY + 136 with 20% tick marks.
        int barX = panelX + PANEL_PADDING;
        int barY = contentY + 136;
        int barW = 120;
        int barH = 10;
        gui.fill(barX, barY, barX + barW, barY + barH, FRAME_BEVEL_DARK);
        gui.fill(barX + 1, barY + 1, barX + barW - 1, barY + barH - 1, BAR_BG);
        int fillW = (int) Math.round((barW - 2) * d.outputFraction());
        if (fillW > 0) {
            int col = d.availableWatts() > d.nominalWatts() * 1.01 ? BAR_FILL_WARN : BAR_FILL_GOOD;
            gui.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, col);
        }
        for (int i = 1; i < 5; i++) {
            int tx = barX + (barW * i) / 5;
            gui.fill(tx, barY + 1, tx + 1, barY + barH - 1, PANEL_BASE);
        }

        int rx = panelX + RIGHT_COL_OFFSET_X;
        gui.text(font, LBL_CONTROLS.getString(), rx, contentY, TEXT_SECONDARY, false);

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            switch (rect[4]) {
                case ACT_ENABLE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        d.enabled() ? LBL_FEED_ON.getString() : LBL_FEED_OFF.getString(), d.enabled(), hovered);
                case ACT_BRAKE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        d.stormBrakeEnabled() ? LBL_BRAKE_ON.getString() : LBL_BRAKE_OFF.getString(),
                        d.stormBrakeEnabled(), hovered);
                case ACT_RESET -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_RESET.getString(),
                        d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE, hovered);
                case ACT_LOTO -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        d.lotoLocked() ? LBL_LOTO_LOCKED.getString() : LBL_LOTO_UNLOCKED.getString(),
                        d.lotoLocked(), hovered);
                case ACT_REVALIDATE -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_REVALIDATE.getString(), d.formed(), hovered);
                default -> {
                }
            }
        }
    }

    /**
     * Builds the compact telemetry lines rendered inside {@link SysCoreHmiWidgets#drawTelemetryHudBox}.
     * Guaranteed to emit at most 8 lines even for {@link RenewableKind#LARGE_WIND} with an active lockout,
     * preserving at least 8 px clearance above the output bar at {@code contentY + 136}.
     */
    public static List<String> buildTelemetryLines(RenewableClientData d) {
        List<String> lines = new ArrayList<>(8);
        if (d.kind().isMultiblock()) {
            lines.add(d.formed() ? LBL_FORMED.getString() : LBL_INCOMPLETE.getString());
        }
        if (d.kind().isWind()) {
            String sky = d.skyAccess() ? LBL_SKY_OK.getString() : LBL_SKY_BLOCKED.getString();
            String rotor = d.rotorClear() ? LBL_ROTOR_OK.getString() : LBL_ROTOR_BLOCKED.getString();
            lines.add(sky + " | " + rotor);
            lines.add(String.format(Locale.ROOT, "RPM: %.1f / %.1f", d.rotorRpm(), d.nominalRpm()));
            lines.add(String.format(Locale.ROOT, "Y: %d | H: %.1f", d.hubAltitudeY(), d.inertia()));
        } else {
            lines.add(d.skyAccess() ? LBL_SKY_OK.getString() : LBL_SKY_BLOCKED.getString());
            lines.add(String.format(Locale.ROOT, "Eff: %.0f%%", d.effectiveFactor() * 100.0));
        }
        lines.add(String.format(Locale.ROOT, "Avail: %.0f W", d.availableWatts()));
        lines.add(String.format(Locale.ROOT, "P: %.0f / %d W", d.suppliedWatts(), d.nominalWatts()));
        lines.add(String.format(Locale.ROOT, "Grid: %.2f Hz", d.busFrequencyHz()));
        if (d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE) {
            lines.add(Component.translatable("hmi.syscore_power.renewable.lockout",
                    HmiLockoutFormatter.format(d.lockoutReason())).getString());
        }
        return lines;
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
                    RenewableActionPayload.Action action = switch (rect[4]) {
                        case ACT_ENABLE -> RenewableActionPayload.Action.TOGGLE_ENABLED;
                        case ACT_BRAKE -> RenewableActionPayload.Action.TOGGLE_STORM_BRAKE;
                        case ACT_RESET -> RenewableActionPayload.Action.RESET_LOCKOUT;
                        case ACT_LOTO -> RenewableActionPayload.Action.TOGGLE_LOTO;
                        case ACT_REVALIDATE -> RenewableActionPayload.Action.REVALIDATE_STRUCTURE;
                        default -> null;
                    };
                    if (action != null) {
                        ClientPacketDistributor.sendToServer(new RenewableActionPayload(target, action));
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, consumed);
    }
}
