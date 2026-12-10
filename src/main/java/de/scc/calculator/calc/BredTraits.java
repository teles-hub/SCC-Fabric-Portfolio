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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class BredTraits {
    private static final String ENCHANTMENTS = "minecraft:enchantments";
    private static final String STORED = "minecraft:stored_enchantments";
    private static final Map<StackKey, Boolean> KNOWN = new ConcurrentHashMap<>();
    private static volatile Object knownFor;
    public static final Comparator<StackKey> WEAKEST_FIRST = Comparator.<StackKey>comparingLong(BredTraits::strength).thenComparing(StackKey::encode);
    private static volatile Object knownTraits;
    private static volatile Object knownIgnored;

    private BredTraits() {
    }

    public static boolean planWith() {
        try {
            SccConfig config = SccConfig.get();
            return config.bredSeedsAsIngredients && config.traitComponents() != null && !config.traitComponents().isEmpty();
        } catch (Throwable error) {
            return false;
        }
    }

    public static boolean serverUses() {
        try {
            SccConfig config = SccConfig.get();
            return SccServerConfig.get().bredSeedsAsIngredients && config.traitComponents() != null && !config.traitComponents().isEmpty();
        } catch (Throwable error) {
            return false;
        }
    }

    public static boolean isBred(StackKey key) {
        if (key != null && !key.plain()) {
            checkStamp();
            Boolean known = KNOWN.get(key);
            if (known != null) {
                return known;
            }

            boolean bred;
            try {
                bred = isBred(key.display());
            } catch (Throwable error) {
                bred = false;
            }

            if (KNOWN.size() > 8192) {
                KNOWN.clear();
            }

            KNOWN.put(key, bred);
            return bred;
        } else {
            return false;
        }
    }

    public static boolean isBred(ItemStack stack) {
        if (stack != null && !stack.isEmpty() && !stack.getComponentsPatch().isEmpty()) {
            SccConfig config = SccConfig.get();
            boolean bred = false;

            for (Entry<DataComponentType<?>, Optional<?>> entry : stack.getComponentsPatch().entrySet()) {
                ResourceLocation id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(entry.getKey());
                if (id == null) {
                    return false;
                }

                String componentId = id.toString();
                if (ENCHANTMENTS.equals(componentId) || STORED.equals(componentId)) {
                    return false;
                }

                if (config.isTraitComponent(componentId)) {
                    if (entry.getValue().isPresent()) {
                        bred = true;
                    }
                } else if (!config.isIgnoredComponent(componentId)) {
                    return false;
                }
            }

            return bred;
        } else {
            return false;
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
                if (key != null && !key.plain() && entry.getValue() != null && entry.getValue() > 0L && isBred(key)) {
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
