package de.mts.syscore.power.core.cable;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.PowerTiers;

import java.util.List;
import java.util.Optional;

/**
 * The cables contributed by Power &amp; Grid above the core's {@code syscore:power_cable_230v}: six grid levels
 * plus two heavy variants. There is no 120 V level and no 48 V distribution network.
 */
public final class PowerCableCatalog {

    /** Cable owned by {@code syscore-core}; referenced, never registered again by this add-on. */
    public static final String CORE_CABLE_230V_ID = "syscore:power_cable_230v";

    public static final PowerCableDefinition CABLE_600V = new PowerCableDefinition(
            "power_cable_600v", VoltageTier.AC_600V_3P, PowerTiers.PT2, 100_000L, 0.004, 0x3B9E9C, false);
    public static final PowerCableDefinition CABLE_1KV = new PowerCableDefinition(
            "power_cable_1kv", VoltageTier.LV_1KV, PowerTiers.PT3, 500_000L, 0.003, 0xD6A832, false);
    public static final PowerCableDefinition CABLE_20KV = new PowerCableDefinition(
            "power_cable_20kv", VoltageTier.MV_20KV, PowerTiers.PT4, 2_500_000L, 0.0015, 0xD96B27, false);
    public static final PowerCableDefinition CABLE_20KV_HEAVY = new PowerCableDefinition(
            "power_cable_20kv_heavy", VoltageTier.MV_20KV, PowerTiers.PT5, 12_000_000L, 0.001, 0xD96B27, true);
    public static final PowerCableDefinition CABLE_110KV = new PowerCableDefinition(
            "power_cable_110kv", VoltageTier.HV_110KV, PowerTiers.PT6, 60_000_000L, 0.0006, 0xC93B3B, false);
    public static final PowerCableDefinition CABLE_380KV = new PowerCableDefinition(
            "power_cable_380kv", VoltageTier.EHV_380KV, PowerTiers.PT7, 250_000_000L, 0.0003, 0xDDE5EE, false);
    public static final PowerCableDefinition CABLE_380KV_ULTRA = new PowerCableDefinition(
            "power_cable_380kv_ultra", VoltageTier.EHV_380KV, PowerTiers.PT8, 1_000_000_000L, 0.00002, 0xDDE5EE, true);

    private static final List<PowerCableDefinition> ALL = List.of(
            CABLE_600V, CABLE_1KV, CABLE_20KV, CABLE_20KV_HEAVY, CABLE_110KV, CABLE_380KV, CABLE_380KV_ULTRA);

    private PowerCableCatalog() {
    }

    public static List<PowerCableDefinition> all() {
        return ALL;
    }

    public static Optional<PowerCableDefinition> byId(String id) {
        return ALL.stream().filter(c -> c.id().equals(id)).findFirst();
    }
}
