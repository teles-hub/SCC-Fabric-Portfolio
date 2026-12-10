package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccTier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;

/**
 * Groups the items of one machine family by tier so the terminal can show a
 * single icon per family. All matching rules and constants are preserved from
 * the original SCC 1.6.5; nothing here was NeoForge-specific.
 */
public final class TierFamilies {
    @Nullable
    private static Map<StackKey, Family> byKey;
    private static final Map<StackKey, Integer> TIER_OF = new HashMap<>();
    private static final Map<String, Integer> LAST = new HashMap<>();

    private TierFamilies() {
    }

    @Nullable
    public static Family of(@Nullable Item item) {
        return item == null ? null : of(StackKey.of(item));
    }

    @Nullable
    public static Family of(@Nullable StackKey key) {
        return key == null ? null : map().get(key);
    }

    public static int tierOf(@Nullable Item item) {
        return item == null ? -1 : tierOf(StackKey.of(item));
    }

    public static int tierOf(@Nullable StackKey key) {
        return key != null && of(key) != null ? TIER_OF.getOrDefault(key, -1) : -1;
    }

    private static synchronized Map<StackKey, Family> map() {
        if (byKey != null) {
            return byKey;
        }

        Map<String, Item[]> items = new HashMap<>();
        SccTier[] tiers = SccTier.values();

        for (Entry<ResourceKey<Item>, Item> entry : BuiltInRegistries.ITEM.entrySet()) {
            ResourceLocation id = entry.getKey().location();
            if (!"scc".equals(id.getNamespace())) {
                continue;
            }

            String path = id.getPath();
            if (path.startsWith("upgrade_")) {
                continue;
            }

            String base = null;
            int tier = -1;
            for (int index = 1; index < tiers.length; index++) {
                String suffix = "_" + tiers[index].id();
                if (path.endsWith(suffix)) {
                    base = path.substring(0, path.length() - suffix.length());
                    tier = index;
                    break;
                }
            }

            if (base == null && path.endsWith("_basic")) {
                base = path.substring(0, path.length() - "_basic".length());
                tier = 0;
            }

            if (base != null) {
                items.computeIfAbsent(base, ignored -> new Item[tiers.length])[tier] = entry.getValue();
            }
        }

        for (Entry<String, Item[]> entry : items.entrySet()) {
            if (entry.getValue()[0] == null) {
                ResourceLocation id = ResourceLocation.fromNamespaceAndPath("scc", entry.getKey());
                if (BuiltInRegistries.ITEM.containsKey(id)) {
                    entry.getValue()[0] = BuiltInRegistries.ITEM.get(id);
                }
            }
        }

        Map<String, StackKey[]> families = new HashMap<>();
        for (Entry<String, Item[]> entry : items.entrySet()) {
            StackKey[] keys = new StackKey[tiers.length];
            for (int index = 0; index < keys.length; index++) {
                if (entry.getValue()[index] != null) {
                    keys[index] = StackKey.of(entry.getValue()[index]);
                }
            }

            families.put(entry.getKey(), keys);
        }

        addonFamilies(families, tiers.length);
        Map<StackKey, Family> result = new HashMap<>();
        for (Entry<String, StackKey[]> entry : families.entrySet()) {
            int present = 0;
            for (StackKey key : entry.getValue()) {
                if (key != null) {
                    present++;
                }
            }

            if (present >= 2) {
                Family family = new Family(entry.getKey(), entry.getValue());
                for (int index = 0; index < entry.getValue().length; index++) {
                    StackKey key = entry.getValue()[index];
                    if (key != null) {
                        result.put(key, family);
                        TIER_OF.put(key, index);
                    }
                }
            }
        }

        byKey = result;
        return result;
    }

    private static void addonFamilies(Map<String, StackKey[]> families, int tierCount) {
        for (Entry<ResourceKey<Item>, Item> entry : BuiltInRegistries.ITEM.entrySet()) {
            ResourceLocation id = entry.getKey().location();
            if (id.getNamespace().startsWith("scc_")
                    && entry.getValue() instanceof BlockItem blockItem
                    && blockItem.getBlock().getStateDefinition().getProperty("tier") instanceof IntegerProperty tier
                    && tier.getPossibleValues().size() == tierCount
                    && tier.getPossibleValues().contains(0)) {
                StackKey[] keys = new StackKey[tierCount];

                try {
                    for (int index = 0; index < tierCount; index++) {
                        ItemStack stack = new ItemStack(blockItem);
                        if (index > 0) {
                            stack.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(tier, index));
                        }

                        keys[index] = StackKey.of(stack);
                    }
                } catch (Throwable ignored) {
                    continue;
                }

                families.put(id.toString(), keys);
            }
        }
    }

    public static void remember(Family family, int tier) {
        LAST.put(family.base(), tier);
    }

    public static int remembered(Family family) {
        return LAST.getOrDefault(family.base(), -1);
    }

    public record Family(String base, StackKey[] keys) {
        public int lowest() {
            for (int index = 0; index < this.keys.length; index++) {
                if (this.keys[index] != null) {
                    return index;
                }
            }

            return 0;
        }
    }
}
