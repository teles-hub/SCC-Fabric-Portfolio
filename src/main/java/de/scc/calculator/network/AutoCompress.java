package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Fabric port of SCC 1.6.5 {@code AutoCompress}: builds the reversible 9-to-1
 * and 4-to-1 recipe table of the server and uses it to pack and split item
 * families on a network.
 *
 * <p>The original {@code NetworkView} is {@link SccNetworkView} here. That view
 * has no compression cache, controllers list, stock snapshot or {@code giveBack},
 * so this port computes the active table from {@link ControllerRegistry},
 * reads contents on demand and drops leftovers through a local helper.</p>
 */
public final class AutoCompress {
    public static final TagKey<Item> NO_COMPRESS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("scc", "no_compress"));
    public static final int OFF = 0;
    public static final int MAX = 1;
    public static final int KEEP_64 = 2;
    public static final int KEEP_256 = 3;
    public static final int MODES = 4;
    private static final int[] KEEP = {0, 0, 64, 256};
    static final int OPS_PER_SECOND = 8;
    private static final int MAX_DEPTH = 8;
    private static final Table EMPTY = new Table(Map.of(), List.of());
    @Nullable
    private static RecipeManager builtFor;
    private static Table table = EMPTY;
    private static final Map<SccNetworkView, Integer> CURSOR = new WeakHashMap<>();
    private static final Map<SccNetworkView, CachedTable> ACTIVE = new WeakHashMap<>();
    static final long ENDLESS = 1_000_000_000L;

    private AutoCompress() {
    }

    private record CachedTable(long at, @Nullable Table table) {
    }

    public static int keepOf(int mode) {
        return mode >= 0 && mode < KEEP.length ? KEEP[mode] : 0;
    }

    public static synchronized Table table(@Nullable MinecraftServer server) {
        if (server == null) {
            return EMPTY;
        }

        RecipeManager recipes = server.getRecipeManager();
        if (recipes == builtFor) {
            return table;
        }

        long started = System.nanoTime();

        Table built;
        try {
            built = build(recipes, server);
        } catch (Throwable failure) {
            SccLog.caught("compress", "reading the crafting recipes", failure);
            built = EMPTY;
        }

        builtFor = recipes;
        table = built;
        SccLog.info("compress", "found " + built.ordered.size() + " reversible 9er/4er recipe pairs in "
                + (System.nanoTime() - started) / 1_000_000L + " ms");
        return table;
    }

    private static Table build(RecipeManager recipes, MinecraftServer server) {
        RegistryAccess registries = server.registryAccess();
        Map<Item, List<Rev>> revsByLower = new HashMap<>();
        List<RecipeHolder<CraftingRecipe>> reversibles = new ArrayList<>();

        for (RecipeHolder<CraftingRecipe> holder : recipes.getAllRecipesFor(RecipeType.CRAFTING)) {
            try {
                CraftingRecipe recipe = holder.value();
                if (recipe.isSpecial()) {
                    continue;
                }
                ItemStack result = recipe.getResultItem(registries);
                if (result.isEmpty() || !result.getComponentsPatch().isEmpty()) {
                    continue;
                }
                List<Ingredient> ingredients = filled(recipe.getIngredients());
                if (ingredients.size() == 1 && (result.getCount() == 9 || result.getCount() == 4)) {
                    for (ItemStack option : ingredients.get(0).getItems()) {
                        if (!option.isEmpty() && option.getItem() != result.getItem()) {
                            revsByLower.computeIfAbsent(option.getItem(), ignored -> new ArrayList<>())
                                    .add(new Rev(result.getItem(), result.getCount()));
                        }
                    }
                } else if ((ingredients.size() == 9 || ingredients.size() == 4) && result.getCount() == 1) {
                    reversibles.add(holder);
                }
            } catch (Throwable ignored) {
            }
        }

        Map<Item, Set<Pair>> byUpper = new LinkedHashMap<>();
        Map<Item, Set<Pair>> byLower = new LinkedHashMap<>();

        for (RecipeHolder<CraftingRecipe> holder : reversibles) {
            try {
                CraftingRecipe recipe = holder.value();
                Item output = recipe.getResultItem(registries).getItem();
                List<Rev> revs = revsByLower.get(output);
                if (revs == null) {
                    continue;
                }
                List<Ingredient> ingredients = filled(recipe.getIngredients());
                for (Rev rev : revs) {
                    if (rev.n() != ingredients.size() || rev.lower() == output) {
                        continue;
                    }
                    ItemStack candidate = new ItemStack(rev.lower());
                    boolean matches = true;
                    for (Ingredient ingredient : ingredients) {
                        if (!ingredient.test(candidate)) {
                            matches = false;
                            break;
                        }
                    }
                    if (matches) {
                        Pair pair = new Pair(rev.lower(), output, rev.n());
                        byUpper.computeIfAbsent(output, ignored -> new HashSet<>()).add(pair);
                        byLower.computeIfAbsent(rev.lower(), ignored -> new HashSet<>()).add(pair);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        Set<Pair> chosen = new HashSet<>();
        for (Set<Pair> candidates : byUpper.values()) {
            Pair unique = unique(candidates, true);
            if (unique != null) {
                chosen.add(unique);
            }
        }

        Map<Item, Pair> chain = new HashMap<>();
        for (Map.Entry<Item, Set<Pair>> entry : byLower.entrySet()) {
            Set<Pair> retained = new HashSet<>(entry.getValue());
            retained.retainAll(chosen);
            Pair unique = unique(retained, false);
            if (unique != null && !excluded(unique.lower()) && !excluded(unique.upper())) {
                chain.put(entry.getKey(), unique);
            }
        }

        for (Pair pair : new ArrayList<>(chain.values())) {
            int depth = 0;
            Item walk = pair.upper();
            boolean loops = false;
            while (walk != null && depth < MAX_DEPTH) {
                if (walk == pair.lower()) {
                    loops = true;
                    break;
                }
                Pair next = chain.get(walk);
                walk = next == null ? null : next.upper();
                depth++;
            }
            if (loops || depth >= MAX_DEPTH) {
                chain.remove(pair.lower());
            }
        }

        Map<Item, Integer> below = new HashMap<>();
        List<Pair> ordered = new ArrayList<>();
        for (Pair pair : chain.values()) {
            below.put(pair.lower(), belowOf(pair.lower(), chain, 0));
            ordered.add(pair);
        }
        ordered.sort((left, right) -> {
            int byDepth = Integer.compare(below.getOrDefault(left.lower(), 0), below.getOrDefault(right.lower(), 0));
            return byDepth != 0 ? byDepth
                    : BuiltInRegistries.ITEM.getKey(left.lower()).toString()
                            .compareTo(BuiltInRegistries.ITEM.getKey(right.lower()).toString());
        });
        return new Table(Map.copyOf(chain), List.copyOf(ordered));
    }

    private static int belowOf(Item item, Map<Item, Pair> chain, int depth) {
        if (depth > MAX_DEPTH) {
            return 0;
        }
        for (Pair pair : chain.values()) {
            if (pair.upper() == item) {
                return 1 + belowOf(pair.lower(), chain, depth + 1);
            }
        }
        return 0;
    }

    private static List<Ingredient> filled(List<Ingredient> ingredients) {
        List<Ingredient> result = new ArrayList<>(ingredients.size());
        for (Ingredient ingredient : ingredients) {
            if (ingredient != null && !ingredient.isEmpty()) {
                result.add(ingredient);
            }
        }
        return result;
    }

    @Nullable
    private static Pair unique(Set<Pair> pairs, boolean flag) {
        if (pairs.isEmpty()) {
            return null;
        }
        if (pairs.size() == 1) {
            return pairs.iterator().next();
        }
        Pair candidate = null;
        for (Pair pair : pairs) {
            String lowerNamespace = BuiltInRegistries.ITEM.getKey(pair.lower()).getNamespace();
            String upperNamespace = BuiltInRegistries.ITEM.getKey(pair.upper()).getNamespace();
            if (lowerNamespace.equals(upperNamespace)) {
                if (candidate != null) {
                    return null;
                }
                candidate = pair;
            }
        }
        return candidate;
    }

    private static boolean excluded(Item item) {
        return item.builtInRegistryHolder().is(NO_COMPRESS);
    }

    public static int modeOf(@Nullable SccNetworkView view) {
        if (view == null) {
            return OFF;
        }
        for (CalculatorControllerBlockEntity controller : ControllerRegistry.controllers(view)) {
            if (!controller.isRemoved()) {
                int mode = controller.compressMode();
                if (mode != 0) {
                    return mode;
                }
            }
        }
        return OFF;
    }

    /**
     * The compression table in force on this view, cached per game tick like the
     * original {@code NetworkView.compression()}.
     */
    @Nullable
    static Table activeTable(SccNetworkView view) {
        if (!(view.level() instanceof ServerLevel server)) {
            return null;
        }
        long now = server.getGameTime();
        synchronized (ACTIVE) {
            CachedTable cached = ACTIVE.get(view);
            if (cached != null && cached.at() == now) {
                return cached.table();
            }
            Table found = modeOf(view) == 0 ? null : table(server.getServer());
            if (found != null && found.isEmpty()) {
                found = null;
            }
            ACTIVE.put(view, new CachedTable(now, found));
            return found;
        }
    }

    static long virtual(SccNetworkView view, StackKey key) {
        Table table = activeTable(view);
        if (table != null && key != null && key.plain()) {
            Pair pair = table.byLower.get(key.item());
            if (pair == null) {
                return 0L;
            }
            long count = view.count(StackKey.of(pair.upper()));
            if (count <= 0L) {
                return 0L;
            }
            return count > Long.MAX_VALUE / pair.n() ? 4_611_686_018_427_387_903L : count * pair.n();
        }
        return 0L;
    }

    static long claimedBelow(SccNetworkView view, StackKey key) {
        Table table = activeTable(view);
        if (table != null && key != null && key.plain()) {
            Pair pair = table.byUpper.get(key.item());
            if (pair == null) {
                return 0L;
            }
            long missing = shortfall(view, table, pair.lower(), 0);
            return missing <= 0L ? 0L : (missing + pair.n() - 1L) / pair.n();
        }
        return 0L;
    }

    private static long shortfall(SccNetworkView view, Table table, Item item, int depth) {
        StackKey key = StackKey.of(item);
        long reserved = view.reserved(key);
        Pair pair = depth < MAX_DEPTH ? table.byUpper.get(item) : null;
        if (pair != null) {
            long below = shortfall(view, table, pair.lower(), depth + 1);
            if (below > 0L) {
                reserved += (below + pair.n() - 1L) / pair.n();
            }
        }
        return reserved <= 0L ? 0L : reserved - view.count(key);
    }

    static int unpack(SccNetworkView view, StackKey key, int amount) {
        return unpack(view, key, amount, 0);
    }

    private static int unpack(SccNetworkView view, StackKey key, int amount, int depth) {
        if (amount <= 0 || depth > MAX_DEPTH || key == null || !key.plain()) {
            return 0;
        }
        Table table = activeTable(view);
        if (table == null) {
            return 0;
        }
        Pair pair = table.byLower.get(key.item());
        if (pair == null) {
            return 0;
        }
        StackKey upper = StackKey.of(pair.upper());
        long available = view.count(upper) - view.reserved(upper);
        if (available <= 0L) {
            return 0;
        }
        int wanted = (int) Math.min(Math.min(available, (amount + pair.n() - 1) / pair.n()), 4096L);
        ItemStack extracted = view.extract(upper, upper.stack(1), wanted, false);
        int got = extracted.getCount();
        if (got <= 0) {
            return 0;
        }
        int total = got * pair.n();
        int stored = storeAll(view, key, total);
        if (stored < total) {
            int left = total - stored;
            int upperLeft = left / pair.n();
            int lowerLeft = left % pair.n();
            if (upperLeft > 0) {
                putBack(view, upper, upperLeft);
            }
            if (lowerLeft > 0) {
                putBack(view, key, lowerLeft);
            }
            stored += lowerLeft;
        }
        if (SccLog.on()) {
            SccLog.info("compress", "split " + got + "x " + name(pair.upper()) + " into " + total + "x "
                    + name(pair.lower()) + " on demand (" + stored + " stored)");
        }
        return stored;
    }

    public static int tick(CalculatorControllerBlockEntity controller, SccNetworkView view) {
        if (!(controller.getLevel() instanceof ServerLevel server)) {
            return 0;
        }
        int mode = modeOf(view);
        if (mode == 0 || !view.online()) {
            return 0;
        }
        Table built = table(server.getServer());
        if (built.isEmpty()) {
            return 0;
        }

        int keep = keepOf(mode);
        Map<StackKey, Long> stock = view.itemContents();
        List<Pair> ordered = built.ordered;
        int size = ordered.size();
        int cursor = CURSOR.getOrDefault(view, 0);
        if (cursor >= size) {
            cursor = 0;
        }

        List<Pair> ready = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            Pair pair = ordered.get((cursor + index) % size);
            Long count = stock.get(StackKey.of(pair.lower()));
            if (count != null && count >= (long) keep + pair.n()) {
                ready.add(pair);
            }
        }

        int done = 0;
        int next = cursor;
        for (Pair pair : ready) {
            if (done >= OPS_PER_SECOND) {
                break;
            }
            if (compress(view, server, controller.getBlockPos(), pair, keep)) {
                done++;
            }
            next = ordered.indexOf(pair) + 1;
        }
        CURSOR.put(view, done >= OPS_PER_SECOND ? next % Math.max(1, size) : 0);
        return done;
    }

    static boolean compress(SccNetworkView view, ServerLevel level, BlockPos pos, Pair pair, int keep) {
        StackKey lower = StackKey.of(pair.lower());
        StackKey upper = StackKey.of(pair.upper());
        if (creative(view, lower)) {
            return false;
        }

        long raw = view.count(lower);
        long spare = raw - view.reserved(lower) - keep;
        long crafts = spare / pair.n();
        if (crafts <= 0L) {
            return false;
        }

        int maxStack = Math.max(1, new ItemStack(pair.upper()).getMaxStackSize());
        int wanted = (int) Math.min(crafts, maxStack);
        ItemStack refused = view.insert(upper.stack(wanted), true);
        wanted -= refused.getCount();
        if (wanted <= 0) {
            return false;
        }

        ItemStack extracted = view.extract(lower, lower.stack(1), wanted * pair.n(), false);
        int got = extracted.getCount();
        if (got <= 0) {
            return false;
        }

        int whole = got / pair.n();
        int rest = got % pair.n();
        if (rest > 0) {
            putBack(view, lower, rest);
        }
        if (whole <= 0) {
            return false;
        }

        int stored = storeAll(view, upper, whole);
        if (stored < whole) {
            putBack(view, lower, (whole - stored) * pair.n());
        }
        if (SccLog.on()) {
            SccLog.info("compress", "packed " + stored * pair.n() + "x " + name(pair.lower())
                    + " into " + stored + "x " + name(pair.upper()));
        }
        return stored > 0;
    }

    private static boolean creative(SccNetworkView view, StackKey key) {
        for (SccStorageConnectorBlockEntity connector : view.connectors()) {
            if (connector instanceof CreativeStorageBlockEntity creative && creative.count(key) > 0L) {
                return true;
            }
        }
        // The original also protected a single connector holding ENDLESS items.
        // The aggregate is the closest per-storage measure SccNetworkView exposes.
        return view.count(key) >= ENDLESS;
    }

    private static int storeAll(SccNetworkView view, StackKey key, int amount) {
        int max = Math.max(1, key.stack(1).getMaxStackSize());
        int stored = 0;
        while (stored < amount) {
            int chunk = Math.min(max, amount - stored);
            ItemStack refused = view.insert(key.stack(chunk), false);
            int moved = chunk - refused.getCount();
            stored += moved;
            if (moved < chunk) {
                break;
            }
        }
        return stored;
    }

    private static void putBack(SccNetworkView view, StackKey key, int amount) {
        int stored = storeAll(view, key, amount);
        int left = amount - stored;
        if (left <= 0) {
            return;
        }
        int max = Math.max(1, key.stack(1).getMaxStackSize());
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        CalculatorControllerBlockEntity controller = controllers.isEmpty() ? null : controllers.get(0);
        Level level = controller == null ? view.level() : controller.getLevel();
        BlockPos pos = controller == null ? null : controller.getBlockPos();
        while (left > 0) {
            int chunk = Math.min(max, left);
            giveBack(view, key.stack(chunk), level, pos);
            left -= chunk;
        }
    }

    private static void giveBack(SccNetworkView view, ItemStack stack, @Nullable Level level, @Nullable BlockPos pos) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ItemStack remainder = view.insert(stack, false);
        if (remainder.isEmpty()) {
            return;
        }
        String label = remainder.getCount() + "x " + remainder.getHoverName().getString();
        if (level != null && pos != null) {
            Block.popResource(level, pos, remainder);
            SccLog.warn("storage", label + " did not fit into the network - now lying at " + pos);
        } else {
            SccLog.warn("storage", "LOST: " + label + " - no storage and no place to put it");
        }
    }

    private static String name(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static String syncText(@Nullable SccNetworkView view) {
        if (view == null) {
            return "";
        }
        Table table = activeTable(view);
        if (table == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Pair pair : table.ordered) {
            if (view.count(StackKey.of(pair.upper())) > 0L) {
                text.append(name(pair.upper())).append('>').append(name(pair.lower()))
                        .append('*').append(pair.n()).append('\n');
            }
        }
        return text.toString();
    }

    public static Map<Item, Pair> parse(@Nullable String encoded) {
        Map<Item, Pair> result = new HashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return result;
        }
        for (String line : encoded.split("\n")) {
            int arrow = line.indexOf('>');
            int star = line.lastIndexOf('*');
            if (arrow <= 0 || star <= arrow) {
                continue;
            }
            ResourceLocation upperId = ResourceLocation.tryParse(line.substring(0, arrow));
            ResourceLocation lowerId = ResourceLocation.tryParse(line.substring(arrow + 1, star));
            if (upperId == null || lowerId == null
                    || !BuiltInRegistries.ITEM.containsKey(upperId)
                    || !BuiltInRegistries.ITEM.containsKey(lowerId)) {
                continue;
            }
            try {
                int n = Integer.parseInt(line.substring(star + 1).trim());
                if (n >= 2 && n <= 9) {
                    Item lower = BuiltInRegistries.ITEM.get(lowerId);
                    result.put(lower, new Pair(lower, BuiltInRegistries.ITEM.get(upperId), n));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    public static void expand(Map<StackKey, Long> counts, Map<Item, Pair> pairs) {
        if (pairs.isEmpty() || counts.isEmpty()) {
            return;
        }
        Map<Item, Long> memo = new HashMap<>();
        for (Pair pair : pairs.values()) {
            long total = totalOf(pair.lower(), counts, pairs, memo, 0);
            StackKey key = StackKey.of(pair.lower());
            if (total > counts.getOrDefault(key, 0L)) {
                counts.put(key, total);
            }
        }
    }

    private static long totalOf(Item item, Map<StackKey, Long> counts, Map<Item, Pair> pairs,
                                Map<Item, Long> memo, int depth) {
        Long cached = memo.get(item);
        if (cached != null) {
            return cached;
        }
        long own = Math.max(0L, counts.getOrDefault(StackKey.of(item), 0L));
        Pair pair = pairs.get(item);
        long total = own;
        if (pair != null && depth < MAX_DEPTH) {
            long below = totalOf(pair.upper(), counts, pairs, memo, depth + 1);
            total = below > 2_305_843_009_213_693_951L / pair.n()
                    ? 2_305_843_009_213_693_951L
                    : own + below * pair.n();
        }
        memo.put(item, total);
        return total;
    }

    public record Pair(Item lower, Item upper, int n) {
    }

    private record Rev(Item lower, int n) {
    }

    public static final class Table {
        final Map<Item, Pair> byLower;
        final List<Pair> ordered;
        final Map<Item, Pair> byUpper;

        Table(Map<Item, Pair> byLower, List<Pair> ordered) {
            this.byLower = byLower;
            this.ordered = ordered;
            Map<Item, Pair> upper = new HashMap<>();
            for (Pair pair : byLower.values()) {
                upper.put(pair.upper(), pair);
            }
            this.byUpper = Map.copyOf(upper);
        }

        @Nullable
        public Pair upperOf(Item item) {
            return byLower.get(item);
        }

        public List<Pair> pairs() {
            return ordered;
        }

        public boolean isEmpty() {
            return ordered.isEmpty();
        }
    }
}
