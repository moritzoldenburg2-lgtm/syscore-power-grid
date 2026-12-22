package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.platform.network.RenewableKind;
import de.mts.syscore.power.platform.network.RenewableSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded LRU client-side snapshot holder for {@link RenewableScreen}. */
public record RenewableClientData(
        BlockPos pos,
        RenewableKind kind,
        int tierLevel,
        int voltageVolts,
        boolean formed,
        boolean enabled,
        boolean stormBrakeEnabled,
        boolean lotoLocked,
        boolean skyAccess,
        boolean rotorClear,
        int hubAltitudeY,
        double effectiveFactor,
        double rotorRpm,
        double nominalRpm,
        double maxSafeRpm,
        double availableWatts,
        double suppliedWatts,
        long nominalWatts,
        double inertia,
        double busVolts,
        double busFrequencyHz,
        LockoutReason lockoutReason,
        PowerVisualState visualState
) {
    public static final int MAX_CACHED_POSITIONS = 64;

    private static final RenewableClientData DEFAULT = new RenewableClientData(
            BlockPos.ZERO, RenewableKind.SOLAR_PANEL, 1, 230,
            true, true, false, false, true, true, 64,
            0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 750L, 0.0, 0.0, 50.0,
            LockoutReason.NONE, PowerVisualState.IDLE);

    private static final Map<BlockPos, RenewableClientData> BY_POS =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<BlockPos, RenewableClientData> eldest) {
                    return size() > MAX_CACHED_POSITIONS;
                }
            };

    private static volatile RenewableClientData current = DEFAULT;

    public static RenewableClientData get() {
        return current;
    }

    public static RenewableClientData get(@Nullable BlockPos pos) {
        if (pos == null) {
            return current;
        }
        synchronized (BY_POS) {
            return BY_POS.getOrDefault(pos, DEFAULT);
        }
    }

    public static @Nullable RenewableClientData getIfPresent(@Nullable BlockPos pos) {
        if (pos == null) {
            return null;
        }
        synchronized (BY_POS) {
            return BY_POS.get(pos);
        }
    }

    public static void set(RenewableClientData data) {
        if (data != null) {
            current = data;
            if (data.pos() != null) {
                synchronized (BY_POS) {
                    BY_POS.put(data.pos().immutable(), data);
                }
            }
        }
    }

    public static void clearCache() {
        synchronized (BY_POS) {
            BY_POS.clear();
        }
        current = DEFAULT;
    }

    public double outputFraction() {
        return nominalWatts > 0L ? Math.min(1.0, Math.max(0.0, availableWatts / nominalWatts)) : 0.0;
    }

    public String voltageLabel() {
        for (VoltageTier vt : VoltageTier.values()) {
            if (vt.nominalVolts() == voltageVolts) {
                return vt.shortLabel();
            }
        }
        return voltageVolts >= 1_000 ? (voltageVolts / 1_000) + " kV" : voltageVolts + " V";
    }

    public static RenewableClientData fromPayload(RenewableSyncPayload p) {
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualStateOrdinal() >= 0 && p.visualStateOrdinal() < visuals.length
                ? visuals[p.visualStateOrdinal()] : PowerVisualState.IDLE;
        LockoutReason reason = LockoutReason.NONE;
        if (p.lockoutReasonPath() != null && !p.lockoutReasonPath().isEmpty()) {
            String raw = p.lockoutReasonPath();
            String fullKey = raw.contains(":") ? raw : PowerGridLockouts.NAMESPACE + ":" + raw;
            try {
                reason = LockoutReason.valueOf(fullKey);
            } catch (RuntimeException ignored) {
                reason = LockoutReason.NONE;
            }
        }
        return new RenewableClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                p.kind() == null ? RenewableKind.SOLAR_PANEL : p.kind(),
                Math.max(1, p.tierLevel()),
                Math.max(0, p.voltageVolts()),
                p.formed(),
                p.enabled(),
                p.stormBrakeEnabled(),
                p.lotoLocked(),
                p.skyAccess(),
                p.rotorClear(),
                p.hubAltitudeY(),
                p.effectiveFactor(),
                p.rotorRpm(),
                p.nominalRpm(),
                p.maxSafeRpm(),
                p.availableWatts(),
                p.suppliedWatts(),
                Math.max(1L, p.nominalWatts()),
                p.inertia(),
                p.busVolts(),
                p.busFrequencyHz(),
                reason,
                visual);
    }
}
