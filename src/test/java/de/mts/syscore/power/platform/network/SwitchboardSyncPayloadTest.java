package de.mts.syscore.power.platform.network;

import static org.junit.jupiter.api.Assertions.*;

import de.mts.syscore.api.LockoutReason;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * Round-trip tests for {@link SwitchboardSyncPayload}.
 *
 * <p>Tests cover: 64-bit wattTripLimit, double telemetry, lockoutKey resolution
 * (known and unknown keys), and full encode/decode fidelity.
 */
class SwitchboardSyncPayloadTest {

    private FriendlyByteBuf buf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    // ---- round-trip: full payload ----

    @Test
    void fullRoundTrip() {
        SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                2,           // roleOrdinal
                1,           // breakerOrdinal
                true,        // lotoLocked
                5_000_000_000L, // wattTripLimit > Integer.MAX_VALUE
                3,           // uflsOrdinal
                2,           // doorOrdinal
                true,        // doorOpen
                0,           // visualOrdinal
                "THERMAL_OVERLOAD", // lockoutKey
                239.975,     // volts
                61.7,        // amps
                14625.0,     // watts
                20000.0,     // maxWatts
                61.7,        // frequencyHz
                73.125,      // loadPercent
                true,        // n1Redundant
                List.of("FEED_THROUGH_CLAMP", "BREAKER_CLAMP"), // modules
                1,           // tierLevel
                new BlockPos(10, 20, 30) // pos
        );

        FriendlyByteBuf buf = buf();
        SwitchboardSyncPayload.encode(buf, original);

        SwitchboardSyncPayload decoded = SwitchboardSyncPayload.decode(buf);

        assertEquals(original.roleOrdinal(), decoded.roleOrdinal());
        assertEquals(original.breakerOrdinal(), decoded.breakerOrdinal());
        assertEquals(original.lotoLocked(), decoded.lotoLocked());
        assertEquals(original.wattTripLimit(), decoded.wattTripLimit());
        assertEquals(original.uflsOrdinal(), decoded.uflsOrdinal());
        assertEquals(original.doorOrdinal(), decoded.doorOrdinal());
        assertEquals(original.doorOpen(), decoded.doorOpen());
        assertEquals(original.visualOrdinal(), decoded.visualOrdinal());
        assertEquals(original.lockoutKey(), decoded.lockoutKey());
        assertEquals(original.volts(), decoded.volts(), 1e-9);
        assertEquals(original.amps(), decoded.amps(), 1e-9);
        assertEquals(original.watts(), decoded.watts(), 1e-9);
        assertEquals(original.maxWatts(), decoded.maxWatts(), 1e-9);
        assertEquals(original.frequencyHz(), decoded.frequencyHz(), 1e-9);
        assertEquals(original.loadPercent(), decoded.loadPercent(), 1e-9);
        assertEquals(original.n1Redundant(), decoded.n1Redundant());
        assertEquals(original.modules(), decoded.modules());
        assertEquals(original.tierLevel(), decoded.tierLevel());
        assertEquals(original.pos(), decoded.pos());
    }

    // ---- 64-bit wattTripLimit ----

    @Test
    void wattTripLimitLongRoundTrip() {
        long bigLimit = 5_000_000_000L; // > Integer.MAX_VALUE
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, bigLimit, 0, 0, false, 0, "NONE",
                0, 0, 0, 0, 0, 0, false, List.of(), 0, BlockPos.ZERO
        );

        FriendlyByteBuf buf = buf();
        SwitchboardSyncPayload.encode(buf, payload);
        SwitchboardSyncPayload decoded = SwitchboardSyncPayload.decode(buf);

        assertEquals(bigLimit, decoded.wattTripLimit());
    }

    // ---- double telemetry round-trip ----

    @Test
    void doubleTelemetryRoundTrip() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, "NONE",
                239.975, 61.7, 14625.0, 20000.0, 61.7, 73.125,
                false, List.of(), 0, BlockPos.ZERO
        );

        FriendlyByteBuf buf = buf();
        SwitchboardSyncPayload.encode(buf, payload);
        SwitchboardSyncPayload decoded = SwitchboardSyncPayload.decode(buf);

        assertEquals(239.975, decoded.volts(), 1e-9);
        assertEquals(61.7, decoded.amps(), 1e-9);
        assertEquals(14625.0, decoded.watts(), 1e-9);
        assertEquals(20000.0, decoded.maxWatts(), 1e-9);
        assertEquals(61.7, decoded.frequencyHz(), 1e-9);
        assertEquals(73.125, decoded.loadPercent(), 1e-9);
    }

    // ---- lockoutKey resolution ----

    @Test
    void knownLockoutKeyResolves() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, "THERMAL_OVERLOAD",
                0, 0, 0, 0, 0, 0, false, List.of(), 0, BlockPos.ZERO
        );

        assertEquals(LockoutReason.THERMAL_OVERLOAD, payload.lockoutReason());
    }

    @Test
    void unknownLockoutKeyFallsBackToNone() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, "myaddon:custom_lockout",
                0, 0, 0, 0, 0, 0, false, List.of(), 0, BlockPos.ZERO
        );

        assertEquals(LockoutReason.NONE, payload.lockoutReason());
    }

    @Test
    void nullLockoutKeyResolvesToNone() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, null,
                0, 0, 0, 0, 0, 0, false, List.of(), 0, BlockPos.ZERO
        );

        assertEquals(LockoutReason.NONE, payload.lockoutReason());
    }

    // ---- empty modules list ----

    @Test
    void emptyModulesRoundTrip() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, "NONE",
                0, 0, 0, 0, 0, 0, false, List.of(), 0, BlockPos.ZERO
        );

        FriendlyByteBuf buf = buf();
        SwitchboardSyncPayload.encode(buf, payload);
        SwitchboardSyncPayload decoded = SwitchboardSyncPayload.decode(buf);

        assertTrue(decoded.modules().isEmpty());
    }

    // ---- null pos handling ----

    @Test
    void nullPosHandled() {
        SwitchboardSyncPayload payload = new SwitchboardSyncPayload(
                0, 0, false, 0, 0, 0, false, 0, "NONE",
                0, 0, 0, 0, 0, 0, false, List.of(), 0, null
        );

        FriendlyByteBuf buf = buf();
        SwitchboardSyncPayload.encode(buf, payload);
        SwitchboardSyncPayload decoded = SwitchboardSyncPayload.decode(buf);

        assertEquals(BlockPos.ZERO, decoded.pos());
    }
}
