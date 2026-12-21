package de.mts.syscore.power.platform.menu;

import de.mts.syscore.power.SysCorePowerConstants;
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
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Server-authoritative container menu of the switchboard HMI.
 * <p>
 * The menu owns no slots and no container data: all HMI state is transported via
 * the typed {@code SwitchboardSyncPayload} network channel (64-bit longs and
 * doubles travel natively, the lockout reason as its stable wire key). The menu
 * only carries the cabinet position so the server can bind action payloads to
 * the correct block entity and validate distance/existence in
 * {@link #stillValid(Player)}.
 */
public class SwitchboardMenu extends AbstractContainerMenu {

    /** Maximum interaction distance (blocks) enforced by {@link #stillValid(Player)}. */
    private static final double MAX_INTERACTION_DISTANCE_SQ = 64.0; // 8 blocks

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.MENU, SysCorePowerConstants.MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<SwitchboardMenu>> MENU_TYPE =
            MENU_TYPES.register("switchboard", () -> new MenuType<>(SwitchboardFactory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    /** Position of the switchboard cabinet this menu belongs to (nullable on legacy paths). */
    private final BlockPos pos;

    /**
     * Client-side factory constructor (container id + registry buffer from the
     * open-container packet). The buffer carries the cabinet position written by
     * {@code SwitchboardBlock.useItemOn(...)} via {@code buf.writeBlockPos(pos)}.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.isReadable() ? buf.readBlockPos() : null);
    }

    /**
     * Server-side / null-player constructor path. The switchboard is a pure
     * HMI menu without inventory, so the player inventory reference is only
     * kept for the vanilla contract.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, (BlockPos) null);
    }

    /**
     * Full constructor carrying the cabinet position so the server can bind
     * action payloads to the correct {@code de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity}.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(MENU_TYPE.get(), containerId);
        this.pos = pos;
    }

    /** Position of the switchboard cabinet, or {@code null} if unknown. */
    public BlockPos pos() {
        return pos;
    }

    /** NeoForge container factory (delegates to the buffer constructor path). */
    public enum SwitchboardFactory implements IContainerFactory<SwitchboardMenu> {
        INSTANCE;

        @Override
        public SwitchboardMenu create(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
            return new SwitchboardMenu(containerId, playerInventory, buf);
        }
    }

    /**
     * Vanilla validity check: the cabinet must still exist at {@link #pos()} and
     * the player must stay within 8 blocks of it. Menus without a known position
     * (legacy paths) are considered invalid so they close instead of leaking.
     */
    @Override
    public boolean stillValid(Player player) {
        if (pos == null || player.level().isEmptyBlock(pos)) {
            return false;
        }
        if (!(player.level().getBlockState(pos).getBlock()
                instanceof de.mts.syscore.power.platform.cabinet.SwitchboardBlock)) {
            return false;
        }
        double distSq = player.distanceToSqr(
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return distSq <= MAX_INTERACTION_DISTANCE_SQ;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}