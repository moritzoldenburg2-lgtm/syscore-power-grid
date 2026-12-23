package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.power.IPowerEndpoint;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.api.PowerSupplySlice;

/**
 * Downstream consumer contract receiving tick-coherent power delivery, voltage, frequency,
 * and N-1 redundancy telemetry from the SysCore: Power &amp; Grid solver.
 */
@ApiStatus.Stable
public interface IPowerConsumer extends IPowerEndpoint {

    /** Requested active input power in Watts for the current tick. */
    default long demandedWatts() {
        return Math.max(0L, currentLoadWatts());
    }

    /**
     * {@code true} for firm loads counted toward frequency dynamics and UFLS demand.
     * Opportunistic loads (e.g. buffer heaters, electrolyzers) may return {@code false}.
     */
    default boolean isFirmLoad() {
        return true;
    }

    /**
     * Highest {@code SourcePriority.rank()} allowed to supply this consumer.
     * Defaults to {@link Integer#MAX_VALUE} (any source priority).
     */
    default int maxSourcePriorityRank() {
        return Integer.MAX_VALUE;
    }

    /**
     * Called once per server tick after grid solve and frequency step.
     * Receives {@link PowerSupplySlice#DEENERGIZED} when disconnected or in blackout.
     */
    void acceptPowerSupply(PowerSupplySlice slice);

    /** Called when an energized conduit of a strictly higher voltage tier docks directly without a transformer. */
    default void onOvervoltageFault(VoltageTier appliedTier, double appliedVolts) {
    }
}
