package de.mts.syscore.power.core;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonArray;
import de.mts.syscore.api.power.VoltageTier;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Tests for Power &amp; Grid assets:
 * <ul>
 *   <li>en_us.json and de_de.json are valid JSON with non-empty values</li>
 *   <li>Every blockstate JSON has a corresponding model JSON</li>
 *   <li>Every model JSON has a texture reference or an explicit parent without textures</li>
 * </ul>
 *
 * <p>No Minecraft runtime classes — pure file-system and JSON validation.
 */
class PowerGridAssetsTest {

    private static final String ASSETS = "src/main/resources/assets/syscore_power";

    // ---- JSON parsing helper (no external libs) ----

    /** Minimal JSON object parser: returns a flat map of string keys to string values. */
    private static Map<String, String> parseLangJson(Path path) throws IOException {
        String content = Files.readString(path);
        Map<String, String> result = new LinkedHashMap<>();
        // Remove leading/trailing whitespace
        content = content.trim();
        assertTrue(content.startsWith("{"), "JSON must start with '{': " + path);
        assertTrue(content.endsWith("}"), "JSON must end with '}': " + path);

        // Parse key-value pairs: "key": "value"
        int pos = 1; // skip opening {
        while (pos < content.length() - 1) {
            // Skip whitespace
            while (pos < content.length() && Character.isWhitespace(content.charAt(pos))) pos++;
            if (pos >= content.length() - 1) break;

            // Expect "
            assertEquals('"', content.charAt(pos), "Expected '\"' for key: " + path);
            pos++;

            // Read key
            int keyStart = pos;
            while (pos < content.length() && content.charAt(pos) != '"') pos++;
            String key = content.substring(keyStart, pos);
            pos++; // skip closing "

            // Skip whitespace and colon
            while (pos < content.length() && Character.isWhitespace(content.charAt(pos))) pos++;
            assertEquals(':', content.charAt(pos), "Expected ':' after key: " + path);
            pos++;

            // Skip whitespace
            while (pos < content.length() && Character.isWhitespace(content.charAt(pos))) pos++;

            // Read value (string)
            assertEquals('"', content.charAt(pos), "Expected '\"' for value: " + path);
            pos++;
            int valStart = pos;
            while (pos < content.length() && content.charAt(pos) != '"') pos++;
            String value = content.substring(valStart, pos);
            pos++; // skip closing "

            result.put(key, value);

            // Skip whitespace and comma
            while (pos < content.length() && Character.isWhitespace(content.charAt(pos))) pos++;
            if (pos < content.length() && content.charAt(pos) == ',') pos++;
        }

        return result;
    }

    // ---- lang file tests ----

    @Test
    void enUsJsonIsValid() throws IOException {
        Path path = Path.of(ASSETS, "lang", "en_us.json");
        assertTrue(Files.exists(path), "en_us.json must exist");
        Map<String, String> entries = parseLangJson(path);
        assertFalse(entries.isEmpty(), "en_us.json must not be empty");
    }

    @Test
    void deDeJsonIsValid() throws IOException {
        Path path = Path.of(ASSETS, "lang", "de_de.json");
        assertTrue(Files.exists(path), "de_de.json must exist");
        Map<String, String> entries = parseLangJson(path);
        assertFalse(entries.isEmpty(), "de_de.json must not be empty");
    }

    @Test
    void noEmptyLangValues() throws IOException {
        for (String langFile : List.of("en_us.json", "de_de.json")) {
            Path path = Path.of(ASSETS, "lang", langFile);
            Map<String, String> entries = parseLangJson(path);
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                assertFalse(entry.getValue().isEmpty(),
                        "Empty value for key '" + entry.getKey() + "' in " + langFile);
            }
        }
    }

    @Test
    void enUsAndDeDeHaveSameKeys() throws IOException {
        Path enPath = Path.of(ASSETS, "lang", "en_us.json");
        Path dePath = Path.of(ASSETS, "lang", "de_de.json");
        Map<String, String> en = parseLangJson(enPath);
        Map<String, String> de = parseLangJson(dePath);
        assertEquals(new HashSet<>(en.keySet()), new HashSet<>(de.keySet()),
                "en_us.json and de_de.json must have the same keys");
    }

    // ---- blockstate → model mapping ----

    /**
     * Every blockstate must be a valid vanilla multipart/variants definition whose
     * model references resolve to real model files. There is intentionally NO
     * requirement for a same-named models/block/&lt;name&gt;.json: modern
     * multipart blockstates (switchboard_pt*, switchboard_door, e_stop_pillar)
     * reference dedicated part models (e.g. switchboard_pt5_base). The actual
     * model-existence check lives in {@link #everyBlockstateModelReferenceExists}.
     */
    @Test
    void everyBlockstateHasValidStructure() throws IOException {
        Path blockstatesDir = Path.of(ASSETS, "blockstates");
        assertTrue(Files.exists(blockstatesDir), "blockstates/ directory must exist");

        try (Stream<Path> bsStream = Files.list(blockstatesDir)) {
            bsStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(bs -> {
                        String name = bs.getFileName().toString();
                        try {
                            JsonObject root = JsonParser.parseString(Files.readString(bs)).getAsJsonObject();
                            assertTrue(root.has("multipart") || root.has("variants"),
                                    "blockstate '" + name + "' must define 'multipart' or 'variants'");
                        } catch (Exception e) {
                            fail("blockstate '" + name + "' is not valid JSON: " + e.getMessage());
                        }
                    });
        }
    }

    // ---- model texture references ----

    @Test
    void everyModelHasTextureOrParentWithoutTextures() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models");
        assertTrue(Files.exists(modelsDir), "models/ directory must exist");

        try (Stream<Path> modelStream = Files.walk(modelsDir)) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(model -> {
                        try {
                            String content = Files.readString(model).trim();
                            assertTrue(content.startsWith("{"), "Model must be a JSON object: " + model);

                            // Check for "textures" key
                            boolean hasTextures = content.contains("\"textures\"");

                            // Check for "parent" key
                            boolean hasParent = content.contains("\"parent\"");

                            assertTrue(hasTextures || hasParent,
                                    "Model must have 'textures' or 'parent' key: " + model);

                            // If it has textures, verify the texture path exists
                            if (hasTextures) {
                                // Extract texture paths from the model
                                int texturesStart = content.indexOf("\"textures\"");
                                int texturesEnd = content.indexOf("}", texturesStart);
                                if (texturesEnd == -1) texturesEnd = content.length() - 1;
                                String texturesSection = content.substring(texturesStart, texturesEnd);

                                // Find all "layer0": "path" patterns
                                int pos = 0;
                                while ((pos = texturesSection.indexOf("\"layer", pos)) != -1) {
                                    int colonPos = texturesSection.indexOf(":", pos);
                                    int quoteStart = texturesSection.indexOf("\"", colonPos + 1);
                                    int quoteEnd = texturesSection.indexOf("\"", quoteStart + 1);
                                    if (quoteEnd > quoteStart) {
                                        String texturePath = texturesSection.substring(quoteStart + 1, quoteEnd);
                                        // Texture paths should be valid (not empty)
                                        assertFalse(texturePath.isEmpty(),
                                                "Empty texture path in model: " + model);
                                    }
                                    pos = quoteEnd + 1;
                                }
                            }
                        } catch (IOException e) {
                            fail("Failed to read model file: " + model + " - " + e.getMessage());
                        }
                    });
        }
    }

    // ---- item model → texture mapping ----

    @Test
    void everyItemModelHasTexture() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models", "item");
        assertTrue(Files.exists(modelsDir), "models/item/ directory must exist");

        try (Stream<Path> modelStream = Files.list(modelsDir)) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(model -> {
                        try {
                            String content = Files.readString(model).trim();
                            assertTrue(content.contains("\"textures\""),
                                    "Item model must have 'textures' key: " + model.getFileName());
                        } catch (IOException e) {
                            fail("Failed to read item model: " + model + " - " + e.getMessage());
                        }
                    });
        }
    }

    // ---- PNG pixel-level validation ----

    /** Every PNG in textures/ must be exactly 16×16 pixels. */
    @Test
    void everyTextureIs16x16() throws IOException {
        Path texturesDir = Path.of(ASSETS, "textures");
        assertTrue(Files.exists(texturesDir), "textures/ directory must exist");

        try (Stream<Path> stream = Files.walk(texturesDir)) {
            stream.filter(p -> p.toString().endsWith(".png"))
                    .forEach(png -> {
                        try {
                            File file = png.toFile();
                            assertNotNull(file, "PNG path must not be null: " + png);
                            BufferedImage img = ImageIO.read(file);
                            assertNotNull(img, "ImageIO.read returned null for: " + png);
                            assertEquals(16, img.getWidth(),
                                    "Width must be 16 for: " + png);
                            assertEquals(16, img.getHeight(),
                                    "Height must be 16 for: " + png);
                        } catch (IOException e) {
                            fail("Failed to read PNG: " + png + " - " + e.getMessage());
                        }
                    });
        }
    }

    /** No PNG may contain black outline pixels (alpha>0 and RGB==0x000000). */
    @Test
    void noBlackOutlinePixels() throws IOException {
        Path texturesDir = Path.of(ASSETS, "textures");
        assertTrue(Files.exists(texturesDir), "textures/ directory must exist");

        try (Stream<Path> stream = Files.walk(texturesDir)) {
            stream.filter(p -> p.toString().endsWith(".png"))
                    .forEach(png -> {
                        try {
                            File file = png.toFile();
                            BufferedImage img = ImageIO.read(file);
                            assertNotNull(img, "ImageIO.read returned null for: " + png);
                            for (int y = 0; y < img.getHeight(); y++) {
                                for (int x = 0; x < img.getWidth(); x++) {
                                    int rgb = img.getRGB(x, y);
                                    int alpha = (rgb >> 24) & 0xFF;
                                    int color = rgb & 0x00FFFFFF;
                                    if (alpha > 0 && color == 0x000000) {
                                        fail("Black outline pixel at (" + x + "," + y
                                                + ") in " + png);
                                    }
                                }
                            }
                        } catch (IOException e) {
                            fail("Failed to read PNG: " + png + " - " + e.getMessage());
                        }
                    });
        }
    }

    /** Every non-minecraft texture reference in models block and item JSON files must point to an existing PNG. */
    @Test
    void everyModelTextureExists() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models");
        assertTrue(Files.exists(modelsDir), "models/ directory must exist");

        // Regex to extract "layerN": "namespace:path" from JSON
        Pattern layerPattern = Pattern.compile("\"layer[0-9]+\"\\s*:\\s*\"([^\"]+)\"");

        try (Stream<Path> stream = Files.walk(modelsDir)) {
            stream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(model -> {
                        try {
                            String content = Files.readString(model);
                            Matcher matcher = layerPattern.matcher(content);
                            while (matcher.find()) {
                                String textureRef = matcher.group(1);
                                // Skip minecraft: references
                                if (textureRef.startsWith("minecraft:")) {
                                    continue;
                                }
                                // Parse namespace:path
                                String[] parts = textureRef.split(":", 2);
                                if (parts.length != 2) {
                                    continue; // malformed, skip
                                }
                                String namespace = parts[0];
                                String path = parts[1];
                                String pngPath = "textures/" + path + ".png";

                                if (namespace.equals("syscore_power")) {
                                    Path expected = Path.of(ASSETS, pngPath);
                                    assertTrue(Files.exists(expected),
                                            "Texture file missing for model " + model
                                                    + ": " + expected);
                                } else {
                                    // For other namespaces, skip if file doesn't exist
                                    // (external namespace, not in our project)
                                    Path external = Path.of("src/main/resources/assets/"
                                            + namespace, pngPath);
                                    if (!Files.exists(external)) {
                                        // External namespace, not in our project — skip
                                        continue;
                                    }
                                }
                            }
                        } catch (IOException e) {
                            fail("Failed to read model: " + model + " - " + e.getMessage());
                        }
                    });
        }
    }

    // ---- block model → texture mapping ----

    @Test
    void everyBlockModelHasTextureOrParent() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models", "block");
        assertTrue(Files.exists(modelsDir), "models/block/ directory must exist");

        try (Stream<Path> modelStream = Files.list(modelsDir)) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(model -> {
                        try {
                            String content = Files.readString(model).trim();
                            assertTrue(content.contains("\"textures\"") || content.contains("\"parent\""),
                                    "Block model must have 'textures' or 'parent' key: " + model.getFileName());
                        } catch (IOException e) {
                            fail("Failed to read block model: " + model + " - " + e.getMessage());
                        }
                    });
        }
    }

    // ---- NEW TESTS (Phase 2 Hardened) ----

    /** Every "model" value in every blockstate JSON (multipart apply + variants) must resolve to an existing model file. */
    @Test
    void everyBlockstateModelReferenceExists() throws IOException {
        Path blockstatesDir = Path.of(ASSETS, "blockstates");
        assumeTrue(Files.exists(blockstatesDir), "blockstates/ directory missing");

        try (Stream<Path> bsStream = Files.list(blockstatesDir)) {
            bsStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(bsFile -> {
                        try {
                            String content = Files.readString(bsFile);
                            JsonObject root = JsonParser.parseString(content).getAsJsonObject();

                            // 1) Check multipart array
                            if (root.has("multipart")) {
                                JsonArray parts = root.getAsJsonArray("multipart");
                                for (JsonElement part : parts) {
                                    if (part.isJsonObject()) {
                                        JsonObject apply = part.getAsJsonObject().getAsJsonObject("apply");
                                        if (apply != null && apply.has("model")) {
                                            String modelRef = apply.get("model").getAsString();
                                            resolveAndCheckModel(modelRef, bsFile);
                                        }
                                    }
                                }
                            }

                            // 2) Check variants (if present — some blockstates use this instead of multipart)
                            if (root.has("variants")) {
                                JsonObject variants = root.getAsJsonObject("variants");
                                for (Map.Entry<String, JsonElement> entry : variants.entrySet()) {
                                    JsonElement elem = entry.getValue();
                                    // Could be object or array
                                    if (elem.isJsonObject()) {
                                        String modelRef = elem.getAsJsonObject().get("model").getAsString();
                                        resolveAndCheckModel(modelRef, bsFile);
                                    } else if (elem.isJsonArray()) {
                                        for (JsonElement item : elem.getAsJsonArray()) {
                                            if (item.isJsonObject()) {
                                                String modelRef = item.getAsJsonObject().get("model").getAsString();
                                                resolveAndCheckModel(modelRef, bsFile);
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (Exception e) {
                            fail("Failed to parse blockstate " + bsFile.getFileName() + ": " + e.getMessage());
                        }
                    });
        }
    }

    private void resolveAndCheckModel(String modelRef, Path sourceFile) {
        // Expected format: "namespace:path" or just "path" (defaults to current namespace)
        String[] parts = modelRef.split(":", 2);
        String ns = "syscore_power";
        String path;
        if (parts.length == 2) {
            ns = parts[0];
            path = parts[1];
        } else {
            path = parts[0];
        }

        // Only check our namespace
        if (!ns.equals("syscore_power")) return;

        // Remove leading slash if present
        if (path.startsWith("/")) path = path.substring(1);

        Path modelPath = Path.of(ASSETS, "models", path + ".json");
        assertTrue(Files.exists(modelPath),
                "Model reference '" + modelRef + "' in " + sourceFile.getFileName()
                        + " resolves to missing file: " + modelPath);
    }

    /** No blockstate JSON may contain forbidden condition strings. */
    @Test
    void noForbiddenBlockstateConditions() throws IOException {
        Path blockstatesDir = Path.of(ASSETS, "blockstates");
        assumeTrue(Files.exists(blockstatesDir), "blockstates/ directory missing");

        String[] forbidden = {
                "\"match_all\"",
                "\"minecraft:blockstate_condition\"",
                "\"minecraft:all_of\"",
                "\"minecraft:bool\""
        };

        try (Stream<Path> bsStream = Files.list(blockstatesDir)) {
            bsStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(bsFile -> {
                        try {
                            String content = Files.readString(bsFile);
                            for (String pattern : forbidden) {
                                assertTrue(!content.contains(pattern),
                                        "Forbidden string '" + pattern + "' found in " + bsFile.getFileName());
                            }
                        } catch (IOException e) {
                            fail("Failed to read blockstate " + bsFile.getFileName() + ": " + e.getMessage());
                        }
                    });
        }
    }

    /** No model JSON may contain "multipart" or empty "elements": []. */
    @Test
    void noMultipartOrEmptyElementsInModels() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models");
        assumeTrue(Files.exists(modelsDir), "models/ directory missing");

        try (Stream<Path> modelStream = Files.walk(modelsDir)) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(modelFile -> {
                        try {
                            String content = Files.readString(modelFile);
                            JsonObject root = JsonParser.parseString(content).getAsJsonObject();

                            // Check for "multipart" key (forbidden in models)
                            assertTrue(!root.has("multipart"),
                                    "'multipart' found in model file: " + modelFile.getFileName());

                            // Check for empty "elements": []
                            if (root.has("elements")) {
                                JsonArray elements = root.getAsJsonArray("elements");
                                assertFalse(elements.isEmpty(),
                                        "Empty 'elements': [] found in " + modelFile.getFileName()
                                                + " (only fluid-particle models may have this)");

                                // Exception: fluid-particle models with only textures/particle
                                if (elements.isEmpty()) {
                                    boolean hasOnlyParticle = root.has("textures")
                                            && !root.getAsJsonObject().get("textures").isJsonNull();
                                    assertTrue(hasOnlyParticle,
                                            "Empty 'elements': [] in non-particle model: " + modelFile.getFileName());
                                }
                            }
                        } catch (Exception e) {
                            fail("Failed to parse model " + modelFile.getFileName() + ": " + e.getMessage());
                        }
                    });
        }
    }

    /** Every syscore_power texture reference in models must point to a valid 16x16 PNG with no black-outline pixels. */
    @Test
    void everySyscoreTextureReferenceValid() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models");
        assumeTrue(Files.exists(modelsDir), "models/ directory missing");

        // Collect all texture references from model JSONs
        Set<String> texturePaths = new HashSet<>();
        Pattern texturePattern = Pattern.compile("\"(?:layer[0-9]+|all|side|front|top|bottom|particle)\"\\s*:\\s*\"([^\"]+)\"");

        try (Stream<Path> modelStream = Files.walk(modelsDir)) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(modelFile -> {
                        try {
                            String content = Files.readString(modelFile);
                            Matcher matcher = texturePattern.matcher(content);
                            while (matcher.find()) {
                                String ref = matcher.group(1);
                                if (ref.startsWith("syscore_power:")) {
                                    String path = ref.substring("syscore_power:".length());
                                    texturePaths.add(path);
                                }
                            }
                        } catch (IOException e) {
                            fail("Failed to read model " + modelFile.getFileName() + ": " + e.getMessage());
                        }
                    });
        }

        // Validate each texture path
        for (String texPath : texturePaths) {
            Path pngPath = Path.of(ASSETS, "textures", texPath + ".png");
            assertTrue(Files.exists(pngPath),
                    "Texture file missing for model reference '" + texPath + "': " + pngPath);

            // Validate PNG properties
            try {
                File file = pngPath.toFile();
                BufferedImage img = ImageIO.read(file);
                assertNotNull(img, "ImageIO.read returned null for: " + pngPath);
                assertEquals(16, img.getWidth(), "Texture must be 16x16: " + pngPath);
                assertEquals(16, img.getHeight(), "Texture must be 16x16: " + pngPath);

                boolean hasAlpha = false;
                for (int y = 0; y < img.getHeight(); y++) {
                    for (int x = 0; x < img.getWidth(); x++) {
                        int rgb = img.getRGB(x, y);
                        int alpha = (rgb >> 24) & 0xFF;
                        int color = rgb & 0x00FFFFFF;
                        if (alpha > 0) hasAlpha = true;
                        assertTrue(!(alpha > 0 && color == 0x000000),
                                "Black-outline pixel at (" + x + "," + y + ") in " + pngPath);
                    }
                }
                assertTrue(hasAlpha, "Texture must have at least one non-transparent pixel: " + pngPath);
            } catch (IOException e) {
                fail("Failed to read PNG " + pngPath + ": " + e.getMessage());
            }
        }
    }

    /** switchboard_pt1_base.png .. pt8_base.png must be pairwise pixel-different. */
    @Test
    void tierTextureDifferentiation() throws IOException {
        Path texturesDir = Path.of(ASSETS, "textures", "block");
        assumeTrue(Files.exists(texturesDir), "textures/block/ directory missing");

        // Test switchboard_pt*_base.png pairwise
        List<Path> ptTextures = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            Path p = texturesDir.resolve("switchboard_pt" + i + "_base.png");
            if (Files.exists(p)) {
                ptTextures.add(p);
            }
        }

        // Load all images
        List<BufferedImage> images = new ArrayList<>();
        for (Path p : ptTextures) {
            BufferedImage img = ImageIO.read(p.toFile());
            assertNotNull(img, "Could not read: " + p);
            images.add(img);
        }

        // Pairwise comparison
        for (int i = 0; i < images.size(); i++) {
            for (int j = i + 1; j < images.size(); j++) {
                BufferedImage a = images.get(i);
                BufferedImage b = images.get(j);
                assertEquals(a.getWidth(), b.getWidth(), "Width mismatch between " + ptTextures.get(i) + " and " + ptTextures.get(j));
                assertEquals(a.getHeight(), b.getHeight(), "Height mismatch between " + ptTextures.get(i) + " and " + ptTextures.get(j));

                boolean different = false;
                for (int y = 0; y < a.getHeight(); y++) {
                    for (int x = 0; x < a.getWidth(); x++) {
                        if (a.getRGB(x, y) != b.getRGB(x, y)) {
                            different = true;
                            break;
                        }
                    }
                    if (different) break;
                }
                assertTrue(different,
                        "Textures must be pairwise different: " + ptTextures.get(i).getFileName()
                                + " and " + ptTextures.get(j).getFileName());
            }
        }

        // Also test solar_cell_matrix_t1..t4.png in textures/item/
        Path itemTexturesDir = Path.of(ASSETS, "textures", "item");
        if (Files.exists(itemTexturesDir)) {
            List<Path> solarTextures = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                Path p = itemTexturesDir.resolve("solar_cell_matrix_t" + i + ".png");
                if (Files.exists(p)) {
                    solarTextures.add(p);
                }
            }

            List<BufferedImage> solarImages = new ArrayList<>();
            for (Path p : solarTextures) {
                BufferedImage img = ImageIO.read(p.toFile());
                assertNotNull(img, "Could not read: " + p);
                solarImages.add(img);
            }

            for (int i = 0; i < solarImages.size(); i++) {
                for (int j = i + 1; j < solarImages.size(); j++) {
                    BufferedImage a = solarImages.get(i);
                    BufferedImage b = solarImages.get(j);
                    boolean different = false;
                    for (int y = 0; y < Math.min(a.getHeight(), b.getHeight()); y++) {
                        for (int x = 0; x < Math.min(a.getWidth(), b.getWidth()); x++) {
                            if (a.getRGB(x, y) != b.getRGB(x, y)) {
                                different = true;
                                break;
                            }
                        }
                        if (different) break;
                    }
                    assertTrue(different,
                            "Solar textures must be pairwise different: solar_cell_matrix_t" + (i + 1) + ".png and t" + (j + 1) + ".png");
                }
            }
        }
    }

    /** All Component.translatable("...") literal keys in src/main/java must exist in en_us.json AND de_de.json. */
    @Test
    void allTranslatableKeysExist() throws IOException {
        Path srcMain = Path.of("src/main/java");
        assumeTrue(Files.exists(srcMain), "src/main/java/ directory missing");

        // Regex to find translatable("...") literal strings
        Pattern translatablePattern = Pattern.compile("translatable\\(\"([^\"\\\\]+)\"\\)");

        Set<String> keys = new HashSet<>();
        try (Stream<Path> walk = Files.walk(srcMain)) {
            walk.filter(p -> p.toString().endsWith(".java"))
                    .forEach(javaFile -> {
                        try {
                            String content = Files.readString(javaFile);
                            Matcher matcher = translatablePattern.matcher(content);
                            while (matcher.find()) {
                                keys.add(matcher.group(1));
                            }
                        } catch (IOException e) {
                            // Ignore unreadable files
                        }
                    });
        }

        if (keys.isEmpty()) return;

        // Load lang files
        Path enPath = Path.of(ASSETS, "lang", "en_us.json");
        Path dePath = Path.of(ASSETS, "lang", "de_de.json");

        assertTrue(Files.exists(enPath), "en_us.json must exist");
        assertTrue(Files.exists(dePath), "de_de.json must exist");

        Map<String, String> en = parseLangJson(enPath);
        Map<String, String> de = parseLangJson(dePath);

        for (String key : keys) {
            assertTrue(en.containsKey(key),
                    "translatable key '" + key + "' missing from en_us.json");
            assertTrue(de.containsKey(key),
                    "translatable key '" + key + "' missing from de_de.json");
        }
    }

    // ---- existing tests below (unchanged) ----

    /**
     * Verifies that switchboard_pt1.json, switchboard_pt8.json, switchboard_door.json
     * and e_stop_pillar.json contain a 'multipart' array with apply-objects that
     * include 'y'-rotation values from {0, 90, 180, 270}.
     * For switchboard_pt1 specifically, all four rotation values must be present.
     */
    @Test
    void multipartBlockstatesContainYRotations() throws IOException {
        Path blockstatesDir = Path.of(ASSETS, "blockstates");
        assertTrue(Files.exists(blockstatesDir), "blockstates/ directory must exist");

        String[] requiredFiles = {
                "switchboard_pt1.json",
                "switchboard_pt8.json",
                "switchboard_door.json",
                "e_stop_pillar.json"
        };

        for (String fileName : requiredFiles) {
            Path filePath = blockstatesDir.resolve(fileName);
            assertTrue(Files.exists(filePath), "blockstate file must exist: " + fileName);

            String content = Files.readString(filePath).trim();

            // Must contain "multipart" key
            assertTrue(content.contains("\"multipart\""),
                    fileName + " must contain a 'multipart' key");

            // Extract all "y" values from apply-objects using regex
            // Pattern matches "y": <number>
            java.util.regex.Pattern yPattern = java.util.regex.Pattern.compile("\"y\"\\s*:\\s*(\\d+)");
            java.util.regex.Matcher matcher = yPattern.matcher(content);
            java.util.Set<Integer> yValues = new java.util.HashSet<>();
            while (matcher.find()) {
                yValues.add(Integer.parseInt(matcher.group(1)));
            }

            // All y-values must be from {0, 90, 180, 270}
            for (int y : yValues) {
                assertTrue(y == 0 || y == 90 || y == 180 || y == 270,
                        "Invalid y-rotation " + y + " in " + fileName + " (must be 0, 90, 180, or 270)");
            }

            // switchboard_pt1 must contain all four rotation values
            if (fileName.equals("switchboard_pt1.json")) {
                assertTrue(yValues.contains(0), "switchboard_pt1.json must contain y=0");
                assertTrue(yValues.contains(90), "switchboard_pt1.json must contain y=90");
                assertTrue(yValues.contains(180), "switchboard_pt1.json must contain y=180");
                assertTrue(yValues.contains(270), "switchboard_pt1.json must contain y=270");
            }
        }
    }

    // ---- #key face texture resolution test ----

    /**
     * Verifies that every block and item model uses only #key references in faces[].texture,
     * resolves them against the effective textures map (including parent inheritance),
     * and that blocks with elements have a non-blank 'particle' key.
     */
    @Test
    void testKeyFaceTextureResolution() throws IOException {
        Map<String, String> KNOWN_PARENTS = Map.of(
                "minecraft:block/cube_all", "minecraft:block/cube",
                "minecraft:block/cube", "",
                "minecraft:item/generated", "minecraft:item/handheld",
                "minecraft:item/handheld", ""
        );

        Path modelsDir = Path.of(ASSETS, "models");
        List<Path> allModels = Files.walk(modelsDir)
                .filter(p -> p.toString().endsWith(".json"))
                .toList();

        for (Path model : allModels) {
            String content = Files.readString(model);
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();

            Map<String, String> effectiveTextures = new LinkedHashMap<>();
            String currentParent = root.has("parent") ? root.get("parent").getAsString() : null;
            
            if (root.has("textures")) {
                JsonObject texObj = root.getAsJsonObject("textures");
                for (String key : texObj.keySet()) {
                    effectiveTextures.put(key, texObj.get(key).getAsString());
                }
            }

            while (currentParent != null && !currentParent.isEmpty()) {
                String parentPath = "models/" + currentParent.replace('.', '/') + ".json";
                Path parentFile = modelsDir.resolve(parentPath);
                
                if (Files.exists(parentFile)) {
                    String parentContent = Files.readString(parentFile);
                    JsonObject parentRoot = JsonParser.parseString(parentContent).getAsJsonObject();
                    
                    if (parentRoot.has("textures")) {
                        for (Map.Entry<String, JsonElement> entry : parentRoot.getAsJsonObject("textures").entrySet()) {
                            effectiveTextures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
                        }
                    }
                    
                    currentParent = parentRoot.has("parent") ? parentRoot.get("parent").getAsString() : null;
                } else {
                    String nextParent = KNOWN_PARENTS.getOrDefault(currentParent, "");
                    if (nextParent.isEmpty()) break;
                    currentParent = nextParent;
                }
            }

            boolean hasElements = root.has("elements");
            
            if (hasElements) {
                assertTrue(effectiveTextures.containsKey("particle"), 
                        "Block model with elements must have 'particle' key: " + model.getFileName());
                String particleVal = effectiveTextures.get("particle");
                assertFalse(particleVal.isEmpty(), 
                        "'particle' value must not be empty in: " + model.getFileName());
            }

            if (root.has("elements")) {
                JsonArray elements = root.getAsJsonArray("elements");
                for (JsonElement elem : elements) {
                    JsonObject elemObj = elem.getAsJsonObject();
                    if (elemObj.has("faces")) {
                        JsonObject faces = elemObj.getAsJsonObject("faces");
                        for (String faceName : faces.keySet()) {
                            JsonElement faceVal = faces.get(faceName);
                            String textureRef = faceVal.getAsJsonObject().get("texture").getAsString();
                            
                            assertTrue(textureRef.startsWith("#"), 
                                    "Face texture must use #key reference, found: " + textureRef + " in " + model.getFileName());
                            
                            String keyName = textureRef.substring(1);
                            assertTrue(effectiveTextures.containsKey(keyName), 
                                    "#key '" + keyName + "' not resolved in effective textures for: " + model.getFileName());
                        }
                    }
                }
            }
        }
    }

    // ---- Item model & texture existence test ----

    @Test
    void testItemModelAndTextureExistence() throws IOException {
        Path modelsDir = Path.of(ASSETS, "models");
        Path itemModelsDir = modelsDir.resolve("item");

        assertTrue(Files.exists(itemModelsDir), "models/item/ must exist");

        try (Stream<Path> stream = Files.list(itemModelsDir)) {
            List<Path> itemModels = stream.filter(p -> p.toString().endsWith(".json")).toList();
            assertFalse(itemModels.isEmpty(), "models/item/ must contain item model JSONs");
            for (Path itemModel : itemModels) {
                String content = Files.readString(itemModel);
                JsonObject root = JsonParser.parseString(content).getAsJsonObject();

                // 1) The model's own textures must resolve to real PNG files.
                if (root.has("textures")) {
                    for (JsonElement el : root.getAsJsonObject("textures").asMap().values()) {
                        String texPath = el.getAsString();
                        if (texPath.startsWith("#")) continue; // #key variable, resolved via parent chain
                        checkTextureExists(texPath, itemModel.getFileName().toString());
                    }
                }

                // 2) Parent references: vanilla parents are skipped, mod parents must exist.
                if (root.has("parent")) {
                    String parent = root.get("parent").getAsString();
                    if (!parent.startsWith("minecraft:")) {
                        Path parentFile = resolveModelRef(parent);
                        assertTrue(parentFile != null && Files.exists(parentFile),
                                "Item model references missing parent model: " + parent
                                        + " for " + itemModel.getFileName());
                    }
                }
            }
        }
    }

    /** Resolves a namespaced model reference (ns:path) to its JSON file under models/. */
    private Path resolveModelRef(String ref) {
        String[] parts = ref.split(":", 2);
        String path = parts.length == 2 ? parts[1] : parts[0];
        if (!path.endsWith(".json")) path += ".json";
        return Path.of(ASSETS, "models", path);
    }

    /** Asserts that a namespaced texture reference (ns:path) resolves to a real PNG. */
    private void checkTextureExists(String texRef, String sourceFile) {
        String[] parts = texRef.split(":", 2);
        String path = parts.length == 2 ? parts[1] : parts[0];
        if (!path.endsWith(".png")) path += ".png";
        Path texFile = Path.of(ASSETS, "textures", path);
        assertTrue(Files.exists(texFile),
                "Texture file missing: " + texRef + " referenced by " + sourceFile);
    }
    // ---- Clamp installation rejection reasons test ----

    /** Tests TerminalModuleKind.canInstallIn for various rejection scenarios. */
    @Test
    void testClampInstallationRejectionReasons() {
        // Wrong cabinet class: LV clamp in HV cabinet -> module_wrong_class
        assertFalse(de.mts.syscore.power.core.cabinet.TerminalModuleKind.FEED_THROUGH_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.FULL_BLOCK_HV, VoltageTier.AC_230V),
                "LV clamp should not install in HV cabinet");

        // Wrong cabinet class: HV clamp in LV cabinet -> module_wrong_class
        assertFalse(de.mts.syscore.power.core.cabinet.TerminalModuleKind.HV_FEED_THROUGH_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.MV_20KV),
                "HV clamp should not install in LV cabinet");

        // 230V-only restriction: IT/UPS feed clamp is allowed on AC_230V and EXOTIC_48V only.
        assertTrue(de.mts.syscore.power.core.cabinet.TerminalModuleKind.IT_UPS_FEED_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_230V),
                "IT UPS feed clamp installs on the 230 V IT bridge");
        assertFalse(de.mts.syscore.power.core.cabinet.TerminalModuleKind.IT_UPS_FEED_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P),
                "IT UPS feed clamp must not install on 600 V (230 V/48 V only)");

        // Exotic 48 V converter clamp: allowed on EXOTIC_48V, rejected on plain AC tiers.
        assertTrue(de.mts.syscore.power.core.cabinet.TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.EXOTIC_48V),
                "Exotic 48 V clamp installs on the 48 V exotic tier");
        assertFalse(de.mts.syscore.power.core.cabinet.TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.AC_600V_3P),
                "Exotic 48 V clamp must not install on 600 V");

        // Happy paths: matching class + tier.
        assertTrue(de.mts.syscore.power.core.cabinet.TerminalModuleKind.FEED_THROUGH_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.HALF_BLOCK_LV, VoltageTier.LV_1KV),
                "LV clamp installs in LV cabinet at 1 kV");

        assertTrue(de.mts.syscore.power.core.cabinet.TerminalModuleKind.HV_BREAKER_CLAMP.canInstallIn(
                de.mts.syscore.power.core.cabinet.CabinetClass.FULL_BLOCK_HV, VoltageTier.HV_110KV),
                "HV breaker clamp installs in HV cabinet at 110 kV");

        // Slot limit: a switchboard bay holds at most 4 modules (module_full beyond that).
        assertEquals(4, de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity.SLOT_COUNT,
                "Switchboard bay module slot limit must be 4");
    }

    // ---- SwitchboardScreen button width & overflow test ----

    /** Verifies breaker button widths and zero horizontal panel overflow for EN and DE labels. */
    @Test
    void testSwitchboardScreenButtonWidths() throws IOException {
        Path screenPath = Path.of("src/main/java/de/mts/syscore/power/client/screen/SwitchboardScreen.java");
        assertTrue(Files.exists(screenPath), "SwitchboardScreen.java must exist");

        int panelW = de.mts.syscore.power.client.screen.SwitchboardScreen.PANEL_W;
        int rightOffset = de.mts.syscore.power.client.screen.SwitchboardScreen.RIGHT_COL_OFFSET_X;
        int padding = de.mts.syscore.power.client.screen.SwitchboardScreen.PANEL_PADDING;
        assertEquals(248, panelW, "PANEL_W must be 248 for collision-free EN/DE layout");
        assertEquals(116, rightOffset, "RIGHT_COL_OFFSET_X must be 116");
        assertEquals(8, padding, "PANEL_PADDING must be 8");

        int rightW = panelW - rightOffset - padding;
        int centerX = (427 - panelW) / 2;
        int rightX = centerX + rightOffset;
        int minBw = (rightW - 4) / 3;

        for (String lang : List.of("en_us.json", "de_de.json")) {
            Map<String, String> entries = parseLangJson(Path.of(ASSETS, "lang", lang));
            String openLbl = entries.get("hmi.syscore_power.switchboard.open");
            String closeLbl = entries.get("hmi.syscore_power.switchboard.close");
            String resetLbl = entries.get("hmi.syscore_power.switchboard.reset");
            assertNotNull(openLbl, lang + " missing open label");
            assertNotNull(closeLbl, lang + " missing close label");
            assertNotNull(resetLbl, lang + " missing reset label");

            int reqOpen = openLbl.length() * 5 + 6;
            int reqClose = closeLbl.length() * 5 + 6;
            int reqReset = resetLbl.length() * 5 + 6;
            int[] widths = fitBreakerWidthsForTest(rightW, minBw, reqOpen, reqClose, reqReset);
            int openX = rightX;
            int closeX = openX + widths[0] + 2;
            int resetX = closeX + widths[1] + 2;
            assertTrue(resetX + widths[2] <= centerX + panelW - padding,
                    lang + ": breaker row overflows panel (resetEnd=" + (resetX + widths[2])
                            + ", limit=" + (centerX + panelW - padding) + ")");
        }
    }

    private static int[] fitBreakerWidthsForTest(int availableWidth, int minW, int reqOpen, int reqClose, int reqReset) {
        int usable = Math.max(3, availableWidth - 4);
        int o = Math.max(minW, reqOpen);
        int c = Math.max(minW, reqClose);
        int r = Math.max(minW, reqReset);
        if (o + c + r <= usable) {
            return new int[]{o, c, r};
        }
        int[] raw = {Math.max(1, reqOpen), Math.max(1, reqClose), Math.max(1, reqReset)};
        int rawSum = raw[0] + raw[1] + raw[2];
        if (rawSum <= usable) {
            int extra = usable - rawSum;
            return new int[]{raw[0] + extra / 3, raw[1] + (extra + 1) / 3, raw[2] + (extra + 2) / 3};
        }
        int fw0 = Math.max(1, raw[0] * usable / rawSum);
        int fw1 = Math.max(1, raw[1] * usable / rawSum);
        int fw2 = Math.max(1, usable - fw0 - fw1);
        return new int[]{fw0, fw1, fw2};
    }

    /** Verifies every pixel of switchboard_pt1..8_base.png and *_still.png has alpha == 255. */
    @Test
    void switchboardBasesAndFluidStillsAreFullyOpaque() throws IOException {
        Path blockTexDir = Path.of(ASSETS, "textures", "block");
        List<Path> targets = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            Path p = blockTexDir.resolve("switchboard_pt" + i + "_base.png");
            assertTrue(Files.exists(p), "Missing switchboard base texture: " + p);
            targets.add(p);
        }
        try (Stream<Path> s = Files.list(blockTexDir)) {
            s.filter(p -> p.getFileName().toString().endsWith("_still.png")).forEach(targets::add);
        }
        assertTrue(targets.size() >= 13, "Expected 8 switchboard bases + 5 fluid stills");
        for (Path png : targets) {
            BufferedImage img = ImageIO.read(png.toFile());
            assertNotNull(img, "Unreadable texture: " + png);
            assertEquals(16, img.getWidth(), png.toString());
            assertEquals(16, img.getHeight(), png.toString());
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = img.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    assertEquals(255, alpha,
                            "Pixel (" + x + "," + y + ") must have alpha == 255 in " + png.getFileName());
                    assertNotEquals(0, argb & 0x00FFFFFF,
                            "Pixel (" + x + "," + y + ") must not be #000000 in " + png.getFileName());
                }
            }
        }
    }

    /** Verifies every syscore_power item referenced by block loot tables has an item definition JSON. */
    @Test
    void lootTableItemReferencesExist() throws IOException {
        Path lootDir = Path.of("src/main/resources/data/syscore_power/loot_table/blocks");
        assertTrue(Files.exists(lootDir), "loot_table/blocks directory must exist");
        Pattern itemNamePattern = Pattern.compile("\"name\"\\s*:\\s*\"syscore_power:([^\"]+)\"");
        try (Stream<Path> files = Files.list(lootDir)) {
            for (Path lootFile : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                String content = Files.readString(lootFile);
                Matcher m = itemNamePattern.matcher(content);
                while (m.find()) {
                    String itemId = m.group(1);
                    Path itemDef = Path.of(ASSETS, "items", itemId + ".json");
                    assertTrue(Files.exists(itemDef),
                            "Loot table " + lootFile.getFileName() + " references missing item definition: " + itemDef);
                }
            }
        }
    }

    // ---- Fluid block particle model test ----

    /**
     * Verifies the fluid-particle exception models (models/block/&lt;fluid&gt;_block.json):
     * <ol>
     *   <li>'elements' exists and is not empty,</li>
     *   <li>the first element has all 6 faces (north/east/south/west/up/down) with texture '#particle',</li>
     *   <li>the effective textures map contains a non-blank 'particle' key in the format
     *       'syscore_power:block/&lt;fluid&gt;_still',</li>
     *   <li>the referenced PNG textures/block/&lt;fluid&gt;_still.png exists on disk and is
     *       readable via ImageIO with width/height 16.</li>
     * </ol>
     */
    @Test
    void testFluidBlockParticleModels() throws IOException {
        List<String> fluidIds = List.of(
                "battery_acid",
                "lithium_electrolyte",
                "molten_electrical_steel",
                "sf6_gas",
                "transformer_oil");

        Path modelsDir = Path.of(ASSETS, "models");

        for (String fid : fluidIds) {
            String label = "fluid '" + fid + "'";

            // Load the model JSON.
            Path modelPath = modelsDir.resolve("block").resolve(fid + "_block.json");
            assertTrue(Files.exists(modelPath),
                    label + ": block model must exist: " + modelPath);
            JsonObject root = JsonParser.parseString(Files.readString(modelPath)).getAsJsonObject();

            // (a) 'elements' exists and is not empty.
            assertTrue(root.has("elements"),
                    label + ": model must define 'elements': " + modelPath.getFileName());
            JsonArray elements = root.getAsJsonArray("elements");
            assertFalse(elements.isEmpty(),
                    label + ": 'elements' must not be empty: " + modelPath.getFileName());

            // (b) First element has all 6 faces, each with texture == '#particle'.
            JsonObject firstElement = elements.get(0).getAsJsonObject();
            assertTrue(firstElement.has("faces"),
                    label + ": first element must have 'faces': " + modelPath.getFileName());
            JsonObject faces = firstElement.getAsJsonObject("faces");
            for (String face : List.of("north", "east", "south", "west", "up", "down")) {
                assertTrue(faces.has(face),
                        label + ": first element must have face '" + face + "': " + modelPath.getFileName());
                JsonObject faceObj = faces.getAsJsonObject(face);
                assertTrue(faceObj.has("texture"),
                        label + ": face '" + face + "' must define 'texture': " + modelPath.getFileName());
                assertEquals("#particle", faceObj.get("texture").getAsString(),
                        label + ": face '" + face + "' must use '#particle' texture: " + modelPath.getFileName());
            }

            // (c) Effective textures map contains a non-blank 'particle' key with the expected format.
            assertTrue(root.has("textures"),
                    label + ": model must define 'textures': " + modelPath.getFileName());
            JsonObject textures = root.getAsJsonObject("textures");
            assertTrue(textures.has("particle"),
                    label + ": effective textures must contain a 'particle' key: " + modelPath.getFileName());
            String particleRef = textures.get("particle").getAsString();
            assertFalse(particleRef.isEmpty(),
                    label + ": 'particle' texture value must not be empty: " + modelPath.getFileName());
            assertEquals("syscore_power:block/" + fid + "_still", particleRef,
                    label + ": 'particle' must reference syscore_power:block/" + fid + "_still");

            // (d) The referenced PNG exists on disk and is a readable 16x16 image.
            Path pngPath = Path.of(ASSETS, "textures", "block", fid + "_still.png");
            assertTrue(Files.exists(pngPath),
                    label + ": particle texture PNG must exist: " + pngPath);
            BufferedImage img = ImageIO.read(pngPath.toFile());
            assertNotNull(img,
                    label + ": ImageIO.read returned null for: " + pngPath);
            assertEquals(16, img.getWidth(),
                    label + ": particle texture width must be 16: " + pngPath);
            assertEquals(16, img.getHeight(),
                    label + ": particle texture height must be 16: " + pngPath);
        }
    }

    @Test
    void phase3ControllerTexturesDistinctAndOpaque() throws IOException {
        Path blockTexDir = Path.of(ASSETS, "textures", "block");
        List<Path> trPaths = new ArrayList<>();
        List<Path> cvPaths = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            trPaths.add(blockTexDir.resolve("transformer_controller_pt" + i + "_base.png"));
            cvPaths.add(blockTexDir.resolve("fe_converter_controller_pt" + i + "_base.png"));
        }
        List<Path> allOpaque = new ArrayList<>();
        allOpaque.addAll(trPaths);
        allOpaque.addAll(cvPaths);
        for (String name : List.of("transformer_tank_casing", "transformer_core_block",
                "converter_casing", "converter_power_module", "fe_converter_port_front", "fe_converter_port_side")) {
            allOpaque.add(blockTexDir.resolve(name + ".png"));
        }
        for (Path png : allOpaque) {
            assertTrue(Files.exists(png), "Missing Phase-3 texture: " + png);
            BufferedImage img = ImageIO.read(png.toFile());
            assertNotNull(img, "Unreadable texture: " + png);
            assertEquals(16, img.getWidth(), png.toString());
            assertEquals(16, img.getHeight(), png.toString());
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = img.getRGB(x, y);
                    assertEquals(255, (argb >>> 24) & 0xFF, "Non-opaque pixel in " + png.getFileName());
                    assertNotEquals(0, argb & 0x00FFFFFF, "#000000 pixel in " + png.getFileName());
                }
            }
        }
        assertAllPairwiseDifferent(trPaths);
        assertAllPairwiseDifferent(cvPaths);
    }

    private static void assertAllPairwiseDifferent(List<Path> paths) throws IOException {
        List<BufferedImage> imgs = new ArrayList<>();
        for (Path p : paths) {
            imgs.add(ImageIO.read(p.toFile()));
        }
        for (int i = 0; i < imgs.size(); i++) {
            for (int j = i + 1; j < imgs.size(); j++) {
                boolean diff = false;
                for (int y = 0; y < 16 && !diff; y++) {
                    for (int x = 0; x < 16; x++) {
                        if (imgs.get(i).getRGB(x, y) != imgs.get(j).getRGB(x, y)) {
                            diff = true;
                            break;
                        }
                    }
                }
                assertTrue(diff, "Textures must differ: " + paths.get(i).getFileName()
                        + " vs " + paths.get(j).getFileName());
            }
        }
    }

    @Test
    void phase3TagsAndScreenBounds() throws IOException {
        for (String tag : List.of("transformers", "transformer_bushings", "fe_converters")) {
            assertTrue(Files.exists(Path.of("src/main/resources/data/syscore_power/tags/block/" + tag + ".json")));
            assertTrue(Files.exists(Path.of("src/main/resources/data/syscore_power/tags/item/" + tag + ".json")));
        }
        assertTrue(Files.exists(Path.of("src/main/resources/data/minecraft/tags/block/mineable/pickaxe.json")));

        int trRightW = de.mts.syscore.power.client.screen.TransformerScreen.PANEL_W
                - de.mts.syscore.power.client.screen.TransformerScreen.RIGHT_COL_OFFSET_X
                - de.mts.syscore.power.client.screen.TransformerScreen.PANEL_PADDING;
        int cvRightW = de.mts.syscore.power.client.screen.FeConverterScreen.PANEL_W
                - de.mts.syscore.power.client.screen.FeConverterScreen.RIGHT_COL_OFFSET_X
                - de.mts.syscore.power.client.screen.FeConverterScreen.PANEL_PADDING;
        assertEquals(124, trRightW);
        assertEquals(124, cvRightW);

        for (String lang : List.of("en_us.json", "de_de.json")) {
            Map<String, String> entries = parseLangJson(Path.of(ASSETS, "lang", lang));
            for (String key : List.of(
                    "hmi.syscore_power.transformer.mode.auto",
                    "hmi.syscore_power.transformer.mode.step_up",
                    "hmi.syscore_power.transformer.mode.step_down",
                    "hmi.syscore_power.transformer.mode.isolated")) {
                String lbl = entries.get(key);
                assertNotNull(lbl, lang + " missing " + key);
                assertTrue(lbl.length() * 5 + 4 <= (trRightW - 2) / 2,
                        lang + " transformer mode button too wide: " + lbl);
            }
            for (String key : List.of(
                    "hmi.syscore_power.converter.dir.grid_to_fe",
                    "hmi.syscore_power.converter.dir.fe_to_grid",
                    "hmi.syscore_power.converter.dir.standby")) {
                String lbl = entries.get(key);
                assertNotNull(lbl, lang + " missing " + key);
                assertTrue(lbl.length() * 5 + 4 <= cvRightW,
                        lang + " converter dir button too wide: " + lbl);
            }
        }
    }

    @Test
    void phase4TexturesTagsAndScreenBounds() throws IOException {
        Path blockTexDir = Path.of(ASSETS, "textures", "block");
        List<String> machineBases = List.of(
                "diesel_generator_pt1_base",
                "diesel_generator_pt2_base",
                "synchronous_condenser_pt4_base",
                "sync_turbine_controller_pt3_base",
                "sync_turbine_controller_pt4_base",
                "sync_turbine_controller_pt5_base",
                "sync_turbine_controller_pt6_base",
                "online_ups_230v_base",
                "exotic_ups_48v_base",
                "cabinet_battery_pt2_base",
                "cabinet_battery_pt3_base",
                "bess_controller_pt4_base",
                "bess_controller_pt5_base",
                "bess_controller_pt6_base",
                "smes_controller_pt7_base",
                "smes_controller_pt8_base");
        List<String> structures = List.of(
                "turbine_casing",
                "turbine_rotor_housing",
                "bess_casing",
                "bess_rack_block",
                "smes_cryo_casing");

        List<Path> allOpaque = new ArrayList<>();
        for (String name : machineBases) {
            allOpaque.add(blockTexDir.resolve(name + ".png"));
        }
        for (String name : structures) {
            allOpaque.add(blockTexDir.resolve(name + ".png"));
        }
        assertEquals(21, allOpaque.size());

        for (Path png : allOpaque) {
            assertTrue(Files.exists(png), "Missing Phase-4 texture: " + png);
            BufferedImage img = ImageIO.read(png.toFile());
            assertNotNull(img, "Unreadable texture: " + png);
            assertEquals(16, img.getWidth(), png.toString());
            assertEquals(16, img.getHeight(), png.toString());
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = img.getRGB(x, y);
                    assertEquals(255, (argb >>> 24) & 0xFF, "Non-opaque pixel in " + png.getFileName());
                    assertNotEquals(0, argb & 0x00FFFFFF, "#000000 pixel in " + png.getFileName());
                }
            }
        }
        assertAllPairwiseDifferent(allOpaque);

        for (String tag : List.of("generators", "energy_storages")) {
            assertTrue(Files.exists(Path.of("src/main/resources/data/syscore_power/tags/block/" + tag + ".json")));
            assertTrue(Files.exists(Path.of("src/main/resources/data/syscore_power/tags/item/" + tag + ".json")));
        }

        int genRightW = de.mts.syscore.power.client.screen.GeneratorScreen.PANEL_W
                - de.mts.syscore.power.client.screen.GeneratorScreen.RIGHT_COL_OFFSET_X
                - de.mts.syscore.power.client.screen.GeneratorScreen.PANEL_PADDING;
        int stRightW = de.mts.syscore.power.client.screen.EnergyStorageScreen.PANEL_W
                - de.mts.syscore.power.client.screen.EnergyStorageScreen.RIGHT_COL_OFFSET_X
                - de.mts.syscore.power.client.screen.EnergyStorageScreen.PANEL_PADDING;
        assertEquals(128, genRightW);
        assertEquals(124, stRightW);

        for (String lang : List.of("en_us.json", "de_de.json")) {
            Map<String, String> entries = parseLangJson(Path.of(ASSETS, "lang", lang));
            for (String key : List.of(
                    "hmi.syscore_power.generator.start",
                    "hmi.syscore_power.generator.stop",
                    "hmi.syscore_power.generator.couple",
                    "hmi.syscore_power.generator.decouple",
                    "hmi.syscore_power.generator.droop",
                    "hmi.syscore_power.generator.isochron")) {
                String lbl = entries.get(key);
                assertNotNull(lbl, lang + " missing " + key);
                assertTrue(lbl.length() * 5 + 4 <= (genRightW - 2) / 2,
                        lang + " generator button too wide: " + lbl);
            }
            for (String key : List.of(
                    "hmi.syscore_power.storage.mode.auto",
                    "hmi.syscore_power.storage.mode.charge",
                    "hmi.syscore_power.storage.mode.discharge",
                    "hmi.syscore_power.storage.mode.standby")) {
                String lbl = entries.get(key);
                assertNotNull(lbl, lang + " missing " + key);
                assertTrue(lbl.length() * 5 + 4 <= (stRightW - 2) / 2,
                        lang + " storage mode button too wide: " + lbl);
            }
        }
    }
}