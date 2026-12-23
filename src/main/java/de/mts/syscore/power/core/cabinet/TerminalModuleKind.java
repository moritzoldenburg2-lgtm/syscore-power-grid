package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.api.cabinet.ITerminalModuleDescriptor;
import de.mts.syscore.power.api.cabinet.TerminalModuleRegistry;

import java.util.Objects;
import java.util.Optional;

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
    FEED_THROUGH_CLAMP(CabinetClass.HALF_BLOCK_LV, false, TerminalModuleRegistry.FEED_THROUGH_CLAMP),

    /** Breaker clamp with local overcurrent protection. */
    BREAKER_CLAMP(CabinetClass.HALF_BLOCK_LV, false, TerminalModuleRegistry.BREAKER_CLAMP),

    /** Metering clamp (current/voltage measurement). */
    METERING_CLAMP(CabinetClass.HALF_BLOCK_LV, false, TerminalModuleRegistry.METERING_CLAMP),

    /** IT/UPS feed clamp for the 230 V IT bridge. */
    IT_UPS_FEED_CLAMP(CabinetClass.HALF_BLOCK_LV, true, TerminalModuleRegistry.IT_UPS_FEED_CLAMP),

    /** Exotic 48 V DC converter clamp. */
    EXOTIC_48V_CONVERTER_CLAMP(CabinetClass.HALF_BLOCK_LV, true, TerminalModuleRegistry.EXOTIC_48V_CONVERTER_CLAMP),

    // ---- HV modules (>= 20 kV) ----

    /** HV feed-through clamp. */
    HV_FEED_THROUGH_CLAMP(CabinetClass.FULL_BLOCK_HV, false, TerminalModuleRegistry.HV_FEED_THROUGH_CLAMP),

    /** HV breaker clamp with UFLS priority P1..P4. */
    HV_BREAKER_CLAMP(CabinetClass.FULL_BLOCK_HV, false, TerminalModuleRegistry.HV_BREAKER_CLAMP),

    /** Isolator with LOTO padlock provision. */
    ISOLATOR_LOTO_CLAMP(CabinetClass.FULL_BLOCK_HV, false, TerminalModuleRegistry.ISOLATOR_LOTO_CLAMP);

    private final CabinetClass cabinetClass;
    private final boolean lv230Only;
    private final ITerminalModuleDescriptor descriptor;

    TerminalModuleKind(CabinetClass cabinetClass, boolean lv230Only, ITerminalModuleDescriptor descriptor) {
        this.cabinetClass = cabinetClass;
        this.lv230Only = lv230Only;
        this.descriptor = descriptor;
    }

    /** Stable open-registry key corresponding to this built-in kind. */
    public Key moduleKey() {
        return descriptor.id();
    }

    /** Open-registry descriptor corresponding to this built-in kind. */
    public ITerminalModuleDescriptor descriptor() {
        return descriptor;
    }

    /** Resolves a built-in {@link TerminalModuleKind} from an open-registry {@link Key}, if it matches one. */
    public static Optional<TerminalModuleKind> fromKey(Key key) {
        if (key == null) {
            return Optional.empty();
        }
        for (TerminalModuleKind kind : values()) {
            if (kind.descriptor.id().equals(key)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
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