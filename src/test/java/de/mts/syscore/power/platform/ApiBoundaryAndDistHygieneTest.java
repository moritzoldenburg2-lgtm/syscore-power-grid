package de.mts.syscore.power.platform;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiBoundaryAndDistHygieneTest {

    private static final Pattern BLOCK_COMMENTS = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENTS = Pattern.compile("//[^\\n]*");

    @Test
    void pureApiPackagesContainNoMinecraftNeoForgeOrInternalReferences() throws IOException {
        List<Path> pureDirs = List.of(
                Path.of("src/main/java/de/mts/syscore/power/api/cabinet"),
                Path.of("src/main/java/de/mts/syscore/power/api/scada")
        );
        List<String> forbidden = List.of(
                "net.minecraft.",
                "net.neoforged.",
                "de.mts.syscore.power.core.",
                "de.mts.syscore.power.platform.",
                "de.mts.syscore.power.registry.",
                "de.mts.syscore.power.client."
        );

        // Scan top-level api package files (excluding api/platform).
        try (Stream<Path> files = Files.list(Path.of("src/main/java/de/mts/syscore/power/api"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                assertNoForbidden(file, forbidden);
            }
        }
        for (Path dir : pureDirs) {
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    assertNoForbidden(file, forbidden);
                }
            }
        }
    }

    @Test
    void apiPlatformPackageContainsNoClientOrInternalReferences() throws IOException {
        Path platformApi = Path.of("src/main/java/de/mts/syscore/power/api/platform");
        List<String> forbidden = List.of(
                ".client.",
                "net.minecraft.client.",
                "de.mts.syscore.power.core.",
                "de.mts.syscore.power.platform.",
                "de.mts.syscore.power.registry."
        );
        try (Stream<Path> files = Files.walk(platformApi)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                assertNoForbidden(file, forbidden);
            }
        }
    }

    private static void assertNoForbidden(Path file, List<String> forbiddenTokens) throws IOException {
        String source = Files.readString(file, StandardCharsets.UTF_8);
        String stripped = LINE_COMMENTS.matcher(BLOCK_COMMENTS.matcher(source).replaceAll("")).replaceAll("");
        for (String token : forbiddenTokens) {
            assertTrue(!stripped.contains(token),
                    "Forbidden reference '" + token + "' found in " + file);
        }
    }
}
