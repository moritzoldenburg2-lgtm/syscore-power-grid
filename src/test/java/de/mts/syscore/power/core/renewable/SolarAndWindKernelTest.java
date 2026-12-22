package de.mts.syscore.power.core.renewable;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.SourcePriority;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.storage.StorageSpec;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SolarAndWindKernelTest {

    @Test
    void solarPanelsScaleByTierSkyWeatherAltitudeAndLowAngleCurve() {
        PowerGridLockouts.bootstrap();
        SolarPanelState t1 = new SolarPanelState(SolarTierSpec.T1);
        SolarPanelState t3 = new SolarPanelState(SolarTierSpec.T3);
        SolarPanelState t4 = new SolarPanelState(SolarTierSpec.T4);

        // Highest renewable priority eligible to charge storage directly
        assertEquals(SourcePriority.BASE_GENERATION, t1.priority());
        assertTrue(t1.priority().rank() <= StorageSpec.MAX_CHARGING_SOURCE_RANK);

        // Noon clear sky at base altitude
        t1.stepEnvironment(true, 1.0, false, false, 64);
        assertEquals(750.0, t1.availableOutputWatts(), 1e-6);
        assertEquals(PowerVisualState.ONLINE, t1.visualState());

        // Shaded / night -> 0 W
        t1.stepEnvironment(false, 1.0, false, false, 64);
        assertEquals(0.0, t1.availableOutputWatts(), 1e-6);
        t1.stepEnvironment(true, 0.0, false, false, 64);
        assertEquals(0.0, t1.availableOutputWatts(), 1e-6);

        // Rain & thunderstorm attenuation
        t1.stepEnvironment(true, 1.0, true, false, 64);
        double rainOut = t1.availableOutputWatts();
        t1.stepEnvironment(true, 1.0, true, true, 64);
        double thunderOut = t1.availableOutputWatts();
        assertTrue(rainOut > thunderOut && thunderOut > 0.0);

        // MPPT / multi-junction low-angle sun bonus
        t1.stepEnvironment(true, 0.25, false, false, 64);
        t3.stepEnvironment(true, 0.25, false, false, 64);
        t4.stepEnvironment(true, 0.25, false, false, 64);
        assertTrue(t3.effectiveFactor() > t1.effectiveFactor());
        assertTrue(t4.effectiveFactor() > t3.effectiveFactor());

        // Altitude bonus clamped
        t4.stepEnvironment(true, 1.0, false, false, 320);
        assertEquals(50_000.0 * (1.0 + SolarTierSpec.MAX_ALTITUDE_BONUS), t4.availableOutputWatts(), 1e-3);
        assertTrue(t4.isEnergized());

        // LOTO disables output and energization
        t4.setLotoLocked(true, UUID.randomUUID());
        assertEquals(0.0, t4.availableOutputWatts(), 1e-6);
        assertFalse(t4.isEnergized());
        assertEquals(PowerVisualState.LOCKOUT, t4.visualState());

        // Clock ticks: noon ~ 1.0, midnight == 0.0
        assertEquals(1.0, SolarTierSpec.computeSunFactorFromClockTicks(6_000L), 1e-3);
        assertEquals(0.0, SolarTierSpec.computeSunFactorFromClockTicks(18_000L), 1e-6);
    }

    @Test
    void windTurbineEnforcesAltitudeClearanceStormBrakeAndOverspeed() {
        PowerGridLockouts.bootstrap();
        WindTurbineState small = new WindTurbineState(WindTurbineSpec.smallVertical());
        assertEquals(0.0, small.effectiveInertiaContribution(), 1e-6);
        assertEquals(SourcePriority.BASE_GENERATION, small.priority());
        assertTrue(small.priority().rank() <= StorageSpec.MAX_CHARGING_SOURCE_RANK);

        // Altitude scaling
        small.stepWind(true, true, 60, false, false, 1.0);
        double lowW = small.availableOutputWatts();
        small.stepWind(true, true, 200, false, false, 1.0);
        double highW = small.availableOutputWatts();
        assertTrue(highW > lowW);

        // Storm brake ON clamps thunderstorm output at 100% nominal
        small.setStormBrakeEnabled(true);
        small.stepWind(true, true, 200, true, true, 1.15);
        assertEquals(small.spec().nominalWatts(), small.availableOutputWatts(), 1e-3);
        assertNull(small.lockoutReason());

        // Storm brake OFF boosts output up to 135%, and extreme gusts trip OVERSPEED_BRAKE
        small.setStormBrakeEnabled(false);
        small.stepWind(true, true, 100, true, false, 1.0);
        assertTrue(small.availableOutputWatts() > small.spec().nominalWatts());
        small.stepWind(true, true, 200, true, true, 1.2);
        assertEquals(PowerGridLockouts.OVERSPEED_BRAKE, small.lockoutReason());
        assertEquals(0.0, small.availableOutputWatts(), 1e-6);

        // Obstruction trips ROTOR_OBSTRUCTED on large turbine
        WindTurbineState large = new WindTurbineState(WindTurbineSpec.largeMultiblock(PowerTiers.PT4));
        large.setFormed(true);
        assertTrue(large.effectiveInertiaContribution() > 0.0);
        large.stepWind(true, false, 120, false, false, 1.0);
        assertEquals(PowerGridLockouts.ROTOR_OBSTRUCTED, large.lockoutReason());
        assertEquals(0.0, large.effectiveInertiaContribution(), 1e-6);
    }

    @Test
    void windProtectionMiddlewareTripsDelayedOverspeedAndPreservesForeignEvents() {
        PowerGridLockouts.bootstrap();
        EventScheduler<Object> scheduler = new EventScheduler<>();
        WindProtectionMiddleware mw = new WindProtectionMiddleware();
        WindTurbineState wt = new WindTurbineState(WindTurbineSpec.largeMultiblock(PowerTiers.PT3));
        wt.setFormed(true);
        wt.setRotorRpm(wt.spec().maxSafeRpm() + 0.5); // between 1.00x and 1.05x maxSafeRpm
        mw.monitor(42L, wt);

        Key foreignKind = new Key("syscore_power", "foreign_test_event");
        scheduler.schedule(10L, 99L, 7, foreignKind, "keep-me");

        assertTrue(mw.evaluate(42L, 0L, scheduler));
        assertNull(wt.lockoutReason());

        // Foreign event due at tick 10 must survive applyDueTrips untouched
        assertEquals(0, mw.applyDueTrips(10L, scheduler));
        assertNull(wt.lockoutReason());
        assertTrue(scheduler.isScheduled(99L, 7, foreignKind));

        // At delay tick, overspeed trip fires
        assertEquals(1, mw.applyDueTrips(WindProtectionMiddleware.OVERSPEED_DELAY_TICKS, scheduler));
        assertEquals(PowerGridLockouts.OVERSPEED_BRAKE, wt.lockoutReason());
        assertTrue(scheduler.isScheduled(99L, 7, foreignKind));
    }
}
