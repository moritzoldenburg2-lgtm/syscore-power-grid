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
        int lengthBlocks,
        double effectiveLengthBlocks,
        double explicitTransmissionFactor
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
        if (!Double.isFinite(effectiveLengthBlocks) || effectiveLengthBlocks < 0.0) {
            throw new IllegalArgumentException("effectiveLengthBlocks must be >= 0");
        }
        if (!Double.isFinite(explicitTransmissionFactor) || explicitTransmissionFactor < 0.0
                || explicitTransmissionFactor > 1.0) {
            throw new IllegalArgumentException("explicitTransmissionFactor must be in [0.0, 1.0]");
        }
    }

    /** Backward-compatible 6-arg constructor deriving transmission factor from {@code lossPerBlock} and {@code lengthBlocks}. */
    public GridCableSegment(
            NodePos from,
            NodePos to,
            VoltageTier voltageTier,
            long maxWatts,
            double lossPerBlock,
            int lengthBlocks
    ) {
        this(from, to, voltageTier, maxWatts, lossPerBlock, lengthBlocks,
                lengthBlocks, computeTransmissionFactor(lossPerBlock, lengthBlocks));
    }

    /** Builds a series-contracted segment preserving exact compounded transmission efficiency and length. */
    public static GridCableSegment ofCompressed(
            NodePos from,
            NodePos to,
            VoltageTier voltageTier,
            long maxWatts,
            double effectiveLengthBlocks,
            double transmissionFactor
    ) {
        double safeLen = Double.isFinite(effectiveLengthBlocks) ? Math.max(0.0, effectiveLengthBlocks) : 0.0;
        double clampedTf = Double.isFinite(transmissionFactor)
                ? Math.max(0.0, Math.min(1.0, transmissionFactor)) : 0.0;
        int roundedLen = (int) Math.max(0L, Math.round(safeLen));
        double equivLoss;
        if (safeLen <= 0.0 || clampedTf >= 1.0) {
            equivLoss = 0.0;
        } else if (clampedTf <= 0.0) {
            equivLoss = 1.0;
        } else {
            equivLoss = Math.max(0.0, Math.min(1.0, 1.0 - Math.pow(clampedTf, 1.0 / safeLen)));
        }
        return new GridCableSegment(from, to, voltageTier, maxWatts, equivLoss, roundedLen, safeLen, clampedTf);
    }

    private static double computeTransmissionFactor(double lossPerBlock, int lengthBlocks) {
        if (lengthBlocks == 0 || lossPerBlock <= 0.0) {
            return 1.0;
        }
        return Math.pow(1.0 - lossPerBlock, lengthBlocks);
    }

    /** Fraction of input power arriving at the far end of this segment. */
    public double transmissionFactor() {
        return explicitTransmissionFactor;
    }

    public NodePos other(NodePos node) {
        return from.equals(node) ? to : from;
    }
}
