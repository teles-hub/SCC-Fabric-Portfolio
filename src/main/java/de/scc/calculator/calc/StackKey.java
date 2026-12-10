package de.scc.calculator.calc;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Immutable inventory key for an item plus its variant data components.
 *
 * <p>Component relevance is defined by {@link SccConfig}: ignored components
 * never affect identity, while every other component is part of the key. The
 * encoded form starts with the item identifier so existing ordering and
 * vanilla-first comparisons remain stable.</p>
 */
public final class StackKey {
    private static final HolderLookup.Provider REGISTRIES =
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    private static final Object LOCK = new Object();
    private static volatile SccConfig policy = SccConfig.get();
    private static volatile Object generation = new Object();
    private static final Map<Item, Set<String>> SPREAD_SEEN = new ConcurrentHashMap<>();
    private static final Map<String, Integer> SPREAD_PARTS = new ConcurrentHashMap<>();
    private static final AtomicInteger SPREAD_ITEMS = new AtomicInteger();
    private static final AtomicInteger SPREAD_REPORTED_ITEMS = new AtomicInteger();
    private static final AtomicLong SPREAD_REPORTED_AT = new AtomicLong();

    private final Item item;
    private final DataComponentPatch components;
    private final String encoded;
    private final Set<String> componentIds;

    private StackKey(Item item, DataComponentPatch components, String encoded, Set<String> componentIds) {
        this.item = item;
        this.components = components;
        this.encoded = encoded;
        this.componentIds = componentIds;
    }

    public static StackKey of(Item item) {
        return item == null ? null : of(new ItemStack(item));
    }

    public static StackKey of(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : fromStack(stack);
    }

    public static StackKey decode(String encoded) {
        if (encoded == null) {
            return null;
        }
        String value = encoded.trim();
        if (value.isEmpty() || value.length() > 4_000) {
            return null;
        }
        refreshPolicy();
        try {
            if (value.charAt(0) == '{') {
                return parseFullTag(value);
            }
            int brace = value.indexOf('{');
            if (brace < 0) {
                return plainItem(value);
            }
            if (!value.endsWith("}")) {
                return null;
            }
            String itemPart = value.substring(0, brace);
            StackKey plain = plainItem(itemPart);
            if (plain == null) {
                return null;
            }
            CompoundTag parsed = TagParser.parseTag(value.substring(brace));
            CompoundTag full = new CompoundTag();
            full.putString("id", itemPart);
            full.putByte("count", (byte) 1);
            full.put("components", parsed);
            Optional<ItemStack> stack = ItemStack.parse(REGISTRIES, full);
            return stack.map(StackKey::fromStack).orElse(null);
        } catch (CommandSyntaxException | RuntimeException ignored) {
            return null;
        }
    }

    private static StackKey parseFullTag(String value) throws CommandSyntaxException {
        CompoundTag tag = TagParser.parseTag(value);
        Optional<ItemStack> parsed = ItemStack.parse(REGISTRIES, tag);
        return parsed.map(StackKey::fromStack).orElse(null);
    }

    private static StackKey plainItem(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId.trim());
        if (id == null) {
            return null;
        }
        Optional<Item> registered = BuiltInRegistries.ITEM.getOptional(id);
        Item item = registered.orElse(null);
        return item == null ? null : fromStack(new ItemStack(item));
    }

    private static StackKey fromStack(ItemStack stack) {
        refreshPolicy();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return null;
        }
        DataComponentPatch filtered = filter(stack.getComponentsPatch());
        TreeMap<String, Tag> tags = componentTags(filtered);
        StringBuilder encoded = new StringBuilder(id.toString());
        if (!tags.isEmpty()) {
            encoded.append(canonical(compound(tags)).toString());
        }
        StackKey key = new StackKey(stack.getItem(), filtered, encoded.toString(), Set.copyOf(tags.keySet()));
        watchSpread(key);
        return key;
    }

    /** Counts distinct variants per item and warns when one item keeps splitting. */
    private static void watchSpread(StackKey key) {
        try {
            Set<String> seen = SPREAD_SEEN.computeIfAbsent(key.item, ignored -> ConcurrentHashMap.newKeySet());
            if (!seen.add(key.encoded)) {
                return;
            }
            int variants = seen.size();
            if (variants != 64 && variants != 512) {
                return;
            }
            StringBuilder involved = new StringBuilder();
            for (String componentId : key.componentIds) {
                if (involved.length() > 0) {
                    involved.append(", ");
                }
                involved.append(componentId);
                if (variants == 64) {
                    SPREAD_PARTS.merge(componentId, 1, Integer::sum);
                }
            }
            if (variants == 64) {
                SPREAD_ITEMS.incrementAndGet();
            }
            SccLog.debug("key", BuiltInRegistries.ITEM.getKey(key.item) + " splits into " + variants
                    + " variants. Components involved: "
                    + (involved.length() == 0 ? "none recognised" : involved));
            reportSpread();
        } catch (Throwable ignored) {
        }
    }

    /** Logs the variant spread at most once a minute while new items keep splitting. */
    public static void reportSpread() {
        int items = SPREAD_ITEMS.get();
        if (items == 0 || items == SPREAD_REPORTED_ITEMS.get()) {
            return;
        }
        long now = System.currentTimeMillis();
        long reportedAt = SPREAD_REPORTED_AT.get();
        if (reportedAt == 0L) {
            SPREAD_REPORTED_AT.compareAndSet(0L, now);
            return;
        }
        if (now - reportedAt < 60_000L || !SPREAD_REPORTED_AT.compareAndSet(reportedAt, now)) {
            return;
        }
        int previous = SPREAD_REPORTED_ITEMS.getAndSet(items);
        List<Map.Entry<String, Integer>> parts = new ArrayList<>(SPREAD_PARTS.entrySet());
        parts.sort((left, right) -> Integer.compare(right.getValue(), left.getValue()));
        StringBuilder summary = new StringBuilder();
        for (int index = 0; index < Math.min(6, parts.size()); index++) {
            if (index > 0) {
                summary.append(", ");
            }
            summary.append(parts.get(index).getKey()).append(" (").append(parts.get(index).getValue()).append(')');
        }
        if (parts.size() > 6) {
            summary.append(", ").append(parts.size() - 6).append(" more");
        }
        SccLog.info("key", items + " items have 64 or more variants each"
                + (previous > 0 ? " (" + (items - previous) + " new)" : "")
                + ". Components involved: " + (summary.length() == 0 ? "none recognised" : summary)
                + ". Enchanted tools, potions and wood or bee types are genuine variants; only a component that"
                + " changes all the time (charge, timestamp) belongs in the config under ignoredComponents."
                + " Per-item details with logging detail 2.");
    }

    private static DataComponentPatch filter(DataComponentPatch source) {
        DataComponentPatch.Builder builder = DataComponentPatch.builder();
        boolean changed = false;
        for (Map.Entry<DataComponentType<?>, Optional<?>> entry : source.entrySet()) {
            DataComponentType<?> type = entry.getKey();
            ResourceLocation componentId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
            if (componentId == null || policy.isIgnoredComponent(componentId.toString())) {
                changed = true;
                continue;
            }
            Optional<?> value = entry.getValue();
            if (value == null || value.isEmpty()) {
                setRemoval(builder, type);
            } else if (encodeComponent(type, value.get()) != null) {
                setValue(builder, type, value.get());
            } else {
                changed = true;
            }
        }
        return changed || !source.entrySet().isEmpty()
                ? builder.build()
                : DataComponentPatch.EMPTY;
    }

    private static TreeMap<String, Tag> componentTags(DataComponentPatch patch) {
        TreeMap<String, Tag> tags = new TreeMap<>();
        for (Map.Entry<DataComponentType<?>, Optional<?>> entry : patch.entrySet()) {
            Optional<?> value = entry.getValue();
            if (value == null || value.isEmpty()) {
                continue;
            }
            ResourceLocation componentId = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(entry.getKey());
            if (componentId == null || policy.isIgnoredComponent(componentId.toString())) {
                continue;
            }
            Tag tag = encodeComponent(entry.getKey(), value.get());
            if (tag != null) {
                tags.put(componentId.toString(), tag);
            }
        }
        return tags;
    }

    private static CompoundTag compound(Map<String, Tag> tags) {
        CompoundTag result = new CompoundTag();
        tags.forEach(result::put);
        return result;
    }

    private static CompoundTag canonical(CompoundTag source) {
        CompoundTag result = new CompoundTag();
        for (String key : new TreeSet<>(source.getAllKeys())) {
            result.put(key, canonicalValue(source.get(key)));
        }
        return result;
    }

    private static Tag canonicalValue(Tag value) {
        return value instanceof CompoundTag compound ? canonical(compound) : value.copy();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Tag encodeComponent(DataComponentType<?> type, Object value) {
        try {
            Codec codec = ((DataComponentType) type).codec();
            DataResult<Tag> result = codec.encodeStart(NbtOps.INSTANCE, value);
            return result.result().orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void setValue(DataComponentPatch.Builder builder, DataComponentType<?> type, Object value) {
        builder.set((DataComponentType) type, value);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void setRemoval(DataComponentPatch.Builder builder, DataComponentType<?> type) {
        builder.remove((DataComponentType) type);
    }

    public Item item() {
        return item;
    }

    public String encode() {
        return encoded;
    }

    public boolean plain() {
        return componentIds.isEmpty();
    }

    public boolean onlyModData() {
        if (componentIds.isEmpty()) {
            return false;
        }
        for (String componentId : componentIds) {
            if (componentId.startsWith("minecraft:")) {
                return false;
            }
        }
        return true;
    }

    public ItemStack stack(int count) {
        ItemStack result = new ItemStack(item, Math.max(1, Math.min(count, Integer.MAX_VALUE)));
        if (!components.entrySet().isEmpty()) {
            result.applyComponents(components);
        }
        return result;
    }

    public ItemStack display() {
        return stack(1);
    }

    /**
     * This key with applied enchantments stripped. Empty enchantment data does
     * not contribute to identity, so the component is removed rather than set
     * to an empty value.
     */
    public StackKey withoutEnchantments() {
        if (plain()) {
            return this;
        }
        ItemStack stripped = stack(1);
        stripped.remove(DataComponents.ENCHANTMENTS);
        StackKey key = of(stripped);
        return key == null ? this : key;
    }

    public boolean matches(ItemStack other) {
        if (other == null || other.isEmpty()) {
            return false;
        }
        StackKey key = of(other);
        return key != null && key.equals(this);
    }

    /**
     * Returns a patch that removes components whose codec cannot round-trip in
     * the supplied registry context, or {@code null} when no repair is needed.
     */
    public static DataComponentPatch patchInSet(ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty() || registries == null) {
            return null;
        }
        DataComponentPatch patch = stack.getComponentsPatch();
        if (patch.entrySet().isEmpty()) {
            return null;
        }
        DataComponentPatch.Builder repair = null;
        for (Map.Entry<DataComponentType<?>, Optional<?>> entry : patch.entrySet()) {
            Optional<?> value = entry.getValue();
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (!roundTrips(entry.getKey(), value.get())) {
                if (repair == null) {
                    repair = DataComponentPatch.builder();
                }
                setRemoval(repair, entry.getKey());
            }
        }
        return repair == null ? null : repair.build();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean roundTrips(DataComponentType<?> type, Object value) {
        try {
            Codec codec = ((DataComponentType) type).codec();
            DataResult<Tag> encoded = codec.encodeStart(NbtOps.INSTANCE, value);
            Optional<Tag> tag = encoded.result();
            if (tag.isEmpty()) {
                return false;
            }
            return codec.parse(NbtOps.INSTANCE, tag.get()).result().isPresent();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Stable identity that changes whenever the component policy is replaced. */
    public static Object generation() {
        refreshPolicy();
        return generation;
    }

    private static void refreshPolicy() {
        SccConfig current = SccConfig.get();
        if (current == policy) {
            return;
        }
        synchronized (LOCK) {
            if (current != policy) {
                policy = current;
                generation = new Object();
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof StackKey key)) {
            return false;
        }
        return item == key.item && encoded.equals(key.encoded);
    }

    @Override
    public int hashCode() {
        return 31 * Objects.hashCode(item) + encoded.hashCode();
    }

    @Override
    public String toString() {
        return encoded;
    }
}
