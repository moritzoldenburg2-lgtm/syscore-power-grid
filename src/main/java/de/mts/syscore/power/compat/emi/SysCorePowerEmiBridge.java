package de.mts.syscore.power.compat.emi;

import de.mts.syscore.api.multiblock.IMultiblockBlueprint;
import de.mts.syscore.api.multiblock.MultiblockPattern;
import de.mts.syscore.api.multiblock.PatternRequirement;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import de.mts.syscore.power.core.cable.PowerCableCatalog;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints;
import de.mts.syscore.power.core.storage.StorageSpec;
import de.mts.syscore.power.core.transformer.TransformerSpec;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-hard-dependency EMI/JEI bridge exposing all 28 multiblock blueprints with exact
 * Bill of Materials (BOM), coolant/electrolyte/fuel compatibility specs, and ingredient
 * info pages for cables, terminal clamps, and the E-Stop pillar.
 * <p>
 * Note: For Minecraft 26.1.2 / NeoForge 26.1.2.130, JEI {@code 29.54.0.123} is the active
 * Maven runtime artifact (mirroring {@code syscore-core}). This bridge keeps EMI integration
 * ready without introducing an unresolved compile dependency.
 * </p>
 */
public final class SysCorePowerEmiBridge {

    public record BomEntry(
            List<String> acceptedBlockIds,
            String displayBlockId,
            int count,
            boolean controller
    ) {
    }

    public record MultiblockDescriptor(
            String blueprintId,
            String controllerId,
            int widthX,
            int heightY,
            int depthZ,
            int tierLevel,
            String tierCode,
            String voltageSummary,
            long nominalWatts,
            String mediumKey,
            int minMediumMb,
            List<BomEntry> bom
    ) {
    }

    public record MediaDescriptor(
            String id,
            String fluidId,
            String bucketItemId,
            String tierRange,
            String machineGroupKey,
            int minFillMb,
            String lockoutKey,
            String roleKey,
            List<String> catalystItemIds
    ) {
    }

    public record InfoPageDescriptor(
            String itemId,
            String infoTranslationKey,
            List<String> formatArgs
    ) {
    }

    private SysCorePowerEmiBridge() {
    }

    public static boolean isEmiLoaded() {
        try {
            return ModList.get() != null && ModList.get().isLoaded("emi");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static List<MultiblockDescriptor> collectAllMultiblocks() {
        List<MultiblockDescriptor> out = new ArrayList<>();
        for (IMultiblockBlueprint bp : PowerMultiblockBlueprints.all()) {
            String bpId = bp.id().toString();
            MultiblockPattern pattern = bp.pattern();
            String controllerId = findControllerId(pattern);
            int tierLevel = parseTierLevel(bp.id().path());
            IPowerTier tier = PowerTiers.byLevel(tierLevel).orElse(PowerTiers.PT1);
            String mediumKey = "none";
            int minMb = 0;
            String voltSummary = formatVoltage(tier.defaultVoltage().nominalVolts());

            if (bp.id().path().startsWith("transformer_")) {
                TransformerSpec spec = TransformerSpec.of(tier);
                mediumKey = spec.cooling().name().toLowerCase(Locale.ROOT);
                minMb = spec.requiredFluidMb();
                voltSummary = "<= " + formatVoltage(spec.maxAllowedVolts());
            } else if (bp.id().path().startsWith("bess_")) {
                StorageSpec spec = StorageSpec.bess(tier);
                mediumKey = spec.medium().name().toLowerCase(Locale.ROOT);
                minMb = spec.minRequiredMediumMb();
            } else if (bp.id().path().startsWith("smes_")) {
                StorageSpec spec = StorageSpec.smes(tier);
                mediumKey = spec.medium().name().toLowerCase(Locale.ROOT);
                minMb = spec.minRequiredMediumMb();
            } else if (bp.id().path().startsWith("sync_turbine_")) {
                mediumKey = "fuel";
                minMb = 1_000;
            } else if (bp.id().path().startsWith("fe_converter_")) {
                mediumKey = "dry_air";
            } else if (bp.id().path().startsWith("large_wind_turbine_")) {
                mediumKey = "wind";
            }

            List<BomEntry> bom = extractBom(pattern);
            out.add(new MultiblockDescriptor(
                    bpId,
                    controllerId,
                    pattern.getWidthX(),
                    pattern.getHeightY(),
                    pattern.getDepthZ(),
                    tier.tierLevel(),
                    tier.code(),
                    voltSummary,
                    tier.nominalWatts(),
                    mediumKey,
                    minMb,
                    bom
            ));
        }
        return Collections.unmodifiableList(out);
    }

    public static List<MediaDescriptor> collectAllMedia() {
        return List.of(
                new MediaDescriptor(
                        "transformer_oil",
                        "syscore_power:transformer_oil",
                        "syscore_power:transformer_oil_bucket",
                        "PT3-PT6",
                        "jei.syscore_power.media.group.transformer",
                        TransformerSpec.of(PowerTiers.PT3).requiredFluidMb(),
                        "lockout.syscore_power.buchholz_trip",
                        "jei.syscore_power.media.role.cooling",
                        List.of(
                                "syscore_power:transformer_controller_pt3",
                                "syscore_power:transformer_controller_pt4",
                                "syscore_power:transformer_controller_pt5",
                                "syscore_power:transformer_controller_pt6"
                        )),
                new MediaDescriptor(
                        "sf6_gas",
                        "syscore_power:sf6_gas",
                        "syscore_power:sf6_gas_bucket",
                        "PT7-PT8",
                        "jei.syscore_power.media.group.hv_cryo",
                        TransformerSpec.of(PowerTiers.PT7).requiredFluidMb(),
                        "lockout.syscore_power.quench",
                        "jei.syscore_power.media.role.cryo",
                        List.of(
                                "syscore_power:transformer_controller_pt7",
                                "syscore_power:transformer_controller_pt8",
                                "syscore_power:smes_controller_pt7",
                                "syscore_power:smes_controller_pt8"
                        )),
                new MediaDescriptor(
                        "battery_acid",
                        "syscore_power:battery_acid",
                        "syscore_power:battery_acid_bucket",
                        "PT2",
                        "jei.syscore_power.media.group.cabinet_bat",
                        StorageSpec.cabinetBattery(PowerTiers.PT2).minRequiredMediumMb(),
                        "lockout.syscore_power.thermal_runaway",
                        "jei.syscore_power.media.role.electrolyte",
                        List.of("syscore_power:cabinet_battery_pt2")),
                new MediaDescriptor(
                        "lithium_electrolyte",
                        "syscore_power:lithium_electrolyte",
                        "syscore_power:lithium_electrolyte_bucket",
                        "PT3-PT6",
                        "jei.syscore_power.media.group.bess",
                        StorageSpec.cabinetBattery(PowerTiers.PT3).minRequiredMediumMb(),
                        "lockout.syscore_power.thermal_runaway",
                        "jei.syscore_power.media.role.electrolyte",
                        List.of(
                                "syscore_power:cabinet_battery_pt3",
                                "syscore_power:bess_controller_pt4",
                                "syscore_power:bess_controller_pt5",
                                "syscore_power:bess_controller_pt6"
                        )),
                new MediaDescriptor(
                        "generator_fuel",
                        "syscore_power:transformer_oil",
                        "syscore_power:transformer_oil_bucket",
                        "PT1-PT6",
                        "jei.syscore_power.media.group.generators",
                        1_000,
                        "lockout.syscore_power.sync_fault",
                        "jei.syscore_power.media.role.fuel",
                        List.of(
                                "syscore_power:diesel_generator_pt1",
                                "syscore_power:diesel_generator_pt2",
                                "syscore_power:sync_turbine_controller_pt3",
                                "syscore_power:sync_turbine_controller_pt4"
                        ))
        );
    }

    public static List<InfoPageDescriptor> collectAllInfoPages() {
        List<InfoPageDescriptor> pages = new ArrayList<>();
        for (PowerCableDefinition cable : PowerCableCatalog.all()) {
            String lossPct = String.format(Locale.ROOT, "%.3f%%", cable.lossPerBlock() * 100.0);
            pages.add(new InfoPageDescriptor(
                    "syscore_power:" + cable.id(),
                    "jei.syscore_power.info.cable",
                    List.of(
                            formatVoltage(cable.voltage().nominalVolts()),
                            cable.tier().code(),
                            formatWatts(cable.maxWatts()),
                            lossPct,
                            cable.heavyDoubleStripe() ? "YES" : "NO"
                    )
            ));
        }
        for (TerminalModuleKind kind : TerminalModuleKind.values()) {
            String path = kind.moduleKey().path();
            pages.add(new InfoPageDescriptor(
                    "syscore_power:" + path,
                    "jei.syscore_power.info.clamp." + path,
                    List.of()
            ));
        }
        pages.add(new InfoPageDescriptor(
                "syscore_power:e_stop_pillar",
                "jei.syscore_power.info.e_stop_pillar",
                List.of()
        ));
        return Collections.unmodifiableList(pages);
    }

    public static List<BomEntry> extractBom(MultiblockPattern pattern) {
        Map<String, List<String>> acceptedByKey = new LinkedHashMap<>();
        Map<String, String> displayByKey = new LinkedHashMap<>();
        Map<String, Integer> countByKey = new LinkedHashMap<>();
        Map<String, Boolean> ctrlByKey = new LinkedHashMap<>();

        for (PatternRequirement req : pattern.getRequirements()) {
            List<String> sortedAccepted = new ArrayList<>(req.acceptedBlockIds());
            Collections.sort(sortedAccepted);
            String key = (req.isController() ? "C|" : "P|") + String.join(",", sortedAccepted);
            acceptedByKey.putIfAbsent(key, sortedAccepted);
            displayByKey.putIfAbsent(key, req.displayBlockId());
            countByKey.merge(key, 1, Integer::sum);
            ctrlByKey.putIfAbsent(key, req.isController());
        }

        List<BomEntry> result = new ArrayList<>(countByKey.size());
        for (String key : countByKey.keySet()) {
            result.add(new BomEntry(
                    acceptedByKey.get(key),
                    displayByKey.get(key),
                    countByKey.get(key),
                    ctrlByKey.get(key)
            ));
        }
        return Collections.unmodifiableList(result);
    }

    private static String findControllerId(MultiblockPattern pattern) {
        for (PatternRequirement req : pattern.getRequirements()) {
            if (req.isController()) {
                return req.displayBlockId();
            }
        }
        return "";
    }

    private static int parseTierLevel(String path) {
        int idx = path.lastIndexOf("_pt");
        if (idx >= 0 && idx + 3 < path.length()) {
            try {
                return Integer.parseInt(path.substring(idx + 3));
            } catch (NumberFormatException ignored) {
            }
        }
        return 1;
    }

    public static String formatVoltage(int volts) {
        return volts >= 1_000 ? (volts / 1_000) + " kV" : volts + " V";
    }

    public static String formatWatts(double watts) {
        if (watts >= 1_000_000.0) {
            return String.format(Locale.ROOT, "%.0f MW", watts / 1_000_000.0);
        }
        if (watts >= 1_000.0) {
            return String.format(Locale.ROOT, "%.0f kW", watts / 1_000.0);
        }
        return String.format(Locale.ROOT, "%.0f W", watts);
    }
}
