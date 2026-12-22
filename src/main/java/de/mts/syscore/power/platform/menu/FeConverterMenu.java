package de.mts.syscore.power.platform.menu;

import de.mts.syscore.power.platform.converter.FeConverterControllerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.IContainerFactory;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Server-authoritative container menu for the bidirectional FE converter HMI. */
public class FeConverterMenu extends AbstractContainerMenu {

    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    public static final DeferredHolder<MenuType<?>, MenuType<FeConverterMenu>> MENU_TYPE =
            SwitchboardMenu.MENU_TYPES.register("fe_converter",
                    () -> new MenuType<>(Factory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    private final BlockPos pos;

    public FeConverterMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.isReadable() ? buf.readBlockPos() : null);
    }

    public FeConverterMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(MENU_TYPE.get(), containerId);
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    public enum Factory implements IContainerFactory<FeConverterMenu> {
        INSTANCE;

        @Override
        public FeConverterMenu create(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
            return new FeConverterMenu(containerId, playerInventory, buf);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (pos == null || player.level().isEmptyBlock(pos)) {
            return false;
        }
        if (!(player.level().getBlockState(pos).getBlock() instanceof FeConverterControllerBlock)) {
            return false;
        }
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                <= MAX_INTERACTION_DISTANCE_SQ;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    public static void bootstrap() {
        // triggers static registration on SwitchboardMenu.MENU_TYPES
    }
}
