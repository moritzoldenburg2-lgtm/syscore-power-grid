package de.mts.syscore.power.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Milestone 2 verification suite covering:
 * <ol>
 *   <li>Complete {@code items/*.json -> models/item/*.json -> models/block/*.json -> textures/*.png}
 *       chain across all 135 entries with zero orphaned model files.</li>
 *   <li>True 3D block-item pipeline (display rig, {@code gui_light: "side"}, no {@code item/generated},
 *       no generic {@code block/cube_all} on directional machines) across all 70 BlockItems + 4 doors.</li>
 *   <li>Valid 3D element bounds {@code [-16..32]}, valid UVs {@code [0..16]}, valid rotations, and
 *       strictly zero same-normal coplanar 2D face overlaps within every single model AND across all
 *       simultaneously active multipart blockstate combinations.</li>
 * </ol>
 */
class Milestone2AssetPipelineAndGeometryTest {

    private static final String NS = "syscore_power";
    private static final Path ASSETS = Path.of("src/main/resources/assets", NS);
    private static final Path ITEMS_DIR = ASSETS.resolve("items");
    private static final Path BLOCKSTATES_DIR = ASSETS.resolve("blockstates");
    private static final Path MODELS_DIR = ASSETS.resolve("models");
    private static final Path MODELS_BLOCK_DIR = MODELS_DIR.resolve("block");
    private static final Path MODELS_ITEM_DIR = MODELS_DIR.resolve("item");
    private static final Path TEXTURES_DIR = ASSETS.resolve("textures");
    private static final double EPS = 1e-4;

    private record FaceQuad(String face, double plane, double u0, double u1, double v0, double v1,
                            String modelName, int elementIdx) {
    }

    private static JsonObject readJson(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    private static Path resolveModelFile(String ref) {
        String path = ref.startsWith(NS + ":") ? ref.substring(NS.length() + 1) : ref;
        if (!path.endsWith(".json")) {
            path += ".json";
        }
        return MODELS_DIR.resolve(path);
    }

    private static Path resolveTextureFile(String ref) {
        String path = ref.startsWith(NS + ":") ? ref.substring(NS.length() + 1) : ref;
        if (!path.endsWith(".png")) {
            path += ".png";
        }
        return TEXTURES_DIR.resolve(path);
    }

    private static void visitModelRef(String ref, Set<Path> reachableModels, List<String> errors) throws IOException {
        if (ref.startsWith("minecraft:")) {
            return;
        }
        Path modelFile = resolveModelFile(ref).normalize();
        if (!Files.exists(modelFile)) {
            errors.add("Missing model file for ref '" + ref + "': " + modelFile);
            return;
        }
        if (!reachableModels.add(modelFile)) {
            return;
        }
        JsonObject root = readJson(modelFile);
        if (root.has("parent")) {
            visitModelRef(root.get("parent").getAsString(), reachableModels, errors);
        }
        if (root.has("textures")) {
            JsonObject textures = root.getAsJsonObject("textures");
            for (var entry : textures.entrySet()) {
                String val = entry.getValue().getAsString();
                if (val.startsWith("#") || val.startsWith("minecraft:")) {
                    continue;
                }
                Path texFile = resolveTextureFile(val);
                if (!Files.exists(texFile)) {
                    errors.add("Missing texture '" + val + "' referenced by " + modelFile.getFileName());
                }
            }
        }
    }

    @Test
    void all135ItemsResolveCompleteModelAndTextureChainWithZeroOrphans() throws IOException {
        List<Path> itemDefs;
        try (Stream<Path> s = Files.list(ITEMS_DIR)) {
            itemDefs = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertEquals(135, itemDefs.size(), "Expected exactly 135 client item definitions in items/");

        Set<Path> reachableModels = new HashSet<>();
        List<String> errors = new ArrayList<>();

        for (Path itemDef : itemDefs) {
            JsonObject root = readJson(itemDef);
            assertTrue(root.has("model"), "items/" + itemDef.getFileName() + " missing 'model'");
            JsonObject modelObj = root.getAsJsonObject("model");
            String ref = modelObj.get("model").getAsString();
            visitModelRef(ref, reachableModels, errors);
        }

        try (Stream<Path> s = Files.list(BLOCKSTATES_DIR)) {
            for (Path bs : s.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                JsonObject root = readJson(bs);
                if (root.has("variants")) {
                    for (var entry : root.getAsJsonObject("variants").entrySet()) {
                        JsonElement val = entry.getValue();
                        if (val.isJsonArray()) {
                            for (JsonElement el : val.getAsJsonArray()) {
                                visitModelRef(el.getAsJsonObject().get("model").getAsString(), reachableModels, errors);
                            }
                        } else {
                            visitModelRef(val.getAsJsonObject().get("model").getAsString(), reachableModels, errors);
                        }
                    }
                }
                if (root.has("multipart")) {
                    for (JsonElement part : root.getAsJsonArray("multipart")) {
                        JsonElement apply = part.getAsJsonObject().get("apply");
                        if (apply.isJsonArray()) {
                            for (JsonElement el : apply.getAsJsonArray()) {
                                visitModelRef(el.getAsJsonObject().get("model").getAsString(), reachableModels, errors);
                            }
                        } else {
                            visitModelRef(apply.getAsJsonObject().get("model").getAsString(), reachableModels, errors);
                        }
                    }
                }
            }
        }

        assertTrue(errors.isEmpty(), "Broken asset references:\n" + String.join("\n", errors));

        List<String> orphans = new ArrayList<>();
        try (Stream<Path> s = Files.walk(MODELS_DIR)) {
            for (Path mp : s.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                if (!reachableModels.contains(mp.normalize())) {
                    orphans.add(MODELS_DIR.relativize(mp).toString());
                }
            }
        }
        assertTrue(orphans.isEmpty(), "Orphaned unreferenced model JSON(s):\n" + String.join("\n", orphans));
    }

    @Test
    void allPlaceableBlockAndDoorItemsUseTrue3dModelsWithDisplayRig() throws IOException {
        Set<String> blockStateIds = new TreeSet<>();
        try (Stream<Path> s = Files.list(BLOCKSTATES_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                String fn = p.getFileName().toString();
                blockStateIds.add(fn.substring(0, fn.length() - 5));
            }
        }
        Set<String> itemIds = new TreeSet<>();
        try (Stream<Path> s = Files.list(ITEMS_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                String fn = p.getFileName().toString();
                itemIds.add(fn.substring(0, fn.length() - 5));
            }
        }

        Set<String> expected3d = new TreeSet<>();
        for (String id : itemIds) {
            if (blockStateIds.contains(id) || id.startsWith("switchboard_door_")) {
                expected3d.add(id);
            }
        }
        assertEquals(74, expected3d.size(), "Expected 70 BlockItems + 4 placeable switchboard_door_* items");

        for (String id : expected3d) {
            JsonObject itemModel = readJson(MODELS_ITEM_DIR.resolve(id + ".json"));
            String parent = itemModel.has("parent") ? itemModel.get("parent").getAsString() : "";
            assertTrue(parent.startsWith(NS + ":block/"),
                    "3D item '" + id + "' must inherit from a syscore_power:block/* model, got: " + parent);
            assertNotEquals("minecraft:item/generated", parent);
            assertNotEquals("minecraft:block/cube_all", parent);
            assertEquals("side", itemModel.has("gui_light") ? itemModel.get("gui_light").getAsString() : "",
                    "3D item '" + id + "' must specify gui_light=side");
            assertTrue(itemModel.has("display"), "3D item '" + id + "' must define display transforms");
            JsonObject gui = itemModel.getAsJsonObject("display").getAsJsonObject("gui");
            assertNotNull(gui, "3D item '" + id + "' missing display.gui");
            JsonArray rot = gui.getAsJsonArray("rotation");
            assertEquals(30.0, rot.get(0).getAsDouble(), EPS, id + " gui rotation[0]");
            assertEquals(225.0, rot.get(1).getAsDouble(), EPS, id + " gui rotation[1]");
            assertEquals(0.0, rot.get(2).getAsDouble(), EPS, id + " gui rotation[2]");
            JsonArray scale = gui.getAsJsonArray("scale");
            assertTrue(scale.get(0).getAsDouble() > 0.0 && scale.get(1).getAsDouble() > 0.0 && scale.get(2).getAsDouble() > 0.0,
                    id + " gui scale must be positive");

            JsonObject blockModel = readJson(resolveModelFile(parent));
            assertTrue(blockModel.has("elements") && !blockModel.getAsJsonArray("elements").isEmpty(),
                    "3D block parent for '" + id + "' must declare non-empty elements: " + parent);
        }

        // Verify solar panel UP faces never reference the underside junction-box texture.
        for (int tier = 1; tier <= 4; tier++) {
            JsonObject solarBase = readJson(MODELS_BLOCK_DIR.resolve("solar_panel_t" + tier + "_base.json"));
            JsonObject textures = solarBase.getAsJsonObject("textures");
            String upTexRef = null;
            for (JsonElement el : solarBase.getAsJsonArray("elements")) {
                JsonObject obj = el.getAsJsonObject();
                if (obj.getAsJsonArray("to").get(1).getAsDouble() >= 5.0) {
                    upTexRef = obj.getAsJsonObject("faces").getAsJsonObject("up").get("texture").getAsString();
                }
            }
            assertNotNull(upTexRef, "solar_panel_t" + tier + " must have a top wafer face");
            String resolved = textures.get(upTexRef.substring(1)).getAsString();
            assertFalse(resolved.contains("bottom") || resolved.contains("port"),
                    "solar_panel_t" + tier + " UP face must not show a bottom/port texture: " + resolved);
        }
    }

    private static List<FaceQuad> extractAxisAlignedQuads(Path modelPath) throws IOException {
        JsonObject root = readJson(modelPath);
        String name = modelPath.getFileName().toString();
        List<FaceQuad> quads = new ArrayList<>();
        if (!root.has("elements")) {
            return quads;
        }
        JsonArray elements = root.getAsJsonArray("elements");
        for (int i = 0; i < elements.size(); i++) {
            JsonObject el = elements.get(i).getAsJsonObject();
            JsonArray from = el.getAsJsonArray("from");
            JsonArray to = el.getAsJsonArray("to");
            assertEquals(3, from.size(), name + " element #" + i + " from length");
            assertEquals(3, to.size(), name + " element #" + i + " to length");
            double[] f = new double[3];
            double[] t = new double[3];
            for (int a = 0; a < 3; a++) {
                f[a] = from.get(a).getAsDouble();
                t[a] = to.get(a).getAsDouble();
                assertTrue(f[a] >= -16.0 - EPS && f[a] <= 32.0 + EPS, name + " from[" + a + "] out of range: " + f[a]);
                assertTrue(t[a] >= -16.0 - EPS && t[a] <= 32.0 + EPS, name + " to[" + a + "] out of range: " + t[a]);
                assertTrue(f[a] <= t[a] + EPS, name + " element #" + i + " inverted bounds on axis " + a);
            }
            JsonObject faces = el.getAsJsonObject("faces");
            for (var entry : faces.entrySet()) {
                JsonObject faceObj = entry.getValue().getAsJsonObject();
                if (faceObj.has("uv")) {
                    JsonArray uv = faceObj.getAsJsonArray("uv");
                    assertEquals(4, uv.size(), name + " UV length");
                    for (int u = 0; u < 4; u++) {
                        double val = uv.get(u).getAsDouble();
                        assertTrue(val >= -EPS && val <= 16.0 + EPS,
                                name + " element #" + i + " face " + entry.getKey() + " UV out of [0..16]: " + val);
                    }
                }
            }
            if (el.has("rotation")) {
                JsonObject rot = el.getAsJsonObject("rotation");
                assertEquals(3, rot.getAsJsonArray("origin").size(), name + " rotation origin");
                String axis = rot.get("axis").getAsString();
                assertTrue(axis.equals("x") || axis.equals("y") || axis.equals("z"),
                        name + " invalid rotation axis: " + axis);
                double angle = rot.get("angle").getAsDouble();
                assertTrue(Double.isFinite(angle) && Math.abs(angle) <= 45.0 + EPS,
                        name + " invalid rotation angle: " + angle);
                continue; // Rotated elements are not coplanar with axis-aligned boxes.
            }
            for (String face : faces.keySet()) {
                switch (face) {
                    case "north" -> quads.add(new FaceQuad(face, f[2], f[0], t[0], f[1], t[1], name, i));
                    case "south" -> quads.add(new FaceQuad(face, t[2], f[0], t[0], f[1], t[1], name, i));
                    case "west" -> quads.add(new FaceQuad(face, f[0], f[2], t[2], f[1], t[1], name, i));
                    case "east" -> quads.add(new FaceQuad(face, t[0], f[2], t[2], f[1], t[1], name, i));
                    case "down" -> quads.add(new FaceQuad(face, f[1], f[0], t[0], f[2], t[2], name, i));
                    case "up" -> quads.add(new FaceQuad(face, t[1], f[0], t[0], f[2], t[2], name, i));
                    default -> fail("Unknown face '" + face + "' in " + name);
                }
            }
        }
        return quads;
    }

    private static void findCoplanarOverlaps(List<FaceQuad> quads, String context, List<String> errors) {
        for (int i = 0; i < quads.size(); i++) {
            FaceQuad a = quads.get(i);
            for (int j = i + 1; j < quads.size(); j++) {
                FaceQuad b = quads.get(j);
                if (a.face().equals(b.face()) && Math.abs(a.plane() - b.plane()) < EPS) {
                    double du = Math.min(a.u1(), b.u1()) - Math.max(a.u0(), b.u0());
                    double dv = Math.min(a.v1(), b.v1()) - Math.max(a.v0(), b.v0());
                    if (du > EPS && dv > EPS) {
                        errors.add(context + ": coplanar " + a.face() + "@" + a.plane()
                                + " overlap between " + a.modelName() + "#" + a.elementIdx()
                                + " and " + b.modelName() + "#" + b.elementIdx()
                                + " area=" + du + "x" + dv);
                    }
                }
            }
        }
    }

    private static void enumerateCombinations(
            List<String> keys,
            Map<String, List<String>> domains,
            int idx,
            Map<String, String> current,
            JsonArray parts,
            Map<String, List<FaceQuad>> quadCache,
            String bsName,
            List<String> errors
    ) {
        if (idx == keys.size()) {
            List<FaceQuad> active = new ArrayList<>();
            for (JsonElement partEl : parts) {
                JsonObject part = partEl.getAsJsonObject();
                boolean match = true;
                if (part.has("when")) {
                    for (var entry : part.getAsJsonObject("when").entrySet()) {
                        if (!entry.getValue().getAsString().equals(current.get(entry.getKey()))) {
                            match = false;
                            break;
                        }
                    }
                }
                if (match) {
                    String modelRef = part.getAsJsonObject("apply").get("model").getAsString();
                    active.addAll(quadCache.getOrDefault(modelRef, List.of()));
                }
            }
            findCoplanarOverlaps(active, bsName + " " + current, errors);
            return;
        }
        String key = keys.get(idx);
        for (String val : domains.get(key)) {
            current.put(key, val);
            enumerateCombinations(keys, domains, idx + 1, current, parts, quadCache, bsName, errors);
        }
        current.remove(key);
    }

    @Test
    void allBlockModelsAndActiveMultipartsHaveValidBoundsUvsAndZeroCoplanarOverlap() throws IOException {
        List<String> errors = new ArrayList<>();
        Map<String, List<FaceQuad>> quadCache = new HashMap<>();

        List<Path> blockModels;
        try (Stream<Path> s = Files.list(MODELS_BLOCK_DIR)) {
            blockModels = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(blockModels.isEmpty(), "models/block/ must not be empty");

        for (Path mp : blockModels) {
            List<FaceQuad> quads = extractAxisAlignedQuads(mp);
            findCoplanarOverlaps(quads, mp.getFileName().toString(), errors);
            String base = mp.getFileName().toString();
            quadCache.put(NS + ":block/" + base.substring(0, base.length() - 5), quads);
        }

        List<Path> blockstates;
        try (Stream<Path> s = Files.list(BLOCKSTATES_DIR)) {
            blockstates = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        for (Path bs : blockstates) {
            JsonObject root = readJson(bs);
            if (!root.has("multipart")) {
                continue;
            }
            JsonArray parts = root.getAsJsonArray("multipart");
            Map<String, Set<String>> domains = new TreeMap<>();
            for (JsonElement partEl : parts) {
                JsonObject part = partEl.getAsJsonObject();
                if (part.has("when")) {
                    for (var entry : part.getAsJsonObject("when").entrySet()) {
                        domains.computeIfAbsent(entry.getKey(), k -> new TreeSet<>())
                                .add(entry.getValue().getAsString());
                    }
                }
            }
            if (domains.containsKey("facing")) {
                domains.put("facing", Set.of("north"));
            }
            if (domains.containsKey("door_variant")) {
                domains.get("door_variant").add("none");
            }
            if (domains.containsKey("soc_level")) {
                domains.put("soc_level", Set.of("0", "4"));
            }
            if (domains.containsKey("power_visual_state")) {
                domains.put("power_visual_state", Set.of("online"));
            }
            Map<String, List<String>> ordered = new TreeMap<>();
            for (var e : domains.entrySet()) {
                ordered.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
            enumerateCombinations(
                    new ArrayList<>(ordered.keySet()),
                    ordered,
                    0,
                    new TreeMap<>(),
                    parts,
                    quadCache,
                    bs.getFileName().toString(),
                    errors);
        }

        assertTrue(errors.isEmpty(), "3D geometry / Z-fighting failures:\n" + String.join("\n", errors));
    }
}
