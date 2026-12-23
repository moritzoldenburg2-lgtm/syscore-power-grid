package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.protection.N1RedundancyAnalyzer;
import de.mts.syscore.power.core.transformer.TransformerState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Deterministic, pure-Java multi-voltage power-flow solver.
 *
 * <p>Propagates energization from active {@link GridPowerSource} nodes across
 * same-voltage {@link GridCableSegment}s, conducting {@link GridSwitchboardNode}s,
 * and bidirectional {@link GridTransformerLink}s. Routes sink demands in
 * {@code SourcePriority} order (with proportional droop sharing inside matching
 * droop-capable priority groups), accounting for cable and transformer losses,
 * locking each transformer's transfer direction per solve tick, and computing
 * per-tier N-1 redundancy via {@link N1RedundancyAnalyzer}.
 */
public final class MultiVoltageGridSolver {

    private static final double EPS = 1e-6;

    /** Summary metrics of one deterministic solve pass. */
    public record SolveSummary(
            double totalSuppliedWatts,
            double totalDeliveredWatts,
            int activeTransformers,
            int energizedSwitchboards,
            double energizedFirmDemandWatts,
            int saturatedCableSegments,
            double peakCableUtilization
    ) {
        public static final SolveSummary EMPTY = new SolveSummary(0.0, 0.0, 0, 0, 0.0, 0, 0.0);

        public SolveSummary(double totalSuppliedWatts, double totalDeliveredWatts,
                            int activeTransformers, int energizedSwitchboards) {
            this(totalSuppliedWatts, totalDeliveredWatts, activeTransformers, energizedSwitchboards, 0.0, 0, 0.0);
        }

        public SolveSummary(double totalSuppliedWatts, double totalDeliveredWatts,
                            int activeTransformers, int energizedSwitchboards, double energizedFirmDemandWatts) {
            this(totalSuppliedWatts, totalDeliveredWatts, activeTransformers, energizedSwitchboards,
                    energizedFirmDemandWatts, 0, 0.0);
        }
    }

    private record NodeKey(NodePos pos, VoltageTier voltage) {
    }

    private record EdgeStep(
            NodeKey from,
            NodeKey to,
            boolean isTransformer,
            int index,
            boolean primaryToSecondary,
            double efficiency
    ) {
    }

    private record CandidatePath(
            int sourceIndex,
            double efficiency,
            List<EdgeStep> steps
    ) {
    }

    private record PrevLink(NodeKey prevNode, EdgeStep step) {
    }

    private record QueueEntry(NodeKey node, double cost) {
    }

    private final N1RedundancyAnalyzer n1Analyzer = new N1RedundancyAnalyzer();

    public SolveSummary solve(GridNetworkSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");

        List<GridCableSegment> cables = snapshot.cables();
        List<GridSwitchboardNode> switchboards = snapshot.switchboards();
        List<GridTransformerLink> transformers = snapshot.transformers();
        List<GridPowerSource> sources = snapshot.sources();
        List<GridPowerSink> sinks = snapshot.sinks();

        // Index switchboards by position and identify blocked (non-conducting) positions.
        Map<NodePos, List<Integer>> switchboardsByPos = new HashMap<>();
        Set<NodePos> blockedPositions = new HashSet<>();
        for (int i = 0; i < switchboards.size(); i++) {
            GridSwitchboardNode sb = switchboards.get(i);
            switchboardsByPos.computeIfAbsent(sb.pos(), k -> new ArrayList<>(1)).add(i);
            if (!sb.isConducting()) {
                blockedPositions.add(sb.pos());
            }
        }

        // Build adjacency lists keyed by (NodePos, VoltageTier).
        Map<NodeKey, List<EdgeStep>> adjacency = new HashMap<>();
        for (int c = 0; c < cables.size(); c++) {
            GridCableSegment seg = cables.get(c);
            if (blockedPositions.contains(seg.from()) || blockedPositions.contains(seg.to())) {
                continue;
            }
            if (seg.from().equals(seg.to())) {
                continue;
            }
            double eff = seg.transmissionFactor();
            if (eff <= 0.0) {
                continue;
            }
            NodeKey a = new NodeKey(seg.from(), seg.voltageTier());
            NodeKey b = new NodeKey(seg.to(), seg.voltageTier());
            adjacency.computeIfAbsent(a, k -> new ArrayList<>()).add(new EdgeStep(a, b, false, c, true, eff));
            adjacency.computeIfAbsent(b, k -> new ArrayList<>()).add(new EdgeStep(b, a, false, c, false, eff));
        }

        for (int t = 0; t < transformers.size(); t++) {
            GridTransformerLink tr = transformers.get(t);
            TransformerState st = tr.state();
            if (!st.canOperate()) {
                continue;
            }
            if (blockedPositions.contains(tr.primaryNode()) || blockedPositions.contains(tr.secondaryNode())) {
                continue;
            }
            NodeKey pKey = new NodeKey(tr.primaryNode(), st.primaryVoltage());
            NodeKey sKey = new NodeKey(tr.secondaryNode(), st.secondaryVoltage());
            double eff = st.spec().efficiency();
            if (st.canTransfer(true)) {
                adjacency.computeIfAbsent(pKey, k -> new ArrayList<>())
                        .add(new EdgeStep(pKey, sKey, true, t, true, eff));
            }
            if (st.canTransfer(false)) {
                adjacency.computeIfAbsent(sKey, k -> new ArrayList<>())
                        .add(new EdgeStep(sKey, pKey, true, t, false, eff));
            }
        }

        // Remaining capacities & accumulators.
        double[] remSource = new double[sources.size()];
        double[] accSourceOut = new double[sources.size()];
        for (int s = 0; s < sources.size(); s++) {
            GridPowerSource src = sources.get(s);
            if (!blockedPositions.contains(src.node())) {
                double avail = src.availableOutputWatts();
                if (Double.isFinite(avail) && avail > 0.0) {
                    remSource[s] = avail;
                }
            }
        }

        double[] remCable = new double[cables.size()];
        for (int c = 0; c < cables.size(); c++) {
            remCable[c] = cables.get(c).maxWatts();
        }

        double[] remTrOut = new double[transformers.size()];
        double[] accTrOut = new double[transformers.size()];
        Boolean[] accTrDir = new Boolean[transformers.size()];
        for (int t = 0; t < transformers.size(); t++) {
            remTrOut[t] = transformers.get(t).state().tier().nominalWatts();
        }

        double[] accSinkIn = new double[sinks.size()];
        double[] accSwitchboardWatts = new double[switchboards.size()];

        // 1. Energization BFS from all active sources.
        Map<NodeKey, Double> energizedVolts = new HashMap<>();
        ArrayDeque<NodeKey> bfs = new ArrayDeque<>();
        for (int s = 0; s < sources.size(); s++) {
            if (remSource[s] <= EPS) {
                continue;
            }
            GridPowerSource src = sources.get(s);
            NodeKey start = new NodeKey(src.node(), src.voltageTier());
            if (!energizedVolts.containsKey(start)) {
                energizedVolts.put(start, (double) src.voltageTier().nominalVolts());
                bfs.add(start);
            }
        }
        while (!bfs.isEmpty()) {
            NodeKey cur = bfs.poll();
            double curVolts = energizedVolts.get(cur);
            for (EdgeStep step : adjacency.getOrDefault(cur, Collections.emptyList())) {
                if (energizedVolts.containsKey(step.to())) {
                    continue;
                }
                double nextVolts;
                if (step.isTransformer()) {
                    TransformerState trState = transformers.get(step.index()).state();
                    VoltageTier outTier = step.primaryToSecondary()
                            ? trState.secondaryVoltage()
                            : trState.primaryVoltage();
                    nextVolts = trState.tap().adjustedVolts(outTier.nominalVolts());
                } else {
                    nextVolts = curVolts;
                }
                energizedVolts.put(step.to(), nextVolts);
                bfs.add(step.to());
            }
        }

        // Compute total reachable firm consumer demand for frequency dynamics & UFLS feedback.
        double energizedFirmDemand = 0.0;
        for (int k = 0; k < sinks.size(); k++) {
            GridPowerSink sink = sinks.get(k);
            if (!sink.isFirmLoad() || blockedPositions.contains(sink.node())) {
                continue;
            }
            NodeKey sinkKey = new NodeKey(sink.node(), sink.voltageTier());
            if (!energizedVolts.containsKey(sinkKey)) {
                continue;
            }
            double demand = sink.demandedInputWatts();
            if (Double.isFinite(demand) && demand > 0.0) {
                energizedFirmDemand += demand;
            }
        }

        // 2. Deterministic demand routing (sink order sorted by node & id).
        List<Integer> sinkOrder = new ArrayList<>(sinks.size());
        for (int k = 0; k < sinks.size(); k++) {
            sinkOrder.add(k);
        }
        sinkOrder.sort(Comparator
                .comparingInt((Integer k) -> sinks.get(k).maxSourcePriorityRank()).reversed()
                .thenComparingInt(k -> sinks.get(k).node().x())
                .thenComparingInt(k -> sinks.get(k).node().y())
                .thenComparingInt(k -> sinks.get(k).node().z())
                .thenComparing(k -> sinks.get(k).id()));

        for (int k : sinkOrder) {
            GridPowerSink sink = sinks.get(k);
            if (blockedPositions.contains(sink.node())) {
                continue;
            }
            NodeKey sinkKey = new NodeKey(sink.node(), sink.voltageTier());
            if (!energizedVolts.containsKey(sinkKey)) {
                continue;
            }
            double remDemand = sink.demandedInputWatts();
            if (!Double.isFinite(remDemand) || remDemand <= EPS) {
                continue;
            }

            // Iteratively allocate until demand is met or no reachable capacity remains.
            int guard = 0;
            int maxIterations = Math.max(4, sources.size() * 4);
            while (remDemand > EPS && guard++ < maxIterations) {
                List<CandidatePath> candidates = findCandidatePaths(
                        sinkKey, sink.maxSourcePriorityRank(), sources, remSource,
                        adjacency, remCable, transformers, remTrOut, accTrDir);
                if (candidates.isEmpty()) {
                    break;
                }
                candidates.sort(Comparator
                        .comparingInt((CandidatePath p) -> sources.get(p.sourceIndex()).priority().rank())
                        .thenComparing(Comparator.comparingDouble(CandidatePath::efficiency).reversed())
                        .thenComparingInt(CandidatePath::sourceIndex));

                int topRank = sources.get(candidates.get(0).sourceIndex()).priority().rank();
                List<CandidatePath> topGroup = new ArrayList<>();
                boolean allDroop = true;
                for (CandidatePath cp : candidates) {
                    GridPowerSource src = sources.get(cp.sourceIndex());
                    if (src.priority().rank() != topRank) {
                        break;
                    }
                    topGroup.add(cp);
                    if (!src.supportsDroopSharing()) {
                        allDroop = false;
                    }
                }

                double deliveredThisRound = 0.0;
                if (allDroop && topGroup.size() > 1) {
                    double totalAvailAtSink = 0.0;
                    double[] maxAtSink = new double[topGroup.size()];
                    for (int i = 0; i < topGroup.size(); i++) {
                        maxAtSink[i] = computeDeliverable(topGroup.get(i), remSource, remCable, remTrOut);
                        totalAvailAtSink += maxAtSink[i];
                    }
                    if (totalAvailAtSink <= EPS) {
                        break;
                    }
                    double roundTarget = remDemand;
                    for (int i = 0; i < topGroup.size() && remDemand > EPS; i++) {
                        double share = (i == topGroup.size() - 1)
                                ? remDemand
                                : roundTarget * (maxAtSink[i] / totalAvailAtSink);
                        double offer = Math.min(remDemand, Math.min(share, maxAtSink[i]));
                        double accepted = commitPath(
                                topGroup.get(i), sink, offer,
                                remSource, accSourceOut, remCable, transformers, remTrOut, accTrOut, accTrDir,
                                switchboardsByPos, accSwitchboardWatts);
                        if (accepted > EPS) {
                            accSinkIn[k] += accepted;
                            remDemand = Math.max(0.0, remDemand - accepted);
                            deliveredThisRound += accepted;
                        }
                    }
                } else {
                    for (CandidatePath cp : candidates) {
                        if (remDemand <= EPS) {
                            break;
                        }
                        double maxAtSink = computeDeliverable(cp, remSource, remCable, remTrOut);
                        double offer = Math.min(remDemand, maxAtSink);
                        double accepted = commitPath(
                                cp, sink, offer,
                                remSource, accSourceOut, remCable, transformers, remTrOut, accTrOut, accTrDir,
                                switchboardsByPos, accSwitchboardWatts);
                        if (accepted > EPS) {
                            accSinkIn[k] += accepted;
                            remDemand = Math.max(0.0, remDemand - accepted);
                            deliveredThisRound += accepted;
                        }
                    }
                }
                if (deliveredThisRound <= EPS) {
                    break;
                }
            }
        }

        // 3. Per-tier N-1 redundancy graphs (computed before sink commits so sinks receive N-1 state).
        Map<VoltageTier, N1RedundancyAnalyzer.Graph> tierGraphs = new EnumMap<>(VoltageTier.class);
        Map<VoltageTier, Set<NodePos>> tierFeeders = new EnumMap<>(VoltageTier.class);
        for (GridCableSegment seg : cables) {
            if (blockedPositions.contains(seg.from()) || blockedPositions.contains(seg.to())) {
                continue;
            }
            tierGraphs.computeIfAbsent(seg.voltageTier(), v -> new N1RedundancyAnalyzer.Graph())
                    .addEdge(seg.from(), seg.to());
        }
        for (int s = 0; s < sources.size(); s++) {
            GridPowerSource src = sources.get(s);
            if (blockedPositions.contains(src.node())) {
                continue;
            }
            if (src.availableOutputWatts() > EPS || accSourceOut[s] > EPS) {
                tierFeeders.computeIfAbsent(src.voltageTier(), v -> new HashSet<>()).add(src.node());
            }
        }
        for (int t = 0; t < transformers.size(); t++) {
            GridTransformerLink tr = transformers.get(t);
            TransformerState st = tr.state();
            if (!st.canOperate()) {
                continue;
            }
            if (accTrOut[t] > EPS && accTrDir[t] != null) {
                if (accTrDir[t]) {
                    tierFeeders.computeIfAbsent(st.secondaryVoltage(), v -> new HashSet<>()).add(tr.secondaryNode());
                } else {
                    tierFeeders.computeIfAbsent(st.primaryVoltage(), v -> new HashSet<>()).add(tr.primaryNode());
                }
            } else {
                // Energized idle transformers also count as standby feeders on their output tier.
                NodeKey pKey = new NodeKey(tr.primaryNode(), st.primaryVoltage());
                NodeKey sKey = new NodeKey(tr.secondaryNode(), st.secondaryVoltage());
                if (energizedVolts.containsKey(pKey) && st.canTransfer(true)) {
                    tierFeeders.computeIfAbsent(st.secondaryVoltage(), v -> new HashSet<>()).add(tr.secondaryNode());
                }
                if (energizedVolts.containsKey(sKey) && st.canTransfer(false)) {
                    tierFeeders.computeIfAbsent(st.primaryVoltage(), v -> new HashSet<>()).add(tr.primaryNode());
                }
            }
        }

        Map<NodeKey, Boolean> n1Cache = new HashMap<>();

        // 4. Commit sources, transformers, sinks deterministically (once each).
        double totalSupplied = 0.0;
        for (int s = 0; s < sources.size(); s++) {
            GridPowerSource src = sources.get(s);
            NodeKey key = new NodeKey(src.node(), src.voltageTier());
            src.onEnergized(energizedVolts.getOrDefault(key, 0.0));
            if (accSourceOut[s] > EPS) {
                totalSupplied += src.commitSupplyWatts(accSourceOut[s]);
            } else {
                src.onIdle();
            }
        }

        int activeTransformers = 0;
        for (int t = 0; t < transformers.size(); t++) {
            GridTransformerLink tr = transformers.get(t);
            TransformerState st = tr.state();
            double pVolts = st.primaryVoltage() != null
                    ? energizedVolts.getOrDefault(new NodeKey(tr.primaryNode(), st.primaryVoltage()), 0.0)
                    : 0.0;
            double sVolts = st.secondaryVoltage() != null
                    ? energizedVolts.getOrDefault(new NodeKey(tr.secondaryNode(), st.secondaryVoltage()), 0.0)
                    : 0.0;
            tr.energizationListener().onEnergized(pVolts, sVolts);
            if (accTrOut[t] > EPS && accTrDir[t] != null) {
                st.transferWatts(accTrDir[t], accTrOut[t]);
                activeTransformers++;
            } else {
                st.clearLiveWatts();
            }
        }

        double totalDelivered = 0.0;
        for (int k = 0; k < sinks.size(); k++) {
            GridPowerSink sink = sinks.get(k);
            NodeKey key = new NodeKey(sink.node(), sink.voltageTier());
            double volts = energizedVolts.getOrDefault(key, 0.0);
            sink.onEnergized(volts);
            double committed = 0.0;
            if (accSinkIn[k] > EPS) {
                committed = sink.commitReceiveWatts(accSinkIn[k]);
                totalDelivered += committed;
            } else {
                sink.onIdle();
            }
            boolean sinkN1 = false;
            if (volts > 0.0) {
                sinkN1 = computeN1Memoized(key, tierGraphs, tierFeeders, n1Cache);
            }
            sink.onSupplyResolved(committed, volts, sinkN1);
        }

        // 5. Switchboard telemetry & cable saturation metrics.
        int energizedSwitchboards = 0;
        for (int i = 0; i < switchboards.size(); i++) {
            GridSwitchboardNode sb = switchboards.get(i);
            if (!sb.isConducting()) {
                sb.telemetrySink().accept(0.0, 0.0, 0.0, false);
                continue;
            }
            VoltageTier tier = sb.voltageTier();
            NodeKey key = new NodeKey(sb.pos(), tier);
            double volts = energizedVolts.getOrDefault(key, 0.0);
            double watts = accSwitchboardWatts[i];
            double amps = volts > 0.0 ? watts / volts : 0.0;
            boolean n1 = false;
            if (volts > 0.0) {
                energizedSwitchboards++;
                n1 = computeN1Memoized(key, tierGraphs, tierFeeders, n1Cache);
            }
            sb.telemetrySink().accept(volts, amps, watts, n1);
        }

        int saturatedCableSegments = 0;
        double peakCableUtilization = 0.0;
        for (int c = 0; c < cables.size(); c++) {
            long maxW = cables.get(c).maxWatts();
            if (maxW <= 0L) {
                continue;
            }
            double used = Math.max(0.0, (double) maxW - remCable[c]);
            double util = Math.min(1.0, used / (double) maxW);
            if (util > peakCableUtilization) {
                peakCableUtilization = util;
            }
            if (remCable[c] <= EPS || util >= 0.999) {
                saturatedCableSegments++;
            }
        }

        return new SolveSummary(
                totalSupplied,
                totalDelivered,
                activeTransformers,
                energizedSwitchboards,
                energizedFirmDemand,
                saturatedCableSegments,
                peakCableUtilization);
    }

    private boolean computeN1Memoized(
            NodeKey key,
            Map<VoltageTier, N1RedundancyAnalyzer.Graph> tierGraphs,
            Map<VoltageTier, Set<NodePos>> tierFeeders,
            Map<NodeKey, Boolean> n1Cache
    ) {
        Boolean cached = n1Cache.get(key);
        if (cached != null) {
            return cached;
        }
        N1RedundancyAnalyzer.Graph graph = tierGraphs.get(key.voltage());
        Set<NodePos> feeders = tierFeeders.getOrDefault(key.voltage(), Collections.emptySet());
        boolean n1;
        if (graph != null && !feeders.isEmpty()) {
            n1 = n1Analyzer.isN1Redundant(graph, key.pos(), feeders);
        } else {
            n1 = feeders.contains(key.pos());
        }
        n1Cache.put(key, n1);
        return n1;
    }

    private List<CandidatePath> findCandidatePaths(
            NodeKey sinkKey,
            int maxSourcePriorityRank,
            List<GridPowerSource> sources,
            double[] remSource,
            Map<NodeKey, List<EdgeStep>> adjacency,
            double[] remCable,
            List<GridTransformerLink> transformers,
            double[] remTrOut,
            Boolean[] accTrDir
    ) {
        List<CandidatePath> result = new ArrayList<>();
        for (int s = 0; s < sources.size(); s++) {
            if (remSource[s] <= EPS) {
                continue;
            }
            GridPowerSource src = sources.get(s);
            if (src.priority().rank() > maxSourcePriorityRank) {
                continue;
            }
            NodeKey startKey = new NodeKey(src.node(), src.voltageTier());
            if (startKey.equals(sinkKey)) {
                result.add(new CandidatePath(s, 1.0, List.of()));
                continue;
            }
            CandidatePath path = dijkstra(s, startKey, sinkKey, adjacency, remCable, remTrOut, accTrDir);
            if (path != null) {
                result.add(path);
            }
        }
        return result;
    }

    private CandidatePath dijkstra(
            int sourceIndex,
            NodeKey startKey,
            NodeKey sinkKey,
            Map<NodeKey, List<EdgeStep>> adjacency,
            double[] remCable,
            double[] remTrOut,
            Boolean[] accTrDir
    ) {
        Map<NodeKey, Double> bestCost = new HashMap<>();
        Map<NodeKey, PrevLink> prev = new HashMap<>();
        PriorityQueue<QueueEntry> pq = new PriorityQueue<>(Comparator.comparingDouble(QueueEntry::cost));
        bestCost.put(startKey, 0.0);
        pq.add(new QueueEntry(startKey, 0.0));

        while (!pq.isEmpty()) {
            QueueEntry cur = pq.poll();
            if (cur.cost() > bestCost.getOrDefault(cur.node(), Double.POSITIVE_INFINITY) + 1e-12) {
                continue;
            }
            if (cur.node().equals(sinkKey)) {
                break;
            }
            for (EdgeStep step : adjacency.getOrDefault(cur.node(), Collections.emptyList())) {
                if (step.isTransformer()) {
                    int t = step.index();
                    if (remTrOut[t] <= EPS) {
                        continue;
                    }
                    if (accTrDir[t] != null && accTrDir[t] != step.primaryToSecondary()) {
                        continue;
                    }
                } else {
                    if (remCable[step.index()] <= EPS) {
                        continue;
                    }
                }
                double stepCost = step.efficiency() >= 1.0 ? 1e-9 : -Math.log(step.efficiency());
                double nextCost = cur.cost() + Math.max(1e-9, stepCost);
                if (nextCost + 1e-12 < bestCost.getOrDefault(step.to(), Double.POSITIVE_INFINITY)) {
                    bestCost.put(step.to(), nextCost);
                    prev.put(step.to(), new PrevLink(cur.node(), step));
                    pq.add(new QueueEntry(step.to(), nextCost));
                }
            }
        }
        if (!prev.containsKey(sinkKey)) {
            return null;
        }
        List<EdgeStep> steps = new ArrayList<>();
        NodeKey cursor = sinkKey;
        double eff = 1.0;
        while (!cursor.equals(startKey)) {
            PrevLink link = prev.get(cursor);
            steps.add(link.step());
            eff *= link.step().efficiency();
            cursor = link.prevNode();
        }
        Collections.reverse(steps);
        return new CandidatePath(sourceIndex, eff, steps);
    }

    private static double computeDeliverable(
            CandidatePath path,
            double[] remSource,
            double[] remCable,
            double[] remTrOut
    ) {
        double avail = remSource[path.sourceIndex()];
        for (EdgeStep step : path.steps()) {
            if (avail <= EPS) {
                return 0.0;
            }
            if (step.isTransformer()) {
                avail = Math.min(avail * step.efficiency(), remTrOut[step.index()]);
            } else {
                avail = Math.min(avail, remCable[step.index()]) * step.efficiency();
            }
        }
        return Math.max(0.0, avail);
    }

    private static double commitPath(
            CandidatePath path,
            GridPowerSink sink,
            double offerAtSink,
            double[] remSource,
            double[] accSourceOut,
            double[] remCable,
            List<GridTransformerLink> transformers,
            double[] remTrOut,
            double[] accTrOut,
            Boolean[] accTrDir,
            Map<NodePos, List<Integer>> switchboardsByPos,
            double[] accSwitchboardWatts
    ) {
        if (offerAtSink <= EPS) {
            return 0.0;
        }
        double accepted = sink.quantizeInputWatts(offerAtSink);
        if (accepted <= EPS) {
            return 0.0;
        }

        double flow = accepted;
        Set<Integer> countedSwitchboards = new HashSet<>();
        addSwitchboardWatts(sink.node(), flow, switchboardsByPos, accSwitchboardWatts, countedSwitchboards);

        List<EdgeStep> steps = path.steps();
        for (int i = steps.size() - 1; i >= 0; i--) {
            EdgeStep step = steps.get(i);
            if (step.isTransformer()) {
                int t = step.index();
                accTrOut[t] += flow;
                accTrDir[t] = step.primaryToSecondary();
                remTrOut[t] = Math.max(0.0, remTrOut[t] - flow);
                double eff = transformers.get(t).state().spec().efficiency();
                flow = flow / eff;
            } else {
                int c = step.index();
                double cableIn = flow / step.efficiency();
                remCable[c] = Math.max(0.0, remCable[c] - cableIn);
                flow = cableIn;
            }
            addSwitchboardWatts(step.from().pos(), flow, switchboardsByPos, accSwitchboardWatts, countedSwitchboards);
        }

        int s = path.sourceIndex();
        accSourceOut[s] += flow;
        remSource[s] = Math.max(0.0, remSource[s] - flow);
        return accepted;
    }

    private static void addSwitchboardWatts(
            NodePos pos,
            double watts,
            Map<NodePos, List<Integer>> switchboardsByPos,
            double[] accSwitchboardWatts,
            Set<Integer> counted
    ) {
        List<Integer> list = switchboardsByPos.get(pos);
        if (list == null) {
            return;
        }
        for (int idx : list) {
            if (counted.add(idx)) {
                accSwitchboardWatts[idx] += watts;
            }
        }
    }
}
