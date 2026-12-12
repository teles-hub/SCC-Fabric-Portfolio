package de.scc.calculator.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the per-mip NativeImages needed by {@code DesignSwap}. */
@Environment(EnvType.CLIENT)
@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {

    @Accessor("byMipLevel")
    NativeImage[] scc_byMipLevel();
}
