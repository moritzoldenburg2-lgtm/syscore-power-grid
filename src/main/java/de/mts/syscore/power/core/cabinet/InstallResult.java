package de.mts.syscore.power.core.cabinet;

/**
 * Distinguishable outcome of a terminal module (clamp) installation attempt.
 *
 * <p>Pure Java kernel type: no {@code net.minecraft.*} or {@code net.neoforged.*} imports,
 * safe for dedicated servers and unit tests. The platform layer maps each value to a
 * localized actionbar message and sound.
 */
public enum InstallResult {

    /** Module installed successfully. */
    OK,

    /** All slots are occupied ({@code 4/4}); remove a module first. */
    MODULE_FULL,

    /** The module's cabinet class does not match the target switchboard (LV vs. HV). */
    WRONG_CLASS,

    /** The module is restricted to specific voltage tiers (230 V / 48 V only). */
    WRONG_VOLTAGE;

    /** True when the installation succeeded. */
    public boolean isSuccess() {
        return this == OK;
    }
}