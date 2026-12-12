package de.scc.calculator.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteTicker;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceMetadata;
import org.jetbrains.annotations.Nullable;

/**
 * Sprite contents for one design variant. Ported from the original
 * {@code DesignSpriteContents}; the ticker only advances while the design is
 * visible in the current world.
 */
final class DesignSpriteContents extends SpriteContents {

    private final String design;

    DesignSpriteContents(ResourceLocation name, FrameSize frame, NativeImage image,
                         ResourceMetadata metadata, String design) {
        super(name, frame, image, metadata);
        this.design = design;
    }

    @Nullable
    @Override
    public SpriteTicker createTicker() {
        if (this.getUniqueFrames().limit(2L).count() < 2L || !this.name().getPath().contains("/block/")) {
            return null;
        }
        return new SpriteTicker() {
            @Nullable
            private SpriteTicker inner;

            @Override
            public void tickAndUpload(int x, int y) {
                if (!BlockDesignClient.animates(DesignSpriteContents.this.design)) {
                    return;
                }
                if (this.inner == null) {
                    this.inner = DesignSpriteContents.super.createTicker();
                }
                if (this.inner != null) {
                    this.inner.tickAndUpload(x, y);
                }
            }

            @Override
            public void close() {
                if (this.inner != null) {
                    this.inner.close();
                }
            }
        };
    }
}
