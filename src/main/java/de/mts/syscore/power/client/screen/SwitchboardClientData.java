package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.power.TelemetrySnapshot;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side data bridge for the Switchboard HMI screen.
 * <p>
 * This record holds all display-relevant fields that the screen needs to render.
 * A separate network-payload worker will populate the {@link #set(SwitchboardClientData)}
 * method from incoming sync packets.
 * </p>
 */
public record SwitchboardClientData(
        CabinetRole role,
        BreakerPosition breakerPosition,
        boolean lotoLocked,
        long wattTripLimit,
        UflsPriority uflsPriority,
        DoorVariant doorVariant,
        boolean doorOpen,
        PowerVisualState visualState,
        MachineState machineState,
        @Nullable LockoutReason lockoutReason,
        double volts,
        double amps,
        double watts,
        double maxWatts,
        double frequencyHz,
        double loadPercent,
        boolean n1Redundant,
        List<TerminalModuleKind> installedModules
) {

    /** Number of terminal module slots on the switchboard. */
    public static final int SLOT_COUNT = 8;

    /** Static holder for the latest client-side data snapshot. */
    private static volatile SwitchboardClientData holder = new SwitchboardClientData(
            CabinetRole.FEEDER,
            BreakerPosition.OPEN,
            false,
            0,
            UflsPriority.NONE,
            DoorVariant.NONE,
            false,
            PowerVisualState.OFF,
            MachineState.IDLE,
            LockoutReason.NONE,
            Double.NaN,
            Double.NaN,
            Double.NaN,
            Double.NaN,
            Double.NaN,
            Double.NaN,
            true,
            List.of()
    );

    /** Pending actions queue for the network-payload worker to consume and send. */
    private static final List<Runnable> pendingActions = new CopyOnWriteArrayList<>();

    /**
     * Updates the static holder with new data from a sync payload.
     */
    public static void set(SwitchboardClientData data) {
        holder = data;
    }

    /**
     * Returns the current static data holder.
     */
    public static SwitchboardClientData get() {
        return holder;
    }

    /**
     * Returns the list of pending actions to be sent to the server.
     * The network-payload worker should call {@link #consumePendingActions()} after draining.
     */
    public static List<Runnable> pendingActions() {
        return pendingActions;
    }

    /**
     * Consumes and returns all pending actions, clearing the queue.
     */
    public static List<Runnable> consumePendingActions() {
        List<Runnable> actions = new ArrayList<>(pendingActions);
        pendingActions.clear();
        return actions;
    }

    /**
     * Registers a pending action (e.g., button click) to be sent to the server.
     */
    public static void addPendingAction(Runnable action) {
        pendingActions.add(action);
    }

    /**
     * Creates a telemetry snapshot from the current data.
     */
    public TelemetrySnapshot toTelemetrySnapshot() {
        return new TelemetrySnapshot(
                volts,
                amps,
                watts,
                maxWatts,
                frequencyHz,
                loadPercent,
                n1Redundant,
                lockoutReason
        );
    }
}
