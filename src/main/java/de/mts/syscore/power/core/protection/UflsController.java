package de.mts.syscore.power.core.protection;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.sched.EventScheduler;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Under-frequency load shedding controller (pure Java).
 *
 * <p>Evaluates the grid frequency (from {@code IGridFrequencyProvider.getGridFrequencyHz()}
 * on the platform side) and sheds bays in staged priority order:
 * {@code P4 < 49.5 Hz}, {@code P3 < 49.0 Hz}, {@code P2 < 48.5 Hz}, {@code P1 < 48.0 Hz},
 * each shed with {@link PowerGridLockouts#UFLS_SHED}.
 */
public final class UflsController {

    /** Scheduler event kind for UFLS shed actions. */
    public static final Key UFLS_SHED_KIND = new Key(PowerGridLockouts.NAMESPACE, "ufls_shed");

    /** One UFLS-capable bay. */
    public record UflsBay(long nodePos, CabinetBayState bay) {

        public UflsBay {
            Objects.requireNonNull(bay, "bay");
        }
    }

    private final List<UflsBay> bays = new ArrayList<>();

    /** Registers a UFLS-capable bay. */
    public void register(UflsBay entry) {
        bays.add(Objects.requireNonNull(entry, "entry"));
    }

    /** Removes all registrations of a node. */
    public void unregister(long nodePos) {
        bays.removeIf(b -> b.nodePos() == nodePos);
    }

    public int registeredCount() {
        return bays.size();
    }

    /**
     * Evaluates the grid frequency and sheds the lowest-priority bays first until the
     * frequency recovers above the next threshold or no candidate remains.
     *
     * @param frequencyHz current grid frequency in Hz
     * @return the node positions shed by this evaluation, in shed order
     */
    public List<Long> evaluate(double frequencyHz, EventScheduler<Object> scheduler) {
        List<Long> shed = new ArrayList<>();
        if (Double.isNaN(frequencyHz)) {
            return shed;
        }
        // Shed order: P4 (severity 4) first, then P3, P2, P1.
        // Only eligible bays: not already tripped, no active lockout, UFLS-capable.
        // This also makes evaluate() idempotent: a shed bay is tripped + locked out and
        // is filtered out on subsequent evaluations at the same frequency.
        List<UflsBay> candidates = bays.stream()
                .filter(b -> b.bay().breakerPosition() != BreakerPosition.TRIPPED)
                .filter(b -> b.bay().lockoutReason() == null)
                .filter(b -> b.bay().uflsPriority().severity() > 0)
                .sorted(Comparator.comparingInt((UflsBay b) -> b.bay().uflsPriority().severity()).reversed())
                .toList();
        for (UflsBay candidate : candidates) {
            UflsPriority priority = candidate.bay().uflsPriority();
            if (!priority.shouldShedAt(frequencyHz)) {
                // Sorted by severity: once this one is fine, all lower severities are too.
                break;
            }
            candidate.bay().tripBreaker();
            candidate.bay().applyLockout(PowerGridLockouts.UFLS_SHED);
            scheduler.cancel(candidate.nodePos(), 0, UFLS_SHED_KIND);
            shed.add(candidate.nodePos());
        }
        return shed;
    }
}