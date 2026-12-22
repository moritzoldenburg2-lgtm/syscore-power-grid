package de.mts.syscore.power.core.transformer;

/** Operating mode of a multiblock power transformer. */
public enum TransformerMode {
    /** Allows power transfer in either direction between primary and secondary. */
    AUTO_BIDIRECTIONAL,
    /** Allows transfer only from lower nominal voltage to higher nominal voltage. */
    STEP_UP,
    /** Allows transfer only from higher nominal voltage to lower nominal voltage. */
    STEP_DOWN,
    /** Electrically isolated: no power transfer permitted. */
    ISOLATED
}
