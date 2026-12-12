package de.scc.calculator.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import de.scc.calculator.SccLog;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sprite source that generates the {@code sccd/<design>/...} block textures,
 * ported from the original {@code DesignSpriteSource}.
 *
 * <p>Resource packs come from the Fabric mod container instead of NeoForge's
 * {@code ModList/IModFile}. The original used {@code SpriteResourceLoader} with
 * a NeoForge metadata callback; here the PNG and its {@code .mcmeta} are read
 * directly and the frame size is derived from the animation metadata.
 * {@code ClassicDesign} is not ported, so the classic design uses the palette
 * path and the special classic pixel mapping is skipped.</p>
 */
public final class DesignSpriteSource implements SpriteSource {

    public static final MapCodec<DesignSpriteSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(Codec.STRING.optionalFieldOf("dir", "block").forGetter(source -> source.dir))
                    .apply(instance, DesignSpriteSource::new));
    public static final SpriteSourceType TYPE = new SpriteSourceType(CODEC);
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("scc", "block_designs");
    static final String PREFIX = "sccd/";
    static volatile Set<String> lastRun = Set.of();
    static final AtomicInteger sprites = new AtomicInteger();
    static final AtomicLong pixels = new AtomicLong();
    static final AtomicLong nanos = new AtomicLong();
    static final AtomicInteger decoded = new AtomicInteger();
    static final AtomicInteger FAILED = new AtomicInteger();
    static volatile long runStart;
    private final String dir;

    private DesignSpriteSource(String dir) {
        this.dir = dir;
    }

    @Override
    public SpriteSourceType type() {
        return TYPE;
    }

    @Override
    public void run(ResourceManager resourceManager, Output output) {
        boolean block = "block".equals(this.dir);
        if (block) {
            sprites.set(0);
            pixels.set(0L);
            nanos.set(0L);
            decoded.set(0);
            runStart = System.nanoTime();
        }
        LinkedHashSet<String> designs = new LinkedHashSet<>(BlockDesignClient.designsForAtlas());
        designs.removeIf(design -> !SccDesigns.ids().contains(design));
        if (block) {
            lastRun = Collections.unmodifiableSet(designs);
        }
        if (designs.isEmpty()) {
            return;
        }
        PackResources dark;
        PackResources light;
        try {
            PackResources[] packs = packs("scc", "resourcepacks/scc_light", "scc_designs");
            dark = packs[0];
            light = packs[1];
        } catch (RuntimeException error) {
            SccLog.caught("theme", "Blockdesigns: Texturen nicht gefunden", error);
            return;
        }
        this.runFor("scc", dark, light, designs, output);
        for (SccDesigns.AddonTextures addon : SccDesigns.addonTextures()) {
            try {
                PackResources[] packs = packs(addon.modId(), addon.lightRoot(),
                        "scc_designs_" + addon.namespace());
                this.runFor(addon.namespace(), packs[0], packs[1], designs, output);
            } catch (RuntimeException error) {
                SccLog.caught("theme", "Design-Texturen von " + addon.modId() + " nicht gefunden", error);
            }
        }
    }

    private void runFor(String namespace, PackResources dark, PackResources light,
                        Set<String> designs, Output output) {
        Map<PackResources, List<Base>> bases = new HashMap<>();
        Set<String> lightFiles = new HashSet<>();
        for (ResourceLocation id : this.textures(light, namespace)) {
            lightFiles.add(id.getPath());
        }
        for (String design : designs) {
            boolean darkBase = SccDesigns.darkBase(design);
            boolean classic = "classic".equals(design);
            boolean scc = "scc".equals(namespace);
            if (classic && !scc) {
                continue;
            }
            PackResources pack = darkBase ? dark : light;
            List<Base> entries = bases.computeIfAbsent(pack, key -> {
                List<Base> result = new ArrayList<>();
                for (ResourceLocation id : this.textures(key, namespace)) {
                    result.add(new Base(key, id));
                }
                return result;
            });
            SccDesigns.Design paletteDesign = SccDesigns.byId(design);
            // ClassicDesign is not ported: classic also uses the palette recolour.
            int[] palette = paletteDesign == null ? null : SccDesigns.palette(paletteDesign);
            boolean plain = "dark".equals(design) || "light".equals(design);
            for (Base base : entries) {
                String path = base.file.getPath();
                if (!"dark".equals(design) || lightFiles.contains(path)) {
                    ResourceLocation variantId = ResourceLocation.fromNamespaceAndPath(
                            namespace, PREFIX + design + "/" + this.spriteName(path));
                    base.users.incrementAndGet();
                    output.add(variantId, loader -> base.variant(variantId, design, palette, plain));
                }
            }
        }
    }

    private String spriteName(String path) {
        String prefix = this.dir.startsWith("gui/") ? "textures/" + this.dir + "/" : "textures/";
        return path.substring(prefix.length(), path.length() - 4);
    }

    private static PackResources[] packs(String modId, String lightRoot, String name) {
        ModContainer container = FabricLoader.getInstance().getModContainer(modId)
                .orElseThrow(() -> new IllegalStateException("missing mod " + modId));
        Path darkRoot = container.findPath("assets").map(Path::getParent)
                .orElseThrow(() -> new IllegalStateException("missing assets for " + modId));
        Path lightRootPath = container.findPath(lightRoot)
                .orElseThrow(() -> new IllegalStateException("missing " + lightRoot));
        return new PackResources[]{
                new PathPackResources(info(name + "_dark"), darkRoot),
                new PathPackResources(info(name + "_light"), lightRootPath)};
    }

    private static PackLocationInfo info(String name) {
        return new PackLocationInfo(name, Component.literal(name), PackSource.BUILT_IN, Optional.empty());
    }

    private List<ResourceLocation> textures(PackResources pack, String namespace) {
        List<ResourceLocation> textures = new ArrayList<>();
        pack.listResources(PackType.CLIENT_RESOURCES, namespace, "textures/" + this.dir, (id, resource) -> {
            if (id.getPath().endsWith(".png")) {
                textures.add(id);
            }
        });
        return textures;
    }

    private static final class Base {
        final PackResources pack;
        final ResourceLocation file;
        final AtomicInteger users = new AtomicInteger();
        private boolean loaded;
        private NativeImage image;
        private FrameSize frame;
        private ResourceMetadata metadata = ResourceMetadata.EMPTY;
        private int[] keyAt = new int[0];
        private byte[] keyIdx = new byte[0];
        private int[] keyAbgr = new int[0];

        Base(PackResources pack, ResourceLocation file) {
            this.pack = pack;
            this.file = file;
        }

        private synchronized boolean load() {
            if (this.loaded) {
                return this.image != null;
            }
            this.loaded = true;
            IoSupplier<InputStream> supplier = this.pack.getResource(PackType.CLIENT_RESOURCES, this.file);
            if (supplier == null) {
                return false;
            }
            try (InputStream stream = supplier.get()) {
                this.image = NativeImage.read(stream);
            } catch (IOException | RuntimeException error) {
                DesignSpriteSource.FAILED.incrementAndGet();
                SccLog.caught("theme", "Design-Textur " + this.file + " nicht lesbar", error);
                return false;
            }
            if (this.image == null) {
                return false;
            }
            this.metadata = this.readMetadata();
            this.frame = this.metadata.getSection(AnimationMetadataSection.SERIALIZER)
                    .map(section -> section.calculateFrameSize(
                            this.image.getWidth(), this.image.getHeight()))
                    .orElse(new FrameSize(this.image.getWidth(), this.image.getHeight()));
            DesignSpriteSource.decoded.incrementAndGet();
            long start = System.nanoTime();
            int[] rgba = this.image.getPixelsRGBA();
            int[] keys = SccDesigns.KEYS;
            int found = 0;
            int[] positions = new int[64];
            byte[] indices = new byte[64];
            for (int index = 0; index < rgba.length; index++) {
                int pixel = rgba[index];
                int swapped = (pixel & 0xFF) << 16 | pixel & 0xFF00 | pixel >> 16 & 0xFF;
                for (int key = 0; key < keys.length; key++) {
                    if (keys[key] == swapped) {
                        if (found == positions.length) {
                            positions = Arrays.copyOf(positions, found * 2);
                            indices = Arrays.copyOf(indices, found * 2);
                        }
                        positions[found] = index;
                        indices[found] = (byte) key;
                        found++;
                        break;
                    }
                }
            }
            this.keyAt = Arrays.copyOf(positions, found);
            this.keyIdx = Arrays.copyOf(indices, found);
            this.keyAbgr = new int[found];
            for (int index = 0; index < found; index++) {
                this.keyAbgr[index] = rgba[this.keyAt[index]];
            }
            DesignSpriteSource.nanos.addAndGet(System.nanoTime() - start);
            return true;
        }

        private ResourceMetadata readMetadata() {
            IoSupplier<InputStream> supplier = this.pack.getResource(
                    PackType.CLIENT_RESOURCES, this.file.withSuffix(".mcmeta"));
            if (supplier == null) {
                return ResourceMetadata.EMPTY;
            }
            try (InputStream stream = supplier.get()) {
                return ResourceMetadata.fromJsonStream(stream);
            } catch (IOException | RuntimeException error) {
                return ResourceMetadata.EMPTY;
            }
        }

        SpriteContents variant(ResourceLocation location, String design, int[] palette, boolean plain) {
            try {
                if (!this.load()) {
                    return null;
                }
                if (!plain && (palette == null || this.keyAt.length == 0)) {
                    return null;
                }
                long start = System.nanoTime();
                NativeImage image = new NativeImage(this.image.format(),
                        this.image.getWidth(), this.image.getHeight(), false);
                image.copyFrom(this.image);
                if (palette != null) {
                    int width = this.image.getWidth();
                    for (int index = 0; index < this.keyAt.length; index++) {
                        int color = palette[this.keyIdx[index]];
                        int pixel = this.keyAt[index];
                        image.setPixelRGBA(pixel % width, pixel / width,
                                this.keyAbgr[index] & 0xFF000000
                                        | (color & 0xFF) << 16 | color & 0xFF00 | color >> 16 & 0xFF);
                    }
                }
                DesignSpriteSource.nanos.addAndGet(System.nanoTime() - start);
                DesignSpriteSource.sprites.incrementAndGet();
                DesignSpriteSource.pixels.addAndGet((long) image.getWidth() * image.getHeight());
                return new DesignSpriteContents(location, this.frame, image, this.metadata, design);
            } catch (RuntimeException error) {
                if (DesignSpriteSource.FAILED.getAndIncrement() == 0) {
                    SccLog.caught("theme", "Design-Variante " + location
                            + " nicht angelegt (weitere nur gezaehlt)", error);
                }
                return null;
            } finally {
                if (this.users.decrementAndGet() == 0) {
                    this.release();
                }
            }
        }

        private synchronized void release() {
            if (this.image != null) {
                this.image.close();
            }
            this.image = null;
        }
    }
}
