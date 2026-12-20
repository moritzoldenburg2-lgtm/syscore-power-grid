package de.mts.syscore.power.core.protection;

import de.mts.syscore.api.NodePos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * N-1 redundancy analyzer (pure Java).
 *
 * <p>Checks on an undirected edge graph whether a target node has at least two
 * edge-disjoint paths to feeding sources. This is the classic N-1 criterion: after the
 * loss of any single edge, the target must still be reachable from a source.
 * Two edge-disjoint paths exist iff the max-flow from the target to the sources with
 * unit edge capacities is at least 2.
 */
public final class N1RedundancyAnalyzer {

    /**
     * Undirected edge graph over {@link NodePos} nodes.
     */
    public static final class Graph {

        private final Map<NodePos, Set<NodePos>> adjacency = new HashMap<>();

        /** Adds an edge; idempotent. */
        public void addEdge(NodePos a, NodePos b) {
            Objects.requireNonNull(a, "a");
            Objects.requireNonNull(b, "b");
            adjacency.computeIfAbsent(a, k -> new HashSet<>()).add(b);
            adjacency.computeIfAbsent(b, k -> new HashSet<>()).add(a);
        }

        /** Removes an edge (e.g. a broken line). */
        public void removeEdge(NodePos a, NodePos b) {
            Set<NodePos> sa = adjacency.get(a);
            if (sa != null) {
                sa.remove(b);
            }
            Set<NodePos> sb = adjacency.get(b);
            if (sb != null) {
                sb.remove(a);
            }
        }

        public Set<NodePos> neighbors(NodePos node) {
            return adjacency.getOrDefault(node, Collections.emptySet());
        }

        public boolean contains(NodePos node) {
            return adjacency.containsKey(node);
        }
    }

    /** Directed edge key: from in high 32 bits, to in low 32 bits. */
    private record EdgeKey(long from, long to) {
    }

    /**
     * Unit-capacity max-flow (BFS augmentation) counting how many edge-disjoint paths
     * connect {@code target} to any source (capped at 2).
     */
    private static int edgeDisjointPathCount(Graph graph, NodePos target, Set<NodePos> sources) {
        Map<NodePos, Long> ids = new HashMap<>();
        List<NodePos> nodes = new ArrayList<>();
        for (NodePos n : graph.adjacency.keySet()) {
            if (!ids.containsKey(n)) {
                ids.put(n, (long) nodes.size());
                nodes.add(n);
            }
        }
        Map<EdgeKey, Integer> residual = new HashMap<>();
        for (Map.Entry<NodePos, Set<NodePos>> e : graph.adjacency.entrySet()) {
            Long fromId = ids.get(e.getKey());
            if (fromId == null) {
                continue;
            }
            for (NodePos nb : e.getValue()) {
                Long toId = ids.get(nb);
                if (toId == null) {
                    continue;
                }
                residual.put(new EdgeKey(fromId, toId), 1);
                residual.put(new EdgeKey(toId, fromId), 1);
            }
        }
        Long targetId = ids.get(target);
        if (targetId == null) {
            return 0;
        }
        // Adjacency over directed residual edges for fast BFS.
        Map<Long, List<Long>> outEdges = new HashMap<>();
        for (EdgeKey key : residual.keySet()) {
            outEdges.computeIfAbsent(key.from(), k -> new ArrayList<>()).add(key.to());
        }
        int flow = 0;
        while (flow < 2) {
            Map<Long, Long> parent = new HashMap<>();
            Deque<Long> queue = new ArrayDeque<>();
            queue.add(targetId);
            parent.put(targetId, -1L);
            Long reached = null;
            while (!queue.isEmpty() && reached == null) {
                long cur = queue.poll();
                if (cur != targetId && sources.contains(nodes.get(Math.toIntExact(cur)))) {
                    reached = cur;
                    break;
                }
                for (Long next : outEdges.getOrDefault(cur, Collections.emptyList())) {
                    Integer cap = residual.get(new EdgeKey(cur, next));
                    if (cap != null && cap > 0 && !parent.containsKey(next)) {
                        parent.put(next, cur);
                        queue.add(next);
                    }
                }
            }
            if (reached == null) {
                break;
            }
            // Augment along the path (unit capacity).
            long cur = reached;
            while (cur != targetId) {
                long prev = parent.get(cur);
                EdgeKey fwd = new EdgeKey(prev, cur);
                EdgeKey bwd = new EdgeKey(cur, prev);
                residual.computeIfPresent(fwd, (k, v) -> v - 1);
                residual.computeIfPresent(bwd, (k, v) -> v + 1);
                cur = prev;
            }
            flow++;
        }
        return flow;
    }

    /**
     * True when the target node has at least two edge-disjoint paths to feeding sources.
     *
     * @param graph   the grid graph
     * @param target  the node to check
     * @param sources the feeding source nodes
     */
    public boolean isN1Redundant(Graph graph, NodePos target, Set<NodePos> sources) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(sources, "sources");
        if (sources.contains(target)) {
            return true;
        }
        return edgeDisjointPathCount(graph, target, sources) >= 2;
    }
}