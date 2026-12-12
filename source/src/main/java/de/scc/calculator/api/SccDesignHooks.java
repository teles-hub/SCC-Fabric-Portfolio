package de.scc.calculator.api;

import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Addon-facing design hooks. The common API never references client classes:
 * the client theme bridge installs a {@link Handler}, and servers simply see
 * the dark defaults.
 */
public final class SccDesignHooks {

    /** Client-side implementation of the design catalog. */
    public interface Handler {
        void registerTextures(String modId, String namespace, String lightRoot);

        void onChange(Consumer<String> listener);

        String current();

        String applied();

        boolean lightGui(String design);

        boolean darkBase(String design);

        @Nullable int[] palette(String design);
    }

    @Nullable private static volatile Handler handler;

    private SccDesignHooks() {
    }

    public static void install(@Nullable Handler value) {
        handler = value;
    }

    public static void registerTextures(String modId, String namespace, String lightRoot) {
        Handler current = handler;
        if (current != null) current.registerTextures(modId, namespace, lightRoot);
    }

    public static void onChange(Consumer<String> listener) {
        Handler current = handler;
        if (current != null) current.onChange(listener);
    }

    public static String current() {
        Handler current = handler;
        return current == null ? "dark" : current.current();
    }

    public static String applied() {
        Handler current = handler;
        return current == null ? "dark" : current.applied();
    }

    public static boolean lightGui(String design) {
        Handler current = handler;
        return current != null && current.lightGui(design);
    }

    public static boolean darkBase(String design) {
        Handler current = handler;
        return current == null || current.darkBase(design);
    }

    @Nullable
    public static int[] palette(String design) {
        Handler current = handler;
        return current == null ? null : current.palette(design);
    }
}
