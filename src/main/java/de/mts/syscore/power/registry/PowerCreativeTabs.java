package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import de.mts.syscore.power.core.content.PowerGridContent;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Creative tab {@code SysCore: Power & Grid}. */
public final class PowerCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, SysCorePowerConstants.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> POWER_GRID = TABS.register("power_grid",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + SysCorePowerConstants.MOD_ID + ".power_grid"))
                    .icon(() -> new ItemStack(PowerItems.cables().get("power_cable_20kv").get()))
                    .displayItems((params, output) -> {
                        for (PowerCableDefinition cable : de.mts.syscore.power.core.cable.PowerCableCatalog.all()) {
                            output.accept(PowerItems.cables().get(cable.id()).get());
                        }
                        for (String id : PowerGridContent.simpleItems()) {
                            output.accept(PowerItems.simple().get(id).get());
                        }
                        // Phase 2: switchboards, terminal clamps, doors and E-Stop pillar.
                        // Always accept the registered BlockItems (never raw Blocks -> Items.AIR crash).
                        for (var holder : PowerItems.SWITCHBOARD_ITEMS.values()) {
                            output.accept(holder.get());
                        }
                        for (var holder : PowerItems.CLAMP_ITEMS.values()) {
                            output.accept(holder.get());
                        }
                        output.accept(PowerItems.DOOR_SMALL_SOLID.get());
                        output.accept(PowerItems.DOOR_SMALL_WINDOWED.get());
                        output.accept(PowerItems.DOOR_TALL_SOLID.get());
                        output.accept(PowerItems.DOOR_TALL_WINDOWED.get());
                        output.accept(PowerItems.E_STOP_PILLAR_ITEM.get());
                        for (var holder : PowerItems.PHASE3_BLOCK_ITEMS) {
                            output.accept(holder.get());
                        }
                        for (var holder : PowerItems.PHASE4_BLOCK_ITEMS) {
                            output.accept(holder.get());
                        }
                        for (var holder : PowerItems.PHASE5_BLOCK_ITEMS) {
                            output.accept(holder.get());
                        }
                        for (PowerFluids.Entry e : PowerFluids.entries().values()) {
                            output.accept(e.bucket().get());
                        }
                    })
                    .build());

    private PowerCreativeTabs() {
    }
}
