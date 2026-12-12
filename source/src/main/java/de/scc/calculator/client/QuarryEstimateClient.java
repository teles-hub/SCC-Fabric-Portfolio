package de.scc.calculator.client;

import de.scc.calculator.network.payload.QuarryEstimatePayload;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/** Last quarry estimate sent by the server, keyed by quarry position. */
public final class QuarryEstimateClient {
    private static final Map<BlockPos, QuarryEstimatePayload> LATEST = new LinkedHashMap<>();

    private QuarryEstimateClient() { }

    public static void accept(QuarryEstimatePayload payload) {
        if (payload != null) LATEST.put(payload.pos(), payload);
    }

    @Nullable
    public static QuarryEstimatePayload get(BlockPos pos) {
        return pos == null ? null : LATEST.get(pos);
    }

    public static void clear() {
        LATEST.clear();
    }
}
