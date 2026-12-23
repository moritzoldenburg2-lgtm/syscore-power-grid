package de.mts.syscore.power.api.platform;

import de.mts.syscore.api.ApiStatus;
import de.mts.syscore.power.api.scada.IScadaNode;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.capabilities.BlockCapability;
import org.jetbrains.annotations.Nullable;

/** Public NeoForge 26.1.2 block capabilities exposed by SysCore: Power &amp; Grid. */
@ApiStatus.Stable
public final class SysCorePowerCapabilities {

    public static final String MOD_ID = "syscore_power";

    public static final BlockCapability<IPowerConsumer, @Nullable Direction> POWER_CONSUMER =
            BlockCapability.createSided(
                    Identifier.fromNamespaceAndPath(MOD_ID, "power_consumer"),
                    IPowerConsumer.class);

    public static final BlockCapability<IScadaNode, @Nullable Direction> SCADA_NODE =
            BlockCapability.createSided(
                    Identifier.fromNamespaceAndPath(MOD_ID, "scada_node"),
                    IScadaNode.class);

    public static final BlockCapability<ICableTrayPowerView, Void> CABLE_TRAY_VIEW =
            BlockCapability.createVoid(
                    Identifier.fromNamespaceAndPath(MOD_ID, "cable_tray_view"),
                    ICableTrayPowerView.class);

    private SysCorePowerCapabilities() {
    }
}
