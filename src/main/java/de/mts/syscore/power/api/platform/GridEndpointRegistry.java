package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.power.DirtyIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Thread-safe, dimension-isolated registry for external add-on power endpoint positions.
 * Downstream BlockEntities call {@link #register(Level, BlockPos)} in {@code onLoad()} and
 * {@link #unregister(Level, BlockPos)} in {@code setRemoved()} to participate in the grid solver
 * with zero per-tick world scanning.
 */
@ApiStatus.Stable
public final class GridEndpointRegistry {

    private static final ConcurrentHashMap<ResourceKey<Level>, Set<BlockPos>> ENDPOINTS =
            new ConcurrentHashMap<>();

    private static volatile Consumer<ResourceKey<Level>> dimensionActivationHook = dim -> {
    };

    private GridEndpointRegistry() {
    }

    /** Internal runtime hook invoked whenever an endpoint registers in a dimension. */
    public static void setDimensionActivationHook(@Nullable Consumer<ResourceKey<Level>> hook) {
        dimensionActivationHook = hook != null ? hook : dim -> {
        };
    }

    /** Registers a server-side endpoint position and marks its dimension active and dirty. */
    public static void register(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null || level.isClientSide()) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        BlockPos imm = pos.immutable();
        ENDPOINTS.computeIfAbsent(dim, d -> ConcurrentHashMap.newKeySet()).add(imm);
        DirtyIndex.markDirty(level, imm);
        dimensionActivationHook.accept(dim);
    }

    /** Unregisters a server-side endpoint position and marks the topology dirty. */
    public static void unregister(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null || level.isClientSide()) {
            return;
        }
        Set<BlockPos> set = ENDPOINTS.get(level.dimension());
        if (set != null && set.remove(pos)) {
            DirtyIndex.markDirty(level, pos);
        }
    }

    /** Immutable snapshot of registered endpoint positions in the given dimension. */
    public static Set<BlockPos> registeredPositions(@Nullable ResourceKey<Level> dimension) {
        if (dimension == null) {
            return Set.of();
        }
        Set<BlockPos> set = ENDPOINTS.get(dimension);
        if (set == null || set.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(set);
    }

    /** Clears all registered endpoints (invoked on server stop). */
    public static void clearAll() {
        ENDPOINTS.clear();
    }
}
