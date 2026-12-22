package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.power.core.transformer.TransformerState;

import java.util.Objects;

/**
 * Bidirectional transformer link coupling two different {@link de.mts.syscore.api.power.VoltageTier}
 * nodes inside the pure-Java multi-voltage grid solver.
 */
public record GridTransformerLink(
        long id,
        NodePos primaryNode,
        NodePos secondaryNode,
        TransformerState state,
        EnergizationListener energizationListener
) {
    @FunctionalInterface
    public interface EnergizationListener {
        EnergizationListener NOOP = (primaryVolts, secondaryVolts) -> {
        };

        void onEnergized(double primaryVolts, double secondaryVolts);
    }

    public GridTransformerLink(long id, NodePos primaryNode, NodePos secondaryNode, TransformerState state) {
        this(id, primaryNode, secondaryNode, state, EnergizationListener.NOOP);
    }

    public GridTransformerLink {
        Objects.requireNonNull(primaryNode, "primaryNode");
        Objects.requireNonNull(secondaryNode, "secondaryNode");
        Objects.requireNonNull(state, "state");
        if (energizationListener == null) {
            energizationListener = EnergizationListener.NOOP;
        }
    }
}
