package de.mts.syscore.power.registry;

import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Phase-2 block register: the eight switchboard cabinets {@code switchboard_pt1} ..
 * {@code switchboard_pt8} and their block entity type.
 *
 * <p>PT1..PT3 are half-block LV cabinets, PT4..PT8 full-block HV cabinets.
 *
 * <p>NeoForge-26.1.2 order rule: all blocks are registered first (static block),
 * the {@code SWITCHBOARD_BE} holder is created afterwards. Every {@code holder.get()}
 * call happens strictly inside the {@code () ->} supplier lambda, never at class load.
 */
public final class PowerBlocks {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(SysCorePowerConstants.MOD_ID);

    /** Switchboard cabinets keyed by tier level (1..8). */
    public static final Map<Integer, DeferredBlock<SwitchboardBlock>> SWITCHBOARDS = new LinkedHashMap<>();

    /** All switchboard blocks for loot tables / tags. */
    public static final Set<DeferredBlock<? extends Block>> ALL_SWITCHBOARDS = new LinkedHashSet<>();

    // ---- Phase 3: Transformer structure blocks & controllers ----
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> TRANSFORMER_TANK_CASING;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> TRANSFORMER_CORE_BLOCK;
    public static final DeferredBlock<de.mts.syscore.power.platform.transformer.TransformerRadiatorBlock> TRANSFORMER_RADIATOR;
    public static final DeferredBlock<de.mts.syscore.power.platform.transformer.TransformerConservatorBlock> TRANSFORMER_CONSERVATOR;
    public static final Map<String, DeferredBlock<de.mts.syscore.power.platform.transformer.TransformerBushingBlock>> TRANSFORMER_BUSHINGS = new LinkedHashMap<>();
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.transformer.TransformerControllerBlock>> TRANSFORMER_CONTROLLERS = new LinkedHashMap<>();

    // ---- Phase 3: FE converter structure blocks & controllers ----
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> CONVERTER_CASING;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> CONVERTER_POWER_MODULE;
    public static final DeferredBlock<de.mts.syscore.power.platform.converter.ConverterHeatsinkBlock> CONVERTER_HEATSINK;
    public static final DeferredBlock<de.mts.syscore.power.platform.converter.FeConverterPortBlock> FE_CONVERTER_PORT;
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.converter.FeConverterControllerBlock>> FE_CONVERTER_CONTROLLERS = new LinkedHashMap<>();

    // ---- Phase 4: Generators, synchronous condenser, structures & energy storage ----
    public static final DeferredBlock<de.mts.syscore.power.platform.generation.GeneratorBlock> DIESEL_GENERATOR_PT1;
    public static final DeferredBlock<de.mts.syscore.power.platform.generation.GeneratorBlock> DIESEL_GENERATOR_PT2;
    public static final DeferredBlock<de.mts.syscore.power.platform.generation.GeneratorBlock> SYNCHRONOUS_CONDENSER_PT4;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> TURBINE_CASING;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> TURBINE_ROTOR_HOUSING;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> BESS_CASING;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> BESS_RACK_BLOCK;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> SMES_CRYO_CASING;
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.generation.GeneratorBlock>> SYNC_TURBINE_CONTROLLERS = new LinkedHashMap<>();
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock>> BESS_CONTROLLERS = new LinkedHashMap<>();
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock>> SMES_CONTROLLERS = new LinkedHashMap<>();
    public static final DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock> ONLINE_UPS_230V;
    public static final DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock> EXOTIC_UPS_48V;
    public static final DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock> CABINET_BATTERY_PT2;
    public static final DeferredBlock<de.mts.syscore.power.platform.storage.EnergyStorageBlock> CABINET_BATTERY_PT3;

    // ---- Phase 5: Solar park (T1..T4) & wind turbines ----
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.renewable.SolarPanelBlock>> SOLAR_PANELS = new LinkedHashMap<>();
    public static final DeferredBlock<de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock> SMALL_WIND_TURBINE;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> WIND_TURBINE_TOWER;
    public static final DeferredBlock<de.mts.syscore.power.platform.multiblock.MultiblockPartBlock> WIND_TURBINE_NACELLE;
    public static final Map<Integer, DeferredBlock<de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlock>> LARGE_WIND_TURBINE_CONTROLLERS = new LinkedHashMap<>();

    static {
        for (int lvl = 1; lvl <= 8; lvl++) {
            final int level = lvl;
            DeferredBlock<SwitchboardBlock> block = BLOCKS.registerBlock(
                    "switchboard_pt" + level,
                    props -> new SwitchboardBlock(tierForLevel(level), props),
                    PowerBlocks::switchboardProps);
            SWITCHBOARDS.put(level, block);
            ALL_SWITCHBOARDS.add(block);
        }

        // Phase 3: Transformer structure blocks
        TRANSFORMER_TANK_CASING = BLOCKS.registerBlock("transformer_tank_casing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        TRANSFORMER_CORE_BLOCK = BLOCKS.registerBlock("transformer_core_block",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        TRANSFORMER_RADIATOR = BLOCKS.registerBlock("transformer_radiator",
                de.mts.syscore.power.platform.transformer.TransformerRadiatorBlock::new,
                PowerBlocks::switchboardProps);
        TRANSFORMER_CONSERVATOR = BLOCKS.registerBlock("transformer_conservator",
                de.mts.syscore.power.platform.transformer.TransformerConservatorBlock::new,
                PowerBlocks::switchboardProps);

        TRANSFORMER_BUSHINGS.put("transformer_bushing_230v", registerBushing("transformer_bushing_230v",
                de.mts.syscore.api.power.VoltageTier.AC_230V, 6));
        TRANSFORMER_BUSHINGS.put("transformer_bushing_600v", registerBushing("transformer_bushing_600v",
                de.mts.syscore.api.power.VoltageTier.AC_600V_3P, 6));
        TRANSFORMER_BUSHINGS.put("transformer_bushing_1kv", registerBushing("transformer_bushing_1kv",
                de.mts.syscore.api.power.VoltageTier.LV_1KV, 10));
        TRANSFORMER_BUSHINGS.put("transformer_bushing_20kv", registerBushing("transformer_bushing_20kv",
                de.mts.syscore.api.power.VoltageTier.MV_20KV, 12));
        TRANSFORMER_BUSHINGS.put("transformer_bushing_110kv", registerBushing("transformer_bushing_110kv",
                de.mts.syscore.api.power.VoltageTier.HV_110KV, 14));
        TRANSFORMER_BUSHINGS.put("transformer_bushing_380kv", registerBushing("transformer_bushing_380kv",
                de.mts.syscore.api.power.VoltageTier.EHV_380KV, 16));

        for (int lvl = 1; lvl <= 8; lvl++) {
            final int level = lvl;
            TRANSFORMER_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "transformer_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.transformer.TransformerControllerBlock(
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }

        // Phase 3: FE converter structure blocks
        CONVERTER_CASING = BLOCKS.registerBlock("converter_casing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        CONVERTER_POWER_MODULE = BLOCKS.registerBlock("converter_power_module",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        CONVERTER_HEATSINK = BLOCKS.registerBlock("converter_heatsink",
                de.mts.syscore.power.platform.converter.ConverterHeatsinkBlock::new,
                PowerBlocks::switchboardProps);
        FE_CONVERTER_PORT = BLOCKS.registerBlock("fe_converter_port",
                de.mts.syscore.power.platform.converter.FeConverterPortBlock::new,
                PowerBlocks::solidMetalProps);

        for (int lvl = 1; lvl <= 8; lvl++) {
            final int level = lvl;
            FE_CONVERTER_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "fe_converter_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.converter.FeConverterControllerBlock(
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }

        // Phase 4: Generators, synchronous condenser, turbine/BESS/SMES structures & storage blocks
        DIESEL_GENERATOR_PT1 = BLOCKS.registerBlock("diesel_generator_pt1",
                props -> new de.mts.syscore.power.platform.generation.GeneratorBlock(
                        de.mts.syscore.power.core.generation.GeneratorFamily.DIESEL_GENSET, PowerTiers.PT1, props),
                PowerBlocks::solidMetalProps);
        DIESEL_GENERATOR_PT2 = BLOCKS.registerBlock("diesel_generator_pt2",
                props -> new de.mts.syscore.power.platform.generation.GeneratorBlock(
                        de.mts.syscore.power.core.generation.GeneratorFamily.DIESEL_GENSET, PowerTiers.PT2, props),
                PowerBlocks::solidMetalProps);
        SYNCHRONOUS_CONDENSER_PT4 = BLOCKS.registerBlock("synchronous_condenser_pt4",
                props -> new de.mts.syscore.power.platform.generation.GeneratorBlock(
                        de.mts.syscore.power.core.generation.GeneratorFamily.SYNCHRONOUS_CONDENSER, PowerTiers.PT4, props),
                PowerBlocks::solidMetalProps);

        TURBINE_CASING = BLOCKS.registerBlock("turbine_casing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        TURBINE_ROTOR_HOUSING = BLOCKS.registerBlock("turbine_rotor_housing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        BESS_CASING = BLOCKS.registerBlock("bess_casing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        BESS_RACK_BLOCK = BLOCKS.registerBlock("bess_rack_block",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        SMES_CRYO_CASING = BLOCKS.registerBlock("smes_cryo_casing",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);

        for (int lvl = 3; lvl <= 6; lvl++) {
            final int level = lvl;
            SYNC_TURBINE_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "sync_turbine_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.generation.GeneratorBlock(
                            de.mts.syscore.power.core.generation.GeneratorFamily.SYNC_TURBINE,
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }
        for (int lvl = 4; lvl <= 6; lvl++) {
            final int level = lvl;
            BESS_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "bess_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                            de.mts.syscore.power.core.storage.StorageFamily.BESS_MULTIBLOCK,
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }
        for (int lvl = 7; lvl <= 8; lvl++) {
            final int level = lvl;
            SMES_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "smes_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                            de.mts.syscore.power.core.storage.StorageFamily.SMES_MULTIBLOCK,
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }

        ONLINE_UPS_230V = BLOCKS.registerBlock("online_ups_230v",
                props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                        de.mts.syscore.power.core.storage.StorageFamily.ONLINE_UPS_230V, PowerTiers.PT1, props),
                PowerBlocks::solidMetalProps);
        EXOTIC_UPS_48V = BLOCKS.registerBlock("exotic_ups_48v",
                props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                        de.mts.syscore.power.core.storage.StorageFamily.EXOTIC_UPS_48V, PowerTiers.PT1, props),
                PowerBlocks::switchboardProps);
        CABINET_BATTERY_PT2 = BLOCKS.registerBlock("cabinet_battery_pt2",
                props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                        de.mts.syscore.power.core.storage.StorageFamily.CABINET_BATTERY, PowerTiers.PT2, props),
                PowerBlocks::solidMetalProps);
        CABINET_BATTERY_PT3 = BLOCKS.registerBlock("cabinet_battery_pt3",
                props -> new de.mts.syscore.power.platform.storage.EnergyStorageBlock(
                        de.mts.syscore.power.core.storage.StorageFamily.CABINET_BATTERY, PowerTiers.PT3, props),
                PowerBlocks::solidMetalProps);

        // Phase 5: Solar park (T1..T4) & wind power
        for (int tier = 1; tier <= 4; tier++) {
            final de.mts.syscore.power.core.renewable.SolarTierSpec spec =
                    de.mts.syscore.power.core.renewable.SolarTierSpec.byTier(tier);
            SOLAR_PANELS.put(tier, BLOCKS.registerBlock(
                    "solar_panel_t" + tier,
                    props -> new de.mts.syscore.power.platform.renewable.SolarPanelBlock(spec, props),
                    PowerBlocks::switchboardProps));
        }
        SMALL_WIND_TURBINE = BLOCKS.registerBlock("small_wind_turbine",
                de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock::new,
                PowerBlocks::switchboardProps);
        WIND_TURBINE_TOWER = BLOCKS.registerBlock("wind_turbine_tower",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        WIND_TURBINE_NACELLE = BLOCKS.registerBlock("wind_turbine_nacelle",
                de.mts.syscore.power.platform.multiblock.MultiblockPartBlock::new,
                PowerBlocks::solidMetalProps);
        for (int lvl = 3; lvl <= 5; lvl++) {
            final int level = lvl;
            LARGE_WIND_TURBINE_CONTROLLERS.put(level, BLOCKS.registerBlock(
                    "large_wind_turbine_controller_pt" + level,
                    props -> new de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlock(
                            tierForLevel(level), props),
                    PowerBlocks::solidMetalProps));
        }
    }

    private static DeferredBlock<de.mts.syscore.power.platform.transformer.TransformerBushingBlock> registerBushing(
            String id, de.mts.syscore.api.power.VoltageTier voltage, int heightPx) {
        return BLOCKS.registerBlock(id,
                props -> new de.mts.syscore.power.platform.transformer.TransformerBushingBlock(voltage, heightPx, props),
                PowerBlocks::switchboardProps);
    }

    private static BlockBehaviour.Properties solidMetalProps(BlockBehaviour.Properties props) {
        return props.strength(3.5f, 6.0f)
                .sound(SoundType.METAL)
                .noOcclusion()
                .requiresCorrectToolForDrops();
    }

    /**
     * Block entity type of the switchboard cabinets. Registered AFTER all blocks;
     * the block set is resolved lazily inside the supplier lambda (no holder.get()
     * at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SwitchboardBlockEntity>>
            SWITCHBOARD_BE = PowerBlockEntities.BLOCK_ENTITIES.register("switchboard", () -> {
                Set<Block> blocks = new LinkedHashSet<>();
                for (DeferredBlock<? extends Block> holder : ALL_SWITCHBOARDS) {
                    blocks.add(holder.get());
                }
                return new BlockEntityType<SwitchboardBlockEntity>(SwitchboardBlockEntity.newSupplier(), blocks);
            });

    private static de.mts.syscore.api.tier.IPowerTier tierForLevel(int level) {
        return switch (level) {
            case 1 -> PowerTiers.PT1;
            case 2 -> PowerTiers.PT2;
            case 3 -> PowerTiers.PT3;
            case 4 -> PowerTiers.PT4;
            case 5 -> PowerTiers.PT5;
            case 6 -> PowerTiers.PT6;
            case 7 -> PowerTiers.PT7;
            case 8 -> PowerTiers.PT8;
            default -> throw new IllegalArgumentException("Unknown tier level: " + level);
        };
    }

    private static BlockBehaviour.Properties switchboardProps(BlockBehaviour.Properties props) {
        return props.strength(3.5f, 6.0f)
                .sound(SoundType.METAL)
                .noOcclusion()
                .requiresCorrectToolForDrops();
    }

    private PowerBlocks() {
    }
}