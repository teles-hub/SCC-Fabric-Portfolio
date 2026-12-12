package de.scc.calculator.mixin.client;

import de.scc.calculator.client.SccTooltipColors;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric replacement for the original's {@code RenderTooltipEvent.Color}
 * handler (see {@link SccTooltipColors}).
 *
 * <p>The only caller of {@code TooltipRenderUtil.renderTooltipBackground} in
 * 1.21.1 is {@code GuiGraphics}, so canceling at HEAD here recolors every
 * tooltip exactly like the NeoForge event did, and only while an SCC screen is
 * open. When no SCC screen is open the injection does nothing and vanilla
 * drawing is untouched.</p>
 */
@Environment(EnvType.CLIENT)
@Mixin(TooltipRenderUtil.class)
public abstract class SccTooltipColorsMixin {

    @Inject(method = "renderTooltipBackground", at = @At("HEAD"), cancellable = true)
    private static void scc$recolorTooltip(GuiGraphics graphics, int x, int y, int width, int height, int z,
                                           CallbackInfo callback) {
        if (SccTooltipColors.isActive()) {
            SccTooltipColors.renderBackground(graphics, x, y, width, height, z);
            callback.cancel();
        }
    }
}
