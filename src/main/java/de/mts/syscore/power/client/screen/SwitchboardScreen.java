package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.client.SysCoreHmiWidgets;
import de.mts.syscore.platform.client.ui.SysCoreUiTheme;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerMenu;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Switchboard HMI screen for the SysCore Power switchboard cabinet.
 * <p>
 * Renders live telemetry, terminal module slots, role switcher, breaker controls,
 * watt-trip limit input, UFLS priority buttons, and LOTO toggle.
 * </p>
 */
public class SwitchboardScreen extends BasePowerHmiScreen<AbstractContainerMenu> {

    /** Button width for control buttons. */
    private static final int BTN_W = 44;

    /** Button height for control buttons. */
    private static final int BTN_H = 16;

    /** Spacing between button rows. */
    private static final int BTN_ROW_SPACING = 22;

    /** Telemetry HUD box width. */
    private static final int HUD_W = 120;

    /** Telemetry HUD box height per line. */
    private static final int HUD_LINE_H = 10;

    /** X-offset for the telemetry HUD box. */
    private static final int HUD_X_OFFSET = 10;

    /** Y-offset for the telemetry HUD box below header. */
    private static final int HUD_Y_OFFSET = SysCoreHmiWidgets.HEADER_HEIGHT + 16;

    /** X-offset for the role/breaker/UFLS controls. */
    private static final int CONTROLS_X_OFFSET = 140;

    /** Y-offset for controls below header. */
    private static final int CONTROLS_Y_OFFSET = SysCoreHmiWidgets.HEADER_HEIGHT + 16;

    /** Terminal module slot width. */
    private static final int MODULE_SLOT_W = 160;

    /** Y-offset for terminal module slots. */
    private static final int MODULE_Y_OFFSET = 100;

    /** Watt-trip limit edit box. */
    @Nullable
    private EditBox wattTripEdit;

    /** Current pending actions for button clicks. */
    private final List<Runnable> actionQueue = new ArrayList<>();

    /** Role buttons: FEEDER, OUTGOING, BUS_COUPLER. */
    @Nullable
    private Button feederBtn;

    @Nullable
    private Button outgoingBtn;

    @Nullable
    private Button busCouplerBtn;

    /** Breaker buttons: OPEN, CLOSED, RESET TRIP. */
    @Nullable
    private Button breakerOpenBtn;

    @Nullable
    private Button breakerCloseBtn;

    @Nullable
    private Button breakerResetBtn;

    /** UFLS priority buttons: P1, P2, P3, P4. */
    @Nullable
    private Button uflsP1Btn;

    @Nullable
    private Button uflsP2Btn;

    @Nullable
    private Button uflsP3Btn;

    @Nullable
    private Button uflsP4Btn;

    /** LOTO toggle button. */
    @Nullable
    private Button lotoBtn;

    public SwitchboardScreen(AbstractContainerMenu menu, AbstractContainerMenu playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected void init() {
        super.init();
        createButtons();
    }

    /**
     * Creates all control buttons for the screen.
     */
    private void createButtons() {
        SwitchboardClientData data = SwitchboardClientData.get();
        int centerX = (this.width - PANEL_WIDTH) / 2;
        int startY = CONTROLS_Y_OFFSET + 4;

        // Role buttons (FEEDER, OUTGOING, BUS_COUPLER)
        int roleY = startY;
        feederBtn = createRoleButton("FEEDER", CabinetRole.FEEDER, centerX, roleY, data.role() == CabinetRole.FEEDER);
        outgoingBtn = createRoleButton("OUTGOING", CabinetRole.OUTGOING, centerX + BTN_W + 4, roleY, data.role() == CabinetRole.OUTGOING);
        busCouplerBtn = createRoleButton("BUS_COUPLER", CabinetRole.BUS_COUPLER, centerX + 2 * (BTN_W + 4), roleY, data.role() == CabinetRole.BUS_COUPLER);

        // Breaker buttons (OPEN, CLOSED, RESET TRIP)
        int breakerY = roleY + BTN_ROW_SPACING + 4;
        breakerOpenBtn = createBreakerButton("OPEN", BreakerPosition.OPEN, centerX, breakerY);
        breakerCloseBtn = createBreakerButton("CLOSED", BreakerPosition.CLOSED, centerX + BTN_W + 4, breakerY);
        breakerResetBtn = createBreakerButton("RESET TRIP", BreakerPosition.TRIPPED, centerX + 2 * (BTN_W + 4), breakerY);

        // UFLS priority buttons (P1, P2, P3, P4)
        int uflsY = breakerY + BTN_ROW_SPACING + 4;
        uflsP1Btn = createUflsButton("P1", UflsPriority.P1, centerX, uflsY, data.uflsPriority() == UflsPriority.P1);
        uflsP2Btn = createUflsButton("P2", UflsPriority.P2, centerX + BTN_W + 4, uflsY, data.uflsPriority() == UflsPriority.P2);
        uflsP3Btn = createUflsButton("P3", UflsPriority.P3, centerX + 2 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P3);
        uflsP4Btn = createUflsButton("P4", UflsPriority.P4, centerX + 3 * (BTN_W + 4), uflsY, data.uflsPriority() == UflsPriority.P4);

        // Watt-trip limit edit box
        int editX = centerX;
        int editY = uflsY + BTN_ROW_SPACING + 4;
        if (wattTripEdit != null) {
            wattTripEdit.remove();
        }
        wattTripEdit = new EditBox(font, editX, editY, 80, 16, Component.literal("Watt Trip Limit"));
        wattTripEdit.setResponder(value -> {
            try {
                long limit = Long.parseLong(value);
                if (limit > 0) {
                    SwitchboardClientData.addPendingAction(() -> {
                        // Network worker will send this
                    });
                }
            } catch (NumberFormatException ignored) {
                // Ignore invalid input
            }
        });
        wattTripEdit.setValue(String.valueOf(data.wattTripLimit()));
        addRenderableWidget(wattTripEdit);

        // LOTO toggle button
        int lotoX = centerX + 80 + 4;
        lotoBtn = Button.builder(Component.literal(data.lotoLocked() ? "[LOTO] LOCKED" : "[LOTO] UNLOCKED"),
                button -> {
                    SwitchboardClientData.addPendingAction(() -> {
                        // Network worker will send LOTO toggle
                    });
                })
                .bounds(lotoX, editY, 80, 16)
                .build();
        addRenderableWidget(lotoBtn);
    }

    /**
     * Creates a role selection button.
     */
    private Button createRoleButton(String label, CabinetRole role, int x, int y, boolean active) {
        return Button.builder(Component.literal(label), button -> {
            SwitchboardClientData.addPendingAction(() -> {
                // Network worker will send role change
            });
        })
                .bounds(x, y, BTN_W, BTN_H)
                .active(!active)
                .build();
    }

    /**
     * Creates a breaker position button.
     */
    private Button createBreakerButton(String label, BreakerPosition position, int x, int y) {
        return Button.builder(Component.literal(label), button -> {
            SwitchboardClientData.addPendingAction(() -> {
                // Network worker will send breaker command
            });
        })
                .bounds(x, y, BTN_W, BTN_H)
                .build();
    }

    /**
     * Creates a UFLS priority button.
     */
    private Button createUflsButton(String label, UflsPriority priority, int x, int y, boolean active) {
        return Button.builder(Component.literal(label), button -> {
            SwitchboardClientData.addPendingAction(() -> {
                // Network worker will send UFLS priority change
            });
        })
                .bounds(x, y, BTN_W, BTN_H)
                .active(!active)
                .build();
    }

    @Override
    protected void renderWidget(GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick) {
        // Render buttons
        if (feederBtn != null) feederBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (outgoingBtn != null) outgoingBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (busCouplerBtn != null) busCouplerBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (breakerOpenBtn != null) breakerOpenBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (breakerCloseBtn != null) breakerCloseBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (breakerResetBtn != null) breakerResetBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (uflsP1Btn != null) uflsP1Btn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (uflsP2Btn != null) uflsP2Btn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (uflsP3Btn != null) uflsP3Btn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (uflsP4Btn != null) uflsP4Btn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (lotoBtn != null) lotoBtn.extractRenderState(gui, mouseX, mouseY, partialTick);
        if (wattTripEdit != null) wattTripEdit.extractRenderState(gui, mouseX, mouseY, partialTick);
    }

    @Override
    protected void drawHmiContent(GuiGraphicsExtractor gui, int panelX, int contentY) {
        SwitchboardClientData data = SwitchboardClientData.get();
        Font font = gui.minecraft().font;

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
        int hudY = panelX + contentY + HUD_Y_OFFSET - panelX;
        // Recalculate: hudY should be relative to panel
        hudY = contentY + HUD_Y_OFFSET - (SysCoreHmiWidgets.HEADER_HEIGHT + 6);
        SysCoreHmiWidgets.drawTelemetryHudBox(gui, font, hudX, contentY + HUD_Y_OFFSET, title,
                telemetryLines.toArray(new String[0]));

        // Draw terminal module slots
        int moduleY = contentY + MODULE_Y_OFFSET - (SysCoreHmiWidgets.HEADER_HEIGHT + 6);
        for (int i = 0; i < SwitchboardClientData.SLOT_COUNT; i++) {
            if (i < data.installedModules().size()) {
                TerminalModuleKind kind = data.installedModules().get(i);
                String label = "Slot " + (i + 1) + ": " + kind.name();
                gui.text(font, label, panelX + 10, contentY + MODULE_Y_OFFSET - (SysCoreHmiWidgets.HEADER_HEIGHT + 6) + i * 12,
                        SysCoreUiTheme.TEXT_SECONDARY, false);
            } else {
                String label = "Slot " + (i + 1) + ": [EMPTY]";
                gui.text(font, label, panelX + 10, contentY + MODULE_Y_OFFSET - (SysCoreHmiWidgets.HEADER_HEIGHT + 6) + i * 12,
                        SysCoreUiTheme.TEXT_MUTED, false);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Process pending actions
        processPendingActions();
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        // Process pending actions on release
        processPendingActions();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /**
     * Processes any pending actions from the action queue.
     */
    private void processPendingActions() {
        for (Runnable action : actionQueue) {
            action.run();
        }
        actionQueue.clear();
    }

    @Override
    protected String hmiTitle() {
        return "Switchboard";
    }

    @Override
    protected String hmiBadge() {
        SwitchboardClientData data = SwitchboardClientData.get();
        int tierLevel = data.role() == CabinetRole.FEEDER ? 1 : 3;
        return "PT" + tierLevel + " | 1 kV LV";
    }

    @Override
    protected MachineState hmiMachineState() {
        SwitchboardClientData data = SwitchboardClientData.get();
        PowerVisualState visual = data.visualState();
        if (visual == PowerVisualState.LOCKOUT) {
            return MachineState.LOCKOUT;
        } else if (visual == PowerVisualState.ONLINE) {
            return MachineState.RUNNING;
        } else if (visual == PowerVisualState.OVERLOAD) {
            return MachineState.TRIPPED;
        }
        return MachineState.IDLE;
    }

    @Override
    protected Boolean hmiLoto() {
        SwitchboardClientData data = SwitchboardClientData.get();
        return data.lotoLocked() ? Boolean.TRUE : Boolean.FALSE;
    }
}
