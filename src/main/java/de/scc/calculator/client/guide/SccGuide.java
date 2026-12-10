package de.scc.calculator.client.guide;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Public add-on API for the in-game guide, ported from SCC 1.6.5.
 *
 * <p>Port note: the original lives in {@code de.scc.calculator.api}, but every
 * member it exposes is client-only ({@link Guide}, {@link GuideScreen},
 * {@code Minecraft}), so it moved to the client guide package to keep the
 * common source tree free of client classes. The four public members and their
 * behaviour are unchanged.</p>
 */
public final class SccGuide {
    private SccGuide() { }

    public static void addChapter(String id, Supplier<ItemStack> icon, String title, Consumer<Guide.Page> page) {
        Guide.addChapter(id, icon, title, page);
    }

    public static void addChapter(String id, Supplier<Guide.Chapter> chapter) {
        Guide.addChapter(id, chapter);
    }

    public static void refresh() {
        Guide.invalidate();
    }

    public static void open(String chapter) {
        Minecraft.getInstance().setScreen(new GuideScreen(null).at(chapter));
    }
}
