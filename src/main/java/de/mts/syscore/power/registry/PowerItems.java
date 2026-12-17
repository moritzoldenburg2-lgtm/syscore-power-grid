package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import de.mts.syscore.power.core.content.PowerGridContent;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.Map;

/** Plain items (materials, assemblies, solar chain) and cable items. Bucket items live in {@link PowerFluids}. */
public final class PowerItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SysCorePowerConstants.MOD_ID);

    private static final Map<String, DeferredItem<Item>> SIMPLE = new LinkedHashMap<>();
    private static final Map<String, DeferredItem<Item>> CABLES = new LinkedHashMap<>();

    static {
        for (String id : PowerGridContent.simpleItems()) {
            SIMPLE.put(id, ITEMS.registerSimpleItem(id));
        }
        for (PowerCableDefinition cable : de.mts.syscore.power.core.cable.PowerCableCatalog.all()) {
            CABLES.put(cable.id(), ITEMS.registerSimpleItem(cable.id()));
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
