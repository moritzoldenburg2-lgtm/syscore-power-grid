package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.platform.SysCoreCapabilities;
import de.mts.syscore.api.tool.ToolAction;
import de.mts.syscore.power.registry.PowerBlocks;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Registers the SysCore capabilities of the switchboard block entity:
 * POWER_ENDPOINT, LOTO_LOCKABLE, TELEMETRY_PROVIDER and TOOL_INTERACTABLE.
 */
public final class PowerCabinetCapabilities {

    private PowerCabinetCapabilities() {
    }

    public static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT, PowerBlocks.SWITCHBOARD_BE.get(),
                (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, PowerBlocks.SWITCHBOARD_BE.get(),
                (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, PowerBlocks.SWITCHBOARD_BE.get(),
                (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, PowerBlocks.SWITCHBOARD_BE.get(),
                (be, side) -> be);
    }
}