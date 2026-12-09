package de.scc.calculator.anim;

import net.minecraft.Util;

/**
 * Frame-rate independent easing shared by monitor BlockEntities and BERs.
 * Kept in a common package so server-side BlockEntities can own instances.
 */
public final class Glide {
    private float shown = -1.0F;
    private long at;

    public float to(float target, float ease) {
        long now = Util.getMillis();
        if (shown < 0.0F) {
            shown = target;
            at = now;
            return target;
        }
        float step = Math.min(0.25F, Math.max(0.0F, (float) (now - at) / 1000.0F));
        at = now;
        shown += (target - shown) * Math.min(1.0F, ease * step);
        if (Math.abs(target - shown) < 0.002F) shown = target;
        return shown;
    }

    public void reset() {
        shown = -1.0F;
    }
}
