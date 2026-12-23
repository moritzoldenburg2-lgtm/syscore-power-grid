package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.power.api.cabinet.ITerminalModuleDescriptor;
import de.mts.syscore.power.api.cabinet.TerminalModuleRegistry;
import de.mts.syscore.power.api.platform.ITerminalModuleItem;
import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.ITerminalModule;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Terminal clamp module item: implements both {@link ITerminalModule} and the open
 * {@link ITerminalModuleItem} contract bound to its {@link Key}.
 */
public class TerminalClampItem extends Item implements ITerminalModule, ITerminalModuleItem {

    private final @Nullable TerminalModuleKind kind;
    private final Key moduleKey;

    public TerminalClampItem(Properties props, TerminalModuleKind kind) {
        super(props);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.moduleKey = kind.moduleKey();
    }

    public TerminalClampItem(Properties props, Key moduleKey) {
        super(props);
        this.moduleKey = Objects.requireNonNull(moduleKey, "moduleKey");
        this.kind = TerminalModuleKind.fromKey(moduleKey).orElse(null);
    }

    @Override
    public TerminalModuleKind kind() {
        return kind != null ? kind : TerminalModuleKind.FEED_THROUGH_CLAMP;
    }

    @Override
    public Key moduleKey() {
        return moduleKey;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltipAdder, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltipAdder, flag);
        ITerminalModuleDescriptor desc = TerminalModuleRegistry.get(moduleKey).orElse(null);
        boolean hv = desc != null ? desc.isHvClass() : (kind != null && kind.isHv());
        boolean lv230Only = desc != null ? desc.isLv230Only() : (kind != null && kind.isLv230Only());
        CabinetClass target = hv ? CabinetClass.FULL_BLOCK_HV : CabinetClass.HALF_BLOCK_LV;
        tooltipAdder.accept(Component.translatable(
                        "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.compatible",
                        Component.translatable("block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID
                                + ".clamp.class." + target.name().toLowerCase(Locale.ROOT)))
                .withStyle(ChatFormatting.GRAY));
        if (lv230Only) {
            tooltipAdder.accept(Component.translatable(
                            "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.lv230_only")
                    .withStyle(ChatFormatting.DARK_AQUA));
        }
    }
}