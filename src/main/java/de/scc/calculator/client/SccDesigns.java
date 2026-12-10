package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Design catalog shared by the brush, the block designs and the theme.
 *
 * <p>The catalog, palette, listener and addon-texture registry are the data
 * core. {@link #select(String)} keeps the original decision logic and delegates
 * the atlas swap and the light/dark palette to the {@link DesignBridge}
 * installed by {@code SccThemeBridge} ({@link DesignSwap} and {@link
 * de.scc.calculator.client.screen.SccTheme}).</p>
 */
public final class SccDesigns {

    public static final String DARK = "dark";
    public static final String LIGHT = "light";
    static final int[] KEYS = new int[]{5200491, 12898011, 13818597, 10792895, 16120060, 8227488, 9149365, 15791354, 8359074, 14542062};
    public static final List<Design> ALL = List.of(
            new Design("classic", 2436665, 461582),
            new Design("porcelain", 15330543, 1844016),
            new Design("ivory", 15129798, 4864034),
            new Design("champagne", 14469798, 4863256),
            new Design("pearl", 14999786, 3814482),
            new Design("ice", 13427950, 1523538),
            new Design("mint", 13888480, 2050620),
            new Design("rose", 15521490, 5910316),
            new Design("sandstone", 14204818, 5914656),
            new Design("royal_blue", 5996495, 1320274),
            new Design("burgundy", 10504015, 3804950),
            new Design("emerald", 4168308, 996134),
            new Design("copper", 13206610, 4858896),
            new Design("terracotta", 13203546, 5055510),
            new Design("lapis", 4087464, 990533),
            new Design("amethyst", 9399488, 2890314),
            new Design("petrol", 4098707, 930102),
            new Design("jade", 9423272, 1919541),
            new Design("black_white", 15921904, 855312),
            new Design("graphite", 12896978, 4475991),
            new Design("titanium", 13419704, 6445646),
            new Design("sky", 11128302, 1785187),
            new Design("peach", 15780264, 6173720),
            new Design("lavender", 13155814, 3813212),
            new Design("signal_red", 16052719, 8000532)
    );
    private static final List<Consumer<String>> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Map<String, AddonTextures> ADDON_TEXTURES = new ConcurrentHashMap<>();
    static final String LIGHT_PACK = "mod/scc:resourcepacks/scc_light";

    /** Client atlas/theme operations supplied by the theme task (G2-8). */
    public interface DesignBridge {
        String applied();

        boolean canShow(String design);

        void apply(String design);

        void applyTheme(boolean light);
    }

    private static final DesignBridge DEFAULT_BRIDGE = new DesignBridge() {
        @Override
        public String applied() {
            return current();
        }

        @Override
        public boolean canShow(String design) {
            return true;
        }

        @Override
        public void apply(String design) {
        }

        @Override
        public void applyTheme(boolean light) {
        }
    };

    private static volatile DesignBridge bridge = DEFAULT_BRIDGE;

    private SccDesigns() {
    }

    /** Installs the atlas/theme implementation; null restores the no-op bridge. */
    public static void setBridge(@Nullable DesignBridge designBridge) {
        bridge = designBridge == null ? DEFAULT_BRIDGE : designBridge;
    }

    public static List<String> ids() {
        List<String> ids = new ArrayList<>();
        ids.add(DARK);
        ids.add(LIGHT);
        for (Design design : ALL) {
            ids.add(design.id());
        }
        return ids;
    }

    public static boolean darkBase(String design) {
        return DARK.equals(design) || "classic".equals(design);
    }

    @Nullable
    public static Design byId(String design) {
        for (Design candidate : ALL) {
            if (candidate.id().equals(design)) {
                return candidate;
            }
        }
        return null;
    }

    public static int[] palette(Design design) {
        int base = design.base();
        int edge = design.edge();
        int white = 0xFFFFFF;
        return new int[]{
                edge,
                base,
                lerp(base, white, 0.22),
                lerp(base, edge, 0.38),
                lerp(base, white, 0.75),
                lerp(base, edge, 0.62),
                lerp(base, edge, 0.45),
                lerp(base, white, 0.85),
                lerp(base, edge, 0.55),
                lerp(base, white, 0.35)
        };
    }

    public static String current() {
        String design = SccConfig.get().design;
        return design != null && ids().contains(design) ? design : DARK;
    }

    /** Design currently applied to the atlas/theme (equal to {@link #current()} without a bridge). */
    public static String applied() {
        return bridge.applied();
    }

    public static boolean lightGui(String design) {
        if (LIGHT.equals(design)) {
            return true;
        }
        Design candidate = byId(design);
        return candidate != null && candidate.lightGui();
    }

    public static void onChange(Consumer<String> listener) {
        if (listener != null) {
            LISTENERS.add(listener);
        }
    }

    static void fireChanged(String design) {
        for (Consumer<String> listener : LISTENERS) {
            try {
                listener.accept(design);
            } catch (Throwable error) {
                SccLog.caught("theme", "design listener", error);
            }
        }
    }

    public static void registerTextures(String modId, String namespace, String lightRoot) {
        if (modId != null && namespace != null && lightRoot != null) {
            ADDON_TEXTURES.put(namespace, new AddonTextures(modId, namespace, lightRoot));
        }
    }

    public static Collection<AddonTextures> addonTextures() {
        return ADDON_TEXTURES.values();
    }

    public static boolean designed(String namespace) {
        return "scc".equals(namespace) || ADDON_TEXTURES.containsKey(namespace);
    }

    public static void select(String design) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!ids().contains(design)) {
            return;
        }
        if (minecraft.getOverlay() != null) {
            minecraft.tell(() -> select(design));
        } else if (!design.equals(current()) || !design.equals(bridge.applied())) {
            SccConfig.get().design = design;
            SccConfig.save();
            if (!bridge.canShow(design)) {
                SccLog.info("theme", "Design " + design + " nicht im Atlas - einmal neu laden");
                minecraft.reloadResourcePacks();
            } else {
                bridge.apply(design);
                bridge.applyTheme(lightGui(design));
                Screen screen = minecraft.screen;
                if (screen != null) {
                    screen.init(minecraft, minecraft.getWindow().getGuiScaledWidth(),
                            minecraft.getWindow().getGuiScaledHeight());
                }
            }
        }
    }

    static int lerp(int from, int to, double amount) {
        int red = (int) Math.round((from >> 16 & 0xFF) + ((to >> 16 & 0xFF) - (from >> 16 & 0xFF)) * amount);
        int green = (int) Math.round((from >> 8 & 0xFF) + ((to >> 8 & 0xFF) - (from >> 8 & 0xFF)) * amount);
        int blue = (int) Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * amount);
        return red << 16 | green << 8 | blue;
    }

    static double luminance(int color) {
        return (0.2126 * (color >> 16 & 0xFF) + 0.7152 * (color >> 8 & 0xFF) + 0.0722 * (color & 0xFF)) / 255.0;
    }

    public record AddonTextures(String modId, String namespace, String lightRoot) {
    }

    public record Design(String id, int base, int edge) {
        public boolean lightGui() {
            return SccDesigns.luminance(this.base) > 0.55;
        }
    }
}
