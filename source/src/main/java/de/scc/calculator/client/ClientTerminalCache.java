package de.scc.calculator.client;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Latest terminal snapshot the client has seen, keyed by terminal position.
 *
 * <p>Port of SCC 1.7.1 {@code de.scc.calculator.client.ClientTerminalCache} to
 * the Fabric 1.21.1 port. The original kept client-side "ghost"
 * {@code CraftingTerminalBlockEntity} instances, created on demand and fed with
 * the terminal's synced NBT by the {@code TerminalSyncPayload}/
 * {@code TerminalDeltaPayload} handlers, so screens could still read stock,
 * reservations and deltas for a terminal whose block entity was not available
 * locally (wireless terminal, unloaded chunk, cable-bus part). This port never
 * syncs terminal block-entity NBT to the client: the bounded
 * {@link TerminalSnapshotPayload} is the client-side terminal model, so the
 * cache stores the latest payload per position instead of a ghost block
 * entity.</p>
 *
 * <p><b>Adaptations, and why:</b></p>
 * <ul>
 *   <li>{@code accept(BlockPos, int, CompoundTag)} becomes
 *       {@link #accept(TerminalSnapshotPayload)}: the payload is already
 *       decoded by the network codec, so no client level or
 *       {@code registryAccess()} is needed to apply it (the original needed
 *       both to call {@code handleUpdateTag}), and the original's
 *       {@code try/catch} around malformed data is covered by the codec's
 *       validation.</li>
 *   <li>The original private key {@code Key(pos, side)} collapses to the
 *       position: {@link TerminalSnapshotPayload} carries no side, and the
 *       port's snapshot request is position-only
 *       ({@code TerminalSnapshotRequestPayload}), so the server resolves a
 *       hosted terminal by position. {@link #get(BlockPos, int)} is kept for
 *       the original call shape and ignores the side; the original's
 *       {@code side == -1} "any side at this position" scan is therefore the
 *       only behaviour left, applied to every side value.</li>
 *   <li>No dimension in the key, matching the original; the cache is cleared on
 *       disconnect, so entries never outlive one session.</li>
 * </ul>
 */
public final class ClientTerminalCache {
    /** Original {@code GHOSTS}; {@link TerminalSnapshotPayload} is immutable, so no defensive copy is needed. */
    private static final Map<BlockPos, TerminalSnapshotPayload> GHOSTS = new HashMap<>();

    private ClientTerminalCache() {
    }

    /** Original {@code accept}: stores or updates the terminal data for its position. */
    public static void accept(TerminalSnapshotPayload payload) {
        // A delta is only meaningful on top of its base; never keep one as the
        // cached terminal state.
        if (payload != null && payload.baseRevision() == 0) {
            GHOSTS.put(payload.pos().immutable(), payload);
        }
    }

    /** Original {@code get(BlockPos)}: the cached terminal data at the position, if any. */
    @Nullable
    public static TerminalSnapshotPayload get(BlockPos pos) {
        return pos == null ? null : GHOSTS.get(pos);
    }

    /** Original {@code get(BlockPos, int)}; the side is not part of the port's snapshot (see above). */
    @Nullable
    public static TerminalSnapshotPayload get(BlockPos pos, int side) {
        return get(pos);
    }

    /** Original {@code clear}: called when leaving the world. */
    public static void clear() {
        GHOSTS.clear();
    }
}
