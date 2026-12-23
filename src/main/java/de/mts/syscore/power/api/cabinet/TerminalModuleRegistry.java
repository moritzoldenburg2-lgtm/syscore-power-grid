package de.mts.syscore.power.api.cabinet;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.api.key.Key;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Open, thread-safe pure-Java registry for switchboard terminal modules.
 * Pre-registers all 8 built-in {@code syscore_power} clamps along with legacy enum name aliases.
 */
@ApiStatus.Stable
public final class TerminalModuleRegistry {

    public static final String POWER_NAMESPACE = "syscore_power";

    private static final ConcurrentHashMap<Key, ITerminalModuleDescriptor> BY_KEY = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Key> LEGACY_ALIASES = new ConcurrentHashMap<>();

    public static final ITerminalModuleDescriptor FEED_THROUGH_CLAMP =
            registerBuiltIn("feed_through_clamp", "FEED_THROUGH_CLAMP", false, false);
    public static final ITerminalModuleDescriptor BREAKER_CLAMP =
            registerBuiltIn("breaker_clamp", "BREAKER_CLAMP", false, false);
    public static final ITerminalModuleDescriptor METERING_CLAMP =
            registerBuiltIn("metering_clamp", "METERING_CLAMP", false, false);
    public static final ITerminalModuleDescriptor IT_UPS_FEED_CLAMP =
            registerBuiltIn("it_ups_feed_clamp", "IT_UPS_FEED_CLAMP", false, true);
    public static final ITerminalModuleDescriptor EXOTIC_48V_CONVERTER_CLAMP =
            registerBuiltIn("exotic_48v_converter_clamp", "EXOTIC_48V_CONVERTER_CLAMP", false, true);
    public static final ITerminalModuleDescriptor HV_FEED_THROUGH_CLAMP =
            registerBuiltIn("hv_feed_through_clamp", "HV_FEED_THROUGH_CLAMP", true, false);
    public static final ITerminalModuleDescriptor HV_BREAKER_CLAMP =
            registerBuiltIn("hv_breaker_clamp", "HV_BREAKER_CLAMP", true, false);
    public static final ITerminalModuleDescriptor ISOLATOR_LOTO_CLAMP =
            registerBuiltIn("isolator_loto_clamp", "ISOLATOR_LOTO_CLAMP", true, false);

    private TerminalModuleRegistry() {
    }

    private static ITerminalModuleDescriptor registerBuiltIn(
            String path, String legacyName, boolean hvClass, boolean lv230Only) {
        Key key = new Key(POWER_NAMESPACE, path);
        ITerminalModuleDescriptor desc = ITerminalModuleDescriptor.of(key, hvClass, lv230Only);
        register(desc);
        LEGACY_ALIASES.put(legacyName, key);
        return desc;
    }

    /**
     * Registers a terminal module descriptor. Idempotent for the exact same instance;
     * throws {@link IllegalArgumentException} if a different descriptor uses the same {@link Key}.
     */
    public static ITerminalModuleDescriptor register(ITerminalModuleDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Key key = Objects.requireNonNull(descriptor.id(), "descriptor.id()");
        ITerminalModuleDescriptor existing = BY_KEY.putIfAbsent(key, descriptor);
        if (existing != null && existing != descriptor) {
            throw new IllegalArgumentException("Duplicate terminal module registration for key: " + key);
        }
        return existing != null ? existing : descriptor;
    }

    public static Optional<ITerminalModuleDescriptor> get(Key id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_KEY.get(id));
    }

    /**
     * Resolves a canonical {@code namespace:path} wire id, a legacy enum name (e.g. {@code FEED_THROUGH_CLAMP}),
     * or a bare {@code syscore_power} path.
     */
    public static Optional<ITerminalModuleDescriptor> resolve(String wireOrLegacyId) {
        if (wireOrLegacyId == null || wireOrLegacyId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = wireOrLegacyId.trim();
        Key alias = LEGACY_ALIASES.get(trimmed);
        if (alias != null) {
            return get(alias);
        }
        alias = LEGACY_ALIASES.get(trimmed.toUpperCase(Locale.ROOT));
        if (alias != null) {
            return get(alias);
        }
        if (trimmed.indexOf(':') >= 0) {
            try {
                return get(Key.parse(trimmed));
            } catch (IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }
        try {
            return get(new Key(POWER_NAMESPACE, trimmed.toLowerCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    public static Collection<ITerminalModuleDescriptor> all() {
        return List.copyOf(BY_KEY.values());
    }
}
