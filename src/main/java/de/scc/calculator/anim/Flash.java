package de.scc.calculator.anim;

import net.minecraft.Util;

/**
 * One-shot flash timer used when a displayed value changes. Kept in a common
 * package so server-side BlockEntities can own instances.
 */
public final class Flash {
    private long last = Long.MIN_VALUE;
    private long at;

    public float note(long value, long duration) {
        long now = Util.getMillis();
        if (value != last) {
            if (last != Long.MIN_VALUE) at = now;
            last = value;
        }
        if (at == 0L) return 0.0F;
        long elapsed = now - at;
        return elapsed < duration && elapsed >= 0L ? 1.0F - (float) elapsed / (float) duration : 0.0F;
    }
}
