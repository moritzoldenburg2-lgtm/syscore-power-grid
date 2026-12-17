package de.mts.syscore.power.core.content;

import de.mts.syscore.power.core.cable.PowerCableCatalog;
import de.mts.syscore.power.core.cable.PowerCableDefinition;

import java.util.ArrayList;
import java.util.List;

/** Phase 1 content catalogue: every simple item id and fluid of the add-on. */
public final class PowerGridContent {

    /** Electrical steel and special materials (forms of the 9 special materials/media, fluids excluded). */
    public static final List<String> MATERIAL_ITEMS = List.of(
            "electrical_steel_ingot", "electrical_steel_dust", "electrical_steel_plate", "electrical_steel_foil",
            "hv_porcelain_disc", "hv_insulation_tape", "tungsten_copper_contact",
            "nbti_superconductor_ingot", "nbti_superconductor_wire", "nbti_superconductor_coil");

    /** Transformer, switchgear, generator and storage intermediates. */
    public static final List<String> ASSEMBLY_ITEMS = List.of(
            "varnished_core_lamination", "laminated_core_stack", "wound_transformer_coil", "arc_chute",
            "spring_trip_actuator", "current_sensor_coil", "trip_relay_unit", "stator_segment", "rotor_assembly",
            "exciter_unit", "sync_governor_module", "coated_electrode_foil", "cell_separator", "battery_cell",
            "bms_controller_board", "copper_busbar", "battery_module", "battery_rack_unit");

    /** Four-stage solar cell production chain. */
    public static final List<String> SOLAR_ITEMS = List.of(
            "crude_solar_cell", "solar_cell_matrix_t1", "junction_box_lv",
            "doped_silicon_cell", "solar_cell_matrix_t2", "tempered_solar_glass", "junction_box_mv",
            "tandem_solar_cell", "solar_cell_matrix_t3", "mppt_micro_inverter",
            "multi_junction_cell", "solar_cell_matrix_t4", "anti_reflective_optics");

    public static final List<FluidSpec> FLUIDS = List.of(
            new FluidSpec("molten_electrical_steel", 0xC9D3DE, 1900, 3000, 6000, false, true),
            new FluidSpec("transformer_oil", 0xC9A227, 293, 880, 20, false, false),
            new FluidSpec("sf6_gas", 0xB8D8E8, 293, -6000, 1, true, false),
            new FluidSpec("battery_acid", 0xB9D93B, 293, 1280, 1500, false, false),
            new FluidSpec("lithium_electrolyte", 0xE6E1C5, 293, 1300, 1800, false, false));

    private PowerGridContent() {
    }

    /** All plain items (no cables, no buckets). */
    public static List<String> simpleItems() {
        List<String> out = new ArrayList<>(MATERIAL_ITEMS);
        out.addAll(ASSEMBLY_ITEMS);
        out.addAll(SOLAR_ITEMS);
        return List.copyOf(out);
    }

    /** Cable item ids. */
    public static List<String> cableItems() {
        return PowerCableCatalog.all().stream().map(PowerCableDefinition::id).toList();
    }

    /** Bucket item ids of all fluids and gases. */
    public static List<String> bucketItems() {
        return FLUIDS.stream().map(FluidSpec::bucketId).toList();
    }

    /** Every item registered by this add-on. */
    public static List<String> allItems() {
        List<String> out = new ArrayList<>(simpleItems());
        out.addAll(cableItems());
        out.addAll(bucketItems());
        return List.copyOf(out);
    }
}
