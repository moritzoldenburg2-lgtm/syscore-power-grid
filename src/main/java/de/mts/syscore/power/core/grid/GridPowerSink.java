package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.FeConverterState;

import java.util.Objects;
import java.util.function.DoubleConsumer;

/**
 * Modular power sink contract for the pure-Java multi-voltage solver.
 */
public interface GridPowerSink {

    String id();

    NodePos node();

    VoltageTier voltageTier();

    double demandedInputWatts();

    default double quantizeInputWatts(double offeredWatts) {
        if (offeredWatts <= 0.0 || !Double.isFinite(offeredWatts)) {
            return 0.0;
        }
        return Math.min(demandedInputWatts(), offeredWatts);
    }

    double commitReceiveWatts(double deliveredInputWatts);

    default void onIdle() {
    }

    default void onEnergized(double volts) {
    }

    static GridPowerSink ofFeConverter(String id, NodePos bushingNode, FeConverterState state,
                                     DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bushingNode, "bushingNode");
        Objects.requireNonNull(state, "state");
        DoubleConsumer voltsSink = liveVoltsSink != null ? liveVoltsSink : v -> {
        };
        return new GridPowerSink() {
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
            public double demandedInputWatts() {
                return state.demandedGridInputWatts();
            }

            @Override
            public double quantizeInputWatts(double offeredWatts) {
                return state.quantizeAcceptedGridWatts(offeredWatts);
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return state.convertGridToFe(deliveredInputWatts).gridWatts();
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
