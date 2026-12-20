package de.mts.syscore.power.platform.cabinet.blockstate;

import de.mts.syscore.power.core.cabinet.BreakerPosition;
import net.minecraft.util.StringRepresentable;

/** BlockState wrapper for {@link BreakerPosition} (StringRepresentable bridge). */
public enum SwitchboardBreakerPosition implements StringRepresentable {
    OPEN,
    CLOSED,
    TRIPPED;

    public BreakerPosition kernel() {
        return BreakerPosition.valueOf(name());
    }

    public static SwitchboardBreakerPosition of(BreakerPosition position) {
        return valueOf(position.name());
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}