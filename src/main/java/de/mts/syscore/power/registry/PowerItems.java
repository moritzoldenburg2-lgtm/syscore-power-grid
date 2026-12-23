package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.content.PowerGridContent;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlock;
import de.mts.syscore.power.platform.cabinet.TerminalClampItem;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlockEntity;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Phase-2 items: switchboard block items, the eight terminal clamp modules and the
 * four switchboard door items.
 */
public final class PowerItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SysCorePowerConstants.MOD_ID);

    /** Simple phase-1 items (materials, assemblies, solar chain). */
    private static final Map<String, DeferredItem<Item>> SIMPLE = new LinkedHashMap<>();

    /** Cable items keyed by cable id. */
    private static final Map<String, DeferredItem<Item>> CABLES = new LinkedHashMap<>();

    /** Switchboard block items keyed by tier level (1..8). */
    public static final Map<Integer, DeferredItem<BlockItem>> SWITCHBOARD_ITEMS = new LinkedHashMap<>();

    /** Terminal clamp module items keyed by module kind. */
    public static final Map<TerminalModuleKind, DeferredItem<Item>> CLAMP_ITEMS = new LinkedHashMap<>();

    /** Switchboard door items. */
    public static final DeferredItem<Item> DOOR_SMALL_SOLID;
    public static final DeferredItem<Item> DOOR_SMALL_WINDOWED;
    public static final DeferredItem<Item> DOOR_TALL_SOLID;
    public static final DeferredItem<Item> DOOR_TALL_WINDOWED;

    /** Switchboard door block (2 px thin panel in front of HV cabinets). */
    public static final DeferredBlock<SwitchboardDoorBlock> SWITCHBOARD_DOOR_BLOCK;

    /** Emergency stop pillar block. */
    public static final DeferredBlock<EStopPillarBlock> E_STOP_PILLAR;

    /** BlockItem for the emergency stop pillar (creative tab would otherwise get Items.AIR). */
    public static final DeferredItem<BlockItem> E_STOP_PILLAR_ITEM;

    /** Phase-3 block items (transformers, bushings, converters, ports). */
    public static final java.util.List<DeferredItem<BlockItem>> PHASE3_BLOCK_ITEMS = new java.util.ArrayList<>();

    /** Phase-4 block items (generators, condenser, structures, storage single & multiblock controllers). */
    public static final java.util.List<DeferredItem<BlockItem>> PHASE4_BLOCK_ITEMS = new java.util.ArrayList<>();

    /** Phase-5 block items (solar panels T1..T4, small wind turbine, wind structures & large controllers). */
    public static final java.util.List<DeferredItem<BlockItem>> PHASE5_BLOCK_ITEMS = new java.util.ArrayList<>();

    static {
        for (String id : PowerGridContent.simpleItems()) {
            SIMPLE.put(id, ITEMS.registerSimpleItem(id));
        }
        for (var cable : de.mts.syscore.power.core.cable.PowerCableCatalog.all()) {
            CABLES.put(cable.id(), ITEMS.registerItem(cable.id(),
                    props -> new de.mts.syscore.power.platform.PowerCableItem(props, cable)));
        }
        for (int level = 1; level <= 8; level++) {
            final int lvl = level;
            DeferredBlock<SwitchboardBlock> block = PowerBlocks.SWITCHBOARDS.get(level);
            // MC 26.1: Item.Properties verlangt eine gesetzte Item-ID ->
            // registerSimpleBlockItem injiziert die ID vor der Item-Konstruktion.
            SWITCHBOARD_ITEMS.put(level, ITEMS.registerSimpleBlockItem(
                    "switchboard_pt" + level, block, Item.Properties::new));
        }
        // Terminal clamp modules: real TerminalClampItem instances bound to their kind
        // (implements ITerminalModule). registerItem injects the registered id into props.
        CLAMP_ITEMS.put(TerminalModuleKind.FEED_THROUGH_CLAMP,
                ITEMS.registerItem("feed_through_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.FEED_THROUGH_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.BREAKER_CLAMP,
                ITEMS.registerItem("breaker_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.BREAKER_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.METERING_CLAMP,
                ITEMS.registerItem("metering_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.METERING_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.IT_UPS_FEED_CLAMP,
                ITEMS.registerItem("it_ups_feed_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.IT_UPS_FEED_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP,
                ITEMS.registerItem("exotic_48v_converter_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.HV_FEED_THROUGH_CLAMP,
                ITEMS.registerItem("hv_feed_through_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.HV_FEED_THROUGH_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.HV_BREAKER_CLAMP,
                ITEMS.registerItem("hv_breaker_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.HV_BREAKER_CLAMP)));
        CLAMP_ITEMS.put(TerminalModuleKind.ISOLATOR_LOTO_CLAMP,
                ITEMS.registerItem("isolator_loto_clamp",
                        props -> new TerminalClampItem(props, TerminalModuleKind.ISOLATOR_LOTO_CLAMP)));
        for (var entry : CLAMP_ITEMS.entrySet()) {
            de.mts.syscore.power.api.platform.TerminalModuleItemRegistry.register(
                    entry.getKey().moduleKey(), entry.getValue());
        }
        // registerItem(String, Function<Properties,I>) injiziert die registrierte ID in die Properties.
        DOOR_SMALL_SOLID = ITEMS.registerItem("switchboard_door_small_solid",
                props -> new de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem(
                        props,
                        de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem.DoorSize.SMALL,
                        de.mts.syscore.power.core.cabinet.DoorVariant.SOLID));
        DOOR_SMALL_WINDOWED = ITEMS.registerItem("switchboard_door_small_windowed",
                props -> new de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem(
                        props,
                        de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem.DoorSize.SMALL,
                        de.mts.syscore.power.core.cabinet.DoorVariant.WINDOWED));
        DOOR_TALL_SOLID = ITEMS.registerItem("switchboard_door_tall_solid",
                props -> new de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem(
                        props,
                        de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem.DoorSize.TALL,
                        de.mts.syscore.power.core.cabinet.DoorVariant.SOLID));
        DOOR_TALL_WINDOWED = ITEMS.registerItem("switchboard_door_tall_windowed",
                props -> new de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem(
                        props,
                        de.mts.syscore.power.platform.cabinet.SwitchboardDoorItem.DoorSize.TALL,
                        de.mts.syscore.power.core.cabinet.DoorVariant.WINDOWED));
        SWITCHBOARD_DOOR_BLOCK = PowerBlocks.BLOCKS.registerBlock("switchboard_door",
                SwitchboardDoorBlock::new,
                props -> props.strength(2.0f, 4.0f)
                        .sound(net.minecraft.world.level.block.SoundType.METAL)
                        .noOcclusion());
        E_STOP_PILLAR = PowerBlocks.BLOCKS.registerBlock("e_stop_pillar",
                EStopPillarBlock::new,
                props -> props.strength(2.5f, 5.0f)
                        .sound(net.minecraft.world.level.block.SoundType.METAL)
                        .noOcclusion());
        E_STOP_PILLAR_ITEM = ITEMS.registerSimpleBlockItem("e_stop_pillar", E_STOP_PILLAR, Item.Properties::new);

        // Phase 3 block items (transformers, bushings, converters, ports).
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("transformer_tank_casing",
                PowerBlocks.TRANSFORMER_TANK_CASING, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("transformer_core_block",
                PowerBlocks.TRANSFORMER_CORE_BLOCK, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("transformer_radiator",
                PowerBlocks.TRANSFORMER_RADIATOR, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("transformer_conservator",
                PowerBlocks.TRANSFORMER_CONSERVATOR, Item.Properties::new));
        for (var e : PowerBlocks.TRANSFORMER_BUSHINGS.entrySet()) {
            PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem(e.getKey(), e.getValue(), Item.Properties::new));
        }
        for (int lvl = 1; lvl <= 8; lvl++) {
            PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("transformer_controller_pt" + lvl,
                    PowerBlocks.TRANSFORMER_CONTROLLERS.get(lvl), Item.Properties::new));
        }
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("converter_casing",
                PowerBlocks.CONVERTER_CASING, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("converter_power_module",
                PowerBlocks.CONVERTER_POWER_MODULE, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("converter_heatsink",
                PowerBlocks.CONVERTER_HEATSINK, Item.Properties::new));
        PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("fe_converter_port",
                PowerBlocks.FE_CONVERTER_PORT, Item.Properties::new));
        for (int lvl = 1; lvl <= 8; lvl++) {
            PHASE3_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("fe_converter_controller_pt" + lvl,
                    PowerBlocks.FE_CONVERTER_CONTROLLERS.get(lvl), Item.Properties::new));
        }

        // Phase 4 block items (generators, condenser, structures, storage single & multiblock controllers).
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("diesel_generator_pt1",
                PowerBlocks.DIESEL_GENERATOR_PT1, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("diesel_generator_pt2",
                PowerBlocks.DIESEL_GENERATOR_PT2, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("synchronous_condenser_pt4",
                PowerBlocks.SYNCHRONOUS_CONDENSER_PT4, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("turbine_casing",
                PowerBlocks.TURBINE_CASING, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("turbine_rotor_housing",
                PowerBlocks.TURBINE_ROTOR_HOUSING, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("bess_casing",
                PowerBlocks.BESS_CASING, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("bess_rack_block",
                PowerBlocks.BESS_RACK_BLOCK, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("smes_cryo_casing",
                PowerBlocks.SMES_CRYO_CASING, Item.Properties::new));
        for (int lvl = 3; lvl <= 6; lvl++) {
            PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("sync_turbine_controller_pt" + lvl,
                    PowerBlocks.SYNC_TURBINE_CONTROLLERS.get(lvl), Item.Properties::new));
        }
        for (int lvl = 4; lvl <= 6; lvl++) {
            PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("bess_controller_pt" + lvl,
                    PowerBlocks.BESS_CONTROLLERS.get(lvl), Item.Properties::new));
        }
        for (int lvl = 7; lvl <= 8; lvl++) {
            PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("smes_controller_pt" + lvl,
                    PowerBlocks.SMES_CONTROLLERS.get(lvl), Item.Properties::new));
        }
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("online_ups_230v",
                PowerBlocks.ONLINE_UPS_230V, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("exotic_ups_48v",
                PowerBlocks.EXOTIC_UPS_48V, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("cabinet_battery_pt2",
                PowerBlocks.CABINET_BATTERY_PT2, Item.Properties::new));
        PHASE4_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("cabinet_battery_pt3",
                PowerBlocks.CABINET_BATTERY_PT3, Item.Properties::new));

        // Phase 5 block items (solar park T1..T4 & wind turbines).
        for (int tier = 1; tier <= 4; tier++) {
            PHASE5_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("solar_panel_t" + tier,
                    PowerBlocks.SOLAR_PANELS.get(tier), Item.Properties::new));
        }
        PHASE5_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("small_wind_turbine",
                PowerBlocks.SMALL_WIND_TURBINE, Item.Properties::new));
        PHASE5_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("wind_turbine_tower",
                PowerBlocks.WIND_TURBINE_TOWER, Item.Properties::new));
        PHASE5_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("wind_turbine_nacelle",
                PowerBlocks.WIND_TURBINE_NACELLE, Item.Properties::new));
        for (int lvl = 3; lvl <= 5; lvl++) {
            PHASE5_BLOCK_ITEMS.add(ITEMS.registerSimpleBlockItem("large_wind_turbine_controller_pt" + lvl,
                    PowerBlocks.LARGE_WIND_TURBINE_CONTROLLERS.get(lvl), Item.Properties::new));
        }
    }

    private PowerItems() {
    }

    public static Map<String, DeferredItem<Item>> simple() {
        return SIMPLE;
    }

    public static Map<String, DeferredItem<Item>> cables() {
        return CABLES;
    }
}