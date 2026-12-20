package de.mts.syscore.power.platform.cabinet.blockstate;

import de.mts.syscore.power.core.cabinet.ConnectedBusShape;
import net.minecraft.util.StringRepresentable;

/** BlockState wrapper for {@link ConnectedBusShape} (StringRepresentable bridge). */
public enum SwitchboardBusShape implements StringRepresentable {
    SINGLE,
    LEFT,
    CENTER,
    RIGHT;

    public ConnectedBusShape kernel() {
        return ConnectedBusShape.valueOf(name());
    }

    public static SwitchboardBusShape of(ConnectedBusShape shape) {
        return valueOf(shape.name());
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}