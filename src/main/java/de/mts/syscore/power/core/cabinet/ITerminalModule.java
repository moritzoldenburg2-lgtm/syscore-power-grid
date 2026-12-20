package de.mts.syscore.power.core.cabinet;

/**
 * Marker contract for terminal (clamp) modules (pure Java). Platform items implement it
 * to bind their {@link TerminalModuleKind}.
 */
public interface ITerminalModule {

    /** The kind of this terminal module. */
    TerminalModuleKind kind();
}