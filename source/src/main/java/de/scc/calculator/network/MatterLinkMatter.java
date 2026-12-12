package de.scc.calculator.network;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Matter fluid identity used by the Matter Link.
 *
 * <p>The original SCC registered eight {@code scc:matter_<type>} fluids and the
 * Replication integration matched them by registry id. The Fabric port has no
 * Replication mod, so this helper keeps exactly the same id-based contract: a
 * fluid is matter when it lives in the {@code scc} namespace, is named
 * {@code matter_<type>} and the type is one of the eight original matter kinds.
 * No fluid is invented here; the matter fluids themselves belong to the shared
 * fluid registry.</p>
 */
public final class MatterLinkMatter {
    /** Recipe-step category the original Replication bridge used. */
    public static final ResourceLocation REPLICATION_CATEGORY =
            ResourceLocation.fromNamespaceAndPath("scc", "replication");
    /** Original matter kinds, in the order used by the Replication bridge. */
    public static final Set<String> TYPES;

    static {
        LinkedHashSet<String> types = new LinkedHashSet<>();
        types.add("earth");
        types.add("nether");
        types.add("organic");
        types.add("ender");
        types.add("metallic");
        types.add("precious");
        types.add("living");
        types.add("quantum");
        TYPES = Set.copyOf(types);
    }

    private MatterLinkMatter() { }

    /** Returns the matter kind encoded by the fluid id, or {@code null}. */
    @Nullable
    public static String matterOf(@Nullable Fluid fluid) {
        if (fluid == null) return null;
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
        if (id == null || !"scc".equals(id.getNamespace()) || !id.getPath().startsWith("matter_")) return null;
        String type = id.getPath().substring("matter_".length());
        return TYPES.contains(type) ? type : null;
    }

    public static boolean isMatter(@Nullable Fluid fluid) {
        return matterOf(fluid) != null;
    }
}
