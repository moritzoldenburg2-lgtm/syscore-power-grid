package de.mts.syscore.power.gametest;

import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.PatternRequirement;
import de.mts.syscore.api.platform.SysCoreCapabilities;
import de.mts.syscore.api.power.IGridFrequencyProvider;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.api.platform.SysCorePowerCapabilities;
import de.mts.syscore.power.api.scada.IScadaNode;
import de.mts.syscore.power.api.scada.ScadaCommand;
import de.mts.syscore.power.api.scada.ScadaCommandResult;
import de.mts.syscore.power.core.cabinet.BreakerPosition;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cabinet.UflsPriority;
import de.mts.syscore.power.core.converter.ConverterDirection;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.core.storage.StorageMode;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlockEntity;
import de.mts.syscore.power.platform.cabinet.PowerEStopBridge;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlock;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.generation.GeneratorBlock;
import de.mts.syscore.power.platform.generation.GeneratorBlockEntity;
import de.mts.syscore.power.platform.protection.PowerProtectionRuntime;
import de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlock;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
import de.mts.syscore.power.registry.PowerBlocks;
import de.mts.syscore.power.registry.PowerItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * In-world NeoForge 26.1.2 GameTests validating multiblock formation/de-formation,
 * end-to-end generator -> switchboard -> FE converter active energy push, 48V exotic UPS
 * round-trip backup over AC_230V, and E-Stop / LOTO / SCADA / UFLS safety behavior.
 * <p>
 * Contains zero client/Jade/JEI references so dedicated servers run cleanly.
 * </p>
 */
public final class PowerGameTests {

    private static final String NS = SysCorePowerConstants.MOD_ID;
    private static final Identifier ENV_ID = Identifier.fromNamespaceAndPath(NS, "default");
    private static final Identifier EMPTY_STRUCT = Identifier.fromNamespaceAndPath(NS, "empty_16x16x16");

    private static final ResourceKey<Consumer<GameTestHelper>> FN_MULTIBLOCK = fnKey("multiblock_formation_and_deformation");
    private static final ResourceKey<Consumer<GameTestHelper>> FN_POWER_FLOW = fnKey("end_to_end_power_flow_and_fe_push");
    private static final ResourceKey<Consumer<GameTestHelper>> FN_EXOTIC_UPS = fnKey("exotic_48v_ups_round_trip");
    private static final ResourceKey<Consumer<GameTestHelper>> FN_SAFETY = fnKey("safety_estop_loto_scada_and_ufls");

    private PowerGameTests() {
    }

    private static ResourceKey<Consumer<GameTestHelper>> fnKey(String path) {
        return ResourceKey.create(Registries.TEST_FUNCTION, Identifier.fromNamespaceAndPath(NS, path));
    }

    public static void onRegisterTestFunctions(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.TEST_FUNCTION)) {
            return;
        }
        event.register(Registries.TEST_FUNCTION, FN_MULTIBLOCK.identifier(),
                () -> PowerGameTests::testMultiblockFormationAndDeformation);
        event.register(Registries.TEST_FUNCTION, FN_POWER_FLOW.identifier(),
                () -> PowerGameTests::testEndToEndPowerFlowAndFePush);
        event.register(Registries.TEST_FUNCTION, FN_EXOTIC_UPS.identifier(),
                () -> PowerGameTests::testExotic48vUpsRoundTrip);
        event.register(Registries.TEST_FUNCTION, FN_SAFETY.identifier(),
                () -> PowerGameTests::testSafetyEStopLotoScadaAndUfls);
    }

    public static void onRegisterGameTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(
                ENV_ID, new TestEnvironmentDefinition.AllOf(List.of()));
        register(event, env, FN_MULTIBLOCK, 120);
        register(event, env, FN_POWER_FLOW, 160);
        register(event, env, FN_EXOTIC_UPS, 180);
        register(event, env, FN_SAFETY, 160);
    }

    private static void register(RegisterGameTestsEvent event,
                                 Holder<TestEnvironmentDefinition<?>> env,
                                 ResourceKey<Consumer<GameTestHelper>> fnKey,
                                 int maxTicks) {
        var data = new TestData<>(env, EMPTY_STRUCT, maxTicks, 0, true);
        event.registerTest(fnKey.identifier(), new FunctionGameTestInstance(fnKey, data));
    }

    // ---- Test 1: Multiblock Formation & De-Formation ----

    private static void testMultiblockFormationAndDeformation(GameTestHelper helper) {
        BlockPos trRel = new BlockPos(3, 2, 3);
        BlockPos cvRel = new BlockPos(10, 2, 3);

        placeBlueprint(helper, PowerMultiblockBlueprints.transformer(4), trRel, Direction.NORTH,
                Map.of(
                        new NodePos(-1, 3, 0), PowerMultiblockBlueprints.BUSHING_20KV,
                        new NodePos(1, 3, 0), PowerMultiblockBlueprints.BUSHING_1KV
                ));
        placeBlueprint(helper, PowerMultiblockBlueprints.converter(1), cvRel, Direction.NORTH,
                Map.of(new NodePos(0, 2, 0), PowerMultiblockBlueprints.BUSHING_230V));

        BlockPos trCasingToBreak = trRel.offset(0, 0, 2);
        BlockPos cvCasingToBreak = cvRel.offset(1, 0, 0);

        helper.runAfterDelay(5, () -> {
            BlockState trState = helper.getLevel().getBlockState(helper.absolutePos(trRel));
            BlockState cvState = helper.getLevel().getBlockState(helper.absolutePos(cvRel));
            helper.assertTrue(trState.getValue(TransformerControllerBlock.FORMED),
                    "PT4 Transformer must form");
            helper.assertTrue(cvState.getValue(FeConverterControllerBlock.FORMED),
                    "PT1 FE Converter must form");

            TransformerControllerBlockEntity trBe = helper.getBlockEntity(trRel, TransformerControllerBlockEntity.class);
            FeConverterControllerBlockEntity cvBe = helper.getBlockEntity(cvRel, FeConverterControllerBlockEntity.class);
            helper.assertTrue(trBe.boundPrimaryBushingPos() != null && trBe.boundSecondaryBushingPos() != null,
                    "PT4 Transformer bushings must be bound");
            helper.assertTrue(cvBe.boundGridBushingPos() != null && cvBe.boundFePortPos() != null,
                    "PT1 FE Converter bushing & FE port must be bound");

            // Break one structure casing on each multiblock -> must un-form.
            helper.setBlock(trCasingToBreak, Blocks.AIR);
            helper.setBlock(cvCasingToBreak, Blocks.AIR);

            helper.runAfterDelay(10, () -> {
                BlockState trAfter = helper.getLevel().getBlockState(helper.absolutePos(trRel));
                BlockState cvAfter = helper.getLevel().getBlockState(helper.absolutePos(cvRel));
                helper.assertTrue(!trAfter.getValue(TransformerControllerBlock.FORMED),
                        "PT4 Transformer must de-form when casing is broken");
                helper.assertTrue(!cvAfter.getValue(FeConverterControllerBlock.FORMED),
                        "PT1 FE Converter must de-form when casing is broken");
                helper.succeed();
            });
        });
    }

    // ---- Test 2: End-to-End Power Flow & Active FE Push ----

    private static void testEndToEndPowerFlowAndFePush(GameTestHelper helper) {
        BlockPos cvLoadRel = new BlockPos(4, 2, 4);
        BlockPos cvRecvRel = new BlockPos(4, 2, 9);
        // cvLoad (NORTH): fePort at (4, 2, 6), gridBushing at (4, 4, 4)
        // cvRecv (SOUTH): fePort at (4, 2, 7) directly touching (4, 2, 6)!
        placeBlueprint(helper, PowerMultiblockBlueprints.converter(1), cvLoadRel, Direction.NORTH,
                Map.of(new NodePos(0, 2, 0), PowerMultiblockBlueprints.BUSHING_230V));
        placeBlueprint(helper, PowerMultiblockBlueprints.converter(1), cvRecvRel, Direction.SOUTH,
                Map.of(new NodePos(0, 2, 0), PowerMultiblockBlueprints.BUSHING_230V));

        Block cable230 = BuiltInRegistries.BLOCK.getValue(
                Identifier.fromNamespaceAndPath("syscore", "power_cable_230v"));
        BlockPos cableRel = new BlockPos(4, 4, 3);
        BlockPos swRel = new BlockPos(4, 4, 2);
        BlockPos genRel = new BlockPos(4, 4, 1);

        helper.setBlock(cableRel, cable230);
        helper.setBlock(swRel, PowerBlocks.SWITCHBOARDS.get(1).get().defaultBlockState()
                .setValue(SwitchboardBlock.FACING, Direction.NORTH));
        helper.setBlock(genRel, PowerBlocks.DIESEL_GENERATOR_PT1.get().defaultBlockState()
                .setValue(GeneratorBlock.FACING, Direction.NORTH));

        helper.runAfterDelay(5, () -> {
            FeConverterControllerBlockEntity cvLoad = helper.getBlockEntity(cvLoadRel, FeConverterControllerBlockEntity.class);
            FeConverterControllerBlockEntity cvRecv = helper.getBlockEntity(cvRecvRel, FeConverterControllerBlockEntity.class);
            SwitchboardBlockEntity swBe = helper.getBlockEntity(swRel, SwitchboardBlockEntity.class);
            GeneratorBlockEntity genBe = helper.getBlockEntity(genRel, GeneratorBlockEntity.class);

            helper.assertTrue(cvLoad.state().isFormed() && cvRecv.state().isFormed(),
                    "Both PT1 FE converters must form");
            cvLoad.setDirection(ConverterDirection.GRID_TO_FE);
            cvRecv.setDirection(ConverterDirection.FE_TO_GRID);

            swBe.installModule(TerminalModuleKind.BREAKER_CLAMP);
            swBe.bay().setWattTripLimit(50_000L);
            swBe.bay().closeBreaker();
            swBe.markDirtyAndSync();

            genBe.addFuelMb(4_000);
            genBe.setAutoSyncEnabled(true);
            genBe.state().start();
            genBe.state().setRotorHz(50.0);
            genBe.state().tryCouple(0.0, 0.0);
            genBe.markDirtyAndSync();

            helper.runAfterDelay(20, () -> {
                helper.assertTrue(genBe.state().lastOutputWatts() > 0.0 || genBe.state().fuelAmountMb() < 4_000,
                        "Diesel generator must supply power / consume fuel");
                helper.assertTrue(cvRecv.state().feBuffer() > 0L,
                        "Active FE push via Capabilities.Energy.BLOCK must charge receiving converter buffer, got "
                                + cvRecv.state().feBuffer());
                helper.assertTrue(swBe.telemetry().watts() > 0.0,
                        "Switchboard must conduct live power, got " + swBe.telemetry().watts());
                // Clean up generator so other tests stay isolated.
                genBe.state().stop();
                helper.setBlock(genRel, Blocks.AIR);
                helper.setBlock(swRel, Blocks.AIR);
                helper.succeed();
            });
        });
    }

    // ---- Test 3: 48V Exotic UPS Round-Trip on AC_230V Bus ----

    private static void testExotic48vUpsRoundTrip(GameTestHelper helper) {
        BlockPos cvRel = new BlockPos(4, 2, 6);
        placeBlueprint(helper, PowerMultiblockBlueprints.converter(1), cvRel, Direction.NORTH,
                Map.of(new NodePos(0, 2, 0), PowerMultiblockBlueprints.BUSHING_230V));

        Block cable230 = BuiltInRegistries.BLOCK.getValue(
                Identifier.fromNamespaceAndPath("syscore", "power_cable_230v"));
        BlockPos cableRel = new BlockPos(4, 4, 5);
        BlockPos swRel = new BlockPos(4, 4, 4);
        BlockPos upsRel = new BlockPos(5, 4, 4);
        BlockPos genRel = new BlockPos(4, 4, 3);

        helper.setBlock(cableRel, cable230);
        helper.setBlock(swRel, PowerBlocks.SWITCHBOARDS.get(1).get().defaultBlockState()
                .setValue(SwitchboardBlock.FACING, Direction.NORTH));
        helper.setBlock(upsRel, PowerBlocks.EXOTIC_UPS_48V.get().defaultBlockState());
        helper.setBlock(genRel, PowerBlocks.DIESEL_GENERATOR_PT1.get().defaultBlockState()
                .setValue(GeneratorBlock.FACING, Direction.NORTH));

        helper.runAfterDelay(5, () -> {
            FeConverterControllerBlockEntity cvBe = helper.getBlockEntity(cvRel, FeConverterControllerBlockEntity.class);
            SwitchboardBlockEntity swBe = helper.getBlockEntity(swRel, SwitchboardBlockEntity.class);
            EnergyStorageBlockEntity upsBe = helper.getBlockEntity(upsRel, EnergyStorageBlockEntity.class);
            GeneratorBlockEntity genBe = helper.getBlockEntity(genRel, GeneratorBlockEntity.class);

            helper.assertTrue(cvBe.state().isFormed(), "PT1 FE Converter load must form");
            cvBe.setDirection(ConverterDirection.GRID_TO_FE);

            swBe.installModule(TerminalModuleKind.BREAKER_CLAMP);
            swBe.installModule(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP);
            swBe.bay().setWattTripLimit(50_000L);
            swBe.bay().closeBreaker();
            swBe.markDirtyAndSync();

            upsBe.setMode(StorageMode.AUTO_BUFFER);
            upsBe.refreshLocalClampCoupling();
            helper.assertTrue(upsBe.state().isLocalClampCoupled(),
                    "EXOTIC_UPS_48V must couple to adjacent PT1 switchboard with EXOTIC_48V_CONVERTER_CLAMP");

            genBe.addFuelMb(4_000);
            genBe.setAutoSyncEnabled(true);
            genBe.state().start();
            genBe.state().setRotorHz(50.0);
            genBe.state().tryCouple(0.0, 0.0);
            genBe.markDirtyAndSync();

            // Phase A: Charge the 48V UPS across the AC_230V bus.
            helper.runAfterDelay(15, () -> {
                long storedAfterCharge = upsBe.state().storedWt();
                long feBeforeStop = cvBe.state().feBuffer();
                helper.assertTrue(storedAfterCharge > 0L,
                        "EXOTIC_UPS_48V must charge across AC_230V bus, storedWt=" + storedAfterCharge);

                // Phase B: Stop generator -> UPS must seamlessly discharge into the 230V load.
                genBe.state().stop();
                genBe.state().decouple();
                genBe.markDirtyAndSync();

                helper.runAfterDelay(15, () -> {
                    helper.assertTrue(upsBe.state().storedWt() < storedAfterCharge
                                    || upsBe.state().lastDischargeWatts() > 0.0
                                    || cvBe.state().feBuffer() > feBeforeStop,
                            "EXOTIC_UPS_48V must discharge to back up AC_230V load after generator stops");
                    helper.setBlock(genRel, Blocks.AIR);
                    helper.setBlock(swRel, Blocks.AIR);
                    helper.setBlock(upsRel, Blocks.AIR);
                    helper.succeed();
                });
            });
        });
    }

    // ---- Test 4: E-Stop, LOTO, SCADA & UFLS Safety ----

    private static void testSafetyEStopLotoScadaAndUfls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pillarRel = new BlockPos(2, 2, 2);
        BlockPos swRel = new BlockPos(4, 2, 2);
        BlockPos sw2Rel = new BlockPos(5, 2, 2);

        helper.setBlock(pillarRel, PowerItems.E_STOP_PILLAR.get().defaultBlockState());
        helper.setBlock(swRel, PowerBlocks.SWITCHBOARDS.get(1).get().defaultBlockState()
                .setValue(SwitchboardBlock.FACING, Direction.NORTH));
        helper.setBlock(sw2Rel, PowerBlocks.SWITCHBOARDS.get(1).get().defaultBlockState()
                .setValue(SwitchboardBlock.FACING, Direction.NORTH));

        BlockPos pillarAbs = helper.absolutePos(pillarRel);
        BlockPos swAbs = helper.absolutePos(swRel);
        BlockPos sw2Abs = helper.absolutePos(sw2Rel);

        EStopPillarBlockEntity pillarBe = helper.getBlockEntity(pillarRel, EStopPillarBlockEntity.class);
        SwitchboardBlockEntity swBe = helper.getBlockEntity(swRel, SwitchboardBlockEntity.class);
        SwitchboardBlockEntity sw2Be = helper.getBlockEntity(sw2Rel, SwitchboardBlockEntity.class);

        swBe.installModule(TerminalModuleKind.BREAKER_CLAMP);
        sw2Be.installModule(TerminalModuleKind.BREAKER_CLAMP);
        swBe.setUflsPriority(UflsPriority.P4);
        swBe.bay().closeBreaker();
        sw2Be.bay().closeBreaker();
        swBe.markDirtyAndSync();
        sw2Be.markDirtyAndSync();

        // Couple row & trigger E-Stop.
        PowerEStopBridge.couple(level, pillarAbs, swAbs);
        int tripped = PowerEStopBridge.trigger(level, pillarAbs, pillarBe);
        helper.assertTrue(tripped >= 2, "E-Stop must trip both coupled switchboards, tripped=" + tripped);
        helper.assertValueEqual(swBe.bay().breakerPosition(), BreakerPosition.TRIPPED, "sw1 must be TRIPPED");
        helper.assertValueEqual(swBe.bay().lockoutReason(), PowerGridLockouts.E_STOP, "sw1 lockout must be E_STOP");
        helper.assertValueEqual(sw2Be.bay().lockoutReason(), PowerGridLockouts.E_STOP, "sw2 lockout must be E_STOP");

        // SCADA remote reset & close.
        pillarBe.reset();
        IScadaNode scada = level.getCapability(SysCorePowerCapabilities.SCADA_NODE, swAbs, null);
        helper.assertTrue(scada != null, "SCADA_NODE capability must be present on switchboard");
        helper.assertValueEqual(scada.executeScadaCommand(new ScadaCommand.ResetLockout()),
                ScadaCommandResult.APPLIED, "SCADA ResetLockout must succeed when unlocked");
        helper.assertValueEqual(scada.executeScadaCommand(new ScadaCommand.SetBreaker(true)),
                ScadaCommandResult.APPLIED, "SCADA SetBreaker(true) must succeed when unlocked");

        // LOTO locks out remote SCADA commands.
        var loto = level.getCapability(SysCoreCapabilities.LOTO_LOCKABLE, swAbs, null);
        helper.assertTrue(loto != null, "LOTO_LOCKABLE capability must be present");
        helper.assertTrue(loto.setLotoLocked(true, UUID.randomUUID()), "LOTO engagement must succeed");
        helper.assertValueEqual(scada.executeScadaCommand(new ScadaCommand.SetBreaker(false)),
                ScadaCommandResult.REJECTED_LOTO_LOCKED, "SCADA command must be rejected while LOTO is locked");
        helper.assertTrue(loto.setLotoLocked(false, null), "LOTO release must succeed");
        helper.assertValueEqual(scada.executeScadaCommand(new ScadaCommand.SetBreaker(true)),
                ScadaCommandResult.APPLIED, "SCADA close must succeed after LOTO release");

        // Verify blackout does NOT false-trip UFLS P4 when no external frequency provider is active.
        helper.runAfterDelay(5, () -> {
            helper.assertValueEqual(swBe.bay().breakerPosition(), BreakerPosition.CLOSED,
                    "P4 bay must stay CLOSED without false UFLS_SHED during idle/blackout");
            helper.assertTrue(swBe.bay().lockoutReason() == null || swBe.bay().lockoutReason() == de.mts.syscore.api.LockoutReason.NONE,
                    "P4 bay must have no lockout before underfrequency");

            // Now simulate genuine underfrequency (48.8 Hz -> sheds P4) via runtime provider, then clear.
            PowerProtectionRuntime.instance().setFrequencyProvider(new IGridFrequencyProvider() {
                @Override
                public double getGridFrequencyHz() {
                    return 48.8;
                }

                @Override
                public boolean isBlackout() {
                    return false;
                }

                @Override
                public double getTotalInertia() {
                    return 100.0;
                }
            });

            helper.runAfterDelay(5, () -> {
                PowerProtectionRuntime.instance().setFrequencyProvider(null);
                helper.assertValueEqual(swBe.bay().breakerPosition(), BreakerPosition.TRIPPED,
                        "P4 bay must trip under 48.8 Hz underfrequency");
                helper.assertValueEqual(swBe.bay().lockoutReason(), PowerGridLockouts.UFLS_SHED,
                        "P4 bay lockout must be UFLS_SHED");
                helper.setBlock(swRel, Blocks.AIR);
                helper.setBlock(sw2Rel, Blocks.AIR);
                helper.setBlock(pillarRel, Blocks.AIR);
                helper.succeed();
            });
        });
    }

    // ---- Shared multiblock placement helper ----

    private static void placeBlueprint(GameTestHelper helper,
                                       IMultiblockBlueprint blueprint,
                                       BlockPos controllerRel,
                                       Direction facing,
                                       Map<NodePos, String> blockOverrides) {
        DirectionAxis axis = switch (facing) {
            case SOUTH -> DirectionAxis.SOUTH;
            case EAST -> DirectionAxis.EAST;
            case WEST -> DirectionAxis.WEST;
            default -> DirectionAxis.NORTH;
        };
        NodePos origin = new NodePos(controllerRel.getX(), controllerRel.getY(), controllerRel.getZ());
        for (PatternRequirement req : blueprint.pattern().getRequirements()) {
            NodePos rotated = blueprint.pattern().rotateOffset(req.relativeOffset(), axis);
            BlockPos targetRel = new BlockPos(
                    origin.x() + rotated.x(),
                    origin.y() + rotated.y(),
                    origin.z() + rotated.z());
            String blockIdStr = blockOverrides.getOrDefault(req.relativeOffset(), req.displayBlockId());
            Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(blockIdStr));
            BlockState state = block.defaultBlockState();
            if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            }
            helper.setBlock(targetRel, state);
        }
    }
}
