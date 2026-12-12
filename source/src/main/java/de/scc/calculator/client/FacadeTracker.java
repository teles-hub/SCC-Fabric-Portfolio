package de.scc.calculator.client;

import de.scc.calculator.network.WrenchItem;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Tracks the client-side positions that render a facade so their chunks can be
 * re-published when the wrench "x-ray" view toggles.
 *
 * <p>Ported from SCC 1.7.1 {@code de.scc.calculator.client.FacadeTracker}. The
 * original asked {@code FacadeBakedModel.xray()}; this port has no baked facade
 * model yet (facades are drawn per frame by {@code SccFacadeRenderer}), so the
 * same check lives here instead: a wrench in either hand. {@code clear()} is
 * called when leaving a world, {@code tick()} once per client tick.</p>
 *
 * <p><b>Positions are not marked yet.</b> In the original the common
 * {@code NetworkBlockEntity} called {@link #set} whenever a facade was added,
 * changed or removed. Here that block entity is common code and may not import
 * this client class, and the client renderers that draw facades only run while
 * a facade is visible (never when it is removed), so they cannot reliably keep
 * the set in sync. {@link #set} stays for a future client-side lifecycle hook
 * or baked facade model; no renderer consumes {@link #xray()} yet either, so
 * the x-ray view itself is still pending.</p>
 */
@Environment(EnvType.CLIENT)
public final class FacadeTracker {
    private static final Set<Long> POSITIONS = ConcurrentHashMap.newKeySet();
    private static boolean lastXray;

    private FacadeTracker() {
    }

    /** Marks {@code pos} as rendering (or no longer rendering) a facade. */
    public static void set(BlockPos pos, boolean present) {
        if (present) {
            POSITIONS.add(pos.asLong());
        } else {
            POSITIONS.remove(pos.asLong());
        }
    }

    /** Drops every tracked position; called when leaving a world. */
    public static void clear() {
        POSITIONS.clear();
    }

    /** Re-publishes the tracked chunks when the wrench x-ray view changes. */
    public static void tick() {
        boolean xray = xray();
        if (xray == lastXray) return;
        lastXray = xray;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.levelRenderer == null || minecraft.level == null) return;
        for (long packed : POSITIONS) {
            BlockPos pos = BlockPos.of(packed);
            minecraft.levelRenderer.setBlocksDirty(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
        }
    }

    /**
     * Whether the player holds a wrench. This was {@code FacadeBakedModel.xray()}
     * in the original; it lives here until a baked facade model is ported.
     */
    public static boolean xray() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && (minecraft.player.getMainHandItem().getItem() instanceof WrenchItem
                || minecraft.player.getOffhandItem().getItem() instanceof WrenchItem);
    }
}
