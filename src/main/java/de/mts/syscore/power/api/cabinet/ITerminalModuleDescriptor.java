package de.mts.syscore.power.api.cabinet;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.VoltageTier;

import java.util.Objects;

/**
 * Pure-Java descriptor of a terminal (DIN-rail / HV cassette) module installable in switchboard bays.
 */
@ApiStatus.Stable
public interface ITerminalModuleDescriptor {

    Key id();

    /** {@code false} for half-block LV cabinets (&lt;= 1 kV); {@code true} for full-block HV cabinets (&gt;= 20 kV). */
    boolean isHvClass();

    /** {@code true} when restricted to 230 V AC / exotic 48 V local systems. */
    boolean isLv230Only();

    default boolean canInstallIn(boolean hvCabinet, VoltageTier cabinetVoltage) {
        Objects.requireNonNull(cabinetVoltage, "cabinetVoltage");
        if (hvCabinet != isHvClass()) {
            return false;
        }
        if (hvCabinet == cabinetVoltage.isHalfBlockCabinetClass()) {
            return false;
        }
        if (isLv230Only()) {
            return cabinetVoltage == VoltageTier.AC_230V || cabinetVoltage == VoltageTier.EXOTIC_48V;
        }
        return true;
    }

    default String translationKey() {
        Key key = id();
        return "item." + key.namespace() + "." + key.path();
    }

    static ITerminalModuleDescriptor of(Key id, boolean hvClass, boolean lv230Only) {
        return new SimpleDescriptor(id, hvClass, lv230Only);
    }

    record SimpleDescriptor(Key id, boolean isHvClass, boolean isLv230Only) implements ITerminalModuleDescriptor {
        public SimpleDescriptor {
            Objects.requireNonNull(id, "id");
        }
    }
}
