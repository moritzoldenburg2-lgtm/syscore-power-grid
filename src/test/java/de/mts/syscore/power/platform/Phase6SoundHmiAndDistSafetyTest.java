package de.mts.syscore.power.platform;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.client.render.GeneratorKineticRenderer;
import de.mts.syscore.power.client.render.LargeWindTurbineRenderer;
import de.mts.syscore.power.client.render.SmallWindTurbineRenderer;
import de.mts.syscore.power.client.render.SwitchboardDoorRenderer;
import de.mts.syscore.power.client.screen.RenewableClientData;
import de.mts.syscore.power.client.screen.RenewableScreen;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.platform.network.RenewableKind;
import de.mts.syscore.power.registry.PowerSounds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Phase-6 soundscape parity, compact RenewableScreen telemetry (<= 8 lines),
 * BER view-distance culling budgets, and strict dedicated-server / API boundary hygiene.
 */
class Phase6SoundHmiAndDistSafetyTest {

    private static final Path SOUNDS_JSON = Path.of("src/main/resources/assets/syscore_power/sounds.json");
    private static final Path LANG_EN = Path.of("src/main/resources/assets/syscore_power/lang/en_us.json");
    private static final Path LANG_DE = Path.of("src/main/resources/assets/syscore_power/lang/de_de.json");
    private static final Path MAIN_SRC = Path.of("src/main/java/de/mts/syscore/power");

    @Test
    void soundsJsonMatchesRegistryAndSubtitlesHaveEnDeParity() throws IOException {
        PowerGridLockouts.bootstrap();
        assertEquals(13, PowerSounds.ALL.size(), "Expected exactly 13 registered sound events");

        JsonObject sounds = JsonParser.parseString(Files.readString(SOUNDS_JSON)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(LANG_EN)).getAsJsonObject();
        JsonObject de = JsonParser.parseString(Files.readString(LANG_DE)).getAsJsonObject();

        Set<String> expectedIds = new HashSet<>();
        for (var holder : PowerSounds.ALL) {
            expectedIds.add(holder.getId().getPath());
        }
        assertEquals(expectedIds, sounds.keySet(), "sounds.json keys must match PowerSounds.ALL exactly");

        for (String id : expectedIds) {
            JsonObject entry = sounds.getAsJsonObject(id);
            String subtitleKey = entry.get("subtitle").getAsString();
            assertEquals("subtitles.syscore_power." + id, subtitleKey);
            assertTrue(en.has(subtitleKey) && !en.get(subtitleKey).getAsString().isBlank(),
                    "Missing EN subtitle for " + id);
            assertTrue(de.has(subtitleKey) && !de.get(subtitleKey).getAsString().isBlank(),
                    "Missing DE subtitle for " + id);

            JsonArray arr = entry.getAsJsonArray("sounds");
            assertFalse(arr.isEmpty(), "Sound entry must list at least one sound: " + id);
            for (JsonElement sEl : arr) {
                JsonObject sObj = sEl.getAsJsonObject();
                assertEquals("event", sObj.get("type").getAsString(),
                        "Sound entry must delegate via type=event to avoid missing .ogg warnings: " + id);
                assertTrue(sObj.get("name").getAsString().startsWith("minecraft:"),
                        "Sound event must map to a vanilla minecraft:* event: " + id);
            }
        }
    }

    @Test
    void renewableScreenTelemetryNeverExceedsEightLines() {
        PowerGridLockouts.bootstrap();
        for (RenewableKind kind : RenewableKind.values()) {
            for (LockoutReason reason : List.of(
                    LockoutReason.NONE,
                    PowerGridLockouts.OVERSPEED_BRAKE,
                    PowerGridLockouts.ROTOR_OBSTRUCTED)) {
                RenewableClientData data = new RenewableClientData(
                        BlockPos.ZERO, kind, 3, 1_000,
                        true, true, true, false, true, reason != PowerGridLockouts.ROTOR_OBSTRUCTED,
                        96, 1.0, 14.0, 15.0, 22.0,
                        12_500.0, 10_000.0, 15_000L, 6.0, 1_000.0, 50.0,
                        reason, reason == LockoutReason.NONE ? PowerVisualState.ONLINE : PowerVisualState.LOCKOUT);
                List<String> lines = RenewableScreen.buildTelemetryLines(data);
                assertTrue(lines.size() <= 8,
                        "Expected <= 8 telemetry lines for " + kind + " / " + reason.key()
                                + " but got " + lines.size() + ": " + lines);
            }
        }
    }

    @Test
    void berViewDistancesMatchBudget() {
        assertEquals(96, LargeWindTurbineRenderer.VIEW_DISTANCE);
        assertEquals(48, SmallWindTurbineRenderer.VIEW_DISTANCE);
        assertEquals(32, GeneratorKineticRenderer.VIEW_DISTANCE);
        assertEquals(32, SwitchboardDoorRenderer.VIEW_DISTANCE);
    }

    @Test
    void architectureAndDedicatedServerBoundariesHold() throws IOException {
        try (Stream<Path> s = Files.walk(MAIN_SRC)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                String rel = MAIN_SRC.relativize(p).toString().replace('\\', '/');
                String raw = Files.readString(p);
                // Strip block/Javadoc and line comments so prose mentioning forbidden packages is ignored.
                String src = raw.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");

                assertFalse(src.contains("de.mts.syscore.core.") || src.contains("de.mts.syscore.platform."),
                        "Internal Core import forbidden in " + rel);

                if (rel.startsWith("core/")) {
                    assertFalse(src.contains("net.minecraft.") || src.contains("net.neoforged."),
                            "MC/NeoForge reference forbidden in pure core class " + rel);
                }

                if (rel.startsWith("platform/") || rel.startsWith("registry/") || rel.equals("SysCorePowerMod.java")) {
                    assertFalse(src.contains("net.minecraft.client.")
                                    || src.contains("net.neoforged.neoforge.client.")
                                    || src.contains("de.mts.syscore.power.client."),
                            "Client class leak forbidden in server/common file " + rel);
                }
            }
        }
    }
}
