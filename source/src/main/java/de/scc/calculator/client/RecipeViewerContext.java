package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * Tracks whether the recipe viewer (JEI/EMI/REI) currently open was opened from an
 * SCC screen. Ported from SCC 1.7.1 {@code client.RecipeViewerContext}.
 *
 * <p><b>Platform adaptation (event).</b> The original is a NeoForge
 * {@code @EventBusSubscriber} listening to {@code ScreenEvent.Opening} at
 * {@code EventPriority.LOWEST}. Fabric has no screen-opening event, so
 * {@link #track(Screen)} keeps the previously opened screen and applies the exact
 * original logic through {@link #onOpening(Screen, Screen)}. Wire it from
 * {@code PlatformClientEvents.registerClientEvents()}, for example
 * {@code ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> RecipeViewerContext.track(screen))}.
 * Re-entry for the same screen instance (a resize re-runs {@code init}) is ignored.</p>
 *
 * <p><b>Config adaptation (marks).</b> {@link #marksMode} reads
 * {@code SccConfig.get().recipeViewerMarks} lazily on every query (values:
 * {@code "scc"}, {@code "always"}, {@code "never"}), so a config reload needs no
 * re-registration. Unknown values are normalized to {@code "scc"} when the config
 * loads, and any non-{@code always}/{@code never} value behaves like {@code "scc"} here.</p>
 *
 * <p>The viewer detection keeps the original package-name prefixes: JEI, EMI and
 * REI keep the same Java packages on Fabric, so no viewer API is needed.</p>
 */
public final class RecipeViewerContext {
    private static boolean fromScc;
    @Nullable
    private static Screen lastScreen;

    /** Marks mode seam, read lazily so a config reload takes effect immediately. */
    public static volatile Supplier<String> marksMode = () -> SccConfig.get().recipeViewerMarks;

    private RecipeViewerContext() {
    }

    /**
     * Fabric replacement for the NeoForge {@code ScreenEvent.Opening} subscriber:
     * remembers the screen that was open before, then applies {@link #onOpening}.
     */
    public static void track(@Nullable Screen screen) {
        if (screen != lastScreen) {
            onOpening(lastScreen, screen);
            lastScreen = screen;
        }
    }

    /**
     * Original {@code onOpening}: when a viewer opens over a non-viewer screen,
     * remembers whether that underlying screen belonged to SCC.
     */
    public static void onOpening(@Nullable Screen currentScreen, @Nullable Screen newScreen) {
        if (isViewer(newScreen) && !isViewer(currentScreen)) {
            fromScc = isScc(currentScreen);
        }
    }

    public static boolean isScc(@Nullable Screen screen) {
        if (screen == null) {
            return false;
        }
        String name = screen.getClass().getName();
        return name.startsWith("de.scc.calculator.") && !UiHooks.isPlaceholder(screen);
    }

    public static boolean isViewer(@Nullable Screen screen) {
        if (screen == null) {
            return false;
        }
        String name = screen.getClass().getName();
        return name.startsWith(de.scc.calculator.client.jei.ViewerScreenPrefix.JEI)
                || name.startsWith("dev.emi.emi.") || name.startsWith("me.shedaniel.rei.");
    }

    public static boolean forScc() {
        Screen screen = Minecraft.getInstance().screen;
        if (screen == null) {
            return false;
        }
        if (isScc(screen)) {
            return true;
        }
        return isViewer(screen) && (fromScc || SccNetworkTerminalScreen.behindRecipeScreen() != null);
    }

    public static boolean marksAllowed() {
        String mode = marksMode.get();
        return !"never".equals(mode) && ("always".equals(mode) || forScc());
    }
}
