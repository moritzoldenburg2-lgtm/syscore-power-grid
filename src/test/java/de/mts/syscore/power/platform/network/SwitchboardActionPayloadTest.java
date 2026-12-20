package de.mts.syscore.power.platform.network;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/**
 * Round-trip and bounds tests for {@link SwitchboardActionPayload}.
 */
class SwitchboardActionPayloadTest {

    private FriendlyByteBuf buf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    // ---- round-trip: basic action ----

    @Test
    void basicRoundTrip() {
        SwitchboardActionPayload original = new SwitchboardActionPayload(
                new BlockPos(5, 10, 15),
                SwitchboardActionPayload.Action.BREAKER_CLOSE,
                0,
                0L
        );

        FriendlyByteBuf buf = buf();
        SwitchboardActionPayload.encode(buf, original);
        SwitchboardActionPayload decoded = SwitchboardActionPayload.decode(buf);

        assertEquals(original.pos(), decoded.pos());
        assertEquals(original.action(), decoded.action());
        assertEquals(original.value(), decoded.value());
        assertEquals(original.wattLimit(), decoded.wattLimit());
    }

    // ---- long wattLimit round-trip ----

    @Test
    void longWattLimitRoundTrip() {
        long bigLimit = 9_000_000_000L; // > Integer.MAX_VALUE
        SwitchboardActionPayload original = new SwitchboardActionPayload(
                BlockPos.ZERO,
                SwitchboardActionPayload.Action.SET_WATT_LIMIT,
                0,
                bigLimit
        );

        FriendlyByteBuf buf = buf();
        SwitchboardActionPayload.encode(buf, original);
        SwitchboardActionPayload decoded = SwitchboardActionPayload.decode(buf);

        assertEquals(bigLimit, decoded.wattLimit());
    }

    // ---- invalid ordinal -> UNKNOWN ----

    @Test
    void invalidOrdinalReturnsUnknown() {
        // ordinal = Action.values().length (out of bounds)
        FriendlyByteBuf buf = buf();
        buf.writeBlockPos(BlockPos.ZERO);
        buf.writeVarInt(SwitchboardActionPayload.Action.values().length); // out of bounds
        buf.writeVarInt(0);
        buf.writeLong(0L);

        SwitchboardActionPayload decoded = SwitchboardActionPayload.decode(buf);
        assertEquals(SwitchboardActionPayload.Action.UNKNOWN, decoded.action());
    }

    @Test
    void negativeOrdinalReturnsUnknown() {
        FriendlyByteBuf buf = buf();
        buf.writeBlockPos(BlockPos.ZERO);
        buf.writeVarInt(-1); // negative
        buf.writeVarInt(0);
        buf.writeLong(0L);

        SwitchboardActionPayload decoded = SwitchboardActionPayload.decode(buf);
        assertEquals(SwitchboardActionPayload.Action.UNKNOWN, decoded.action());
    }

    // ---- all valid actions round-trip ----

    @Test
    void allActionsRoundTrip() {
        for (SwitchboardActionPayload.Action action : SwitchboardActionPayload.Action.values()) {
            if (action == SwitchboardActionPayload.Action.UNKNOWN) continue;
            SwitchboardActionPayload original = new SwitchboardActionPayload(
                    new BlockPos(1, 2, 3),
                    action,
                    42,
                    1000L
            );

            FriendlyByteBuf buf = buf();
            SwitchboardActionPayload.encode(buf, original);
            SwitchboardActionPayload decoded = SwitchboardActionPayload.decode(buf);

            assertEquals(action, decoded.action(), "Action " + action + " failed round-trip");
        }
    }
}
