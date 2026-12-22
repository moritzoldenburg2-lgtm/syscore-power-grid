package de.mts.syscore.power.core;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.core.cable.PowerCableCatalog;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import java.io.IOException;
import java.nio.file.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PowerGridPhase1Test {
    private static String scan(Path root, String forbidden) throws IOException {
        StringBuilder hits = new StringBuilder();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                for (String line : Files.readAllLines(p)) {
                    if (line.startsWith("import ") && line.contains(forbidden)) hits.append(p).append(": ").append(line).append('\n');
                }
            }
        }
        return hits.toString();
    }

    @Test
    void kernelHasNoMinecraftImports() throws IOException {
        Path root = Path.of("src/main/java/de/mts/syscore/power/core");
        assertEquals("", scan(root, "net.minecraft."));
        assertEquals("", scan(root, "net.neoforged."));
    }

    @Test
    void noInternalCoreImports() throws IOException {
        Path root = Path.of("src/main/java");
        assertEquals("", scan(root, "de.mts.syscore.platform."));
        assertEquals("", scan(root, "de.mts.syscore.core."));
    }

    @Test
    void noClientImportsInCommonPackages() throws IOException {
        for (String pkg : new String[] {
                "src/main/java/de/mts/syscore/power/platform",
                "src/main/java/de/mts/syscore/power/registry"
        }) {
            Path root = Path.of(pkg);
            assertEquals("", scan(root, "net.minecraft.client."));
            assertEquals("", scan(root, "de.mts.syscore.power.client."));
        }
    }

    @Test
    void elevenLockoutsRegistered() {
        PowerGridLockouts.bootstrap();
        PowerGridLockouts.bootstrap();
        assertEquals(11, PowerGridLockouts.all().size());
        for (var k : PowerGridLockouts.all()) {
            assertNotNull(k);
        }
        assertNotNull(LockoutReason.class);
    }

    @Test
    void sevenCables() {
        assertEquals(7, PowerCableCatalog.all().size());
    }

    @Test
    void specsMatchTiersAndLoss() {
        for (var c : PowerCableCatalog.all()) {
            assertEquals(c.tier().nominalWatts(), c.maxWatts(), c.id());
            assertEquals(c.tier().defaultVoltage(), c.voltage(), c.id());
            assertEquals(1000.0, c.deliveredWatts(1000.0, 0), 1e-9);
            assertEquals(1000.0 * Math.pow(1 - c.lossPerBlock(), 10), c.deliveredWatts(1000.0, 10), 1e-6);
        }
    }
}
