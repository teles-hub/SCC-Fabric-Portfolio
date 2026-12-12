package de.scc.calculator.compat.blueprint;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.PlatformUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lê o blueprint guardado nos itens Copy/Paste, Cut/Paste, Template e Redprint
 * do Building Gadgets 2.
 *
 * <p>Adaptação Fabric: {@code ModList.get().isLoaded(...)} do NeoForge vira
 * {@link PlatformUtils#isModLoaded(String)}. O resto continua por reflexão,
 * exatamente como no original: se o mod (ou a API esperada) não existir, a
 * classe degrada para indisponível e apenas registra o motivo, sem exigir
 * Building Gadgets no classpath.</p>
 */
public final class GadgetBlueprint {
    private static final String MOD = "buildinggadgets2";
    private static final Set<String> COPY_ITEMS = Set.of("gadget_copy_paste", "gadget_cut_paste", "template");
    private static final String REDPRINT = "redprint";
    private static boolean broken;
    private static Method getUuid;
    private static Method getTemplateName;
    private static Method dataGet;
    private static Method copyList;
    private static Method redprintUuid;
    private static Field stateField;

    private GadgetBlueprint() {
    }

    public static boolean available() {
        return PlatformUtils.isModLoaded(MOD);
    }

    static boolean candidate(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }

        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return MOD.equals(id.getNamespace())
                && (COPY_ITEMS.contains(id.getPath()) || REDPRINT.equals(id.getPath()));
    }

    @Nullable
    public static BlueprintMaterials.Result find(ServerPlayer player) {
        if (available() && init()) {
            BlueprintMaterials.Result empty = null;
            ArrayList<ItemStack> stacks = new ArrayList<>();
            stacks.add(player.getMainHandItem());
            stacks.add(player.getOffhandItem());
            stacks.addAll(player.getInventory().items);

            for (ItemStack stack : stacks) {
                if (candidate(stack)) {
                    BlueprintMaterials.Result result = read(player, stack);
                    if (result != null) {
                        if (!result.isEmpty()) {
                            return result;
                        }

                        if (empty == null) {
                            empty = result;
                        }
                    }
                }
            }

            return empty;
        } else {
            return null;
        }
    }

    @Nullable
    private static BlueprintMaterials.Result read(ServerPlayer player, ItemStack stack) {
        try {
            Object data = dataGet.invoke(null, player.server.overworld());
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String templateName = (String) getTemplateName.invoke(null, stack);
            UUID uuid;
            if (REDPRINT.equals(id.getPath())) {
                if (templateName == null || templateName.isEmpty()) {
                    return null;
                }

                uuid = (UUID) redprintUuid.invoke(data, templateName);
            } else {
                uuid = (UUID) getUuid.invoke(null, stack);
            }

            if (uuid == null) {
                return null;
            }

            List<?> copies = (List<?>) copyList.invoke(data, uuid, false);
            BlueprintMaterials.Builder builder = new BlueprintMaterials.Builder();
            if (copies != null) {
                HashMap<BlockState, Long> counts = new HashMap<>();

                for (Object copy : copies) {
                    if (stateField.get(copy) instanceof BlockState state) {
                        counts.merge(state, 1L, Long::sum);
                    }
                }

                counts.forEach(builder::block);
            }

            String name = templateName != null && !templateName.isBlank()
                    ? templateName
                    : stack.getHoverName().getString();
            return builder.build(name);
        } catch (Throwable failure) {
            SccLog.caught("blueprint", "reading Building Gadgets 2 copy", failure);
            return null;
        }
    }

    private static boolean init() {
        if (broken) {
            return false;
        }

        if (copyList != null) {
            return true;
        }

        try {
            ClassLoader loader = GadgetBlueprint.class.getClassLoader();
            Class<?> gadgetNbt = Class.forName("com.direwolf20.buildinggadgets2.util.GadgetNBT", false, loader);
            Class<?> bg2Data = Class.forName("com.direwolf20.buildinggadgets2.common.worlddata.BG2Data", false, loader);
            Class<?> statePos = Class.forName("com.direwolf20.buildinggadgets2.util.datatypes.StatePos", false, loader);
            getUuid = gadgetNbt.getMethod("getUUID", ItemStack.class);
            getTemplateName = gadgetNbt.getMethod("getTemplateName", ItemStack.class);
            dataGet = bg2Data.getMethod("get", ServerLevel.class);
            copyList = bg2Data.getMethod("getCopyPasteList", UUID.class, boolean.class);
            redprintUuid = bg2Data.getMethod("getRedprintUUIDfromName", String.class);
            stateField = statePos.getField("state");
            return true;
        } catch (Throwable failure) {
            broken = true;
            copyList = null;
            SccLog.caught("blueprint", "Building Gadgets 2 API not found", failure);
            return false;
        }
    }
}
