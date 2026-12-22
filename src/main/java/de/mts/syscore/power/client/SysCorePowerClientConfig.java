package de.mts.syscore.power.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-side configuration for SysCore: Power &amp; Grid ({@code syscore_power-client.toml}). */
public final class SysCorePowerClientConfig {

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLE_KINETIC_RENDERERS;
    public static final ModConfigSpec.BooleanValue ENABLE_DOOR_SWING_ANIMATION;
    public static final ModConfigSpec.BooleanValue ENABLE_INDUSTRIAL_PARTICLES;
    public static final ModConfigSpec.DoubleValue SOUNDSCAPE_VOLUME;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("visuals");
        ENABLE_KINETIC_RENDERERS = builder
                .comment("Enable distance-culled BER kinetic animations for wind turbines, sync turbines, and condensers.")
                .define("enableKineticRenderers", true);
        ENABLE_DOOR_SWING_ANIMATION = builder
                .comment("Enable smooth 5-tick swing animation on switchboard cabinet doors.")
                .define("enableDoorSwingAnimation", true);
        ENABLE_INDUSTRIAL_PARTICLES = builder
                .comment("Enable proximity-culled industrial particles (corona sparks, smoke, steam, cryo mist).")
                .define("enableIndustrialParticles", true);
        builder.pop();

        builder.push("audio");
        SOUNDSCAPE_VOLUME = builder
                .comment("Volume multiplier for SysCore: Power & Grid sound effects (0.0 = muted, 1.0 = full).")
                .defineInRange("soundscapeVolume", 0.75, 0.0, 1.0);
        builder.pop();

        SPEC = builder.build();
    }

    private SysCorePowerClientConfig() {
    }

    public static boolean kineticRenderersEnabled() {
        return !SPEC.isLoaded() || ENABLE_KINETIC_RENDERERS.get();
    }

    public static boolean doorSwingAnimationEnabled() {
        return !SPEC.isLoaded() || ENABLE_DOOR_SWING_ANIMATION.get();
    }

    public static boolean industrialParticlesEnabled() {
        return !SPEC.isLoaded() || ENABLE_INDUSTRIAL_PARTICLES.get();
    }

    public static double soundscapeVolume() {
        return SPEC.isLoaded() ? SOUNDSCAPE_VOLUME.get() : 0.75;
    }
}
