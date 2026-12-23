package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.power.api.cabinet.ITerminalModuleDescriptor;
import de.mts.syscore.power.api.cabinet.TerminalModuleRegistry;
import de.mts.syscore.power.api.scada.ScadaCommand;
import de.mts.syscore.power.api.scada.ScadaCommandResult;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScadaAndOpenClampRegistryTest {

    @Test
    void externalClampRegistersInstallsOnLvAndRejectsHvAndDuplicates() {
        Key key = new Key("syscore_it", "scada_telemetry_clamp");
        ITerminalModuleDescriptor desc = TerminalModuleRegistry.get(key)
                .orElseGet(() -> TerminalModuleRegistry.register(ITerminalModuleDescriptor.of(key, false, false)));

        // Duplicate registration with a different instance must throw.
        ITerminalModuleDescriptor conflicting = ITerminalModuleDescriptor.of(key, false, false);
        assertThrows(IllegalArgumentException.class, () -> TerminalModuleRegistry.register(conflicting));

        // Same instance registration is idempotent.
        assertEquals(desc, TerminalModuleRegistry.register(desc));

        CabinetBayState lvBay = new CabinetBayState(1);
        assertEquals(InstallResult.OK, lvBay.installModuleWithResult(key));
        assertTrue(lvBay.hasModule(key));
        assertEquals(1, lvBay.installedModuleKeys().size());
        assertEquals(0, lvBay.modules().size()); // external clamps are excluded from legacy enum projection

        CabinetBayState hvBay = new CabinetBayState(4);
        assertEquals(InstallResult.WRONG_CLASS, hvBay.installModuleWithResult(key));
        assertFalse(hvBay.hasModule(key));
    }

    @Test
    void legacyEnumNameResolvesToCanonicalBuiltInKey() {
        var resolved = TerminalModuleRegistry.resolve("FEED_THROUGH_CLAMP");
        assertTrue(resolved.isPresent());
        assertEquals(new Key("syscore_power", "feed_through_clamp"), resolved.get().id());
        assertEquals(TerminalModuleRegistry.FEED_THROUGH_CLAMP.id(), resolved.get().id());
    }

    @Test
    void scadaCommandHierarchyContainsNoRemoteLotoCommand() {
        Class<?>[] permitted = ScadaCommand.class.getPermittedSubclasses();
        assertTrue(permitted != null && permitted.length > 0);
        for (Class<?> cls : permitted) {
            assertFalse(cls.getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("loto"),
                    "SCADA must never expose a remote LOTO command: " + cls.getName());
        }
    }

    @Test
    void bayScadaInvariantsEnforceLockoutAndLotoOverMotorizedClose() {
        CabinetBayState bay = new CabinetBayState(1);
        bay.setDoorVariant(DoorVariant.SOLID);
        bay.setDoorOpen(false);
        assertTrue(bay.isDoorBlocking());

        // Motorized remote close bypasses door interlock when healthy and unlocked.
        assertTrue(bay.closeBreaker());
        assertTrue(bay.isConducting());

        // Active lockout / TRIPPED rejects close until reset.
        bay.applyLockout(PowerGridLockouts.OVERLOAD_TRIP);
        assertFalse(bay.closeBreaker());
        assertEquals(BreakerPosition.TRIPPED, bay.breakerPosition());
        assertFalse(bay.isConducting());

        // LOTO overrides everything and blocks reset/close.
        bay.setLotoLocked(true, UUID.randomUUID());
        assertFalse(bay.resetTrip());
        assertFalse(bay.closeBreaker());
        assertFalse(bay.isConducting());
        assertEquals(ScadaCommandResult.REJECTED_LOTO_LOCKED, ScadaCommandResult.valueOf("REJECTED_LOTO_LOCKED"));
    }
}
