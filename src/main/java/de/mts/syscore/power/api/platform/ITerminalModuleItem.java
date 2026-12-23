package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.key.Key;

/**
 * Item contract for external add-on terminal modules registered in
 * {@link de.mts.syscore.power.api.cabinet.TerminalModuleRegistry}.
 */
@ApiStatus.Stable
public interface ITerminalModuleItem {

    Key moduleKey();
}
