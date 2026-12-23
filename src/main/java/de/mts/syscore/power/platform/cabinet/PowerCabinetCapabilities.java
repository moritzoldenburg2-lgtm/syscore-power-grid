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

        // Phase 3: Bushings expose POWER_ENDPOINT (and POWER_SOURCE for FE_TO_GRID converters).
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT,
                de.mts.syscore.power.registry.PowerBlockEntities.TRANSFORMER_BUSHING_BE.get(),
                (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.POWER_SOURCE,
                de.mts.syscore.power.registry.PowerBlockEntities.TRANSFORMER_BUSHING_BE.get(),
                (be, side) -> be.asPowerSource());

        // Phase 3: Transformer controllers.
        var trBe = de.mts.syscore.power.registry.PowerBlockEntities.TRANSFORMER_CONTROLLER_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, trBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, trBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, trBe, (be, side) -> be);
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, trBe,
                (be, side) -> be.fluidHandler(side));

        // Phase 3: FE converter port & controllers.
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Energy.BLOCK,
                de.mts.syscore.power.registry.PowerBlockEntities.FE_CONVERTER_PORT_BE.get(),
                (be, side) -> be.resolveEnergyHandler(side));
        var cvBe = de.mts.syscore.power.registry.PowerBlockEntities.FE_CONVERTER_CONTROLLER_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, cvBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, cvBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, cvBe, (be, side) -> be);
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, cvBe,
                (be, side) -> be.fluidHandler(side));

        // Phase 4: Generators, synchronous condenser, and energy storage.
        var genBe = de.mts.syscore.power.registry.PowerBlockEntities.GENERATOR_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT, genBe,
                (be, side) -> be.state().spec().family().isMultiblock() ? null : be);
        event.registerBlockEntity(SysCoreCapabilities.POWER_SOURCE, genBe,
                (be, side) -> be.state().spec().family().isMultiblock() ? null : be.asPowerSource());
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, genBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, genBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, genBe, (be, side) -> be);
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, genBe,
                (be, side) -> be.fluidHandler(side));

        var stBe = de.mts.syscore.power.registry.PowerBlockEntities.ENERGY_STORAGE_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT, stBe,
                (be, side) -> be.asCableEndpoint());
        event.registerBlockEntity(SysCoreCapabilities.POWER_SOURCE, stBe,
                (be, side) -> be.state().spec().family().isMultiblock() ? null : be.asPowerSource());
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, stBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, stBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, stBe, (be, side) -> be);
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, stBe,
                (be, side) -> be.fluidHandler(side));

        // Phase 5: Solar panels, small vertical wind turbine (BE exists on BASE only), large wind turbine controllers.
        var solarBe = de.mts.syscore.power.registry.PowerBlockEntities.SOLAR_PANEL_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT, solarBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.POWER_SOURCE, solarBe, (be, side) -> be.asPowerSource());
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, solarBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, solarBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, solarBe, (be, side) -> be);

        var smallWindBe = de.mts.syscore.power.registry.PowerBlockEntities.SMALL_WIND_TURBINE_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.POWER_ENDPOINT, smallWindBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.POWER_SOURCE, smallWindBe,
                (be, side) -> be != null ? be.asPowerSource() : null);
        var smallWindBlock = PowerBlocks.SMALL_WIND_TURBINE.get();
        event.registerBlock(SysCoreCapabilities.LOTO_LOCKABLE, (lvl, pos, state, be, side) -> {
            var basePos = de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock.basePosOf(pos, state);
            return lvl.getBlockEntity(basePos) instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity sw
                    ? sw : null;
        }, smallWindBlock);
        event.registerBlock(SysCoreCapabilities.TELEMETRY_PROVIDER, (lvl, pos, state, be, side) -> {
            var basePos = de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock.basePosOf(pos, state);
            return lvl.getBlockEntity(basePos) instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity sw
                    ? sw : null;
        }, smallWindBlock);
        event.registerBlock(SysCoreCapabilities.TOOL_INTERACTABLE, (lvl, pos, state, be, side) -> {
            var basePos = de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock.basePosOf(pos, state);
            return lvl.getBlockEntity(basePos) instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity sw
                    ? sw : null;
        }, smallWindBlock);

        var largeWindBe = de.mts.syscore.power.registry.PowerBlockEntities.LARGE_WIND_TURBINE_BE.get();
        event.registerBlockEntity(SysCoreCapabilities.LOTO_LOCKABLE, largeWindBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TELEMETRY_PROVIDER, largeWindBe, (be, side) -> be);
        event.registerBlockEntity(SysCoreCapabilities.TOOL_INTERACTABLE, largeWindBe, (be, side) -> be);

        // Milestone 1: SCADA_NODE capability on all 8 machine categories.
        var scadaCap = de.mts.syscore.power.api.platform.SysCorePowerCapabilities.SCADA_NODE;
        event.registerBlockEntity(scadaCap, PowerBlocks.SWITCHBOARD_BE.get(), (be, side) -> be);
        event.registerBlockEntity(scadaCap, trBe, (be, side) -> be);
        event.registerBlockEntity(scadaCap, cvBe, (be, side) -> be);
        event.registerBlockEntity(scadaCap, genBe, (be, side) -> be);
        event.registerBlockEntity(scadaCap, stBe, (be, side) -> be);
        event.registerBlockEntity(scadaCap, solarBe, (be, side) -> be);
        event.registerBlock(scadaCap, (lvl, pos, state, be, side) -> {
            var basePos = de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock.basePosOf(pos, state);
            return lvl.getBlockEntity(basePos) instanceof de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity sw
                    ? sw : null;
        }, smallWindBlock);
        event.registerBlockEntity(scadaCap, largeWindBe, (be, side) -> be);
    }
}