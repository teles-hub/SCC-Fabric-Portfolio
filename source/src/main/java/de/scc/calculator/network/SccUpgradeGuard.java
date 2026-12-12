package de.scc.calculator.network;

import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Makes a held right button count as a single upgrade action.
 *
 * <p>Minecraft repeats a held use every four ticks. In creative mode upgrade
 * items and storage materials are never consumed, so one held press used to
 * walk a component through every remaining level before the player let go -
 * and only then could the interface be opened. Every upgrade attempt refreshes
 * a per-player stamp, and a new attempt is only accepted after
 * {@link #REPEAT_GUARD_TICKS} without an attempt: the four-tick repeat never
 * passes, a fresh click after releasing does.</p>
 *
 * <p>Keyed by the player instance with weak keys, so a new world or session
 * never inherits an old timestamp. Server thread only.</p>
 */
public final class SccUpgradeGuard {
    /** The vanilla hold repeat is four ticks; anything closer is the same press. */
    public static final int REPEAT_GUARD_TICKS = 8;
    private static final Map<Player, Long> LAST_ATTEMPT = new WeakHashMap<>();

    private SccUpgradeGuard() {
    }

    /**
     * Accepts only the first attempt of a press. The stamp is refreshed on
     * every call - accepted or not - so holding the button can never advance
     * twice.
     */
    public static boolean beginUse(@Nullable Player player) {
        if (player == null) return false;
        long now = player.level().getGameTime();
        Long previous = LAST_ATTEMPT.put(player, now);
        return previous == null || now - previous >= REPEAT_GUARD_TICKS;
    }
}
