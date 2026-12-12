package de.scc.calculator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.scc.calculator.network.WirelessPose;
import de.scc.calculator.registry.SccItems;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Renders the wireless terminal in a player's hand while its pose is active,
 * ported from SCC 1.7.1.
 *
 * <p>Only two adaptations were needed: the original {@code SccRegistry}
 * holders are {@link SccItems} here, and the pose bytes come from
 * {@link WirelessPose}. The layer is registered through Fabric's
 * {@link net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback}
 * by {@link WirelessPoseClient#register()}.</p>
 */
@Environment(EnvType.CLIENT)
public class WirelessPoseLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private final ItemInHandRenderer itemInHandRenderer;

    public WirelessPoseLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent,
                             ItemInHandRenderer itemInHandRenderer) {
        super(parent);
        this.itemInHandRenderer = itemInHandRenderer;
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                       float partialTicks, float ageInTicks, float netHeadYaw, float headPitch) {
        byte kind = WirelessPoseClient.kind(player.getUUID());
        if (kind == WirelessPose.NONE) return;
        Item item = kind == WirelessPose.CRAFTING
                ? SccItems.WIRELESS_CRAFTING_TERMINAL.get()
                : SccItems.WIRELESS_TERMINAL.get();
        if (player.getMainHandItem().is(item) || player.getOffhandItem().is(item)) return;

        HumanoidArm arm = player.getMainArm();
        if (!player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()) {
            arm = arm.getOpposite();
        }

        boolean left = arm == HumanoidArm.LEFT;
        poseStack.pushPose();
        getParentModel().translateToHand(arm, poseStack);
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        poseStack.translate((left ? -1.0F : 1.0F) / 16.0F, 0.125F, -0.625F);
        itemInHandRenderer.renderItem(
                player,
                new ItemStack(item),
                left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                left,
                poseStack,
                buffer,
                packedLight);
        poseStack.popPose();
    }
}
