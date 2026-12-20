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

    /** Number of logical HMI fields (17), matching the SwitchboardClientData record order. */
    public static final int FIELD_COUNT = 17;
    /** Number of raw ints in the container data channel (longs/doubles split into 2 ints). */
    public static final int DATA_COUNT = 24;

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.MENU, SysCorePowerConstants.MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<SwitchboardMenu>> MENU_TYPE =
            MENU_TYPES.register("switchboard", () -> new MenuType<>(SwitchboardFactory.INSTANCE, FeatureFlags.DEFAULT_FLAGS));

    private final SimpleContainerData data;

    /**
     * Client-side factory constructor (container id + registry buffer from the
     * open-container packet). The buffer is currently unused; the HMI state is
     * pushed via {@code SwitchboardSyncPayload}.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory);
    }

    /**
     * Server-side / null-player constructor path. The switchboard is a pure
     * HMI menu without inventory, so the player inventory reference is only
     * kept for the vanilla contract.
     */
    public SwitchboardMenu(int containerId, Inventory playerInventory) {
        super(MENU_TYPE.get(), containerId);
        this.data = new SimpleContainerData(DATA_COUNT);
        addDataSlots(this.data);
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
     * Builds the logical snapshot (17 fields, longs/doubles reassembled) from
     * the raw container data channel.
     */
    public int[] getSnapshot() {
        int[] out = new int[FIELD_COUNT];
        out[0] = data.get(0); // role
        out[1] = data.get(1); // breakerPosition
        out[2] = data.get(2); // lotoLocked
        long wattTripLimit = ((long) data.get(3) << 32) | (data.get(4) & 0xFFFFFFFFL);
        out[3] = (int) (wattTripLimit >> 32);
        out[4] = (int) wattTripLimit;
        out[5] = data.get(5); // uflsPriority
        out[6] = data.get(6); // doorVariant
        out[7] = data.get(7); // doorOpen
        out[8] = data.get(8); // visualState
        out[9] = data.get(9); // machineState
        out[10] = data.get(10); // lockoutReason
        out[11] = (int) (Double.doubleToLongBits(intToDouble(data.get(11), data.get(12))) >> 32); // volts
        out[12] = (int) Double.doubleToLongBits(intToDouble(data.get(11), data.get(12)));
        out[13] = (int) (Double.doubleToLongBits(intToDouble(data.get(13), data.get(14))) >> 32); // amps
        out[14] = (int) Double.doubleToLongBits(intToDouble(data.get(13), data.get(14)));
        out[15] = (int) (Double.doubleToLongBits(intToDouble(data.get(15), data.get(16))) >> 32); // watts
        out[16] = (int) Double.doubleToLongBits(intToDouble(data.get(15), data.get(16)));
        return out;
    }

    /**
     * Applies a logical snapshot (17 fields as produced by
     * {@link #getSnapshot()}) into the raw container data channel.
     */
    public void applySnapshot(int[] snapshot) {
        if (snapshot == null || snapshot.length < FIELD_COUNT) {
            return;
        }
        data.set(0, snapshot[0]);
        data.set(1, snapshot[1]);
        data.set(2, snapshot[2]);
        long wattTripLimit = ((long) snapshot[3] << 32) | (snapshot[4] & 0xFFFFFFFFL);
        data.set(3, (int) (wattTripLimit >> 32));
        data.set(4, (int) wattTripLimit);
        data.set(5, snapshot[5]);
        data.set(6, snapshot[6]);
        data.set(7, snapshot[7]);
        data.set(8, snapshot[8]);
        data.set(9, snapshot[9]);
        data.set(10, snapshot[10]);
        long volts = Double.doubleToLongBits(intToDouble(snapshot[11], snapshot[12]));
        data.set(11, (int) (volts >> 32));
        data.set(12, (int) volts);
        long amps = Double.doubleToLongBits(intToDouble(snapshot[13], snapshot[14]));
        data.set(13, (int) (amps >> 32));
        data.set(14, (int) amps);
        long watts = Double.doubleToLongBits(intToDouble(snapshot[15], snapshot[16]));
        data.set(15, (int) (watts >> 32));
        data.set(16, (int) watts);
        broadcastChanges();
    }

    private static double intToDouble(int low, int high) {
        return Double.longBitsToDouble(((long) low << 32) | (high & 0xFFFFFFFFL));
    }
}