package de.scc.calculator.network;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestockConfigTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void decodeDoesNotThrowOnLinesWithoutEntries() {
        RestockConfig junk = assertDoesNotThrow(() -> RestockConfig.decode("\nX"));
        assertNotNull(junk);
        assertTrue(junk.items().isEmpty());
        assertFalse(junk.active());

        RestockConfig blank = assertDoesNotThrow(() -> RestockConfig.decode("\n\n"));
        assertNotNull(blank);
        assertTrue(blank.items().isEmpty());
        assertFalse(blank.active());
    }

    @Test
    void encodedFlagsRoundTrip() {
        RestockConfig original = new RestockConfig(List.of(), true, true, false, true,
                false, true, List.of(), true, false, List.of(), 3);

        RestockConfig decoded = RestockConfig.decode(original.encode());

        assertEquals(original, decoded);
        assertTrue(decoded.fluids());
        assertTrue(decoded.energy());
        assertFalse(decoded.quests());
        assertTrue(decoded.repair());
        assertFalse(decoded.magnet());
        assertTrue(decoded.magnetBlacklist());
        assertTrue(decoded.feed());
        assertFalse(decoded.feedBlacklist());
        assertEquals(3, decoded.feedMode());
    }

    @Test
    void nullAndEmptyStillDecodeToEmpty() {
        assertEquals(RestockConfig.EMPTY, RestockConfig.decode(null));
        assertEquals(RestockConfig.EMPTY, RestockConfig.decode(""));
    }
}
