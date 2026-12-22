package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.client.screen.EnergyStorageClientData;
import de.mts.syscore.power.client.screen.GeneratorClientData;
import de.mts.syscore.power.client.screen.GeneratorScreen;
import de.mts.syscore.power.client.screen.EnergyStorageScreen;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Phase4PayloadAndClientIsolationTest {

    @Test
    void generatorSyncAndActionPayloadsRoundTripWithFullPrecision() {
        PowerGridLockouts.bootstrap();
        BlockPos pos = new BlockPos(12, 65, -34);
        GeneratorSyncPayload sync = new GeneratorSyncPayload(
                pos, 1, 5, 5, true, true, false, false, true, 1, 2,
                12_000_000L, 4_500_000.25, 50.12, 49.98, 20_000.0, -0.05, 24.0,
                12_345, 48_000, PowerGridLockouts.DUAL_MASTER_CONFLICT.key().toString());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        GeneratorSyncPayload.CODEC.encode(buf, sync);
        GeneratorSyncPayload decoded = GeneratorSyncPayload.CODEC.decode(buf);
        assertEquals(sync, decoded);
        assertEquals(PowerGridLockouts.DUAL_MASTER_CONFLICT, decoded.lockoutReason());

        GeneratorActionPayload act = new GeneratorActionPayload(
                pos, GeneratorActionPayload.Action.ADJUST_TRIM, 0, -0.05);
        FriendlyByteBuf actBuf = new FriendlyByteBuf(Unpooled.buffer());
        GeneratorActionPayload.CODEC.encode(actBuf, act);
        assertEquals(act, GeneratorActionPayload.CODEC.decode(actBuf));
    }

    @Test
    void energyStorageSyncAndActionPayloadsRoundTripWith64BitWt() {
        PowerGridLockouts.bootstrap();
        BlockPos pos = new BlockPos(-7, 70, 99);
        long hugeWt = 20_000_000L * 72_000L; // > Integer.MAX_VALUE
        EnergyStorageSyncPayload sync = new EnergyStorageSyncPayload(
                pos, 4, 8, 7, true, false, true, 0, 2, 3,
                hugeWt / 2, hugeWt, 1_000_000_000L, 1_000_000_000L,
                123_456.5, 0.0, 0.995, 31.2, 32_000, 64_000, 16_000, "sf6_gas",
                7_200L, PowerGridLockouts.QUENCH.key().toString());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        EnergyStorageSyncPayload.CODEC.encode(buf, sync);
        EnergyStorageSyncPayload decoded = EnergyStorageSyncPayload.CODEC.decode(buf);
        assertEquals(sync, decoded);
        assertEquals(hugeWt, decoded.capacityWt());
        assertEquals(PowerGridLockouts.QUENCH, decoded.lockoutReason());

        EnergyStorageActionPayload act = new EnergyStorageActionPayload(
                pos, EnergyStorageActionPayload.Action.SET_MODE, 2);
        FriendlyByteBuf actBuf = new FriendlyByteBuf(Unpooled.buffer());
        EnergyStorageActionPayload.CODEC.encode(actBuf, act);
        assertEquals(act, EnergyStorageActionPayload.CODEC.decode(actBuf));
    }

    @Test
    void clientDataCachesIsolatePositionsAndBoundMemory() {
        GeneratorClientData.clearCache();
        EnergyStorageClientData.clearCache();

        BlockPos p1 = new BlockPos(1, 64, 1);
        BlockPos p2 = new BlockPos(2, 64, 2);
        GeneratorSyncPayload g1 = new GeneratorSyncPayload(
                p1, 1, 3, 3, true, true, true, false, false, 0, 2,
                500_000L, 100_000.0, 50.0, 50.0, 1_000.0, 0.0, 8.0, 1_000, 16_000,
                LockoutReason.NONE.key().toString());
        GeneratorSyncPayload g2 = new GeneratorSyncPayload(
                p2, 1, 4, 4, true, false, false, true, true, 1, 4,
                2_500_000L, 0.0, 0.0, 49.5, 0.0, 0.05, 14.0, 0, 32_000,
                PowerGridLockouts.SYNC_FAULT.key().toString());
        GeneratorClientData.set(GeneratorClientData.fromPayload(g1));
        GeneratorClientData.set(GeneratorClientData.fromPayload(g2));

        assertEquals(500_000L, GeneratorClientData.get(p1).ratedWatts());
        assertEquals(2_500_000L, GeneratorClientData.get(p2).ratedWatts());
        assertEquals(PowerGridLockouts.SYNC_FAULT, GeneratorClientData.get(p2).lockoutReason());

        assertTrue(GeneratorScreen.PANEL_W >= 260 && GeneratorScreen.PANEL_H >= 200);
        assertTrue(EnergyStorageScreen.PANEL_W >= 260 && EnergyStorageScreen.PANEL_H >= 200);
        assertEquals(56, GeneratorScreen.SYNC_SCOPE_SIZE);

        GeneratorClientData.clearCache();
        EnergyStorageClientData.clearCache();
    }
}
