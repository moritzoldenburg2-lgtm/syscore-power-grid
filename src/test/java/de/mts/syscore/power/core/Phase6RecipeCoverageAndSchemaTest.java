package de.mts.syscore.power.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates every Phase-6 survival recipe JSON against the strict MC 26.1.2 schema,
 * checks 100% coverage over all client items in {@code assets/syscore_power/items/},
 * and cross-verifies {@code syscore:*} items and {@code #c:*} tags against {@code syscore-core-1.0.0.jar}.
 */
class Phase6RecipeCoverageAndSchemaTest {

    private static final Path RECIPE_DIR = Path.of("src/main/resources/data/syscore_power/recipe");
    private static final Path ITEMS_DIR = Path.of("src/main/resources/assets/syscore_power/items");
    private static final Path LOCAL_C_TAGS = Path.of("src/main/resources/data/c/tags/item");
    private static final Path CORE_JAR = Path.of(System.getProperty("user.home"),
            ".m2/repository/de/mts/syscore/syscore-core/1.0.0/syscore-core-1.0.0.jar");
    private static final Set<String> VALID_TYPES = Set.of(
            "minecraft:crafting_shaped",
            "minecraft:crafting_shapeless",
            "minecraft:smelting",
            "minecraft:blasting");
    private static final Set<String> STANDARD_EXTERNAL_TAGS = Set.of("glass_blocks", "glass_panes");

    private static void assertValidIngredientString(JsonElement el, String context,
                                                    Set<String> coreItems, Set<String> coreCTags,
                                                    Set<String> localCTags, Set<String> addonItems,
                                                    boolean coreJarPresent) {
        assertTrue(el.isJsonPrimitive() && el.getAsJsonPrimitive().isString(),
                "Legacy or non-string ingredient in " + context + ": " + el);
        String val = el.getAsString();
        assertFalse(val.isBlank(), "Blank ingredient in " + context);
        if (val.startsWith("#")) {
            String tag = val.substring(1);
            int colon = tag.indexOf(':');
            assertTrue(colon > 0 && colon < tag.length() - 1, "Invalid tag syntax in " + context + ": " + val);
            String ns = tag.substring(0, colon);
            String path = tag.substring(colon + 1);
            if ("c".equals(ns) && coreJarPresent) {
                assertTrue(coreCTags.contains(path) || localCTags.contains(path) || STANDARD_EXTERNAL_TAGS.contains(path),
                        "Missing #c: item tag referenced in " + context + ": " + val);
            }
        } else {
            int colon = val.indexOf(':');
            assertTrue(colon > 0 && colon < val.length() - 1, "Invalid item id syntax in " + context + ": " + val);
            String ns = val.substring(0, colon);
            String path = val.substring(colon + 1);
            if ("syscore_power".equals(ns)) {
                assertTrue(addonItems.contains(path), "Unknown syscore_power item in " + context + ": " + val);
            } else if ("syscore".equals(ns) && coreJarPresent) {
                assertTrue(coreItems.contains(path), "Unknown syscore-core item in " + context + ": " + val);
            }
        }
    }

    @Test
    void allRecipesFollowMc2612SchemaAndCoverAllAddonItems() throws IOException {
        assertTrue(Files.isDirectory(RECIPE_DIR), "Recipe directory must exist");
        assertTrue(Files.isDirectory(ITEMS_DIR), "Items directory must exist");

        Set<String> addonItems = new HashSet<>();
        try (Stream<Path> s = Files.list(ITEMS_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                String fn = p.getFileName().toString();
                addonItems.add(fn.substring(0, fn.length() - 5));
            }
        }
        assertFalse(addonItems.isEmpty(), "Expected add-on items to exist");

        Set<String> localCTags = new HashSet<>();
        if (Files.isDirectory(LOCAL_C_TAGS)) {
            try (Stream<Path> s = Files.walk(LOCAL_C_TAGS)) {
                for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                    String rel = LOCAL_C_TAGS.relativize(p).toString().replace('\\', '/');
                    localCTags.add(rel.substring(0, rel.length() - 5));
                }
            }
        }

        Set<String> coreItems = new HashSet<>();
        Set<String> coreCTags = new HashSet<>();
        boolean coreJarPresent = Files.isRegularFile(CORE_JAR);
        if (coreJarPresent) {
            try (ZipFile zip = new ZipFile(CORE_JAR.toFile())) {
                var entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.startsWith("assets/syscore/items/") && name.endsWith(".json")) {
                        coreItems.add(name.substring("assets/syscore/items/".length(), name.length() - 5));
                    } else if (name.startsWith("data/c/tags/item/") && name.endsWith(".json")) {
                        coreCTags.add(name.substring("data/c/tags/item/".length(), name.length() - 5));
                    }
                }
            }
        }

        List<Path> recipeFiles;
        try (Stream<Path> s = Files.list(RECIPE_DIR)) {
            recipeFiles = s.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(recipeFiles.size() >= addonItems.size(),
                "Expected at least one recipe per item (" + addonItems.size() + "), found " + recipeFiles.size());

        Set<String> produced = new HashSet<>();
        for (Path rf : recipeFiles) {
            String ctx = rf.getFileName().toString();
            JsonObject obj = JsonParser.parseString(Files.readString(rf)).getAsJsonObject();
            String type = obj.get("type").getAsString();
            assertTrue(VALID_TYPES.contains(type), "Unexpected recipe type in " + ctx + ": " + type);

            JsonObject result = obj.getAsJsonObject("result");
            assertNotNull(result, "Missing result object in " + ctx);
            String resultId = result.get("id").getAsString();
            assertTrue(resultId.contains(":"), "Result id must be namespaced in " + ctx + ": " + resultId);
            if (resultId.startsWith("syscore_power:")) {
                produced.add(resultId.substring("syscore_power:".length()));
            }

            if ("minecraft:crafting_shaped".equals(type)) {
                int count = result.get("count").getAsInt();
                assertTrue(count >= 1 && count <= 64, "Invalid count in " + ctx + ": " + count);
                JsonArray pattern = obj.getAsJsonArray("pattern");
                assertTrue(pattern.size() >= 1 && pattern.size() <= 3, "Pattern height out of range in " + ctx);
                int width = pattern.get(0).getAsString().length();
                assertTrue(width >= 1 && width <= 3, "Pattern width out of range in " + ctx);
                Set<Character> used = new HashSet<>();
                for (JsonElement rowEl : pattern) {
                    String row = rowEl.getAsString();
                    assertEquals(width, row.length(), "Uneven pattern rows in " + ctx);
                    for (char ch : row.toCharArray()) {
                        if (ch != ' ') {
                            used.add(ch);
                        }
                    }
                }
                JsonObject key = obj.getAsJsonObject("key");
                Set<Character> defined = new HashSet<>();
                for (Map.Entry<String, JsonElement> e : key.entrySet()) {
                    assertEquals(1, e.getKey().length(), "Key symbol must be 1 char in " + ctx);
                    defined.add(e.getKey().charAt(0));
                    assertValidIngredientString(e.getValue(), ctx + ".key[" + e.getKey() + "]",
                            coreItems, coreCTags, localCTags, addonItems, coreJarPresent);
                }
                assertEquals(used, defined, "Pattern keys mismatch in " + ctx);
            } else if ("minecraft:crafting_shapeless".equals(type)) {
                int count = result.get("count").getAsInt();
                assertTrue(count >= 1 && count <= 64, "Invalid count in " + ctx + ": " + count);
                JsonArray ingredients = obj.getAsJsonArray("ingredients");
                assertTrue(ingredients.size() >= 1 && ingredients.size() <= 9, "Ingredient count invalid in " + ctx);
                for (int i = 0; i < ingredients.size(); i++) {
                    assertValidIngredientString(ingredients.get(i), ctx + ".ingredients[" + i + "]",
                            coreItems, coreCTags, localCTags, addonItems, coreJarPresent);
                }
            } else {
                assertValidIngredientString(obj.get("ingredient"), ctx + ".ingredient",
                        coreItems, coreCTags, localCTags, addonItems, coreJarPresent);
                assertTrue(obj.get("cookingtime").getAsInt() > 0, "Cooking time must be positive in " + ctx);
            }
        }

        Set<String> missing = new HashSet<>(addonItems);
        missing.removeAll(produced);
        assertTrue(missing.isEmpty(), "Items missing survival recipes: " + missing.stream().sorted().toList());
    }
}
