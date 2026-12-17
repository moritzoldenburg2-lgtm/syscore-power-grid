package de.mts.syscore.power.core.content;

/**
 * Pure description of a fluid or gas of the add-on.
 *
 * @param id          fluid id (also the still fluid registry path)
 * @param baseRgb     tint colour
 * @param temperatureK fluid temperature in kelvin
 * @param density     fluid density; negative for gases (they rise)
 * @param viscosity   fluid viscosity
 * @param gas         true for gases
 * @param molten      true for molten metals (uses the core molten textures)
 */
public record FluidSpec(String id, int baseRgb, int temperatureK, int density, int viscosity, boolean gas, boolean molten) {

    public String flowingId() {
        return id + "_flowing";
    }

    public String blockId() {
        return id + "_block";
    }

    public String bucketId() {
        return id + "_bucket";
    }
}
