package de.mts.syscore.power.api.scada;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;

import java.util.Map;
import java.util.Objects;

/** Immutable telemetry snapshot exposed by every SCADA-capable power grid asset. */
@ApiStatus.Stable
public record ScadaNodeSnapshot(
        NodePos pos,
        ScadaDeviceKind kind,
        int tierLevel,
        VoltageTier voltageTier,
        boolean formed,
        boolean conducting,
        boolean lotoLocked,
        LockoutReason lockoutReason,
        double volts,
        double amps,
        double watts,
        long ratedMaxWatts,
        double frequencyHz,
        double temperatureC,
        double socFraction,
        boolean n1Redundant,
        Map<String, String> attributes
) {
    public ScadaNodeSnapshot {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(voltageTier, "voltageTier");
        lockoutReason = lockoutReason == null ? LockoutReason.NONE : lockoutReason;
        attributes = (attributes == null || attributes.isEmpty()) ? Map.of() : Map.copyOf(attributes);
    }
}
