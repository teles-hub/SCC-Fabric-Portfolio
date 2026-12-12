package de.scc.calculator.mixin.client;

import de.scc.calculator.SccLog;
import de.scc.calculator.client.BlockDesignClient;
import de.scc.calculator.client.DesignSwap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces NeoForge's {@code TextureAtlasStitchedEvent}: runs the SCC atlas
 * accounting and the design pixel swap right after the atlas upload.
 */
@Environment(EnvType.CLIENT)
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {

    @Inject(method = "upload", at = @At("TAIL"))
    private void scc$afterUpload(SpriteLoader.Preparations preparations, CallbackInfo callback) {
        TextureAtlas atlas = (TextureAtlas) (Object) this;
        try {
            BlockDesignClient.onAtlasStitched(atlas);
        } catch (RuntimeException error) {
            SccLog.caught("theme", "Blockdesigns: Atlas " + atlas.location() + " nicht ausgewertet", error);
        }
        try {
            DesignSwap.stitched(atlas);
        } catch (RuntimeException error) {
            SccLog.caught("theme", "Design: F7-Design nicht in " + atlas.location() + " geschrieben", error);
        }
    }
}
