package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.key.Key;

/**
 * Marker contract for terminal (clamp) modules (pure Java). Platform items implement it
 * to bind their {@link TerminalModuleKind} or open {@link Key}.
 */
public interface ITerminalModule {

    /** The kind of this terminal module. */
    TerminalModuleKind kind();

    /** Open-registry key corresponding to this terminal module. */
    default Key moduleKey() {
        return kind().moduleKey();
    }
}