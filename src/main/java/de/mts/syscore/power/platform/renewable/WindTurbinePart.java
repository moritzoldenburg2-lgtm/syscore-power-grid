package de.mts.syscore.power.platform.renewable;

import net.minecraft.util.StringRepresentable;

/** Compound block segment of the 1x3x1 vertical small wind turbine. */
public enum WindTurbinePart implements StringRepresentable {
    BASE("base"),
    MAST("mast"),
    ROTOR("rotor");

    private final String serialized;

    WindTurbinePart(String serialized) {
        this.serialized = serialized;
    }

    @Override
    public String getSerializedName() {
        return serialized;
    }
}
