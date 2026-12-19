package de.scc.calculator.client.rei;

import de.scc.calculator.network.SccTier;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.registry.entry.CollapsibleEntryRegistry;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.entry.type.VanillaEntryTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Search-field bridge into REI, the recipe viewer shipped by Cobbleverse.
 *
 * <p>Only reached through {@code RecipeViewers} behind the
 * {@code roughlyenoughitems} mod check, so vanilla and the other viewers never
 * load this class. Every call keeps the same {@code Throwable} guard as the EMI
 * and JEI bridges; REI types stay out of the descriptors below.</p>
 */
public final class ReiIntegration {
    private ReiIntegration() {
    }

    public static String filterText() {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            return field == null ? "" : field.getText();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void setFilterText(String text) {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            if (field != null) {
                field.setText(text == null ? "" : text);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isSearchFocused() {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            return field != null && field.isFocused();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Groups tiered SCC items into REI's native collapsible entry boxes, one
     * box per tier. Untiered SCC items stay loose.
     *
     * <p>A path is tiered when stripping a tier suffix leaves a registered SCC
     * item, so {@code upgrade_basic_to_red_dwarf} is not mistaken for a Red
     * Dwarf item. The Basic tier has no suffix, so it counts as tiered only
     * when a suffixed sibling exists. Suffix order matches
     * {@code SccRegistry.TIER_SUFFIXES}.</p>
     */
    public static void registerCollapsibleEntries(CollapsibleEntryRegistry registry) {
        try {
            Map<ResourceLocation, Integer> tiers = tieredItemIds();
            for (SccTier tier : SccTier.values()) {
                if (!tiers.containsValue(tier.ordinal())) {
                    continue;
                }
                String name = tier.getSerializedName();
                registry.group(
                        ResourceLocation.fromNamespaceAndPath("scc", "rei_tier_" + name),
                        Component.literal("SCC: ").append(Component.translatable("scc.tier." + name)),
                        VanillaEntryTypes.ITEM,
                        stack -> tiers.getOrDefault(itemId(stack), -1) == tier.ordinal());
            }
        } catch (Throwable ignored) {
        }
    }

    private static ResourceLocation itemId(EntryStack<ItemStack> stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getValue().getItem());
    }

    private static Map<ResourceLocation, Integer> tieredItemIds() {
        Set<String> paths = new HashSet<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if ("scc".equals(id.getNamespace())) {
                paths.add(id.getPath());
            }
        }
        Map<ResourceLocation, Integer> tiers = new HashMap<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if ("scc".equals(id.getNamespace())) {
                int tier = tierOf(id.getPath(), paths);
                if (tier >= 0) {
                    tiers.put(id, tier);
                }
            }
        }
        return tiers;
    }

    private static int tierOf(String path, Set<String> paths) {
        for (int tier = SccTier.values().length - 1; tier > 0; tier--) {
            String suffix = "_" + SccTier.values()[tier].getSerializedName();
            if (path.endsWith(suffix)) {
                return paths.contains(path.substring(0, path.length() - suffix.length())) ? tier : -1;
            }
        }
        for (int tier = 1; tier < SccTier.values().length; tier++) {
            if (paths.contains(path + "_" + SccTier.values()[tier].getSerializedName())) {
                return 0;
            }
        }
        return -1;
    }
}
