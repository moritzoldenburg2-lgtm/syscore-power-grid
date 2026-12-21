package de.mts.syscore.power.core;

import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.CabinetBayState;
import de.mts.syscore.power.core.cabinet.InstallResult;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for terminal module (clamp) installation with distinguishable rejection reasons.
 * Pure Java kernel test: no Minecraft classes involved.
 */
class PowerGridClampInstallTest {

    private static CabinetBayState bayOf(int tierLevel) {
        return new CabinetBayState(tierLevel);
    }

    @Test
    void lvModuleInstallsInPt1LvCabinet() {
        // PT1 defaults to 230 V AC -> HALF_BLOCK_LV class.
        IPowerTier pt1 = PowerTiers.byLevel(1).orElseThrow();
        CabinetBayState bay = new CabinetBayState(pt1);
        InstallResult result = bay.installModuleWithResult(TerminalModuleKind.FEED_THROUGH_CLAMP);
        assertEquals(InstallResult.OK, result);
        assertTrue(result.isSuccess());
        assertEquals(1, bay.modules().size());
    }

    @Test
    void itUpsClampAllowedOn230VAndExotic48V() {
        IPowerTier pt1 = PowerTiers.byLevel(1).orElseThrow(); // 230 V AC
        CabinetBayState bay = new CabinetBayState(pt1);
        assertEquals(InstallResult.OK, bay.installModuleWithResult(TerminalModuleKind.IT_UPS_FEED_CLAMP));
    }

    @Test
    void itUpsClampRejectedOnHigherLvVoltage() {
        // PT3 (1 kV LV): HALF_BLOCK_LV class matches, but IT/UPS clamp is 230 V / 48 V only.
        CabinetBayState bay = bayOf(3);
        InstallResult result = bay.installModuleWithResult(TerminalModuleKind.IT_UPS_FEED_CLAMP);
        assertEquals(InstallResult.WRONG_VOLTAGE, result);
        assertFalse(result.isSuccess());
        assertTrue(bay.modules().isEmpty());
    }

    @Test
    void lvModuleRejectedInHvCabinet() {
        // PT5 (20 kV MV) -> FULL_BLOCK_HV class.
        CabinetBayState bay = bayOf(5);
        InstallResult result = bay.installModuleWithResult(TerminalModuleKind.FEED_THROUGH_CLAMP);
        assertEquals(InstallResult.WRONG_CLASS, result);
        assertTrue(bay.modules().isEmpty());
    }

    @Test
    void hvModuleRejectedInLvCabinet() {
        CabinetBayState bay = bayOf(1); // 230 V AC -> HALF_BLOCK_LV
        InstallResult result = bay.installModuleWithResult(TerminalModuleKind.HV_BREAKER_CLAMP);
        assertEquals(InstallResult.WRONG_CLASS, result);
        assertTrue(bay.modules().isEmpty());
    }

    @Test
    void hvModuleInstallsInHvCabinet() {
        CabinetBayState bay = bayOf(5); // 20 kV MV -> FULL_BLOCK_HV
        assertEquals(InstallResult.OK, bay.installModuleWithResult(TerminalModuleKind.HV_FEED_THROUGH_CLAMP));
        assertEquals(1, bay.modules().size());
    }

    @Test
    void slotLimitIsFourAndReportsFull() {
        CabinetBayState bay = bayOf(5); // HV cabinet accepts any non-230-only HV module
        for (int i = 0; i < CabinetBayState.SLOT_LIMIT; i++) {
            assertEquals(InstallResult.OK, bay.installModuleWithResult(TerminalModuleKind.HV_FEED_THROUGH_CLAMP));
        }
        assertEquals(CabinetBayState.SLOT_LIMIT, bay.modules().size());
        InstallResult overflow = bay.installModuleWithResult(TerminalModuleKind.ISOLATOR_LOTO_CLAMP);
        assertEquals(InstallResult.MODULE_FULL, overflow);
        assertFalse(overflow.isSuccess());
    }

    @Test
    void booleanApiDelegatesToResultApi() {
        CabinetBayState bay = bayOf(1);
        assertTrue(bay.installModule(TerminalModuleKind.FEED_THROUGH_CLAMP));
        // Fill remaining slots, then the boolean API must report false on overflow.
        for (int i = 0; i < CabinetBayState.SLOT_LIMIT - 1; i++) {
            assertTrue(bay.installModule(TerminalModuleKind.BREAKER_CLAMP));
        }
        assertFalse(bay.installModule(TerminalModuleKind.METERING_CLAMP));
    }

    @Test
    void removeModuleFreesSlot() {
        CabinetBayState bay = bayOf(5);
        for (int i = 0; i < CabinetBayState.SLOT_LIMIT; i++) {
            bay.installModuleWithResult(TerminalModuleKind.HV_FEED_THROUGH_CLAMP);
        }
        assertTrue(bay.removeModule(TerminalModuleKind.HV_FEED_THROUGH_CLAMP));
        assertEquals(InstallResult.OK, bay.installModuleWithResult(TerminalModuleKind.ISOLATOR_LOTO_CLAMP));
    }
}