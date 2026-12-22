package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Formats {@link LockoutReason} values using localized lang entries with a safe key-path fallback. */
final class HmiLockoutFormatter {

    private HmiLockoutFormatter() {
    }

    static String format(@Nullable LockoutReason reason) {
        if (reason == null || reason == LockoutReason.NONE) {
            return "";
        }
        String key = "lockout." + reason.key().namespace() + "." + reason.key().path();
        String translated = Component.translatable(key).getString();
        return key.equals(translated) ? reason.key().path() : translated;
    }
}
