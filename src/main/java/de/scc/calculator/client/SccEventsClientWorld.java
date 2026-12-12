package de.scc.calculator.client;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.level.Level;

/**
 * Client counterpart of the original {@code LevelEvent.Load} handler in
 * {@code SccEvents}: it hands the client registry access to {@link StackKey}.
 *
 * <p>Fabric has no client level-load event, so the provider is refreshed
 * whenever the client level instance changes (join, dimension change). The
 * original passes {@code false} for the server flag on the client, which keeps
 * an integrated server's registries as the primary lookup.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccEventsClientWorld {

    private static Level seen;

    private SccEventsClientWorld() {
    }

    /** Registers the level-watch tick; call once from PlatformClientEvents. */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Level level = client.level;
            if (level == null) {
                seen = null;
                return;
            }
            if (level == seen) {
                return;
            }
            seen = level;
            try {
                StackKey.setRegistries(level.registryAccess(), false);
            } catch (Throwable failure) {
                SccLog.warn("key", "client registries not reachable: " + failure);
            }
        });
    }
}
