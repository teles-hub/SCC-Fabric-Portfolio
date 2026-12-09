package de.scc.calculator.network;

import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Item/tag/fluid filter of the original SCC Breaking Calculator. The rule
 * syntax, whitelist/blacklist semantics and NBT layout are preserved from SCC
 * 1.6.5; only the NeoForge fluid lookup was replaced by the Fabric Transfer
 * API.
 */
public final class ItemFilter {
    public static final int SLOTS = 9;
    public static final int MAX_LENGTH = 200;
    public static final int CONNECTOR_SLOTS = 27;

    private final String[] entries;
    private boolean blacklist;
    private final Map<Item, Boolean> cache = new IdentityHashMap<>();
    @Nullable private List<Rule> rules;
    private int stamp;
    private final Map<Item, Boolean> preferred = new IdentityHashMap<>();
    private static final Map<String, Optional<Item>> ICONS = new ConcurrentHashMap<>();

    public ItemFilter() {
        this(SLOTS);
    }

    public ItemFilter(int slots) {
        this.entries = new String[Math.max(1, slots)];
    }

    public int size() {
        return entries.length;
    }

    @Nullable
    public String entry(int slot) {
        return slot >= 0 && slot < entries.length ? entries[slot] : null;
    }

    public void set(int slot, @Nullable String entry) {
        if (slot < 0 || slot >= entries.length) return;
        String value = entry;
        if (value != null && (value.isBlank() || value.length() > MAX_LENGTH)) value = null;
        entries[slot] = value;
        changed();
    }

    public boolean blacklist() {
        return blacklist;
    }

    public void setBlacklist(boolean value) {
        blacklist = value;
        changed();
    }

    public boolean isEmpty() {
        for (String entry : entries) if (entry != null) return false;
        return true;
    }

    public int firstFree() {
        for (int slot = 0; slot < entries.length; slot++) if (entries[slot] == null) return slot;
        return -1;
    }

    private void changed() {
        cache.clear();
        preferred.clear();
        rules = null;
        stamp++;
    }

    public int stamp() {
        return stamp;
    }

    public boolean mayPrefer() {
        return !blacklist && !isEmpty();
    }

    public boolean accepts(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (isEmpty()) return true;
        Item item = stack.getItem();
        Boolean cached = cache.get(item);
        if (cached != null) return cached;
        boolean accepted = decide(item);
        cache.put(item, accepted);
        return accepted;
    }

    public boolean acceptsItem(@Nullable Item item) {
        if (item == null || item == Items.AIR) return false;
        if (isEmpty()) return true;
        Boolean cached = cache.get(item);
        if (cached != null) return cached;
        boolean accepted = decide(item);
        cache.put(item, accepted);
        return accepted;
    }

    public boolean prefers(ItemStack stack) {
        if (blacklist || isEmpty() || !accepts(stack)) return false;
        Item item = stack.getItem();
        Boolean cached = preferred.get(item);
        if (cached != null) return cached;
        if (rules == null) rules = compile();
        boolean hit = false;
        for (Rule rule : rules) {
            if (!rule.deny() && hits(rule, item)) {
                hit = true;
                break;
            }
        }
        preferred.put(item, hit);
        return hit;
    }

    private boolean decide(Item item) {
        if (rules == null) rules = compile();
        boolean anyAllow = false;
        boolean matched = false;
        for (Rule rule : rules) {
            if (!rule.forItems()) continue;
            if (!rule.deny()) anyAllow = true;
            if (hits(rule, item)) {
                if (rule.deny()) return blacklist;
                matched = true;
            }
        }
        boolean accept = matched || !anyAllow;
        return blacklist != accept;
    }

    private boolean hits(Rule rule, Item item) {
        if (rule.item() != null) return rule.item() == item;
        if (rule.tag() == null) return false;
        for (String tag : tagsOf(item)) {
            if (rule.tag().matcher(tag).matches()) return true;
            if (!rule.withNamespace()) {
                int colon = tag.indexOf(':');
                if (colon >= 0 && rule.tag().matcher(tag.substring(colon + 1)).matches()) return true;
            }
        }
        return false;
    }

    private List<Rule> compile() {
        List<Rule> compiled = new ArrayList<>(entries.length);
        for (String entry : entries) {
            Rule rule = parse(entry);
            if (rule != null) compiled.add(rule);
        }
        return compiled;
    }

    @Nullable
    private static Rule parse(@Nullable String raw) {
        if (raw == null) return null;
        boolean deny = raw.startsWith("!");
        String body = deny ? raw.substring(1) : raw;
        if (body.length() < 3) return null;
        String value = body.substring(2);
        int at = value.indexOf('@');
        if (at >= 0) value = value.substring(0, at);
        if (value.isBlank()) return null;
        if (body.startsWith("i:")) {
            Item item = itemOf(value);
            return item == null ? null : new Rule(item, null, true, deny, fluidIn(item));
        }
        if (body.startsWith("t:")) {
            return new Rule(null, glob(value), value.indexOf(':') >= 0, deny, null);
        }
        if (body.startsWith("f:")) {
            Fluid fluid = fluidOf(value);
            return fluid == null ? null : new Rule(null, null, true, deny, fluid);
        }
        return null;
    }

    @Nullable
    private static Fluid fluidIn(Item item) {
        try {
            Storage<FluidVariant> storage = ContainerItemContext.withConstant(new ItemStack(item)).find(FluidStorage.ITEM);
            if (storage == null) return null;
            try (Transaction transaction = Transaction.openOuter()) {
                for (StorageView<FluidVariant> view : storage) {
                    if (!view.isResourceBlank() && view.getAmount() > 0L) {
                        return view.getResource().getFluid();
                    }
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    public boolean hasItemRules() {
        if (rules == null) rules = compile();
        for (Rule rule : rules) if (rule.forItems()) return true;
        return false;
    }

    public boolean acceptsFluid(@Nullable Fluid fluid) {
        if (fluid == null || isEmpty()) return fluid != null;
        if (rules == null) rules = compile();
        boolean anyFluid = false;
        boolean anyAllow = false;
        boolean matched = false;
        for (Rule rule : rules) {
            if (rule.fluid() == null) continue;
            anyFluid = true;
            if (!rule.deny()) anyAllow = true;
            if (rule.fluid().isSame(fluid)) {
                if (rule.deny()) return blacklist;
                matched = true;
            }
        }
        if (!anyFluid) return true;
        boolean accept = matched || !anyAllow;
        return blacklist != accept;
    }

    public boolean prefersFluid(@Nullable Fluid fluid) {
        if (fluid == null || blacklist || isEmpty() || !acceptsFluid(fluid)) return false;
        if (rules == null) rules = compile();
        for (Rule rule : rules) {
            if (rule.fluid() != null && !rule.deny() && rule.fluid().isSame(fluid)) return true;
        }
        return false;
    }

    @Nullable
    public static Fluid fluidOf(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null || !BuiltInRegistries.FLUID.containsKey(location)) return null;
        Fluid fluid = BuiltInRegistries.FLUID.get(location);
        return fluid == Fluids.EMPTY ? null : fluid;
    }

    public static String fluidEntry(Fluid fluid) {
        return "f:" + BuiltInRegistries.FLUID.getKey(fluid);
    }

    public static String chemicalEntry(String chemical) {
        return "c:" + chemical;
    }

    @Nullable
    public static String chemicalOfEntry(@Nullable String raw) {
        String body = body(raw);
        return body != null && body.startsWith("c:") && body.length() >= 4 ? body.substring(2) : null;
    }

    @Nullable
    public static Fluid fluidOfEntry(@Nullable String raw) {
        String body = body(raw);
        return body != null && body.startsWith("f:") ? fluidOf(body.substring(2)) : null;
    }

    static Pattern glob(String value) {
        String[] parts = value.split("\\*", -1);
        if (parts.length == 1) return Pattern.compile(Pattern.quote(value), 2);
        StringBuilder pattern = new StringBuilder(value.length() + 16);
        if (!parts[0].isEmpty()) pattern.append(Pattern.quote(parts[0]));
        for (int index = 1; index < parts.length - 1; index++) {
            if (!parts[index].isEmpty()) {
                pattern.append("(?>.*?").append(Pattern.quote(parts[index])).append(')');
            }
        }
        pattern.append(".*");
        String last = parts[parts.length - 1];
        if (!last.isEmpty()) pattern.append(Pattern.quote(last));
        return Pattern.compile(pattern.toString(), 34);
    }

    public static List<String> tagsOf(Item item) {
        List<String> tags = new ArrayList<>();
        try {
            BuiltInRegistries.ITEM.wrapAsHolder(item).tags()
                    .map(TagKey::location).map(ResourceLocation::toString).forEach(tags::add);
        } catch (Throwable ignored) {
            // Registry not ready or item unregistered.
        }
        Collections.sort(tags);
        return tags;
    }

    @Nullable
    public static Item itemOf(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        return location != null && BuiltInRegistries.ITEM.containsKey(location)
                ? BuiltInRegistries.ITEM.get(location) : null;
    }

    public static String itemEntry(Item item) {
        return "i:" + BuiltInRegistries.ITEM.getKey(item);
    }

    public static String tagEntry(String tag, @Nullable Item icon) {
        return "t:" + tag + (icon == null ? "" : "@" + BuiltInRegistries.ITEM.getKey(icon));
    }

    public static boolean denied(@Nullable String raw) {
        return raw != null && raw.startsWith("!");
    }

    @Nullable
    public static String body(@Nullable String raw) {
        if (raw == null) return null;
        return raw.startsWith("!") ? raw.substring(1) : raw;
    }

    @Nullable
    public static String flip(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return raw;
        return raw.startsWith("!") ? raw.substring(1) : "!" + raw;
    }

    @Nullable
    public static Item iconOf(@Nullable String raw) {
        if (raw == null) return null;
        Optional<Item> cached = ICONS.get(raw);
        if (cached != null) return cached.orElse(null);
        Item icon = parseIcon(raw);
        if (ICONS.size() > 4096) ICONS.clear();
        ICONS.put(raw, Optional.ofNullable(icon));
        return icon;
    }

    @Nullable
    private static Item parseIcon(String raw) {
        String body = body(raw);
        if (body == null || body.length() < 3) return null;
        String value = body.substring(2);
        int at = value.indexOf('@');
        if (body.startsWith("i:")) return itemOf(value);
        return at >= 0 ? itemOf(value.substring(at + 1)) : null;
    }

    @Nullable
    public static String tagOf(@Nullable String raw) {
        String body = body(raw);
        if (body == null || !body.startsWith("t:")) return null;
        String value = body.substring(2);
        int at = value.indexOf('@');
        return at >= 0 ? value.substring(0, at) : value;
    }

    public void save(CompoundTag tag) {
        ListTag list = new ListTag();
        int last = -1;
        for (int slot = 0; slot < entries.length; slot++) if (entries[slot] != null) last = slot;
        int size = last < 0 ? 0 : Math.max(Math.min(SLOTS, entries.length), last + 1);
        for (int slot = 0; slot < size; slot++) {
            list.add(StringTag.valueOf(entries[slot] == null ? "" : entries[slot]));
        }
        if (last >= 0) tag.put("filter", list);
        if (blacklist) tag.putBoolean("filterBlacklist", true);
    }

    public void load(CompoundTag tag) {
        Arrays.fill(entries, null);
        ListTag list = tag.getList("filter", 8);
        for (int slot = 0; slot < Math.min(entries.length, list.size()); slot++) {
            String value = list.getString(slot);
            entries[slot] = value.isEmpty() ? null : value;
        }
        blacklist = tag.getBoolean("filterBlacklist");
        changed();
    }

    private record Rule(@Nullable Item item, @Nullable Pattern tag, boolean withNamespace,
                        boolean deny, @Nullable Fluid fluid) {
        boolean forItems() {
            return item != null || tag != null;
        }
    }
}
