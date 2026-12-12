package de.scc.calculator.client.renderer;

import de.scc.calculator.client.BlockDesignClient;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Baked-model wrapper that swaps block-atlas sprites for the design painted at
 * one block position. Created on the chunk-compilation thread by
 * {@code BlockDesignRenderMixin}; quads without a design variant pass through
 * untouched, and UVs are remapped proportionally into the variant sprite.
 */
public final class DesignBakedModel implements BakedModel {
    /** DefaultVertexFormat.BLOCK: 8 ints per vertex (pos, uv, color, light). */
    private static final int VERTEX_STRIDE = 8;
    private static final int U_OFFSET = 4;
    private static final int V_OFFSET = 5;

    private final BakedModel delegate;
    private final String design;

    public DesignBakedModel(BakedModel delegate, String design) {
        this.delegate = delegate;
        this.design = design;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random) {
        List<BakedQuad> quads = this.delegate.getQuads(state, side, random);
        if (quads.isEmpty()) return quads;
        List<BakedQuad> remapped = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) {
            TextureAtlasSprite original = quad.getSprite();
            TextureAtlasSprite variant = BlockDesignClient.remap(this.design, original);
            remapped.add(variant == original ? quad : remap(quad, original, variant));
        }
        return remapped;
    }

    private static BakedQuad remap(BakedQuad quad, TextureAtlasSprite from, TextureAtlasSprite to) {
        int[] vertexData = quad.getVertices().clone();
        for (int vertex = 0; vertex < 4; vertex++) {
            int base = vertex * VERTEX_STRIDE;
            int u = base + U_OFFSET;
            int v = base + V_OFFSET;
            vertexData[u] = Float.floatToRawIntBits(map(
                    Float.intBitsToFloat(vertexData[u]), from.getU0(), from.getU1(), to.getU0(), to.getU1()));
            vertexData[v] = Float.floatToRawIntBits(map(
                    Float.intBitsToFloat(vertexData[v]), from.getV0(), from.getV1(), to.getV0(), to.getV1()));
        }
        return new BakedQuad(vertexData, quad.getTintIndex(), quad.getDirection(), to, quad.isShade());
    }

    private static float map(float value, float fromMin, float fromMax, float toMin, float toMax) {
        if (fromMax == fromMin) return value;
        return toMin + (value - fromMin) * (toMax - toMin) / (fromMax - fromMin);
    }

    @Override public boolean useAmbientOcclusion() { return this.delegate.useAmbientOcclusion(); }
    @Override public boolean isGui3d() { return this.delegate.isGui3d(); }
    @Override public boolean usesBlockLight() { return this.delegate.usesBlockLight(); }
    @Override public boolean isCustomRenderer() { return this.delegate.isCustomRenderer(); }
    @Override public TextureAtlasSprite getParticleIcon() { return this.delegate.getParticleIcon(); }
    @Override public ItemOverrides getOverrides() { return this.delegate.getOverrides(); }
    @Override public ItemTransforms getTransforms() { return this.delegate.getTransforms(); }
}
