package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;

import java.util.Objects;

/**
 * Undirected conducting segment (cable tray lane, standalone conduit, or direct bus tie)
 * connecting two power grid nodes on the same {@link VoltageTier}.
 */
public record GridCableSegment(
        NodePos from,
        NodePos to,
        VoltageTier voltageTier,
        long maxWatts,
        double lossPerBlock,
        int lengthBlocks
) {
    public GridCableSegment {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(voltageTier, "voltageTier");
        if (maxWatts <= 0L) {
            throw new IllegalArgumentException("maxWatts must be > 0");
        }
        if (!Double.isFinite(lossPerBlock) || lossPerBlock < 0.0 || lossPerBlock > 1.0) {
            throw new IllegalArgumentException("lossPerBlock must be in [0.0, 1.0]");
        }
        if (lengthBlocks < 0) {
            throw new IllegalArgumentException("lengthBlocks must be >= 0");
        }
    }

    /** Fraction of input power arriving at the far end of this segment. */
    public double transmissionFactor() {
        if (lengthBlocks == 0 || lossPerBlock <= 0.0) {
            return 1.0;
        }
        return Math.pow(1.0 - lossPerBlock, lengthBlocks);
    }

    public NodePos other(NodePos node) {
        return from.equals(node) ? to : from;
    }
}
