package de.mts.syscore.power.protection;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.core.protection.UflsController;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for the platform-side {@link PowerProtectionRuntime} tick path.
 *
 * <p>Covers:
 * <ul>
 *   <li>direct instantiation without NeoForge bootstrap,</li>
 *   <li>frequency-provider fallback (null provider -> nominal 50.0 Hz),</li>
 *   <li>custom provider returning 47.5 Hz triggers UFLS shedding.</li>
 * </ul>
 */
class FrequencyProviderFallbackTest {

    /**
     * Helper: builds a minimal IGridFrequencyProvider returning a fixed frequency.
     */
    private static IGridFrequencyProvider fixedProvider(double hz) {
        return new IGridFrequencyProvider() {
            @Override
            public double getGridFrequencyHz() {
                return hz;
            }

            @Override
            public boolean isBlackout() {
                return hz <= 0.0;
            }

            @Override
            public double getTotalInertia() {
                return 1000.0;
            }
        };
    }

    /** Dimension key used by all tests in this class. */
    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> DIM =
            net.minecraft.world.level.Level.OVERWORLD;

    @Test
    void runtimeInstantiationWithoutBootstrap() {
        // PowerProtectionRuntime can be instantiated directly without NeoForge bootstrap.
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);

        assertNotNull(runtime);
        assertNotNull(runtime.solverOf(DIM));
    }

    @Test
    void nullProviderFallsBackToNominal() {
        // With no frequency provider set, tickDimension() uses the nominal fallback (50.0 Hz).
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);

        // No provider set -> frequencyProvider is null -> fallback to 50.0 Hz.
        // At 50.0 Hz, no UFLS shedding should occur.
        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        runtime.solverOf(DIM).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        runtime.solverOf(DIM).uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        runtime.tickDimension(DIM, 0L, List.of());

        // At nominal 50.0 Hz, no shedding.
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition(), "Bay must remain open at nominal frequency");
        assertNull(bay.lockoutReason());
    }

    @Test
    void customProvider47_5TriggersUflsShedding() {
        // With a provider returning 47.5 Hz, UFLS must shed.
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);
        runtime.setFrequencyProvider(fixedProvider(47.5));

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        runtime.solverOf(DIM).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        runtime.solverOf(DIM).uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        runtime.tickDimension(DIM, 0L, List.of());

        // At 47.5 Hz, UFLS must shed the bay.
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition(), "Bay must be tripped at 47.5 Hz");
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());
    }

    @Test
    void customProvider50_0NoShedding() {
        // With a provider returning exactly 50.0 Hz, no shedding.
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);
        runtime.setFrequencyProvider(fixedProvider(50.0));

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        runtime.solverOf(DIM).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        runtime.solverOf(DIM).uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        runtime.tickDimension(DIM, 0L, List.of());

        // At 50.0 Hz, no shedding.
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition(), "Bay must remain open at 50.0 Hz");
        assertNull(bay.lockoutReason());
    }

    @Test
    void providerSwitchFromNormalToLowFrequency() {
        // First tick with 50.0 Hz -> no shedding.
        // Then switch to 47.5 Hz -> shedding.
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);
        runtime.setFrequencyProvider(fixedProvider(50.0));

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        runtime.solverOf(DIM).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        runtime.solverOf(DIM).uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        runtime.tickDimension(DIM, 0L, List.of());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition(), "First tick at 50.0 Hz: no shedding");

        // Switch provider to 47.5 Hz.
        runtime.setFrequencyProvider(fixedProvider(47.5));
        runtime.tickDimension(DIM, 1L, List.of());

        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition(), "Second tick at 47.5 Hz: bay tripped");
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());
    }

    @Test
    void solverAccessorReturnsSameInstance() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);

        assertSame(runtime.solverOf(DIM), runtime.solverOf(DIM), "solverOf(dim) must return the same instance");
    }

    @Test
    void frequencyProviderSetAndRead() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        PowerProtectionRuntime runtime = new PowerProtectionRuntime(scheduler);

        // Set provider and verify it affects tick behavior.
        runtime.setFrequencyProvider(fixedProvider(47.5));
        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50_000L);
        bay.setUflsPriority(UflsPriority.P4);
        runtime.solverOf(DIM).breakerMiddleware().monitor(
                new BreakerMiddleware.MonitoredBay(nodePos, bay, 100_000L));
        runtime.solverOf(DIM).uflsController().register(
                new UflsController.UflsBay(nodePos, bay));

        runtime.tickDimension(DIM, 0L, List.of());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition(), "Provider 47.5 Hz must trigger shedding");
    }
}
