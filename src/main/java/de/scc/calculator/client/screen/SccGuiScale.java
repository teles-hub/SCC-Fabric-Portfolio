package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import net.minecraft.client.Minecraft;

/**
 * Faithful port of the original {@code SccGuiScale}: the SCC windows pick a
 * fitting GUI scale instead of forcing the vanilla option, and the previous
 * vanilla value is restored when the last SCC window closes.
 */
public final class SccGuiScale {
    private static int saved = -1;

    private SccGuiScale() {
    }

    public static int max() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? 4
                : Math.max(1, minecraft.getWindow().calculateScale(0, minecraft.isEnforceUnicode()));
    }

    public static int current() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? 1
                : Math.max(1, (int) Math.round(minecraft.getWindow().getGuiScale()));
    }

    public static int clamp(int scale) {
        return Math.max(1, Math.min(max(), scale));
    }

    public static int base() {
        if (saved < 0) return current();
        return saved == 0 ? max() : clamp(saved);
    }

    public static int fitting(int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getWindow() != null && width > 0 && height > 0) {
            int screenWidth = minecraft.getWindow().getWidth();
            int screenHeight = minecraft.getWindow().getHeight();
            if (screenWidth > 0 && screenHeight > 0) {
                for (int scale = max(); scale > 1; scale--) {
                    if (screenWidth / scale >= width && screenHeight / scale >= height) {
                        return scale;
                    }
                }
                return 1;
            }
            return max();
        }
        return max();
    }

    public static int roomW(int scale, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? Integer.MAX_VALUE
                : minecraft.getWindow().getWidth() / Math.min(scale > 0 ? clamp(scale) : base(), fitting(1, height));
    }

    public static int roomH(int scale, int width) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? Integer.MAX_VALUE
                : minecraft.getWindow().getHeight() / Math.min(scale > 0 ? clamp(scale) : base(), fitting(width, 1));
    }

    public static int wanted(int preferred, int width, int height) {
        int fitting = fitting(width, height);
        if (preferred > 0) return Math.min(preferred, fitting);
        if (SccConfig.get().largeText && fitting > base()) return fitting;
        return fitting < base() ? fitting : 0;
    }

    public static boolean apply(int scale) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options == null || minecraft.getWindow() == null) return false;
        int clamped = clamp(scale);
        if (clamped == current()) return false;
        if (saved < 0) saved = minecraft.options.guiScale().get();
        minecraft.options.guiScale().set(clamped);
        minecraft.resizeDisplay();
        return true;
    }

    public static boolean restore() {
        if (saved < 0) return false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options == null) {
            saved = -1;
            return false;
        }
        int previous = saved;
        saved = -1;
        if (minecraft.options.guiScale().get() == previous) return false;
        minecraft.options.guiScale().set(previous);
        minecraft.resizeDisplay();
        return true;
    }

    public static boolean touched() {
        return saved >= 0;
    }
}
