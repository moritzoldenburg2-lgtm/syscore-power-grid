package de.mts.syscore.power.core.cable;

import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;

import java.util.Objects;

/**
 * Normalised specification of one cable of a grid level (pure Java).
 *
 * @param id                 item path inside the add-on namespace (e.g. {@code power_cable_600v})
 * @param voltage            nominal voltage level of the cable
 * @param tier               power tier the cable is rated for; {@code maxWatts} equals the tier's nominal power
 * @param maxWatts           continuous rating in watts
 * @param lossPerBlock       fractional power loss per block of length (0..1)
 * @param renderColorRgb     jacket colour (RGB, no alpha)
 * @param heavyDoubleStripe  heavy variants render with a double stripe
 */
public record PowerCableDefinition(String id, VoltageTier voltage, IPowerTier tier, long maxWatts,
                                   double lossPerBlock, int renderColorRgb, boolean heavyDoubleStripe) {

    public PowerCableDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(voltage, "voltage");
        Objects.requireNonNull(tier, "tier");
        if (maxWatts <= 0) {
            throw new IllegalArgumentException("maxWatts must be > 0");
        }
        if (lossPerBlock < 0.0 || lossPerBlock >= 1.0) {
            throw new IllegalArgumentException("lossPerBlock must be in [0,1)");
        }
        if (renderColorRgb < 0 || renderColorRgb > 0xFFFFFF) {
            throw new IllegalArgumentException("renderColorRgb must be a 24 bit RGB value");
        }
    }

    /** Power delivered at the far end of a run of {@code blocks} blocks for {@code inputWatts} fed in. */
    public double deliveredWatts(double inputWatts, int blocks) {
        if (blocks < 0) {
            throw new IllegalArgumentException("blocks must be >= 0");
        }
        return Math.max(0.0, inputWatts) * Math.pow(1.0 - lossPerBlock, blocks);
    }

    /** Power dissipated in the cable for a run of {@code blocks} blocks. */
    public double lossWatts(double inputWatts, int blocks) {
        return Math.max(0.0, inputWatts) - deliveredWatts(inputWatts, blocks);
    }

    /** Current in amperes for a single-phase equivalent load at the nominal voltage. */
    public double amps(double watts) {
        return watts / voltage.nominalVolts();
    }

    public boolean isOverloaded(double watts) {
        return watts > maxWatts;
    }
}
