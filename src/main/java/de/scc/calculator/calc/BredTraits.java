package de.scc.calculator.calc;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccServerConfig;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;

public final class BredTraits {
    private static final String ENCHANTMENTS = "minecraft:enchantments";
    private static final String STORED = "minecraft:stored_enchantments";
    private static final int NONE = 0;
    private static final int BRED = 1;
    private static final int ENCHANTED = 2;
    private static final Map<StackKey, Integer> KNOWN = new ConcurrentHashMap<>();
    private static volatile Object knownFor;
    public static final Comparator<StackKey> WEAKEST_FIRST = Comparator.comparingInt(BredTraits::enchantLevels)
            .thenComparingLong(BredTraits::strength).thenComparing(StackKey::encode);
    private static volatile Object knownTraits;
    private static volatile Object knownIgnored;

    private BredTraits() {
    }

    public static boolean planWith() {
        return planBred() || planEnchanted();
    }

    public static boolean planBred() {
        try {
            SccConfig config = SccConfig.get();
            return config.bredSeedsAsIngredients && config.traitComponents() != null && !config.traitComponents().isEmpty();
        } catch (Throwable error) {
            return false;
        }
    }

    public static boolean planEnchanted() {
        try {
            return SccConfig.get().enchantedAsIngredients;
        } catch (Throwable error) {
            return false;
        }
    }

    public static boolean serverUses() {
        return serverBred() || serverEnchanted();
    }

    public static boolean serverBred() {
        try {
            SccConfig config = SccConfig.get();
            return SccServerConfig.get().bredSeedsAsIngredients && config.traitComponents() != null && !config.traitComponents().isEmpty();
        } catch (Throwable error) {
            return false;
        }
    }

    public static boolean serverEnchanted() {
        try {
            return SccServerConfig.get().enchantedAsIngredients;
        } catch (Throwable error) {
            return false;
        }
    }

    /** True when this specific stack kind may be planned as an ingredient. */
    public static boolean plannedAs(StackKey key) {
        int kind = kind(key);
        return kind == BRED ? planBred() : kind == ENCHANTED && planEnchanted();
    }

    public static boolean isBred(StackKey key) {
        return kind(key) == BRED;
    }

    public static boolean isEnchantedCopy(StackKey key) {
        return kind(key) == ENCHANTED;
    }

    private static int kind(StackKey key) {
        if (key != null && !key.plain()) {
            checkStamp();
            Integer known = KNOWN.get(key);
            if (known != null) {
                return known;
            }

            int kind;
            try {
                kind = kind(key.display());
            } catch (Throwable error) {
                kind = NONE;
            }

            if (KNOWN.size() > 8192) {
                KNOWN.clear();
            }

            KNOWN.put(key, kind);
            return kind;
        } else {
            return NONE;
        }
    }

    public static boolean isBred(ItemStack stack) {
        return kind(stack) == BRED;
    }

    private static int kind(ItemStack stack) {
        if (stack != null && !stack.isEmpty() && !stack.getComponentsPatch().isEmpty()) {
            SccConfig config = SccConfig.get();
            boolean bred = false;
            boolean enchanted = false;

            for (Entry<DataComponentType<?>, Optional<?>> entry : stack.getComponentsPatch().entrySet()) {
                ResourceLocation id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(entry.getKey());
                if (id == null) {
                    return NONE;
                }

                String componentId = id.toString();
                if (STORED.equals(componentId)) {
                    return NONE;
                }

                if (ENCHANTMENTS.equals(componentId)) {
                    if (entry.getValue().isPresent()
                            && !(entry.getValue().get() instanceof ItemEnchantments enchantments
                            && enchantments.isEmpty())) {
                        enchanted = true;
                    }
                } else if (config.isTraitComponent(componentId)) {
                    if (entry.getValue().isPresent()) {
                        bred = true;
                    }
                } else if (!config.isIgnoredComponent(componentId)) {
                    return NONE;
                }
            }

            return enchanted ? ENCHANTED : (bred ? BRED : NONE);
        } else {
            return NONE;
        }
    }

    /** Sum of the enchantment levels, used to pick the weakest copy first. */
    public static int enchantLevels(StackKey key) {
        try {
            ItemEnchantments enchantments = key.display().get(DataComponents.ENCHANTMENTS);
            if (enchantments == null || enchantments.isEmpty()) return 0;
            int levels = 0;
            for (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry<?> entry : enchantments.entrySet()) {
                levels += Math.max(0, entry.getIntValue());
            }
            return levels;
        } catch (Throwable error) {
            return 0;
        }
    }

    public static long strength(StackKey key) {
        try {
            return strength(key.display());
        } catch (Throwable error) {
            return 0L;
        }
    }

    public static long strength(ItemStack stack) {
        if (stack != null && !stack.isEmpty() && !stack.getComponentsPatch().isEmpty()) {
            SccConfig config = SccConfig.get();
            long strength = 0L;

            for (Entry<DataComponentType<?>, Optional<?>> entry : stack.getComponentsPatch().entrySet()) {
                ResourceLocation id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(entry.getKey());
                if (id != null && config.isTraitComponent(id.toString()) && entry.getValue().isPresent()) {
                    Object value = entry.getValue().get();
                    strength += value instanceof Number number ? Math.max(0L, number.longValue()) : (value instanceof Collection<?> collection ? collection.size() : 1L);
                }
            }

            return strength;
        } else {
            return 0L;
        }
    }

    public static List<StackKey> bredOf(Item item, Iterable<StackKey> keys) {
        ArrayList<StackKey> bred = new ArrayList<>(2);

        for (StackKey key : keys) {
            if (key != null && key.item() == item && isBred(key)) {
                bred.add(key);
            }
        }

        if (bred.size() > 1) {
            bred.sort(WEAKEST_FIRST);
        }

        return bred;
    }

    public static Map<StackKey, Long> fold(Map<StackKey, Long> counts) {
        if (counts != null && !counts.isEmpty()) {
            HashMap<StackKey, Long> bred = null;

            for (Entry<StackKey, Long> entry : counts.entrySet()) {
                StackKey key = entry.getKey();
                if (key != null && !key.plain() && entry.getValue() != null && entry.getValue() > 0L && plannedAs(key)) {
                    if (bred == null) {
                        bred = new HashMap<>();
                    }

                    bred.put(key, entry.getValue());
                }
            }

            if (bred == null) {
                return counts;
            }

            for (Entry<StackKey, Long> entry : bred.entrySet()) {
                counts.remove(entry.getKey());
                counts.merge(StackKey.of(entry.getKey().item()), entry.getValue(), Long::sum);
            }

            return counts;
        } else {
            return counts;
        }
    }

    private static void checkStamp() {
        try {
            SccConfig config = SccConfig.get();
            if (config != knownFor || config.traitComponents() != knownTraits || config.ignoredComponents() != knownIgnored) {
                KNOWN.clear();
                knownFor = config;
                knownTraits = config.traitComponents();
                knownIgnored = config.ignoredComponents();
            }
        } catch (Throwable error) {
        }
    }
}
