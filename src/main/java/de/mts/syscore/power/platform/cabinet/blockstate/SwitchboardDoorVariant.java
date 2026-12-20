package de.mts.syscore.power.platform.cabinet.blockstate;

import de.mts.syscore.power.core.cabinet.DoorVariant;
import net.minecraft.util.StringRepresentable;

/** BlockState wrapper for {@link DoorVariant} (StringRepresentable bridge). */
public enum SwitchboardDoorVariant implements StringRepresentable {
    NONE,
    SOLID,
    WINDOWED;

    public DoorVariant kernel() {
        return DoorVariant.valueOf(name());
    }

    public static SwitchboardDoorVariant of(DoorVariant variant) {
        return valueOf(variant.name());
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}