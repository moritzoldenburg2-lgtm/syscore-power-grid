package de.mts.syscore.power.platform;

import de.mts.syscore.api.conduit.CableTrayRegistry;
import de.mts.syscore.api.conduit.PowerCableSpec;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cable.PowerCableCatalog;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import de.mts.syscore.power.registry.PowerItems;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Registers the grid cables with the core {@link CableTrayRegistry}. */
public final class PowerCableBootstrap {

    private static final Logger LOGGER = LoggerFactory.getLogger(SysCorePowerConstants.MOD_NAME);

    private PowerCableBootstrap() {
    }

    /** Core-owned 230 V cable; referenced only, never registered again. */
    public static Identifier coreCable230vId() {
        return Identifier.parse(PowerCableCatalog.CORE_CABLE_230V_ID);
    }

    public static PowerCableSpec toSpec(PowerCableDefinition def) {
        return new PowerCableSpec(def.voltage(), def.maxWatts(), def.lossPerBlock(), def.renderColorRgb(),
                def.heavyDoubleStripe());
    }

    public static void registerCables() {
        if (!CableTrayRegistry.isPowerCable(coreCable230vId())) {
            LOGGER.warn("Core cable {} is not registered in the CableTrayRegistry (load order?); it is not added here.",
                    coreCable230vId());
        }
        for (PowerCableDefinition def : PowerCableCatalog.all()) {
            Identifier id = SysCorePowerConstants.id(def.id());
            if (PowerItems.cables().containsKey(def.id()) && !CableTrayRegistry.isPowerCable(id)) {
                CableTrayRegistry.registerPowerCable(id, toSpec(def));
            }
        }
    }
}
