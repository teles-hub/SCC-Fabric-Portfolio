package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;

import java.util.List;

/**
 * Faithful port of the original {@code SccWindows}: per-window position,
 * pinning and GUI scale, persisted in the SCC config.
 */
public final class SccWindows {
    private static final int[] NONE = {0, 0};

    private SccWindows() {
    }

    public static int[] offset(String key) {
        String value = SccConfig.get().windowPos.get(key);
        if (value == null) return NONE;
        int comma = value.indexOf(',');
        if (comma <= 0) return NONE;
        try {
            return new int[]{Integer.parseInt(value.substring(0, comma).trim()),
                    Integer.parseInt(value.substring(comma + 1).trim())};
        } catch (NumberFormatException error) {
            return NONE;
        }
    }

    public static void set(String key, int x, int y) {
        if (x == 0 && y == 0) {
            SccConfig.get().windowPos.remove(key);
        } else {
            SccConfig.get().windowPos.put(key, x + "," + y);
        }
    }

    public static boolean pinned(String key) {
        return SccConfig.get().windowPinned.contains(key);
    }

    public static void pin(String key, boolean pinned) {
        List<String> pinnedWindows = SccConfig.get().windowPinned;
        if (pinned) {
            if (!pinnedWindows.contains(key)) pinnedWindows.add(key);
        } else {
            pinnedWindows.remove(key);
        }
    }

    public static void reset(String key) {
        SccConfig.get().windowPos.remove(key);
        SccConfig.get().windowGui.remove(key);
        pin(key, false);
    }

    public static int guiScale(String key) {
        Double value = SccConfig.get().windowGui.get(key);
        return value == null ? 0 : Math.max(0, (int) Math.round(value));
    }

    public static void guiScale(String key, int scale) {
        if (scale <= 0) {
            SccConfig.get().windowGui.remove(key);
        } else {
            SccConfig.get().windowGui.put(key, (double) scale);
        }
    }

    public static void commit() {
        SccConfig.save();
    }
}
