package de.mts.syscore.power.core;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure-Java kernel tests for CabinetBayState semantics — no Minecraft imports.
 *
 * <p>Tests cover: module install/remove, breaker close/open/trip/reset, LOTO,
 * wattTripLimit-triggered trips, UFLS priority thresholds, and lockoutReason.
 */
class PowerGridProtectionTest {

    // ---- module installation ----

    @Test
    void installModuleFits() {
        CabinetBayState bay = new CabinetBayState(1); // PT1 → 600 V → HALF_BLOCK_LV
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertTrue(bay.installModule(TerminalModuleKind.BREAKER_CLAMP));
        assertEquals(2, bay.modules().size());
    }

    @Test
    void installModuleDuplicateFails() {
        CabinetBayState bay = new CabinetBayState(1);
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertFalse(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertEquals(1, bay.modules().size());
    }

    @Test
    void installModuleWrongClassFails() {
        CabinetBayState bay = new CabinetBayState(1); // LV
        assertFalse(bay.installModule(TerminalModuleKind.HV_FEED_THROUGH_CLAMP)); // HV
    }

    @Test
    void installModuleLv230OnlyFailsForHV() {
        CabinetBayState bay = new CabinetBayState(5); // PT5 → 20 kV → FULL_BLOCK_HV
        // IT_UPS_FEED_CLAMP requires AC_230V voltage tier, so it should fail for HV
        assertFalse(bay.installModule(TerminalModuleKind.IT_UPS_FEED_CLAMP));
    }

    @Test
    void removeModule() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP);
        assertTrue(bay.removeModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        assertFalse(bay.removeModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
    }

    // ---- breaker operations ----

    @Test
    void initialBreakerOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void closeBreakerSucceeds() {
        CabinetBayState bay = new CabinetBayState(1);
        assertTrue(bay.closeBreaker());
        assertEquals(BreakerPosition.CLOSED, bay.breakerPosition());
    }

    @Test
    void closeBreakerFailsUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.closeBreaker());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void closeBreakerFailsUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertFalse(bay.closeBreaker());
    }

    @Test
    void openBreakerAlwaysWorks() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.openBreaker();
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void tripBreakerAlwaysWorks() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    @Test
    void resetTripSucceeds() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        assertTrue(bay.resetTrip());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void resetTripFailsWhenNotTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        assertFalse(bay.resetTrip());
    }

    @Test
    void resetTripFailsUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.tripBreaker();
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.resetTrip());
    }

    // ---- conducting state ----

    @Test
    void isConductingClosedNoLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        assertTrue(bay.isConducting());
    }

    @Test
    void isConductingFalseWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseWhenTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.tripBreaker();
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.isConducting());
    }

    @Test
    void isConductingFalseUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertFalse(bay.isConducting());
    }

    // ---- LOTO ----

    @Test
    void setLotoLockedSetsBreakerOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        UUID actor = UUID.randomUUID();
        assertTrue(bay.setLotoLocked(true, actor));
        assertTrue(bay.isLotoLocked());
        assertEquals(actor, bay.lotoActorId());
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
    }

    @Test
    void setLotoClearsLock() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertTrue(bay.setLotoLocked(false, null));
        assertFalse(bay.isLotoLocked());
        assertNull(bay.lotoActorId());
    }

    // ---- door ----

    @Test
    void doorBlockingWhenClosed() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setDoorVariant(DoorVariant.SOLID);
        // Eine geschlossene Tuer blockiert das manuelle Schalten.
        assertTrue(bay.isDoorBlocking());
        bay.setDoorOpen(true);
        assertFalse(bay.isDoorBlocking());
    }

    @Test
    void doorNotBlockingWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setDoorVariant(DoorVariant.SOLID);
        bay.setDoorOpen(true);
        assertFalse(bay.isDoorBlocking());
    }

    // ---- visual state ----

    @Test
    void visualStateOnlineWhenClosed() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        assertEquals(PowerVisualState.ONLINE, bay.visualState());
    }

    @Test
    void visualStateOffWhenOpen() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(PowerVisualState.OFF, bay.visualState());
    }

    @Test
    void visualStateLockoutUnderLoto() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setLotoLocked(true, UUID.randomUUID());
        assertEquals(PowerVisualState.LOCKOUT, bay.visualState());
    }

    @Test
    void visualStateLockoutUnderLockout() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertEquals(PowerVisualState.LOCKOUT, bay.visualState());
    }

    // ---- wattTripLimit ----

    @Test
    void wattTripLimitDefault() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(bay.tier().nominalWatts(), bay.wattTripLimit());
    }

    @Test
    void setWattTripLimit() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setWattTripLimit(50000L);
        assertEquals(50000L, bay.wattTripLimit());
    }

    @Test
    void setWattTripLimitZeroThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(IllegalArgumentException.class, () -> bay.setWattTripLimit(0));
    }

    // ---- UFLS priority thresholds ----

    @Test
    void uflsP1ShedBelow48() {
        assertTrue(UflsPriority.P1.shouldShedAt(47.9));
        assertFalse(UflsPriority.P1.shouldShedAt(48.0));
    }

    @Test
    void uflsP2ShedBelow485() {
        assertTrue(UflsPriority.P2.shouldShedAt(48.4));
        assertFalse(UflsPriority.P2.shouldShedAt(48.5));
    }

    @Test
    void uflsP3ShedBelow49() {
        assertTrue(UflsPriority.P3.shouldShedAt(48.9));
        assertFalse(UflsPriority.P3.shouldShedAt(49.0));
    }

    @Test
    void uflsP4ShedBelow495() {
        assertTrue(UflsPriority.P4.shouldShedAt(49.4));
        assertFalse(UflsPriority.P4.shouldShedAt(49.5));
    }

    @Test
    void uflsNoneNeverSheds() {
        assertFalse(UflsPriority.NONE.shouldShedAt(0.0));
        assertFalse(UflsPriority.NONE.shouldShedAt(40.0));
        assertFalse(UflsPriority.NONE.shouldShedAt(50.0));
    }

    @Test
    void uflsSeverityOrder() {
        assertEquals(1, UflsPriority.P1.severity());
        assertEquals(2, UflsPriority.P2.severity());
        assertEquals(3, UflsPriority.P3.severity());
        assertEquals(4, UflsPriority.P4.severity());
        assertEquals(0, UflsPriority.NONE.severity());
    }

    // ---- lockoutReason ----

    @Test
    void applyLockoutSetsReasonAndTrips() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.closeBreaker();
        bay.applyLockout(PowerGridLockouts.E_STOP);
        assertEquals(PowerGridLockouts.E_STOP, bay.lockoutReason());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    @Test
    void clearLockoutClearsReasonButKeepsTripped() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertNotNull(bay.lockoutReason());
        bay.clearLockout();
        assertNull(bay.lockoutReason());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
    }

    // ---- role ----

    @Test
    void defaultRoleFeeder() {
        CabinetBayState bay = new CabinetBayState(1);
        assertEquals(CabinetRole.FEEDER, bay.role());
    }

    @Test
    void setRole() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setRole(CabinetRole.OUTGOING);
        assertEquals(CabinetRole.OUTGOING, bay.role());
    }

    // ---- null safety ----

    @Test
    void nullTierThrows() {
        assertThrows(NullPointerException.class, () -> new CabinetBayState((de.mts.syscore.api.tier.IPowerTier) null));
    }

    @Test
    void nullRoleThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setRole(null));
    }

    @Test
    void nullModuleThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.installModule(null));
    }

    @Test
    void nullUflsPriorityThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setUflsPriority(null));
    }

    @Test
    void nullDoorVariantThrows() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(NullPointerException.class, () -> bay.setDoorVariant(null));
    }

    // ---- tier level ----

    @Test
    void tierLevel() {
        CabinetBayState bay = new CabinetBayState(3);
        assertEquals(3, bay.tierLevel());
    }

    // ---- unmodifiable modules list ----

    @Test
    void modulesListUnmodifiable() {
        CabinetBayState bay = new CabinetBayState(1);
        assertThrows(UnsupportedOperationException.class, () -> bay.modules().add(TerminalModuleKind.FEED_THROUGH_CLAMP));
    }
}