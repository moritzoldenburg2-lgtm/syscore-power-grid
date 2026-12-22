package de.mts.syscore.power.core.converter;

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

class FeConverterKernelTest {

    @BeforeAll
    static void bootstrap() {
        PowerGridLockouts.bootstrap();
    }

    private static FeConverterState formedPt4() {
        FeConverterState s = new FeConverterState(PowerTiers.PT4);
        s.setFormed(true);
        s.setGridVoltage(VoltageTier.MV_20KV);
        s.setHeatsinkCount(2);
        return s;
    }

    @Test
    void gridToFeAndFeToGridConversionWithLossesAndClamping() {
        FeConverterState s = formedPt4();
        assertEquals(ConverterDirection.STANDBY, s.direction());
        assertFalse(s.canOperate());

        s.setDirection(ConverterDirection.GRID_TO_FE);
        assertTrue(s.canOperate());
        var rect = s.convertGridToFe(10_000.0);
        assertTrue(rect.feTransferred() > 0L);
        assertTrue(rect.lossWatts() > 0.0);
        assertEquals(rect.feTransferred(), s.feBuffer());
        assertEquals(PowerVisualState.ONLINE, s.visualState());

        // Buffer clamping above capacity and below zero
        s.setFeBuffer(Long.MAX_VALUE);
        assertEquals(s.feCapacity(), s.feBuffer());
        assertEquals(0L, s.insertFe(500L));

        // FE -> GRID respects maxWattsLimit
        s.setDirection(ConverterDirection.FE_TO_GRID);
        s.setMaxWattsLimit(5_000L);
        var inv = s.convertFeToGrid(50_000.0);
        assertTrue(inv.gridWatts() <= 5_000.0 + 1e-6);
        assertTrue(inv.gridWatts() > 0.0);
        assertTrue(inv.feTransferred() > 0L);
        assertTrue(s.feBuffer() < s.feCapacity());

        s.setFeBuffer(-999L);
        assertEquals(0L, s.feBuffer());
        assertEquals(0L, s.extractFe(100L));
    }

    @Test
    void lotoBlocksOperationAndReset() {
        FeConverterState s = formedPt4();
        s.setDirection(ConverterDirection.GRID_TO_FE);
        s.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        s.setLotoLocked(true, UUID.randomUUID());

        assertFalse(s.canOperate());
        assertFalse(s.resetLockout());
        assertEquals(0L, s.convertGridToFe(5_000.0).feTransferred());
        assertEquals(PowerVisualState.LOCKOUT, s.visualState());

        s.setLotoLocked(false, null);
        assertTrue(s.resetLockout());
        assertTrue(s.canOperate());
    }

    @Test
    void overloadQuenchThermalRunawayAndForeignEvents() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        FeConverterProtectionMiddleware mw = new FeConverterProtectionMiddleware();

        // Delayed overload + foreign event survival
        FeConverterState pt4 = formedPt4();
        pt4.setDirection(ConverterDirection.GRID_TO_FE);
        pt4.setMaxWattsLimit(100_000L);
        mw.monitor(10L, pt4);
        Key foreign = new Key("other_mod", "ping");
        scheduler.schedule(50L, 777L, 0, foreign, "payload");

        mw.evaluateAndStepThermal(10L, 200_000.0, 0L, scheduler);
        assertEquals(0, mw.applyDueTrips(50L, scheduler));
        assertTrue(scheduler.isScheduled(777L, 0, foreign));
        assertEquals(1, mw.applyDueTrips(100L, scheduler));
        assertSame(PowerGridLockouts.OVERLOAD_TRIP, pt4.lockoutReason());

        // Quench on PT7 without SF6
        FeConverterState pt7 = new FeConverterState(PowerTiers.PT7);
        pt7.setFormed(true);
        pt7.setGridVoltage(VoltageTier.EHV_380KV);
        pt7.setDirection(ConverterDirection.GRID_TO_FE);
        pt7.setSf6AmountMb(0);
        mw.monitor(20L, pt7);
        assertTrue(mw.evaluateAndStepThermal(20L, 1_000_000.0, 0L, scheduler));
        assertSame(PowerGridLockouts.QUENCH, pt7.lockoutReason());

        // Thermal runaway with missing heatsinks
        FeConverterState hot = formedPt4();
        hot.setDirection(ConverterDirection.GRID_TO_FE);
        hot.setHeatsinkCount(0);
        hot.setTempC(124.8);
        mw.monitor(30L, hot);
        assertTrue(mw.evaluateAndStepThermal(30L, hot.tier().nominalWatts(), 0L, scheduler));
        assertSame(PowerGridLockouts.THERMAL_RUNAWAY, hot.lockoutReason());
    }
}
