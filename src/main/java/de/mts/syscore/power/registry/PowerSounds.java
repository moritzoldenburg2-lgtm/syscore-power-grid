package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** Registered sound events for SysCore: Power &amp; Grid (backed by vanilla events in {@code sounds.json}). */
public final class PowerSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, SysCorePowerConstants.MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> BREAKER_CLICK_LV = register("breaker_click_lv");
    public static final DeferredHolder<SoundEvent, SoundEvent> BREAKER_CLUNK_HV = register("breaker_clunk_hv");
    public static final DeferredHolder<SoundEvent, SoundEvent> CABINET_DOOR_OPEN = register("cabinet_door_open");
    public static final DeferredHolder<SoundEvent, SoundEvent> CABINET_DOOR_CLOSE = register("cabinet_door_close");
    public static final DeferredHolder<SoundEvent, SoundEvent> LOTO_LOCK = register("loto_lock");
    public static final DeferredHolder<SoundEvent, SoundEvent> SYNC_ENGAGE_THUMP = register("sync_engage_thump");
    public static final DeferredHolder<SoundEvent, SoundEvent> ARC_FLASH_BANG = register("arc_flash_bang");
    public static final DeferredHolder<SoundEvent, SoundEvent> TRIP_ALARM = register("trip_alarm");
    public static final DeferredHolder<SoundEvent, SoundEvent> TRANSFORMER_HUM = register("transformer_hum");
    public static final DeferredHolder<SoundEvent, SoundEvent> CORONA_CRACKLE = register("corona_crackle");
    public static final DeferredHolder<SoundEvent, SoundEvent> GENERATOR_SPIN = register("generator_spin");
    public static final DeferredHolder<SoundEvent, SoundEvent> WIND_BLADE_WHOOSH = register("wind_blade_whoosh");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOLAR_INVERTER_HUM = register("solar_inverter_hum");

    public static final List<DeferredHolder<SoundEvent, SoundEvent>> ALL = List.of(
            BREAKER_CLICK_LV,
            BREAKER_CLUNK_HV,
            CABINET_DOOR_OPEN,
            CABINET_DOOR_CLOSE,
            LOTO_LOCK,
            SYNC_ENGAGE_THUMP,
            ARC_FLASH_BANG,
            TRIP_ALARM,
            TRANSFORMER_HUM,
            CORONA_CRACKLE,
            GENERATOR_SPIN,
            WIND_BLADE_WHOOSH,
            SOLAR_INVERTER_HUM
    );

    private PowerSounds() {
    }

    private static DeferredHolder<SoundEvent, SoundEvent> register(String path) {
        return SOUNDS.register(path, () ->
                SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, path)));
    }
}
