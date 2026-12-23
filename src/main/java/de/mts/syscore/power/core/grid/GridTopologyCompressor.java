package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java O(V+E) bus-graph compressor for a single {@link VoltageTier}.
 *
 * <p>Replaces naive O(K^2) endpoint cliques with:
 * <ol>
 *   <li>Dead-end non-terminal leaf pruning (degree &lt;= 1).</li>
 *   <li>Series contraction of degree-2 non-terminal conduit nodes, compounding
 *       bottleneck {@code maxWatts = min(a, b)}, {@code length = lenA + lenB},
 *       and exact {@code transmissionFactor = tfA * tfB}, with a parallel-edge
 *       guard that preserves redundant ring / parallel paths for N-1 analysis.</li>
 *   <li>Bijective projection into compressed {@link GridCableSegment}s.</li>
 * </ol>
 */
public final class GridTopologyCompressor {

    private static final int VIRTUAL_Y_BASE = 200_000_000;
    private static final int VIRTUAL_Y_STRIDE = 10_000_000;
    private static final int VIRTUAL_Y_BIAS = 1_000_000;
    private static final int VIRTUAL_SLOT_COUNT = 8;

    private GridTopologyCompressor() {
    }

    /**
     * Bijectively encodes a cable-tray lane position {@code (x, y, z, slot)} into a virtual
     * {@link NodePos} guaranteed disjoint from real world Y coordinates ({@code [-1_000_000, +8_999_999]}).
     */
    public static NodePos virtualJunctionPos(int x, int y, int z, int slot) {
        if (slot < 0 || slot >= VIRTUAL_SLOT_COUNT) {
            throw new IllegalArgumentException("slot must be in [0, 7]: " + slot);
        }
        int encodedY = VIRTUAL_Y_BASE + slot * VIRTUAL_Y_STRIDE + (y + VIRTUAL_Y_BIAS);
        return new NodePos(x, encodedY, z);
    }

    /** Returns true if {@code pos} was produced by {@link #virtualJunctionPos(int, int, int, int)}. */
    public static boolean isVirtualJunction(NodePos pos) {
        if (pos == null) {
            return false;
        }
        int y = pos.y();
        return y >= VIRTUAL_Y_BASE && y < VIRTUAL_Y_BASE + VIRTUAL_SLOT_COUNT * VIRTUAL_Y_STRIDE;
    }

    public static Builder builder(VoltageTier tier) {
        return new Builder(tier);
    }

    private static final class MutableEdge {
        final NodePos a;
        final NodePos b;
        long maxWatts;
        double effectiveLength;
        double transmissionFactor;
        boolean removed;

        MutableEdge(NodePos a, NodePos b, long maxWatts, double effectiveLength, double transmissionFactor) {
            this.a = a;
            this.b = b;
            this.maxWatts = maxWatts;
            this.effectiveLength = effectiveLength;
            this.transmissionFactor = transmissionFactor;
        }

        NodePos other(NodePos node) {
            return a.equals(node) ? b : a;
        }
    }

    public static final class Builder {

        private final VoltageTier tier;
        private final Set<NodePos> terminals = new LinkedHashSet<>();
        private final List<GridCableSegment> directTerminalEdges = new ArrayList<>();
        private final Set<String> directTerminalPairs = new HashSet<>();
        private final List<MutableEdge> rawEdges = new ArrayList<>();
        private final Set<String> seenRawKeys = new HashSet<>();

        private Builder(VoltageTier tier) {
            this.tier = Objects.requireNonNull(tier, "tier");
        }

        public Builder addTerminal(NodePos pos) {
            Objects.requireNonNull(pos, "pos");
            terminals.add(pos);
            return this;
        }

        public Builder addDirectTerminalEdge(
                NodePos a, NodePos b, long maxWatts, double lossPerBlock, int lengthBlocks) {
            Objects.requireNonNull(a, "a");
            Objects.requireNonNull(b, "b");
            if (a.equals(b)) {
                return this;
            }
            terminals.add(a);
            terminals.add(b);
            directTerminalPairs.add(pairKey(a, b));
            directTerminalEdges.add(new GridCableSegment(a, b, tier, maxWatts, lossPerBlock, lengthBlocks));
            return this;
        }

        public Builder addDockingEdge(NodePos terminal, NodePos conduitNode, long maxWatts, double lossPerBlock) {
            return addDockingEdge(terminal, conduitNode, maxWatts, lossPerBlock, 0.5);
        }

        public Builder addDockingEdge(
                NodePos terminal, NodePos conduitNode, long maxWatts, double lossPerBlock, double effectiveLength) {
            Objects.requireNonNull(terminal, "terminal");
            Objects.requireNonNull(conduitNode, "conduitNode");
            terminals.add(terminal);
            return addUndirectedEdge(terminal, conduitNode, maxWatts, lossPerBlock, effectiveLength);
        }

        public Builder addConduitEdge(NodePos a, NodePos b, long maxWatts, double lossPerBlock) {
            return addConduitEdge(a, b, maxWatts, lossPerBlock, 1.0);
        }

        public Builder addConduitEdge(
                NodePos a, NodePos b, long maxWatts, double lossPerBlock, double effectiveLength) {
            return addUndirectedEdge(a, b, maxWatts, lossPerBlock, effectiveLength);
        }

        /**
         * Adds a 1.0-block conduit edge splicing two adjacent lane specs (0.5 in A + 0.5 in B),
         * preserving exact bottleneck {@code min(maxWattsA, maxWattsB)} and compounded efficiency
         * {@code sqrt(1 - lossA) * sqrt(1 - lossB)}.
         */
        public Builder addSpliceConduitEdge(
                NodePos a, NodePos b,
                long maxWattsA, double lossPerBlockA,
                long maxWattsB, double lossPerBlockB) {
            Objects.requireNonNull(a, "a");
            Objects.requireNonNull(b, "b");
            if (a.equals(b)) {
                return this;
            }
            long bottleneck = Math.min(maxWattsA, maxWattsB);
            if (bottleneck <= 0L) {
                throw new IllegalArgumentException("maxWatts must be > 0");
            }
            double tfA = Math.sqrt(1.0 - clamp01(lossPerBlockA));
            double tfB = Math.sqrt(1.0 - clamp01(lossPerBlockB));
            String key = pairKey(a, b);
            if (seenRawKeys.add(key)) {
                rawEdges.add(new MutableEdge(a, b, bottleneck, 1.0, tfA * tfB));
            }
            return this;
        }

        private Builder addUndirectedEdge(
                NodePos a, NodePos b, long maxWatts, double lossPerBlock, double effectiveLength) {
            Objects.requireNonNull(a, "a");
            Objects.requireNonNull(b, "b");
            if (a.equals(b)) {
                return this;
            }
            if (maxWatts <= 0L) {
                throw new IllegalArgumentException("maxWatts must be > 0");
            }
            double safeLen = Math.max(0.0, effectiveLength);
            double tf = (safeLen == 0.0 || lossPerBlock <= 0.0)
                    ? 1.0
                    : Math.pow(1.0 - clamp01(lossPerBlock), safeLen);
            String key = pairKey(a, b);
            if (seenRawKeys.add(key)) {
                rawEdges.add(new MutableEdge(a, b, maxWatts, safeLen, tf));
            }
            return this;
        }

        private static double clamp01(double value) {
            if (!Double.isFinite(value)) {
                return 0.0;
            }
            return Math.max(0.0, Math.min(1.0, value));
        }

        /**
         * Compresses all added conduit &amp; docking edges in O(V+E) time while preserving
         * exact bottleneck limits, compounded series transmission factors, and N-1 parallel routes.
         */
        public List<GridCableSegment> compress() {
            Map<NodePos, List<MutableEdge>> adj = new LinkedHashMap<>();
            List<MutableEdge> activeEdges = new ArrayList<>(rawEdges.size());
            for (MutableEdge e : rawEdges) {
                adj.computeIfAbsent(e.a, k -> new ArrayList<>(2)).add(e);
                adj.computeIfAbsent(e.b, k -> new ArrayList<>(2)).add(e);
                activeEdges.add(e);
            }

            // Phase 1: Prune non-terminal dead-end leaves (degree <= 1).
            ArrayDeque<NodePos> leafQueue = new ArrayDeque<>();
            Set<NodePos> queuedLeaves = new HashSet<>();
            for (Map.Entry<NodePos, List<MutableEdge>> entry : adj.entrySet()) {
                NodePos node = entry.getKey();
                if (!terminals.contains(node) && entry.getValue().size() <= 1) {
                    leafQueue.add(node);
                    queuedLeaves.add(node);
                }
            }
            while (!leafQueue.isEmpty()) {
                NodePos v = leafQueue.poll();
                queuedLeaves.remove(v);
                if (terminals.contains(v)) {
                    continue;
                }
                List<MutableEdge> incident = adj.get(v);
                if (incident == null || incident.isEmpty()) {
                    adj.remove(v);
                    continue;
                }
                if (incident.size() > 1) {
                    continue;
                }
                MutableEdge e = incident.remove(0);
                e.removed = true;
                NodePos u = e.other(v);
                List<MutableEdge> uList = adj.get(u);
                if (uList != null) {
                    uList.remove(e);
                    if (!terminals.contains(u) && uList.size() <= 1 && queuedLeaves.add(u)) {
                        leafQueue.add(u);
                    }
                }
                adj.remove(v);
            }

            // Phase 2: Contract degree-2 non-terminal nodes with parallel-edge guard.
            ArrayDeque<NodePos> deg2Queue = new ArrayDeque<>();
            for (Map.Entry<NodePos, List<MutableEdge>> entry : adj.entrySet()) {
                NodePos node = entry.getKey();
                if (!terminals.contains(node) && entry.getValue().size() == 2) {
                    deg2Queue.add(node);
                }
            }
            while (!deg2Queue.isEmpty()) {
                NodePos v = deg2Queue.poll();
                if (terminals.contains(v)) {
                    continue;
                }
                List<MutableEdge> incident = adj.get(v);
                if (incident == null || incident.size() != 2) {
                    continue;
                }
                MutableEdge e1 = incident.get(0);
                MutableEdge e2 = incident.get(1);
                if (e1.removed || e2.removed) {
                    continue;
                }
                NodePos u = e1.other(v);
                NodePos w = e2.other(v);
                if (u.equals(w)) {
                    continue;
                }
                // Parallel-edge guard: never collapse u-v-w when u-w already exists directly
                // (either as a conduit edge or as a direct terminal bus-tie edge).
                if (hasDirectEdge(adj, directTerminalPairs, u, w)) {
                    continue;
                }

                e1.removed = true;
                e2.removed = true;
                List<MutableEdge> uList = adj.get(u);
                List<MutableEdge> wList = adj.get(w);
                if (uList != null) {
                    uList.remove(e1);
                }
                if (wList != null) {
                    wList.remove(e2);
                }
                adj.remove(v);

                MutableEdge merged = new MutableEdge(
                        u,
                        w,
                        Math.min(e1.maxWatts, e2.maxWatts),
                        e1.effectiveLength + e2.effectiveLength,
                        e1.transmissionFactor * e2.transmissionFactor);
                adj.computeIfAbsent(u, k -> new ArrayList<>(2)).add(merged);
                adj.computeIfAbsent(w, k -> new ArrayList<>(2)).add(merged);
                activeEdges.add(merged);
            }

            // Phase 3: Bijective projection to compressed GridCableSegments.
            List<GridCableSegment> out = new ArrayList<>(directTerminalEdges.size() + activeEdges.size());
            out.addAll(directTerminalEdges);
            for (MutableEdge e : activeEdges) {
                if (e.removed) {
                    continue;
                }
                out.add(GridCableSegment.ofCompressed(
                        e.a, e.b, tier, e.maxWatts, e.effectiveLength, e.transmissionFactor));
            }
            return List.copyOf(out);
        }

        private static boolean hasDirectEdge(
                Map<NodePos, List<MutableEdge>> adj, Set<String> directTerminalPairs, NodePos u, NodePos w) {
            if (directTerminalPairs.contains(pairKey(u, w))) {
                return true;
            }
            List<MutableEdge> uList = adj.get(u);
            if (uList == null) {
                return false;
            }
            for (MutableEdge e : uList) {
                if (!e.removed && e.other(u).equals(w)) {
                    return true;
                }
            }
            return false;
        }

        private static String pairKey(NodePos a, NodePos b) {
            NodePos lo = compare(a, b) <= 0 ? a : b;
            NodePos hi = lo == a ? b : a;
            return lo.x() + "," + lo.y() + "," + lo.z() + "|"
                    + hi.x() + "," + hi.y() + "," + hi.z();
        }

        private static int compare(NodePos a, NodePos b) {
            int c = Integer.compare(a.x(), b.x());
            if (c != 0) {
                return c;
            }
            c = Integer.compare(a.y(), b.y());
            if (c != 0) {
                return c;
            }
            return Integer.compare(a.z(), b.z());
        }
    }
}
