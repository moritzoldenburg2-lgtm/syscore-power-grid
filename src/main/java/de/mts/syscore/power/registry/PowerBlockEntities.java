package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlockEntity;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Set;

/** Block entity type register of the add-on. */
public final class PowerBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,
                    SysCorePowerConstants.MOD_ID);

    /**
     * Block entity type of the emergency stop pillar. The block holder is resolved
     * strictly inside the supplier lambda (no holder.get() at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EStopPillarBlockEntity>>
            E_STOP_PILLAR_BE = BLOCK_ENTITIES.register("e_stop_pillar",
            () -> new BlockEntityType<EStopPillarBlockEntity>(
                    EStopPillarBlockEntity::new,
                    Set.of(de.mts.syscore.power.registry.PowerItems.E_STOP_PILLAR.get())));

    /**
     * Block entity type of the switchboard door. The block holder is resolved
     * strictly inside the supplier lambda (no holder.get() at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SwitchboardDoorBlockEntity>>
            SWITCHBOARD_DOOR_BE = BLOCK_ENTITIES.register("switchboard_door",
            () -> new BlockEntityType<SwitchboardDoorBlockEntity>(
                    SwitchboardDoorBlockEntity::new,
                    Set.of(de.mts.syscore.power.registry.PowerItems.SWITCHBOARD_DOOR_BLOCK.get())));

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity>>
            TRANSFORMER_BUSHING_BE = BLOCK_ENTITIES.register("transformer_bushing", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        for (var holder : PowerBlocks.TRANSFORMER_BUSHINGS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity(
                        PowerBlockEntities.TRANSFORMER_BUSHING_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity>>
            TRANSFORMER_CONTROLLER_BE = BLOCK_ENTITIES.register("transformer_controller", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        for (var holder : PowerBlocks.TRANSFORMER_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity(
                        PowerBlockEntities.TRANSFORMER_CONTROLLER_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.converter.FeConverterPortBlockEntity>>
            FE_CONVERTER_PORT_BE = BLOCK_ENTITIES.register("fe_converter_port",
            () -> new BlockEntityType<>(
                    (pos, state) -> new de.mts.syscore.power.platform.converter.FeConverterPortBlockEntity(
                            PowerBlockEntities.FE_CONVERTER_PORT_BE.get(), pos, state),
                    Set.of(PowerBlocks.FE_CONVERTER_PORT.get())));

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity>>
            FE_CONVERTER_CONTROLLER_BE = BLOCK_ENTITIES.register("fe_converter_controller", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        for (var holder : PowerBlocks.FE_CONVERTER_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity(
                        PowerBlockEntities.FE_CONVERTER_CONTROLLER_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.generation.GeneratorBlockEntity>>
            GENERATOR_BE = BLOCK_ENTITIES.register("generator", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        blocks.add(PowerBlocks.DIESEL_GENERATOR_PT1.get());
        blocks.add(PowerBlocks.DIESEL_GENERATOR_PT2.get());
        blocks.add(PowerBlocks.SYNCHRONOUS_CONDENSER_PT4.get());
        for (var holder : PowerBlocks.SYNC_TURBINE_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.generation.GeneratorBlockEntity(
                        PowerBlockEntities.GENERATOR_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity>>
            ENERGY_STORAGE_BE = BLOCK_ENTITIES.register("energy_storage", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        blocks.add(PowerBlocks.ONLINE_UPS_230V.get());
        blocks.add(PowerBlocks.EXOTIC_UPS_48V.get());
        blocks.add(PowerBlocks.CABINET_BATTERY_PT2.get());
        blocks.add(PowerBlocks.CABINET_BATTERY_PT3.get());
        for (var holder : PowerBlocks.BESS_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        for (var holder : PowerBlocks.SMES_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity(
                        PowerBlockEntities.ENERGY_STORAGE_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity>>
            SOLAR_PANEL_BE = BLOCK_ENTITIES.register("solar_panel", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        for (var holder : PowerBlocks.SOLAR_PANELS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity(
                        PowerBlockEntities.SOLAR_PANEL_BE.get(), pos, state),
                blocks);
    });

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity>>
            SMALL_WIND_TURBINE_BE = BLOCK_ENTITIES.register("small_wind_turbine",
            () -> new BlockEntityType<>(
                    (pos, state) -> new de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity(
                            PowerBlockEntities.SMALL_WIND_TURBINE_BE.get(), pos, state),
                    Set.of(PowerBlocks.SMALL_WIND_TURBINE.get())));

    public static final DeferredHolder<BlockEntityType<?>,
            BlockEntityType<de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity>>
            LARGE_WIND_TURBINE_BE = BLOCK_ENTITIES.register("large_wind_turbine", () -> {
        java.util.Set<net.minecraft.world.level.block.Block> blocks = new java.util.LinkedHashSet<>();
        for (var holder : PowerBlocks.LARGE_WIND_TURBINE_CONTROLLERS.values()) {
            blocks.add(holder.get());
        }
        return new BlockEntityType<>(
                (pos, state) -> new de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity(
                        PowerBlockEntities.LARGE_WIND_TURBINE_BE.get(), pos, state),
                blocks);
    });

    private PowerBlockEntities() {
    }
}