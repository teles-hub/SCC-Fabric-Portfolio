package de.scc.calculator.mixin.client;

import de.scc.calculator.client.WirelessPoseClient;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric replacement for the NeoForge {@code RenderPlayerEvent.Pre} subscriber
 * in the original {@code WirelessPoseClient}.
 *
 * <p>Vanilla has no render-player event, so the arm pose is applied at the tail
 * of {@code PlayerRenderer#setModelProperties}: vanilla has just chosen the
 * item poses there and the render immediately follows, which matches the
 * effective order of the original event.</p>
 */
@Environment(EnvType.CLIENT)
@Mixin(PlayerRenderer.class)
public abstract class WirelessPoseRenderMixin {
    @Inject(method = "setModelProperties", at = @At("TAIL"))
    private void scc_wirelessPose(AbstractClientPlayer player, CallbackInfo info) {
        WirelessPoseClient.applyArmPose(player, ((PlayerRenderer) (Object) this).getModel());
    }
}
