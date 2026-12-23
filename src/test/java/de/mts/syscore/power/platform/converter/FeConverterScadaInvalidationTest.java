package de.mts.syscore.power.platform.converter;

import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.api.scada.ScadaCommand;
import de.mts.syscore.power.api.scada.ScadaCommandResult;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.converter.FeConverterState;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Fix A3: SCADA {@link ScadaCommand.SetConverterDirection} routes through the same
 * direction-change pipeline as local HMI control, invalidating {@code boundGridBushing},
 * {@code boundFePort}, and controller capabilities and triggering dirty/sync updates.
 */
class FeConverterScadaInvalidationTest {

    @Test
    void scadaSetConverterDirectionInvalidatesBoundBushingAndMatchesHmiPipeline() {
        FeConverterState state = new FeConverterState(PowerTiers.PT3);
        BlockPos bushingPos = new BlockPos(4, 66, 4);
        BlockPos portPos = new BlockPos(4, 64, 5);
        BlockPos ctrlPos = new BlockPos(4, 64, 4);

        List<BlockPos> invalidated = new ArrayList<>();
        AtomicInteger syncCount = new AtomicInteger();

        java.util.function.Consumer<ConverterDirection> setDirection = dir ->
                FeConverterControllerBlockEntity.applyDirectionChange(
                        state, dir, true, bushingPos, portPos, ctrlPos, invalidated::add, syncCount::incrementAndGet);

        // 1) Switch STANDBY -> FE_TO_GRID via SCADA.
        ScadaCommandResult r1 = FeConverterControllerBlockEntity.dispatchScadaCommand(
                state,
                new ScadaCommand.SetConverterDirection("FE_TO_GRID"),
                setDirection,
                limit -> {
                },
                () -> false);
        assertEquals(ScadaCommandResult.APPLIED, r1);
        assertEquals(ConverterDirection.FE_TO_GRID, state.direction());
        assertEquals(List.of(bushingPos, portPos, ctrlPos), invalidated);
        assertEquals(1, syncCount.get());

        // 2) Switch FE_TO_GRID -> GRID_TO_FE (case-insensitive) via SCADA.
        invalidated.clear();
        ScadaCommandResult r2 = FeConverterControllerBlockEntity.dispatchScadaCommand(
                state,
                new ScadaCommand.SetConverterDirection("grid_to_fe"),
                setDirection,
                limit -> {
                },
                () -> false);
        assertEquals(ScadaCommandResult.APPLIED, r2);
        assertEquals(ConverterDirection.GRID_TO_FE, state.direction());
        assertEquals(List.of(bushingPos, portPos, ctrlPos), invalidated);
        assertEquals(2, syncCount.get());

        // 3) Switch GRID_TO_FE -> STANDBY via SCADA.
        invalidated.clear();
        ScadaCommandResult r3 = FeConverterControllerBlockEntity.dispatchScadaCommand(
                state,
                new ScadaCommand.SetConverterDirection("STANDBY"),
                setDirection,
                limit -> {
                },
                () -> false);
        assertEquals(ScadaCommandResult.APPLIED, r3);
        assertEquals(ConverterDirection.STANDBY, state.direction());
        assertEquals(List.of(bushingPos, portPos, ctrlPos), invalidated);
        assertEquals(3, syncCount.get());

        // 4) Invalid and null arguments reject cleanly without invalidating or syncing.
        invalidated.clear();
        assertEquals(ScadaCommandResult.REJECTED_INVALID_ARGUMENT,
                FeConverterControllerBlockEntity.dispatchScadaCommand(
                        state, new ScadaCommand.SetConverterDirection("INVALID_DIR"),
                        setDirection, l -> {
                        }, () -> false));
        assertEquals(ScadaCommandResult.REJECTED_INVALID_ARGUMENT,
                FeConverterControllerBlockEntity.dispatchScadaCommand(
                        state, new ScadaCommand.SetConverterDirection(null),
                        setDirection, l -> {
                        }, () -> false));
        assertTrue(invalidated.isEmpty());
        assertEquals(3, syncCount.get());

        // 5) LOTO-locked converter rejects SCADA direction switch without invalidation or sync.
        assertTrue(state.setLotoLocked(true, UUID.randomUUID()));
        assertEquals(ScadaCommandResult.REJECTED_LOTO_LOCKED,
                FeConverterControllerBlockEntity.dispatchScadaCommand(
                        state, new ScadaCommand.SetConverterDirection("FE_TO_GRID"),
                        setDirection, l -> {
                        }, () -> false));
        assertEquals(ConverterDirection.STANDBY, state.direction());
        assertTrue(invalidated.isEmpty());
        assertEquals(3, syncCount.get());
    }
}
