package de.scc.calculator.mixin.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * Exposes the stitched sprite map of a block atlas. Vanilla has no public
 * iterator; the NeoForge original used its patched {@code getTextures()}.
 */
@Environment(EnvType.CLIENT)
@Mixin(TextureAtlas.class)
public interface TextureAtlasAccessor {

    @Accessor("texturesByName")
    Map<ResourceLocation, TextureAtlasSprite> scc_getTextures();
}
