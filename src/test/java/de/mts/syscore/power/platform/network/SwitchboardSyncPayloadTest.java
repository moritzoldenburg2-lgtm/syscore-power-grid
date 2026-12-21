package de.mts.syscore.power.platform.network;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.power.core.lockout.PowerGridLockouts;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Round-Trip-Tests für {@link SwitchboardSyncPayload}:
 * <ul>
 *   <li>Alle 11 PowerGridLockouts-Konstanten via encode/decode</li>
 *   <li>64-bit wattTripLimit > Integer.MAX_VALUE verlustfrei</li>
 *   <li>double-Telemetrie exakt (Double.doubleToLongBits-Gleichheit)</li>
 *   <li>BlockPos und Modul-Listen-Roundtrip</li>
 * </ul>
 */
class SwitchboardSyncPayloadTest {

    /** FriendlyByteBuf für Tests — wird einmalig initialisiert. */
    private static FriendlyByteBuf buf;

    @BeforeAll
    static void setUp() {
        // PowerGridLockouts bootstrap: registriert alle 11 syscore_power-* Keys
        PowerGridLockouts.bootstrap();

        // Netty-Buffer ohne ThreadLocal-Pooling (sicher für JUnit)
        buf = new FriendlyByteBuf(
                io.netty.buffer.ByteBufAllocator.DEFAULT.buffer(256));
    }

    /** Helper: Payload encoden, Buffer zurücksetzen und decodieren. */
    private static SwitchboardSyncPayload roundTrip(SwitchboardSyncPayload payload) {
        buf.clear();
        SwitchboardSyncPayload.encode(buf, payload);
        return SwitchboardSyncPayload.decode(buf);
    }

    // ──────────────────────────────────────────────
    // 1. Roundtrip über ALLE 11 PowerGridLockouts-Konstanten
    // ──────────────────────────────────────────────

    @Test
    void roundTrip_allLockoutReasons() {
        for (LockoutReason reason : PowerGridLockouts.all()) {
            String lockoutKey = reason.key().toString();

            SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                    0, 0, false, 0L, 0, 0, false, 0, lockoutKey,
                    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, List.of(), 0, BlockPos.ZERO);

            SwitchboardSyncPayload decoded = roundTrip(original);

            // Identität: lockoutReason() muss dieselbe Singleton-Instanz liefern
            assertSame(reason, decoded.lockoutReason(),
                    "lockoutReason() für key=" + lockoutKey + " sollte identisch sein");
        }
    }

    /** Auch NONE (Core) und ein unbekannter Key müssen korrekt behandelt werden. */
    @Test
    void roundTrip_noneAndUnknownLockoutKey() {
        // NONE
        SwitchboardSyncPayload nonePayload = new SwitchboardSyncPayload(
                0, 0, false, 0L, 0, 0, false, 0,
                LockoutReason.NONE.key().toString(),
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, List.of(), 0, BlockPos.ZERO);

        SwitchboardSyncPayload decodedNone = roundTrip(nonePayload);
        assertSame(LockoutReason.NONE, decodedNone.lockoutReason());

        // Unbekannter Key → sollte auf NONE fallbacken
        SwitchboardSyncPayload unknownPayload = new SwitchboardSyncPayload(
                0, 0, false, 0L, 0, 0, false, 0,
                "syscore_power:unknown_reason_xyz",
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, List.of(), 0, BlockPos.ZERO);

        SwitchboardSyncPayload decodedUnknown = roundTrip(unknownPayload);
        assertSame(LockoutReason.NONE, decodedUnknown.lockoutReason());
    }

    // ──────────────────────────────────────────────
    // 2. wattTripLimit > Integer.MAX_VALUE (64-bit)
    // ──────────────────────────────────────────────

    @Test
    void roundTrip_wattTripLimitExceedsIntMax() {
        long bigValue = 5_000_000_000L; // > Integer.MAX_VALUE (2.147.483.647)

        SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                0, 0, false, bigValue, 0, 0, false, 0, "none",
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, List.of(), 0, BlockPos.ZERO);

        SwitchboardSyncPayload decoded = roundTrip(original);
        assertEquals(bigValue, decoded.wattTripLimit(),
                "wattTripLimit muss verlustfrei durch encode/decode kommen");
    }

    // ──────────────────────────────────────────────
    // 3. double-Telemetrie: exakte Bitgleichheit
    // ──────────────────────────────────────────────

    @Test
    void roundTrip_doubleTelemetryExactBits() {
        double volts = 400.25;
        double amps = 123.456;
        double watts = 98765.4321;
        double maxWatts = 1e9;
        double frequencyHz = 50.0123456789;
        double loadPercent = 87.654;

        SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                0, 0, false, 0L, 0, 0, false, 0, "none",
                volts, amps, watts, maxWatts, frequencyHz, loadPercent,
                false, List.of(), 0, BlockPos.ZERO);

        SwitchboardSyncPayload decoded = roundTrip(original);

        // Exakte Double.bitToLong-Gleichheit (kein floating-point-Vergleich)
        assertEquals(Double.doubleToLongBits(volts),
                Double.doubleToLongBits(decoded.volts()),
                "volts bits must match exactly");
        assertEquals(Double.doubleToLongBits(amps),
                Double.doubleToLongBits(decoded.amps()),
                "amps bits must match exactly");
        assertEquals(Double.doubleToLongBits(watts),
                Double.doubleToLongBits(decoded.watts()),
                "watts bits must match exactly");
        assertEquals(Double.doubleToLongBits(maxWatts),
                Double.doubleToLongBits(decoded.maxWatts()),
                "maxWatts bits must match exactly");
        assertEquals(Double.doubleToLongBits(frequencyHz),
                Double.doubleToLongBits(decoded.frequencyHz()),
                "frequencyHz bits must match exactly");
        assertEquals(Double.doubleToLongBits(loadPercent),
                Double.doubleToLongBits(decoded.loadPercent()),
                "loadPercent bits must match exactly");
    }

    // ──────────────────────────────────────────────
    // 4. BlockPos und Modul-Listen-Roundtrip
    // ──────────────────────────────────────────────

    @Test
    void roundTrip_blockPosAndModules() {
        BlockPos pos = new BlockPos(123, -45, 678);
        List<String> modules = List.of(
                "syscore_power:cabinet_lv_01",
                "syscore_power:breaker_main",
                "syscore_power:battery_storage");

        SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                2, 5, true, 999L, 3, 1, true, 4, "syscore_power:e_stop",
                230.0, 10.0, 2300.0, 5000.0, 50.0, 46.0,
                true, modules, 2, pos);
        SwitchboardSyncPayload decoded = roundTrip(original);

        // BlockPos
        assertEquals(pos.getX(), decoded.pos().getX());
        assertEquals(pos.getY(), decoded.pos().getY());
        assertEquals(pos.getZ(), decoded.pos().getZ());

        // Module-Liste (Größe und Inhalt)
        List<String> decodedModules = decoded.modules();
        assertNotNull(decodedModules);
        assertEquals(modules.size(), decodedModules.size(), "Module count must match");
        for (int i = 0; i < modules.size(); i++) {
            assertEquals(modules.get(i), decodedModules.get(i),
                    "Module at index " + i + " must match");
        }

        // Alle anderen Felder auch prüfen
        assertEquals(2, decoded.roleOrdinal());
        assertEquals(5, decoded.breakerOrdinal());
        assertTrue(decoded.lotoLocked());
        assertEquals(999L, decoded.wattTripLimit());
        assertEquals(3, decoded.uflsOrdinal());
        assertEquals(1, decoded.doorOrdinal());
        assertTrue(decoded.doorOpen());
        assertEquals(4, decoded.visualOrdinal());
        // Der Key wird verlustfrei als "namespace:path" übertragen (Add-on-Keys).
        assertEquals(PowerGridLockouts.E_STOP.key().toString(), decoded.lockoutKey());
        assertSame(PowerGridLockouts.E_STOP, decoded.lockoutReason());
        assertTrue(decoded.n1Redundant());
        assertEquals(2, decoded.tierLevel());
    }

    @Test
    void roundTrip_nullPosAndNullModules() {
        SwitchboardSyncPayload original = new SwitchboardSyncPayload(
                0, 0, false, 0L, 0, 0, false, 0, "none",
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, null, 0, null);

        SwitchboardSyncPayload decoded = roundTrip(original);

        // Null-Pos wird zu BlockPos.ZERO codiert
        assertEquals(BlockPos.ZERO, decoded.pos());

        // Null-Modules wird zu leerer Liste codiert
        assertTrue(decoded.modules().isEmpty());
    }
}
