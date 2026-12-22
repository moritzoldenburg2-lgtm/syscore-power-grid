package de.mts.syscore.power.core.transformer;

import de.mts.syscore.api.tier.IPowerTier;

/** Mandatory cooling medium class per transformer power tier. */
public enum CoolingMediumRequirement {
    /** PT1..PT2: dry-type air-cooled transformer (no fluid required). */
    DRY_AIR("", false),
    /** PT3..PT6: mineral-oil immersed transformer requiring transformer_oil. */
    TRANSFORMER_OIL("syscore_power:transformer_oil", true),
    /** PT7..PT8: superconducting SF6/cryo transformer requiring sf6_gas. */
    SF6_CRYO("syscore_power:sf6_gas", true);

    private final String fluidId;
    private final boolean requiresFluid;

    CoolingMediumRequirement(String fluidId, boolean requiresFluid) {
        this.fluidId = fluidId;
        this.requiresFluid = requiresFluid;
    }

    public String fluidId() {
        return fluidId;
    }

    public boolean requiresFluid() {
        return requiresFluid;
    }

    public static CoolingMediumRequirement forTier(IPowerTier tier) {
        int lvl = tier.tierLevel();
        if (lvl <= 2) {
            return DRY_AIR;
        }
        if (lvl <= 6) {
            return TRANSFORMER_OIL;
        }
        return SF6_CRYO;
    }
}
