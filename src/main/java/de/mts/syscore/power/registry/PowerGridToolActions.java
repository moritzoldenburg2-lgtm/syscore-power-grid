package de.mts.syscore.power.registry;

import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.tool.ToolAction;

/** Tool actions beyond the core standard actions (clamp meter, insulation tester, battery analyser). */
public final class PowerGridToolActions {

    public static final ToolAction CLAMP_MEASURE = of("clamp_measure");
    public static final ToolAction INSULATION_TEST = of("insulation_test");
    public static final ToolAction BATTERY_ANALYSE = of("battery_analyse");

    private PowerGridToolActions() {
    }

    private static ToolAction of(String path) {
        return ToolAction.register(new Key("syscore_power", path));
    }

    public static void bootstrap() {
        // class initialisation performs the registration
    }
}
