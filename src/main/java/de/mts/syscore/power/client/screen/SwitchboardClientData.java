package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.key.Key;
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
        List<TerminalModuleKind> installedModules,
        int tierLevel,
        List<Key> installedModuleKeys
) {

    /** Number of terminal module slots on the switchboard. */
    public static final int SLOT_COUNT = 4;

    /** Maximum number of distinct machine snapshots retained client-side. */
    public static final int MAX_CACHED_POSITIONS = 64;

    /** Backward-compatible 19-arg constructor projecting module keys from {@code installedModules}. */
    public SwitchboardClientData(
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
            List<TerminalModuleKind> installedModules,
            int tierLevel
    ) {
        this(role, breakerPosition, lotoLocked, wattTripLimit, uflsPriority, doorVariant, doorOpen,
                visualState, machineState, lockoutReason, volts, amps, watts, maxWatts, frequencyHz,
                loadPercent, n1Redundant,
                installedModules == null ? List.of() : List.copyOf(installedModules),
                tierLevel,
                projectKeys(installedModules));
    }

    private static List<Key> projectKeys(@Nullable List<TerminalModuleKind> modules) {
        if (modules == null || modules.isEmpty()) {
            return List.of();
        }
        List<Key> keys = new ArrayList<>(modules.size());
        for (TerminalModuleKind kind : modules) {
            if (kind != null) {
                keys.add(kind.moduleKey());
            }
        }
        return List.copyOf(keys);
    }

    /** Returns the open-registry keys of all installed clamps (built-in and external add-ons). */
    public List<Key> effectiveModuleKeys() {
        if (installedModuleKeys != null && !installedModuleKeys.isEmpty()) {
            return installedModuleKeys;
        }
        return projectKeys(installedModules);
    }

    private static final SwitchboardClientData DEFAULT = new SwitchboardClientData(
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
            List.of(),
            1,
            List.of()
    );

    private static final java.util.Map<net.minecraft.core.BlockPos, SwitchboardClientData> BY_POS =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<net.minecraft.core.BlockPos, SwitchboardClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    /** Static holder for the latest client-side data snapshot. */
    private static volatile SwitchboardClientData holder = DEFAULT;

    /** Pending actions queue for the network layer to send to the server. */
    private static final List<SwitchboardAction> pendingActions = new CopyOnWriteArrayList<>();

    /** Position of the cabinet the last sync payload was sent from (client-side). */
    private static volatile net.minecraft.core.BlockPos targetPos = net.minecraft.core.BlockPos.ZERO;

    /**
     * Sets the target cabinet position received from the latest sync payload.
     */
    public static void setTargetPos(net.minecraft.core.BlockPos pos) {
        targetPos = pos == null ? net.minecraft.core.BlockPos.ZERO : pos.immutable();
    }

    /**
     * Returns the target cabinet position of the last sync payload.
     */
    public static net.minecraft.core.BlockPos targetPos() {
        return targetPos;
    }

    /**
     * Updates the per-position cache and latest holder with a new snapshot.
     */
    public static void set(@Nullable net.minecraft.core.BlockPos pos, SwitchboardClientData data) {
        if (data == null) {
            return;
        }
        holder = data;
        if (pos != null) {
            net.minecraft.core.BlockPos imm = pos.immutable();
            targetPos = imm;
            synchronized (BY_POS) {
                BY_POS.put(imm, data);
            }
        }
    }

    /**
     * Updates the static holder with new data from a sync payload.
     */
    public static void set(SwitchboardClientData data) {
        if (data == null) {
            return;
        }
        holder = data;
        net.minecraft.core.BlockPos pos = targetPos;
        if (pos != null && !pos.equals(net.minecraft.core.BlockPos.ZERO)) {
            synchronized (BY_POS) {
                BY_POS.put(pos.immutable(), data);
            }
        }
    }

    /**
     * Returns the current static data holder.
     */
    public static SwitchboardClientData get() {
        return holder;
    }

    /**
     * Returns the isolated snapshot for {@code pos}, or {@link #DEFAULT} if unknown
     * (never leaks snapshots from other switchboards).
     */
    public static SwitchboardClientData get(@Nullable net.minecraft.core.BlockPos pos) {
        if (pos == null) {
            return holder;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    /** Clears all cached snapshots (disconnect / world change / test reset). */
    public static void clearCache() {
        synchronized (BY_POS) {
            BY_POS.clear();
        }
        targetPos = net.minecraft.core.BlockPos.ZERO;
        holder = DEFAULT;
    }

    /**
     * Returns the list of pending actions to be sent to the server.
     * Consumers should call {@link #consumePendingActions()} after draining.
     */
    public static List<SwitchboardAction> pendingActions() {
        return List.copyOf(pendingActions);
    }

    /**
     * Consumes and returns all pending actions, clearing the queue.
     */
    public static List<SwitchboardAction> consumePendingActions() {
        List<SwitchboardAction> actions = new ArrayList<>(pendingActions);
        pendingActions.clear();
        return actions;
    }

    /**
     * Registers a pending action (e.g., button click) to be sent to the server.
     */
    public static void addPendingAction(SwitchboardAction action) {
        pendingActions.add(action);
    }

    /**
    /**
     * Rebuilds a {@link SwitchboardClientData} from the typed sync payload
     * ({@code SwitchboardSyncPayload} record). Ordinals are clamped to the
     * enum bounds; the lockout reason is resolved from its stable wire key.
     */
    public static SwitchboardClientData fromSyncPayload(
            de.mts.syscore.power.platform.network.SwitchboardSyncPayload payload,
            List<TerminalModuleKind> modules) {
        List<TerminalModuleKind> safeMods = modules == null ? List.of() : List.copyOf(modules);
        return fromSyncPayloadWithKeys(payload, safeMods, projectKeys(safeMods));
    }

    public static SwitchboardClientData fromSyncPayloadWithKeys(
            de.mts.syscore.power.platform.network.SwitchboardSyncPayload payload,
            List<TerminalModuleKind> modules,
            List<Key> moduleKeys) {
        return new SwitchboardClientData(
                CabinetRole.values()[clampOrdinal(payload.roleOrdinal(), CabinetRole.values().length)],
                BreakerPosition.values()[clampOrdinal(payload.breakerOrdinal(), BreakerPosition.values().length)],
                payload.lotoLocked(),
                payload.wattTripLimit(),
                UflsPriority.values()[clampOrdinal(payload.uflsOrdinal(), UflsPriority.values().length)],
                DoorVariant.values()[clampOrdinal(payload.doorOrdinal(), DoorVariant.values().length)],
                payload.doorOpen(),
                PowerVisualState.values()[clampOrdinal(payload.visualOrdinal(), PowerVisualState.values().length)],
                MachineState.IDLE,
                payload.lockoutReason(),
                payload.volts(),
                payload.amps(),
                payload.watts(),
                payload.maxWatts(),
                payload.frequencyHz(),
                payload.loadPercent(),
                payload.n1Redundant(),
                modules == null ? List.of() : List.copyOf(modules),
                payload.tierLevel(),
                moduleKeys == null ? List.of() : List.copyOf(moduleKeys)
        );
    }

    private static int clampOrdinal(int ordinal, int length) {
        return ordinal >= 0 && ordinal < length ? ordinal : 0;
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
                lockoutReason == null ? LockoutReason.NONE : lockoutReason
        );
    }
}