package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.platform.menu.FeConverterMenu;
import de.mts.syscore.power.platform.network.FeConverterActionPayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Industrial Slate HMI screen for bidirectional multiblock FE converter stations (PT1..PT8). */
public class FeConverterScreen extends BasePowerHmiScreen<FeConverterMenu> {

    public static final int PANEL_W = 260;
    public static final int PANEL_H = 212;
    public static final int RIGHT_COL_OFFSET_X = 128;
    public static final int PANEL_PADDING = 8;
    private static final int BTN_H = 14;

    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_ENTER_KP = 335;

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

    private static final int ACT_DIR = 1;
    private static final int ACT_APPLY = 2;
    private static final int ACT_RESET = 3;
    private static final int ACT_LOTO = 4;

    static final Component LBL_TITLE = Component.translatable("hmi.syscore_power.converter.title");
    static final Component LBL_TELEMETRY = Component.translatable("hmi.syscore_power.converter.telemetry");
    static final Component LBL_FORMED = Component.translatable("hmi.syscore_power.converter.formed");
    static final Component LBL_INCOMPLETE = Component.translatable("hmi.syscore_power.converter.incomplete");
    static final Component LBL_DIRECTION = Component.translatable("hmi.syscore_power.converter.direction");
    static final Component LBL_DIR_GRID_TO_FE = Component.translatable("hmi.syscore_power.converter.dir.grid_to_fe");
    static final Component LBL_DIR_FE_TO_GRID = Component.translatable("hmi.syscore_power.converter.dir.fe_to_grid");
    static final Component LBL_DIR_STANDBY = Component.translatable("hmi.syscore_power.converter.dir.standby");
    static final Component LBL_MAX_WATTS = Component.translatable("hmi.syscore_power.converter.max_watts");
    static final Component LBL_APPLY = Component.translatable("hmi.syscore_power.converter.apply");
    static final Component LBL_RESET = Component.translatable("hmi.syscore_power.converter.reset");
    static final Component LBL_LOTO_LOCKED = Component.translatable("hmi.syscore_power.converter.loto_locked");
    static final Component LBL_LOTO_UNLOCKED = Component.translatable("hmi.syscore_power.converter.loto_unlocked");

    @Nullable
    private EditBox maxWattsEdit;
    @Nullable
    private FeConverterClientData lastData;
    private final List<int[]> widgetRects = new ArrayList<>();
    private double guiMouseX;
    private double guiMouseY;

    public FeConverterScreen(FeConverterMenu menu, Inventory playerInventory, Component title) {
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

    private FeConverterClientData currentData() {
        return FeConverterClientData.get(menu != null ? menu.pos() : null);
    }

    @Override
    public void init() {
        super.init();
        FeConverterClientData data = currentData();
        int rx = panelX() + RIGHT_COL_OFFSET_X;
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 124
        int applyW = 50;
        int editW = rw - applyW - 2;
        int contentY = panelY() + SysCoreHmiWidgets.HEADER_HEIGHT + 6;
        int editY = contentY + 62 + 11;

        maxWattsEdit = new EditBox(font, rx, editY, editW, BTN_H, LBL_MAX_WATTS);
        maxWattsEdit.setValue(String.valueOf(data.maxWattsLimit()));
        addRenderableWidget(maxWattsEdit);
        rebuildRects(data);
        registerHmiContentWidget();
    }

    private void rebuildRects(FeConverterClientData data) {
        widgetRects.clear();
        int px = panelX();
        int contentY = panelY() + SysCoreHmiWidgets.HEADER_HEIGHT + 6;
        int rx = px + RIGHT_COL_OFFSET_X;
        int rw = PANEL_W - RIGHT_COL_OFFSET_X - PANEL_PADDING; // 124
        int applyW = 50;
        int editW = rw - applyW - 2;

        int dirY = contentY + 11;
        widgetRects.add(new int[]{rx, dirY, rw, BTN_H, ACT_DIR, ConverterDirection.GRID_TO_FE.ordinal()});
        widgetRects.add(new int[]{rx, dirY + BTN_H + 2, rw, BTN_H, ACT_DIR, ConverterDirection.FE_TO_GRID.ordinal()});
        widgetRects.add(new int[]{rx, dirY + 2 * (BTN_H + 2), rw, BTN_H, ACT_DIR, ConverterDirection.STANDBY.ordinal()});

        int editY = contentY + 62 + 11;
        if (maxWattsEdit != null) {
            maxWattsEdit.setX(rx);
            maxWattsEdit.setY(editY);
            maxWattsEdit.setWidth(editW);
            if (!maxWattsEdit.isFocused()) {
                maxWattsEdit.setValue(String.valueOf(data.maxWattsLimit()));
            }
        }
        widgetRects.add(new int[]{rx + editW + 2, editY, applyW, BTN_H, ACT_APPLY, 0});

        int resetY = editY + BTN_H + 6;
        widgetRects.add(new int[]{rx, resetY, rw, BTN_H, ACT_RESET, 0});
        widgetRects.add(new int[]{rx, resetY + BTN_H + 4, rw, BTN_H, ACT_LOTO, 0});
        this.lastData = data;
    }

    @Override
    protected String hmiTitle() {
        return LBL_TITLE.getString();
    }

    @Override
    protected String hmiBadge() {
        FeConverterClientData d = currentData();
        String v = d.gridVoltage() != null ? d.gridVoltage().shortLabel() : "--";
        return "PT" + d.tierLevel() + " | " + v;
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
        FeConverterClientData d = currentData();
        if (lastData != d) {
            rebuildRects(d);
        }
        String vLabel = d.gridVoltage() != null ? d.gridVoltage().shortLabel() : "--";

        List<String> lines = new ArrayList<>();
        lines.add(d.formed() ? LBL_FORMED.getString() : LBL_INCOMPLETE.getString());
        lines.add("Grid: " + vLabel);
        lines.add(String.format(Locale.ROOT, "P: %.0f W", d.currentWatts()));
        lines.add(String.format(Locale.ROOT, "Rate: %d FE/t", d.currentFePerTick()));
        lines.add(String.format(Locale.ROOT, "Eff: %.1f%%", d.efficiency() * 100.0));
        lines.add(String.format(Locale.ROOT, "Temp: %.1f C", d.tempC()));
        if (d.sf6CapacityMb() > 0) {
            lines.add(String.format(Locale.ROOT, "SF6: %d/%d mB", d.sf6AmountMb(), d.sf6CapacityMb()));
        }
        if (d.lockoutReason() != null && d.lockoutReason() != LockoutReason.NONE) {
            lines.add(Component.translatable("hmi.syscore_power.converter.lockout",
                    HmiLockoutFormatter.format(d.lockoutReason())).getString());
        }
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, panelX + PANEL_PADDING, contentY,
                LBL_TELEMETRY.getString(), lines.toArray(new String[0]));

        // FE buffer progress bar (36px clear below 8-line box).
        int barX = panelX + PANEL_PADDING;
        int barY = contentY + 132;
        int barW = 112;
        int barH = 8;
        gui.fill(barX, barY, barX + barW, barY + barH, FRAME_BEVEL_DARK);
        gui.fill(barX + 1, barY + 1, barX + barW - 1, barY + barH - 1, BAR_BG);
        double pct = d.feCapacity() > 0L ? Math.min(1.0, (double) d.feBuffer() / d.feCapacity()) : 0.0;
        int fillW = (int) Math.round((barW - 2) * pct);
        if (fillW > 0) {
            gui.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1,
                    d.sf6CapacityMb() > 0 && d.sf6AmountMb() < d.requiredSf6Mb() ? BAR_FILL_WARN : BAR_FILL_OK);
        }
        String bufLabel = String.format(Locale.ROOT, "%d / %d FE", d.feBuffer(), d.feCapacity());
        gui.text(font, font.plainSubstrByWidth(bufLabel, barW), barX, barY + 10, TEXT_SECONDARY, false);

        int rx = panelX + RIGHT_COL_OFFSET_X;
        gui.text(font, LBL_DIRECTION.getString(), rx, contentY, TEXT_SECONDARY, false);
        gui.text(font, LBL_MAX_WATTS.getString(), rx, contentY + 62, TEXT_SECONDARY, false);

        for (int[] rect : widgetRects) {
            boolean hovered = isRectHovered(rect[0], rect[1], rect[2], rect[3]);
            switch (rect[4]) {
                case ACT_DIR -> {
                    ConverterDirection dir = ConverterDirection.values()[rect[5]];
                    String label = switch (dir) {
                        case GRID_TO_FE -> LBL_DIR_GRID_TO_FE.getString();
                        case FE_TO_GRID -> LBL_DIR_FE_TO_GRID.getString();
                        case STANDBY -> LBL_DIR_STANDBY.getString();
                    };
                    drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3], label, d.direction() == dir, hovered);
                }
                case ACT_APPLY -> drawSlateButton(gui, rect[0], rect[1], rect[2], rect[3],
                        LBL_APPLY.getString(), false, hovered);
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

    private BlockPos resolveTargetPos() {
        return menu != null && menu.pos() != null ? menu.pos() : currentData().pos();
    }

    private void submitWattsLimit() {
        if (maxWattsEdit == null) {
            return;
        }
        try {
            long limit = Long.parseLong(maxWattsEdit.getValue().trim());
            if (limit > 0L) {
                ClientPacketDistributor.sendToServer(new FeConverterActionPayload(
                        resolveTargetPos(), FeConverterActionPayload.Action.SET_MAX_WATTS_LIMIT, 0, limit));
            }
        } catch (NumberFormatException ignored) {
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean consumed) {
        if (event.button() == 0) {
            int mx = (int) event.x();
            int my = (int) event.y();
            BlockPos target = resolveTargetPos();
            for (int[] rect : widgetRects) {
                if (mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3]) {
                    switch (rect[4]) {
                        case ACT_DIR -> ClientPacketDistributor.sendToServer(
                                new FeConverterActionPayload(target, FeConverterActionPayload.Action.SET_DIRECTION, rect[5], 0L));
                        case ACT_APPLY -> submitWattsLimit();
                        case ACT_RESET -> ClientPacketDistributor.sendToServer(
                                new FeConverterActionPayload(target, FeConverterActionPayload.Action.RESET_LOCKOUT, 0, 0L));
                        case ACT_LOTO -> ClientPacketDistributor.sendToServer(
                                new FeConverterActionPayload(target, FeConverterActionPayload.Action.TOGGLE_LOTO, 0, 0L));
                        default -> {
                        }
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, consumed);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (maxWattsEdit != null && maxWattsEdit.isFocused()) {
            if (event.key() == KEY_ESCAPE) {
                maxWattsEdit.setFocused(false);
                return super.keyPressed(event);
            }
            if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
                submitWattsLimit();
                maxWattsEdit.setFocused(false);
                return true;
            }
            maxWattsEdit.keyPressed(event);
            return true;
        }
        if (event.key() == KEY_ENTER || event.key() == KEY_ENTER_KP) {
            submitWattsLimit();
            return true;
        }
        return super.keyPressed(event);
    }
}
