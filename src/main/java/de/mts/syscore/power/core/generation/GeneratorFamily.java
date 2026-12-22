package de.mts.syscore.power.core.generation;

/** Supported rotating generation / inertia machine families. */
public enum GeneratorFamily {
    DIESEL_GENSET(false, false, true),
    SYNC_TURBINE(true, true, true),
    SYNCHRONOUS_CONDENSER(false, true, false);

    private final boolean multiblock;
    private final boolean hasSynchronoscope;
    private final boolean producesActivePower;

    GeneratorFamily(boolean multiblock, boolean hasSynchronoscope, boolean producesActivePower) {
        this.multiblock = multiblock;
        this.hasSynchronoscope = hasSynchronoscope;
        this.producesActivePower = producesActivePower;
    }

    public boolean isMultiblock() {
        return multiblock;
    }

    public boolean hasSynchronoscope() {
        return hasSynchronoscope;
    }

    public boolean producesActivePower() {
        return producesActivePower;
    }
}
