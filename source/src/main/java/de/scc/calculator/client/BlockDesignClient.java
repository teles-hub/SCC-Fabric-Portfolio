package de.scc.calculator.client;

import com.mojang.blaze3d.systems.RenderSystem;
import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.mixin.client.TextureAtlasAccessor;
import de.scc.calculator.network.BlockDesigns;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client cache of the Design Brush marks, ported from the original
 * {@code BlockDesignClient}.
 *
 * <p>Data flow: {@link BlockDesigns} synchronizes the per-chunk attachment and
 * this class receives it through {@link BlockDesigns#clientSink}. The cache is
 * keyed by chunk and feeds {@link #remap(String, TextureAtlasSprite)}, the
 * per-block sprite remapping. No mixins are used here: the chunk load/unload,
 * logout and tick wiring is done with Fabric client events, and the chunk the
 * player looks at is re-published every ten ticks so a freshly painted block
 * updates without a chunk reload.</p>
 *
 * <p>The atlas side is wired: {@link DesignSwap} enumerates the stitched
 * sprites through {@code TextureAtlasAccessor} and swaps the pixels from
 * {@code TextureAtlasMixin}; this class accounts the block atlas in
 * {@link #onAtlasStitched(TextureAtlas)}. The block side is wired through
 * {@code BlockDesignRenderMixin}, which captures the position during chunk
 * compilation and wraps the model in {@code DesignBakedModel} so {@link #remap}
 * runs per position; a changed design re-dirties the section in {@link #onSync}.</p>
 */
public final class BlockDesignClient {

    private static final Map<Long, Map<Long, BlockDesigns.Mark>> CHUNKS = new ConcurrentHashMap<>();
    private static volatile Set<String> loaded = Set.of();
    private static volatile Set<String> visible = Set.of();
    private static volatile boolean visibleDirty;
    private static final Set<String> told = ConcurrentHashMap.newKeySet();
    static final int ATLAS_LIMIT = 16384;
    private static final long DEFAULT_DESIGN_AREA = 260000L;
    private static volatile long designArea;
    private static final Map<String, Map<TextureAtlasSprite, TextureAtlasSprite>> REMAP = new ConcurrentHashMap<>();
    private static boolean initialized;
    private static int ticks;

    private BlockDesignClient() {
    }

    /** Registers the sink and the Fabric client events. Call once from client init. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        BlockDesigns.clientSink = BlockDesignClient::onSync;
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> publish(chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> forget(chunk.getPos()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            tick();
            if (++ticks % 10 == 0) publishLookedAtChunk(client);
        });
    }

    /** Reads the synchronized attachment of {@code chunk} and forwards it to the cache. */
    public static void publish(LevelChunk chunk) {
        BlockDesigns.publishClient(chunk);
    }

    /** Drops the cached marks of an unloaded chunk. */
    public static void forget(ChunkPos pos) {
        if (pos != null && CHUNKS.remove(pos.toLong()) != null) {
            visibleDirty = true;
        }
    }

    @Nullable
    public static String at(BlockPos pos, BlockState state) {
        if (CHUNKS.isEmpty()) return null;
        Map<Long, BlockDesigns.Mark> marks = CHUNKS.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        BlockDesigns.Mark mark = marks == null ? null : marks.get(pos.asLong());
        return mark != null && mark.matches(state) ? mark.design() : null;
    }

    @Nullable
    public static String designAt(BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? null : at(pos, minecraft.level.getBlockState(pos));
    }

    private static void onSync(ChunkPos pos, Map<Long, BlockDesigns.Mark> marks) {
        Minecraft minecraft = Minecraft.getInstance();
        Map<Long, BlockDesigns.Mark> previous = marks.isEmpty()
                ? CHUNKS.remove(pos.toLong())
                : CHUNKS.put(pos.toLong(), marks);
        Set<Long> dirty = new HashSet<>(marks.keySet());
        if (previous != null) {
            for (Map.Entry<Long, BlockDesigns.Mark> entry : previous.entrySet()) {
                if (!entry.getValue().equals(marks.get(entry.getKey()))) {
                    dirty.add(entry.getKey());
                } else {
                    dirty.remove(entry.getKey());
                }
            }
        }
        for (BlockDesigns.Mark mark : marks.values()) {
            need(mark.design());
            if (!visible.contains(mark.design())) {
                Set<String> next = new HashSet<>(visible);
                next.add(mark.design());
                visible = withBase(next);
            }
        }
        visibleDirty = true;
        if (minecraft.levelRenderer != null) {
            for (long packed : dirty) {
                int x = BlockPos.getX(packed);
                int y = BlockPos.getY(packed);
                int z = BlockPos.getZ(packed);
                minecraft.levelRenderer.setBlocksDirty(x, y, z, x, y, z);
            }
        }
    }

    /** Re-publishes the chunk under the crosshair so live painting is reflected without a reload. */
    private static void publishLookedAtChunk(Minecraft minecraft) {
        if (minecraft.level == null || !(minecraft.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = hit.getBlockPos();
        LevelChunk chunk = minecraft.level.getChunkSource()
                .getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false);
        if (chunk != null) publish(chunk);
    }

    private static void tick() {
        if (!visibleDirty) return;
        visibleDirty = false;
        Set<String> designs = new HashSet<>();
        for (Map<Long, BlockDesigns.Mark> marks : CHUNKS.values()) {
            for (BlockDesigns.Mark mark : marks.values()) {
                designs.add(mark.design());
            }
        }
        visible = withBase(designs);
    }

    private static void onLogout() {
        CHUNKS.clear();
        visibleDirty = true;
    }

    static Set<String> wanted() {
        List<String> configured = SccConfig.get().blockDesigns;
        return configured == null ? Set.of() : new LinkedHashSet<>(configured);
    }

    static Set<String> designsForAtlas() {
        return complete(chooseForAtlas());
    }

    static Set<String> complete(Set<String> designs) {
        LinkedHashSet<String> result = new LinkedHashSet<>(designs);
        String current = SccConfig.get().design;
        if (current != null && SccDesigns.ids().contains(current)) {
            result.add(current);
        }
        result.remove("dark");
        if (result.isEmpty()) {
            return result;
        }
        for (String design : List.copyOf(result)) {
            if (!SccDesigns.darkBase(design)) {
                result.add("light");
                break;
            }
        }
        result.add("dark");
        return result;
    }

    /**
     * Preload decision from the measured atlas baseline. The original
     * {@code preloadDesigns} toggle is not part of the ported config yet, so a
     * measured overflow only logs instead of turning preloading off.
     */
    private static Set<String> chooseForAtlas() {
        SccConfig config = SccConfig.get();
        int maxTexture;
        try {
            maxTexture = RenderSystem.maxSupportedTextureSize();
        } catch (Throwable error) {
            maxTexture = ATLAS_LIMIT;
        }
        long base = config.designAtlasBase;
        long area = designArea > 0L ? designArea : DEFAULT_DESIGN_AREA;
        long designsArea = area * (SccDesigns.ids().size() - 1);
        if (base < 0L) {
            if (maxTexture >= ATLAS_LIMIT) {
                return allDesigns();
            }
            SccLog.info("theme", "Blockdesigns: Grafikkarte erlaubt nur " + maxTexture
                    + " px - alle Designs erst nach einer Messung");
            return wanted();
        }
        long limit = Math.min(maxTexture, ATLAS_LIMIT);
        long capacity = limit * limit;
        if (base > capacity) {
            capacity = (long) maxTexture * maxTexture;
        }
        if ((base + designsArea) * 115L / 100L > capacity) {
            SccLog.warn("theme", String.format(Locale.ROOT,
                    "Blockdesigns: alle Designs passen nicht in den Block-Atlas (%d + %d Pixel, Grenze %d) - nur benutzte Designs werden geladen",
                    base, designsArea, limit));
            return wanted();
        }
        return allDesigns();
    }

    private static Set<String> allDesigns() {
        return new LinkedHashSet<>(SccDesigns.ids());
    }

    public static void need(@Nullable String design) {
        if (design == null || design.isEmpty() || !SccDesigns.ids().contains(design)) return;
        SccConfig config = SccConfig.get();
        if (config.blockDesigns == null) {
            config.blockDesigns = new ArrayList<>();
        }
        if (!config.blockDesigns.contains(design)) {
            config.blockDesigns.add(design);
            SccConfig.save();
        }
        if (!ready(design) && told.add("log:" + design)) {
            SccLog.info("theme", "Blockdesign " + design
                    + " noch nicht im Atlas - zeigt sich nach dem naechsten Neuladen");
        }
    }

    static void tellIfMissing(String design) {
        if (design == null || design.isEmpty() || ready(design) || !told.add(design)) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("scc.brush.notLoaded")
                            .withStyle(net.minecraft.ChatFormatting.GRAY), false);
        }
    }

    public static boolean ready(String design) {
        return loaded.contains(design) || "dark".equals(design) && loaded.isEmpty();
    }

    static Set<String> loaded() {
        return loaded;
    }

    static boolean animates(String design) {
        return visible.contains(design);
    }

    private static Set<String> withBase(Set<String> designs) {
        Set<String> result = new HashSet<>(designs);
        for (String design : designs) {
            result.add(SccDesigns.darkBase(design) ? "dark" : "light");
        }
        return Set.copyOf(result);
    }

    /**
     * Remaps a block-atlas sprite to the {@code sccd/<design>/...} variant.
     * The variant lookup itself is the {@link SccThemeBridge#variant} hook.
     */
    public static TextureAtlasSprite remap(String design, TextureAtlasSprite sprite) {
        if (!loaded.contains(design)) return sprite;
        ResourceLocation name = sprite.contents().name();
        if (!SccDesigns.designed(name.getNamespace()) || name.getPath().startsWith("sccd/")) {
            return sprite;
        }
        return REMAP.computeIfAbsent(design, key -> new ConcurrentHashMap<>())
                .computeIfAbsent(sprite, key -> {
                    if (!key.atlasLocation().equals(TextureAtlas.LOCATION_BLOCKS)) return key;
                    for (String candidate : chain(design)) {
                        TextureAtlasSprite variant = SccThemeBridge.variant(candidate, name);
                        if (variant != null) return variant;
                    }
                    return key;
                });
    }

    static List<String> chain(String design) {
        if ("dark".equals(design)) return List.of(design);
        return !SccDesigns.darkBase(design) && !"light".equals(design)
                ? List.of(design, "light", "dark")
                : List.of(design, "dark");
    }

    /**
     * Atlas accounting after a stitch/upload: refreshes the loaded design set,
     * measures the design area and records the non-design atlas baseline used
     * by the preload decision.
     */
    public static void onAtlasStitched(TextureAtlas atlas) {
        if (!TextureAtlas.LOCATION_BLOCKS.equals(atlas.location())) return;
        Map<ResourceLocation, TextureAtlasSprite> textures = textures(atlas);
        loaded = DesignSpriteSource.lastRun;
        REMAP.clear();
        told.clear();
        long basePixels = 0L;
        long designPixels = 0L;
        for (TextureAtlasSprite sprite : textures.values()) {
            long pixels = (long) sprite.contents().width() * sprite.contents().height();
            if (sprite.contents() instanceof DesignSpriteContents) {
                designPixels += pixels;
            } else {
                basePixels += pixels;
            }
        }
        if (!loaded.isEmpty() && designPixels > 0L) {
            designArea = designPixels / loaded.size();
        }
        SccConfig config = SccConfig.get();
        if (config.designAtlasBase != basePixels) {
            config.designAtlasBase = basePixels;
            SccConfig.save();
        }
        int[] size = atlasSize(textures);
        int width = size[0];
        int height = size[1];
        int mipLevels = Minecraft.getInstance().options.mipmapLevels().get();
        double megabytes = (double) width * height * 4.0
                * (mipLevels > 0 ? 1.3333333333333333 : 1.0) / 1048576.0;
        SccLog.info("theme", String.format(Locale.ROOT,
                "Blockdesigns im Atlas: %s (F7 %s) - %d Sprites, %d Pixel (%.1f MB), "
                        + "Umfaerben %.0f ms, %d Dateien dekodiert, Atlas %dx%d (%.0f MB Grafikspeicher "
                        + "mit Mipmaps), Flaeche Designs %d / Rest %d px",
                loaded, config.design, DesignSpriteSource.sprites.get(), DesignSpriteSource.pixels.get(),
                DesignSpriteSource.pixels.get() * 4L / 1048576.0,
                DesignSpriteSource.nanos.get() / 1000000.0, DesignSpriteSource.decoded.get(),
                width, height, megabytes, designPixels, basePixels));
        if (Math.max(width, height) > ATLAS_LIMIT) {
            SccLog.warn("theme", "Block-Atlas " + width + "x" + height
                    + " ist groesser als 16384 - aeltere Grafikkarten koennen ihn nicht laden");
        }
        visibleDirty = true;
    }

    private static Map<ResourceLocation, TextureAtlasSprite> textures(TextureAtlas atlas) {
        return ((TextureAtlasAccessor) (Object) atlas).scc_getTextures();
    }

    private static int[] atlasSize(Map<ResourceLocation, TextureAtlasSprite> textures) {
        int width = 1;
        int height = 1;
        for (TextureAtlasSprite sprite : textures.values()) {
            width = Math.max(width, sprite.getX() + sprite.contents().width());
            height = Math.max(height, sprite.getY() + sprite.contents().height());
        }
        return new int[]{Mth.smallestEncompassingPowerOfTwo(width),
                Mth.smallestEncompassingPowerOfTwo(height)};
    }

    public static int count() {
        int total = 0;
        for (Map<Long, BlockDesigns.Mark> marks : CHUNKS.values()) {
            total += marks.size();
        }
        return total;
    }
}
