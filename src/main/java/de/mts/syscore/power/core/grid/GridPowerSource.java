package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.FeConverterState;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.storage.EnergyStorageState;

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

    static GridPowerSource ofGenerator(String id, NodePos node, GeneratorState state,
                                       DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return state.gridVoltage();
            }

            @Override
            public SourcePriority priority() {
                return state.sourcePriority();
            }

            @Override
            public boolean supportsDroopSharing() {
                return state.supportsDroopSharing();
            }

            @Override
            public double availableOutputWatts() {
                return state.availableOutputWatts();
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                return state.commitSupplyWatts(requestedOutputWatts);
            }

            @Override
            public void onIdle() {
                state.clearLiveWatts();
            }

            @Override
            public void onEnergized(double volts) {
                voltsSink.accept(volts);
            }
        };
    }

    static GridPowerSource ofStorage(String id, NodePos node, EnergyStorageState state,
                                     DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(state, "state");
        return ofStorage(id, node, state.gridVoltage(), state, liveVoltsSink);
    }

    static GridPowerSource ofStorage(String id, NodePos node, VoltageTier busVoltageTier,
                                     EnergyStorageState state, DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(busVoltageTier, "busVoltageTier");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return busVoltageTier;
            }

            @Override
            public SourcePriority priority() {
                return state.spec().dischargePriority();
            }

            @Override
            public double availableOutputWatts() {
                return state.availableDischargeWatts();
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                return state.commitDischarge(requestedOutputWatts);
            }

            @Override
            public void onEnergized(double volts) {
                state.setLiveBusVolts(volts);
                voltsSink.accept(volts);
            }
        };
    }

    static GridPowerSource ofSolarPanel(String id, NodePos node,
                                        de.mts.syscore.power.core.renewable.SolarPanelState state,
                                        DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return state.voltageTier();
            }

            @Override
            public SourcePriority priority() {
                return state.priority();
            }

            @Override
            public double availableOutputWatts() {
                return state.availableOutputWatts();
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                return state.commitSupplyWatts(requestedOutputWatts);
            }

            @Override
            public void onIdle() {
                state.clearLiveWatts();
            }

            @Override
            public void onEnergized(double volts) {
                state.setLiveBusVolts(volts);
                voltsSink.accept(volts);
            }
        };
    }

    static GridPowerSource ofWindTurbine(String id, NodePos node,
                                         de.mts.syscore.power.core.renewable.WindTurbineState state,
                                         DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return state.voltageTier();
            }

            @Override
            public SourcePriority priority() {
                return state.priority();
            }

            @Override
            public double availableOutputWatts() {
                return state.availableOutputWatts();
            }

            @Override
            public double commitSupplyWatts(double requestedOutputWatts) {
                return state.commitSupplyWatts(requestedOutputWatts);
            }

            @Override
            public void onIdle() {
                state.clearLiveWatts();
            }

            @Override
            public void onEnergized(double volts) {
                state.setLiveBusVolts(volts);
                voltsSink.accept(volts);
            }
        };
    }
}
