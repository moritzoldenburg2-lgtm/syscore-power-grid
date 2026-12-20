package de.mts.syscore.power.platform.cabinet.blockstate;

import de.mts.syscore.power.core.cabinet.PowerVisualState;
import net.minecraft.util.StringRepresentable;

/** BlockState wrapper for {@link PowerVisualState} (StringRepresentable bridge). */
public enum SwitchboardVisualState implements StringRepresentable {
    OFF,
    IDLE,
    ONLINE,
    OVERLOAD,
    LOCKOUT;

    public PowerVisualState kernel() {
        return PowerVisualState.valueOf(name());
    }

    public static SwitchboardVisualState of(PowerVisualState state) {
        return valueOf(state.name());
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}