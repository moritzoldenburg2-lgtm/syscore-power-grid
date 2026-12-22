package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import io.netty.buffer.ByteBufAllocator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Phase3PayloadRoundTripTest {

    private static FriendlyByteBuf buf;

    @BeforeAll
    static void setUp() {
        PowerGridLockouts.bootstrap();
        buf = new FriendlyByteBuf(ByteBufAllocator.DEFAULT.buffer(512));
    }

    @Test
    void transformerSyncRoundTripAllLockoutsAnd64BitFields() {
        long bigWatts = 5_000_000_000L;
        for (LockoutReason reason : PowerGridLockouts.all()) {
            TransformerSyncPayload src = new TransformerSyncPayload(
                    new BlockPos(12, 64, -34), 7, true, false,
                    2, 4, 3, 6, 7,
                    bigWatts, bigWatts - 123L,
                    123456.789, 123000.5, 456.289, 0.995, 67.375,
                    4000, 16000, 4000, "syscore_power:sf6_gas",
                    reason.key().toString());
            buf.clear();
            TransformerSyncPayload.encode(buf, src);
            TransformerSyncPayload dst = TransformerSyncPayload.decode(buf);

            assertEquals(src.pos(), dst.pos());
            assertEquals(bigWatts, dst.ratedWatts());
            assertEquals(bigWatts - 123L, dst.wattTripLimit());
            assertEquals(Double.doubleToLongBits(src.inputWatts()), Double.doubleToLongBits(dst.inputWatts()));
            assertEquals(Double.doubleToLongBits(src.outputWatts()), Double.doubleToLongBits(dst.outputWatts()));
            assertEquals(Double.doubleToLongBits(src.lossWatts()), Double.doubleToLongBits(dst.lossWatts()));
            assertEquals(Double.doubleToLongBits(src.efficiency()), Double.doubleToLongBits(dst.efficiency()));
            assertEquals(Double.doubleToLongBits(src.coreTempC()), Double.doubleToLongBits(dst.coreTempC()));
            assertSame(reason, dst.lockoutReason());
        }

        // Unknown lockout falls back to NONE
        buf.clear();
        TransformerSyncPayload.encode(buf, new TransformerSyncPayload(
                BlockPos.ZERO, 1, false, false, 0, 2, 0, 0, 0,
                15_000L, 15_000L, 0, 0, 0, 0.94, 25.0, 0, 0, 0, "", "syscore_power:does_not_exist"));
        assertSame(LockoutReason.NONE, TransformerSyncPayload.decode(buf).lockoutReason());
    }

    @Test
    void feConverterSyncRoundTripAllLockoutsAnd64BitFields() {
        long bigFe = 4_000_000_000L;
        for (LockoutReason reason : PowerGridLockouts.all()) {
            FeConverterSyncPayload src = new FeConverterSyncPayload(
                    new BlockPos(-5, 70, 99), 8, true, true,
                    1, 4, 7,
                    3_000_000_000L, 2_500_000_000L,
                    987654.321, 555_555L,
                    bigFe - 10L, bigFe,
                    0.992, 42.125, 8000, 32000, 8000,
                    reason.key().toString());
            buf.clear();
            FeConverterSyncPayload.encode(buf, src);
            FeConverterSyncPayload dst = FeConverterSyncPayload.decode(buf);

            assertEquals(src.pos(), dst.pos());
            assertEquals(src.ratedWatts(), dst.ratedWatts());
            assertEquals(src.maxWattsLimit(), dst.maxWattsLimit());
            assertEquals(src.feBuffer(), dst.feBuffer());
            assertEquals(src.feCapacity(), dst.feCapacity());
            assertEquals(Double.doubleToLongBits(src.currentWatts()), Double.doubleToLongBits(dst.currentWatts()));
            assertEquals(Double.doubleToLongBits(src.efficiency()), Double.doubleToLongBits(dst.efficiency()));
            assertEquals(Double.doubleToLongBits(src.tempC()), Double.doubleToLongBits(dst.tempC()));
            assertSame(reason, dst.lockoutReason());
        }
    }

    @Test
    void actionPayloadsRoundTripAndMapOutOfBoundsToUnknown() {
        // TransformerActionPayload
        TransformerActionPayload tSrc = new TransformerActionPayload(
                new BlockPos(1, 2, 3), TransformerActionPayload.Action.SET_TAP, 4);
        buf.clear();
        TransformerActionPayload.encode(buf, tSrc);
        TransformerActionPayload tDst = TransformerActionPayload.decode(buf);
        assertEquals(tSrc, tDst);

        buf.clear();
        buf.writeBlockPos(new BlockPos(1, 2, 3));
        buf.writeVarInt(99);
        buf.writeVarInt(0);
        assertEquals(TransformerActionPayload.Action.UNKNOWN, TransformerActionPayload.decode(buf).action());

        // FeConverterActionPayload
        FeConverterActionPayload cSrc = new FeConverterActionPayload(
                new BlockPos(4, 5, 6), FeConverterActionPayload.Action.SET_MAX_WATTS_LIMIT, 0, 5_500_000_000L);
        buf.clear();
        FeConverterActionPayload.encode(buf, cSrc);
        FeConverterActionPayload cDst = FeConverterActionPayload.decode(buf);
        assertEquals(cSrc, cDst);

        buf.clear();
        buf.writeBlockPos(new BlockPos(4, 5, 6));
        buf.writeVarInt(-3);
        buf.writeVarInt(0);
        buf.writeLong(100L);
        assertEquals(FeConverterActionPayload.Action.UNKNOWN, FeConverterActionPayload.decode(buf).action());
    }
}
