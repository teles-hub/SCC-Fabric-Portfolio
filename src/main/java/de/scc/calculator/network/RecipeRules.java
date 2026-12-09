package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Recipe and material rules of an SCC network, ported from SCC 1.6.5
 * {@code RecipeRules}.
 *
 * <p>The rule model, limits, encoding and application are unchanged. Two
 * source APIs do not exist in this slice: {@code NetworkView} is replaced by
 * {@link SccNetworkView} via {@link ControllerRegistry}, and {@code CraftStep}
 * is replaced by the minimal {@link CraftUse} record for the violation check.</p>
 */
public final class RecipeRules {
    public static final int MAX_RULES = 1000;
    public static final int MAX_ENTRIES = 24;
    public static final int MAX_NEVER = 128;
    public static final String RECIPE = "=";
    public static final String CAT = "@";
    public static final char MARK = '#';
    public static final String MAT = "~";
    public static final String MAT_ALL = "~*";
    public static final RecipeRules EMPTY = new RecipeRules();

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final Set<UUID> imported = new LinkedHashSet<>();

    public boolean isEmpty() { return rules.isEmpty(); }
    public int size() { return rules.size(); }
    public Collection<Rule> all() { return Collections.unmodifiableCollection(rules.values()); }

    @Nullable
    public Rule get(String key) { return key == null ? null : rules.get(key); }

    @Nullable
    public Rule forItem(@Nullable StackKey item) {
        return item != null && !rules.isEmpty() ? rules.get(item.encode()) : null;
    }

    @Nullable
    public Rule forCategory(@Nullable String category) {
        return category != null && !rules.isEmpty() ? rules.get(CAT + category) : null;
    }

    public boolean forbidsRecipe(@Nullable StackKey item, String typeId) {
        Rule rule = forItem(item);
        return rule != null && rule.never().contains(typeId);
    }

    public static String recipeEntry(String recipeId) {
        return RECIPE + recipeId.replace(",", "%2C");
    }

    public static boolean isRecipeEntry(@Nullable String entry) {
        return entry != null && entry.startsWith(RECIPE);
    }

    public static String recipeEntryName(String entry) {
        String value = entry.substring(RECIPE.length()).replace("%2C", ",");
        int separator = value.indexOf(':');
        return separator >= 0 && separator + 1 < value.length() ? value.substring(separator + 1) : value;
    }

    public boolean forbidsRecipeId(@Nullable StackKey item, @Nullable String recipeId) {
        if (recipeId == null) return false;
        Rule rule = forItem(item);
        return rule != null && !rule.never().isEmpty() && rule.never().contains(recipeEntry(recipeId));
    }

    @Nullable
    public String preferredRecipe(@Nullable StackKey item) {
        Rule rule = forItem(item);
        return rule != null && !rule.pick().isEmpty() ? rule.pick() : null;
    }

    public int categoryRank(@Nullable StackKey item, String category) {
        Rule rule = forItem(item);
        return rule == null ? Integer.MAX_VALUE : rule.rank(category);
    }

    public boolean hasOrder(@Nullable StackKey item) {
        Rule rule = forItem(item);
        return rule != null && !rule.order().isEmpty();
    }

    public boolean forbidsMachine(String category, String machine) {
        Rule rule = forCategory(category);
        return rule != null && rule.never().contains(machine);
    }

    @Nullable
    public String machinePick(String category) {
        Rule rule = forCategory(category);
        return rule != null && !rule.pick().isEmpty() ? rule.pick() : null;
    }

    public int machineRank(String category, String machine) {
        Rule rule = forCategory(category);
        return rule == null ? Integer.MAX_VALUE : rule.rank(machine);
    }

    public boolean hasMaterialRules() {
        for (Rule rule : rules.values()) if (rule.materialRule()) return true;
        return false;
    }

    public List<Rule> materialRules() {
        ArrayList<Rule> result = new ArrayList<>();
        Rule fallback = null;
        for (Rule rule : rules.values()) {
            if (!rule.materialRule()) continue;
            if (rule.materialTag().isEmpty()) fallback = rule;
            else result.add(rule);
        }
        if (fallback != null) result.add(fallback);
        return result;
    }

    public List<StackKey> preferredMaterials(List<StackKey> options) {
        if (options == null || options.size() < 2 || !hasMaterialRules()) return List.of();
        LinkedHashSet<String> encoded = new LinkedHashSet<>();
        for (StackKey option : options) if (option != null) encoded.add(option.encode());
        ArrayList<StackKey> result = new ArrayList<>();
        for (Rule rule : materialRules()) {
            String tag = rule.materialTag();
            if (!tag.isEmpty() && !tagCovers(tag, options)) continue;
            for (String key : rule.order()) {
                if (!encoded.contains(key)) continue;
                StackKey decoded = StackKey.decode(key);
                if (decoded != null && !result.contains(decoded)) result.add(decoded);
            }
        }
        return result;
    }

    private static boolean tagCovers(String tagId, List<StackKey> options) {
        ResourceLocation id = ResourceLocation.tryParse(tagId);
        if (id == null) return false;
        TagKey<net.minecraft.world.item.Item> tag = TagKey.create(Registries.ITEM, id);
        int covered = 0;
        for (StackKey option : options) {
            if (option != null && net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .wrapAsHolder(option.item()).is(tag)) covered++;
        }
        return covered > 0 && covered * 2 >= options.size();
    }

    @Nullable
    public String apply(String encoded, String by, long at) {
        if (encoded == null) return "bad";
        String[] parts = encoded.split("\t", -1);
        if (parts.length < 2 || parts[1].isEmpty() || parts[1].length() > 4000) return "bad";
        String key = parts[1];
        if (parts[0].equals("del")) {
            rules.remove(key);
            return null;
        }
        Rule existing = rules.get(key);
        if (existing == null && rules.size() >= MAX_RULES) return "full";
        String pick = existing == null ? "" : existing.pick();
        ArrayList<String> order = existing == null ? new ArrayList<>() : new ArrayList<>(existing.order());
        ArrayList<String> never = existing == null ? new ArrayList<>() : new ArrayList<>(existing.never());
        String value = parts.length > 2 ? parts[2] : "";
        switch (parts[0]) {
            case "pick" -> {
                pick = value;
                if (!value.isEmpty() && key.startsWith(CAT)) never.remove(value);
                else if (!value.isEmpty()) never.remove(recipeEntry(value));
            }
            case "front" -> {
                if (!valid(value)) return "bad";
                order.remove(value);
                order.add(0, value);
                never.remove(value);
            }
            case "move" -> {
                if (!valid(value)) return "bad";
                int index = order.indexOf(value);
                int direction = parts.length > 3 && parts[3].startsWith("-") ? -1 : 1;
                if (index < 0) {
                    order.add(value);
                    never.remove(value);
                } else {
                    int target = Math.max(0, Math.min(order.size() - 1, index + direction));
                    order.remove(index);
                    order.add(target, value);
                }
            }
            case "unrank" -> order.remove(value);
            case "never" -> {
                if (!valid(value)) return "bad";
                boolean add = parts.length > 3 && parts[3].equals("1");
                if (add) {
                    if (!never.contains(value)) never.add(value);
                    order.remove(value);
                    if (key.startsWith(CAT) && value.equals(pick)) pick = "";
                    if (!pick.isEmpty() && value.equals(recipeEntry(pick))) pick = "";
                } else {
                    never.remove(value);
                }
            }
            default -> {
                return "bad";
            }
        }
        while (order.size() > MAX_ENTRIES) order.remove(order.size() - 1);
        while (never.size() > MAX_NEVER) never.remove(never.size() - 1);
        Rule rule = new Rule(key, pick, order, never, by, at);
        if (rule.empty()) rules.remove(key);
        else rules.put(key, rule);
        return null;
    }

    private static boolean valid(@Nullable String entry) {
        return entry != null && !entry.isEmpty() && entry.length() <= 512 && entry.indexOf(',') < 0;
    }

    public int importFrom(UUID player, String data, String by, long at) {
        if (!imported.add(player)) return -1;
        int count = 0;
        for (String line : data.split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length >= 3 && parts[0].equals("pick") && !parts[2].isEmpty()
                    && !rules.containsKey(parts[1]) && apply(line, by, at) == null
                    && rules.containsKey(parts[1])) count++;
        }
        return count;
    }

    public RecipeRules copy() {
        RecipeRules copy = new RecipeRules();
        copy.rules.putAll(rules);
        return copy;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String dec(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    private static List<String> list(String encoded) {
        if (encoded.isEmpty()) return List.of();
        ArrayList<String> result = new ArrayList<>();
        for (String part : encoded.split(",")) if (!part.isEmpty()) result.add(part);
        return result;
    }

    public String encode() {
        StringBuilder result = new StringBuilder();
        for (Rule rule : rules.values()) {
            if (result.length() > 0) result.append('\n');
            result.append(enc(rule.key())).append('|').append(enc(rule.pick())).append('|')
                    .append(enc(String.join(",", rule.order()))).append('|')
                    .append(enc(String.join(",", rule.never()))).append('|')
                    .append(enc(rule.by())).append('|').append(rule.at());
        }
        return result.toString();
    }

    public static RecipeRules decode(@Nullable String encoded) {
        RecipeRules result = new RecipeRules();
        if (encoded != null && !encoded.isEmpty()) {
            for (String line : encoded.split("\n")) result.readLine(line);
        }
        return result;
    }

    private void readLine(String line) {
        String[] parts = line.split("\\|", -1);
        if (parts.length < 4) return;
        String key = dec(parts[0]);
        if (key.isEmpty() || rules.size() >= MAX_RULES) return;
        long at = 0L;
        if (parts.length > 5) {
            try { at = Long.parseLong(parts[5]); } catch (NumberFormatException ignored) { }
        }
        Rule rule = new Rule(key, dec(parts[1]), list(dec(parts[2])), list(dec(parts[3])),
                parts.length > 4 ? dec(parts[4]) : "", at);
        if (!rule.empty()) rules.put(key, rule);
    }

    public void wireMarks(StringBuilder target) {
        for (Rule rule : rules.values()) {
            if (target.length() > 0) target.append(' ');
            target.append(MARK).append(enc(rule.key())).append('|').append(enc(rule.pick())).append('|')
                    .append(enc(String.join(",", rule.order()))).append('|')
                    .append(enc(String.join(",", rule.never())));
        }
    }

    public void readMark(String mark) {
        if (mark.length() > 1 && mark.charAt(0) == MARK) readLine(mark.substring(1));
    }

    public String importedText() {
        StringBuilder result = new StringBuilder();
        for (UUID player : imported) {
            if (result.length() > 0) result.append(',');
            result.append(player);
        }
        return result.toString();
    }

    public void readImported(@Nullable String encoded) {
        imported.clear();
        if (encoded == null || encoded.isEmpty()) return;
        for (String part : encoded.split(",")) {
            try { imported.add(UUID.fromString(part)); } catch (IllegalArgumentException ignored) { }
        }
    }

    public void loadFrom(RecipeRules other) {
        rules.clear();
        rules.putAll(other.rules);
    }

    public static RecipeRules of(@Nullable SccNetworkView view) {
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        return controllers.isEmpty() ? EMPTY : controllers.get(0).recipeRules();
    }

    /** Minimal replacement for the original CraftStep in the violation check. */
    public record CraftUse(StackKey output, String typeId, @Nullable String recipeId) { }

    @Nullable
    public String violation(List<CraftUse> steps) {
        if (rules.isEmpty()) return null;
        for (CraftUse step : steps) {
            if (forbidsRecipe(step.output(), step.typeId()) || forbidsRecipeId(step.output(), step.recipeId())) {
                return step.output().encode() + "|" + step.typeId();
            }
        }
        return null;
    }

    public record Rule(String key, String pick, List<String> order, List<String> never, String by, long at) {
        public Rule {
            pick = pick == null ? "" : pick;
            order = order == null ? List.of() : List.copyOf(order);
            never = never == null ? List.of() : List.copyOf(never);
            by = by == null ? "" : by;
            key = key == null ? "" : key;
        }

        public boolean machineRule() { return key.startsWith(CAT); }
        public boolean materialRule() { return key.startsWith(MAT); }

        public String materialTag() {
            return materialRule() && key.startsWith("~#") ? key.substring("~".length() + 1) : "";
        }

        public String category() { return machineRule() ? key.substring(1) : ""; }

        @Nullable
        public StackKey item() {
            return !machineRule() && !materialRule() ? StackKey.decode(key) : null;
        }

        boolean empty() { return pick.isEmpty() && order.isEmpty() && never.isEmpty(); }

        public int rank(String entry) {
            int index = order.indexOf(entry);
            return index < 0 ? Integer.MAX_VALUE : index;
        }
    }
}
