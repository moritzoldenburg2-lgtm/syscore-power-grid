package de.mts.syscore.power.platform.protection;

import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.protection.BreakerMiddleware;
import de.mts.syscore.power.core.protection.GridProtectionSolver;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the platform protection runtime wiring (multi-dimension API).
 * <p>
 * The in-game bug was: bays registered via {@code PowerProtectionRuntime.registerBay}
 * were only collected as load samples but never handed to {@code BreakerMiddleware}
 * and {@code UflsController}, so a registered bay was NEVER tripped on overload or
 * under-frequency. These tests prove that a bay registered through the runtime is
 * really tripped by an {@code onServerTick}-driven pass (overload) and by the UFLS
 * evaluation (under-frequency).
 * </p>
 * <p>
 * The registry is now keyed by {@link ResourceKey}{@code <Level>} + packed node
 * position: bays in different dimensions with the SAME node position must live in
 * separate per-dimension solvers. Additionally, every trip must trigger exactly one
 * {@code markDirtyAndSync()} on the affected block entity (trip-sync diff after the
 * solver tick), so trips reach BlockState, DirtyIndex and open HMIs immediately.
 * </p>
 * <p>
 * No Minecraft world is instantiated: the runtime under test is driven directly via
 * its public {@link PowerProtectionRuntime#tick(long)} / {@code tickDimension(...)}
 * entry points with a plain {@link EventScheduler} — exactly what the NeoForge
 * server-tick listener does.
 * </p>
 */
class PowerProtectionRuntimeTest {

    /** Node position of the test bay (packed BlockPos.asLong()-style key). */
    private static final long NODE_POS = 123456789L;

    // NOTE: NOT using Level.OVERWORLD / Level.NETHER here — those ResourceKey
    // constants are initialized from the bootstrap class, which is not available
    // in plain JUnit tests (ExceptionInInitializerError). The runtime only needs
    // distinct, stable ResourceKey instances as map keys.
    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("syscore_test", "overworld"));
    private static final ResourceKey<Level> NETHER =
            ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("syscore_test", "nether"));

    private EventScheduler<Object> scheduler;
    private PowerProtectionRuntime runtime;

    /**
     * The runtime instance field is private with no setter (bootstrap() needs the
     * NeoForge bus), so the test installs its own runtime reflectively — this also
     * proves registerBay/unregisterBay forward to the live per-dimension solver.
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
        // Reset the static per-dimension registry and instance so tests stay isolated.
        java.lang.reflect.Field dims = PowerProtectionRuntime.class.getDeclaredField("DIMENSIONS");
        dims.setAccessible(true);
        @SuppressWarnings("unchecked")
        ConcurrentHashMap<ResourceKey<Level>, PowerProtectionRuntime.DimensionRuntime> map =
                (ConcurrentHashMap<ResourceKey<Level>, PowerProtectionRuntime.DimensionRuntime>) dims.get(null);
        map.clear();

        java.lang.reflect.Field field = PowerProtectionRuntime.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, null);
    }

    /** Minimal stub block entity exposing only the pure-Java bay state + load. */
    private static class StubSwitchboard extends SwitchboardBlockEntity {
        private final CabinetBayState bay;
        private long loadWatts;
        private int syncCount;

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

        /** Counts trip-sync calls instead of touching level/DirtyIndex (null in tests). */
        @Override
        public void markDirtyAndSync() {
            syncCount++;
        }

        void setLoadWatts(long watts) {
            this.loadWatts = watts;
        }

        int syncCount() {
            return syncCount;
        }
    }

    private static StubSwitchboard newBay(UflsPriority priority, long wattTripLimit) {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(priority);
        bay.setWattTripLimit(wattTripLimit);
        return new StubSwitchboard(bay);
    }

    // ------------------------------------------------------------------
    // Registration wiring (per dimension)
    // ------------------------------------------------------------------

    @Test
    void registerBayRegistersWithMiddlewareAndUfls() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);

        assertNotNull(PowerProtectionRuntime.instance(), "runtime instance must exist for the test");
        BreakerMiddleware.MonitoredBay monitored =
                runtime.solverOf(OVERWORLD).breakerMiddleware().monitored(NODE_POS);
        assertNotNull(monitored,
                "registerBay MUST hand the bay to BreakerMiddleware.monitor(...) — "
                        + "otherwise overload trips never fire (in-game bug)");
        assertSame(be.bay(), monitored.bay());
        assertEquals(10_000L, monitored.maxRatedWatts());
        assertEquals(1, runtime.solverOf(OVERWORLD).uflsController().registeredCount(),
                "registerBay MUST register the bay with UflsController.register(...)");

        // Re-registering must not create duplicates.
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);
        assertEquals(1, runtime.solverOf(OVERWORLD).breakerMiddleware().monitoredCount());
        assertEquals(1, runtime.solverOf(OVERWORLD).uflsController().registeredCount());
    }

    @Test
    void unregisterBayRemovesFromMiddlewareAndUfls() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);
        assertNotNull(runtime.solverOf(OVERWORLD).breakerMiddleware().monitored(NODE_POS));

        PowerProtectionRuntime.unregisterBay(OVERWORLD, NODE_POS);

        assertNull(runtime.solverOf(OVERWORLD).breakerMiddleware().monitored(NODE_POS),
                "unregisterBay MUST unmonitor the bay");
        assertEquals(0, runtime.solverOf(OVERWORLD).uflsController().registeredCount(),
                "unregisterBay MUST unregister the bay from UflsController");
    }

    // ------------------------------------------------------------------
    // The actual in-game bug: registered bays must really trip
    // ------------------------------------------------------------------

    @Test
    void onServerTickTripsRegisteredBayOnOverload() {
        StubSwitchboard be = newBay(UflsPriority.NONE, 5_000L);
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);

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
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);

        // Load above maxRatedWatts -> immediate arc-flash trip, no delay.
        be.setLoadWatts(10_001L);
        runtime.tick(1L);

        assertEquals(BreakerPosition.TRIPPED, be.bay().breakerPosition(),
                "Load above maxRatedWatts must trip the bay immediately (arc flash)");
    }

    @Test
    void tickShedsRegisteredBayOnUnderFrequency() {
        StubSwitchboard be = newBay(UflsPriority.P3, 5_000L);
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);

        // Under-frequency below the P3 threshold (49.0 Hz) -> UFLS shed trips the bay.
        // The frequency is fed via the static grid-frequency hook (what the platform
        // solver publishes each tick); the runtime's tick() reads it as fallback source.
        de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity.setGridFrequencyHz(48.75);
        try {
            runtime.tick(1L);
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
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);
        be.bay().closeBreaker();

        // Healthy: nominal frequency, load below the trip limit.
        runtime.tickDimension(OVERWORLD, 1L,
                List.of(new GridProtectionSolver.LoadSample(NODE_POS, 4_000L)));

        assertTrue(be.bay().breakerPosition() != BreakerPosition.TRIPPED,
                "A healthy bay must not be tripped");
    }

    // ------------------------------------------------------------------
    // Multi-dimension isolation + trip sync
    // ------------------------------------------------------------------

    @Test
    void multiDimIsolation() {
        StubSwitchboard overworldBay = newBay(UflsPriority.NONE, 5_000L);
        StubSwitchboard netherBay = newBay(UflsPriority.NONE, 5_000L);

        // SAME node position in two different dimensions must not collide.
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, overworldBay);
        PowerProtectionRuntime.registerBay(NETHER, NODE_POS, netherBay);

        GridProtectionSolver overworldSolver = runtime.solverOf(OVERWORLD);
        GridProtectionSolver netherSolver = runtime.solverOf(NETHER);
        assertNotSame(overworldSolver, netherSolver,
                "Each dimension MUST own a separate GridProtectionSolver instance");

        BreakerMiddleware.MonitoredBay monitoredOverworld =
                overworldSolver.breakerMiddleware().monitored(NODE_POS);
        BreakerMiddleware.MonitoredBay monitoredNether =
                netherSolver.breakerMiddleware().monitored(NODE_POS);
        assertNotNull(monitoredOverworld,
                "The OVERWORLD bay must be registered in the OVERWORLD solver");
        assertNotNull(monitoredNether,
                "The NETHER bay with the SAME node position must be registered "
                        + "independently in the NETHER solver");
        assertSame(overworldBay.bay(), monitoredOverworld.bay());
        assertSame(netherBay.bay(), monitoredNether.bay());

        // Unregistering one dimension must leave the other untouched.
        PowerProtectionRuntime.unregisterBay(OVERWORLD, NODE_POS);
        assertNull(overworldSolver.breakerMiddleware().monitored(NODE_POS),
                "unregisterBay(OVERWORLD) MUST remove only the OVERWORLD bay");
        assertNotNull(netherSolver.breakerMiddleware().monitored(NODE_POS),
                "unregisterBay(OVERWORLD) MUST NOT touch the NETHER bay");

        // A trip in one dimension must not affect the other.
        netherBay.setLoadWatts(10_001L); // above maxRatedWatts -> instant arc-flash trip
        runtime.tick(1L);
        assertEquals(BreakerPosition.TRIPPED, netherBay.bay().breakerPosition(),
                "The NETHER bay must trip on overload");
        assertTrue(overworldBay.bay().breakerPosition() != BreakerPosition.TRIPPED,
                "The OVERWORLD bay (already unregistered) must not be tripped by the NETHER pass");
    }

    @Test
    void tripSyncCallsMarkDirtyAndSync() {
        StubSwitchboard be = newBay(UflsPriority.NONE, 5_000L);
        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, be);

        // Overload: delayed trip fires after the delay elapsed.
        be.setLoadWatts(6_000L);
        runtime.onServerTick(1L);
        assertEquals(BreakerPosition.OPEN, be.bay().breakerPosition());
        assertEquals(0, be.syncCount(),
                "No sync may happen while the bay state is unchanged");

        runtime.onServerTick(BreakerMiddleware.OVERLOAD_TRIP_DELAY_TICKS + 1L);
        assertEquals(BreakerPosition.TRIPPED, be.bay().breakerPosition());
        assertTrue(be.syncCount() >= 1,
                "The trip-sync diff after solver.tick MUST call markDirtyAndSync() at "
                        + "least once when (breakerPosition, lockoutReason) changed — "
                        + "otherwise trips never reach BlockState/DirtyIndex/open HMIs");

        // A further tick without state change must NOT re-sync the bay.
        int syncsAfterTrip = be.syncCount();
        runtime.onServerTick(BreakerMiddleware.OVERLOAD_TRIP_DELAY_TICKS + 2L);
        assertEquals(syncsAfterTrip, be.syncCount(),
                "markDirtyAndSync() must only fire on an actual state change (diff-based)");
    }

    @Test
    void multiDimDelayedOverloadDoesNotCancelAcrossDimensions() {
        StubSwitchboard overworldBay = newBay(UflsPriority.NONE, 5_000L);
        StubSwitchboard netherBay = newBay(UflsPriority.NONE, 5_000L);
        overworldBay.bay().closeBreaker();
        netherBay.bay().closeBreaker();

        PowerProtectionRuntime.registerBay(OVERWORLD, NODE_POS, overworldBay);
        PowerProtectionRuntime.registerBay(NETHER, NODE_POS, netherBay);

        overworldBay.setLoadWatts(6_000L); // > 5000 W -> schedules delayed overload trip
        netherBay.setLoadWatts(1_000L);    // <= 5000 W -> healthy, must NOT cancel OVERWORLD

        runtime.onServerTick(1L);
        assertEquals(BreakerPosition.CLOSED, overworldBay.bay().breakerPosition(),
                "Overworld bay must not trip instantly");
        assertEquals(BreakerPosition.CLOSED, netherBay.bay().breakerPosition(),
                "Nether bay must stay closed");

        runtime.onServerTick(BreakerMiddleware.OVERLOAD_TRIP_DELAY_TICKS + 1L);
        assertEquals(BreakerPosition.TRIPPED, overworldBay.bay().breakerPosition(),
                "Overworld bay MUST trip after overload delay despite healthy Nether bay at same NODE_POS");
        assertEquals(BreakerPosition.CLOSED, netherBay.bay().breakerPosition(),
                "Nether bay MUST remain closed and unaffected by Overworld overload");
    }
}