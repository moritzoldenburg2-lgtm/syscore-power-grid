package de.mts.syscore.power.platform;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.cable.PowerCableDefinition;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Power cable item carrying its pure-Java {@link PowerCableDefinition} and exposing
 * exact voltage, max-power, loss-per-block, and cable-tray routing tooltips (MC 26.1.2).
 */
public class PowerCableItem extends Item {

    private final PowerCableDefinition definition;

    public PowerCableItem(Properties props, PowerCableDefinition definition) {
        super(props);
        this.definition = Objects.requireNonNull(definition, "definition");
    }

    public PowerCableDefinition definition() {
        return definition;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltipAdder, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltipAdder, flag);
        String prefix = "tooltip." + SysCorePowerConstants.MOD_ID + "." + definition.id() + ".";
        tooltipAdder.accept(Component.translatable(prefix + "voltage").withStyle(ChatFormatting.GOLD));
        tooltipAdder.accept(Component.translatable(prefix + "max_power").withStyle(ChatFormatting.AQUA));
        tooltipAdder.accept(Component.translatable(prefix + "loss").withStyle(ChatFormatting.GRAY));
        tooltipAdder.accept(Component.translatable(prefix + "tray").withStyle(ChatFormatting.DARK_GRAY));
    }
}
