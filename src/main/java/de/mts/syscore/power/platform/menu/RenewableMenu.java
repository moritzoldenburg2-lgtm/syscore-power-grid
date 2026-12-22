package de.mts.syscore.power.platform.menu;

import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlock;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock;
import de.mts.syscore.power.platform.renewable.SolarPanelBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.IContainerFactory;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Server-authoritative container menu for solar panels and small/large wind turbines. */
public class RenewableMenu extends AbstractContainerMenu {

    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0;

    public static final DeferredHolder<MenuType<?>, MenuType<RenewableMenu>> MENU_TYPE =
            SwitchboardMenu.MENU_TYPES.register("renewable",
                    () -> new MenuType<>(Factory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    private final BlockPos pos;

    public RenewableMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.isReadable() ? buf.readBlockPos() : null);
    }

    public RenewableMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(MENU_TYPE.get(), containerId);
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    public enum Factory implements IContainerFactory<RenewableMenu> {
        INSTANCE;

        @Override
        public RenewableMenu create(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
            return new RenewableMenu(containerId, playerInventory, buf);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (pos == null || player.level().isEmptyBlock(pos)) {
            return false;
        }
        Block block = player.level().getBlockState(pos).getBlock();
        if (!(block instanceof SolarPanelBlock)
                && !(block instanceof SmallWindTurbineBlock)
                && !(block instanceof LargeWindTurbineControllerBlock)) {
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
