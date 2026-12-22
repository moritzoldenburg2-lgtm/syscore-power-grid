package de.mts.syscore.power.platform.network;

/** Identifies which renewable energy block an open {@code RenewableMenu} / sync packet targets. */
public enum RenewableKind {
    SOLAR_PANEL(0),
    SMALL_WIND(1),
    LARGE_WIND(2);

    private final int id;

    RenewableKind(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public boolean isSolar() {
        return this == SOLAR_PANEL;
    }

    public boolean isWind() {
        return this == SMALL_WIND || this == LARGE_WIND;
    }

    public boolean isMultiblock() {
        return this == LARGE_WIND;
    }

    public static RenewableKind byId(int id) {
        for (RenewableKind k : values()) {
            if (k.id == id) {
                return k;
            }
        }
        return SOLAR_PANEL;
    }
}
