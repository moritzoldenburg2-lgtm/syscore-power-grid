package de.mts.syscore.power.registry;

import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.core.content.FluidSpec;
import de.mts.syscore.power.core.content.PowerGridContent;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.LinkedHashMap;
import java.util.Map;

/** Fluid types, fluids, liquid blocks and buckets of Power &amp; Grid (transformer oil, SF6, acids, molten steel). */
public final class PowerFluids {

    public static final DeferredRegister<FluidType> FLUID_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, SysCorePowerConstants.MOD_ID);
    public static final DeferredRegister<Fluid> FLUIDS =
            DeferredRegister.create(Registries.FLUID, SysCorePowerConstants.MOD_ID);

    /** Registered entry of one fluid. */
    public record Entry(FluidSpec spec,
                        DeferredHolder<FluidType, FluidType> fluidType,
                        DeferredHolder<Fluid, FlowingFluid> source,
                        DeferredHolder<Fluid, FlowingFluid> flowing,
                        DeferredBlock<LiquidBlock> block,
                        DeferredItem<BucketItem> bucket) {
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        for (FluidSpec spec : PowerGridContent.FLUIDS) {
            ENTRIES.put(spec.id(), register(spec));
        }
    }

    private PowerFluids() {
    }

    public static Map<String, Entry> entries() {
        return ENTRIES;
    }

    private static Entry register(FluidSpec spec) {
        FluidType.Properties typeProps = FluidType.Properties.create()
                .descriptionId("fluid." + SysCorePowerConstants.MOD_ID + "." + spec.id())
                .temperature(spec.temperatureK())
                .density(spec.density())
                .viscosity(spec.viscosity())
                .lightLevel(spec.molten() ? 6 : 0)
                .sound(SoundActions.BUCKET_FILL, spec.molten() ? SoundEvents.BUCKET_FILL_LAVA : SoundEvents.BUCKET_FILL)
                .sound(SoundActions.BUCKET_EMPTY, spec.molten() ? SoundEvents.BUCKET_EMPTY_LAVA : SoundEvents.BUCKET_EMPTY);

        DeferredHolder<FluidType, FluidType> type = FLUID_TYPES.register(spec.id(), () -> new FluidType(typeProps));

        final BaseFlowingFluid.Properties[] holder = new BaseFlowingFluid.Properties[1];
        DeferredHolder<Fluid, FlowingFluid> source =
                FLUIDS.register(spec.id(), () -> new BaseFlowingFluid.Source(holder[0]));
        DeferredHolder<Fluid, FlowingFluid> flowing =
                FLUIDS.register(spec.flowingId(), () -> new BaseFlowingFluid.Flowing(holder[0]));

        DeferredBlock<LiquidBlock> block = PowerBlocks.BLOCKS.registerBlock(
                spec.blockId(),
                p -> new LiquidBlock(source.get(), p),
                p -> p.mapColor(spec.molten() ? MapColor.METAL : MapColor.QUARTZ)
                        .replaceable()
                        .noCollision()
                        .strength(100.0F)
                        .pushReaction(PushReaction.DESTROY)
                        .noLootTable()
                        .liquid()
                        .sound(SoundType.EMPTY));

        DeferredItem<BucketItem> bucket = PowerItems.ITEMS.registerItem(
                spec.bucketId(),
                p -> new BucketItem(source.get(), p.stacksTo(1).craftRemainder(Items.BUCKET)));

        BaseFlowingFluid.Properties props = new BaseFlowingFluid.Properties(type, source, flowing)
                .block(block)
                .bucket(bucket);
        if (spec.molten()) {
            props.tickRate(20).levelDecreasePerBlock(2).slopeFindDistance(2);
        }
        holder[0] = props;
        return new Entry(spec, type, source, flowing, block, bucket);
    }
}
