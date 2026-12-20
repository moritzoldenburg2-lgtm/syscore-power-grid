package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.power.VoltageTier;

import java.util.Objects;

/**
 * Terminal (clamp) module kinds installable in switchboard bays (pure Java).
 *
 * <p>LV modules ({@code <= 1 kV}) fit {@link CabinetClass#HALF_BLOCK_LV} cabinets only;
 * HV modules ({@code >= 20 kV}) fit {@link CabinetClass#FULL_BLOCK_HV} cabinets only.
 * The IT/UPS feed clamp and the exotic 48 V converter clamp are additionally restricted
 * to the LV/230 V classes ({@link VoltageTier#AC_230V} and {@link VoltageTier#EXOTIC_48V}).
 */
public enum TerminalModuleKind {

    // ---- LV modules (<= 1 kV) ----

    /** Plain feed-through clamp. */
    FEED_THROUGH_CLAMP(CabinetClass.HALF_BLOCK_LV, false),

    /** Breaker clamp with local overcurrent protection. */
    BREAKER_CLAMP(CabinetClass.HALF_BLOCK_LV, false),

    /** Metering clamp (current/voltage measurement). */
    METERING_CLAMP(CabinetClass.HALF_BLOCK_LV, false),

    /** IT/UPS feed clamp for the 230 V IT bridge. */
    IT_UPS_FEED_CLAMP(CabinetClass.HALF_BLOCK_LV, true),

    /** Exotic 48 V DC converter clamp. */
    EXOTIC_48V_CONVERTER_CLAMP(CabinetClass.HALF_BLOCK_LV, true),

    // ---- HV modules (>= 20 kV) ----

    /** HV feed-through clamp. */
    HV_FEED_THROUGH_CLAMP(CabinetClass.FULL_BLOCK_HV, false),

    /** HV breaker clamp with UFLS priority P1..P4. */
    HV_BREAKER_CLAMP(CabinetClass.FULL_BLOCK_HV, false),

    /** Isolator with LOTO padlock provision. */
    ISOLATOR_LOTO_CLAMP(CabinetClass.FULL_BLOCK_HV, false);

    private final CabinetClass cabinetClass;
    private final boolean lv230Only;

    TerminalModuleKind(CabinetClass cabinetClass, boolean lv230Only) {
        this.cabinetClass = cabinetClass;
        this.lv230Only = lv230Only;
    }

    /** Cabinet class this module physically fits into. */
    public CabinetClass cabinetClass() {
        return cabinetClass;
    }

    /** True when the module is restricted to the LV/230 V classes (IT/UPS and exotic 48 V). */
    public boolean isLv230Only() {
        return lv230Only;
    }

    /** True for HV modules ({@code >= 20 kV}). */
    public boolean isHv() {
        return cabinetClass == CabinetClass.FULL_BLOCK_HV;
    }

    /** True for LV modules ({@code <= 1 kV}). */
    public boolean isLv() {
        return cabinetClass == CabinetClass.HALF_BLOCK_LV;
    }

    /**
     * Hard compatibility check: can this module be installed in a cabinet of the given
     * class and voltage tier?
     */
    public boolean canInstallIn(CabinetClass targetClass, VoltageTier voltage) {
        Objects.requireNonNull(targetClass, "targetClass");
        Objects.requireNonNull(voltage, "voltage");
        if (targetClass != cabinetClass) {
            return false;
        }
        if (lv230Only) {
            // IT/UPS feed and exotic 48 V converter clamps are primarily for the LV/230 V classes.
            return voltage == VoltageTier.AC_230V || voltage == VoltageTier.EXOTIC_48V;
        }
        return CabinetClass.of(voltage) == targetClass;
    }
}