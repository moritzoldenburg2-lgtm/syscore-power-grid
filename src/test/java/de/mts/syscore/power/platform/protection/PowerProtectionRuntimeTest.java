package de.mts.syscore.power.platform.protection;

import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the platform protection runtime wiring.
 * <p>
 * The in-game bug was: bays registered via {@code PowerProtectionRuntime.registerBay}
 * were only collected as load samples but never handed to {@code BreakerMiddleware}
 * and {@code UflsController}, so a registered bay was NEVER tripped on overload or
 * under-frequency. These tests prove that a bay registered through the runtime is
 * really tripped by an {@code onServerTick}-driven pass (overload) and by the UFLS
 * evaluation (under-frequency).
 * </p>
 * <p>
 * No Minecraft classes are instantiated: the runtime under test is driven directly
 * via its public {@link PowerProtectionRuntime#tick(long, List)} entry point with a
 * plain {@link EventScheduler} — exactly what the NeoForge server-tick listener does.
 */
class PowerProtectionRuntimeTest {

    /** Node position of the test bay (packed BlockPos.asLong()-style key). */
    private static final long NODE_POS = 123456789L;

    private EventScheduler<Object> scheduler;
    private PowerProtectionRuntime runtime;

    /**
     * The runtime instance field is private with no setter (bootstrap() needs the
     * NeoForge bus), so the test installs its own runtime reflectively — this also
     * proves registerBay/unregisterBay forward to the live solver.
     */
    @BeforeEach
    void setUp() throws Exception {
        scheduler = new EventScheduler<>();
        runtime = new PowerProtectionRuntime(scheduler);
        java.lang.reflect.Field field = PowerProtectionRuntime.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, runtime);
    }

    @AfterEach
    void tearDown() throws Exception {
        // Reset the static bay registry and instance so tests stay isolated.
        PowerProtectionRuntime.unregisterBay(NODE_POS);
        java.lang.reflect.Field field = PowerProtectionRuntime.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, null);
    }

    /** Minimal stub block entity exposing only the pure-Java bay state + load. */
    private static final class StubSwitchboard extends SwitchboardBlockEntity {
        private final CabinetBayState bay;
        private long loadWatts;

        StubSwitchboard(CabinetBayState bay) {
            // 4-arg constructor: avoids tierOf(state) which would dereference a null state.
            // BlockEntity's constructor requires a non-null BlockPos (worldPosition.immutable())
            // and validates type.isValidBlockState(state), so we pass the real switchboard
            // block/state/type from the registry (DeferredHolder.get() is safe in tests).
            net.minecraft.world.level.block.entity.BlockEntityType<?> beType =
                    de.mts.syscore.power.registry.PowerBlocks.SWITCHBOARD_BE.get();
            net.minecraft.world.level.block.Block block =
                    de.mts.syscore.power.registry.PowerBlocks.SWITCHBOARDS.values()
                            .iterator().next().get();
            super(beType,
                    net.minecraft.core.BlockPos.ZERO,
                    block.defaultBlockState(),
                    bay.tier());
            this.bay = bay;
        }

        @Override
        public CabinetBayState bay() {
            return bay;
        }

        @Override
        public long maxRatedWatts() {
            return 10_000L;
        }

        @Override
        public long currentLoadWatts() {
            return loadWatts;
        }

        void setLoadWatts(long watts) {
            this.loadWatts = watts;
        }
    }

    private static StubSwitchboard newBay(UflsPriority priority, long wattTripLimit) {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(priority);
        bay.setWattTripLimit(wattTripLimit);
        return new StubSwitchboard(bay);
    }

    // ------------------------------------------------------------------
    // Registration wiring
    // ------------------------------------------------------------------

    @Test
    void registerBayRegistersWithMiddlewareAndUfls() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);

        assertNotNull(runtime.instance(), "runtime instance must exist for the test");
        BreakerMiddleware.MonitoredBay monitored =
                runtime.solver().breakerMiddleware().monitored(NODE_POS);
        assertNotNull(monitored,
                "registerBay MUST hand the bay to BreakerMiddleware.monitor(...) — "
                        + "otherwise overload trips never fire (in-game bug)");
        assertSame(be.bay(), monitored.bay());
        assertEquals(10_000L, monitored.maxRatedWatts());
        assertEquals(1, runtime.solver().uflsController().registeredCount(),
                "registerBay MUST register the bay with UflsController.register(...)");

        // Re-registering must not create duplicates.
        PowerProtectionRuntime.registerBay(NODE_POS, be);
        assertEquals(1, runtime.solver().breakerMiddleware().monitoredCount());
        assertEquals(1, runtime.solver().uflsController().registeredCount());
    }

    @Test
    void unregisterBayRemovesFromMiddlewareAndUfls() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);
        assertNotNull(runtime.solver().breakerMiddleware().monitored(NODE_POS));

        PowerProtectionRuntime.unregisterBay(NODE_POS);

        assertNull(runtime.solver().breakerMiddleware().monitored(NODE_POS),
                "unregisterBay MUST unmonitor the bay");
        assertEquals(0, runtime.solver().uflsController().registeredCount(),
                "unregisterBay MUST unregister the bay from UflsController");
    }

    // ------------------------------------------------------------------
    // The actual in-game bug: registered bays must really trip
    // ------------------------------------------------------------------

    @Test
    void onServerTickTripsRegisteredBayOnOverload() {
        StubSwitchboard be = newBay(UflsPriority.NONE, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);

        // Sanity: bay starts un-tripped.
        assertEquals(BreakerPosition.OPEN, be.bay().breakerPosition());

        // Overload: load above the trip limit -> delayed overload trip scheduled.
        be.setLoadWatts(6_000L);
        runtime.onServerTick(1L);
        assertEquals(BreakerPosition.OPEN, be.bay().breakerPosition(),
                "Overload schedules a DELAYED trip (OVERLOAD_TRIP_DELAY_TICKS), "
                        + "it must not trip instantly");

        // After the delay elapsed, the due overload trip fires.
        runtime.onServerTick(BreakerMiddleware.OVERLOAD_TRIP_DELAY_TICKS + 1L);
        assertEquals(BreakerPosition.TRIPPED, be.bay().breakerPosition(),
                "A bay registered via registerBay MUST really trip on sustained "
                        + "overload through the server-tick pass (in-game bug)");
    }

    @Test
    void tickTripsRegisteredBayInstantlyOnArcFlash() {
        StubSwitchboard be = newBay(UflsPriority.NONE, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);

        // Load above maxRatedWatts -> immediate arc-flash trip, no delay.
        be.setLoadWatts(10_001L);
        runtime.onServerTick(1L);

        assertEquals(BreakerPosition.TRIPPED, be.bay().breakerPosition(),
                "Load above maxRatedWatts must trip the bay immediately (arc flash)");
    }

    @Test
    void tickShedsRegisteredBayOnUnderFrequency() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);

        // Under-frequency below the P3 threshold (49.0 Hz) -> UFLS shed trips the bay.
        // The frequency is fed via the static grid-frequency hook (what the platform
        // solver publishes each tick); the runtime's tick() reads it as fallback source.
        de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity.setGridFrequencyHz(48.75);
        try {
            runtime.onServerTick(1L);
        } finally {
            de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity.setGridFrequencyHz(Double.NaN);
        }

        assertEquals(BreakerPosition.TRIPPED, be.bay().breakerPosition(),
                "A bay registered via registerBay MUST be shed (tripped) by the UFLS "
                        + "evaluation on under-frequency (in-game bug: never registered)");
    }

    @Test
    void tickKeepsHealthyBayClosed() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(NODE_POS, be);
        be.bay().closeBreaker();

        // Healthy: nominal frequency, load below the trip limit.
        runtime.tick(1L, List.of(new GridProtectionSolver.LoadSample(NODE_POS, 4_000L)));

        assertTrue(be.bay().breakerPosition() != BreakerPosition.TRIPPED,
                "A healthy bay must not be tripped");
    }
}