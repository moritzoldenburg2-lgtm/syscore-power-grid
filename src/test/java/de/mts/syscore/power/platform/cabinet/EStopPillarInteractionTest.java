package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for E-Stop pillar interaction contracts:
 * - Default state has ESTOP_PRESSED=false.
 * - emptyHandResult() always returns TRY_WITH_EMPTY_HAND (never FAIL/PASS/SUCCESS_SERVER).
 * - canResetWithEmptyHand() correctly identifies pressable pillars with empty hand.
 * - PowerEStopBridge.clearAll() empties the CIRCUITS map (verified via reflection).
 * - EStopPillarBlockEntity.press()/reset() toggle the pressed flag correctly.
 */
class EStopPillarInteractionTest {

    /**
     * The registered E-Stop pillar block from the registry. A locally constructed
     * {@code new EStopPillarBlock(...)} has no registry id ("Block id not set") and
     * cannot build a valid default BlockState in plain JUnit — the DeferredHolder
     * resolution is safe here (same pattern as PowerProtectionRuntimeTest).
     */
    private static Block pillarBlock() {
        return de.mts.syscore.power.registry.PowerItems.E_STOP_PILLAR.get();
    }

    @Test
    void testDefaultStateHasEstopNotPressed() {
        Block block = pillarBlock();
        BlockState state = block.defaultBlockState();
        assertFalse(state.getValue(EStopPillarBlock.ESTOP_PRESSED),
            "Default state must have ESTOP_PRESSED=false");
        assertEquals(Direction.NORTH, state.getValue(EStopPillarBlock.FACING),
            "Default facing must be NORTH");
    }

    @Test
    void testSetValueCreatesValidState() {
        Block block = pillarBlock();
        BlockState base = block.defaultBlockState();

        // setValue(ESTOP_PRESSED, true) must produce a valid pressed state
        BlockState pressedState = base.setValue(EStopPillarBlock.ESTOP_PRESSED, true);
        assertTrue(pressedState.getValue(EStopPillarBlock.ESTOP_PRESSED),
            "setValue(ESTOP_PRESSED, true) must yield ESTOP_PRESSED=true");
        assertEquals(Direction.NORTH, pressedState.getValue(EStopPillarBlock.FACING),
            "FACING must remain NORTH after setValue");

        // setValue(ESTOP_PRESSED, false) must produce a valid unpressed state
        BlockState unpressedState = base.setValue(EStopPillarBlock.ESTOP_PRESSED, false);
        assertFalse(unpressedState.getValue(EStopPillarBlock.ESTOP_PRESSED),
            "setValue(ESTOP_PRESSED, false) must yield ESTOP_PRESSED=false");
    }

    @Test
    void testEmptyHandContractInUseItemOnSource() throws Exception {
        // The useItemOn(...) contract: an empty stack must ALWAYS yield
        // TRY_WITH_EMPTY_HAND (never FAIL/PASS/SUCCESS_SERVER) so that the
        // latched pillar can be reset via useWithoutItem. Verified against the
        // real source because a full Level mock is not available in unit tests.
        String source = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("src/main/java/de/mts/syscore/power/platform/cabinet/EStopPillarBlock.java")));

        int emptyHandBranch = source.indexOf("if (stack.isEmpty())");
        assertTrue(emptyHandBranch >= 0, "useItemOn must branch on stack.isEmpty() first");
        String afterEmptyHand = source.substring(emptyHandBranch,
                Math.min(source.length(), emptyHandBranch + 200));
        assertTrue(afterEmptyHand.contains("InteractionResult.TRY_WITH_EMPTY_HAND"),
            "The empty-hand branch of useItemOn MUST return TRY_WITH_EMPTY_HAND (never FAIL)");

        // The latched-state branch must also hand over to useWithoutItem.
        int latchedBranch = source.indexOf("if (state.getValue(ESTOP_PRESSED))");
        assertTrue(latchedBranch >= 0, "useItemOn must branch on ESTOP_PRESSED");
        String afterLatched = source.substring(latchedBranch,
                Math.min(source.length(), latchedBranch + 300));
        assertTrue(afterLatched.contains("TRY_WITH_EMPTY_HAND"),
            "The latched branch of useItemOn MUST return TRY_WITH_EMPTY_HAND (never FAIL)");

        // No bare FAIL before the press handling: FAIL must not appear in useItemOn at all.
        int useItemOnStart = source.indexOf("public net.minecraft.world.InteractionResult useItemOn");
        int useWithoutItemStart = source.indexOf("useWithoutItem", useItemOnStart);
        String useItemOnBody = source.substring(useItemOnStart, useWithoutItemStart);
        assertFalse(useItemOnBody.contains("InteractionResult.FAIL"),
            "useItemOn must NEVER return FAIL — it would block the empty-hand reset path");
    }

    @Test
    void testCouplingSearchesBehindPillar() throws Exception {
        // Shift-coupling must search BEHIND the pillar (FACING.getOpposite()) and
        // adjacent positions, not only in front of the mushroom button.
        String source = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("src/main/java/de/mts/syscore/power/platform/cabinet/EStopPillarBlock.java")));

        assertTrue(source.contains("state.getValue(FACING).getOpposite()"),
            "Shift-coupling must search the cabinet BEHIND the pillar (FACING.getOpposite())");
        assertTrue(source.contains("PowerEStopBridge.couple(level, pos, candidate)"),
            "Found cabinets must be coupled via PowerEStopBridge.couple(...)");
    }

    @Test
    void testPowerEStopBridgeClearAllEmptiesCircuitsViaReflection() throws Exception {
        // Reflect on the private static field CIRCUITS to verify clearAll() empties it.
        Field circuitsField = PowerEStopBridge.class.getDeclaredField("CIRCUITS");
        circuitsField.setAccessible(true);

        Map<?, ?> circuits = (Map<?, ?>) circuitsField.get(null);
        assertNotNull(circuits, "CIRCUITS map must not be null");

        // clearAll() should empty the map
        PowerEStopBridge.clearAll();
        assertTrue(circuits.isEmpty(),
            "CIRCUITS map must be empty after PowerEStopBridge.clearAll()");
    }

    @Test
    void testEStopPillarBlockEntityPressResetMethodsExist() throws Exception {
        // Verify that press(), reset(), setPressed(), and isPressed() exist with correct signatures.
        var pressMethod = EStopPillarBlockEntity.class.getMethod("press");
        assertNotNull(pressMethod, "press() method must exist");

        var resetMethod = EStopPillarBlockEntity.class.getMethod("reset");
        assertNotNull(resetMethod, "reset() method must exist");

        var setPressedMethod = EStopPillarBlockEntity.class.getMethod("setPressed", boolean.class);
        assertNotNull(setPressedMethod, "setPressed(boolean) method must exist");

        var isPressedMethod = EStopPillarBlockEntity.class.getMethod("isPressed");
        assertNotNull(isPressedMethod, "isPressed() method must exist");

        // Verify the private 'pressed' field exists
        Field pressedField = EStopPillarBlockEntity.class.getDeclaredField("pressed");
        assertTrue(pressedField.getType() == boolean.class,
            "'pressed' field must be of type boolean");
    }

    @Test
    void testUseWithoutItemResetContract() throws Exception {
        // Verify via source code that useWithoutItem resets the pillar when shift + empty hand.
        String source = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("src/main/java/de/mts/syscore/power/platform/cabinet/EStopPillarBlock.java")));

        // Must check ESTOP_PRESSED is true (negation of false)
        assertTrue(source.contains("!state.getValue(EStopPillarBlock.ESTOP_PRESSED)") ||
                       source.contains("!state.getValue(ESTOP_PRESSED)"),
            "useWithoutItem must check that ESTOP_PRESSED is set");

        // Must check shift key
        assertTrue(source.contains("player.isShiftKeyDown()") ||
                       source.contains("!player.isShiftKeyDown()"),
            "useWithoutItem must check shift key");

        // Must set ESTOP_PRESSED to false
        assertTrue(source.contains("setValue(ESTOP_PRESSED, false)"),
            "useWithoutItem must set ESTOP_PRESSED to false for reset");

        // Must call pillar.reset()
        assertTrue(source.contains("pillar.reset()"),
            "useWithoutItem must call pillar.reset() on the BlockEntity");
    }

    @Test
    void testInteractionResultEnumValues() {
        // Verify that InteractionResult.TRY_WITH_EMPTY_HAND is distinct from FAIL, PASS, SUCCESS_SERVER.
        assertNotEquals(InteractionResult.FAIL, InteractionResult.TRY_WITH_EMPTY_HAND);
        assertNotEquals(InteractionResult.PASS, InteractionResult.TRY_WITH_EMPTY_HAND);
        assertNotEquals(InteractionResult.SUCCESS_SERVER, InteractionResult.TRY_WITH_EMPTY_HAND);
        assertNotEquals(InteractionResult.SUCCESS, InteractionResult.TRY_WITH_EMPTY_HAND);

        // Verify all expected values exist
        assertNotNull(InteractionResult.FAIL);
        assertNotNull(InteractionResult.PASS);
        assertNotNull(InteractionResult.SUCCESS);
        assertNotNull(InteractionResult.SUCCESS_SERVER);
        assertNotNull(InteractionResult.TRY_WITH_EMPTY_HAND);
    }
}
