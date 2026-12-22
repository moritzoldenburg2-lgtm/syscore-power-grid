package de.mts.syscore.power.core.transformer;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;

import java.util.Objects;

/**
 * Immutable technical specification of a multiblock power transformer for one {@link IPowerTier}.
 */
public record TransformerSpec(
        IPowerTier tier,
        CoolingMediumRequirement cooling,
        double efficiency,
        int requiredFluidMb,
        int fluidCapacityMb,
        int minRadiators,
        int maxAllowedVolts
) {
    public TransformerSpec {
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(cooling, "cooling");
        if (efficiency <= 0.0 || efficiency > 1.0) {
            throw new IllegalArgumentException("efficiency must be in (0, 1], got " + efficiency);
        }
        if (requiredFluidMb < 0 || fluidCapacityMb < requiredFluidMb) {
            throw new IllegalArgumentException("invalid fluid bounds: " + requiredFluidMb + "/" + fluidCapacityMb);
        }
        if (minRadiators < 0) {
            throw new IllegalArgumentException("minRadiators must be >= 0");
        }
        if (maxAllowedVolts <= 0) {
            throw new IllegalArgumentException("maxAllowedVolts must be > 0");
        }
    }

    public boolean isBushingVoltageAllowed(VoltageTier voltage) {
        return voltage != null && !voltage.isExotic() && voltage.nominalVolts() <= maxAllowedVolts;
    }

    public static TransformerSpec of(IPowerTier tier) {
        Objects.requireNonNull(tier, "tier");
        return switch (tier.tierLevel()) {
            // PT1 allows 600 V on its secondary so a valid 230 V <-> 600 V non-exotic pair exists.
            case 1 -> new TransformerSpec(tier, CoolingMediumRequirement.DRY_AIR, 0.940, 0, 0, 2, 600);
            case 2 -> new TransformerSpec(tier, CoolingMediumRequirement.DRY_AIR, 0.955, 0, 0, 2, 600);
            case 3 -> new TransformerSpec(tier, CoolingMediumRequirement.TRANSFORMER_OIL, 0.968, 1_000, 4_000, 4, 1_000);
            case 4 -> new TransformerSpec(tier, CoolingMediumRequirement.TRANSFORMER_OIL, 0.975, 2_000, 8_000, 4, 20_000);
            case 5 -> new TransformerSpec(tier, CoolingMediumRequirement.TRANSFORMER_OIL, 0.982, 4_000, 12_000, 4, 20_000);
            case 6 -> new TransformerSpec(tier, CoolingMediumRequirement.TRANSFORMER_OIL, 0.988, 6_000, 16_000, 4, 110_000);
            case 7 -> new TransformerSpec(tier, CoolingMediumRequirement.SF6_CRYO, 0.995, 4_000, 16_000, 4, 380_000);
            case 8 -> new TransformerSpec(tier, CoolingMediumRequirement.SF6_CRYO, 0.998, 8_000, 32_000, 4, 380_000);
            default -> new TransformerSpec(tier, CoolingMediumRequirement.SF6_CRYO, 0.998,
                    8_000, 32_000, 4, tier.defaultVoltage().nominalVolts());
        };
    }
}
