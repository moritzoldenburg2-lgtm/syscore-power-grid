package de.mts.syscore.power.platform.menu;

import de.mts.syscore.power.platform.storage.EnergyStorageBlock;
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

/** Server-authoritative container menu for UPS, battery cabinets, BESS, and SMES HMIs. */
public class EnergyStorageMenu extends AbstractContainerMenu {

    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    public static final DeferredHolder<MenuType<?>, MenuType<EnergyStorageMenu>> MENU_TYPE =
            SwitchboardMenu.MENU_TYPES.register("energy_storage",
                    () -> new MenuType<>(Factory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    private final BlockPos pos;

    public EnergyStorageMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.isReadable() ? buf.readBlockPos() : null);
    }

    public EnergyStorageMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(MENU_TYPE.get(), containerId);
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    public enum Factory implements IContainerFactory<EnergyStorageMenu> {
        INSTANCE;

        @Override
        public EnergyStorageMenu create(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
            return new EnergyStorageMenu(containerId, playerInventory, buf);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (pos == null || player.level().isEmptyBlock(pos)) {
            return false;
        }
        if (!(player.level().getBlockState(pos).getBlock() instanceof EnergyStorageBlock)) {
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
