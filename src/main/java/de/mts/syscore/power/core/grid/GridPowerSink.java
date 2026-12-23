package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.converter.FeConverterState;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.storage.EnergyStorageState;
import de.mts.syscore.power.core.storage.StorageSpec;

import java.util.Objects;
import java.util.function.DoubleConsumer;

/**
 * Modular power sink contract for the pure-Java multi-voltage solver.
 */
public interface GridPowerSink {

    String id();

    NodePos node();

    VoltageTier voltageTier();

    /**
     * True for real/firm consumer loads counted toward grid frequency & UFLS demand.
     * Opportunistic energy storage charging returns {@code false}.
     */
    default boolean isFirmLoad() {
        return true;
    }

    /**
     * Highest {@code SourcePriority.rank()} allowed to feed this sink.
     * Charging storages restrict this strictly below storage/UPS discharge ranks
     * so storages never discharge into each other.
     */
    default int maxSourcePriorityRank() {
        return Integer.MAX_VALUE;
    }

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

    /**
     * Called once per solve pass after energization, routing, and N-1 redundancy calculation.
     */
    default void onSupplyResolved(double deliveredInputWatts, double busVolts, boolean n1Redundant) {
    }

    @FunctionalInterface
    interface SupplyResolvedListener {
        void onResolved(double demandedWatts, double deliveredWatts, double busVolts,
                        boolean energized, boolean n1Redundant);
    }

    static GridPowerSink ofConsumer(
            String id,
            NodePos node,
            VoltageTier voltageTier,
            long demandedWatts,
            boolean firmLoad,
            int maxSourcePriorityRank,
            SupplyResolvedListener listener
    ) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(voltageTier, "voltageTier");
        long safeDemand = Math.max(0L, demandedWatts);
        return new GridPowerSink() {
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
                return voltageTier;
            }

            @Override
            public boolean isFirmLoad() {
                return firmLoad;
            }

            @Override
            public int maxSourcePriorityRank() {
                return maxSourcePriorityRank;
            }

            @Override
            public double demandedInputWatts() {
                return safeDemand;
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return Math.min((double) safeDemand, Math.max(0.0, deliveredInputWatts));
            }

            @Override
            public void onSupplyResolved(double deliveredInputWatts, double busVolts, boolean n1Redundant) {
                if (listener != null) {
                    boolean energized = busVolts > 0.0;
                    listener.onResolved(safeDemand, Math.max(0.0, deliveredInputWatts),
                            Math.max(0.0, busVolts), energized, energized && n1Redundant);
                }
            }
        };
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

    static GridPowerSink ofStorage(String id, NodePos node, EnergyStorageState state,
                                   DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(state, "state");
        return ofStorage(id, node, state.gridVoltage(), state, liveVoltsSink);
    }

    static GridPowerSink ofStorage(String id, NodePos node, VoltageTier busVoltageTier,
                                   EnergyStorageState state, DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(busVoltageTier, "busVoltageTier");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return busVoltageTier;
            }

            @Override
            public boolean isFirmLoad() {
                return false;
            }

            @Override
            public int maxSourcePriorityRank() {
                return StorageSpec.MAX_CHARGING_SOURCE_RANK;
            }

            @Override
            public double demandedInputWatts() {
                return state.demandedChargeWatts();
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return state.commitCharge(deliveredInputWatts);
            }

            @Override
            public void onEnergized(double volts) {
                state.setLiveBusVolts(volts);
                voltsSink.accept(volts);
            }
        };
    }

    static GridPowerSink ofCondenser(String id, NodePos node, GeneratorState state,
                                     DoubleConsumer liveVoltsSink) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(node, "node");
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
                return node;
            }

            @Override
            public VoltageTier voltageTier() {
                return state.gridVoltage();
            }

            @Override
            public double demandedInputWatts() {
                return state.condenserDemandedWatts();
            }

            @Override
            public double commitReceiveWatts(double deliveredInputWatts) {
                return state.commitCondenserLoad(deliveredInputWatts);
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
}
