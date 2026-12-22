package de.mts.syscore.power.core.grid;

import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.core.generation.GeneratorSpec;
import de.mts.syscore.power.core.generation.GeneratorState;
import de.mts.syscore.power.core.generation.GovernorMode;
import de.mts.syscore.power.core.generation.GridFrequencyDynamics;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Phase-6 WP0 adequacy integration in {@link GridFrequencyDynamics}:
 * solar+BESS night islands, partial storage depletion, and generator+BESS peak shaving.
 */
class StorageAndInverterFrequencyAdequacyTest {

    private static GeneratorState onlinePt1Diesel() {
        GeneratorState diesel = new GeneratorState(GeneratorSpec.of(GeneratorFamily.DIESEL_GENSET, PowerTiers.PT1));
        diesel.setFormed(true);
        diesel.addFuelMb(4_000);
        diesel.setGovernorMode(GovernorMode.DROOP);
        diesel.setRunningRaw(true);
        diesel.setCoupledRaw(true);
        assertTrue(diesel.canOperate(), "PT1 diesel generator fixture must be operational");
        return diesel;
    }

    @Test
    void solarPlusBessIslandHolds50HzAtNightAndDropsToZeroWhenDepleted() {
        GridFrequencyDynamics dyn = new GridFrequencyDynamics();

        // Night: solar output = 0 W, BESS discharge = 12 kW covering 8 kW firm demand.
        dyn.stepFrequency(List.of(), 0.0, 8_000.0, 0.0, 12_000.0, true);
        assertEquals(50.0, dyn.getGridFrequencyHz(), 1.0e-6);
        assertFalse(dyn.isBlackout());

        // BESS depleted: no active storage or infeed supply left -> blackout (0.00 Hz).
        dyn.stepFrequency(List.of(), 0.0, 8_000.0, 0.0, 0.0, false);
        assertEquals(0.0, dyn.getGridFrequencyHz(), 1.0e-6);
        assertTrue(dyn.isBlackout());
    }

    @Test
    void partialStorageInadequacyAtNightCausesBlackout() {
        GridFrequencyDynamics dyn = new GridFrequencyDynamics();

        // Only 4 kW storage discharge against 8 kW firm demand -> inadequate -> blackout.
        dyn.stepFrequency(List.of(), 0.0, 8_000.0, 0.0, 4_000.0, true);
        assertEquals(0.0, dyn.getGridFrequencyHz(), 1.0e-6);
        assertTrue(dyn.isBlackout());
    }

    @Test
    void peakShavingWithBessPreventsFalseUnderFrequencyShedding() {
        GeneratorState diesel = onlinePt1Diesel();
        GridFrequencyDynamics withBess = new GridFrequencyDynamics();
        withBess.stepFrequency(List.of(diesel), 0.0, 20_000.0, 15_000.0, 10_000.0, true);
        assertFalse(withBess.isBlackout());
        assertTrue(withBess.getGridFrequencyHz() >= 49.60 - 1.0e-6,
                "Peak shaving must hold >= 49.60 Hz (above UFLS P4 49.50 Hz), got " + withBess.getGridFrequencyHz());

        GridFrequencyDynamics withoutBess = new GridFrequencyDynamics();
        // Establish energized baseline at 50 Hz first, then remove BESS during the 20 kW peak.
        withoutBess.stepFrequency(List.of(diesel), 0.0, 5_000.0, 15_000.0, 0.0, false);
        double beforeDeficit = withoutBess.getGridFrequencyHz();
        withoutBess.stepFrequency(List.of(diesel), 0.0, 20_000.0, 15_000.0, 0.0, false);
        assertTrue(withoutBess.getGridFrequencyHz() < beforeDeficit,
                "Without BESS support, 20 kW demand on a 15 kW generator must drop frequency");
    }
}
