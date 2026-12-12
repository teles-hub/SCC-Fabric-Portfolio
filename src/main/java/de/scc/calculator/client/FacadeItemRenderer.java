package de.scc.calculator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccFacadeItem;
import de.scc.calculator.registry.SccItems;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.model.loading.v1.FabricBakedModelManager;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Desenha o item fachada: a moldura 3D ({@code scc:item/facade_frame}) e o bloco
 * escolhido dentro dela.
 *
 * <p>Adaptacoes NeoForge -&gt; Fabric (as APIs do original nao existem aqui):</p>
 * <ul>
 *   <li>{@code BlockEntityWithoutLevelRenderer} + {@code IClientItemExtensions.getCustomRenderer}
 *       foram trocados por {@link BuiltinItemRendererRegistry.DynamicItemRenderer}, o gancho
 *       Fabric equivalente para modelos {@code builtin/entity}.</li>
 *   <li>{@code ModelResourceLocation.standalone} + {@code RegisterAdditional} foram trocados por
 *       {@code ModelLoadingPlugin.addModels} e
 *       {@link FabricBakedModelManager#getModel(ResourceLocation)}: modelos extras no Fabric nao
 *       recebem um {@code ModelResourceLocation} proprio.</li>
 *   <li>{@code BakedModel.getRenderPasses/getRenderTypes} sao extensoes do NeoForge. Para um item
 *       que nao e BlockItem o padrao delas e uma unica passada com
 *       {@code ItemBlockRenderTypes.getRenderType(stack, true)}, que e o usado aqui.</li>
 *   <li>{@code ItemRenderer.renderModelLists} e privado no vanilla 1.21.1 (o NeoForge o abre);
 *       a copia esta em {@code renderModelLists}.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class FacadeItemRenderer implements BuiltinItemRendererRegistry.DynamicItemRenderer {

    public static final ResourceLocation FRAME =
            ResourceLocation.fromNamespaceAndPath(SuperCoolCalculator.MOD_ID, "item/facade_frame");
    private static final float CUBE_XY = 0.34375F;
    private static final float CUBE_Z = 0.3125F;
    private static final float CUBE_SIZE = 0.3125F;
    private static final Set<Block> BROKEN = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Fiacao equivalente a {@code SccClientSetup.onRegisterClientExtensions} +
     * {@code onRegisterAdditionalModels}: registra o modelo extra da moldura e o renderer do
     * item fachada.
     */
    public static void register() {
        ModelLoadingPlugin.register(plugin -> plugin.addModels(FRAME));
        BuiltinItemRendererRegistry.INSTANCE.register(SccItems.FACADE.get(), new FacadeItemRenderer());
    }

    @Override
    public void render(ItemStack stack, ItemDisplayContext mode, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        frame(stack, pose, buffers, light, overlay);
        cube(stack, pose, buffers, light, overlay);
    }

    private static void frame(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Minecraft minecraft = Minecraft.getInstance();
        BakedModel frame = ((FabricBakedModelManager) minecraft.getModelManager()).getModel(FRAME);
        if (frame == null) return;
        RenderType type = ItemBlockRenderTypes.getRenderType(stack, true);
        VertexConsumer consumer = ItemRenderer.getFoilBufferDirect(buffers, type, true, stack.hasFoil());
        renderModelLists(frame, light, overlay, pose, consumer);
    }

    private static void cube(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Block block = SccFacadeItem.blockOf(stack);
        if (block == null || BROKEN.contains(block)) return;
        BlockState state = block.defaultBlockState();
        pose.pushPose();
        try {
            pose.translate(CUBE_XY, CUBE_XY, CUBE_Z);
            pose.scale(CUBE_SIZE, CUBE_SIZE, CUBE_SIZE);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, pose, buffers, light, overlay);
        } catch (RuntimeException | LinkageError error) {
            BROKEN.add(block);
            SuperCoolCalculator.LOGGER.warn(
                    "[SCC] facade item with {} cannot be drawn - only the frame for this session.", state, error);
        } finally {
            pose.popPose();
        }
    }

    /** Copia de {@code ItemRenderer.renderModelLists} (privado no vanilla 1.21.1). */
    private static void renderModelLists(BakedModel model, int light, int overlay,
                                        PoseStack pose, VertexConsumer consumer) {
        RandomSource random = RandomSource.create();
        for (Direction direction : Direction.values()) {
            random.setSeed(42L);
            renderQuadList(pose, consumer, model.getQuads(null, direction, random), light, overlay);
        }
        random.setSeed(42L);
        renderQuadList(pose, consumer, model.getQuads(null, null, random), light, overlay);
    }

    /** Copia de {@code ItemRenderer.renderQuadList} sem o tint. */
    private static void renderQuadList(PoseStack pose, VertexConsumer consumer, List<BakedQuad> quads,
                                      int light, int overlay) {
        PoseStack.Pose last = pose.last();
        for (BakedQuad quad : quads) {
            // shortcut: o ItemColors do 1.21.1 nao tem acessor publico e facade_frame nao tem
            // tintindex; quads tintados sairiam brancos. Revisar se a moldura ganhar tint.
            consumer.putBulkData(last, quad, 1.0F, 1.0F, 1.0F, 1.0F, light, overlay);
        }
    }
}
