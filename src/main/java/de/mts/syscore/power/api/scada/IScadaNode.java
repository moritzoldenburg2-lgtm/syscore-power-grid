package de.mts.syscore.power.api.scada;

import de.mts.syscore.api.ApiStatus;

/** Pure-Java SCADA telemetry and remote-actuation contract. */
@ApiStatus.Stable
public interface IScadaNode {

    ScadaNodeSnapshot scadaSnapshot();

    ScadaCommandResult executeScadaCommand(ScadaCommand command);
}
