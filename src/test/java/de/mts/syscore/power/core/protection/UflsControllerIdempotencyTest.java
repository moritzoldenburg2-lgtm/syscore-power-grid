package de.mts.syscore.power.core.protection;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests that UflsController.evaluate is idempotent: once a bay is shed,
 * a second evaluate() call at the same (or lower) frequency must NOT
 * trip the same bay again.
 */
class UflsControllerIdempotencyTest {

    @Test
    void evaluateIdempotentSingleBay() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long nodePos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(nodePos, bay));

        // First evaluation at 49.0 Hz — P4 sheds below 49.5 Hz.
        List<Long> shed1 = controller.evaluate(49.0, scheduler);
        assertEquals(1, shed1.size(), "First evaluation must shed exactly one bay");
        assertEquals(nodePos, shed1.get(0));

        // Bay must be tripped and locked out.
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertNotNull(bay.lockoutReason());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());

        // Second evaluation at the same frequency — must NOT shed again.
        List<Long> shed2 = controller.evaluate(49.0, scheduler);
        assertTrue(shed2.isEmpty(), "Second evaluation must not shed the already-shed bay");

        // Bay state unchanged.
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay.lockoutReason());
    }

    @Test
    void evaluateIdempotentMultipleBays() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos1 = 1L, pos2 = 2L;
        CabinetBayState bay1 = new CabinetBayState(1);
        bay1.setUflsPriority(UflsPriority.P4);
        CabinetBayState bay2 = new CabinetBayState(1);
        bay2.setUflsPriority(UflsPriority.P3);
        controller.register(new UflsController.UflsBay(pos1, bay1));
        controller.register(new UflsController.UflsBay(pos2, bay2));

        // First evaluation — both shed (P4 first, then P3) at 48.5 Hz.
        List<Long> shed1 = controller.evaluate(48.5, scheduler);
        assertEquals(2, shed1.size());

        // Second evaluation — neither should be shed again.
        List<Long> shed2 = controller.evaluate(48.5, scheduler);
        assertTrue(shed2.isEmpty(), "Second evaluation must not shed already-shed bays");

        // Both tripped and locked.
        assertEquals(BreakerPosition.TRIPPED, bay1.breakerPosition());
        assertEquals(BreakerPosition.TRIPPED, bay2.breakerPosition());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay1.lockoutReason());
        assertEquals(PowerGridLockouts.UFLS_SHED, bay2.lockoutReason());
    }

    @Test
    void evaluateDoesNotShedNonTrippableBay() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.NONE); // not UFLS-capable
        controller.register(new UflsController.UflsBay(pos, bay));

        List<Long> shed = controller.evaluate(49.0, scheduler);
        assertTrue(shed.isEmpty(), "NONE-priority bay must not be shed");
        assertEquals(BreakerPosition.OPEN, bay.breakerPosition());
        assertNull(bay.lockoutReason());
    }

    @Test
    void evaluateDoesNotShedAlreadyTrippedBay() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.P4);
        bay.tripBreaker(); // manually tripped before evaluation
        controller.register(new UflsController.UflsBay(pos, bay));

        List<Long> shed = controller.evaluate(49.0, scheduler);
        assertTrue(shed.isEmpty(), "Already tripped bay must not be shed again");
    }

    @Test
    void evaluateDoesNotShedBayWithActiveLockout() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.P4);
        bay.applyLockout(PowerGridLockouts.E_STOP); // already locked out
        controller.register(new UflsController.UflsBay(pos, bay));

        List<Long> shed = controller.evaluate(49.0, scheduler);
        assertTrue(shed.isEmpty(), "Bay with active lockout must not be shed again");
    }

    @Test
    void evaluateWithNaNFrequency() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(pos, bay));

        List<Long> shed = controller.evaluate(Double.NaN, scheduler);
        assertTrue(shed.isEmpty(), "NaN frequency must not shed any bay");
    }

    @Test
    void evaluateRecoveryDoesNotReshed() {
        EventScheduler<Object> scheduler = new EventScheduler<>();
        UflsController controller = new UflsController();

        long pos = 1L;
        CabinetBayState bay = new CabinetBayState(1);
        bay.setUflsPriority(UflsPriority.P4);
        controller.register(new UflsController.UflsBay(pos, bay));

        // First: shed at 49.0 Hz.
        List<Long> shed1 = controller.evaluate(49.0, scheduler);
        assertEquals(1, shed1.size());

        // Second: frequency recovers above threshold — nothing to shed.
        List<Long> shed2 = controller.evaluate(50.0, scheduler);
        assertTrue(shed2.isEmpty(), "Recovered frequency must not shed any bay");
    }
}
