package de.mts.syscore.power.core.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable topology snapshot consumed by {@link MultiVoltageGridSolver}.
 */
public record GridNetworkSnapshot(
        List<GridCableSegment> cables,
        List<GridSwitchboardNode> switchboards,
        List<GridTransformerLink> transformers,
        List<GridPowerSource> sources,
        List<GridPowerSink> sinks
) {
    public GridNetworkSnapshot {
        cables = List.copyOf(Objects.requireNonNull(cables, "cables"));
        switchboards = List.copyOf(Objects.requireNonNull(switchboards, "switchboards"));
        transformers = List.copyOf(Objects.requireNonNull(transformers, "transformers"));
        sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        sinks = List.copyOf(Objects.requireNonNull(sinks, "sinks"));
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final List<GridCableSegment> cables = new ArrayList<>();
        private final List<GridSwitchboardNode> switchboards = new ArrayList<>();
        private final List<GridTransformerLink> transformers = new ArrayList<>();
        private final List<GridPowerSource> sources = new ArrayList<>();
        private final List<GridPowerSink> sinks = new ArrayList<>();

        public Builder addCable(GridCableSegment segment) {
            cables.add(Objects.requireNonNull(segment, "segment"));
            return this;
        }

        public Builder addCables(List<GridCableSegment> segments) {
            for (GridCableSegment s : segments) {
                addCable(s);
            }
            return this;
        }

        public Builder addSwitchboard(GridSwitchboardNode node) {
            switchboards.add(Objects.requireNonNull(node, "node"));
            return this;
        }

        public Builder addTransformer(GridTransformerLink link) {
            transformers.add(Objects.requireNonNull(link, "link"));
            return this;
        }

        public Builder addSource(GridPowerSource source) {
            sources.add(Objects.requireNonNull(source, "source"));
            return this;
        }

        public Builder addSink(GridPowerSink sink) {
            sinks.add(Objects.requireNonNull(sink, "sink"));
            return this;
        }

        public GridNetworkSnapshot build() {
            return new GridNetworkSnapshot(cables, switchboards, transformers, sources, sinks);
        }
    }
}
