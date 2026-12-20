package de.mts.syscore.power.core;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    @Test
    void everyBlockstateHasModel() throws IOException {
        Path blockstatesDir = Path.of(ASSETS, "blockstates");
        assertTrue(Files.exists(blockstatesDir), "blockstates/ directory must exist");

        Set<String> modelNames = new HashSet<>();
        try (Stream<Path> modelStream = Files.walk(Path.of(ASSETS, "models", "block"))) {
            modelStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(p -> modelNames.add(
                            p.getFileName().toString().replace(".json", "")));
        }

        try (Stream<Path> bsStream = Files.list(blockstatesDir)) {
            bsStream.filter(p -> p.toString().endsWith(".json"))
                    .forEach(bs -> {
                        String bsName = bs.getFileName().toString().replace(".json", "");
                        // modelNames enthaelt nur Dateinamen (ohne 'block/'-Praefix) -> direkt vergleichen.
                        assertTrue(modelNames.contains(bsName),
                                "blockstate '" + bsName + ".json' has no matching model 'block/" + bsName + ".json'");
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
}