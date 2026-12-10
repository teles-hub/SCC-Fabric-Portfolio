package de.scc.calculator.client;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Link-beam toggle state shared by the distributor screen and its rail button.
 *
 * <p>Fabric port of SCC 1.6.5 {@code DistributorOverlay}. Only the stateful half
 * is ported: the world-space beam rendering ({@code DistributorOverlay.java:52-134}
 * in the original) depends on the world-space {@code client.star.StarFx}
 * ({@code ribbon}, {@code glow(RenderType)}, the {@code BEAM} render type) and on
 * {@code Shaders.active()}, none of which exist in this Fabric port. The screen
 * keeps using {@link #toggle()} and {@link #pinned()} for the "links" rail
 * button, so the interaction and its tooltip stay identical.</p>
 */
public final class DistributorOverlay {
    @Nullable
    private static BlockPos open;
    @Nullable
    private static BlockPos held;

    private DistributorOverlay() {
    }

    public static void open(BlockPos pos) {
        open = pos.immutable();
    }

    public static void closed() {
        open = null;
    }

    public static void toggle() {
        held = held != null ? null : open;
    }

    public static void pin(BlockPos pos) {
        held = pos.immutable();
    }

    public static boolean pinned() {
        return held != null;
    }
}
