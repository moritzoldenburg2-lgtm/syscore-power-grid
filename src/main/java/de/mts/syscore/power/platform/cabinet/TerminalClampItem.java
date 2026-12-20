package de.mts.syscore.power.platform.cabinet;

import de.mts.syscore.power.core.cabinet.CabinetClass;
import de.mts.syscore.power.core.cabinet.ITerminalModule;
import de.mts.syscore.power.core.cabinet.TerminalModuleKind;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Terminal clamp module item: implements the pure-Java {@link ITerminalModule} marker
 * contract and binds its {@link TerminalModuleKind}.
 *
 * <p>Tooltip: shows the compatible cabinet class (LV half-block / HV full-block) and,
 * for the restricted IT/UPS and exotic 48 V clamps, the allowed voltage classes.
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
    public void appendHoverText(ItemStack stack, @Nullable net.minecraft.world.level.Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        CabinetClass target = kind.cabinetClass();
        tooltip.add(Component.translatable(
                        "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.compatible",
                        Component.translatable("block." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID
                                + ".clamp.class." + target.name().toLowerCase(java.util.Locale.ROOT)))
                .withStyle(ChatFormatting.GRAY));
        if (kind.isLv230Only()) {
            tooltip.add(Component.translatable(
                            "item." + de.mts.syscore.power.SysCorePowerConstants.MOD_ID + ".clamp.lv230_only")
                    .withStyle(ChatFormatting.DARK_AQUA));
        }
    }
}