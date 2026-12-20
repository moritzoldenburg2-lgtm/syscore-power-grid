package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.power.VoltageTier;

import java.util.Objects;

/**
 * Physical cabinet class of a switchboard bay (pure Java).
 *
 * <p>{@link #HALF_BLOCK_LV} covers all voltage tiers up to and including 1 kV
 * (0.5-block depth, flush with the back wall); {@link #FULL_BLOCK_HV} covers
 * everything from 20 kV upwards (full 1.0-block depth).
 */
public enum CabinetClass {

    /** 0.5-block LV cabinet, depth z = 8..16 in local orientation. */
    HALF_BLOCK_LV,

    /** Full 1.0-block HV cabinet, depth z = 0..16. */
    FULL_BLOCK_HV;

    /** Resolves the cabinet class from a voltage tier. */
    public static CabinetClass of(VoltageTier voltage) {
        Objects.requireNonNull(voltage, "voltage");
        return voltage.isHalfBlockCabinetClass() ? HALF_BLOCK_LV : FULL_BLOCK_HV;
    }

    /** True for voltage tiers that live in a half-block LV cabinet. */
    public boolean matches(VoltageTier voltage) {
        return of(voltage) == this;
    }
}