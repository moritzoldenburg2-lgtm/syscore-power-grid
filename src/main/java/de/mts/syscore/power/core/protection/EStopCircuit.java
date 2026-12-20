package de.mts.syscore.power.core.protection;

import de.mts.syscore.api.NodePos;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Emergency stop circuit (pure Java).
 *
 * <p>Manages coupled switch zones keyed by {@link NodePos}. Triggering a zone immediately
 * sets every coupled bay to {@link de.mts.syscore.power.core.cabinet.BreakerPosition#TRIPPED}
 * with {@link PowerGridLockouts#E_STOP}.
 */
public final class EStopCircuit {

    /** One coupled zone: an E-Stop pillar node and its switch nodes. */
    public static final class Zone {

        private final NodePos pillar;
        private final Set<NodePos> switches = new LinkedHashSet<>();
        private final Map<NodePos, CabinetBayState> bays = new HashMap<>();

        public Zone(NodePos pillar) {
            this.pillar = Objects.requireNonNull(pillar, "pillar");
        }

        public NodePos pillar() {
            return pillar;
        }

        /** Couples a switch node (with optional bay state) into this zone. */
        public void couple(NodePos switchNode, CabinetBayState bay) {
            switches.add(Objects.requireNonNull(switchNode, "switchNode"));
            if (bay != null) {
                bays.put(switchNode, bay);
            }
        }

        /** Removes a switch node from this zone. */
        public void decouple(NodePos switchNode) {
            switches.remove(switchNode);
            bays.remove(switchNode);
        }

        public Set<NodePos> switches() {
            return Collections.unmodifiableSet(switches);
        }

        public CabinetBayState bay(NodePos switchNode) {
            return bays.get(switchNode);
        }
    }

    private final Map<NodePos, Zone> zones = new HashMap<>();

    /** Creates (or returns) the zone of an E-Stop pillar. */
    public Zone zoneOf(NodePos pillar) {
        return zones.computeIfAbsent(Objects.requireNonNull(pillar, "pillar"), Zone::new);
    }

    /** Couples a switch node into the zone of the given pillar. */
    public void couple(NodePos pillar, NodePos switchNode, CabinetBayState bay) {
        zoneOf(pillar).couple(switchNode, bay);
    }

    /** Removes a switch node from all zones. */
    public void decouple(NodePos switchNode) {
        for (Zone zone : zones.values()) {
            zone.decouple(switchNode);
        }
    }

    public int zoneCount() {
        return zones.size();
    }

    /**
     * Triggers the E-Stop of a pillar: every coupled bay is tripped immediately with
     * {@link PowerGridLockouts#E_STOP}.
     *
     * @return the number of bays tripped
     */
    public int trigger(NodePos pillar) {
        Zone zone = zones.get(Objects.requireNonNull(pillar, "pillar"));
        if (zone == null) {
            return 0;
        }
        int tripped = 0;
        for (CabinetBayState bay : zone.bays.values()) {
            bay.tripBreaker();
            bay.applyLockout(PowerGridLockouts.E_STOP);
            tripped++;
        }
        return tripped;
    }

    /** Resets all zones (maintenance action after an E-Stop). */
    public void resetAll() {
        zones.clear();
    }
}