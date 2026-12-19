package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.CustomRecipeBook;
import de.scc.calculator.network.StorageTier;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.registry.SccStorageBlocks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side terminal row model, ported from SCC 1.7.1 {@code TerminalList}.
 *
 * <p>Fabric adaptation: the original read a live {@code TerminalBlockEntity};
 * the port receives the bounded {@link TerminalSnapshotPayload}. Item, fluid,
 * chemical, source and soul rows already arrive in that snapshot, so the
 * original's separate {@code fluidRows}/{@code chemicalRows}/{@code sourceRow}/
 * {@code soulRow} collectors collapse into kind-aware matching of snapshot
 * entries. {@link #keyOf(TerminalSnapshotPayload.Entry)} is the single place
 * that resolves an entry back to a {@link StackKey}.</p>
 *
 * <p>What the Fabric model does not carry is documented here rather than
 * stubbed: the trade book and the AE2 book are not consulted by this list;
 * Mekanism chemical names, so {@link #chemicalName(String)} falls back to the id;
 * and the {@code CraftSim} recursive craft simulation is not wired here, so
 * {@code askCraft} can only check the analysis book and can neither leave a
 * candidate pending nor run the rejected-item diagnostics. Reserved amounts do
 * arrive, in the bounded snapshot;
 * {@link #reservedMap(TerminalSnapshotPayload)} is the original terminal's
 * {@code allReservedMap()}.</p>
 */
public final class TerminalList {
    private static final int MAX_CRAFTABLE = 1500;
    private static final Map<StackKey, String> NAMES = new IdentityHashMap<>();
    private static final Map<StackKey, String> LOWER = new IdentityHashMap<>();
    private static String cachedQuery = null;
    private static SearchQuery parsedQuery = null;
    private static List<StackKey> cachedCraftable = List.of();
    private static int cachedBookSize = -1;
    public static int lastCandidates;
    public static int lastPending;
    public static int lastRejected;
    public static final List<String> lastRejectedNames = new ArrayList<>();
    private static final long INLINE_NANOS = 2_000_000L;
    private static volatile Set<StackKey> familyRows = Set.of();
    private static final Map<String, String> CHEM_NAMES = new HashMap<>();
    private static StackKey[] indexKeys = new StackKey[0];
    private static String[] indexNames = new String[0];
    private static int indexFilled;
    private static int indexBookSize = -1;

    private TerminalList() {
    }

    public static List<TerminalSnapshotPayload.Entry> build(TerminalSnapshotPayload snapshot, String query,
                                                            SortMode sort, boolean craftable) {
        return build(snapshot, query, sort, craftable, false);
    }

    public static List<TerminalSnapshotPayload.Entry> build(TerminalSnapshotPayload snapshot, String query,
                                                            SortMode sort, boolean craftable, boolean askCraft) {
        ArrayList<TerminalSnapshotPayload.Entry> rows = new ArrayList<>();
        if (snapshot == null) {
            return rows;
        }

        SearchQuery parsed = queryFor(query);
        SearchQuery.allowInline(parsed.isSlow() ? INLINE_NANOS : 0L);

        try {
            return buildList(snapshot, parsed, sort, craftable, askCraft);
        } finally {
            SearchQuery.endInline();
        }
    }

    private static List<TerminalSnapshotPayload.Entry> buildList(TerminalSnapshotPayload snapshot, SearchQuery query,
                                                                 SortMode sort, boolean craftable, boolean askCraft) {
        ArrayList<TerminalSnapshotPayload.Entry> rows = new ArrayList<>();
        HashSet<StackKey> seen = new HashSet<>();

        for (TerminalSnapshotPayload.Entry entry : snapshot.entries()) {
            if (entry.count() > 0L && matchesEntry(entry, query)) {
                rows.add(entry);
                StackKey key = keyOf(entry);
                if (key != null) {
                    seen.add(key);
                }
            }
        }

        Map<StackKey, Long> reserved = SccConfig.get().showReservedSeparately ? reservedMap(snapshot) : Map.of();
        rows.sort(reserved.isEmpty()
                ? sort.comparator()
                : sort.comparator(entry -> countWithoutReserved(entry, reserved)));
        if (!craftable) {
            return rows;
        }

        RecipeBook book = AnalysisManager.get().book();
        SccConfig config = SccConfig.get();
        ArrayList<TerminalSnapshotPayload.Entry> craftables = new ArrayList<>();
        lastCandidates = 0;
        lastPending = 0;
        lastRejected = 0;
        lastRejectedNames.clear();

        for (StackKey key : craftableFor(query)) {
            if (seen.contains(key) || config.isHiddenCraftable(key.item())) {
                continue;
            }

            lastCandidates++;
            if (askCraft && (book == null || !book.isCraftable(key))) {
                lastRejected++;
                if (lastRejectedNames.size() < 12) {
                    lastRejectedNames.add(nameOf(key));
                }

                continue;
            }

            craftables.add(itemEntry(key, 0L));
        }

        addCustom(query, seen, craftables);
        collapseTiers(craftables);
        craftables.sort(sort.comparator());
        rows.addAll(craftables);
        return rows;
    }

    /**
     * The original {@code allReservedMap()}: decodes the snapshot reservation pairs
     * exactly like {@code TerminalBlockEntity.parseReserved} decoded the reserved text.
     */
    public static Map<StackKey, Long> reservedMap(@Nullable TerminalSnapshotPayload snapshot) {
        if (snapshot == null || snapshot.reservations().isEmpty()) {
            return Map.of();
        }
        HashMap<StackKey, Long> reserved = new HashMap<>();
        for (TerminalSnapshotPayload.Reservation reservation : snapshot.reservations()) {
            if (reservation.amount() <= 0L) {
                continue;
            }
            StackKey key = StackKey.decode(reservation.variantKey());
            if (key != null) {
                reserved.merge(key, reservation.amount(), Long::sum);
            }
        }
        return reserved;
    }

    /** The count a row is sorted by: plain item rows subtract what orders reserved. */
    private static long countWithoutReserved(TerminalSnapshotPayload.Entry entry, Map<StackKey, Long> reserved) {
        if (entry.kind() != TerminalSnapshotPayload.KIND_ITEM) {
            return entry.count();
        }
        StackKey key = keyOf(entry);
        return key == null ? entry.count() : Math.max(0L, entry.count() - reserved.getOrDefault(key, 0L));
    }

    private static boolean matchesEntry(TerminalSnapshotPayload.Entry entry, SearchQuery query) {
        if (query.isEmpty()) {
            return true;
        }

        return switch (entry.kind()) {
            case TerminalSnapshotPayload.KIND_CHEMICAL ->
                    query.matchesResource(entry.label(), chemicalId(entry));
            case TerminalSnapshotPayload.KIND_SOURCE -> query.matchesSource(entry.label());
            case TerminalSnapshotPayload.KIND_SOUL -> query.matchesSoul(entry.label());
            default -> matches(matchKeyOf(entry), query);
        };
    }

    /**
     * Matching source of a row: the grid renders {@link TerminalSnapshotPayload.Entry#display()},
     * so when the variant key alone cannot rebuild the stack ({@link StackKey#needsShown()}),
     * match on the shown stack instead of the lossy prototype. Identity (stock, reservations)
     * keeps using {@link #keyOf(TerminalSnapshotPayload.Entry)}.
     */
    @Nullable
    private static StackKey matchKeyOf(TerminalSnapshotPayload.Entry entry) {
        StackKey key = keyOf(entry);
        if ((key == null || key.needsShown()) && !entry.display().isEmpty()) {
            try {
                StackKey shown = StackKey.of(entry.display());
                if (shown != null) {
                    return shown;
                }
            } catch (RuntimeException ignored) {
                // Fall back to the variant-derived key.
            }
        }

        return key;
    }

    public static boolean isFamilyRow(@Nullable StackKey key) {
        return key != null && familyRows.contains(key);
    }

    private static void collapseTiers(List<TerminalSnapshotPayload.Entry> rows) {
        IdentityHashMap<TierFamilies.Family, TerminalSnapshotPayload.Entry> representative = new IdentityHashMap<>();
        IdentityHashMap<TierFamilies.Family, Integer> lowest = new IdentityHashMap<>();
        IdentityHashMap<TierFamilies.Family, Integer> counts = new IdentityHashMap<>();

        for (TerminalSnapshotPayload.Entry entry : rows) {
            StackKey key = keyOf(entry);
            TierFamilies.Family family = TierFamilies.of(key);
            if (family != null) {
                int tier = TierFamilies.tierOf(key);
                counts.merge(family, 1, Integer::sum);
                Integer current = lowest.get(family);
                if (current == null || tier < current) {
                    representative.put(family, entry);
                    lowest.put(family, tier);
                }
            }
        }

        if (representative.isEmpty()) {
            familyRows = Set.of();
            return;
        }

        HashSet<StackKey> keep = new HashSet<>();
        for (TerminalSnapshotPayload.Entry entry : representative.values()) {
            keep.add(keyOf(entry));
        }

        rows.removeIf(entry -> TierFamilies.of(keyOf(entry)) != null && !keep.contains(keyOf(entry)));
        keep.removeIf(key -> counts.getOrDefault(TierFamilies.of(key), 0) < 2);
        familyRows = keep;
    }

    private static void addCustom(SearchQuery query, Set<StackKey> seen,
                                  List<TerminalSnapshotPayload.Entry> rows) {
        if (CustomRecipeBook.isEmpty()) {
            return;
        }

        HashSet<StackKey> known = new HashSet<>(seen);
        for (TerminalSnapshotPayload.Entry entry : rows) {
            StackKey key = keyOf(entry);
            if (key != null) {
                known.add(key);
            }
        }

        for (StackKey key : CustomRecipeBook.results()) {
            if (!known.contains(key) && matches(key, query)) {
                // CraftSim.ask is not consulted here; a custom result exists
                // by definition in CustomRecipeBook, so it is always accepted.
                known.add(key);
                rows.add(itemEntry(key, 0L));
            }
        }
    }

    public static String chemicalName(String chemical) {
        if (chemical == null || chemical.isEmpty()) {
            return "";
        }

        String cached = CHEM_NAMES.get(chemical);
        if (cached != null) {
            return cached;
        }

        // Mekanism is not part of the port, so there is no registry name to ask:
        // the readable fallback is the chemical id without its namespace.
        String name = chemical;
        int colon = chemical.indexOf(58);
        if (colon >= 0 && colon + 1 < chemical.length()) {
            name = chemical.substring(colon + 1).replace('_', ' ');
        }

        CHEM_NAMES.put(chemical, name);
        return name;
    }

    @Nullable
    private static StackKey chemicalIcon() {
        try {
            Item item = BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("mekanism", "basic_chemical_tank"));
            if (item == null || item == Items.AIR) {
                item = SccStorageBlocks.CHEMICAL_STORAGES.get(StorageTier.BASIC).get().asItem();
            }

            return item != null && item != Items.AIR ? StackKey.of(item) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static StackKey sourceIcon() {
        try {
            Item item = BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("ars_nouveau", "source_jar"));
            if (item == null || item == Items.AIR) {
                item = SccStorageBlocks.SOURCE_STORAGES.get(StorageTier.BASIC).get().asItem();
            }

            return item != null && item != Items.AIR ? StackKey.of(item) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static StackKey soulIcon() {
        try {
            Item item = SccStorageBlocks.SOUL_STORAGES.get(StorageTier.BASIC).get().asItem();
            return item != null && item != Items.AIR ? StackKey.of(item) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean querySlow() {
        return parsedQuery != null && parsedQuery.isSlow();
    }

    private static SearchQuery queryFor(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (parsedQuery == null || !normalized.equals(parsedQuery.raw())) {
            if (parsedQuery != null) {
                SearchQuery.dropPending();
            }

            parsedQuery = SearchQuery.parse(normalized);
        }

        return parsedQuery;
    }

    public static boolean indexReady() {
        return indexFilled >= indexKeys.length && indexKeys.length > 0;
    }

    public static int indexProgress() {
        return indexKeys.length == 0 ? 0 : indexFilled * 100 / indexKeys.length;
    }

    public static void warm(long nanos) {
        RecipeBook book = AnalysisManager.get().book();
        if (book == null) {
            return;
        }

        int size = book.craftableItems().size();
        if (size != indexBookSize) {
            indexBookSize = size;
            indexKeys = book.craftableItems().toArray(new StackKey[0]);
            indexNames = new String[indexKeys.length];
            indexFilled = 0;
            invalidate();
        }

        if (indexFilled < indexKeys.length) {
            long deadline = System.nanoTime() + nanos;

            while (indexFilled < indexKeys.length) {
                for (int steps = 0; steps < 64 && indexFilled < indexKeys.length; indexFilled++) {
                    indexNames[indexFilled] = lowerOf(indexKeys[indexFilled]);
                    steps++;
                }

                if (System.nanoTime() >= deadline) {
                    return;
                }
            }

            invalidate();
        }
    }

    private static List<StackKey> craftableFor(SearchQuery query) {
        RecipeBook book = AnalysisManager.get().book();
        if (book == null) {
            return List.of();
        }

        int size = book.craftableItems().size();
        if (query.raw().equals(cachedQuery) && size == cachedBookSize) {
            return cachedCraftable;
        }

        ArrayList<StackKey> craftable = new ArrayList<>();
        if (size == indexBookSize && indexFilled > 0 && query.isPlainText()) {
            String[] words = query.plainWords();

            for (int index = 0; index < indexFilled && craftable.size() < MAX_CRAFTABLE; index++) {
                String name = indexNames[index];
                boolean matched = true;

                for (String word : words) {
                    if (!name.contains(word)) {
                        matched = false;
                        break;
                    }
                }

                if (matched) {
                    craftable.add(indexKeys[index]);
                }
            }
        } else {
            int missed = 0;
            SearchQuery.takeMissed();

            for (StackKey key : book.craftableItems()) {
                if (!matches(key, query)) {
                    if (SearchQuery.takeMissed()) {
                        missed++;
                    }

                    if (craftable.size() + missed >= MAX_CRAFTABLE) {
                        break;
                    }
                } else {
                    craftable.add(key);
                    if (craftable.size() + missed >= MAX_CRAFTABLE) {
                        break;
                    }
                }
            }

            if (missed > 0) {
                return craftable;
            }
        }

        cachedQuery = query.raw();
        cachedBookSize = size;
        cachedCraftable = craftable;
        return craftable;
    }

    public static String nameOf(@Nullable StackKey key) {
        if (key == null) {
            return "";
        }

        String cached = NAMES.get(key);
        if (cached != null) {
            return cached;
        }

        String name;
        try {
            ItemStack stack = key.display();
            name = stack.getHoverName().getString() + enchantSuffix(stack);
        } catch (Throwable ignored) {
            name = String.valueOf(key);
        }

        NAMES.put(key, name);
        return name;
    }

    private static String enchantSuffix(ItemStack stack) {
        try {
            ItemEnchantments enchantments = stack.get(DataComponents.STORED_ENCHANTMENTS);
            if (enchantments == null || enchantments.isEmpty()) {
                enchantments = stack.get(DataComponents.ENCHANTMENTS);
            }

            if (enchantments != null && !enchantments.isEmpty()) {
                StringBuilder suffix = new StringBuilder(" (");
                boolean first = true;

                for (Holder<Enchantment> enchantment : enchantments.keySet()) {
                    if (!first) {
                        suffix.append(", ");
                    }

                    first = false;
                    suffix.append(Enchantment.getFullname(enchantment, enchantments.getLevel(enchantment)).getString());
                }

                return suffix.append(')').toString();
            } else {
                return "";
            }
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String lowerName(@Nullable StackKey key) {
        return lowerOf(key);
    }

    private static String lowerOf(@Nullable StackKey key) {
        if (key == null) {
            return "";
        }

        String cached = LOWER.get(key);
        if (cached != null) {
            return cached;
        }

        String lower = nameOf(key).toLowerCase(Locale.ROOT) + idWords(key);
        LOWER.put(key, lower);
        return lower;
    }

    private static String idWords(StackKey key) {
        try {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(key.item());
            return id == null ? "" : " " + id.getNamespace() + " " + id.getPath().replace('_', ' ');
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean matches(@Nullable StackKey key, SearchQuery query) {
        return query.isEmpty() || key != null && query.matches(key);
    }

    public static void invalidate() {
        cachedQuery = null;
        parsedQuery = null;
        cachedBookSize = -1;
        cachedCraftable = List.of();
    }

    public static void clearNames() {
        NAMES.clear();
        LOWER.clear();
        CHEM_NAMES.clear();
        SearchQuery.clearCaches();
        invalidate();
    }

    private static TerminalSnapshotPayload.Entry itemEntry(StackKey key, long count) {
        return new TerminalSnapshotPayload.Entry(key.encode(), nameOf(key), count,
                TerminalSnapshotPayload.KIND_ITEM, key.display());
    }

    /**
     * Resolves the stack a snapshot entry stands for.
     *
     * <p>Items decode their variant key (falling back to the display stack).
     * Fluid rows prefer the bucket stack, exactly like the original fluid rows.
     * Chemical, source and soul rows resolve to the same synthetic icon the
     * original used for {@code Entry.item()}; chemical rows share one icon, as
     * they did in the original.</p>
     */
    @Nullable
    public static StackKey keyOf(@Nullable TerminalSnapshotPayload.Entry entry) {
        if (entry == null) {
            return null;
        }

        try {
            return switch (entry.kind()) {
                case TerminalSnapshotPayload.KIND_FLUID -> {
                    ItemStack display = entry.display();
                    if (!display.isEmpty()) {
                        yield StackKey.of(display);
                    }

                    String fluid = fluidId(entry);
                    yield fluid == null ? null : SubstanceItem.fluidKey(fluid);
                }
                case TerminalSnapshotPayload.KIND_CHEMICAL -> chemicalIcon();
                case TerminalSnapshotPayload.KIND_SOURCE -> sourceIcon();
                case TerminalSnapshotPayload.KIND_SOUL -> soulIcon();
                default -> {
                    StackKey key = StackKey.decode(entry.variantKey());
                    if (key == null && !entry.display().isEmpty()) {
                        key = StackKey.of(entry.display());
                    }

                    yield key;
                }
            };
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    public static String fluidId(TerminalSnapshotPayload.Entry entry) {
        if (entry == null) {
            return null;
        }

        String key = entry.variantKey();
        return key.startsWith(SubstanceItem.FLUID) ? key.substring(SubstanceItem.FLUID.length()) : null;
    }

    public static String chemicalId(TerminalSnapshotPayload.Entry entry) {
        if (entry == null) {
            return "";
        }

        String key = entry.variantKey();
        if (key.startsWith("chem:")) {
            return key.substring("chem:".length());
        }

        if (key.startsWith(SubstanceItem.CHEMICAL)) {
            return key.substring(SubstanceItem.CHEMICAL.length());
        }

        return entry.label();
    }
}
