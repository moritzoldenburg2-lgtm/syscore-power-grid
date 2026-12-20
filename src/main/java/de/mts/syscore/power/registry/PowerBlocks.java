package de.mts.syscore.power.registry;

import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Phase-2 block register: the eight switchboard cabinets {@code switchboard_pt1} ..
 * {@code switchboard_pt8} and their block entity type.
 *
 * <p>PT1..PT3 are half-block LV cabinets, PT4..PT8 full-block HV cabinets.
 *
 * <p>NeoForge-26.1.2 order rule: all blocks are registered first (static block),
 * the {@code SWITCHBOARD_BE} holder is created afterwards. Every {@code holder.get()}
 * call happens strictly inside the {@code () ->} supplier lambda, never at class load.
 */
public final class PowerBlocks {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(SysCorePowerConstants.MOD_ID);

    /** Switchboard cabinets keyed by tier level (1..8). */
    public static final Map<Integer, DeferredBlock<SwitchboardBlock>> SWITCHBOARDS = new LinkedHashMap<>();

    /** All switchboard blocks for loot tables / tags. */
    public static final Set<DeferredBlock<? extends Block>> ALL_SWITCHBOARDS = new LinkedHashSet<>();

    static {
        for (int lvl = 1; lvl <= 8; lvl++) {
            final int level = lvl;
            DeferredBlock<SwitchboardBlock> block = BLOCKS.registerBlock(
                    "switchboard_pt" + level,
                    props -> new SwitchboardBlock(tierForLevel(level), props),
                    PowerBlocks::switchboardProps);
            SWITCHBOARDS.put(level, block);
            ALL_SWITCHBOARDS.add(block);
        }
    }

    /**
     * Block entity type of the switchboard cabinets. Registered AFTER all blocks;
     * the block set is resolved lazily inside the supplier lambda (no holder.get()
     * at class load time).
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SwitchboardBlockEntity>>
            SWITCHBOARD_BE = PowerBlockEntities.BLOCK_ENTITIES.register("switchboard", () -> {
                Set<Block> blocks = new LinkedHashSet<>();
                for (DeferredBlock<? extends Block> holder : ALL_SWITCHBOARDS) {
                    blocks.add(holder.get());
                }
                return new BlockEntityType<SwitchboardBlockEntity>(SwitchboardBlockEntity.newSupplier(), blocks);
            });

    private static de.mts.syscore.api.tier.IPowerTier tierForLevel(int level) {
        return switch (level) {
            case 1 -> PowerTiers.PT1;
            case 2 -> PowerTiers.PT2;
            case 3 -> PowerTiers.PT3;
            case 4 -> PowerTiers.PT4;
            case 5 -> PowerTiers.PT5;
            case 6 -> PowerTiers.PT6;
            case 7 -> PowerTiers.PT7;
            case 8 -> PowerTiers.PT8;
            default -> throw new IllegalArgumentException("Unknown tier level: " + level);
        };
    }

    private static BlockBehaviour.Properties switchboardProps(BlockBehaviour.Properties props) {
        return props.strength(3.5f, 6.0f)
                .sound(SoundType.METAL)
                .noOcclusion()
                .requiresCorrectToolForDrops();
    }

    private PowerBlocks() {
    }
}