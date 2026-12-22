package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.FeConverterState;

import java.util.Objects;
import java.util.function.DoubleConsumer;

/**
 * Modular power source contract for the pure-Java multi-voltage solver.
 * Designed so Phase-4 generators, BESS, UPS, and SMES can plug directly in
 * via {@link SourcePriority} and {@link #supportsDroopSharing()}.
 */
public interface GridPowerSource {

    String id();

    NodePos node();

    VoltageTier voltageTier();

    SourcePriority priority();

    default boolean supportsDroopSharing() {
        return false;
    }

    double availableOutputWatts();

    double commitSupplyWatts(double requestedOutputWatts);

    default void onIdle() {
    }

    default void onEnergized(double volts) {
    }

    static GridPowerSource ofFeConverter(String id, NodePos bushingNode, FeConverterState state,
                                         DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bushingNode, "bushingNode");
        Objects.requireNonNull(state, "state");
        DoubleConsumer voltsSink = liveVoltsSink != null ? liveVoltsSink : v -> {
        };
        return new GridPowerSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public NodePos node() {
                return bushingNode;
            }

            @Override
            public VoltageTier voltageTier() {
                return state.gridVoltage() != null ? state.gridVoltage() : state.tier().defaultVoltage();
            }

            @Override
            public SourcePriority priority() {
                return SourcePriority.FE_INFEED;
            }

            @Override
            public double availableOutputWatts() {
                return state.availableGridOutputWatts();
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                return state.convertFeToGrid(requestedOutputWatts).gridWatts();
            }

            @Override
            public void onIdle() {
                state.clearLiveMetrics();
            }

            @Override
            public void onEnergized(double volts) {
                voltsSink.accept(volts);
            }
        };
    }
}
