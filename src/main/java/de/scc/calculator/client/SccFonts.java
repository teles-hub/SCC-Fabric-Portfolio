package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Function;

/**
 * Faithful port of the original {@code SccFonts}: resolves the configured SCC
 * font (minecraft, unifont, atkinson, oxanium, jetbrains_mono, press_start,
 * orbitron) per GUI scale through the vanilla font provider, falling back to
 * the Minecraft font when the client internals are unavailable.
 */
public final class SccFonts {
    public static final String MINECRAFT = "minecraft";
    public static final String UNIFONT = "unifont";
    private static final List<String> IDS = List.of(
            "minecraft", "unifont", "atkinson", "oxanium", "jetbrains_mono", "press_start", "orbitron");
    private static final int MAX_SCALE = 6;
    private static final ResourceLocation[][] LOCATIONS = new ResourceLocation[IDS.size()][MAX_SCALE];
    private static final ResourceLocation UNIFORM = ResourceLocation.withDefaultNamespace("uniform");
    private static final ResourceLocation NONE = ResourceLocation.fromNamespaceAndPath("scc", "none");
    @Nullable
    private static Font font;
    @Nullable
    private static Function<ResourceLocation, FontSet> base;
    private static boolean failed;
    @Nullable
    private static String lastChoice;
    private static int choice;

    private SccFonts() {
    }

    public static List<String> ids() {
        return IDS;
    }

    public static String current() {
        String selected = SccConfig.get().font;
        return IDS.contains(selected) ? selected : MINECRAFT;
    }

    public static void select(String id) {
        SccConfig.get().font = IDS.contains(id) ? id : MINECRAFT;
        SccConfig.save();
    }

    public static ResourceLocation location(String id) {
        int index = IDS.indexOf(id);
        return LOCATIONS[Math.max(0, index)][scaleIndex()];
    }

    public static Font font() {
        Minecraft minecraft = Minecraft.getInstance();
        if (font != null) return font;
        if (failed) return minecraft.font;
        base = baseFonts(minecraft.font);
        if (base == null) {
            failed = true;
            return minecraft.font;
        }
        font = new Font(SccFonts::fontSet, false);
        return font;
    }

    private static FontSet fontSet(ResourceLocation id) {
        Function<ResourceLocation, FontSet> fonts = base;
        if (!Style.DEFAULT_FONT.equals(id)) return fonts.apply(id);
        ResourceLocation mapped = mapped();
        if (mapped == Style.DEFAULT_FONT) return fonts.apply(id);
        FontSet set = fonts.apply(mapped);
        return set == fonts.apply(NONE) ? fonts.apply(id) : set;
    }

    private static ResourceLocation mapped() {
        String selected = SccConfig.get().font;
        if (!selected.equals(lastChoice)) {
            lastChoice = selected;
            choice = Math.max(0, IDS.indexOf(selected));
        }
        return LOCATIONS[choice][scaleIndex()];
    }

    private static int scaleIndex() {
        Minecraft minecraft = Minecraft.getInstance();
        int scale = minecraft.getWindow() == null ? 1 : (int) Math.round(minecraft.getWindow().getGuiScale());
        return Math.max(0, Math.min(MAX_SCALE, scale) - 1);
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static Function<ResourceLocation, FontSet> baseFonts(Font vanilla) {
        try {
            Field field = Font.class.getDeclaredField("fonts");
            field.setAccessible(true);
            return (Function<ResourceLocation, FontSet>) field.get(vanilla);
        } catch (Throwable missingField) {
            try {
                Method method = Font.class.getDeclaredMethod("getFontSet", ResourceLocation.class);
                method.setAccessible(true);
                return id -> {
                    try {
                        return (FontSet) method.invoke(vanilla, id);
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException(error);
                    }
                };
            } catch (Throwable missingMethod) {
                SuperCoolCalculator.LOGGER.warn(
                        "[SCC] font choice unavailable, using the Minecraft font: {}", missingMethod.toString());
                return null;
            }
        }
    }

    static {
        for (int idIndex = 0; idIndex < IDS.size(); idIndex++) {
            for (int scale = 0; scale < MAX_SCALE; scale++) {
                String id = IDS.get(idIndex);
                LOCATIONS[idIndex][scale] = switch (id) {
                    case MINECRAFT -> Style.DEFAULT_FONT;
                    case UNIFONT -> UNIFORM;
                    default -> ResourceLocation.fromNamespaceAndPath("scc", id + "/" + (scale + 1));
                };
            }
        }
    }
}
