package de.mts.syscore.power.core.storage;

/** Supported energy storage families. */
public enum StorageFamily {
    ONLINE_UPS_230V(false, false),
    EXOTIC_UPS_48V(false, true),
    CABINET_BATTERY(false, false),
    BESS_MULTIBLOCK(true, false),
    SMES_MULTIBLOCK(true, false);

    private final boolean multiblock;
    private final boolean localClampOnly;

    StorageFamily(boolean multiblock, boolean localClampOnly) {
        this.multiblock = multiblock;
        this.localClampOnly = localClampOnly;
    }

    public boolean isMultiblock() {
        return multiblock;
    }

    public boolean isLocalClampOnly() {
        return localClampOnly;
    }
}
