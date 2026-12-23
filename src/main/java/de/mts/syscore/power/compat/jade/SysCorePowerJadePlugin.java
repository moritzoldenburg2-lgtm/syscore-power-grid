package de.mts.syscore.power.compat.jade;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.SysCorePowerConstants;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlock;
import de.mts.syscore.power.platform.cabinet.EStopPillarBlockEntity;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardBlockEntity;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlock;
import de.mts.syscore.power.platform.converter.ConverterHeatsinkBlock;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlock;
import de.mts.syscore.power.platform.converter.FeConverterControllerBlockEntity;
import de.mts.syscore.power.platform.converter.FeConverterPortBlock;
import de.mts.syscore.power.platform.converter.FeConverterPortBlockEntity;
import de.mts.syscore.power.platform.generation.GeneratorBlock;
import de.mts.syscore.power.platform.generation.GeneratorBlockEntity;
import de.mts.syscore.power.platform.multiblock.MultiblockPartBlock;
import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlock;
import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity;
import de.mts.syscore.power.platform.renewable.SolarPanelBlock;
import de.mts.syscore.power.platform.renewable.SolarPanelBlockEntity;
import de.mts.syscore.power.platform.renewable.WindTurbinePart;
import de.mts.syscore.power.platform.storage.EnergyStorageBlock;
import de.mts.syscore.power.platform.storage.EnergyStorageBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlock;
import de.mts.syscore.power.platform.transformer.TransformerBushingBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerConservatorBlock;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlock;
import de.mts.syscore.power.platform.transformer.TransformerControllerBlockEntity;
import de.mts.syscore.power.platform.transformer.TransformerRadiatorBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

import java.util.Locale;

/**
 * Optional Jade integration for SysCore: Power &amp; Grid.
 * Loaded reflectively only by Jade itself via {@link WailaPlugin}; core and server classes
 * never reference Jade, so dedicated servers without Jade boot cleanly.
 */
@WailaPlugin
public final class SysCorePowerJadePlugin implements IWailaPlugin {

    private static final Identifier UID_TELEMETRY = id("power_telemetry");
    private static final Identifier UID_SAFETY = id("power_safety");
    private static final Identifier UID_SERVER = id("server_data");
    private static final Identifier UID_CLIENT = id("client_tooltip");

    private static final String KEY_KIND = "spKind";
    private static final String KEY_TIER = "spTier";
    private static final String KEY_VOLTAGE = "spVolt";
    private static final String KEY_FORMED = "spFormed";
    private static final String KEY_HAS_FORMED = "spHasForm";
    private static final String KEY_WATTS = "spWatts";
    private static final String KEY_LIMIT = "spLimit";
    private static final String KEY_HZ = "spHz";
    private static final String KEY_LIVE_VOLTS = "spLiveV";
    private static final String KEY_HV_LIVE = "spHvLive";
    private static final String KEY_LOTO = "spLoto";
    private static final String KEY_LOCKOUT = "spLock";
    private static final String KEY_TEMP = "spTemp";
    private static final String KEY_FLUID_CUR = "spFld";
    private static final String KEY_FLUID_CAP = "spFldCap";
    private static final String KEY_FLUID_KEY = "spFldKey";
    private static final String KEY_N1 = "spN1";
    private static final String KEY_HAS_N1 = "spHasN1";
    private static final String KEY_ROLE = "spRole";
    private static final String KEY_BREAKER = "spBrk";
    private static final String KEY_UFLS = "spUfls";
    private static final String KEY_CLAMPS = "spClmp";
    private static final String KEY_CLAMPS_MAX = "spClmpM";
    private static final String KEY_SOC_PCT = "spSoc";
    private static final String KEY_STORED_WH = "spWh";
    private static final String KEY_CAP_WH = "spCapWh";
    private static final String KEY_MODE = "spMode";
    private static final String KEY_BOUND = "spBound";
    private static final String KEY_TRIGGERED = "spTrig";
    private static final String KEY_COUPLED = "spCoup";
    private static final String KEY_FE = "spFe";
    private static final String KEY_FE_CAP = "spFeCap";
    private static final String KEY_RPM = "spRpm";

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, path);
    }

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, BlockEntity.class);
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, SmallWindTurbineBlock.class);
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, MultiblockPartBlock.class);
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, TransformerRadiatorBlock.class);
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, TransformerConservatorBlock.class);
        registration.registerBlockDataProvider(PowerServerProvider.INSTANCE, ConverterHeatsinkBlock.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.addConfig(UID_TELEMETRY, true);
        registration.addConfig(UID_SAFETY, true);

        // Redirect non-BE compound parts (small wind mast/rotor, switchboard door, FE converter port)
        // to their owning BlockEntity so Jade automatically fetches live server telemetry.
        registration.addRayTraceCallback((hitResult, accessor, originalAccessor) -> {
            if (!(accessor instanceof BlockAccessor ba)) {
                return accessor;
            }
            Level level = ba.getLevel();
            BlockState bs = ba.getBlockState();
            BlockPos pos = ba.getPosition();
            if (bs.getBlock() instanceof SmallWindTurbineBlock
                    && bs.getValue(SmallWindTurbineBlock.PART) != WindTurbinePart.BASE) {
                BlockPos basePos = SmallWindTurbineBlock.basePosOf(pos, bs);
                BlockEntity baseBe = level.getBlockEntity(basePos);
                if (baseBe instanceof SmallWindTurbineBlockEntity) {
                    return registration.blockAccessor()
                            .from(ba)
                            .blockState(level.getBlockState(basePos))
                            .blockEntity(baseBe)
                            .build();
                }
            } else if (bs.getBlock() instanceof SwitchboardDoorBlock) {
                BlockPos hostPos = pos.relative(bs.getValue(SwitchboardDoorBlock.FACING).getOpposite());
                BlockEntity hostBe = level.getBlockEntity(hostPos);
                if (hostBe instanceof SwitchboardBlockEntity) {
                    return registration.blockAccessor()
                            .from(ba)
                            .blockState(level.getBlockState(hostPos))
                            .blockEntity(hostBe)
                            .build();
                }
            } else if (ba.getBlockEntity() instanceof FeConverterPortBlockEntity port
                    && port.boundControllerPos() != null) {
                BlockPos ctrlPos = port.boundControllerPos();
                BlockEntity ctrlBe = level.getBlockEntity(ctrlPos);
                if (ctrlBe instanceof FeConverterControllerBlockEntity) {
                    return registration.blockAccessor()
                            .from(ba)
                            .blockState(level.getBlockState(ctrlPos))
                            .blockEntity(ctrlBe)
                            .build();
                }
            } else if (isStructurePartBlock(bs.getBlock())) {
                BlockPos ownerPos = findOwningFormedController(level, pos);
                if (ownerPos != null) {
                    BlockEntity ownerBe = level.getBlockEntity(ownerPos);
                    if (ownerBe != null) {
                        return registration.blockAccessor()
                                .from(ba)
                                .blockState(level.getBlockState(ownerPos))
                                .blockEntity(ownerBe)
                                .build();
                    }
                }
            }
            return accessor;
        });

        for (Class<? extends Block> cls : new Class[]{
                SwitchboardBlock.class,
                SwitchboardDoorBlock.class,
                TransformerControllerBlock.class,
                FeConverterControllerBlock.class,
                FeConverterPortBlock.class,
                GeneratorBlock.class,
                EnergyStorageBlock.class,
                SolarPanelBlock.class,
                SmallWindTurbineBlock.class,
                LargeWindTurbineControllerBlock.class,
                TransformerBushingBlock.class,
                EStopPillarBlock.class,
                MultiblockPartBlock.class,
                TransformerRadiatorBlock.class,
                TransformerConservatorBlock.class,
                ConverterHeatsinkBlock.class
        }) {
            registration.registerBlockComponent(PowerClientProvider.INSTANCE, cls);
        }
    }

    enum PowerServerProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return UID_SERVER;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            BlockEntity be = accessor.getBlockEntity();
            if (be == null) {
                Level level = accessor.getLevel();
                BlockState bs = accessor.getBlockState();
                BlockPos pos = accessor.getPosition();
                if (bs.getBlock() instanceof SmallWindTurbineBlock
                        && bs.getValue(SmallWindTurbineBlock.PART) != WindTurbinePart.BASE) {
                    be = level.getBlockEntity(SmallWindTurbineBlock.basePosOf(pos, bs));
                } else if (bs.getBlock() instanceof SwitchboardDoorBlock) {
                    be = level.getBlockEntity(pos.relative(bs.getValue(SwitchboardDoorBlock.FACING).getOpposite()));
                } else if (isStructurePartBlock(bs.getBlock())) {
                    BlockPos owner = findOwningFormedController(level, pos);
                    if (owner != null) {
                        be = level.getBlockEntity(owner);
                    }
                }
            }
            if (be == null) {
                return;
            }
            if (be instanceof FeConverterPortBlockEntity port && port.boundControllerPos() != null) {
                BlockEntity ctrl = accessor.getLevel().getBlockEntity(port.boundControllerPos());
                if (ctrl != null) {
                    be = ctrl;
                }
            }

            if (be instanceof SwitchboardBlockEntity sw) {
                var bay = sw.bay();
                var tel = sw.telemetry();
                data.putString(KEY_KIND, "switchboard");
                data.putString(KEY_TIER, bay.tier().code());
                data.putString(KEY_VOLTAGE, voltageLabel(sw.voltageTier()));
                data.putDouble(KEY_WATTS, tel.watts());
                data.putDouble(KEY_LIMIT, bay.wattTripLimit());
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, tel.volts() >= 20_000.0 && bay.isConducting());
                data.putBoolean(KEY_LOTO, bay.isLotoLocked());
                putLockout(data, bay.lockoutReason());
                data.putBoolean(KEY_HAS_N1, true);
                data.putBoolean(KEY_N1, tel.n1Redundant());
                data.putString(KEY_ROLE, bay.role().name());
                data.putString(KEY_BREAKER, bay.breakerPosition().name());
                data.putString(KEY_UFLS, bay.uflsPriority().name());
                data.putInt(KEY_CLAMPS, bay.installedModuleKeys().size());
                data.putInt(KEY_CLAMPS_MAX, de.mts.syscore.power.core.cabinet.CabinetBayState.SLOT_LIMIT);
                return;
            }

            if (be instanceof TransformerControllerBlockEntity tr) {
                var st = tr.state();
                var tel = tr.telemetry();
                data.putString(KEY_KIND, "transformer");
                data.putString(KEY_TIER, st.tier().code());
                data.putString(KEY_VOLTAGE, voltagePairLabel(st.primaryVoltage(), st.secondaryVoltage(), st.tier().defaultVoltage()));
                data.putBoolean(KEY_HAS_FORMED, true);
                data.putBoolean(KEY_FORMED, st.isFormed());
                data.putDouble(KEY_WATTS, st.lastOutputWatts());
                data.putDouble(KEY_LIMIT, st.tier().nominalWatts());
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, tr.isEnergized());
                data.putBoolean(KEY_LOTO, st.isLotoLocked());
                putLockout(data, st.lockoutReason());
                data.putDouble(KEY_TEMP, st.coreTempC());
                if (st.spec().cooling().requiresFluid()) {
                    data.putInt(KEY_FLUID_CUR, st.fluidAmountMb());
                    data.putInt(KEY_FLUID_CAP, st.spec().fluidCapacityMb());
                    data.putString(KEY_FLUID_KEY, st.spec().cooling().name().toLowerCase(Locale.ROOT));
                }
                return;
            }

            if (be instanceof FeConverterControllerBlockEntity cv) {
                var st = cv.state();
                var tel = cv.telemetry();
                data.putString(KEY_KIND, "converter");
                data.putString(KEY_TIER, st.tier().code());
                data.putString(KEY_VOLTAGE, voltageLabel(st.gridVoltage() != null ? st.gridVoltage() : st.tier().defaultVoltage()));
                data.putBoolean(KEY_HAS_FORMED, true);
                data.putBoolean(KEY_FORMED, st.isFormed());
                data.putDouble(KEY_WATTS, st.lastWatts());
                data.putDouble(KEY_LIMIT, st.maxWattsLimit());
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, cv.isEnergized());
                data.putBoolean(KEY_LOTO, st.isLotoLocked());
                putLockout(data, st.lockoutReason());
                data.putDouble(KEY_TEMP, st.tempC());
                data.putString(KEY_MODE, st.direction().name());
                data.putLong(KEY_FE, st.feBuffer());
                data.putLong(KEY_FE_CAP, st.feCapacity());
                return;
            }

            if (be instanceof GeneratorBlockEntity gen) {
                var st = gen.state();
                var tel = gen.telemetry();
                data.putString(KEY_KIND, "generator");
                data.putString(KEY_TIER, st.tier().code());
                data.putString(KEY_VOLTAGE, voltageLabel(st.gridVoltage()));
                if (st.spec().family().isMultiblock()) {
                    data.putBoolean(KEY_HAS_FORMED, true);
                    data.putBoolean(KEY_FORMED, st.isFormed());
                }
                double genWatts = st.spec().family().producesActivePower()
                        ? st.lastOutputWatts()
                        : (st.isCoupled() ? st.condenserDemandedWatts() : 0.0);
                double genLimit = st.spec().family().producesActivePower()
                        ? st.spec().ratedWatts()
                        : st.spec().condenserParasiticWatts();
                data.putDouble(KEY_WATTS, genWatts);
                data.putDouble(KEY_LIMIT, genLimit);
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, tel.volts() >= 20_000.0 && st.isCoupled());
                data.putBoolean(KEY_LOTO, st.isLotoLocked());
                putLockout(data, st.lockoutReason());
                data.putString(KEY_MODE, st.governorMode().name());
                if (st.spec().requiresFuel()) {
                    data.putInt(KEY_FLUID_CUR, st.fuelAmountMb());
                    data.putInt(KEY_FLUID_CAP, st.spec().fuelCapacityMb());
                    data.putString(KEY_FLUID_KEY, "fuel");
                }
                return;
            }

            if (be instanceof EnergyStorageBlockEntity stBe) {
                var st = stBe.state();
                var tel = stBe.telemetry();
                data.putString(KEY_KIND, "storage");
                data.putString(KEY_TIER, st.tier().code());
                data.putString(KEY_VOLTAGE, voltageLabel(st.gridVoltage()));
                if (st.spec().family().isMultiblock()) {
                    data.putBoolean(KEY_HAS_FORMED, true);
                    data.putBoolean(KEY_FORMED, st.isFormed());
                }
                double pwr = st.lastDischargeWatts() > 0.0 ? st.lastDischargeWatts() : -st.lastChargeWatts();
                data.putDouble(KEY_WATTS, pwr);
                data.putDouble(KEY_LIMIT, st.spec().maxDischargeWatts());
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, st.isEnergized());
                data.putBoolean(KEY_LOTO, st.isLotoLocked());
                putLockout(data, st.lockoutReason());
                data.putDouble(KEY_TEMP, st.tempC());
                data.putString(KEY_MODE, st.mode().name());
                data.putInt(KEY_SOC_PCT, (int) Math.round(st.socFraction() * 100.0));
                double storedWh = (double) st.storedWt()
                        / de.mts.syscore.power.core.storage.StorageSpec.WATT_TICKS_PER_WH;
                data.putDouble(KEY_STORED_WH, storedWh);
                data.putDouble(KEY_CAP_WH, st.spec().capacityWh());
                if (st.spec().medium().isRequired()) {
                    data.putInt(KEY_FLUID_CUR, st.mediumAmountMb());
                    data.putInt(KEY_FLUID_CAP, st.spec().mediumCapacityMb());
                    data.putString(KEY_FLUID_KEY, st.spec().medium().name().toLowerCase(Locale.ROOT));
                }
                return;
            }

            if (be instanceof SolarPanelBlockEntity sp) {
                var st = sp.state();
                var tel = sp.telemetry();
                data.putString(KEY_KIND, "solar");
                data.putString(KEY_TIER, "T" + st.spec().solarTier());
                data.putString(KEY_VOLTAGE, voltageLabel(st.voltageTier()));
                data.putDouble(KEY_WATTS, st.lastSuppliedWatts());
                data.putDouble(KEY_LIMIT, st.spec().peakWatts());
                data.putDouble(KEY_HZ, tel.frequencyHz());
                data.putDouble(KEY_LIVE_VOLTS, tel.volts());
                data.putBoolean(KEY_HV_LIVE, tel.volts() >= 20_000.0 && st.lastSuppliedWatts() > 0.0);
                data.putBoolean(KEY_LOTO, st.isLotoLocked());
                putLockout(data, st.lockoutReason());
                return;
            }

            if (be instanceof SmallWindTurbineBlockEntity sw) {
                fillWindData(data, "small_wind", sw.state(), sw.telemetry().frequencyHz(), sw.telemetry().volts());
                return;
            }

            if (be instanceof LargeWindTurbineControllerBlockEntity lw) {
                data.putBoolean(KEY_HAS_FORMED, true);
                data.putBoolean(KEY_FORMED, lw.state().isFormed());
                fillWindData(data, "large_wind", lw.state(), lw.telemetry().frequencyHz(), lw.telemetry().volts());
                return;
            }

            if (be instanceof TransformerBushingBlockEntity b) {
                VoltageTier vt = b.voltageTier();
                data.putString(KEY_KIND, "bushing");
                data.putString(KEY_VOLTAGE, voltageLabel(vt));
                data.putBoolean(KEY_BOUND, b.boundControllerPos() != null);
                data.putDouble(KEY_LIVE_VOLTS, b.liveVolts());
                data.putBoolean(KEY_HV_LIVE, b.liveVolts() >= 20_000.0);
                data.putBoolean(KEY_LOTO, b.isBoundControllerLotoLocked());
                return;
            }

            if (be instanceof EStopPillarBlockEntity ep) {
                data.putString(KEY_KIND, "estop");
                data.putBoolean(KEY_TRIGGERED, ep.isPressed());
                data.putInt(KEY_COUPLED, ep.coupledSwitches().size());
            }
        }

        private static void fillWindData(CompoundTag data, String kind,
                                         de.mts.syscore.power.core.renewable.WindTurbineState st,
                                         double hz, double volts) {
            data.putString(KEY_KIND, kind);
            data.putString(KEY_TIER, st.powerTier().code());
            data.putString(KEY_VOLTAGE, voltageLabel(st.voltageTier()));
            data.putDouble(KEY_WATTS, st.lastSuppliedWatts());
            data.putDouble(KEY_LIMIT, st.spec().nominalWatts());
            data.putDouble(KEY_HZ, hz);
            data.putDouble(KEY_LIVE_VOLTS, volts);
            data.putBoolean(KEY_HV_LIVE, volts >= 20_000.0 && st.lastSuppliedWatts() > 0.0);
            data.putBoolean(KEY_LOTO, st.isLotoLocked());
            putLockout(data, st.lockoutReason());
            data.putDouble(KEY_RPM, st.rotorRpm());
        }

        private static void putLockout(CompoundTag data, LockoutReason reason) {
            if (reason != null && reason != LockoutReason.NONE) {
                data.putString(KEY_LOCKOUT, reason.key().toString());
            }
        }
    }

    enum PowerClientProvider implements IComponentProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return UID_CLIENT;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            CompoundTag data = accessor.getServerData();
            if (data == null || !data.contains(KEY_KIND)) {
                if (isStructurePartBlock(accessor.getBlockState().getBlock())) {
                    tooltip.add(Component.translatable("jade.syscore_power.status.incomplete")
                            .withStyle(ChatFormatting.GOLD));
                }
                return;
            }

            String kind = data.getStringOr(KEY_KIND, "");
            boolean showTelemetry = config.get(UID_TELEMETRY);
            boolean showSafety = config.get(UID_SAFETY);

            // Header badge: [PTx | Voltage] + optional [FORMED]/[INCOMPLETE]
            if ("bushing".equals(kind)) {
                String volt = data.getStringOr(KEY_VOLTAGE, "?");
                boolean bound = data.getBooleanOr(KEY_BOUND, false);
                tooltip.add(Component.translatable("jade.syscore_power.bushing.badge",
                        volt,
                        Component.translatable(bound
                                ? "jade.syscore_power.bushing.bound"
                                : "jade.syscore_power.bushing.unbound"))
                        .withStyle(bound ? ChatFormatting.AQUA : ChatFormatting.GRAY));
                if (showTelemetry && data.getDoubleOr(KEY_LIVE_VOLTS, 0.0) > 0.0) {
                    tooltip.add(Component.translatable("jade.syscore_power.bushing.volts",
                            fmtVolts(data.getDoubleOr(KEY_LIVE_VOLTS, 0.0)))
                            .withStyle(ChatFormatting.YELLOW));
                }
            } else if ("estop".equals(kind)) {
                boolean triggered = data.getBooleanOr(KEY_TRIGGERED, false);
                tooltip.add(Component.translatable(triggered
                        ? "jade.syscore_power.estop.triggered"
                        : "jade.syscore_power.estop.armed")
                        .withStyle(triggered ? ChatFormatting.RED : ChatFormatting.GREEN));
                tooltip.add(Component.translatable("jade.syscore_power.estop.coupled",
                        data.getIntOr(KEY_COUPLED, 0)).withStyle(ChatFormatting.GRAY));
            } else {
                String tier = data.getStringOr(KEY_TIER, "");
                String volt = data.getStringOr(KEY_VOLTAGE, "");
                tooltip.add(Component.translatable("jade.syscore_power.badge", tier, volt)
                        .withStyle(ChatFormatting.GOLD));
                if (data.getBooleanOr(KEY_HAS_FORMED, false)) {
                    boolean formed = data.getBooleanOr(KEY_FORMED, false);
                    tooltip.add(Component.translatable(formed
                            ? "jade.syscore_power.status.formed"
                            : "jade.syscore_power.status.incomplete")
                            .withStyle(formed ? ChatFormatting.GREEN : ChatFormatting.GOLD));
                }
            }

            if (showTelemetry && data.contains(KEY_WATTS)) {
                tooltip.add(Component.translatable("jade.syscore_power.power_line",
                        fmtWatts(data.getDoubleOr(KEY_WATTS, 0.0)),
                        fmtWatts(data.getDoubleOr(KEY_LIMIT, 0.0)),
                        fmt1(data.getDoubleOr(KEY_HZ, 0.0)))
                        .withStyle(ChatFormatting.GRAY));
            }

            if (showTelemetry && "switchboard".equals(kind)) {
                String n1Key = data.getBooleanOr(KEY_N1, false)
                        ? "jade.syscore_power.n1_ok"
                        : "jade.syscore_power.n1_radial";
                tooltip.add(Component.translatable("jade.syscore_power.switchboard.details",
                        data.getStringOr(KEY_BREAKER, "OPEN"),
                        Component.translatable(n1Key),
                        data.getIntOr(KEY_CLAMPS, 0),
                        data.getIntOr(KEY_CLAMPS_MAX, 0))
                        .withStyle(ChatFormatting.GRAY));
                String ufls = data.getStringOr(KEY_UFLS, "NONE");
                if (!"NONE".equals(ufls)) {
                    tooltip.add(Component.translatable("jade.syscore_power.switchboard.ufls", ufls)
                            .withStyle(ChatFormatting.GRAY));
                }
            }

            if (showTelemetry && "storage".equals(kind)) {
                tooltip.add(Component.translatable("jade.syscore_power.storage.soc",
                        data.getIntOr(KEY_SOC_PCT, 0),
                        fmtWh(data.getDoubleOr(KEY_STORED_WH, 0.0)),
                        fmtWh(data.getDoubleOr(KEY_CAP_WH, 0.0)))
                        .withStyle(ChatFormatting.AQUA));
            }

            if (showTelemetry && "converter".equals(kind)) {
                tooltip.add(Component.translatable("jade.syscore_power.converter.fe",
                        data.getStringOr(KEY_MODE, "STANDBY"),
                        data.getLongOr(KEY_FE, 0L),
                        data.getLongOr(KEY_FE_CAP, 0L))
                        .withStyle(ChatFormatting.AQUA));
            }

            if (showTelemetry && data.contains(KEY_RPM)) {
                tooltip.add(Component.translatable("jade.syscore_power.wind.rpm",
                        fmt1(data.getDoubleOr(KEY_RPM, 0.0)))
                        .withStyle(ChatFormatting.GRAY));
            }

            if (showTelemetry && data.contains(KEY_FLUID_CUR)) {
                tooltip.add(Component.translatable("jade.syscore_power.fluid",
                        data.getIntOr(KEY_FLUID_CUR, 0),
                        data.getIntOr(KEY_FLUID_CAP, 0))
                        .withStyle(ChatFormatting.BLUE));
            }

            if (showTelemetry && data.contains(KEY_TEMP)) {
                double temp = data.getDoubleOr(KEY_TEMP, 25.0);
                tooltip.add(Component.translatable("jade.syscore_power.temp", fmt1(temp))
                        .withStyle(temp >= 95.0 ? ChatFormatting.RED : (temp >= 65.0 ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
            }

            if (showSafety) {
                if (data.getBooleanOr(KEY_HV_LIVE, false)) {
                    tooltip.add(Component.translatable("jade.syscore_power.safety.hv_live")
                            .withStyle(ChatFormatting.RED));
                }
                if (data.getBooleanOr(KEY_LOTO, false)) {
                    tooltip.add(Component.translatable("jade.syscore_power.safety.loto")
                            .withStyle(ChatFormatting.GOLD));
                }
                String lock = data.getStringOr(KEY_LOCKOUT, "");
                if (!lock.isEmpty()) {
                    Identifier parsed = Identifier.tryParse(lock);
                    String lockKey = parsed != null
                            ? "lockout." + parsed.getNamespace() + "." + parsed.getPath()
                            : lock;
                    tooltip.add(Component.translatable("jade.syscore_power.safety.lockout",
                            Component.translatable(lockKey)).withStyle(ChatFormatting.RED));
                }
            }
        }
    }

    static String voltageLabel(VoltageTier tier) {
        if (tier == null) {
            return "?";
        }
        int v = tier.nominalVolts();
        if (v >= 1_000) {
            return (v / 1_000) + " kV";
        }
        return v + " V";
    }

    private static String voltagePairLabel(VoltageTier primary, VoltageTier secondary, VoltageTier fallback) {
        if (primary != null && secondary != null) {
            return voltageLabel(primary) + "/" + voltageLabel(secondary);
        }
        return voltageLabel(fallback);
    }

    private static String fmt1(double val) {
        return String.format(Locale.ROOT, "%.1f", val);
    }

    private static String fmtVolts(double v) {
        if (Math.abs(v) >= 1_000.0) {
            return String.format(Locale.ROOT, "%.1f kV", v / 1_000.0);
        }
        return String.format(Locale.ROOT, "%.0f V", v);
    }

    static String fmtWatts(double watts) {
        double abs = Math.abs(watts);
        if (abs >= 1_000_000.0) {
            return String.format(Locale.ROOT, "%.2f MW", watts / 1_000_000.0);
        }
        if (abs >= 1_000.0) {
            return String.format(Locale.ROOT, "%.1f kW", watts / 1_000.0);
        }
        return String.format(Locale.ROOT, "%.0f W", watts);
    }

    static boolean isStructurePartBlock(Block block) {
        return block instanceof MultiblockPartBlock
                || block instanceof TransformerRadiatorBlock
                || block instanceof TransformerConservatorBlock
                || block instanceof ConverterHeatsinkBlock;
    }

    private static BlockPos findOwningFormedController(Level level, BlockPos partPos) {
        var targetNode = new de.mts.syscore.api.NodePos(partPos.getX(), partPos.getY(), partPos.getZ());
        for (int dy = -4; dy <= 1; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos candidate = partPos.offset(dx, dy, dz);
                    BlockEntity be = level.getBlockEntity(candidate);
                    if (be == null) {
                        continue;
                    }
                    de.mts.syscore.api.multiblock.IMultiblockBlueprint bp = null;
                    boolean formed = false;
                    net.minecraft.core.Direction facing = net.minecraft.core.Direction.NORTH;
                    BlockState bs = level.getBlockState(candidate);
                    if (be instanceof TransformerControllerBlockEntity tr && tr.state().isFormed()) {
                        bp = tr.blueprint();
                        formed = true;
                        if (bs.hasProperty(TransformerControllerBlock.FACING)) {
                            facing = bs.getValue(TransformerControllerBlock.FACING);
                        }
                    } else if (be instanceof FeConverterControllerBlockEntity cv && cv.state().isFormed()) {
                        bp = cv.blueprint();
                        formed = true;
                        if (bs.hasProperty(FeConverterControllerBlock.FACING)) {
                            facing = bs.getValue(FeConverterControllerBlock.FACING);
                        }
                    } else if (be instanceof GeneratorBlockEntity gen
                            && gen.state().spec().family().isMultiblock() && gen.state().isFormed()) {
                        bp = de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints
                                .syncTurbine(gen.state().tier().tierLevel());
                        formed = true;
                        if (bs.hasProperty(GeneratorBlock.FACING)) {
                            facing = bs.getValue(GeneratorBlock.FACING);
                        }
                    } else if (be instanceof EnergyStorageBlockEntity st
                            && st.state().spec().family().isMultiblock() && st.state().isFormed()) {
                        bp = st.state().spec().family() == de.mts.syscore.power.core.storage.StorageFamily.SMES_MULTIBLOCK
                                ? de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints.smes(st.state().tier().tierLevel())
                                : de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints.bess(st.state().tier().tierLevel());
                        formed = true;
                        if (bs.hasProperty(EnergyStorageBlock.FACING)) {
                            facing = bs.getValue(EnergyStorageBlock.FACING);
                        }
                    } else if (be instanceof LargeWindTurbineControllerBlockEntity lw && lw.state().isFormed()) {
                        bp = de.mts.syscore.power.core.multiblock.PowerMultiblockBlueprints
                                .largeWindTurbine(lw.state().powerTier().tierLevel());
                        formed = true;
                        if (bs.hasProperty(LargeWindTurbineControllerBlock.FACING)) {
                            facing = bs.getValue(LargeWindTurbineControllerBlock.FACING);
                        }
                    }
                    if (!formed || bp == null) {
                        continue;
                    }
                    var axis = switch (facing) {
                        case SOUTH -> de.mts.syscore.api.DirectionAxis.SOUTH;
                        case EAST -> de.mts.syscore.api.DirectionAxis.EAST;
                        case WEST -> de.mts.syscore.api.DirectionAxis.WEST;
                        default -> de.mts.syscore.api.DirectionAxis.NORTH;
                    };
                    var ctrlNode = new de.mts.syscore.api.NodePos(
                            candidate.getX(), candidate.getY(), candidate.getZ());
                    if (bp.pattern().resolveWorldPositions(ctrlNode, axis).containsKey(targetNode)) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    static String fmtWh(double wh) {
        if (wh >= 1_000_000.0) {
            return String.format(Locale.ROOT, "%.2f MWh", wh / 1_000_000.0);
        }
        if (wh >= 1_000.0) {
            return String.format(Locale.ROOT, "%.1f kWh", wh / 1_000.0);
        }
        return String.format(Locale.ROOT, "%.0f Wh", wh);
    }
}
