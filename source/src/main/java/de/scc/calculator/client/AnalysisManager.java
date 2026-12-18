package de.scc.calculator.client;

import de.scc.calculator.calc.AnalysisDelta;
import de.scc.calculator.calc.AnalysisJob;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.CatalystTags;
import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeSource;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.api.SccRecipeProviders;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Client-owned lifecycle for the original SCC AnalysisJob, with the 1.7.1
 * analysis-cache behavior (analysis.dat save/load, stale-cache reuse and a
 * pending delta) restored on top of the Fabric recipe source.
 *
 * <p>The cache is a gzip text file in {@code config/scc/analysis.dat}. Loading
 * and saving run off the game thread, exactly like 1.7.1; the parsed snapshot is
 * published back into the manager from {@code tick}.</p>
 */
@Environment(EnvType.CLIENT)
public final class AnalysisManager {
    public enum State { IDLE, RUNNING, READY, ERROR }

    private static final AnalysisManager INSTANCE = new AnalysisManager();

    private static final int MIN_RECIPES = 64;
    private static final double DELTA_MAX_SHARE = 0.6;
    private static final double COST_INFINITE = 4.4942328371557893E307;
    private static final String CACHE_HEADER = "#SCC-FABRIC F1";
    private static final String CACHE_FORMAT_MARK = " F1";
    /** LevelRecipeSource/VanillaRecipeSource report this source name. */
    private static final String VANILLA_SOURCE = "Minecraft";

    private static final ExecutorService SAVER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "SCC analysis saver");
        thread.setDaemon(true);
        thread.setPriority(1);
        return thread;
    });
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "SCC analysis load");
        thread.setDaemon(true);
        thread.setPriority(4);
        return thread;
    });

    private volatile State state = State.IDLE;
    private RecipeBook book;
    private ItemGraph graph;
    private CraftingPlan plan;
    private AnalysisJob job;
    private RecipeSource source;
    private String message = "";
    private volatile String fingerprint = "";
    private Map<StackKey, Double> costs = Map.of();
    private boolean dirty = true;
    private boolean initialStartQueued;
    private int initialDelay;
    private boolean loadedFromCache;
    /** 1.7.1: the EMI retry runs at most once per analysis session. */
    private boolean viewerRetried;
    private int addonWaitTicks;
    private Object observedLevel;

    // 1.7.1 cache lifecycle: load once per recipe generation, then reuse the
    // stored analysis while a fresh scan runs in the background.
    private boolean triedLoad;
    private boolean loading;
    private volatile LoadResult loadResult;
    private int generation;
    private boolean staleCache;
    private int staleDelay;
    private AnalysisDelta pendingDelta;

    private AnalysisManager() {
        CalcSettings.get().setInvalidationCallbacks(this::markDirty, this::invalidateIngredients);
        SccRecipeProviders.setChangeListener(this::onRecipesChanged);
        CatalystTags.setChangeListener(this::onRecipesChanged);
    }

    public static AnalysisManager get() {
        return INSTANCE;
    }

    public synchronized void markDirty() {
        dirty = true;
    }

    public synchronized boolean isDirty() {
        return dirty;
    }

    public synchronized void reanalyse() {
        dirty = true;
        onRecipesChanged();
        start();
    }

    public synchronized void onRecipesChanged() {
        dirty = true;
        if (job != null) job.cancel();
        job = null;
        source = null;
        book = null;
        graph = null;
        plan = null;
        costs = Map.of();
        state = State.IDLE;
        message = "";
        fingerprint = "";
        triedLoad = false;
        viewerRetried = false;
        loadedFromCache = false;
        staleCache = false;
        staleDelay = 0;
        pendingDelta = null;
        addonWaitTicks = 0;
        generation++;
    }

    /** Called from END_CLIENT_TICK. The budget is milliseconds for this tick. */
    public synchronized void tick(long millisBudget) {
        Object level = Minecraft.getInstance().level;
        if (level == null) {
            initialStartQueued = false;
            initialDelay = 0;
            addonWaitTicks = 0;
            observedLevel = null;
            if (job != null) job.cancel();
            job = null;
            if (state == State.RUNNING) state = State.IDLE;
            dirty = true;
            return;
        }

        if (observedLevel != level) {
            observedLevel = level;
            onRecipesChanged();
            initialStartQueued = false;
            initialDelay = 20;
            addonWaitTicks = 0;
        }

        // 1.7.1: read the stored analysis once per recipe generation, off the
        // game thread, before an automatic scan may start.
        if (loading) {
            LoadResult result = loadResult;
            if (result == null) return;
            loading = false;
            loadResult = null;
            if (result.generation == generation) {
                result.done.run();
            } else {
                triedLoad = false;
            }
        }

        if (!triedLoad) {
            if (!SccRecipeProviders.allReady()) {
                message = "Aguardando provedores de receitas (" + Math.round(SccRecipeProviders.progress() * 100) + "%)";
                return;
            }
            triedLoad = true;
            startLoad();
            return;
        }

        // 1.7.1: a stored analysis built from Minecraft's own recipes is re-read
        // once EMI becomes ready, so viewer recipes are not silently missed.
        if (!viewerRetried && state == State.READY && book != null && VANILLA_SOURCE.equals(book.source())) {
            if (!de.scc.calculator.client.emi.EmiIntegration.isPresent()) {
                // EMI is not installed: there is nothing to wait for.
                viewerRetried = true;
            } else {
                try {
                    if (de.scc.calculator.client.emi.EmiIntegration.isReady()) {
                        viewerRetried = true;
                        SccLog.info("analysis", "the stored analysis came from Minecraft's recipes, but EMI is ready now - reading the recipes again");
                        start(true);
                    }
                } catch (Throwable ignored) {
                    // EMI is optional; a missing integration must not break the tick.
                }
            }
        }

        if (!initialStartQueued) {
            initialStartQueued = true;
            initialDelay = 20;
        }
        if (state == State.IDLE && SccConfig.get().autoAnalyse) {
            if (initialDelay > 0) {
                initialDelay--;
            } else if (dirty) {
                if (!SccRecipeProviders.allReady() && addonWaitTicks < 12_000) {
                    addonWaitTicks++;
                    message = "Aguardando provedores de receitas (" + Math.round(SccRecipeProviders.progress() * 100) + "%)";
                    return;
                }
                addonWaitTicks = 0;
                start();
            }
        }

        // 1.7.1: reuse the cache while a fresh analysis runs in the background.
        if (staleCache && state == State.READY && SccConfig.get().autoAnalyse && --staleDelay <= 0) {
            staleCache = false;
            SccLog.info("analysis", "cache matches roughly but not in detail - it is used while a fresh analysis runs in the background.");
            start(true);
        }

        if (state != State.RUNNING || job == null) return;
        try {
            job.step(Math.max(1L, Math.min(50L, millisBudget)));
            Throwable failure = job.failure();
            if (failure != null) throw new IllegalStateException("AnalysisJob failed in phase " + job.phase(), failure);
            if (job.done()) {
                book = job.book();
                graph = job.graph();
                plan = job.result();
                costs = Map.copyOf(job.costs());
                state = State.READY;
                dirty = false;
                loadedFromCache = false;
                message = "";
                int mappingCount = plan == null ? 0 : plan.all().size();
                SccLog.info("analysis", "analysis complete: " + book.recipeCount() + " recipes, "
                        + book.allItems().size() + " items, " + mappingCount + " mappings");
                save();
                job = null;
            }
        } catch (Throwable error) {
            state = State.ERROR;
            message = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
            SccLog.error("analysis", "recipe analysis failed", error);
            if (job != null) job.cancel();
            job = null;
        }
    }

    public synchronized Double costOf(StackKey item) {
        return item == null ? null : costs.get(item);
    }

    public synchronized void start() {
        start(false);
    }

    public synchronized void start(boolean keepPreviousSnapshot) {
        if (Minecraft.getInstance().level == null) {
            state = State.ERROR;
            message = "no world";
            return;
        }
        if (state == State.RUNNING && job != null) job.cancel();
        if (fingerprint.isEmpty()) fingerprint = computeFingerprint();
        if (!keepPreviousSnapshot) {
            book = null;
            graph = null;
            plan = null;
            costs = Map.of();
        }
        if (!SccRecipeProviders.allReady()) {
            state = State.IDLE;
            dirty = true;
            message = "Aguardando provedores de receitas";
            return;
        }
        source = new VanillaRecipeSource();
        // 1.7.1: a kept snapshot may be updated incrementally from the delta
        // that came with the loaded cache instead of being rescanned.
        AnalysisDelta delta = keepPreviousSnapshot ? pendingDelta : null;
        pendingDelta = null;
        if (delta != null && book != null && !source.name().equals(book.source())) {
            delta = null;
        }
        job = delta != null && book != null
                ? new AnalysisJob(source, fingerprint, book, delta)
                : new AnalysisJob(source, fingerprint);
        state = State.RUNNING;
        dirty = false;
        message = "";
        triedLoad = true;
        SccLog.info("analysis", "analysis started, source=" + source.name() + ", fingerprint=" + fingerprint);
    }

    public synchronized boolean waitingForAddons() {
        return state == State.IDLE && !SccRecipeProviders.allReady();
    }

    public synchronized void cancel() {
        if (job != null) job.cancel();
        job = null;
        if (state == State.RUNNING) state = plan == null ? State.IDLE : State.READY;
    }

    public synchronized void clearCache() {
        try {
            Files.deleteIfExists(cacheFile());
        } catch (Exception error) {
            SccLog.caught("analysis", "cache could not be deleted", error);
        }
        onRecipesChanged();
        triedLoad = true;
        fingerprint = computeFingerprint();
    }

    public synchronized void invalidateIngredients() {
        dirty = true;
    }

    public synchronized State state() { return state; }
    public synchronized boolean isReady() { return state == State.READY && plan != null; }
    public synchronized boolean isRunning() { return state == State.RUNNING; }
    public synchronized boolean loadedFromCache() { return loadedFromCache; }
    public synchronized String message() { return message; }
    public synchronized double progress() { return job == null ? (isReady() ? 1.0d : 0.0d) : job.progress(); }
    public synchronized AnalysisJob.Phase phase() { return job == null ? null : job.phase(); }
    public synchronized String detail() { return job == null ? message : job.detail(); }
    public synchronized int recipesFound() { return job == null ? (book == null ? 0 : book.recipeCount()) : job.recipesFound(); }
    public synchronized int itemsResolved() { return job == null ? (graph == null ? 0 : graph.allItems().size()) : job.itemsResolved(); }
    public synchronized int totalItems() { return job == null ? (graph == null ? 0 : graph.allItems().size()) : job.totalItems(); }
    public synchronized ItemGraph graph() { return graph != null ? graph : job == null ? null : job.graph(); }
    public synchronized CraftingPlan plan() { return plan; }
    public synchronized RecipeBook book() { return book != null ? book : job == null ? null : job.book(); }
    public synchronized String sourceName() { return source == null ? (book == null ? "?" : book.source()) : source.name(); }

    /** Recipe manager contents, read on the client thread only. */
    private static List<RecipeHolder<?>> recipeSnapshot() {
        Level level = Minecraft.getInstance().level;
        return level == null ? List.of() : List.copyOf(level.getRecipeManager().getRecipes());
    }

    private static String computeFingerprint() {
        return computeFingerprint(recipeSnapshot());
    }

    private static String computeFingerprint(List<RecipeHolder<?>> recipes) {
        StringBuilder input = new StringBuilder("scc-fabric-core-v1\n");
        recipes.stream()
                .map(holder -> holder.id().toString()).sorted().forEach(id -> input.append(id).append('\n'));
        input.append("providers=").append(SccRecipeProviders.stamp()).append('\n');
        input.append("catalysts=").append(CatalystTags.stamp()).append('\n');
        SccConfig config = SccConfig.get();
        input.append("blockedRecipes=").append(config.blockedRecipes).append('\n')
                .append("blockedItems=").append(config.blockedItems).append('\n')
                .append("blockedTypes=").append(config.blockedRecipeTypes).append('\n')
                .append("preferredNamespaces=").append(config.preferredRecipeNamespaces).append('\n')
                .append("preferSameMod=").append(config.preferSameModRecipes);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", impossible);
        }
    }

    // ------------------------------------------------------------------
    // cache load
    // ------------------------------------------------------------------

    private record LoadResult(int generation, Runnable done) { }

    private record PrintData(List<String> hard, List<String> ids,
                             Map<String, Integer> typeCounts, Map<String, String> typeOf) { }

    private void startLoad() {
        if (loading) return;
        loading = true;
        loadResult = null;
        int loadGeneration = generation;
        // The level and its recipe manager may only be read on the client
        // thread: snapshot everything the background load needs before submitting it.
        Level level = Minecraft.getInstance().level;
        List<RecipeHolder<?>> recipes = recipeSnapshot();
        String print = computeFingerprint(recipes);
        PrintData current = currentPrint(recipes);
        fingerprint = print;
        LOADER.submit(() -> {
            Runnable done;
            try {
                done = loadCache(level, print, current);
            } catch (Throwable error) {
                SccLog.caught("analysis", "analysis cache could not be read", error);
                done = () -> { };
            }
            loadResult = new LoadResult(loadGeneration, done);
        });
    }

    private Runnable loadCache(Level level, String currentFingerprint, PrintData current) {
        Path file = cacheFile();
        if (!Files.exists(file)) return () -> { };

        long began = System.currentTimeMillis();
        RecipeBook loadedBook = new RecipeBook();
        loadedBook.setWorld(level);
        List<String> storedHard = new ArrayList<>();
        List<String> storedIds = new ArrayList<>();
        Map<String, Integer> storedTypes = new HashMap<>();
        Map<String, String> bestRaw = new LinkedHashMap<>();
        Map<String, String> choiceRaw = new LinkedHashMap<>();
        Map<String, String> costRaw = new LinkedHashMap<>();
        List<String> brokenRaw = new ArrayList<>();
        String storedFingerprint = null;
        String sourceName = "?";
        int itemCount = 0;
        long millis = 0L;
        boolean formatSeen = false;
        boolean versionMismatch = false;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null || !header.startsWith("#SCC") || !header.endsWith(CACHE_FORMAT_MARK)) {
                SccLog.info("analysis", "the stored analysis is from an older version - please scan again.");
                return () -> { };
            }
            versionMismatch = !header.equals(CACHE_HEADER);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                String[] fields = line.split("\t", -1);
                switch (fields[0].charAt(0)) {
                    case 'F' -> {
                        if (fields.length >= 2) {
                            storedFingerprint = fields[1];
                            formatSeen = true;
                        }
                    }
                    case 'H' -> { if (fields.length >= 2) storedHard.add(fields[1]); }
                    case 'I' -> { if (fields.length >= 2) storedIds.add(fields[1]); }
                    case 'T' -> { if (fields.length >= 3) storedTypes.put(fields[1], parseInt(fields[2], 0)); }
                    case 'S' -> {
                        if (fields.length > 1) sourceName = fields[1];
                        if (fields.length > 2) itemCount = parseInt(fields[2], 0);
                        if (fields.length > 3) millis = parseLong(fields[3], 0L);
                    }
                    case 'M' -> {
                        if (fields.length >= 4) {
                            List<StackKey> items = new ArrayList<>();
                            for (String raw : (fields.length >= 5 ? fields[4] : "").split(" ")) {
                                if (raw.isEmpty()) continue;
                                StackKey key = StackKey.decode(raw);
                                if (key != null) items.add(key);
                            }
                            loadedBook.addChemicalInput(fields[1], fields[2], parseLong(fields[3], 0L), items);
                        }
                    }
                    case 'K' -> {
                        if (fields.length >= 3) {
                            for (String catalyst : fields[2].split(" ")) loadedBook.addCatalyst(fields[1], catalyst);
                        }
                    }
                    case 'R' -> {
                        SccRecipe recipe = decodeRecipe(fields);
                        if (recipe != null) loadedBook.add(recipe);
                    }
                    case 'B' -> { if (fields.length >= 3) bestRaw.put(fields[1], fields[2]); }
                    case 'C' -> { if (fields.length >= 2) brokenRaw.add(fields[1]); }
                    case 'O' -> { if (fields.length >= 3) choiceRaw.put(fields[1], fields[2]); }
                    case 'W' -> { if (fields.length >= 3) costRaw.put(fields[1], fields[2]); }
                    default -> { }
                }
            }
        } catch (Exception error) {
            SccLog.caught("analysis", "analysis cache could not be read", error);
            return this::dropCache;
        }

        if (!formatSeen) return () -> { };

        loadedBook.setSource(sourceName);
        loadedBook.sort();
        Map<StackKey, SccRecipe> best = new HashMap<>(bestRaw.size() * 2);
        bestRaw.forEach((raw, recipeId) -> {
            StackKey key = StackKey.decode(raw);
            SccRecipe recipe = loadedBook.byId(recipeId);
            if (key != null && recipe != null) best.put(key, recipe);
        });
        Set<StackKey> broken = new LinkedHashSet<>();
        for (String raw : brokenRaw) {
            StackKey key = StackKey.decode(raw);
            if (key != null) broken.add(key);
        }
        ItemGraph loadedGraph = new ItemGraph(loadedBook);
        Map<String, StackKey> choices = new HashMap<>();
        choiceRaw.forEach((raw, encoded) -> {
            StackKey choice = StackKey.decode(encoded);
            if (choice != null) choices.put(raw, choice);
        });
        loadedGraph.applyChoices(choices);
        Map<StackKey, Double> loadedCosts = new HashMap<>(costRaw.size() * 2);
        costRaw.forEach((raw, encoded) -> {
            StackKey key = StackKey.decode(raw);
            double cost = parseDouble(encoded, Double.NaN);
            if (key != null && !Double.isNaN(cost)) loadedCosts.put(key, cost);
        });
        if (!loadedCosts.isEmpty()) loadedGraph.useCosts(loadedCosts);

        boolean stale = versionMismatch || !currentFingerprint.equals(storedFingerprint);
        PrintData now = stale ? current : null;
        AnalysisDelta delta = stale ? computeDelta(storedHard, storedIds, storedTypes, now) : null;
        boolean urgent = stale && now != null && !new HashSet<>(storedHard).equals(new HashSet<>(now.hard));
        int delay = delta != null ? 200 : (urgent ? 100 : 600);
        CraftingPlan loadedPlan = new CraftingPlan(best, broken, currentFingerprint, sourceName,
                itemCount, loadedBook.recipeCount(), millis);
        long took = System.currentTimeMillis() - began;

        if (stale) {
            SccLog.info("analysis", "the stored analysis is from another state of this modpack - it is used while a fresh analysis runs in the background.");
        }
        return () -> {
            book = loadedBook;
            graph = loadedGraph;
            plan = loadedPlan;
            costs = loadedCosts;
            state = State.READY;
            loadedFromCache = true;
            staleCache = stale;
            pendingDelta = delta;
            staleDelay = delay;
            dirty = false;
            message = "";
            SccLog.info("analysis", "analysis loaded from cache: " + loadedBook.recipeCount()
                    + " recipes, " + best.size() + " mappings (" + took + " ms, off the game thread)");
        };
    }

    private void dropCache() {
        book = null;
        graph = null;
        plan = null;
        state = State.IDLE;
    }

    // ------------------------------------------------------------------
    // cache save
    // ------------------------------------------------------------------

    private record CacheData(String fingerprint, List<String> hard, List<String> ids,
                             Map<String, Integer> typeCounts, String source, int itemCount, long millis,
                             Map<String, List<RecipeBook.ChemicalInput>> chemicals, List<SccRecipe> recipes,
                             Map<StackKey, SccRecipe> best, List<StackKey> broken,
                             Map<String, List<String>> catalysts, Map<String, StackKey> choices,
                             Map<StackKey, Double> costs) { }

    private void save() {
        if (!SccConfig.get().saveAnalysis || book == null || plan == null) return;
        if (plan.recipeCount < MIN_RECIPES) {
            SccLog.warn("analysis", "result with only " + plan.recipeCount + " recipes is not saved - the world was not fully loaded yet.");
            return;
        }
        long began = System.currentTimeMillis();
        PrintData print = currentPrint();
        Map<String, List<RecipeBook.ChemicalInput>> chemicals = new LinkedHashMap<>();
        for (Map.Entry<String, List<RecipeBook.ChemicalInput>> entry : book.chemicalInputs().entrySet()) {
            chemicals.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        Map<String, List<String>> catalysts = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : book.catalysts().entrySet()) {
            catalysts.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        CacheData data = new CacheData(plan.fingerprint, print.hard, print.ids, print.typeCounts,
                plan.source, plan.itemCount, plan.millis, chemicals,
                new ArrayList<>(book.all().values()), new LinkedHashMap<>(plan.all()),
                new ArrayList<>(plan.brokenCycles()), catalysts,
                graph == null ? Map.of() : new LinkedHashMap<>(graph.chosenByKey()),
                graph == null || graph.costs() == null ? Map.of() : new HashMap<>(graph.costs()));
        SAVER.execute(() -> writeCache(data, began));
    }

    private static void writeCache(CacheData data, long began) {
        try {
            Path file = cacheFile();
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                    new GZIPOutputStream(Files.newOutputStream(temporary)), StandardCharsets.UTF_8))) {
                writer.write(CACHE_HEADER);
                writer.newLine();
                writer.write("F\t" + data.fingerprint);
                writer.newLine();
                for (String part : data.hard) {
                    writer.write("H\t" + part);
                    writer.newLine();
                }
                for (String id : data.ids) {
                    writer.write("I\t" + id);
                    writer.newLine();
                }
                for (Map.Entry<String, Integer> entry : data.typeCounts.entrySet()) {
                    writer.write("T\t" + entry.getKey() + "\t" + entry.getValue());
                    writer.newLine();
                }
                writer.write("S\t" + data.source + "\t" + data.itemCount + "\t" + data.millis);
                writer.newLine();
                for (Map.Entry<String, List<RecipeBook.ChemicalInput>> entry : data.chemicals.entrySet()) {
                    for (RecipeBook.ChemicalInput input : entry.getValue()) {
                        StringBuilder items = new StringBuilder();
                        for (StackKey key : input.items()) {
                            if (items.length() > 0) items.append(' ');
                            items.append(key.encode());
                        }
                        writer.write("M\t" + entry.getKey() + "\t" + input.chemical() + "\t"
                                + input.mbPerRun() + "\t" + items);
                        writer.newLine();
                    }
                }
                for (SccRecipe recipe : data.recipes) {
                    writer.write(encodeRecipe(recipe));
                    writer.newLine();
                }
                for (Map.Entry<StackKey, SccRecipe> entry : data.best.entrySet()) {
                    writer.write("B\t" + entry.getKey().encode() + "\t" + entry.getValue().id());
                    writer.newLine();
                }
                for (StackKey key : data.broken) {
                    writer.write("C\t" + key.encode());
                    writer.newLine();
                }
                for (Map.Entry<String, List<String>> entry : data.catalysts.entrySet()) {
                    writer.write("K\t" + entry.getKey() + "\t" + String.join(" ", entry.getValue()));
                    writer.newLine();
                }
                for (Map.Entry<String, StackKey> entry : data.choices.entrySet()) {
                    String encoded = entry.getValue().encode();
                    if (encoded != null && !encoded.isEmpty()) {
                        writer.write("O\t" + entry.getKey() + "\t" + encoded);
                        writer.newLine();
                    }
                }
                for (Map.Entry<StackKey, Double> entry : data.costs.entrySet()) {
                    double cost = entry.getValue();
                    if (cost < COST_INFINITE) {
                        String encoded = entry.getKey().encode();
                        if (encoded != null && !encoded.isEmpty()) {
                            writer.write("W\t" + encoded + "\t" + cost);
                            writer.newLine();
                        }
                    }
                }
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            SccLog.info("analysis", "analysis saved: " + file + " (" + (System.currentTimeMillis() - began)
                    + " ms in the background, " + (Files.size(file) / 1024L) + " KB)");
        } catch (Exception error) {
            SccLog.caught("analysis", "analysis could not be saved", error);
        }
    }

    private static String encodeRecipe(SccRecipe recipe) {
        StringBuilder line = new StringBuilder(128);
        line.append("R\t").append(recipe.id()).append('\t')
                .append(recipe.typeId()).append('\t')
                .append(recipe.typeName().replace('\t', ' ')).append('\t')
                .append(recipe.output().encode()).append('\t')
                .append(recipe.outputCount()).append('\t');
        boolean first = true;
        for (SccRecipe.Input input : recipe.inputs()) {
            if (!first) line.append(';');
            first = false;
            line.append(input.consumed() ? input.count() : -input.count());
            for (StackKey option : input.options()) line.append(',').append(option.encode());
        }
        if (!recipe.fluids().isEmpty()) {
            line.append('\t');
            boolean firstFluid = true;
            for (SccRecipe.Fluid fluid : recipe.fluids()) {
                if (!firstFluid) line.append(';');
                firstFluid = false;
                line.append(fluid.optional() ? -fluid.amount() : fluid.amount()).append(',').append(fluid.id());
                for (String alternative : fluid.alts()) line.append(',').append(alternative);
            }
        }
        if (recipe.chancy()) {
            if (recipe.fluids().isEmpty()) line.append('\t');
            line.append('\t').append(recipe.chance());
        }
        return line.toString();
    }

    private static SccRecipe decodeRecipe(String[] fields) {
        if (fields.length < 7) return null;
        StackKey output = StackKey.decode(fields[4]);
        if (output == null) return null;
        ResourceLocation type = ResourceLocation.tryParse(fields[2]);
        if (type == null) return null;
        int outputCount = parseInt(fields[5], 1);
        List<SccRecipe.Input> inputs = new ArrayList<>();
        if (!fields[6].isEmpty()) {
            for (String raw : fields[6].split(";")) {
                String[] parts = raw.split(",");
                if (parts.length < 2) continue;
                int signed = parseInt(parts[0], 1);
                boolean consumed = signed >= 0;
                int count = Math.max(1, Math.abs(signed));
                List<StackKey> options = new ArrayList<>(parts.length - 1);
                for (int index = 1; index < parts.length; index++) {
                    StackKey option = StackKey.decode(parts[index]);
                    if (option != null) options.add(option);
                }
                if (!options.isEmpty()) inputs.add(new SccRecipe.Input(List.copyOf(options), count, consumed));
            }
        }
        List<SccRecipe.Fluid> fluids = new ArrayList<>();
        if (fields.length > 7 && !fields[7].isEmpty()) {
            for (String raw : fields[7].split(";")) {
                String[] parts = raw.split(",");
                if (parts.length < 2) continue;
                int amount = parseInt(parts[0], 0);
                List<String> alternatives = parts.length > 2
                        ? List.of(Arrays.copyOfRange(parts, 2, parts.length))
                        : List.of();
                if (amount != 0) fluids.add(new SccRecipe.Fluid(parts[1], Math.abs(amount), amount < 0, alternatives));
            }
        }
        float chance = 1.0f;
        if (fields.length > 8 && !fields[8].isEmpty()) {
            try {
                chance = Float.parseFloat(fields[8].trim());
            } catch (NumberFormatException ignored) {
                // 1.7.1 keeps the default chance for malformed values.
            }
        }
        return new SccRecipe(fields[1], type, fields[3], output, outputCount,
                List.copyOf(inputs), List.copyOf(fluids), chance);
    }

    // ------------------------------------------------------------------
    // fingerprint parts and delta
    // ------------------------------------------------------------------

    private static PrintData currentPrint() {
        return currentPrint(recipeSnapshot());
    }

    private static PrintData currentPrint(List<RecipeHolder<?>> recipes) {
        List<String> hard = hardParts();
        List<String> ids = new ArrayList<>();
        Map<String, Integer> typeCounts = new HashMap<>();
        Map<String, String> typeOf = new HashMap<>();
        for (RecipeHolder<?> holder : recipes) {
            String id = holder.id().toString();
            ids.add(id);
            try {
                ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
                String typeId = String.valueOf(type);
                typeCounts.merge(typeId, 1, Integer::sum);
                typeOf.put(id, typeId);
            } catch (Throwable ignored) {
                // A single unreadable recipe type must not drop the whole print.
            }
        }
        Collections.sort(ids);
        return new PrintData(hard, ids, typeCounts, typeOf);
    }

    private static List<String> hardParts() {
        List<String> parts = new ArrayList<>();
        parts.add("src:" + VANILLA_SOURCE);
        SccConfig config = SccConfig.get();
        parts.add("blockedRecipes=" + config.blockedRecipes);
        parts.add("blockedItems=" + config.blockedItems);
        parts.add("blockedTypes=" + config.blockedRecipeTypes);
        parts.add("preferredNamespaces=" + config.preferredRecipeNamespaces);
        parts.add("preferSameMod=" + config.preferSameModRecipes);
        return parts;
    }

    /**
     * 1.7.1 rebuilds a delta by comparing the stored print with the current
     * one: only mod-version style changes may keep the old recipes, while a
     * config/source change forces a full scan. The Fabric port stores the print
     * inside analysis.dat and has no mod-version entries, so a pack update is
     * treated like a recipe change.
     *
     * shortcut: recipe ids are compared verbatim; ids that change at random
     * between starts only make the delta fall back to a full scan.
     */
    private static AnalysisDelta computeDelta(List<String> storedHard, List<String> storedIds,
                                              Map<String, Integer> storedTypes, PrintData now) {
        if (now == null || storedIds.isEmpty() || storedHard.isEmpty()) return null;
        if (!new HashSet<>(storedHard).equals(new HashSet<>(now.hard))) return null;

        Set<String> stored = new HashSet<>(storedIds);
        Set<String> current = new HashSet<>(now.ids);
        Set<String> newIds = new HashSet<>();
        for (String id : now.ids) {
            if (!stored.contains(id)) newIds.add(id);
        }
        Set<String> goneIds = new HashSet<>();
        for (String id : storedIds) {
            if (!current.contains(id) && id.indexOf('>') < 0) goneIds.add(id);
        }
        if (newIds.size() + goneIds.size() > storedIds.size() * DELTA_MAX_SHARE) return null;

        Set<String> fullTypes = new TreeSet<>();
        for (String id : now.ids) {
            if (!stored.contains(id)) {
                String type = now.typeOf.get(id);
                if (type != null) fullTypes.add(type);
            }
        }
        if (!storedTypes.isEmpty()) {
            for (Map.Entry<String, Integer> entry : now.typeCounts.entrySet()) {
                if (!entry.getValue().equals(storedTypes.get(entry.getKey()))) fullTypes.add(entry.getKey());
            }
            for (String type : storedTypes.keySet()) {
                if (!now.typeCounts.containsKey(type)) fullTypes.add(type);
            }
        }
        fullTypes.removeAll(AnalysisDelta.VANILLA);
        return new AnalysisDelta(newIds, goneIds, Set.of(), fullTypes);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path cacheFile() {
        return configDir().resolve("scc").resolve("analysis.dat");
    }

    /**
     * FabricLoader is the owner of the config directory, but the ad-hoc
     * bytecode test harness compiles this class without it, so it is resolved
     * reflectively and the harness falls back to a temp directory.
     */
    private static Path configDir() {
        try {
            Class<?> loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object instance = loader.getMethod("getInstance").invoke(null);
            Object directory = loader.getMethod("getConfigDir").invoke(instance);
            if (directory instanceof Path path) return path;
        } catch (Throwable ignored) {
            // Not running under Fabric Loader (test harness).
        }
        return Path.of(System.getProperty("java.io.tmpdir"), "scc-fabric");
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static double parseDouble(String value, double fallback) {
        try {
            return Double.parseDouble(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
