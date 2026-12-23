package de.mts.syscore.power.api;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.power.VoltageTier;

/**
 * Immutable per-tick power delivery snapshot delivered to downstream consumers.
 */
@ApiStatus.Stable
public record PowerSupplySlice(
        long demandedWatts,
        long deliveredWatts,
        double busVolts,
        double frequencyHz,
        boolean energized,
        boolean n1Redundant
) {
    public static final PowerSupplySlice DEENERGIZED =
            new PowerSupplySlice(0L, 0L, 0.0, 0.0, false, false);

    public PowerSupplySlice {
        demandedWatts = Math.max(0L, demandedWatts);
        deliveredWatts = Math.max(0L, Math.min(demandedWatts, deliveredWatts));
        busVolts = Double.isFinite(busVolts) ? Math.max(0.0, busVolts) : 0.0;
        frequencyHz = Double.isFinite(frequencyHz) ? Math.max(0.0, frequencyHz) : 0.0;
    }

    /** Creates a normalized slice from solver output; returns {@link #DEENERGIZED} when bus voltage is zero. */
    public static PowerSupplySlice fromResolved(
            long demandedWatts, double deliveredWatts, double busVolts, double frequencyHz, boolean n1Redundant) {
        if (!Double.isFinite(busVolts) || busVolts <= 0.0) {
            return DEENERGIZED;
        }
        long dem = Math.max(0L, demandedWatts);
        long del = Math.max(0L, Math.min(dem, Math.round(Double.isFinite(deliveredWatts) ? deliveredWatts : 0.0)));
        return new PowerSupplySlice(dem, del, busVolts, frequencyHz, true, n1Redundant);
    }

    public double fulfillmentRatio() {
        if (demandedWatts <= 0L) {
            return energized ? 1.0 : 0.0;
        }
        return Math.min(1.0, (double) deliveredWatts / (double) demandedWatts);
    }

    public boolean isBrownout() {
        return energized && demandedWatts > 0L && deliveredWatts < demandedWatts;
    }

    public boolean isFullySupplied() {
        return energized && deliveredWatts >= demandedWatts;
    }

    public double voltageDeviationFraction(VoltageTier nominal) {
        if (nominal == null || nominal.nominalVolts() <= 0 || !energized) {
            return 0.0;
        }
        return (busVolts - nominal.nominalVolts()) / (double) nominal.nominalVolts();
    }
}
