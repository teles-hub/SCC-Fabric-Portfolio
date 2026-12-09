package de.scc.calculator.network;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Fabric port of SCC's nine-slot item filter used by the Constructor, the
 * Destructor and the Item Collector.
 *
 * <p>Entries keep the original string format: {@code i:namespace:path} for one
 * item, {@code t:tag} (optionally {@code t:tag@namespace:item}) for a tag glob
 * and a leading {@code !} to deny an entry. Fluid/chemical rules of the original
 * are not part of this port because none of the ported machines handle fluids or
 * chemicals.</p>
 */
public final class ConstructorFilter {
    public static final int SLOTS = 9;
    public static final int MAX_LENGTH = 200;

    private static final Map<String, Optional<Item>> ICONS = new ConcurrentHashMap<>();

    private final String[] entries;
    private boolean blacklist;
    @Nullable private List<Rule> rules;
    private final Map<Item, Boolean> cache = new IdentityHashMap<>();

    public ConstructorFilter() {
        this(SLOTS);
    }

    public ConstructorFilter(int size) {
        this.entries = new String[Math.max(1, size)];
    }

    public int size() {
        return entries.length;
    }

    @Nullable
    public String entry(int index) {
        return index >= 0 && index < entries.length ? entries[index] : null;
    }

    public void set(int index, @Nullable String value) {
        if (index < 0 || index >= entries.length) return;
        if (value != null && (value.isBlank() || value.length() > MAX_LENGTH)) value = null;
        entries[index] = value;
        changed();
    }

    public boolean blacklist() {
        return blacklist;
    }

    public void setBlacklist(boolean value) {
        if (blacklist == value) return;
        blacklist = value;
        changed();
    }

    public boolean isEmpty() {
        for (String entry : entries) if (entry != null) return false;
        return true;
    }

    public int firstFree() {
        for (int i = 0; i < entries.length; i++) if (entries[i] == null) return i;
        return -1;
    }

    private void changed() {
        cache.clear();
        rules = null;
    }

    /** Server-authoritative whitelist/blacklist decision for one stack. */
    public boolean accepts(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (isEmpty()) return true;
        Item item = stack.getItem();
        Boolean cached = cache.get(item);
        if (cached != null) return cached;
        boolean result = decide(item);
        cache.put(item, result);
        return result;
    }

    private boolean decide(Item item) {
        if (rules == null) rules = compile();
        boolean hasAllow = false;
        boolean matchedAllow = false;
        for (Rule rule : rules) {
            if (rule.deny()) {
                if (hits(rule, item)) return blacklist;
            } else {
                hasAllow = true;
                if (hits(rule, item)) matchedAllow = true;
            }
        }
        boolean listed = matchedAllow || !hasAllow;
        return blacklist != listed;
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
    private static Rule parse(@Nullable String value) {
        if (value == null) return null;
        boolean deny = value.startsWith("!");
        String body = deny ? value.substring(1) : value;
        if (body.length() < 3) return null;
        String payload = body.substring(2);
        int at = payload.indexOf('@');
        if (at >= 0) payload = payload.substring(0, at);
        if (payload.isBlank()) return null;
        if (body.startsWith("i:")) {
            Item item = itemOf(payload);
            return item == null ? null : new Rule(item, null, true, deny);
        }
        if (body.startsWith("t:")) {
            return new Rule(null, glob(payload), payload.indexOf(':') >= 0, deny);
        }
        return null;
    }

    /** Converts a wildcard tag expression into a regex, matching the original glob. */
    static Pattern glob(String expression) {
        String[] parts = expression.split("\\*", -1);
        if (parts.length == 1) return Pattern.compile(Pattern.quote(expression));
        StringBuilder pattern = new StringBuilder(expression.length() + 16);
        if (!parts[0].isEmpty()) pattern.append(Pattern.quote(parts[0]));
        for (int i = 1; i < parts.length - 1; i++) {
            if (!parts[i].isEmpty()) pattern.append("(?>.*?)").append(Pattern.quote(parts[i]));
        }
        pattern.append(".*");
        String tail = parts[parts.length - 1];
        if (!tail.isEmpty()) pattern.append(Pattern.quote(tail));
        return Pattern.compile(pattern.toString());
    }

    public static List<String> tagsOf(Item item) {
        List<String> tags = new ArrayList<>();
        try {
            BuiltInRegistries.ITEM.wrapAsHolder(item).tags()
                    .map(TagKey::location).map(ResourceLocation::toString).forEach(tags::add);
        } catch (RuntimeException ignored) {
            // Unbound registries during early data loading: no tags are known yet.
        }
        Collections.sort(tags);
        return tags;
    }

    @Nullable
    public static Item itemOf(String value) {
        ResourceLocation id = ResourceLocation.tryParse(value);
        return id != null && BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.get(id) : null;
    }

    public static String itemEntry(Item item) {
        return "i:" + BuiltInRegistries.ITEM.getKey(item);
    }

    public static String tagEntry(String tag, @Nullable Item icon) {
        return "t:" + tag + (icon == null ? "" : "@" + BuiltInRegistries.ITEM.getKey(icon));
    }

    public static boolean denied(@Nullable String value) {
        return value != null && value.startsWith("!");
    }

    @Nullable
    public static String body(@Nullable String value) {
        if (value == null) return null;
        return value.startsWith("!") ? value.substring(1) : value;
    }

    @Nullable
    public static String flip(@Nullable String value) {
        if (value == null || value.isBlank()) return value;
        return value.startsWith("!") ? value.substring(1) : "!" + value;
    }

    @Nullable
    public static Item iconOf(@Nullable String value) {
        if (value == null) return null;
        Optional<Item> cached = ICONS.get(value);
        if (cached != null) return cached.orElse(null);
        Item icon = parseIcon(value);
        if (ICONS.size() > 4096) ICONS.clear();
        ICONS.put(value, Optional.ofNullable(icon));
        return icon;
    }

    @Nullable
    private static Item parseIcon(String value) {
        String body = body(value);
        if (body == null || body.length() < 3) return null;
        String payload = body.substring(2);
        int at = payload.indexOf('@');
        if (body.startsWith("i:")) return itemOf(payload);
        return at >= 0 ? itemOf(payload.substring(at + 1)) : null;
    }

    @Nullable
    public static String tagOf(@Nullable String value) {
        String body = body(value);
        if (body == null || !body.startsWith("t:")) return null;
        String payload = body.substring(2);
        int at = payload.indexOf('@');
        return at >= 0 ? payload.substring(0, at) : payload;
    }

    /** Saves under the original SCC NBT keys so old worlds keep their filters. */
    public void save(CompoundTag tag) {
        ListTag list = new ListTag();
        int last = -1;
        for (int i = 0; i < entries.length; i++) if (entries[i] != null) last = i;
        int size = last < 0 ? 0 : Math.max(Math.min(SLOTS, entries.length), last + 1);
        for (int i = 0; i < size; i++) {
            list.add(StringTag.valueOf(entries[i] == null ? "" : entries[i]));
        }
        if (last >= 0) tag.put("filter", list);
        if (blacklist) tag.putBoolean("filterBlacklist", true);
    }

    public void load(CompoundTag tag) {
        java.util.Arrays.fill(entries, null);
        ListTag list = tag.getList("filter", 8);
        for (int i = 0; i < Math.min(entries.length, list.size()); i++) {
            String value = list.getString(i);
            entries[i] = value.isEmpty() ? null : value;
        }
        blacklist = tag.getBoolean("filterBlacklist");
        changed();
    }

    private record Rule(@Nullable Item item, @Nullable Pattern tag, boolean withNamespace, boolean deny) { }
}
