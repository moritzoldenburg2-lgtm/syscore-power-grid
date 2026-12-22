package de.mts.syscore.power.core.converter;

/** Operating direction of a bidirectional FE converter station. */
public enum ConverterDirection {
    /** Rectifier mode: draws watts from the SysCore grid and produces FE. */
    GRID_TO_FE,
    /** Inverter mode: consumes FE from the internal buffer and feeds watts to the SysCore grid. */
    FE_TO_GRID,
    /** Disabled standby mode: no conversion takes place. */
    STANDBY
}
