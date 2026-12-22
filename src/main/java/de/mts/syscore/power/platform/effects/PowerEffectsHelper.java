package de.mts.syscore.power.platform.effects;

import de.mts.syscore.power.registry.PowerSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * Dedicated-server-safe helper for event-driven industrial audio and proximity-culled particles.
 * Zero client imports: client configuration hooks may be injected optionally via
 * {@link #setParticlesEnabledSupplier(BooleanSupplier)}.
 */
public final class PowerEffectsHelper {

    public static final double DEFAULT_PROXIMITY_RADIUS = 32.0;

    private static volatile BooleanSupplier particlesEnabledSupplier = () -> true;

    private PowerEffectsHelper() {
    }

    public static void setParticlesEnabledSupplier(@Nullable BooleanSupplier supplier) {
        particlesEnabledSupplier = supplier != null ? supplier : () -> true;
    }

    public static boolean areParticlesEnabled() {
        try {
            return particlesEnabledSupplier.getAsBoolean();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public static boolean hasNearbyPlayer(@Nullable Level level, @Nullable BlockPos pos, double radius) {
        if (level == null || pos == null || level.isClientSide()) {
            return false;
        }
        double r2 = radius * radius;
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        for (Player player : level.players()) {
            if (player != null && player.distanceToSqr(cx, cy, cz) <= r2) {
                return true;
            }
        }
        return false;
    }

    public static void playBlockSound(@Nullable Level level, @Nullable BlockPos pos,
                                      @Nullable SoundEvent sound, float volume, float pitch) {
        if (level == null || pos == null || sound == null || level.isClientSide()) {
            return;
        }
        if (!level.isLoaded(pos)) {
            return;
        }
        level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch);
    }

    public static void playAmbientSound(@Nullable Level level, @Nullable BlockPos pos,
                                        @Nullable SoundEvent sound, float volume, float pitch) {
        if (!hasNearbyPlayer(level, pos, DEFAULT_PROXIMITY_RADIUS)) {
            return;
        }
        playBlockSound(level, pos, sound, volume, pitch);
    }

    public static void emitParticle(@Nullable ServerLevel level, @Nullable BlockPos pos,
                                    ParticleOptions particle, double dy, int count,
                                    double spreadX, double spreadY, double spreadZ, double speed) {
        if (level == null || pos == null || particle == null || !areParticlesEnabled()) {
            return;
        }
        if (!level.isLoaded(pos) || !hasNearbyPlayer(level, pos, DEFAULT_PROXIMITY_RADIUS)) {
            return;
        }
        level.sendParticles(particle, pos.getX() + 0.5, pos.getY() + dy, pos.getZ() + 0.5,
                count, spreadX, spreadY, spreadZ, speed);
    }

    public static void playBreakerToggle(@Nullable Level level, @Nullable BlockPos pos, boolean hv) {
        SoundEvent sound = hv ? PowerSounds.BREAKER_CLUNK_HV.get() : PowerSounds.BREAKER_CLICK_LV.get();
        playBlockSound(level, pos, sound, hv ? 0.65f : 0.45f, hv ? 0.85f : 1.05f);
    }

    public static void playDoorToggle(@Nullable Level level, @Nullable BlockPos pos, boolean opening) {
        SoundEvent sound = opening ? PowerSounds.CABINET_DOOR_OPEN.get() : PowerSounds.CABINET_DOOR_CLOSE.get();
        playBlockSound(level, pos, sound, 0.5f, 1.0f);
    }

    public static void playLotoLatch(@Nullable Level level, @Nullable BlockPos pos, boolean locked) {
        playBlockSound(level, pos, PowerSounds.LOTO_LOCK.get(), 0.5f, locked ? 0.9f : 1.15f);
    }

    public static void playSyncEngage(@Nullable Level level, @Nullable BlockPos pos) {
        playBlockSound(level, pos, PowerSounds.SYNC_ENGAGE_THUMP.get(), 0.7f, 0.72f);
    }

    public static void playTripAlarm(@Nullable Level level, @Nullable BlockPos pos) {
        playBlockSound(level, pos, PowerSounds.TRIP_ALARM.get(), 0.6f, 0.82f);
    }

    public static void playArcFlashWithSparks(@Nullable Level level, @Nullable BlockPos pos) {
        playBlockSound(level, pos, PowerSounds.ARC_FLASH_BANG.get(), 0.85f, 0.95f);
        if (level instanceof ServerLevel sl) {
            emitParticle(sl, pos, ParticleTypes.ELECTRIC_SPARK, 0.75, 8, 0.35, 0.35, 0.35, 0.12);
        }
    }

    public static void emitCoronaSparks(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        emitParticle(level, pos, ParticleTypes.ELECTRIC_SPARK, 0.95, 2, 0.18, 0.12, 0.18, 0.04);
        playAmbientSound(level, pos, PowerSounds.CORONA_CRACKLE.get(), 0.25f, 1.35f);
    }

    public static void emitThermalSmoke(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        emitParticle(level, pos, ParticleTypes.SMOKE, 1.05, 2, 0.25, 0.12, 0.25, 0.02);
    }

    public static void emitExhaustSmoke(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        emitParticle(level, pos, ParticleTypes.CAMPFIRE_COSY_SMOKE, 1.15, 1, 0.12, 0.08, 0.12, 0.025);
    }

    public static void emitSteamPlume(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        emitParticle(level, pos, ParticleTypes.CLOUD, 1.2, 2, 0.25, 0.15, 0.25, 0.02);
    }

    public static void emitCryoMist(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        emitParticle(level, pos, ParticleTypes.SNOWFLAKE, 1.1, 2, 0.3, 0.2, 0.3, 0.01);
    }
}
