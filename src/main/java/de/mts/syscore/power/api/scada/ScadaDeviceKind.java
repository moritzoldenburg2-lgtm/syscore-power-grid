package de.mts.syscore.power.api.scada;

import de.mts.syscore.api.ApiStatus;

/** Device category reported by {@link IScadaNode#scadaSnapshot()}. */
@ApiStatus.Stable
public enum ScadaDeviceKind {
    SWITCHBOARD,
    TRANSFORMER,
    FE_CONVERTER,
    GENERATOR,
    ENERGY_STORAGE,
    SOLAR_PANEL,
    WIND_TURBINE,
    CUSTOM
}
