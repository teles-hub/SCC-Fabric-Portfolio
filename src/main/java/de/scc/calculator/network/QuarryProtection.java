package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fabric-side protection bridge replacing NeoForge EntityPlaceEvent probing.
 *
 * <p>The default provider applies vanilla {@code mayInteract} to the online
 * owner. Optional claim integrations may register additional providers; no
 * provider means denial, and providers are conjunctive so one denial is enough.
 * Cobbleverse claim APIs are not invented or probed reflectively.</p>
 */
public final class QuarryProtection {
    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();

    private QuarryProtection() { }

    public static void register(Provider provider) {
        if (provider != null && !PROVIDERS.contains(provider)) PROVIDERS.add(provider);
    }

    public static boolean mayEdit(ServerLevel level, UUID owner, BlockPos pos) {
        if (level == null || pos == null || PROVIDERS.isEmpty()) return false;
        for (Provider provider : PROVIDERS) {
            try {
                if (!provider.mayEdit(level, owner, pos)) return false;
            } catch (RuntimeException failure) {
                return false;
            }
        }
        return true;
    }

    public static boolean hasProviders() {
        return !PROVIDERS.isEmpty();
    }

    public static void clearForTests() {
        PROVIDERS.clear();
    }

    @FunctionalInterface
    public interface Provider {
        boolean mayEdit(ServerLevel level, UUID owner, BlockPos pos);
    }
}
