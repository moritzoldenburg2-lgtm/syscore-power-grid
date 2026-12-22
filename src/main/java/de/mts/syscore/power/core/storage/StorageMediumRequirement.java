package de.mts.syscore.power.core.storage;

/** Electrolyte or cryogenic medium required by an energy storage system. */
public enum StorageMediumRequirement {
    SEALED_NONE(""),
    BATTERY_ACID("battery_acid"),
    LITHIUM_ELECTROLYTE("lithium_electrolyte"),
    SF6_CRYO("sf6_gas");

    private final String fluidPath;

    StorageMediumRequirement(String fluidPath) {
        this.fluidPath = fluidPath;
    }

    public String fluidPath() {
        return fluidPath;
    }

    public boolean isRequired() {
        return this != SEALED_NONE;
    }
}
