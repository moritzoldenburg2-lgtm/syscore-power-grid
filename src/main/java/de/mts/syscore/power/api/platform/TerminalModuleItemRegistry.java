package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.key.Key;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Maps open terminal module {@link Key}s to Minecraft {@link Item} suppliers so switchboards
 * can install, drop, and return external add-on clamps without hard-coded enum lookups.
 */
@ApiStatus.Stable
public final class TerminalModuleItemRegistry {

    private static final ConcurrentHashMap<Key, Supplier<? extends Item>> ITEMS = new ConcurrentHashMap<>();

    private TerminalModuleItemRegistry() {
    }

    public static void register(Key moduleKey, Supplier<? extends Item> itemSupplier) {
        Objects.requireNonNull(moduleKey, "moduleKey");
        Objects.requireNonNull(itemSupplier, "itemSupplier");
        ITEMS.put(moduleKey, itemSupplier);
    }

    public static Optional<Item> getItem(@Nullable Key moduleKey) {
        if (moduleKey == null) {
            return Optional.empty();
        }
        Supplier<? extends Item> supplier = ITEMS.get(moduleKey);
        if (supplier == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(supplier.get());
    }

    public static Optional<Key> findKeyForItem(@Nullable Item item) {
        if (item == null) {
            return Optional.empty();
        }
        if (item instanceof ITerminalModuleItem moduleItem) {
            Key k = moduleItem.moduleKey();
            if (k != null) {
                return Optional.of(k);
            }
        }
        for (Map.Entry<Key, Supplier<? extends Item>> entry : ITEMS.entrySet()) {
            Item candidate = entry.getValue().get();
            if (candidate == item) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }
}
