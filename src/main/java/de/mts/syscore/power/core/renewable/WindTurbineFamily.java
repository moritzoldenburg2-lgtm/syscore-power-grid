package de.mts.syscore.power.core.renewable;

/** Supported wind turbine families. */
public enum WindTurbineFamily {
    SMALL_VERTICAL_1X3X1(false),
    LARGE_MULTIBLOCK(true);

    private final boolean multiblock;

    WindTurbineFamily(boolean multiblock) {
        this.multiblock = multiblock;
    }

    public boolean isMultiblock() {
        return multiblock;
    }
}
