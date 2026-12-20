package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.content.PowerGridContent;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlock;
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

    static {
        for (String id : PowerGridContent.simpleItems()) {
            SIMPLE.put(id, ITEMS.registerSimpleItem(id));
        }
        for (var cable : de.mts.syscore.power.core.cable.PowerCableCatalog.all()) {
            CABLES.put(cable.id(), ITEMS.registerSimpleItem(cable.id()));
        }
        for (int level = 1; level <= 8; level++) {
            final int lvl = level;
            DeferredBlock<SwitchboardBlock> block = PowerBlocks.SWITCHBOARDS.get(level);
            // MC 26.1: Item.Properties verlangt eine gesetzte Item-ID ->
            // registerSimpleBlockItem injiziert die ID vor der Item-Konstruktion.
            SWITCHBOARD_ITEMS.put(level, ITEMS.registerSimpleBlockItem(
                    "switchboard_pt" + level, block, Item.Properties::new));
        }
        CLAMP_ITEMS.put(TerminalModuleKind.FEED_THROUGH_CLAMP,
                ITEMS.registerSimpleItem("feed_through_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.BREAKER_CLAMP,
                ITEMS.registerSimpleItem("breaker_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.METERING_CLAMP,
                ITEMS.registerSimpleItem("metering_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.IT_UPS_FEED_CLAMP,
                ITEMS.registerSimpleItem("it_ups_feed_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.EXOTIC_48V_CONVERTER_CLAMP,
                ITEMS.registerSimpleItem("exotic_48v_converter_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.HV_FEED_THROUGH_CLAMP,
                ITEMS.registerSimpleItem("hv_feed_through_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.HV_BREAKER_CLAMP,
                ITEMS.registerSimpleItem("hv_breaker_clamp"));
        CLAMP_ITEMS.put(TerminalModuleKind.ISOLATOR_LOTO_CLAMP,
                ITEMS.registerSimpleItem("isolator_loto_clamp"));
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