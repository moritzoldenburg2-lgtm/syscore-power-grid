package de.mts.syscore.power.core.generation;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic per-dimension grid frequency and rotating inertia dynamics model.
 * Implements the core {@link IGridFrequencyProvider} contract directly.
 */
public final class GridFrequencyDynamics implements IGridFrequencyProvider {

    private static final double EPS = 1e-6;
    private static final double DROOP_FULL_LOAD_DROP_HZ = 0.40;
    private static final double DEFICIT_DROP_GAIN = 4.0;
    private static final double MAX_DROP_HZ_PER_STEP = 2.5;
    private static final double RECOVERY_GAIN = 2.0;

    private double frequencyHz = 0.0;
    private double totalInertia = 0.0;
    private boolean blackout = true;

    @Override
    public double getGridFrequencyHz() {
        return frequencyHz;
    }

    @Override
    public boolean isBlackout() {
        return blackout;
    }

    @Override
    public double getTotalInertia() {
        return totalInertia;
    }

    /** Forces a state (used mainly by unit tests and initial restore). */
    public void reset() {
        this.frequencyHz = 0.0;
        this.totalInertia = 0.0;
        this.blackout = true;
    }

    /**
     * Checks each connected electrical component for two or more coupled {@link GovernorMode#ISOCHRONOUS}
     * generators and trips all conflicting masters immediately with {@link PowerGridLockouts#DUAL_MASTER_CONFLICT}.
     *
     * @return number of generators tripped
     */
    public int detectAndTripDualIsochronousMasters(
            List<Set<NodePos>> connectedComponents,
            Map<NodePos, GeneratorState> generatorsByNode
    ) {
        if (connectedComponents == null || generatorsByNode == null || generatorsByNode.isEmpty()) {
            return 0;
        }
        int tripped = 0;
        for (Set<NodePos> component : connectedComponents) {
            List<GeneratorState> isoMasters = new ArrayList<>();
            for (NodePos pos : component) {
                GeneratorState state = generatorsByNode.get(pos);
                if (state != null && state.canSupplyActivePower()
                        && state.governorMode() == GovernorMode.ISOCHRONOUS) {
                    isoMasters.add(state);
                }
            }
            if (isoMasters.size() >= 2) {
                for (GeneratorState master : isoMasters) {
                    master.applyLockout(PowerGridLockouts.DUAL_MASTER_CONFLICT);
                    tripped++;
                }
            }
        }
        return tripped;
    }

    /**
     * Advances grid frequency by one simulation step based on rotating inertia, active demand,
     * available synchronous supply, and whether a passive FE-infeed / storage island exists.
     */
    public void stepFrequency(
            Collection<GeneratorState> generators,
            double totalDemandWatts,
            double totalAvailableSyncSupplyWatts,
            boolean hasActiveStorageOrFeInfeed
    ) {
        stepFrequencyInternal(generators, 0.0, totalDemandWatts, totalAvailableSyncSupplyWatts,
                0.0, hasActiveStorageOrFeInfeed, false);
    }

    /**
     * Phase-5 overload: adds renewable rotating inertia (e.g. large wind turbines) and requires
     * inverter/storage islands without rotating sync machines to cover firm demand to hold 50.00 Hz.
     */
    public void stepFrequency(
            Collection<GeneratorState> generators,
            double extraRenewableInertia,
            double totalFirmDemandWatts,
            double totalAvailableSupplyWatts,
            boolean hasActiveInverterOrStorageSupply
    ) {
        stepFrequencyInternal(generators, extraRenewableInertia, totalFirmDemandWatts,
                totalAvailableSupplyWatts, 0.0, hasActiveInverterOrStorageSupply, true);
    }

    /**
     * Phase-6 overload: tracks rotating/renewable supply separately from storage discharge and FE-infeed
     * supply so solar+BESS/UPS islands hold 50.00 Hz while supplied and peak-shaving avoids false dips.
     */
    public void stepFrequency(
            Collection<GeneratorState> generators,
            double extraRenewableInertia,
            double totalFirmDemandWatts,
            double totalRotatingAndRenewableSupplyWatts,
            double availableStorageAndInfeedWatts,
            boolean hasActiveInverterOrStorageSupply
    ) {
        stepFrequencyInternal(generators, extraRenewableInertia, totalFirmDemandWatts,
                totalRotatingAndRenewableSupplyWatts, availableStorageAndInfeedWatts,
                hasActiveInverterOrStorageSupply, true);
    }

    private void stepFrequencyInternal(
            Collection<GeneratorState> generators,
            double extraRenewableInertia,
            double totalDemandWatts,
            double totalRotatingAndRenewableSupplyWatts,
            double availableStorageAndInfeedWatts,
            boolean hasActiveStorageOrFeInfeed,
            boolean enforceInverterAdequacy
    ) {
        double inertiaSum = Math.max(0.0, Double.isFinite(extraRenewableInertia) ? extraRenewableInertia : 0.0);
        boolean hasCoupledActiveGenerator = false;
        boolean hasIsochronousMaster = false;

        if (generators != null) {
            for (GeneratorState gen : generators) {
                if (gen == null || !gen.canOperate()) {
                    continue;
                }
                inertiaSum += gen.effectiveInertiaContribution();
                if (gen.spec().family().producesActivePower()) {
                    hasCoupledActiveGenerator = true;
                    if (gen.governorMode() == GovernorMode.ISOCHRONOUS) {
                        hasIsochronousMaster = true;
                    }
                }
            }
        }

        this.totalInertia = inertiaSum;

        double demand = Double.isFinite(totalDemandWatts) ? Math.max(0.0, totalDemandWatts) : 0.0;
        double rotSupply = Double.isFinite(totalRotatingAndRenewableSupplyWatts)
                ? Math.max(0.0, totalRotatingAndRenewableSupplyWatts) : 0.0;
        double auxSupply = Double.isFinite(availableStorageAndInfeedWatts)
                ? Math.max(0.0, availableStorageAndInfeedWatts) : 0.0;
        double totalAdequacySupply = rotSupply + auxSupply;

        if (!hasCoupledActiveGenerator) {
            boolean adequate = !enforceInverterAdequacy
                    || (totalAdequacySupply + EPS >= demand && (totalAdequacySupply > EPS || demand <= EPS));
            if (hasActiveStorageOrFeInfeed && adequate) {
                this.frequencyHz = GeneratorSpec.NOMINAL_HZ;
                this.blackout = false;
            } else {
                this.frequencyHz = 0.0;
                this.blackout = true;
            }
            return;
        }

        double effInertia = Math.max(1.0, inertiaSum);
        double rotDemand = Math.max(0.0, demand - auxSupply);

        // First energized tick (blackstart / recovery from blackout).
        if (blackout || frequencyHz <= EPS) {
            if (demand <= totalAdequacySupply + EPS) {
                double loadRatio = rotSupply > EPS ? Math.min(1.0, rotDemand / rotSupply) : 0.0;
                this.frequencyHz = hasIsochronousMaster
                        ? GeneratorSpec.NOMINAL_HZ
                        : GeneratorSpec.NOMINAL_HZ - DROOP_FULL_LOAD_DROP_HZ * loadRatio;
                this.blackout = false;
                return;
            }
            this.frequencyHz = GeneratorSpec.NOMINAL_HZ;
            this.blackout = false;
        }

        if (demand > totalAdequacySupply + EPS) {
            double deficitRatio = (demand - totalAdequacySupply) / Math.max(1.0, totalAdequacySupply);
            double drop = Math.min(MAX_DROP_HZ_PER_STEP, (deficitRatio * DEFICIT_DROP_GAIN) / effInertia);
            this.frequencyHz = Math.max(0.0, this.frequencyHz - drop);
        } else {
            double loadRatio = rotSupply > EPS ? Math.min(1.0, rotDemand / rotSupply) : 0.0;
            // Full droop load settles at 49.60 Hz, keeping it safely above UFLS P4 (49.50 Hz).
            double targetHz = hasIsochronousMaster
                    ? GeneratorSpec.NOMINAL_HZ
                    : GeneratorSpec.NOMINAL_HZ - DROOP_FULL_LOAD_DROP_HZ * loadRatio;
            double maxStep = Math.max(0.02, RECOVERY_GAIN / effInertia);
            double diff = targetHz - this.frequencyHz;
            if (Math.abs(diff) <= maxStep) {
                this.frequencyHz = targetHz;
            } else {
                this.frequencyHz += Math.copySign(maxStep, diff);
            }
        }

        if (this.frequencyHz < GeneratorSpec.BLACKOUT_THRESHOLD_HZ) {
            this.blackout = true;
            this.frequencyHz = 0.0;
            if (generators != null) {
                for (GeneratorState gen : generators) {
                    if (gen != null && gen.isCoupled()) {
                        gen.decouple();
                    }
                }
            }
        } else {
            this.blackout = false;
        }
    }
}
