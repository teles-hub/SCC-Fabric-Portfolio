package de.scc.calculator.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.client.SccGuiModels;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Uses the original flat GUI sprite when SCC items are drawn in a screen. */
@Environment(EnvType.CLIENT)
@Mixin(ItemRenderer.class)
public abstract class ItemRendererGuiModelMixin {

    @ModifyVariable(
            method = "render",
            at = @At("HEAD"),
            argsOnly = true,
            // Non-static target: slot 0 is ItemRenderer itself, BakedModel is slot 8.
            index = 8
    )
    private BakedModel scc$guiSprite(
            BakedModel model,
            ItemStack stack,
            ItemDisplayContext context,
            boolean bl,
            PoseStack poseStack,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (context != ItemDisplayContext.GUI) return model;
        BakedModel sprite = SccGuiModels.guiModel(model);
        if (sprite != model) return sprite;
        return SccGuiModels.guiModelForItem(stack, model);
    }
}
