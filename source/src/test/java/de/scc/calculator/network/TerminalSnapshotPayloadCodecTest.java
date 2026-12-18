package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Entry;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Reservation;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerminalSnapshotPayloadCodecTest {
    private static final BlockPos POS = new BlockPos(2, 64, 5);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    @Test
    void roundTripKeepsDeltaFields() {
        TerminalSnapshotPayload original = new TerminalSnapshotPayload(POS, true, 7, 2, 42L, false,
                3L, 4L, 500, 250, 90,
                List.of(new Entry("minecraft:iron_ingot", "Iron", 5L,
                        TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY)),
                List.of(new Reservation("minecraft:iron_ingot", 2L)),
                6, List.of("minecraft:gold_ingot"));

        RegistryFriendlyByteBuf buffer = buffer();
        TerminalSnapshotPayload.STREAM_CODEC.encode(buffer, original);
        TerminalSnapshotPayload decoded = TerminalSnapshotPayload.STREAM_CODEC.decode(buffer);

        assertEquals(7, decoded.revision());
        assertEquals(6, decoded.baseRevision());
        assertEquals(List.of("minecraft:gold_ingot"), decoded.removedKeys());
        assertEquals(original.entries(), decoded.entries());
        assertEquals(original.reservations(), decoded.reservations());
        assertEquals(original.energyStored(), decoded.energyStored());
        assertEquals(original.slotsUsed(), decoded.slotsUsed());
    }

    @Test
    void completePayloadRoundTripsWithEmptyDeltaFields() {
        TerminalSnapshotPayload original = new TerminalSnapshotPayload(POS, true, 3, 0, 0L, false,
                0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, List.of(), List.of());

        RegistryFriendlyByteBuf buffer = buffer();
        TerminalSnapshotPayload.STREAM_CODEC.encode(buffer, original);
        TerminalSnapshotPayload decoded = TerminalSnapshotPayload.STREAM_CODEC.decode(buffer);

        assertEquals(0, decoded.baseRevision());
        assertEquals(List.of(), decoded.removedKeys());
    }

    @Test
    void fitKeepsTheEncodedPayloadUnderBudget() {
        String key = "k".repeat(4000);
        List<Entry> entries = new ArrayList<>();
        for (int index = 0; index < 300; index++) {
            entries.add(new Entry(key + index, "", 1L, TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY));
        }
        TerminalSnapshotPayload payload = new TerminalSnapshotPayload(POS, true, 1, entries.size(), 0L,
                false, 0L, 0L, -1, -1, 90, entries, List.of());

        TerminalSnapshotPayload fitted = TerminalSnapshotPayload.fit(payload, RegistryAccess.EMPTY);

        assertTrue(fitted.truncated());
        assertTrue(fitted.entries().size() < payload.entries().size());
        RegistryFriendlyByteBuf buffer = buffer();
        TerminalSnapshotPayload.STREAM_CODEC.encode(buffer, fitted);
        assertTrue(buffer.readableBytes() <= TerminalSnapshotPayload.MAX_ENCODED_BYTES);
    }

    @Test
    void decodeRejectsOversizedRemovedCount() {
        RegistryFriendlyByteBuf buffer = buffer();
        buffer.writeBlockPos(POS);
        buffer.writeBoolean(true);
        buffer.writeVarInt(1);   // revision
        buffer.writeVarInt(0);   // baseRevision
        buffer.writeVarInt(0);   // totalEntries
        buffer.writeVarLong(0L); // energyStored
        buffer.writeBoolean(false);
        buffer.writeVarLong(0L); // slotsUsed
        buffer.writeVarLong(0L); // slotsTotal
        buffer.writeVarInt(-1);  // fluidPermille
        buffer.writeVarInt(-1);  // energyPermille
        buffer.writeVarInt(0);   // warnPercent
        buffer.writeVarInt(0);   // entries
        buffer.writeVarInt(0);   // reservations
        buffer.writeVarInt(TerminalSnapshotPayload.MAX_ENTRIES + 1);

        assertThrows(IllegalArgumentException.class,
                () -> TerminalSnapshotPayload.STREAM_CODEC.decode(buffer));
    }

    @Test
    void decodeRejectsNegativeRemovedCount() {
        RegistryFriendlyByteBuf buffer = buffer();
        buffer.writeBlockPos(POS);
        buffer.writeBoolean(true);
        buffer.writeVarInt(1);
        buffer.writeVarInt(0);
        buffer.writeVarInt(0);
        buffer.writeVarLong(0L);
        buffer.writeBoolean(false);
        buffer.writeVarLong(0L);
        buffer.writeVarLong(0L);
        buffer.writeVarInt(-1);
        buffer.writeVarInt(-1);
        buffer.writeVarInt(0);
        buffer.writeVarInt(0);
        buffer.writeVarInt(0);
        buffer.writeVarInt(-1);

        assertThrows(IllegalArgumentException.class,
                () -> TerminalSnapshotPayload.STREAM_CODEC.decode(buffer));
    }
}
