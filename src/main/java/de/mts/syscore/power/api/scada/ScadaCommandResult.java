package de.mts.syscore.power.api.scada;

import de.mts.syscore.api.ApiStatus;

/** Result code returned by {@link IScadaNode#executeScadaCommand(ScadaCommand)}. */
@ApiStatus.Stable
public enum ScadaCommandResult {
    APPLIED,
    REJECTED_LOTO_LOCKED,
    REJECTED_UNFORMED,
    REJECTED_ACTIVE_LOCKOUT,
    REJECTED_INVALID_ARGUMENT,
    UNSUPPORTED_COMMAND;

    public boolean isApplied() {
        return this == APPLIED;
    }
}
