package de.scc.calculator.client;

import de.scc.calculator.SuperCoolCalculator;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Restores the original NeoForge {@code separate_transforms} GUI sprites.
 *
 * <p>The original mod rendered a flat 2D sprite in screens and the full 3D model
 * in the world. Vanilla 1.21.1 item models cannot swap models per display
 * context, so the GUI sprites are loaded as extra vanilla models and the item
 * renderer substitutes them only for {@code ItemDisplayContext.GUI}.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccGuiModels {

    private static final String MODEL_PREFIX = "item/";
    private static final String GUI_PREFIX = "item/gui/";
    private static final ResourceLocation FACADE_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(SuperCoolCalculator.MOD_ID, "facade");
    private static final Set<ResourceLocation> GUI_IDS = new LinkedHashSet<>();
    private static final Map<ResourceLocation, BakedModel> BY_ID = new HashMap<>();
    private static final IdentityHashMap<BakedModel, ResourceLocation> ID_BY_MODEL = new IdentityHashMap<>();

    static {
        for (String path : SccGuiModelIds.PATHS) {
            GUI_IDS.add(ResourceLocation.fromNamespaceAndPath(SuperCoolCalculator.MOD_ID, GUI_PREFIX + path));
        }
    }

    private SccGuiModels() {
    }

    public static void register() {
        ModelLoadingPlugin.register(plugin -> {
            plugin.addModels(GUI_IDS.toArray(ResourceLocation[]::new));
            plugin.modifyModelAfterBake().register((model, context) -> {
                ResourceLocation id = context.resourceId();
                if (id != null && SuperCoolCalculator.MOD_ID.equals(id.getNamespace())) {
                    BY_ID.put(id, model);
                    if (model != null) ID_BY_MODEL.put(model, id);
                }
                return model;
            });
        });
    }

    /** Returns the original 2D GUI model for a 3D SCC item model, when available. */
    public static BakedModel guiModel(BakedModel model) {
        if (model == null) return null;
        ResourceLocation baseId = ID_BY_MODEL.get(model);
        if (baseId == null
                || !SuperCoolCalculator.MOD_ID.equals(baseId.getNamespace())
                || !baseId.getPath().startsWith(MODEL_PREFIX)
                || baseId.getPath().startsWith(GUI_PREFIX)) return model;
        ResourceLocation guiId = ResourceLocation.fromNamespaceAndPath(
                SuperCoolCalculator.MOD_ID,
                GUI_PREFIX + baseId.getPath().substring(MODEL_PREFIX.length()));
        if (!GUI_IDS.contains(guiId)) return model;
        BakedModel gui = BY_ID.get(guiId);
        return gui == null ? model : gui;
    }

    /**
     * Returns a flat GUI sprite for items whose vanilla model is {@code builtin/entity}
     * and whose NeoForge renderer is unavailable on Fabric (currently the facade).
     * The lookup is driven by the item id instead of the baked model identity because
     * builtin models are shared and carry no usable resource id.
     */
    public static BakedModel guiModelForItem(ItemStack stack, BakedModel fallback) {
        if (stack == null || stack.isEmpty()) return fallback;
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!FACADE_ITEM_ID.equals(itemId)) return fallback;
        BakedModel sprite = BY_ID.get(ResourceLocation.fromNamespaceAndPath(
                SuperCoolCalculator.MOD_ID, GUI_PREFIX + "facade"));
        return sprite == null ? fallback : sprite;
    }
}
