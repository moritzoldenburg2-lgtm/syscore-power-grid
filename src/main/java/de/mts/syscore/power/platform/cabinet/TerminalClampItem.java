package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.ITerminalModule;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Terminal clamp module item: implements the pure-Java {@link ITerminalModule} marker
 * contract and binds its {@link TerminalModuleKind}.
 *
 * <p>Tooltip: shows the compatible cabinet class (LV half-block / HV full-block) and,
 * for the restricted IT/UPS and exotic 48 V clamps, the allowed voltage classes.
 * MC 26.1.2 tooltip signature: {@code appendHoverText(ItemStack, TooltipContext,
 * TooltipDisplay, Consumer<Component>, TooltipFlag)}.
 */
public class TerminalClampItem extends Item implements ITerminalModule {

    private final TerminalModuleKind kind;

    public TerminalClampItem(Properties props, TerminalModuleKind kind) {
        super(props);
        this.kind = kind;
    }

    @Override
    public TerminalModuleKind kind() {
        return kind;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltipAdder, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltipAdder, flag);
        CabinetClass target = kind.cabinetClass();
        tooltipAdder.accept(Component.translatable(
                        "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.compatible",
                        Component.translatable("block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID
                                + ".clamp.class." + target.name().toLowerCase(Locale.ROOT)))
                .withStyle(ChatFormatting.GRAY));
        if (kind.isLv230Only()) {
            tooltipAdder.accept(Component.translatable(
                            "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.lv230_only")
                    .withStyle(ChatFormatting.DARK_AQUA));
        }
    }
}