package de.mts.syscore.power.core.multiblock;

import de.mts.syscore.api.DirectionAxis;
import de.mts.syscore.api.NodePos;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.multiblock.ArBuildProvider;
import de.mts.syscore.api.multiblock.ArGhostBlock;
import de.mts.syscore.api.multiblock.ArGhostState;
import de.mts.syscore.api.multiblock.DefaultArBuildProvider;
import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockBlueprintRegistry;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.MultiblockValidationResult;
import de.mts.syscore.api.multiblock.MultiblockValidator;
import de.mts.syscore.api.multiblock.PatternRequirement;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.converter.FeConverterSpec;
import de.mts.syscore.power.core.transformer.TransformerSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Canonical pure-Java blueprints for all 8 multiblock power transformers
 * ({@code syscore_power:transformer_pt1..8}) and all 8 bidirectional FE converters
 * ({@code syscore_power:fe_converter_pt1..8}).
 */
public final class PowerMultiblockBlueprints {

    public static final String NS = "syscore_power";

    // Transformer structure block IDs
    public static final String TRANSFORMER_TANK_CASING = NS + ":transformer_tank_casing";
    public static final String TRANSFORMER_CORE_BLOCK = NS + ":transformer_core_block";
    public static final String TRANSFORMER_RADIATOR = NS + ":transformer_radiator";
    public static final String TRANSFORMER_CONSERVATOR = NS + ":transformer_conservator";

    // Bushing block IDs (6 main grid voltage tiers)
    public static final String BUSHING_230V = NS + ":transformer_bushing_230v";
    public static final String BUSHING_600V = NS + ":transformer_bushing_600v";
    public static final String BUSHING_1KV = NS + ":transformer_bushing_1kv";
    public static final String BUSHING_20KV = NS + ":transformer_bushing_20kv";
    public static final String BUSHING_110KV = NS + ":transformer_bushing_110kv";
    public static final String BUSHING_380KV = NS + ":transformer_bushing_380kv";

    // FE converter structure block IDs
    public static final String CONVERTER_CASING = NS + ":converter_casing";
    public static final String CONVERTER_POWER_MODULE = NS + ":converter_power_module";
    public static final String CONVERTER_HEATSINK = NS + ":converter_heatsink";
    public static final String FE_CONVERTER_PORT = NS + ":fe_converter_port";

    // Phase 4: Synchronous turbine, BESS, and SMES structure block IDs
    public static final String TURBINE_CASING = NS + ":turbine_casing";
    public static final String TURBINE_ROTOR_HOUSING = NS + ":turbine_rotor_housing";
    public static final String BESS_CASING = NS + ":bess_casing";
    public static final String BESS_RACK_BLOCK = NS + ":bess_rack_block";
    public static final String SMES_CRYO_CASING = NS + ":smes_cryo_casing";

    // Phase 5: Large wind turbine structure block IDs
    public static final String WIND_TURBINE_TOWER = NS + ":wind_turbine_tower";
    public static final String WIND_TURBINE_NACELLE = NS + ":wind_turbine_nacelle";

    public static final List<String> ALL_BUSHINGS = List.of(
            BUSHING_230V, BUSHING_600V, BUSHING_1KV, BUSHING_20KV, BUSHING_110KV, BUSHING_380KV);

    private static final Map<String, VoltageTier> BUSHING_VOLTAGES = Map.of(
            BUSHING_230V, VoltageTier.AC_230V,
            BUSHING_600V, VoltageTier.AC_600V_3P,
            BUSHING_1KV, VoltageTier.LV_1KV,
            BUSHING_20KV, VoltageTier.MV_20KV,
            BUSHING_110KV, VoltageTier.HV_110KV,
            BUSHING_380KV, VoltageTier.EHV_380KV
    );

    private static final Map<Integer, IMultiblockBlueprint> TRANSFORMERS;
    private static final Map<Integer, IMultiblockBlueprint> CONVERTERS;
    private static final Map<Integer, IMultiblockBlueprint> SYNC_TURBINES;
    private static final Map<Integer, IMultiblockBlueprint> BESS_UNITS;
    private static final Map<Integer, IMultiblockBlueprint> SMES_UNITS;
    private static final Map<Integer, IMultiblockBlueprint> LARGE_WIND_TURBINES;
    private static final List<IMultiblockBlueprint> ALL;

    static {
        Map<Integer, IMultiblockBlueprint> tr = new LinkedHashMap<>();
        Map<Integer, IMultiblockBlueprint> cv = new LinkedHashMap<>();
        Map<Integer, IMultiblockBlueprint> tb = new LinkedHashMap<>();
        Map<Integer, IMultiblockBlueprint> bs = new LinkedHashMap<>();
        Map<Integer, IMultiblockBlueprint> sm = new LinkedHashMap<>();
        Map<Integer, IMultiblockBlueprint> wt = new LinkedHashMap<>();
        List<IMultiblockBlueprint> all = new ArrayList<>(28);

        for (int lvl = 1; lvl <= 8; lvl++) {
            IPowerTier tier = PowerTiers.byLevel(lvl).orElseThrow();
            IMultiblockBlueprint tBp = buildTransformerBlueprint(tier);
            IMultiblockBlueprint cBp = buildConverterBlueprint(tier);
            tr.put(lvl, tBp);
            cv.put(lvl, cBp);
            all.add(tBp);
            all.add(cBp);
        }
        for (int lvl = 3; lvl <= 6; lvl++) {
            IPowerTier tier = PowerTiers.byLevel(lvl).orElseThrow();
            IMultiblockBlueprint tbBp = buildSyncTurbineBlueprint(tier);
            tb.put(lvl, tbBp);
            all.add(tbBp);
        }
        for (int lvl = 4; lvl <= 6; lvl++) {
            IPowerTier tier = PowerTiers.byLevel(lvl).orElseThrow();
            IMultiblockBlueprint bsBp = buildBessBlueprint(tier);
            bs.put(lvl, bsBp);
            all.add(bsBp);
        }
        for (int lvl = 7; lvl <= 8; lvl++) {
            IPowerTier tier = PowerTiers.byLevel(lvl).orElseThrow();
            IMultiblockBlueprint smBp = buildSmesBlueprint(tier);
            sm.put(lvl, smBp);
            all.add(smBp);
        }
        for (int lvl = 3; lvl <= 5; lvl++) {
            IPowerTier tier = PowerTiers.byLevel(lvl).orElseThrow();
            IMultiblockBlueprint wtBp = buildLargeWindTurbineBlueprint(tier);
            wt.put(lvl, wtBp);
            all.add(wtBp);
        }

        TRANSFORMERS = Collections.unmodifiableMap(tr);
        CONVERTERS = Collections.unmodifiableMap(cv);
        SYNC_TURBINES = Collections.unmodifiableMap(tb);
        BESS_UNITS = Collections.unmodifiableMap(bs);
        SMES_UNITS = Collections.unmodifiableMap(sm);
        LARGE_WIND_TURBINES = Collections.unmodifiableMap(wt);
        ALL = Collections.unmodifiableList(all);
    }

    private PowerMultiblockBlueprints() {
    }

    public static String transformerControllerId(int tierLevel) {
        return NS + ":transformer_controller_pt" + tierLevel;
    }

    public static String converterControllerId(int tierLevel) {
        return NS + ":fe_converter_controller_pt" + tierLevel;
    }

    public static String syncTurbineControllerId(int tierLevel) {
        return NS + ":sync_turbine_controller_pt" + tierLevel;
    }

    public static String bessControllerId(int tierLevel) {
        return NS + ":bess_controller_pt" + tierLevel;
    }

    public static String smesControllerId(int tierLevel) {
        return NS + ":smes_controller_pt" + tierLevel;
    }

    public static String largeWindTurbineControllerId(int tierLevel) {
        return NS + ":large_wind_turbine_controller_pt" + tierLevel;
    }

    public static String bushingIdFor(VoltageTier voltage) {
        return switch (voltage) {
            case AC_230V -> BUSHING_230V;
            case AC_600V_3P -> BUSHING_600V;
            case LV_1KV -> BUSHING_1KV;
            case MV_20KV -> BUSHING_20KV;
            case HV_110KV -> BUSHING_110KV;
            case EHV_380KV -> BUSHING_380KV;
            case EXOTIC_48V -> BUSHING_230V;
        };
    }

    public static VoltageTier bushingVoltageOf(String blockId) {
        return blockId == null ? null : BUSHING_VOLTAGES.get(blockId);
    }

    public static Set<String> acceptedBushingsUpTo(int maxVolts) {
        Set<String> set = new LinkedHashSet<>();
        for (String id : ALL_BUSHINGS) {
            VoltageTier vt = BUSHING_VOLTAGES.get(id);
            if (vt != null && vt.nominalVolts() <= maxVolts) {
                set.add(id);
            }
        }
        return Collections.unmodifiableSet(set);
    }

    public static NodePos primaryBushingOffset(int tierLevel) {
        return tierLevel <= 2 ? new NodePos(-1, 2, 0) : new NodePos(-1, 3, 0);
    }

    public static NodePos secondaryBushingOffset(int tierLevel) {
        return tierLevel <= 2 ? new NodePos(1, 2, 0) : new NodePos(1, 3, 0);
    }

    public static NodePos converterGridBushingOffset() {
        return new NodePos(0, 2, 0);
    }

    public static NodePos converterFePortOffset() {
        return new NodePos(0, 0, 2);
    }

    public static NodePos turbineGridBushingOffset() {
        return new NodePos(0, 2, 0);
    }

    public static NodePos storageGridBushingOffset() {
        return new NodePos(0, 2, 0);
    }

    public static NodePos windTurbineGridBushingOffset() {
        return new NodePos(0, 0, 2);
    }

    public static NodePos windTurbineRotorHubOffset() {
        return new NodePos(0, 4, 0);
    }

    public static IMultiblockBlueprint transformer(int tierLevel) {
        IMultiblockBlueprint bp = TRANSFORMERS.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown transformer tier: PT" + tierLevel);
        }
        return bp;
    }

    public static IMultiblockBlueprint converter(int tierLevel) {
        IMultiblockBlueprint bp = CONVERTERS.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown converter tier: PT" + tierLevel);
        }
        return bp;
    }

    public static IMultiblockBlueprint syncTurbine(int tierLevel) {
        IMultiblockBlueprint bp = SYNC_TURBINES.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown sync turbine tier: PT" + tierLevel);
        }
        return bp;
    }

    public static IMultiblockBlueprint bess(int tierLevel) {
        IMultiblockBlueprint bp = BESS_UNITS.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown BESS tier: PT" + tierLevel);
        }
        return bp;
    }

    public static IMultiblockBlueprint smes(int tierLevel) {
        IMultiblockBlueprint bp = SMES_UNITS.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown SMES tier: PT" + tierLevel);
        }
        return bp;
    }

    public static IMultiblockBlueprint largeWindTurbine(int tierLevel) {
        IMultiblockBlueprint bp = LARGE_WIND_TURBINES.get(tierLevel);
        if (bp == null) {
            throw new IllegalArgumentException("Unknown large wind turbine tier: PT" + tierLevel);
        }
        return bp;
    }

    public static List<IMultiblockBlueprint> all() {
        return ALL;
    }

    /** Idempotently registers all 28 blueprints into the given registry. */
    public static void registerAll(MultiblockBlueprintRegistry registry) {
        for (IMultiblockBlueprint bp : ALL) {
            if (registry.get(bp.id()).isEmpty()) {
                registry.register(bp.id(), bp);
            }
        }
    }

    private static PatternRequirement req(int x, int y, int z, String blockId,
                                          boolean isController, boolean isHatch) {
        return new PatternRequirement(new NodePos(x, y, z), Set.of(blockId), blockId, isController, isHatch, Map.of());
    }

    private static PatternRequirement bushingReq(int x, int y, int z, Set<String> accepted, String displayId) {
        return new PatternRequirement(new NodePos(x, y, z), accepted, displayId, false, true, Map.of());
    }

    private static String defaultPrimaryBushing(int lvl) {
        return switch (lvl) {
            case 1, 2 -> BUSHING_230V;
            case 3 -> BUSHING_600V;
            case 4, 5 -> BUSHING_1KV;
            case 6 -> BUSHING_20KV;
            default -> BUSHING_110KV;
        };
    }

    private static String defaultSecondaryBushing(int lvl) {
        return switch (lvl) {
            case 1, 2 -> BUSHING_600V;
            case 3 -> BUSHING_1KV;
            case 4, 5 -> BUSHING_20KV;
            case 6 -> BUSHING_110KV;
            default -> BUSHING_380KV;
        };
    }

    private static IMultiblockBlueprint buildTransformerBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        TransformerSpec spec = TransformerSpec.of(tier);
        String controllerId = transformerControllerId(lvl);
        Key id = new Key(NS, "transformer_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(spec.maxAllowedVolts());
        String primaryDisplay = defaultPrimaryBushing(lvl);
        String secondaryDisplay = defaultSecondaryBushing(lvl);
        boolean tall = lvl >= 3;
        int heightY = tall ? 4 : 3;

        List<PatternRequirement> reqs = new ArrayList<>();
        // y = 0 base layer
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else {
                    reqs.add(req(x, 0, z, TRANSFORMER_TANK_CASING, false, false));
                }
            }
        }
        // y = 1 core + side radiators
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 1) {
                    reqs.add(req(x, 1, z, TRANSFORMER_CORE_BLOCK, false, false));
                } else if ((x == -1 || x == 1) && z == 1) {
                    reqs.add(req(x, 1, z, TRANSFORMER_RADIATOR, false, false));
                } else {
                    reqs.add(req(x, 1, z, TRANSFORMER_TANK_CASING, false, false));
                }
            }
        }
        // y = 2 upper core layer on PT3..PT8
        if (tall) {
            for (int z = 0; z <= 2; z++) {
                for (int x = -1; x <= 1; x++) {
                    if (x == 0 && z == 1) {
                        reqs.add(req(x, 2, z, TRANSFORMER_CORE_BLOCK, false, false));
                    } else if ((x == -1 || x == 1) && z == 1) {
                        reqs.add(req(x, 2, z, TRANSFORMER_RADIATOR, false, false));
                    } else {
                        reqs.add(req(x, 2, z, TRANSFORMER_TANK_CASING, false, false));
                    }
                }
            }
        }
        // Top roof layer: bushings + tank cap (+ conservator on PT3..PT8)
        int topY = heightY - 1;
        NodePos pOff = primaryBushingOffset(lvl);
        NodePos sOff = secondaryBushingOffset(lvl);
        reqs.add(req(0, topY, 1, TRANSFORMER_TANK_CASING, false, false));
        if (tall) {
            reqs.add(req(0, topY, 2, TRANSFORMER_CONSERVATOR, false, false));
        }
        reqs.add(bushingReq(pOff.x(), pOff.y(), pOff.z(), allowedBushings, primaryDisplay));
        reqs.add(bushingReq(sOff.x(), sOff.y(), sOff.z(), allowedBushings, secondaryDisplay));

        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, heightY, 3, reqs);

        MultiblockValidator validator = (pat, controller, facing, worldLookup) -> {
            MultiblockValidationResult base = MultiblockValidator.PATTERN_ONLY.validate(pat, controller, facing, worldLookup);
            NodePos pWorld = addOffset(controller, MultiblockPattern.rotateOffset(pOff, facing));
            NodePos sWorld = addOffset(controller, MultiblockPattern.rotateOffset(sOff, facing));
            VoltageTier pVolt = bushingVoltageOf(worldLookup.apply(pWorld));
            VoltageTier sVolt = bushingVoltageOf(worldLookup.apply(sWorld));
            if (pVolt != null && sVolt != null && pVolt == sVolt) {
                Set<NodePos> matched = new LinkedHashSet<>(base.matchedPositions());
                matched.remove(sWorld);
                Map<NodePos, String> wrong = new LinkedHashMap<>(base.wrongBlockPositions());
                wrong.put(sWorld, secondaryDisplay);
                return new MultiblockValidationResult(false, matched, base.missingPositions(), wrong);
            }
            return base;
        };

        ArBuildProvider arProvider = (bp, controller, facing, worldLookup) -> {
            List<ArGhostBlock> base = DefaultArBuildProvider.INSTANCE.ghostBlocks(bp, controller, facing, worldLookup);
            NodePos pWorld = addOffset(controller, MultiblockPattern.rotateOffset(pOff, facing));
            NodePos sWorld = addOffset(controller, MultiblockPattern.rotateOffset(sOff, facing));
            VoltageTier pVolt = bushingVoltageOf(worldLookup.apply(pWorld));
            VoltageTier sVolt = bushingVoltageOf(worldLookup.apply(sWorld));
            if (pVolt == null || sVolt == null || pVolt != sVolt) {
                return base;
            }
            List<ArGhostBlock> adjusted = new ArrayList<>(base.size());
            for (ArGhostBlock g : base) {
                if (g.pos().equals(sWorld) && g.state() == ArGhostState.CORRECT) {
                    adjusted.add(new ArGhostBlock(g.pos(), secondaryDisplay, g.actualBlockId(),
                            ArGhostState.WRONG, g.layer(), g.layerCount()));
                } else {
                    adjusted.add(g);
                }
            }
            return adjusted;
        };

        return new SimpleBlueprint(id, pattern, validator, arProvider);
    }

    private static IMultiblockBlueprint buildConverterBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        FeConverterSpec spec = FeConverterSpec.of(tier);
        String controllerId = converterControllerId(lvl);
        Key id = new Key(NS, "fe_converter_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(spec.maxAllowedVolts());
        String displayBushing = bushingIdFor(tier.defaultVoltage());

        List<PatternRequirement> reqs = new ArrayList<>();
        // y = 0 base layer
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else if (x == 0 && z == 2) {
                    reqs.add(req(0, 0, 2, FE_CONVERTER_PORT, false, true));
                } else {
                    reqs.add(req(x, 0, z, CONVERTER_CASING, false, false));
                }
            }
        }
        // y = 1 core power module + side heatsinks
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 1) {
                    reqs.add(req(x, 1, z, CONVERTER_POWER_MODULE, false, false));
                } else if ((x == -1 || x == 1) && z == 1) {
                    reqs.add(req(x, 1, z, CONVERTER_HEATSINK, false, false));
                } else {
                    reqs.add(req(x, 1, z, CONVERTER_CASING, false, false));
                }
            }
        }
        // y = 2 top casing + single grid bushing
        reqs.add(req(0, 2, 1, CONVERTER_CASING, false, false));
        reqs.add(bushingReq(0, 2, 0, allowedBushings, displayBushing));

        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, 3, 3, reqs);
        return new SimpleBlueprint(id, pattern, MultiblockValidator.PATTERN_ONLY, DefaultArBuildProvider.INSTANCE);
    }

    private static IMultiblockBlueprint buildSyncTurbineBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        String controllerId = syncTurbineControllerId(lvl);
        Key id = new Key(NS, "sync_turbine_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(tier.defaultVoltage().nominalVolts());
        String displayBushing = bushingIdFor(tier.defaultVoltage());

        List<PatternRequirement> reqs = new ArrayList<>();
        // 3x3x4: x in -1..1, y in 0..2, z in 0..3; controller at (0,0,0)
        for (int z = 0; z <= 3; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else {
                    reqs.add(req(x, 0, z, TURBINE_CASING, false, false));
                }
            }
        }
        // y = 1: rotor shaft at (0,1,1) and (0,1,2)
        for (int z = 0; z <= 3; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && (z == 1 || z == 2)) {
                    reqs.add(req(x, 1, z, TURBINE_ROTOR_HOUSING, false, false));
                } else {
                    reqs.add(req(x, 1, z, TURBINE_CASING, false, false));
                }
            }
        }
        // y = 2: roof bushing at (0,2,0), casing elsewhere
        for (int z = 0; z <= 3; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(bushingReq(0, 2, 0, allowedBushings, displayBushing));
                } else if (x == 0 || z == 1 || z == 2) {
                    reqs.add(req(x, 2, z, TURBINE_CASING, false, false));
                }
            }
        }
        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, 3, 4, reqs);
        return new SimpleBlueprint(id, pattern, MultiblockValidator.PATTERN_ONLY, DefaultArBuildProvider.INSTANCE);
    }

    private static IMultiblockBlueprint buildBessBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        String controllerId = bessControllerId(lvl);
        Key id = new Key(NS, "bess_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(tier.defaultVoltage().nominalVolts());
        String displayBushing = bushingIdFor(tier.defaultVoltage());

        List<PatternRequirement> reqs = new ArrayList<>();
        // 3x3x3 container: outer bess_casing, interior bess_rack_block at (0,1,1), bushing at (0,2,0)
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else {
                    reqs.add(req(x, 0, z, BESS_CASING, false, false));
                }
            }
        }
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 1) {
                    reqs.add(req(x, 1, z, BESS_RACK_BLOCK, false, false));
                } else {
                    reqs.add(req(x, 1, z, BESS_CASING, false, false));
                }
            }
        }
        reqs.add(bushingReq(0, 2, 0, allowedBushings, displayBushing));
        reqs.add(req(0, 2, 1, BESS_CASING, false, false));
        reqs.add(req(-1, 2, 1, BESS_CASING, false, false));
        reqs.add(req(1, 2, 1, BESS_CASING, false, false));
        reqs.add(req(0, 2, 2, BESS_CASING, false, false));

        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, 3, 3, reqs);
        return new SimpleBlueprint(id, pattern, MultiblockValidator.PATTERN_ONLY, DefaultArBuildProvider.INSTANCE);
    }

    private static IMultiblockBlueprint buildSmesBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        String controllerId = smesControllerId(lvl);
        Key id = new Key(NS, "smes_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(tier.defaultVoltage().nominalVolts());
        String displayBushing = bushingIdFor(tier.defaultVoltage());

        List<PatternRequirement> reqs = new ArrayList<>();
        // 3x3x3 cryo container: smes_cryo_casing, interior converter_power_module at (0,1,1), bushing at (0,2,0)
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else {
                    reqs.add(req(x, 0, z, SMES_CRYO_CASING, false, false));
                }
            }
        }
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 1) {
                    reqs.add(req(x, 1, z, CONVERTER_POWER_MODULE, false, false));
                } else {
                    reqs.add(req(x, 1, z, SMES_CRYO_CASING, false, false));
                }
            }
        }
        reqs.add(bushingReq(0, 2, 0, allowedBushings, displayBushing));
        reqs.add(req(0, 2, 1, SMES_CRYO_CASING, false, false));
        reqs.add(req(-1, 2, 1, SMES_CRYO_CASING, false, false));
        reqs.add(req(1, 2, 1, SMES_CRYO_CASING, false, false));
        reqs.add(req(0, 2, 2, SMES_CRYO_CASING, false, false));

        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, 3, 3, reqs);
        return new SimpleBlueprint(id, pattern, MultiblockValidator.PATTERN_ONLY, DefaultArBuildProvider.INSTANCE);
    }

    private static IMultiblockBlueprint buildLargeWindTurbineBlueprint(IPowerTier tier) {
        int lvl = tier.tierLevel();
        String controllerId = largeWindTurbineControllerId(lvl);
        Key id = new Key(NS, "large_wind_turbine_pt" + lvl);
        Set<String> allowedBushings = acceptedBushingsUpTo(tier.defaultVoltage().nominalVolts());
        String displayBushing = bushingIdFor(tier.defaultVoltage());

        List<PatternRequirement> reqs = new ArrayList<>();
        // 3x5x3: y=0 3x3 base (controller at (0,0,0), bushing at (0,0,2)),
        //        y=1..3 mast at (0,y,1),
        //        y=4 nacelle at (0,4,1) and rotor hub at (0,4,0).
        for (int z = 0; z <= 2; z++) {
            for (int x = -1; x <= 1; x++) {
                if (x == 0 && z == 0) {
                    reqs.add(req(0, 0, 0, controllerId, true, false));
                } else if (x == 0 && z == 2) {
                    reqs.add(bushingReq(0, 0, 2, allowedBushings, displayBushing));
                } else {
                    reqs.add(req(x, 0, z, WIND_TURBINE_TOWER, false, false));
                }
            }
        }
        for (int y = 1; y <= 3; y++) {
            reqs.add(req(0, y, 1, WIND_TURBINE_TOWER, false, false));
        }
        reqs.add(req(0, 4, 1, WIND_TURBINE_NACELLE, false, false));
        reqs.add(req(0, 4, 0, WIND_TURBINE_NACELLE, false, false));

        MultiblockPattern pattern = new MultiblockPattern(id.toString(), 3, 5, 3, reqs);
        return new SimpleBlueprint(id, pattern, MultiblockValidator.PATTERN_ONLY, DefaultArBuildProvider.INSTANCE);
    }

    public static NodePos addOffset(NodePos base, NodePos offset) {
        return new NodePos(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z());
    }

    /** Convenience helper: counts occurrences of a block ID inside a pattern's resolved world positions. */
    public static int countMatchingBlocks(MultiblockPattern pattern, NodePos controller, DirectionAxis facing,
                                          String blockId, Function<NodePos, String> worldLookup) {
        int count = 0;
        for (NodePos pos : pattern.resolveWorldPositions(controller, facing).keySet()) {
            if (blockId.equals(worldLookup.apply(pos))) {
                count++;
            }
        }
        return count;
    }

    private record SimpleBlueprint(
            Key id,
            MultiblockPattern pattern,
            MultiblockValidator validator,
            ArBuildProvider arBuildProvider
    ) implements IMultiblockBlueprint {
    }
}
