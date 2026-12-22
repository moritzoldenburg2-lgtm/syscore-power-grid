package de.mts.syscore.power.client.screen;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.transformer.TapSetting;
import de.mts.syscore.power.core.transformer.TransformerMode;
import de.mts.syscore.power.platform.network.TransformerSyncPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Client-side snapshot holder for the active {@link TransformerScreen}. */
public record TransformerClientData(
        BlockPos pos,
        int tierLevel,
        boolean formed,
        boolean lotoLocked,
        TransformerMode mode,
        TapSetting tap,
        PowerVisualState visualState,
        @Nullable VoltageTier primaryVoltage,
        @Nullable VoltageTier secondaryVoltage,
        long ratedWatts,
        long wattTripLimit,
        double inputWatts,
        double outputWatts,
        double lossWatts,
        double efficiency,
        double coreTempC,
        int fluidAmountMb,
        int fluidCapacityMb,
        int requiredFluidMb,
        String coolingFluidId,
        LockoutReason lockoutReason
) {
    private static volatile TransformerClientData current = new TransformerClientData(
            BlockPos.ZERO, 1, false, false,
            TransformerMode.AUTO_BIDIRECTIONAL, TapSetting.NOMINAL, PowerVisualState.OFF,
            null, null, 15_000L, 15_000L, 0.0, 0.0, 0.0, 0.94, 25.0,
            0, 0, 0, "", LockoutReason.NONE);

    public static TransformerClientData get() {
        return current;
    }

    public static void set(TransformerClientData data) {
        if (data != null) {
            current = data;
        }
    }

    public static TransformerClientData fromPayload(TransformerSyncPayload p) {
        TransformerMode[] modes = TransformerMode.values();
        TransformerMode mode = p.modeOrdinal() >= 0 && p.modeOrdinal() < modes.length
                ? modes[p.modeOrdinal()] : TransformerMode.AUTO_BIDIRECTIONAL;
        TapSetting[] taps = TapSetting.values();
        TapSetting tap = p.tapOrdinal() >= 0 && p.tapOrdinal() < taps.length
                ? taps[p.tapOrdinal()] : TapSetting.NOMINAL;
        PowerVisualState[] visuals = PowerVisualState.values();
        PowerVisualState visual = p.visualOrdinal() >= 0 && p.visualOrdinal() < visuals.length
                ? visuals[p.visualOrdinal()] : PowerVisualState.OFF;
        return new TransformerClientData(
                p.pos() == null ? BlockPos.ZERO : p.pos(),
                Math.max(1, p.tierLevel()),
                p.formed(),
                p.lotoLocked(),
                mode,
                tap,
                visual,
                VoltageTier.fromCode(p.primaryVoltageCode()),
                VoltageTier.fromCode(p.secondaryVoltageCode()),
                p.ratedWatts(),
                p.wattTripLimit(),
                p.inputWatts(),
                p.outputWatts(),
                p.lossWatts(),
                p.efficiency(),
                p.coreTempC(),
                p.fluidAmountMb(),
                p.fluidCapacityMb(),
                p.requiredFluidMb(),
                p.coolingFluidId() == null ? "" : p.coolingFluidId(),
                p.lockoutReason());
    }
}
