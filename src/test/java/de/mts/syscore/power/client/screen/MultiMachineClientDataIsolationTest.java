package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.MachineState;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.CabinetRole;
import de.mts.syscore.power.core.cabinet.DoorVariant;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies per-BlockPos snapshot isolation, bounded LRU eviction, and Phase-3 HMI vertical bounds. */
class MultiMachineClientDataIsolationTest {

    @BeforeEach
    @AfterEach
    void resetCaches() {
        SwitchboardClientData.clearCache();
        TransformerClientData.clearCache();
        FeConverterClientData.clearCache();
    }

    @Test
    void switchboardClientDataIsolatesPositions() {
        BlockPos posA = new BlockPos(10, 64, 10);
        BlockPos posB = new BlockPos(50, 64, 50);
        BlockPos unknown = new BlockPos(99, 64, 99);

        SwitchboardClientData snapA = new SwitchboardClientData(
                CabinetRole.FEEDER, BreakerPosition.CLOSED, false, 15_000L, UflsPriority.P1,
                DoorVariant.NONE, false, PowerVisualState.ONLINE, MachineState.RUNNING,
                LockoutReason.NONE, 20_000.0, 2.5, 50_000.0, 100_000.0, 50.0, 50.0, true, List.of(), 4);
        SwitchboardClientData snapB = new SwitchboardClientData(
                CabinetRole.OUTGOING, BreakerPosition.OPEN, true, 5_000L, UflsPriority.P4,
                DoorVariant.SOLID, false, PowerVisualState.LOCKOUT, MachineState.LOCKOUT,
                LockoutReason.NONE, 0.0, 0.0, 0.0, 15_000.0, 49.0, 0.0, false, List.of(), 1);

        SwitchboardClientData.set(posA, snapA);
        SwitchboardClientData.set(posB, snapB);

        assertEquals(20_000.0, SwitchboardClientData.get(posA).volts());
        assertEquals(BreakerPosition.CLOSED, SwitchboardClientData.get(posA).breakerPosition());
        assertFalse(SwitchboardClientData.get(posA).lotoLocked());

        assertEquals(0.0, SwitchboardClientData.get(posB).volts());
        assertTrue(SwitchboardClientData.get(posB).lotoLocked());

        assertEquals(BreakerPosition.OPEN, SwitchboardClientData.get(unknown).breakerPosition());
        assertFalse(SwitchboardClientData.get(unknown).lotoLocked(), "Unknown pos must not inherit posB LOTO");
    }

    @Test
    void transformerClientDataIsolatesPositions() {
        BlockPos posA = new BlockPos(10, 64, 10);
        BlockPos posB = new BlockPos(50, 64, 50);
        BlockPos unknown = new BlockPos(99, 64, 99);

        TransformerClientData snapA = new TransformerClientData(
                posA, 4, true, false, TransformerMode.STEP_UP, TapSetting.PLUS_2_5,
                PowerVisualState.ONLINE, VoltageTier.LV_1KV, VoltageTier.MV_20KV,
                2_500_000L, 2_500_000L, 10_000.0, 9_800.0, 200.0, 0.98, 42.0,
                8_000, 8_000, 4_000, "transformer_oil", LockoutReason.NONE);
        TransformerClientData snapB = new TransformerClientData(
                posB, 7, false, true, TransformerMode.ISOLATED, TapSetting.MINUS_5,
                PowerVisualState.LOCKOUT, VoltageTier.MV_20KV, VoltageTier.EHV_380KV,
                250_000_000L, 250_000_000L, 0.0, 0.0, 0.0, 0.995, 25.0,
                0, 32_000, 16_000, "sf6_gas", LockoutReason.NONE);

        TransformerClientData.set(snapA);
        TransformerClientData.set(snapB);

        assertEquals(9_800.0, TransformerClientData.get(posA).outputWatts());
        assertEquals(4, TransformerClientData.get(posA).tierLevel());
        assertTrue(TransformerClientData.get(posA).formed());

        assertEquals(7, TransformerClientData.get(posB).tierLevel());
        assertTrue(TransformerClientData.get(posB).lotoLocked());

        assertEquals(1, TransformerClientData.get(unknown).tierLevel());
        assertFalse(TransformerClientData.get(unknown).formed());
    }

    @Test
    void feConverterClientDataIsolatesPositions() {
        BlockPos posA = new BlockPos(10, 64, 10);
        BlockPos posB = new BlockPos(50, 64, 50);
        BlockPos unknown = new BlockPos(99, 64, 99);

        FeConverterClientData snapA = new FeConverterClientData(
                posA, 4, true, false, ConverterDirection.FE_TO_GRID, PowerVisualState.ONLINE,
                VoltageTier.LV_1KV, 2_500_000L, 2_500_000L, 12_000.0, 500L, 450_000L, 500_000L,
                0.96, 36.0, 0, 0, 0, LockoutReason.NONE);
        FeConverterClientData snapB = new FeConverterClientData(
                posB, 1, false, true, ConverterDirection.STANDBY, PowerVisualState.LOCKOUT,
                VoltageTier.AC_230V, 15_000L, 15_000L, 0.0, 0L, 0L, 60_000L,
                0.93, 25.0, 0, 0, 0, LockoutReason.NONE);

        FeConverterClientData.set(snapA);
        FeConverterClientData.set(snapB);

        assertEquals(ConverterDirection.FE_TO_GRID, FeConverterClientData.get(posA).direction());
        assertEquals(450_000L, FeConverterClientData.get(posA).feBuffer());

        assertEquals(ConverterDirection.STANDBY, FeConverterClientData.get(posB).direction());
        assertTrue(FeConverterClientData.get(posB).lotoLocked());

        assertEquals(0L, FeConverterClientData.get(unknown).feBuffer());
        assertFalse(FeConverterClientData.get(unknown).lotoLocked());
    }

    @Test
    void cachesEnforceBoundedLruEviction() {
        for (int i = 0; i < 80; i++) {
            BlockPos pos = new BlockPos(i, 64, 0);
            TransformerClientData.set(new TransformerClientData(
                    pos, (i % 8) + 1, true, false, TransformerMode.AUTO_BIDIRECTIONAL, TapSetting.NOMINAL,
                    PowerVisualState.IDLE, VoltageTier.LV_1KV, VoltageTier.MV_20KV,
                    15_000L, 15_000L, i, i, 0.0, 0.94, 25.0, 0, 0, 0, "", LockoutReason.NONE));
        }
        // Oldest position (0) should have been evicted back to DEFAULT (outputWatts == 0.0, formed == false)
        assertFalse(TransformerClientData.get(new BlockPos(0, 64, 0)).formed());
        // Most recent position (79) must still be present
        assertEquals(79.0, TransformerClientData.get(new BlockPos(79, 64, 0)).outputWatts());
        assertTrue(TransformerClientData.get(new BlockPos(79, 64, 0)).formed());
    }

    @Test
    void phase3ScreensHaveZeroOverlapFor8LineTelemetryBox() {
        assertEquals(212, TransformerScreen.PANEL_H);
        assertEquals(212, FeConverterScreen.PANEL_H);
        int eightLineHudHeight = 16 + 8 * 10; // 96 px
        int barOffsetY = 132;
        assertTrue(barOffsetY - eightLineHudHeight >= 8, "Need >= 8px gap below 8-line HUD box");
        assertTrue(barOffsetY + 18 <= TransformerScreen.PANEL_H - 24 - TransformerScreen.PANEL_PADDING);
        assertTrue(barOffsetY + 18 <= FeConverterScreen.PANEL_H - 24 - FeConverterScreen.PANEL_PADDING);
    }
}
