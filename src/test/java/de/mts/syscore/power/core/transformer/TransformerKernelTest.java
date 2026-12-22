package de.mts.syscore.power.core.transformer;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TransformerKernelTest {

    @BeforeAll
    static void bootstrap() {
        PowerGridLockouts.bootstrap();
    }

    private static TransformerState formedDryPt1() {
        TransformerState s = new TransformerState(PowerTiers.PT1);
        s.setFormed(true);
        s.setPrimaryVoltage(VoltageTier.AC_230V);
        s.setSecondaryVoltage(VoltageTier.AC_600V_3P);
        s.setRadiatorCount(2);
        return s;
    }

    private static TransformerState formedOilPt4() {
        TransformerState s = new TransformerState(PowerTiers.PT4);
        s.setFormed(true);
        s.setPrimaryVoltage(VoltageTier.LV_1KV);
        s.setSecondaryVoltage(VoltageTier.MV_20KV);
        s.setRadiatorCount(4);
        s.setFluidAmountMb(s.spec().requiredFluidMb());
        return s;
    }

    private static TransformerState formedCryoPt7() {
        TransformerState s = new TransformerState(PowerTiers.PT7);
        s.setFormed(true);
        s.setPrimaryVoltage(VoltageTier.HV_110KV);
        s.setSecondaryVoltage(VoltageTier.EHV_380KV);
        s.setRadiatorCount(4);
        s.setFluidAmountMb(s.spec().requiredFluidMb());
        return s;
    }

    @Test
    void modesAndTapChangerWorkCorrectly() {
        TransformerState s = formedDryPt1();
        assertTrue(s.canOperate());

        // AUTO_BIDIRECTIONAL allows both directions
        var up = s.transferWatts(true, 10_000.0);
        assertEquals(10_000.0, up.outputWatts(), 1e-6);
        assertEquals(10_000.0 / 0.940, up.inputWatts(), 1e-6);
        assertEquals(up.inputWatts() - up.outputWatts(), up.lossWatts(), 1e-6);
        assertEquals(600.0, up.effectiveOutputVolts(), 1e-6);

        var down = s.transferWatts(false, 5_000.0);
        assertEquals(5_000.0, down.outputWatts(), 1e-6);
        assertEquals(230.0, down.effectiveOutputVolts(), 1e-6);

        // STEP_UP blocks high->low
        s.setMode(TransformerMode.STEP_UP);
        assertTrue(s.canTransfer(true));
        assertFalse(s.canTransfer(false));
        assertEquals(0.0, s.transferWatts(false, 5_000.0).outputWatts(), 1e-9);

        // STEP_DOWN blocks low->high
        s.setMode(TransformerMode.STEP_DOWN);
        assertFalse(s.canTransfer(true));
        assertTrue(s.canTransfer(false));

        // ISOLATED blocks everything
        s.setMode(TransformerMode.ISOLATED);
        assertFalse(s.canOperate());
        assertEquals(PowerVisualState.OFF, s.visualState());

        // Tap changer -5% .. +5%
        s.setMode(TransformerMode.AUTO_BIDIRECTIONAL);
        s.setTap(TapSetting.MINUS_5);
        assertEquals(570.0, s.effectiveSecondaryVolts(), 1e-6);
        s.setTap(TapSetting.MINUS_2_5);
        assertEquals(585.0, s.effectiveSecondaryVolts(), 1e-6);
        s.setTap(TapSetting.NOMINAL);
        assertEquals(600.0, s.effectiveSecondaryVolts(), 1e-6);
        s.setTap(TapSetting.PLUS_2_5);
        assertEquals(615.0, s.effectiveSecondaryVolts(), 1e-6);
        s.setTap(TapSetting.PLUS_5);
        assertEquals(630.0, s.effectiveSecondaryVolts(), 1e-6);
    }

    @Test
    void voltageCeilingsAndDuplicateVoltagesRejected() {
        TransformerState s = formedOilPt4();
        s.setSecondaryVoltage(VoltageTier.HV_110KV);
        assertFalse(s.canOperate(), "PT4 max is 20 kV");

        s.setSecondaryVoltage(VoltageTier.LV_1KV);
        assertFalse(s.canOperate(), "primary == secondary must be rejected");

        s.setSecondaryVoltage(VoltageTier.EXOTIC_48V);
        assertFalse(s.canOperate(), "exotic 48V must be rejected");
    }

    @Test
    void oilStarvationAndOvertempTriggerBuchholzTrip() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        TransformerProtectionMiddleware mw = new TransformerProtectionMiddleware();
        TransformerState s = formedOilPt4();
        mw.monitor(100L, s);

        // Immediate Buchholz trip on missing oil under load
        s.setFluidAmountMb(0);
        assertTrue(mw.evaluateAndStepThermal(100L, 1_000_000.0, 0L, scheduler));
        assertSame(PowerGridLockouts.BUCHHOLZ_TRIP, s.lockoutReason());

        // Reset, refill oil, verify sustained > 95C schedules and fires BUCHHOLZ_TRIP
        assertTrue(s.resetLockout());
        s.setFluidAmountMb(s.spec().requiredFluidMb());
        s.setCoreTempC(98.0);
        mw.evaluateAndStepThermal(100L, 1_000_000.0, 10L, scheduler);
        assertEquals(0, mw.applyDueTrips(69L, scheduler));
        assertNull(s.lockoutReason());
        assertEquals(1, mw.applyDueTrips(70L, scheduler));
        assertSame(PowerGridLockouts.BUCHHOLZ_TRIP, s.lockoutReason());

        // Verify cooling back below 95C cancels pending Buchholz trip
        assertTrue(s.resetLockout());
        s.setCoreTempC(96.0);
        mw.evaluateAndStepThermal(100L, 100_000.0, 100L, scheduler);
        s.setCoreTempC(40.0);
        mw.evaluateAndStepThermal(100L, 100_000.0, 120L, scheduler);
        assertEquals(0, mw.applyDueTrips(200L, scheduler));
        assertNull(s.lockoutReason());
    }

    @Test
    void pt7QuenchThermalRunawayAndDelayedOverloadPreserveForeignEvents() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        TransformerProtectionMiddleware mw = new TransformerProtectionMiddleware();

        // Quench on PT7 without SF6
        TransformerState cryo = formedCryoPt7();
        cryo.setFluidAmountMb(0);
        mw.monitor(1L, cryo);
        assertTrue(mw.evaluateAndStepThermal(1L, 1_000_000.0, 0L, scheduler));
        assertSame(PowerGridLockouts.QUENCH, cryo.lockoutReason());

        // Thermal runaway at >= 125C
        TransformerState dry = formedDryPt1();
        dry.setCoreTempC(126.0);
        mw.monitor(2L, dry);
        assertTrue(mw.evaluateAndStepThermal(2L, 1_000.0, 0L, scheduler));
        assertSame(PowerGridLockouts.THERMAL_RUNAWAY, dry.lockoutReason());

        // Delayed OVERLOAD_TRIP + foreign event survival
        TransformerState oil = formedOilPt4();
        oil.setWattTripLimit(1_000_000L);
        mw.monitor(3L, oil);
        Key foreignKind = new Key("other_mod", "heartbeat");
        scheduler.schedule(50L, 999L, 0, foreignKind, "keep-me");
        mw.evaluateAndStepThermal(3L, 1_500_000.0, 0L, scheduler);

        assertEquals(0, mw.applyDueTrips(50L, scheduler));
        assertNull(oil.lockoutReason());
        // Foreign event must still be scheduled in scheduler
        assertTrue(scheduler.isScheduled(999L, 0, foreignKind));

        assertEquals(1, mw.applyDueTrips(100L, scheduler));
        assertSame(PowerGridLockouts.OVERLOAD_TRIP, oil.lockoutReason());

        // LOTO blocks transfer and reset
        oil.setLotoLocked(true, UUID.randomUUID());
        assertFalse(oil.resetLockout());
        assertFalse(oil.canOperate());
        assertEquals(PowerVisualState.LOCKOUT, oil.visualState());
    }
}
