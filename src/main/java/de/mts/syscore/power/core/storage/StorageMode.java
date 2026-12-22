package de.mts.syscore.power.core.storage;

/** Operating mode for energy storage blocks and multiblocks. */
public enum StorageMode {
    AUTO_BUFFER(true, true),
    CHARGE_ONLY(true, false),
    DISCHARGE_ONLY(false, true),
    STANDBY(false, false);

    private final boolean canCharge;
    private final boolean canDischarge;

    StorageMode(boolean canCharge, boolean canDischarge) {
        this.canCharge = canCharge;
        this.canDischarge = canDischarge;
    }

    public boolean canCharge() {
        return canCharge;
    }

    public boolean canDischarge() {
        return canDischarge;
    }

    public static StorageMode fromOrdinalSafe(int ordinal) {
        StorageMode[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : AUTO_BUFFER;
    }
}
