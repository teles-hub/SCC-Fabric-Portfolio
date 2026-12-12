package de.scc.calculator.client;

/**
 * Pixel remapping of the classic block design, ported from the original.
 * Works on packed ABGR pixels (the {@code NativeImage} layout) and returns
 * whether anything changed.
 */
public final class ClassicDesign {
    public static final String ID = "classic";

    private static final int[][] TONES = {
            {790293, 922393},
            {2239032, 2436665},
            {2897479, 3225413},
            {1777705, 1778734},
            {6122890, 4014672},
            {11123670, 5923701},
            {7241628, 4014672},
            {1316896, 922393},
            {526862, 461582},
            {988188, 922393},
            {2042422, 1252131}
    };
    private static final int[][] TRIM = {{0, 461582}, {550, 461582}, {800, 922393}, {900, 1975859}, {1000, 3818064}};
    private static final int[][] ICON = {{0, 4014672}, {500, 9082280}, {1000, 13160668}};
    private static final int[][] GLASS = {{0, 461582}, {1000, 1778734}};
    private static final int[] GLASS_TONES = {526862, 988188, 2042422, 2761236, 2498576};
    private static final int[] BASIC = {16762414, 12087820, 16775382, 14655518, 16768898, 13208106, 16773304, 11767580};
    private static final int[] BASIC_GLASS = {2761236, 2498576};
    private static final String[] KEEP = {
            "red_dwarf", "yellow_star", "blue_giant", "neutron_star", "singularity",
            "_fill", "_active", "_lit", "star_forge", "stellar_"
    };
    private static final String[] TRIM_ONLY = {"calculator_controller_top"};

    private ClassicDesign() { }

    static boolean applies(String texture) {
        return texture.startsWith("textures/block/") || texture.startsWith("block/");
    }

    static boolean recolor(int[] source, int[] target, int width, String texture) {
        boolean trim = true;
        for (String keep : KEEP) {
            if (texture.contains(keep)) {
                trim = false;
                break;
            }
        }
        for (String only : TRIM_ONLY) {
            if (texture.contains(only)) {
                trim = true;
                break;
            }
        }

        int length = source.length;
        int height = length / width;
        boolean changed = false;
        boolean[] seen = new boolean[length];
        int[] stack = new int[length];
        int[] region = new int[length];

        for (int start = 0; start < length; start++) {
            if (seen[start] || !gold(source[start], trim)) continue;
            int depth = 0;
            int count = 0;
            boolean glass = false;
            stack[depth++] = start;
            seen[start] = true;

            while (depth > 0) {
                int index = stack[--depth];
                region[count++] = index;
                int x = index % width;
                int y = index / width;
                for (int side = 0; side < 4; side++) {
                    int nx = x + (side == 0 ? 1 : (side == 1 ? -1 : 0));
                    int ny = y + (side == 2 ? 1 : (side == 3 ? -1 : 0));
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height || ny / width != y / width) continue;
                    int neighbor = ny * width + nx;
                    if (alpha(source[neighbor]) == 0) continue;
                    if (contains(GLASS_TONES, rgb(source[neighbor]))) glass = true;
                    if (!seen[neighbor] && gold(source[neighbor], trim)) {
                        seen[neighbor] = true;
                        stack[depth++] = neighbor;
                    }
                }
            }

            int[][] ramp = glass ? ICON : TRIM;
            for (int index = 0; index < count; index++) {
                int pixel = region[index];
                target[pixel] = withRgb(source[pixel], ramp(ramp, luminance(rgb(source[pixel]))));
            }
            changed = true;
        }

        for (int index = 0; index < length; index++) {
            int pixel = source[index];
            if (alpha(pixel) == 0) continue;
            int tone = tone(rgb(pixel));
            if (tone >= 0) {
                target[index] = withRgb(pixel, tone);
                changed = true;
            } else if (warmGlass(rgb(pixel), trim)) {
                int color = rgb(pixel);
                int brightness = Math.max(color >> 16 & 0xFF, Math.max(color >> 8 & 0xFF, color & 0xFF));
                target[index] = withRgb(pixel, ramp(GLASS, Math.min(1000, brightness * 1000 / 77)));
                changed = true;
            }
        }
        return changed;
    }

    private static boolean gold(int pixel, boolean trim) {
        if (alpha(pixel) == 0) return false;
        int color = rgb(pixel);
        if (!trim) return contains(BASIC, color);
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        int max = Math.max(red, Math.max(green, blue));
        int min = Math.min(red, Math.min(green, blue));
        if (max < 77 || red <= blue + 12 || max == 0 || (max - min) * 100 < max * 12) return false;
        float hue = hue(red, green, blue);
        return hue >= 0.07F && hue <= 0.16F;
    }

    private static boolean warmGlass(int color, boolean trim) {
        if (!trim) return contains(BASIC_GLASS, color);
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        int max = Math.max(red, Math.max(green, blue));
        if (max >= 77 || red <= blue + 6) return false;
        float hue = hue(red, green, blue);
        return hue >= 0.05F && hue <= 0.17F;
    }

    private static int tone(int color) {
        for (int[] pair : TONES) {
            if (pair[0] == color) return pair[1];
        }
        return -1;
    }

    private static float hue(int red, int green, int blue) {
        int max = Math.max(red, Math.max(green, blue));
        int min = Math.min(red, Math.min(green, blue));
        if (max == min) return 0.0F;
        float span = max - min;
        float value;
        if (max == red) value = (green - blue) / span % 6.0F;
        else if (max == green) value = (blue - red) / span + 2.0F;
        else value = (red - green) / span + 4.0F;
        value /= 6.0F;
        return value < 0.0F ? value + 1.0F : value;
    }

    private static boolean contains(int[] values, int wanted) {
        for (int value : values) if (value == wanted) return true;
        return false;
    }

    private static int luminance(int color) {
        return (int) Math.round((0.2126 * (color >> 16 & 0xFF)
                + 0.7152 * (color >> 8 & 0xFF)
                + 0.0722 * (color & 0xFF)) / 255.0 * 1000.0);
    }

    private static int ramp(int[][] stops, int value) {
        for (int index = 1; index < stops.length; index++) {
            if (value <= stops[index][0]) {
                int from = stops[index - 1][0];
                int to = stops[index][0];
                return SccDesigns.lerp(stops[index - 1][1], stops[index][1],
                        to > from ? (double) (value - from) / (to - from) : 0.0);
            }
        }
        return stops[stops.length - 1][1];
    }

    private static int alpha(int pixel) {
        return pixel >>> 24 & 0xFF;
    }

    private static int rgb(int pixel) {
        return (pixel & 0xFF) << 16 | pixel & 0xFF00 | pixel >> 16 & 0xFF;
    }

    private static int withRgb(int pixel, int color) {
        return pixel & 0xFF000000 | (color & 0xFF) << 16 | color & 0xFF00 | color >> 16 & 0xFF;
    }
}
