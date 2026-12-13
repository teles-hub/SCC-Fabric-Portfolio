package de.scc.calculator;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * Minimal configuration compatibility layer required by the original
 * StackKey bytecode embedded for Minecraft 1.21.1.
 *
 * <p>This is intentionally not the full SCC configuration. The full Fabric
 * config migration remains a separate task. Its current responsibility is
 * only the variant/ignored component policy queried by StackKey.</p>
 */
public final class SccConfig {
    private static final List<String> DEFAULT_VARIANTS = List.of(
            "minecraft:potion_contents",
            "minecraft:stored_enchantments",
            "minecraft:block_entity_data",
            "ironjetpacks:*"
    );

    private static final List<String> DEFAULT_PREFERRED = List.of(
            "minecraft:oak_log", "minecraft:oak_planks", "minecraft:cobblestone",
            "minecraft:stone", "minecraft:coal", "minecraft:white_wool",
            "minecraft:oak_slab", "minecraft:sand", "minecraft:glass",
            "minecraft:glass_pane", "minecraft:terracotta"
    );

    private static final List<String> DEFAULT_IGNORED = List.of(
            "minecraft:damage",
            "minecraft:repair_cost",
            "minecraft:custom_name",
            "minecraft:item_name",
            "minecraft:lore",
            "minecraft:rarity",
            "minecraft:custom_model_data",
            "minecraft:enchantment_glint_override",
            "minecraft:dyed_color",
            "minecraft:hide_additional_tooltip",
            "minecraft:hide_tooltip",
            "minecraft:tooltip_display",
            "minecraft:creative_slot_lock",
            "occultism:spirit_name",
            "sophisticatedcore:number_of_inventory_slots",
            "sophisticatedcore:number_of_upgrade_slots"
    );

    private static final List<String> DEFAULT_TRAITS = List.of(
            "productivefarming:growth",
            "productivefarming:yield",
            "productivefarming:resistance",
            "productivefarming:mutability",
            "draconicevolution"
    );

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String CONFIG_FILE = "config.json";
    private static volatile SccConfig instance = new SccConfig(DEFAULT_VARIANTS, DEFAULT_IGNORED);

    // Core calculation limits retained from SCC 1.7.1 defaults.
    public volatile int maxDepth = 48;
    public volatile int maxNodes = 20_000;
    public volatile int maxMillis = 1_500;
    public volatile List<String> forcedBaseItems = new ArrayList<>();
    public volatile List<String> preferredIngredients = new ArrayList<>(DEFAULT_PREFERRED);
    public volatile List<String> blockedRecipes = new ArrayList<>(List.of("excessive_utilities:keep_paintbrush/*"));
    public volatile List<String> blockedItems = new ArrayList<>(List.of("excessive_utilities:colored_*"));
    public volatile List<String> blockedRecipeTypes = new ArrayList<>(List.of("minecraft:campfire_cooking"));
    public volatile List<String> nonConsumedItems = new ArrayList<>(List.of(
            "*:*_press", "*:*_mold", "*:*_die", "*:*_template", "*:*_pattern", "*:*_stencil"
    ));
    public volatile List<String> hiddenCraftables = new ArrayList<>();
    public volatile boolean useJei = true;
    public volatile boolean useEmi = true;
    public volatile boolean preferSameModRecipes = true;
    public volatile List<String> preferredRecipeNamespaces = new ArrayList<>();
    public volatile boolean autoAnalyse = true;
    public volatile boolean saveAnalysis = true;
    public volatile int analysisMillisPerTick = 4;
    public volatile int analysisMillisWhenMenu = 15;
    public volatile int analysisMillisWhenOpen = 12;
    public volatile int analysisMillisPerFrame = 12;
    /** File logging switches from the original config; SccLog does not consume them yet. */
    public volatile boolean logToFile = true;
    public volatile int logDetail = 1;
    /** Percent multiplier applied to every SCC energy cost (100 = normal). */
    public volatile int powerFactor = 100;
    /** Do bred seeds count as the plain item in recipes (weakest first)? */
    public volatile boolean bredSeedsAsIngredients = true;
    /** How many tier-upgrade particles the client draws. */
    public volatile UpgradeParticles upgradeParticles = UpgradeParticles.ON;
    /** Star Forge/Sky Harvester animation and sound switches (original starAnimations/starSounds). */
    public volatile boolean starAnimations = true;
    public volatile boolean starSounds = true;
    /** Hotbar slots protected from the pick feature, bit 0 = slot 1 (original pickLockedSlots). */
    public volatile int pickLockedSlots = 0;
    /** Middle-click on a block pulls it from the wireless network (original wirelessPick). */
    public volatile boolean wirelessPick = true;
    /** Orders the pulled item when the network has none (original wirelessPickOrder). */
    public volatile boolean wirelessPickOrder = true;
    /** Keeps tools in the hotbar when the pick fills slots (original pickKeepTools). */
    public volatile boolean pickKeepTools = true;
    /** Uses enchanted copies of an item as ingredients (original enchantedAsIngredients). */
    public volatile boolean enchantedAsIngredients = false;
    /** Shows network stock and reservations on hovered items (original stockTooltip). */
    public volatile boolean stockTooltip = true;
    /** Recipe viewer marks: {@code scc} (only SCC screens), {@code always} or {@code never}. */
    public volatile String recipeViewerMarks = "scc";

    // Breaking Calculator, indexed by SccTier ordinal (BASIC..SINGULARITY).
    public volatile int[] breakingBlocks = {1, 1, 1, 4, 8, 16};
    public volatile int[] breakingTicks = {40, 20, 10, 10, 10, 10};
    public volatile boolean breakingOverdrive = true;
    public volatile double breakingOverdriveMax = 40.0D;
    public volatile int[] breakingOverdriveCost = {0, 1, 4, 16, 64};
    public volatile int breakingOverdriveRampSeconds = 10;

    // Design Brush.
    public volatile String design = "dark";
    public volatile List<String> blockDesigns = new ArrayList<>();
    public volatile long designAtlasBase = -1L;
    /** Window/GUI preferences preserved from the original config (SccWindows/SccGuiScale/SccFonts). */
    public volatile boolean windowFade = true;
    public volatile String font = "minecraft";
    public volatile boolean largeText = false;
    public volatile Map<String, String> windowPos = new LinkedHashMap<>();
    public volatile List<String> windowPinned = new ArrayList<>();
    public volatile Map<String, Double> windowGui = new LinkedHashMap<>();
    public volatile int configVersion = 0;
    private static final int CURRENT_VERSION = 9;
    public volatile boolean lightPackMigrated = false;
    /** Corner used by SccNotice: top_left, top_right, bottom_left or bottom_right. */
    public volatile String noticePosition = "top_left";

    /** Particle level for the tier-upgrade animation, read by the client. */
    public enum UpgradeParticles {
        ON, REDUCED, OFF
    }

    // Terminal search state retained from the original SearchBox.
    public volatile boolean rememberSearch = false;
    public volatile String lastSearch = "";
    public volatile List<String> searchHistory = new ArrayList<>();
    public volatile String terminalSort = "amount";
    public volatile String terminalCategory = "all";
    public volatile boolean focusSearchOnOpen = false;
    /** Pinned terminal bar entries; null means the built-in default order. */
    public volatile List<String> terminalBar = null;
    public volatile String terminalFilterAvail = "";
    public volatile boolean terminalFilterFluids = false;
    public volatile boolean terminalFilterChemicals = false;
    public volatile String terminalFilterMod = "";
    public volatile boolean showCraftable = true;
    public volatile boolean onlyAvailableCraftable = true;
    public volatile boolean jeiSearchSync = false;
    public volatile boolean terminalRecentRow = true;
    /** Most recent autocraft orders, newest first (original recentOrders + noteOrder). */
    public volatile List<String> recentOrders = new ArrayList<>();
    public static final int RECENT_ORDERS = 8;
    public volatile boolean showReservedSeparately = true;

    // Autocraft notices and job feedback retained from the original SccConfig.
    public volatile String autocraftNotices = "all";
    public volatile boolean storageWarnings = true;
    public volatile boolean jobToast = true;
    public volatile boolean jobSound = true;
    public volatile float jobSoundVolume = 0.6F;

    // Sound switches and the per-sound mute list (original SccConfig.java:95-129).
    public volatile boolean sounds = true;
    public volatile boolean networkHum = false;
    public volatile List<String> mutedSounds = new ArrayList<>();

    private volatile List<String> variantComponents;
    private volatile List<String> ignoredComponents;
    private volatile List<String> traitComponents;
    private volatile Set<String> variantExact;
    private volatile Set<String> variantNamespaces;
    private volatile Set<String> ignoredExact;
    private volatile Set<String> ignoredNamespaces;
    private volatile Set<String> traitExact;
    private volatile Set<String> traitNamespaces;
    private volatile List<java.util.regex.Pattern> blockedRecipePatterns;
    private volatile List<java.util.regex.Pattern> blockedItemPatterns;
    private volatile List<String> blockedRecipePatternValues;
    private volatile List<String> blockedItemPatternValues;
    private volatile Set<String> blockedRecipeTypeSet;
    private volatile List<String> blockedRecipeTypeValues;

    public SccConfig() {
        this(DEFAULT_VARIANTS, DEFAULT_IGNORED);
    }

    public SccConfig(Collection<String> variantComponents, Collection<String> ignoredComponents) {
        this.variantComponents = cleanList(variantComponents);
        this.ignoredComponents = cleanList(ignoredComponents);
        this.traitComponents = cleanList(DEFAULT_TRAITS);
    }

    public static SccConfig get() {
        return instance;
    }

    /** Replace the immutable policy snapshot; StackKey notices the new object identity and resets caches. */
    public static synchronized void replace(Collection<String> variants, Collection<String> ignored) {
        SccConfig next = instance.copy();
        next.update(variants, ignored);
        instance = next;
    }

    /** Loads the Fabric config without touching registries during early mod initialization. */
    public static synchronized void load() {
        Path file = configPath();
        if (!Files.isRegularFile(file)) {
            instance.migrate();
            instance.sanitize();
            save();
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            ConfigData data = GSON.fromJson(reader, ConfigData.class);
            if (data == null) throw new IllegalStateException("empty config file");
            SccConfig config = fromData(data);
            config.migrate();
            config.sanitize();
            instance = config;
            // Only rewrite when migration or sanitizing changed something: a
            // locked config file must not log an error on every startup.
            if (!GSON.toJson(data).equals(GSON.toJson(ConfigData.from(config)))) save();
        } catch (IOException | RuntimeException error) {
            SccLog.warn("config", "could not load SCC config; defaults retained: " + error.getMessage());
            try {
                Path backup = file.resolveSibling(CONFIG_FILE + ".broken");
                Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException backupError) {
                SccLog.caught("config", "could not back up invalid config", backupError);
            }
        }
    }

    /** Writes the current config atomically so an interrupted shutdown cannot truncate it. */
    public static synchronized void save() {
        Path file = configPath();
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(temporary)) {
                GSON.toJson(ConfigData.from(instance), writer);
            }
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException error) {
            if (error instanceof java.nio.file.AccessDeniedException) {
                SccLog.warn("config", "could not save SCC config: " + file
                        + " is locked or read-only; the running settings stay in memory");
            } else {
                SccLog.error("config", "could not save SCC config", error);
            }
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("scc").resolve(CONFIG_FILE);
    }

    /**
     * Applies the original 1.7.1 migrations (configVersion steps 1..9) to the fields this port
     * carries. Sky/orbit settings belong to the star subsystem and are not ported here.
     */
    private void migrate() {
        if (configVersion >= CURRENT_VERSION) {
            return;
        }
        if (configVersion < 1) {
            addVariant("minecraft:block_entity_data");
        }
        if (configVersion < 2) {
            addBlockedRecipe("excessive_utilities:keep_paintbrush/*");
            addBlockedItem("excessive_utilities:colored_*");
        }
        if (configVersion < 3) {
            if (analysisMillisWhenOpen >= 40) {
                analysisMillisWhenOpen = 12;
            }
            if (analysisMillisPerFrame >= 25) {
                analysisMillisPerFrame = 12;
            }
        }
        if (configVersion < 4) {
            addPreferred("minecraft:glass");
            addPreferred("minecraft:glass_pane");
            addPreferred("minecraft:terracotta");
        }
        if (configVersion < 5
                && blockedRecipeTypes != null
                && blockedRecipeTypes.contains("minecraft:blasting")
                && blockedRecipeTypes.contains("minecraft:smoking")
                && blockedRecipeTypes.contains("minecraft:campfire_cooking")) {
            blockedRecipeTypes = new ArrayList<>(blockedRecipeTypes);
            blockedRecipeTypes.remove("minecraft:blasting");
            blockedRecipeTypes.remove("minecraft:smoking");
            blockedRecipeTypeSet = null;
            blockedRecipeTypeValues = null;
        }
        if (configVersion < 6) {
            addIgnored("occultism:spirit_name");
        }
        if (configVersion < 7) {
            traitComponents = withValue(traitComponents, "draconicevolution");
            traitExact = null;
            traitNamespaces = null;
        }
        if (configVersion < 8) {
            addIgnored("sophisticatedcore:number_of_inventory_slots");
            addIgnored("sophisticatedcore:number_of_upgrade_slots");
        }
        if (configVersion < 9) {
            for (String trait : List.of("justdirethings:forge_energy", "justdirethings:tool_enabled",
                    "justdirethings:ability_cooldowns", "simplemagnets")) {
                traitComponents = withValue(traitComponents, trait);
            }
            traitExact = null;
            traitNamespaces = null;
        }
        configVersion = CURRENT_VERSION;
    }

    private static List<String> withValue(List<String> values, String value) {
        List<String> next = values == null ? new ArrayList<>() : new ArrayList<>(values);
        if (!next.contains(value)) {
            next.add(value);
        }
        return next;
    }

    private void addPreferred(String value) {
        preferredIngredients = withValue(preferredIngredients, value);
    }

    private void addIgnored(String value) {
        ignoredComponents = withValue(ignoredComponents, value);
        variantExact = null;
        variantNamespaces = null;
        ignoredExact = null;
        ignoredNamespaces = null;
    }

    private void addVariant(String value) {
        variantComponents = withValue(variantComponents, value);
        variantExact = null;
        variantNamespaces = null;
        ignoredExact = null;
        ignoredNamespaces = null;
    }

    private void addBlockedRecipe(String value) {
        blockedRecipes = withValue(blockedRecipes, value);
        blockedRecipePatterns = null;
        blockedRecipePatternValues = null;
    }

    private void addBlockedItem(String value) {
        blockedItems = withValue(blockedItems, value);
        blockedItemPatterns = null;
        blockedItemPatternValues = null;
    }

    /** Repairs null collections and out-of-range values after loading, as the original sanitize did. */
    private void sanitize() {
        if (forcedBaseItems == null) {
            forcedBaseItems = new ArrayList<>();
        }
        if (preferredIngredients == null) {
            preferredIngredients = new ArrayList<>();
        }
        if (blockedRecipes == null) {
            blockedRecipes = new ArrayList<>();
        }
        if (blockedItems == null) {
            blockedItems = new ArrayList<>();
        }
        if (preferredRecipeNamespaces == null) {
            preferredRecipeNamespaces = new ArrayList<>();
        }
        if (blockedRecipeTypes == null) {
            blockedRecipeTypes = new ArrayList<>();
        }
        if (nonConsumedItems == null) {
            nonConsumedItems = new ArrayList<>();
        }
        if (hiddenCraftables == null) {
            hiddenCraftables = new ArrayList<>();
        }
        if (variantComponents == null) {
            variantComponents = new ArrayList<>();
        }
        if (traitComponents == null) {
            traitComponents = new ArrayList<>();
        }
        traitExact = null;
        traitNamespaces = null;
        if (lastSearch == null) {
            lastSearch = "";
        }
        if (recentOrders == null) {
            recentOrders = new ArrayList<>();
        }
        if (upgradeParticles == null) {
            upgradeParticles = UpgradeParticles.ON;
        }
        if (!"always".equals(recipeViewerMarks) && !"never".equals(recipeViewerMarks)) {
            recipeViewerMarks = "scc";
        }
        if (!"errors".equals(autocraftNotices) && !"off".equals(autocraftNotices)) {
            autocraftNotices = "all";
        }
        if (!Set.of("top_left", "top_right", "bottom_left", "bottom_right").contains(noticePosition)) {
            noticePosition = "top_left";
        }
        blockedRecipeTypeSet = null;
        blockedRecipeTypeValues = null;
        blockedRecipePatterns = null;
        blockedRecipePatternValues = null;
        blockedItemPatterns = null;
        blockedItemPatternValues = null;
        maxDepth = clamp(maxDepth, 1, 256);
        maxNodes = clamp(maxNodes, 100, 200_000);
        maxMillis = clamp(maxMillis, 200, 20_000);
        analysisMillisPerTick = clamp(analysisMillisPerTick, 1, 45);
        analysisMillisWhenMenu = clamp(analysisMillisWhenMenu, 1, 45);
        analysisMillisWhenOpen = clamp(analysisMillisWhenOpen, 1, 45);
        analysisMillisPerFrame = clamp(analysisMillisPerFrame, 1, 45);
    }

    private SccConfig copy() {
        SccConfig next = new SccConfig(variantComponents, ignoredComponents);
        next.maxDepth = maxDepth;
        next.maxNodes = maxNodes;
        next.maxMillis = maxMillis;
        next.forcedBaseItems = copyList(forcedBaseItems);
        next.preferredIngredients = copyList(preferredIngredients);
        next.blockedRecipes = copyList(blockedRecipes);
        next.blockedItems = copyList(blockedItems);
        next.blockedRecipeTypes = copyList(blockedRecipeTypes);
        next.nonConsumedItems = copyList(nonConsumedItems);
        next.hiddenCraftables = copyList(hiddenCraftables);
        next.useJei = useJei;
        next.useEmi = useEmi;
        next.preferSameModRecipes = preferSameModRecipes;
        next.preferredRecipeNamespaces = copyList(preferredRecipeNamespaces);
        next.autoAnalyse = autoAnalyse;
        next.saveAnalysis = saveAnalysis;
        next.analysisMillisPerTick = analysisMillisPerTick;
        next.analysisMillisWhenMenu = analysisMillisWhenMenu;
        next.analysisMillisWhenOpen = analysisMillisWhenOpen;
        next.analysisMillisPerFrame = analysisMillisPerFrame;
        next.logToFile = logToFile;
        next.logDetail = logDetail;
        next.powerFactor = powerFactor;
        next.bredSeedsAsIngredients = bredSeedsAsIngredients;
        next.traitComponents = copyList(traitComponents);
        next.upgradeParticles = upgradeParticles;
        next.starAnimations = starAnimations;
        next.starSounds = starSounds;
        next.pickLockedSlots = pickLockedSlots;
        next.wirelessPick = wirelessPick;
        next.wirelessPickOrder = wirelessPickOrder;
        next.pickKeepTools = pickKeepTools;
        next.enchantedAsIngredients = enchantedAsIngredients;
        next.stockTooltip = stockTooltip;
        next.recipeViewerMarks = recipeViewerMarks;
        next.design = design;
        next.blockDesigns = copyList(blockDesigns);
        next.designAtlasBase = designAtlasBase;
        next.windowFade = windowFade;
        next.font = font;
        next.largeText = largeText;
        next.windowPos = new LinkedHashMap<>(windowPos);
        next.windowPinned = new ArrayList<>(windowPinned);
        next.windowGui = new LinkedHashMap<>(windowGui);
        next.configVersion = configVersion;
        next.lightPackMigrated = lightPackMigrated;
        next.noticePosition = noticePosition;
        next.rememberSearch = rememberSearch;
        next.lastSearch = lastSearch;
        next.searchHistory = copyList(searchHistory);
        next.recentOrders = copyList(recentOrders);
        next.terminalSort = terminalSort;
        next.terminalCategory = terminalCategory;
        next.focusSearchOnOpen = focusSearchOnOpen;
        next.terminalBar = terminalBar == null ? null : copyList(terminalBar);
        next.terminalFilterAvail = terminalFilterAvail;
        next.terminalFilterFluids = terminalFilterFluids;
        next.terminalFilterChemicals = terminalFilterChemicals;
        next.terminalFilterMod = terminalFilterMod;
        next.showCraftable = showCraftable;
        next.onlyAvailableCraftable = onlyAvailableCraftable;
        next.jeiSearchSync = jeiSearchSync;
        next.terminalRecentRow = terminalRecentRow;
        next.showReservedSeparately = showReservedSeparately;
        next.autocraftNotices = autocraftNotices;
        next.storageWarnings = storageWarnings;
        next.jobToast = jobToast;
        next.jobSound = jobSound;
        next.jobSoundVolume = jobSoundVolume;
        next.sounds = sounds;
        next.networkHum = networkHum;
        next.mutedSounds = copyList(mutedSounds);
        return next;
    }

    private static SccConfig fromData(ConfigData data) {
        SccConfig config = new SccConfig(
                listOrDefault(data.variantComponents, DEFAULT_VARIANTS),
                listOrDefault(data.ignoredComponents, DEFAULT_IGNORED));
        config.maxDepth = clamp(data.maxDepth, 1, 256);
        config.maxNodes = clamp(data.maxNodes, 100, 200_000);
        config.maxMillis = clamp(data.maxMillis, 200, 20_000);
        config.forcedBaseItems = listOrEmpty(data.forcedBaseItems);
        config.preferredIngredients = listOrDefault(data.preferredIngredients, DEFAULT_PREFERRED);
        config.blockedRecipes = listOrDefault(data.blockedRecipes, List.of("excessive_utilities:keep_paintbrush/*"));
        config.blockedItems = listOrDefault(data.blockedItems, List.of("excessive_utilities:colored_*"));
        config.blockedRecipeTypes = listOrDefault(data.blockedRecipeTypes, List.of("minecraft:campfire_cooking"));
        config.nonConsumedItems = listOrDefault(data.nonConsumedItems, List.of(
                "*:*_press", "*:*_mold", "*:*_die", "*:*_template", "*:*_pattern", "*:*_stencil"));
        config.hiddenCraftables = listOrEmpty(data.hiddenCraftables);
        config.useJei = data.useJei;
        config.useEmi = data.useEmi;
        config.preferSameModRecipes = data.preferSameModRecipes;
        config.preferredRecipeNamespaces = listOrEmpty(data.preferredRecipeNamespaces);
        config.autoAnalyse = data.autoAnalyse;
        config.saveAnalysis = data.saveAnalysis;
        config.rememberSearch = data.rememberSearch;
        config.lastSearch = data.lastSearch == null ? "" : data.lastSearch;
        config.searchHistory = listOrEmpty(data.searchHistory);
        config.recentOrders = listOrEmpty(data.recentOrders);
        config.terminalSort = data.terminalSort == null ? "amount" : data.terminalSort;
        config.terminalCategory = data.terminalCategory == null ? "all" : data.terminalCategory;
        config.focusSearchOnOpen = data.focusSearchOnOpen;
        config.terminalBar = data.terminalBar == null ? null : new ArrayList<>(cleanList(data.terminalBar));
        config.terminalFilterAvail = data.terminalFilterAvail == null ? "" : data.terminalFilterAvail;
        config.terminalFilterFluids = data.terminalFilterFluids;
        config.terminalFilterChemicals = data.terminalFilterChemicals;
        config.terminalFilterMod = data.terminalFilterMod == null ? "" : data.terminalFilterMod;
        config.showCraftable = data.showCraftable == null || data.showCraftable;
        config.onlyAvailableCraftable = data.onlyAvailableCraftable == null || data.onlyAvailableCraftable;
        config.jeiSearchSync = data.jeiSearchSync;
        config.terminalRecentRow = data.terminalRecentRow == null || data.terminalRecentRow;
        config.showReservedSeparately = data.showReservedSeparately;
        config.autocraftNotices = "errors".equals(data.autocraftNotices) || "off".equals(data.autocraftNotices) ? data.autocraftNotices : "all";
        config.storageWarnings = data.storageWarnings == null || data.storageWarnings;
        config.jobToast = data.jobToast == null || data.jobToast;
        config.jobSound = data.jobSound == null || data.jobSound;
        config.jobSoundVolume = data.jobSoundVolume == null ? 0.6F : data.jobSoundVolume;
        config.sounds = data.sounds == null || data.sounds;
        config.networkHum = data.networkHum;
        config.mutedSounds = listOrEmpty(data.mutedSounds);
        config.analysisMillisPerTick = clamp(data.analysisMillisPerTick, 1, 45);
        config.analysisMillisWhenMenu = clamp(data.analysisMillisWhenMenu, 1, 45);
        config.analysisMillisWhenOpen = clamp(data.analysisMillisWhenOpen, 1, 45);
        config.analysisMillisPerFrame = clamp(data.analysisMillisPerFrame, 1, 45);
        config.logToFile = data.logToFile;
        config.logDetail = data.logDetail;
        config.powerFactor = data.powerFactor == null ? 100 : clamp(data.powerFactor, 0, 10_000);
        config.bredSeedsAsIngredients = data.bredSeedsAsIngredients;
        config.traitComponents = listOrDefault(data.traitComponents, DEFAULT_TRAITS);
        config.upgradeParticles = data.upgradeParticles == null ? UpgradeParticles.ON : data.upgradeParticles;
        config.starAnimations = data.starAnimations;
        config.starSounds = data.starSounds;
        config.pickLockedSlots = data.pickLockedSlots;
        config.wirelessPick = data.wirelessPick == null || data.wirelessPick;
        config.wirelessPickOrder = data.wirelessPickOrder == null || data.wirelessPickOrder;
        config.pickKeepTools = data.pickKeepTools == null || data.pickKeepTools;
        config.enchantedAsIngredients = data.enchantedAsIngredients != null && data.enchantedAsIngredients;
        config.stockTooltip = data.stockTooltip == null || data.stockTooltip;
        config.recipeViewerMarks = marks(data.recipeViewerMarks);
        config.design = data.design == null ? "dark" : data.design;
        config.blockDesigns = listOrEmpty(data.blockDesigns);
        config.designAtlasBase = data.designAtlasBase;
        config.windowFade = data.windowFade;
        config.font = data.font == null ? "minecraft" : data.font;
        config.largeText = data.largeText;
        config.windowPos = data.windowPos == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data.windowPos);
        config.windowPinned = data.windowPinned == null ? new ArrayList<>() : new ArrayList<>(data.windowPinned);
        config.windowGui = data.windowGui == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data.windowGui);
        config.configVersion = data.configVersion;
        config.lightPackMigrated = data.lightPackMigrated;
        config.noticePosition = data.noticePosition == null
                || !Set.of("top_left", "top_right", "bottom_left", "bottom_right").contains(data.noticePosition)
                ? "top_left" : data.noticePosition;
        return config;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Unknown recipe viewer marks fall back to {@code scc}, as the original fixValues did. */
    private static String marks(String value) {
        return "always".equals(value) || "never".equals(value) ? value : "scc";
    }

    private static List<String> listOrEmpty(List<String> values) {
        return new ArrayList<>(cleanList(values));
    }

    private static List<String> listOrDefault(List<String> values, List<String> fallback) {
        return values == null ? new ArrayList<>(fallback) : new ArrayList<>(cleanList(values));
    }

    private static List<String> copyList(List<String> values) {
        return new ArrayList<>(cleanList(values));
    }

    private static final class ConfigData {
        int maxDepth = 48;
        int maxNodes = 20_000;
        int maxMillis = 1_500;
        List<String> forcedBaseItems = new ArrayList<>();
        List<String> preferredIngredients = new ArrayList<>(DEFAULT_PREFERRED);
        List<String> blockedRecipes = new ArrayList<>(List.of("excessive_utilities:keep_paintbrush/*"));
        List<String> blockedItems = new ArrayList<>(List.of("excessive_utilities:colored_*"));
        List<String> blockedRecipeTypes = new ArrayList<>(List.of("minecraft:campfire_cooking"));
        List<String> nonConsumedItems = new ArrayList<>(List.of(
                "*:*_press", "*:*_mold", "*:*_die", "*:*_template", "*:*_pattern", "*:*_stencil"));
        List<String> hiddenCraftables = new ArrayList<>();
        boolean useJei = true;
        boolean useEmi = true;
        boolean preferSameModRecipes = true;
        List<String> preferredRecipeNamespaces = new ArrayList<>();
        boolean autoAnalyse = true;
        boolean saveAnalysis = true;
        int analysisMillisPerTick = 4;
        int analysisMillisWhenMenu = 15;
        int analysisMillisWhenOpen = 12;
        int analysisMillisPerFrame = 12;
        boolean logToFile = true;
        int logDetail = 1;
        Integer powerFactor = 100;
        boolean bredSeedsAsIngredients = true;
        List<String> traitComponents = new ArrayList<>(DEFAULT_TRAITS);
        UpgradeParticles upgradeParticles = UpgradeParticles.ON;
        boolean starAnimations = true;
        boolean starSounds = true;
        int pickLockedSlots = 0;
        Boolean wirelessPick = true;
        Boolean wirelessPickOrder = true;
        Boolean pickKeepTools = true;
        Boolean enchantedAsIngredients = false;
        Boolean stockTooltip = true;
        String recipeViewerMarks = "scc";
        String design = "dark";
        List<String> blockDesigns = new ArrayList<>();
        long designAtlasBase = -1L;
        boolean windowFade = true;
        String font = "minecraft";
        boolean largeText = false;
        Map<String, String> windowPos = new LinkedHashMap<>();
        List<String> windowPinned = new ArrayList<>();
        Map<String, Double> windowGui = new LinkedHashMap<>();
        int configVersion = 0;
        boolean lightPackMigrated = false;
        String noticePosition = "top_left";
        boolean rememberSearch = false;
        String lastSearch = "";
        List<String> searchHistory = new ArrayList<>();
        List<String> recentOrders = new ArrayList<>();
        String terminalSort = "amount";
        String terminalCategory = "all";
        boolean focusSearchOnOpen = false;
        List<String> terminalBar = null;
        String terminalFilterAvail = "";
        boolean terminalFilterFluids = false;
        boolean terminalFilterChemicals = false;
        String terminalFilterMod = "";
        Boolean showCraftable = true;
        Boolean onlyAvailableCraftable = true;
        boolean jeiSearchSync = false;
        Boolean terminalRecentRow = true;
        boolean showReservedSeparately = true;
        String autocraftNotices = "all";
        Boolean storageWarnings = true;
        Boolean jobToast = true;
        Boolean jobSound = true;
        Float jobSoundVolume = 0.6F;
        Boolean sounds = true;
        boolean networkHum = false;
        List<String> mutedSounds = new ArrayList<>();
        List<String> variantComponents = new ArrayList<>(DEFAULT_VARIANTS);
        List<String> ignoredComponents = new ArrayList<>(DEFAULT_IGNORED);

        static ConfigData from(SccConfig config) {
            ConfigData data = new ConfigData();
            data.maxDepth = config.maxDepth;
            data.maxNodes = config.maxNodes;
            data.maxMillis = config.maxMillis;
            data.forcedBaseItems = copyList(config.forcedBaseItems);
            data.preferredIngredients = copyList(config.preferredIngredients);
            data.blockedRecipes = copyList(config.blockedRecipes);
            data.blockedItems = copyList(config.blockedItems);
            data.blockedRecipeTypes = copyList(config.blockedRecipeTypes);
            data.nonConsumedItems = copyList(config.nonConsumedItems);
            data.hiddenCraftables = copyList(config.hiddenCraftables);
            data.useJei = config.useJei;
            data.useEmi = config.useEmi;
            data.preferSameModRecipes = config.preferSameModRecipes;
            data.preferredRecipeNamespaces = copyList(config.preferredRecipeNamespaces);
            data.autoAnalyse = config.autoAnalyse;
            data.saveAnalysis = config.saveAnalysis;
            data.analysisMillisPerTick = config.analysisMillisPerTick;
            data.analysisMillisWhenMenu = config.analysisMillisWhenMenu;
            data.analysisMillisWhenOpen = config.analysisMillisWhenOpen;
            data.analysisMillisPerFrame = config.analysisMillisPerFrame;
            data.logToFile = config.logToFile;
            data.logDetail = config.logDetail;
            data.powerFactor = config.powerFactor;
            data.bredSeedsAsIngredients = config.bredSeedsAsIngredients;
            data.traitComponents = copyList(config.traitComponents);
            data.upgradeParticles = config.upgradeParticles;
            data.starAnimations = config.starAnimations;
            data.starSounds = config.starSounds;
            data.pickLockedSlots = config.pickLockedSlots;
            data.wirelessPick = config.wirelessPick;
            data.wirelessPickOrder = config.wirelessPickOrder;
            data.pickKeepTools = config.pickKeepTools;
            data.enchantedAsIngredients = config.enchantedAsIngredients;
            data.stockTooltip = config.stockTooltip;
            data.recipeViewerMarks = config.recipeViewerMarks;
            data.design = config.design;
            data.blockDesigns = copyList(config.blockDesigns);
            data.designAtlasBase = config.designAtlasBase;
            data.windowFade = config.windowFade;
            data.font = config.font;
            data.largeText = config.largeText;
            data.windowPos = new LinkedHashMap<>(config.windowPos);
            data.windowPinned = new ArrayList<>(config.windowPinned);
            data.windowGui = new LinkedHashMap<>(config.windowGui);
            data.configVersion = config.configVersion;
            data.lightPackMigrated = config.lightPackMigrated;
            data.noticePosition = config.noticePosition;
            data.rememberSearch = config.rememberSearch;
            data.lastSearch = config.lastSearch;
            data.searchHistory = copyList(config.searchHistory);
            data.recentOrders = copyList(config.recentOrders);
            data.terminalSort = config.terminalSort;
            data.terminalCategory = config.terminalCategory;
            data.focusSearchOnOpen = config.focusSearchOnOpen;
            data.terminalBar = config.terminalBar == null ? null : copyList(config.terminalBar);
            data.terminalFilterAvail = config.terminalFilterAvail;
            data.terminalFilterFluids = config.terminalFilterFluids;
            data.terminalFilterChemicals = config.terminalFilterChemicals;
            data.terminalFilterMod = config.terminalFilterMod;
            data.showCraftable = config.showCraftable;
            data.onlyAvailableCraftable = config.onlyAvailableCraftable;
            data.jeiSearchSync = config.jeiSearchSync;
            data.terminalRecentRow = config.terminalRecentRow;
            data.showReservedSeparately = config.showReservedSeparately;
            data.autocraftNotices = config.autocraftNotices;
            data.storageWarnings = config.storageWarnings;
            data.jobToast = config.jobToast;
            data.jobSound = config.jobSound;
            data.jobSoundVolume = config.jobSoundVolume;
            data.sounds = config.sounds;
            data.networkHum = config.networkHum;
            data.mutedSounds = copyList(config.mutedSounds);
            data.variantComponents = copyList(config.variantComponents);
            data.ignoredComponents = copyList(config.ignoredComponents);
            return data;
        }
    }

    public synchronized void update(Collection<String> variants, Collection<String> ignored) {
        variantComponents = cleanList(variants);
        ignoredComponents = cleanList(ignored);
        variantExact = null;
        variantNamespaces = null;
        ignoredExact = null;
        ignoredNamespaces = null;
    }

    public boolean isVariantComponent(String componentId) {
        if (componentId == null) {
            return false;
        }
        buildVariantCache();
        if (variantExact.contains(componentId)) {
            return true;
        }
        int separator = componentId.indexOf(':');
        if (separator > 0 && variantNamespaces.contains(componentId.substring(0, separator))) {
            return true;
        }
        return !isIgnoredComponent(componentId);
    }

    public boolean isIgnoredComponent(String componentId) {
        if (componentId == null) {
            return true;
        }
        buildIgnoredCache();
        if (ignoredExact.contains(componentId)) {
            return true;
        }
        int separator = componentId.indexOf(':');
        return separator > 0 && ignoredNamespaces.contains(componentId.substring(0, separator));
    }

    public boolean isTraitComponent(String componentId) {
        if (componentId == null) {
            return false;
        }
        buildTraitCache();
        if (traitExact.contains(componentId)) {
            return true;
        }
        int separator = componentId.indexOf(':');
        return separator > 0 && traitNamespaces.contains(componentId.substring(0, separator));
    }


    public boolean isForcedBase(Item item) {
        if (item == null) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key != null && forcedBaseItems.contains(key.toString());
    }

    public Set<Item> forcedBaseItemSet() {
        Set<Item> result = new LinkedHashSet<>();
        for (String id : forcedBaseItems) {
            Item item = itemById(id);
            if (item != null) {
                result.add(item);
            }
        }
        return Set.copyOf(result);
    }

    public List<Item> preferredIngredientList() {
        List<Item> result = new ArrayList<>();
        for (String id : preferredIngredients) {
            Item item = itemById(id);
            if (item != null) {
                result.add(item);
            }
        }
        return List.copyOf(result);
    }

    private static Item itemById(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        try {
            ResourceLocation id = ResourceLocation.parse(rawId);
            return BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public boolean isBlockedRecipe(String recipeId) {
        return matches(blockedRecipes, true, recipeId);
    }

    public boolean isBlockedItem(String encodedItem) {
        return matches(blockedItems, false, encodedItem);
    }

    public boolean isBlockedRecipeType(String recipeTypeId) {
        if (recipeTypeId == null) return false;
        List<String> source = cleanList(blockedRecipeTypes);
        Set<String> cached = blockedRecipeTypeSet;
        if (cached == null || !source.equals(blockedRecipeTypeValues)) {
            synchronized (this) {
                if (blockedRecipeTypeSet == null || !source.equals(blockedRecipeTypeValues)) {
                    blockedRecipeTypeValues = source;
                    blockedRecipeTypeSet = Set.copyOf(source);
                }
                cached = blockedRecipeTypeSet;
            }
        }
        return cached.contains(recipeTypeId);
    }

    public boolean hasBlockedItems() {
        return blockedItems != null && !blockedItems.isEmpty();
    }

    public boolean isHiddenCraftable(Item item) {
        if (item == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        List<String> hidden = hiddenCraftables;
        return id != null && hidden != null && hidden.contains(id.toString());
    }

    public boolean isMuted(String sound) {
        List<String> muted = mutedSounds;
        return muted != null && muted.contains(sound);
    }

    public void setMuted(String sound, boolean muted) {
        List<String> list = mutedSounds;
        if (list == null) {
            list = new ArrayList<>();
            mutedSounds = list;
        }
        list.remove(sound);
        if (muted) {
            list.add(sound);
        }
    }

    /** Records an order at the front of {@link #recentOrders} and persists it (original noteOrder). */
    public void noteOrder(String order) {
        if (order == null || order.isEmpty()) {
            return;
        }
        if (recentOrders == null) {
            recentOrders = new ArrayList<>();
        }
        recentOrders.remove(order);
        recentOrders.add(0, order);
        while (recentOrders.size() > RECENT_ORDERS) {
            recentOrders.remove(recentOrders.size() - 1);
        }
        save();
    }

    public void forgetOrder(String order) {
        if (recentOrders != null && order != null && recentOrders.remove(order)) {
            save();
        }
    }

    public void unhideCraftable(String itemId) {
        List<String> hidden = hiddenCraftables;
        if (itemId != null && hidden != null && hidden.remove(itemId)) {
            save();
        }
    }

    public void clearHiddenCraftables() {
        List<String> hidden = hiddenCraftables;
        if (hidden != null && !hidden.isEmpty()) {
            hidden.clear();
            save();
        }
    }

    private boolean matches(List<String> source, boolean recipePatterns, String value) {
        if (value == null || source == null || source.isEmpty()) return false;
        List<String> values = cleanList(source);
        List<java.util.regex.Pattern> patterns = recipePatterns ? blockedRecipePatterns : blockedItemPatterns;
        List<String> cachedValues = recipePatterns ? blockedRecipePatternValues : blockedItemPatternValues;
        if (patterns == null || !values.equals(cachedValues)) {
            synchronized (this) {
                patterns = recipePatterns ? blockedRecipePatterns : blockedItemPatterns;
                cachedValues = recipePatterns ? blockedRecipePatternValues : blockedItemPatternValues;
                if (patterns == null || !values.equals(cachedValues)) {
                    List<java.util.regex.Pattern> compiled = new ArrayList<>();
                    for (String glob : values) {
                        if (glob != null && !glob.isBlank()) {
                            StringBuilder regex = new StringBuilder();
                            for (int i = 0; i < glob.length(); i++) {
                                char ch = glob.charAt(i);
                                if (ch == '*') regex.append(".*");
                                else regex.append(java.util.regex.Pattern.quote(String.valueOf(ch)));
                            }
                            compiled.add(java.util.regex.Pattern.compile(regex.toString()));
                        }
                    }
                    patterns = List.copyOf(compiled);
                    if (recipePatterns) {
                        blockedRecipePatternValues = values;
                        blockedRecipePatterns = patterns;
                    } else {
                        blockedItemPatternValues = values;
                        blockedItemPatterns = patterns;
                    }
                }
            }
        }
        for (java.util.regex.Pattern pattern : patterns) if (pattern.matcher(value).matches()) return true;
        return false;
    }

    public List<String> variantComponents() {
        return variantComponents;
    }

    public List<String> ignoredComponents() {
        return ignoredComponents;
    }

    public List<String> traitComponents() {
        return traitComponents;
    }

    private void buildVariantCache() {
        if (variantExact != null) {
            return;
        }
        Set<String> exact = new LinkedHashSet<>();
        Set<String> namespaces = new LinkedHashSet<>();
        for (String raw : cleanList(variantComponents)) {
            String value = raw.trim();
            if (value.endsWith(":*")) {
                namespaces.add(value.substring(0, value.length() - 2));
            } else if (value.contains(":")) {
                exact.add(value);
            } else {
                namespaces.add(value);
            }
        }
        variantExact = Set.copyOf(exact);
        variantNamespaces = Set.copyOf(namespaces);
    }

    private void buildIgnoredCache() {
        if (ignoredExact != null) {
            return;
        }
        Set<String> exact = new LinkedHashSet<>();
        Set<String> namespaces = new LinkedHashSet<>();
        for (String raw : cleanList(ignoredComponents)) {
            String value = raw.trim();
            if (value.endsWith(":*")) {
                namespaces.add(value.substring(0, value.length() - 2));
            } else if (value.contains(":")) {
                exact.add(value);
            } else {
                namespaces.add(value);
            }
        }
        ignoredExact = Set.copyOf(exact);
        ignoredNamespaces = Set.copyOf(namespaces);
    }

    private void buildTraitCache() {
        if (traitExact != null) {
            return;
        }
        Set<String> exact = new LinkedHashSet<>();
        Set<String> namespaces = new LinkedHashSet<>();
        for (String raw : cleanList(traitComponents)) {
            String value = raw.trim();
            if (value.endsWith(":*")) {
                namespaces.add(value.substring(0, value.length() - 2));
            } else if (value.contains(":")) {
                exact.add(value);
            } else {
                namespaces.add(value);
            }
        }
        traitExact = Set.copyOf(exact);
        traitNamespaces = Set.copyOf(namespaces);
    }

    private static List<String> cleanList(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>(values.size());
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                cleaned.add(value.trim());
            }
        }
        return List.copyOf(cleaned);
    }
}
