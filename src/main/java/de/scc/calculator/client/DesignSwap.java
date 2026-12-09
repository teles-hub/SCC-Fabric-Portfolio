package de.scc.calculator.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import de.scc.calculator.SccLog;
import de.scc.calculator.mixin.client.SpriteContentsAccessor;
import de.scc.calculator.mixin.client.TextureAtlasAccessor;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Swaps the stitched block-atlas pixels for the selected design without a
 * resource reload, ported from the original {@code DesignSwap}.
 *
 * <p>The atlas sprite map is read through {@link TextureAtlasAccessor}; the
 * per-mip NativeImages of a sprite come from {@link SpriteContentsAccessor}.
 * Both accessors are new mixins (see the integration note). Everything degrades
 * to a no-op when the atlas has no design variants or the mixins are absent.</p>
 */
public final class DesignSwap {

    private static final Map<ResourceLocation, Atlas> ATLASES = new HashMap<>();
    private static final Map<SpriteContents, NativeImage[]> BACKUP = new IdentityHashMap<>();
    private static final Map<SpriteContents, String> SHOWN = new IdentityHashMap<>();
    private static String applied = "dark";

    private DesignSwap() {
    }

    public static String applied() {
        return applied;
    }

    static boolean canShow(String design) {
        return "dark".equals(design) || BlockDesignClient.loaded().contains(design);
    }

    /** Called by the atlas mixin after every successful stitch/upload. */
    public static void stitched(TextureAtlas atlas) {
        Atlas previous = ATLASES.remove(atlas.location());
        if (previous != null) {
            for (Entry entry : previous.entries()) {
                SHOWN.remove(entry.sprite().contents());
                NativeImage[] backup = BACKUP.remove(entry.sprite().contents());
                if (backup != null) {
                    for (NativeImage image : backup) {
                        image.close();
                    }
                }
            }
        }
        if (!(atlas instanceof TextureAtlasAccessor accessor)) {
            return;
        }
        Map<String, Map<String, TextureAtlasSprite>> variants = new HashMap<>();
        List<TextureAtlasSprite> bases = new ArrayList<>();
        for (TextureAtlasSprite sprite : accessor.scc_getTextures().values()) {
            ResourceLocation name = sprite.contents().name();
            if (!SccDesigns.designed(name.getNamespace())) {
                continue;
            }
            String path = name.getPath();
            if (path.startsWith("sccd/")) {
                int slash = path.indexOf('/', "sccd/".length());
                if (slash >= 0) {
                    variants.computeIfAbsent(name.getNamespace() + ":" + path.substring(slash + 1),
                                    key -> new HashMap<>())
                            .put(path.substring("sccd/".length(), slash), sprite);
                }
            } else {
                bases.add(sprite);
            }
        }
        if (variants.isEmpty()) {
            return;
        }
        List<Entry> entries = new ArrayList<>();
        for (TextureAtlasSprite base : bases) {
            Map<String, TextureAtlasSprite> map = variants.get(base.contents().name().toString());
            if (map != null) {
                entries.add(new Entry(base, Map.copyOf(map)));
            }
        }
        ATLASES.put(atlas.location(), new Atlas(atlas, entries));
        String current = SccDesigns.current();
        swap(atlas, entries, current);
        applied = current;
        SccDesigns.fireChanged(current);
    }

    static int apply(String design) {
        long start = System.nanoTime();
        int total = 0;
        for (Atlas atlas : ATLASES.values()) {
            total += swap(atlas.atlas(), atlas.entries(), design);
        }
        applied = design;
        SccDesigns.fireChanged(design);
        SccLog.info("theme", String.format(Locale.ROOT,
                "Design %s ohne Neuladen: %d Sprites in %.1f ms",
                design, total, (System.nanoTime() - start) / 1_000_000.0));
        return total;
    }

    private static int swap(TextureAtlas atlas, List<Entry> entries, String design) {
        RenderSystem.assertOnRenderThread();
        atlas.bind();
        List<String> chain = sourceChain(design);
        int swapped = 0;
        Iterator<Entry> iterator = entries.iterator();
        while (true) {
            Entry entry;
            SpriteContents contents;
            while (true) {
                if (!iterator.hasNext()) {
                    return swapped;
                }
                entry = iterator.next();
                contents = entry.sprite().contents();
                String shown = null;
                TextureAtlasSprite variant = null;
                for (String candidate : chain) {
                    variant = entry.variants().get(candidate);
                    if (variant != null) {
                        shown = candidate;
                        break;
                    }
                }
                String previous = SHOWN.get(contents);
                if (!Objects.equals(previous, shown)) {
                    NativeImage[] byMipLevel = mipLevels(contents);
                    if (variant == null) {
                        NativeImage[] backup = BACKUP.get(contents);
                        if (backup != null && copy(backup, byMipLevel)) {
                            SHOWN.remove(contents);
                            break;
                        }
                    } else if (fits(contents, variant.contents())) {
                        if (!BACKUP.containsKey(contents)) {
                            NativeImage[] copies = new NativeImage[byMipLevel.length];
                            for (int index = 0; index < copies.length; index++) {
                                NativeImage source = byMipLevel[index];
                                copies[index] = new NativeImage(source.format(),
                                        source.getWidth(), source.getHeight(), false);
                                copies[index].copyFrom(source);
                            }
                            BACKUP.put(contents, copies);
                        }
                        copy(mipLevels(variant.contents()), byMipLevel);
                        SHOWN.put(contents, shown);
                        break;
                    }
                }
            }
            contents.uploadFirstFrame(entry.sprite().getX(), entry.sprite().getY());
            swapped++;
        }
    }

    private static NativeImage[] mipLevels(SpriteContents contents) {
        return ((SpriteContentsAccessor) (Object) contents).scc_byMipLevel();
    }

    private static List<String> sourceChain(String design) {
        if ("dark".equals(design)) {
            return List.of();
        }
        return !SccDesigns.darkBase(design) && !"light".equals(design)
                ? List.of(design, "light")
                : List.of(design);
    }

    private static boolean fits(SpriteContents target, SpriteContents source) {
        NativeImage[] targetLevels = mipLevels(target);
        NativeImage[] sourceLevels = mipLevels(source);
        if (targetLevels.length != sourceLevels.length) {
            return false;
        }
        for (int level = 0; level < targetLevels.length; level++) {
            NativeImage targetImage = targetLevels[level];
            NativeImage sourceImage = sourceLevels[level];
            if (targetImage.getWidth() != sourceImage.getWidth()
                    || targetImage.getHeight() != sourceImage.getHeight()
                    || targetImage.format() != sourceImage.format()) {
                return false;
            }
        }
        return true;
    }

    private static boolean copy(NativeImage[] source, NativeImage[] target) {
        if (source.length != target.length) {
            return false;
        }
        for (int level = 0; level < source.length; level++) {
            target[level].copyFrom(source[level]);
        }
        return true;
    }

    public static String stats() {
        int entries = 0;
        for (Atlas atlas : ATLASES.values()) {
            entries += atlas.entries().size();
        }
        return applied + ": " + SHOWN.size() + " of " + entries + " sprites swapped, "
                + ATLASES.size() + " atlases";
    }

    @Nullable
    static String shown(SpriteContents contents) {
        return SHOWN.get(contents);
    }

    private record Atlas(TextureAtlas atlas, List<Entry> entries) {
    }

    private record Entry(TextureAtlasSprite sprite, Map<String, TextureAtlasSprite> variants) {
    }
}
