package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.CabinetBayState;

import java.util.Objects;

/**
 * Switchboard node in the multi-voltage grid solver. Non-conducting bays block
 * both energization and power flow through their position.
 */
public record GridSwitchboardNode(
        NodePos pos,
        CabinetBayState bay,
        long maxRatedWatts,
        TelemetrySink telemetrySink
) {
    @FunctionalInterface
    public interface TelemetrySink {
        void accept(double volts, double amps, double watts, boolean n1Redundant);
    }

    public GridSwitchboardNode {
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(bay, "bay");
        Objects.requireNonNull(telemetrySink, "telemetrySink");
        if (maxRatedWatts < 0L) {
            throw new IllegalArgumentException("maxRatedWatts must be >= 0");
        }
    }

    public VoltageTier voltageTier() {
        return bay.tier().defaultVoltage();
    }

    public boolean isConducting() {
        return bay.isConducting();
    }
}
