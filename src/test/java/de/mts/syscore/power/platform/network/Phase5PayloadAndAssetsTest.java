package de.mts.syscore.power.platform.network;

import de.mts.syscore.power.client.screen.RenewableClientData;
import de.mts.syscore.power.client.screen.RenewableScreen;
import de.mts.syscore.power.core.cabinet.PowerVisualState;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Phase5PayloadAndAssetsTest {

    @Test
    void renewablePayloadsRoundTripAndClientCacheIsolatesPositions() {
        PowerGridLockouts.bootstrap();
        BlockPos p1 = new BlockPos(10, 75, -20);
        BlockPos p2 = new BlockPos(11, 140, -21);

        RenewableSyncPayload s1 = new RenewableSyncPayload(
                p1, RenewableKind.SOLAR_PANEL, 4, 20_000, true, true, false, false, true, true, 75,
                0.95, 0.0, 0.0, 0.0, 47_500.0, 30_000.0, 50_000L, 0.0, 20_000.0, 50.0,
                "", PowerVisualState.ONLINE.ordinal());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        RenewableSyncPayload.STREAM_CODEC.encode(buf, s1);
        RenewableSyncPayload d1 = RenewableSyncPayload.STREAM_CODEC.decode(buf);
        assertEquals(s1, d1);

        RenewableActionPayload act = new RenewableActionPayload(
                p2, RenewableActionPayload.Action.TOGGLE_STORM_BRAKE);
        FriendlyByteBuf actBuf = new FriendlyByteBuf(Unpooled.buffer());
        RenewableActionPayload.STREAM_CODEC.encode(actBuf, act);
        assertEquals(act, RenewableActionPayload.STREAM_CODEC.decode(actBuf));

        RenewableClientData.clearCache();
        RenewableSyncPayload s2 = new RenewableSyncPayload(
                p2, RenewableKind.LARGE_WIND, 5, 20_000, true, true, false, false, true, false, 144,
                1.4, 21.0, 14.0, 18.9, 0.0, 0.0, 7_500_000L, 15.0, 0.0, 49.85,
                PowerGridLockouts.ROTOR_OBSTRUCTED.key().path(), PowerVisualState.LOCKOUT.ordinal());
        RenewableClientData.set(RenewableClientData.fromPayload(s1));
        RenewableClientData.set(RenewableClientData.fromPayload(s2));

        assertEquals(RenewableKind.SOLAR_PANEL, RenewableClientData.get(p1).kind());
        assertEquals(50_000L, RenewableClientData.get(p1).nominalWatts());
        assertEquals(RenewableKind.LARGE_WIND, RenewableClientData.get(p2).kind());
        assertEquals(PowerGridLockouts.ROTOR_OBSTRUCTED, RenewableClientData.get(p2).lockoutReason());
        assertEquals(268, RenewableScreen.PANEL_W);
        assertEquals(216, RenewableScreen.PANEL_H);
        RenewableClientData.clearCache();
    }

    @Test
    void phase5AssetsLootTablesTagsAndTranslationsExist() throws Exception {
        Path root = Path.of("src/main/resources");
        String[] blocks = {
                "solar_panel_t1", "solar_panel_t2", "solar_panel_t3", "solar_panel_t4",
                "small_wind_turbine", "wind_turbine_tower", "wind_turbine_nacelle",
                "large_wind_turbine_controller_pt3",
                "large_wind_turbine_controller_pt4",
                "large_wind_turbine_controller_pt5"
        };
        for (String b : blocks) {
            assertTrue(Files.exists(root.resolve("assets/syscore_power/blockstates/" + b + ".json")), "Missing blockstate: " + b);
            assertTrue(Files.exists(root.resolve("assets/syscore_power/items/" + b + ".json")), "Missing item def: " + b);
            assertTrue(Files.exists(root.resolve("data/syscore_power/loot_table/blocks/" + b + ".json")), "Missing loot table: " + b);
        }

        // Small wind turbine loot table MUST be conditional on part=base
        String swLoot = Files.readString(root.resolve("data/syscore_power/loot_table/blocks/small_wind_turbine.json"));
        assertTrue(swLoot.contains("\"part\": \"base\""), "small_wind_turbine loot must require part=base");

        // Tags exist
        assertTrue(Files.exists(root.resolve("data/syscore_power/tags/block/solar_panels.json")));
        assertTrue(Files.exists(root.resolve("data/syscore_power/tags/item/solar_panels.json")));
        assertTrue(Files.exists(root.resolve("data/syscore_power/tags/block/wind_turbines.json")));
        assertTrue(Files.exists(root.resolve("data/syscore_power/tags/item/wind_turbines.json")));

        String pickaxe = Files.readString(root.resolve("data/minecraft/tags/block/mineable/pickaxe.json"));
        for (String b : blocks) {
            assertTrue(pickaxe.contains("syscore_power:" + b), "Missing in pickaxe tag: " + b);
        }

        // EN / DE parity for Phase 5 keys
        String en = Files.readString(root.resolve("assets/syscore_power/lang/en_us.json"));
        String de = Files.readString(root.resolve("assets/syscore_power/lang/de_de.json"));
        for (String b : blocks) {
            assertTrue(en.contains("\"block.syscore_power." + b + "\""), "Missing EN key: " + b);
            assertTrue(de.contains("\"block.syscore_power." + b + "\""), "Missing DE key: " + b);
        }
        assertTrue(en.contains("\"hmi.syscore_power.renewable.solar_title\""));
        assertTrue(de.contains("\"hmi.syscore_power.renewable.solar_title\""));
    }
}
