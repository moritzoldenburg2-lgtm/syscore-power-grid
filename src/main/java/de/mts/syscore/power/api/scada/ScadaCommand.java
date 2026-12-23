package de.mts.syscore.power.api.scada;

import de.mts.syscore.api.ApiStatus;

/**
 * Sealed hierarchy of remote-control commands accepted by {@link IScadaNode#executeScadaCommand(ScadaCommand)}.
 *
 * <p>By safety invariant there is deliberately NO command to set or remove LOTO locks remotely;
 * LOTO is always a physical padlock operation performed on site.
 */
@ApiStatus.Stable
public sealed interface ScadaCommand permits
        ScadaCommand.SetBreaker,
        ScadaCommand.ResetLockout,
        ScadaCommand.SetWattLimit,
        ScadaCommand.SetTransformerMode,
        ScadaCommand.SetTransformerTap,
        ScadaCommand.SetConverterDirection,
        ScadaCommand.SetGeneratorRun,
        ScadaCommand.SetGeneratorCouple,
        ScadaCommand.SetGeneratorGovernor,
        ScadaCommand.SetStorageMode,
        ScadaCommand.SetRenewableEnabled,
        ScadaCommand.SetWindStormBrake {

    record SetBreaker(boolean closed) implements ScadaCommand {
    }

    record ResetLockout() implements ScadaCommand {
    }

    record SetWattLimit(long watts) implements ScadaCommand {
    }

    record SetTransformerMode(String modeName) implements ScadaCommand {
    }

    record SetTransformerTap(int tapOrdinal) implements ScadaCommand {
    }

    record SetConverterDirection(String directionName) implements ScadaCommand {
    }

    record SetGeneratorRun(boolean running) implements ScadaCommand {
    }

    record SetGeneratorCouple(boolean coupled) implements ScadaCommand {
    }

    record SetGeneratorGovernor(String governorName) implements ScadaCommand {
    }

    record SetStorageMode(String modeName) implements ScadaCommand {
    }

    record SetRenewableEnabled(boolean enabled) implements ScadaCommand {
    }

    record SetWindStormBrake(boolean enabled) implements ScadaCommand {
    }
}
