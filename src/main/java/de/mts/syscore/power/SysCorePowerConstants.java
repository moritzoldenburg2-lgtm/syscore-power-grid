package de.mts.syscore.power;

import net.minecraft.resources.Identifier;

/** Shared constants of the SysCore: Power &amp; Grid add-on. */
public final class SysCorePowerConstants {

    public static final String MOD_ID = "syscore_power";
    public static final String MOD_NAME = "SysCore: Power & Grid";
    /** Add-on signature colour (Power &amp; Grid, CI axis 3). */
    public static final int SIGNATURE_RGB = 0xE0A82E;

    private SysCorePowerConstants() {
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
