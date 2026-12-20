package de.mts.syscore.power.platform.menu;

import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.IContainerFactory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Server-authoritative container menu of the switchboard HMI.
 * <p>
 * The menu owns no slots; all HMI state is transported via container data
 * ints. The 17 logical fields follow the SwitchboardClientData record order;
 * longs and doubles are split into two ints (low/high) so they survive the
 * int-only {@code ContainerData} channel:
 * <pre>
 *  0 role
 *  1 breakerPosition
 *  2 lotoLocked (0/1)
 *  3 wattTripLimit low 32 bits   (long)
 *  4 wattTripLimit high 32 bits  (long)
 *  5 uflsPriority
 *  6 doorVariant
 *  7 doorOpen (0/1)
 *  8 visualState
 *  9 machineState
 * 10 lockoutReason
 * 11 volts raw bits low          (double)
 * 12 volts raw bits high         (double)
 * 13 amps raw bits low           (double)
 * 14 amps raw bits high          (double)
 * 15 watts raw bits low          (double)
 * 16 watts raw bits high         (double)
 * 17 maxWatts raw bits low       (double)
 * 18 maxWatts raw bits high      (double)
 * 19 frequencyHz raw bits low    (double)
 * 20 frequencyHz raw bits high   (double)
 * 21 loadPercent raw bits low    (double)
 * 22 loadPercent raw bits high   (double)
 * 23 n1Redundant (0/1)
 * </pre>
 */
public class SwitchboardMenu extends AbstractContainerMenu {

    /** Number of logical HMI fields (24 raw ints), matching the SwitchboardClientData record order. */
    public static final int FIELD_COUNT = 24;
    /** Number of raw ints in the container data channel (longs/doubles split into 2 ints). */
    public static final int DATA_COUNT = 24;

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.MENU, SysCorePowerConstants.MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<SwitchboardMenu>> MENU_TYPE =
            MENU_TYPES.register("switchboard", () -> new MenuType<>(SwitchboardFactory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    private final SimpleContainerData data;

    /** Position of the switchboard cabinet this menu belongs to (nullable on legacy paths). */
    private final net.minecraft.core.BlockPos pos;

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
        this(containerId, playerInventory, (net.minecraft.core.BlockPos) null);
    }

    /**
     * Full constructor carrying the cabinet position so the server can bind
     * action payloads to the correct {@code SwitchboardBlockEntity}.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory, net.minecraft.core.BlockPos pos) {
        super(MENU_TYPE.get(), containerId);
        this.data = new SimpleContainerData(DATA_COUNT);
        this.pos = pos;
        addDataSlots(this.data);
    }

    /** Position of the switchboard cabinet, or {@code null} if unknown. */
    public net.minecraft.core.BlockPos pos() {
        return pos;
    }

    /** NeoForge container factory (delegates to the null-buffer constructor path). */
    public enum SwitchboardFactory implements IContainerFactory<SwitchboardMenu> {
        INSTANCE;

        @Override
        public SwitchboardMenu create(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
            return new SwitchboardMenu(containerId, playerInventory, buf);
        }
    }

    @Override
    public boolean stillValid(net.minecraft.world.entity.player.Player player) {
        return true;
    }

    @Override
    public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
        return ItemStack.EMPTY;
    }

    /**
     * Builds the full logical snapshot (24 raw ints, longs/doubles split into
     * low/high halves) from the raw container data channel.
     */
    public int[] getSnapshot() {
        int[] out = new int[FIELD_COUNT];
        for (int i = 0; i < FIELD_COUNT; i++) {
            out[i] = data.get(i);
        }
        return out;
    }

    /**
     * Applies a logical snapshot (24 raw ints as produced by
     * {@link #getSnapshot()}) into the raw container data channel.
     */
    public void applySnapshot(int[] snapshot) {
        if (snapshot == null || snapshot.length < FIELD_COUNT) {
            return;
        }
        for (int i = 0; i < FIELD_COUNT; i++) {
            data.set(i, snapshot[i]);
        }
        broadcastChanges();
    }
}