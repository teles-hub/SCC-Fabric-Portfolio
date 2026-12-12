package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.client.screen.SccTheme;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourcePackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Faithful port of the original {@code SccThemeLoader}.
 *
 * <p>NeoForge's {@code AddPackFindersEvent} and
 * {@code RegisterClientReloadListenersEvent} are replaced by Fabric's
 * {@link ResourceManagerHelper} registrations; the pack, the flat marker and
 * the light/dark theme application are unchanged.</p>
 */
public final class SccThemeLoader {
    public static final String FLAT_ID = "mod/scc:scc_flat";
    private static final ResourceLocation PACK_FLAT = ResourceLocation.fromNamespaceAndPath("scc", "scc_flat");
    private static final ResourceLocation FLAT_MARKER = ResourceLocation.fromNamespaceAndPath("scc", "flat.json");
    private static volatile boolean flat;

    private SccThemeLoader() {
    }

    public static boolean flat() {
        return flat;
    }

    /** Registers the flat pack and the theme reload listener; call once on the client. */
    public static void init() {
        migrate();
        ResourceManagerHelper.registerBuiltinResourcePack(
                PACK_FLAT,
                FabricLoader.getInstance().getModContainer("scc")
                        .orElseThrow(() -> new IllegalStateException("SCC mod container missing")),
                Component.translatable("scc.pack.flat"),
                ResourcePackActivationType.NORMAL);
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new Listener());
    }

    private static void migrate() {
        try {
            SccConfig config = SccConfig.get();
            if (config.lightPackMigrated) return;
            Options options = Minecraft.getInstance().options;
            if (options == null) return;
            config.lightPackMigrated = true;
            if (options.resourcePacks.contains("mod/scc:resourcepacks/scc_light")
                    && (config.design == null || "dark".equals(config.design))) {
                config.design = "light";
                SccLog.info("theme", "Helles Paket aus options.txt uebernommen: Design light");
            }
            SccConfig.save();
        } catch (RuntimeException error) {
            SccLog.caught("theme", "Umzug vom hellen Paket", error);
        }
    }

    private static final class Listener extends SimplePreparableReloadListener<Boolean>
            implements IdentifiableResourceReloadListener {
        @Override
        protected Boolean prepare(ResourceManager resources, ProfilerFiller profiler) {
            return Boolean.TRUE;
        }

        @Override
        protected void apply(Boolean value, ResourceManager resources, ProfilerFiller profiler) {
            flat = resources.getResource(FLAT_MARKER).isPresent();
            boolean wasLight = SccTheme.isLight();
            SccTheme.apply(SccDesigns.lightGui(SccDesigns.current()));
            if (wasLight != SccTheme.isLight()) {
                SccLog.info("theme", "Oberflaeche jetzt " + (SccTheme.isLight() ? "hell" : "dunkel"));
            }
        }

        @Override
        public ResourceLocation getFabricId() {
            return ResourceLocation.fromNamespaceAndPath("scc", "theme");
        }

        @Override
        public String getName() {
            return "scc:theme";
        }
    }
}
