package de.mts.syscore.power.compat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.BomEntry;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.InfoPageDescriptor;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MediaDescriptor;
import de.mts.syscore.power.compat.emi.SysCorePowerEmiBridge.MultiblockDescriptor;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Jade/JEI/EMI descriptor completeness (28 multiblocks, 5 media, 16 info pages),
 * exact BOM block totals, EN/DE translation parity, and zero emojis in compat strings.
 */
class Milestone4CompatAndLangTest {

    private static final Path LANG_EN = Path.of("src/main/resources/assets/syscore_power/lang/en_us.json");
    private static final Path LANG_DE = Path.of("src/main/resources/assets/syscore_power/lang/de_de.json");
    private static final Path EMPTY_STRUCT = Path.of("src/main/resources/data/syscore_power/structure/empty_16x16x16.nbt");

    @Test
    void all28Multiblocks5MediaAnd16InfoPagesExposed() {
        PowerGridLockouts.bootstrap();

        List<MultiblockDescriptor> multiblocks = SysCorePowerEmiBridge.collectAllMultiblocks();
        assertEquals(28, multiblocks.size(), "All 28 multiblock blueprints must be exposed");
        for (int i = 0; i < multiblocks.size(); i++) {
            MultiblockDescriptor desc = multiblocks.get(i);
            var bp = PowerMultiblockBlueprints.all().get(i);
            int bomSum = desc.bom().stream().mapToInt(BomEntry::count).sum();
            assertEquals(bp.pattern().getRequirements().size(), bomSum,
                    "BOM total must match pattern requirement count for " + desc.blueprintId());
            assertFalse(desc.controllerId().isBlank(), "Missing controller ID for " + desc.blueprintId());
            assertTrue(desc.bom().size() <= 12, "BOM must fit in 2x6 JEI grid for " + desc.blueprintId());
        }

        List<MediaDescriptor> media = SysCorePowerEmiBridge.collectAllMedia();
        assertEquals(5, media.size(), "Expected 5 grid media descriptors");
        for (MediaDescriptor m : media) {
            assertFalse(m.catalystItemIds().isEmpty(), "Media entry must have catalysts: " + m.id());
            assertTrue(m.minFillMb() > 0, "Media entry must have positive minFillMb: " + m.id());
        }

        List<InfoPageDescriptor> infoPages = SysCorePowerEmiBridge.collectAllInfoPages();
        assertEquals(16, infoPages.size(), "Expected 7 cables + 8 clamps + E-Stop pillar = 16 info pages");
    }

    @Test
    void jadeAndJeiLangKeysHaveEnDeParityAndNoEmojis() throws IOException {
        JsonObject en = JsonParser.parseString(Files.readString(LANG_EN)).getAsJsonObject();
        JsonObject de = JsonParser.parseString(Files.readString(LANG_DE)).getAsJsonObject();

        List<String> requiredPrefixes = List.of(
                "config.jade.plugin_syscore_power.",
                "jade.syscore_power.",
                "jei.syscore_power."
        );

        int count = 0;
        for (String key : en.keySet()) {
            if (requiredPrefixes.stream().anyMatch(key::startsWith)) {
                count++;
                assertTrue(de.has(key), "Missing DE translation for " + key);
                String enVal = en.get(key).getAsString();
                String deVal = de.get(key).getAsString();
                assertFalse(enVal.isBlank(), "Blank EN translation for " + key);
                assertFalse(deVal.isBlank(), "Blank DE translation for " + key);
                assertTrue(enVal.chars().allMatch(c -> c < 0x2000), "Non-ASCII/emoji in EN " + key + ": " + enVal);
                assertTrue(deVal.chars().allMatch(c -> c < 0x2000), "Non-ASCII/emoji in DE " + key + ": " + deVal);
            }
        }
        assertTrue(count >= 50, "Expected at least 50 Jade/JEI translation keys, found " + count);

        for (InfoPageDescriptor page : SysCorePowerEmiBridge.collectAllInfoPages()) {
            assertTrue(en.has(page.infoTranslationKey()), "Missing EN info key: " + page.infoTranslationKey());
            assertTrue(de.has(page.infoTranslationKey()), "Missing DE info key: " + page.infoTranslationKey());
        }
        for (MediaDescriptor m : SysCorePowerEmiBridge.collectAllMedia()) {
            assertTrue(en.has(m.machineGroupKey()), "Missing EN group key: " + m.machineGroupKey());
            assertTrue(en.has(m.roleKey()), "Missing EN role key: " + m.roleKey());
            assertTrue(en.has(m.lockoutKey()), "Missing EN lockout key: " + m.lockoutKey());
            assertTrue(de.has(m.lockoutKey()), "Missing DE lockout key: " + m.lockoutKey());
        }

        assertTrue(Files.exists(EMPTY_STRUCT) && Files.size(EMPTY_STRUCT) > 40,
                "GameTest structure template empty_16x16x16.nbt must exist and be non-empty");
    }
}
