package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag.Default;
import net.minecraft.world.item.Item.TooltipContext;
import org.jetbrains.annotations.Nullable;

/**
 * Parsed terminal search, ported from SCC 1.6.5.
 *
 * <p>Fabric adaptations: {@code ModList} becomes {@link FabricLoader}; the
 * Apothic affix search text is not part of the port, so the tooltip blob only
 * carries the vanilla tooltip lines. Everything else, including the lazy
 * tag/tooltip work window, is the original logic.</p>
 */
public final class SearchQuery {
    private final List<List<Token>> groups;
    private final String raw;
    private static final Map<Item, String> ID_BLOB = new IdentityHashMap<>();
    private static final Map<Item, String> TAG_BLOB = new IdentityHashMap<>();
    private static final Map<String, String> MOD_NAMES = new HashMap<>();
    private static final Map<StackKey, String> TOOLTIP_BLOB = new HashMap<>();
    private static final LinkedHashSet<StackKey> PENDING_TIPS = new LinkedHashSet<>();
    private static final LinkedHashSet<Item> PENDING_TAGS = new LinkedHashSet<>();
    private static long inlineUntil;
    private static int generation;
    private static int doneSinceIdle;
    private static boolean missed;
    private static final long WINDOW_PUMP_NANOS = 5_000_000L;
    public static final long WINDOW_INLINE_NANOS = 3_000_000L;

    private SearchQuery(String raw, List<List<Token>> groups) {
        this.raw = raw;
        this.groups = groups;
    }

    public boolean isEmpty() {
        return this.groups.isEmpty();
    }

    public String raw() {
        return this.raw;
    }

    public boolean isPlainText() {
        if (this.groups.size() != 1) {
            return false;
        }

        for (Token token : this.groups.get(0)) {
            if (token.kind() != Kind.NAME || token.negate()) {
                return false;
            }
        }

        return true;
    }

    public String[] plainWords() {
        if (this.groups.size() != 1) {
            return new String[0];
        }

        List<Token> tokens = this.groups.get(0);
        String[] words = new String[tokens.size()];

        for (int index = 0; index < words.length; index++) {
            words[index] = tokens.get(index).text();
        }

        return words;
    }

    public static SearchQuery parse(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return new SearchQuery("", List.of());
        }

        ArrayList<List<Token>> groups = new ArrayList<>();

        for (String group : normalized.split("\\|")) {
            ArrayList<Token> tokens = new ArrayList<>();

            for (String word : split(group)) {
                Token token = token(word);
                if (token != null) {
                    tokens.add(token);
                }
            }

            if (!tokens.isEmpty()) {
                groups.add(tokens);
            }
        }

        return new SearchQuery(normalized, groups);
    }

    private static List<String> split(String text) {
        ArrayList<String> words = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;

        for (int index = 0; index < text.length(); index++) {
            char ch = text.charAt(index);
            if (ch == '"') {
                quoted = !quoted;
            } else if (ch == ' ' && !quoted) {
                if (current.length() > 0) {
                    words.add(current.toString());
                }

                current.setLength(0);
            } else {
                current.append(ch);
            }
        }

        if (current.length() > 0) {
            words.add(current.toString());
        }

        return words;
    }

    private static Token token(String word) {
        boolean negate = false;
        String text = word;
        if (text.startsWith("-") && text.length() > 1) {
            negate = true;
            text = text.substring(1);
        }

        if (text.isEmpty()) {
            return null;
        }

        char prefix = text.charAt(0);

        Kind kind = switch (prefix) {
            case '#' -> Kind.TAG;
            case '$' -> Kind.TOOLTIP;
            case '%' -> Kind.CATEGORY;
            case '&' -> Kind.ID;
            case '@' -> Kind.MOD;
            default -> Kind.NAME;
        };
        if (kind != Kind.NAME) {
            text = text.substring(1);
        }

        return text.isEmpty() ? null : new Token(kind, text, negate);
    }

    public boolean matches(StackKey key) {
        if (this.groups.isEmpty()) {
            return true;
        }

        for (List<Token> group : this.groups) {
            if (this.matchesGroup(key, group)) {
                return true;
            }
        }

        return false;
    }

    private boolean matchesGroup(StackKey key, List<Token> tokens) {
        Item item = key.item();

        for (Token token : tokens) {
            boolean matched = switch (token.kind()) {
                case NAME -> TerminalList.lowerName(key).contains(token.text());
                case MOD -> modBlob(item).contains(token.text());
                case TAG -> {
                    String tags = tagBlob(item);
                    yield tags == null ? token.negate() : tags.contains(token.text());
                }
                case ID -> idBlob(item).contains(token.text());
                case TOOLTIP -> {
                    String tooltip = tooltipBlob(key);
                    yield tooltip == null ? token.negate() : tooltip.contains(token.text());
                }
                case CATEGORY -> {
                    TerminalCategory category = TerminalCategory.byId(token.text());
                    yield category == null || category.matches(key);
                }
            };
            if (matched == token.negate()) {
                return false;
            }
        }

        return true;
    }

    public boolean matches(String name, List<Item> items) {
        if (this.groups.isEmpty()) {
            return true;
        }

        String lowerName = name == null ? "" : name.toLowerCase(Locale.ROOT);

        for (List<Token> group : this.groups) {
            if (this.matchesGroup(lowerName, items, group)) {
                return true;
            }
        }

        return false;
    }

    public boolean matchesResource(String name, String resourceId) {
        return this.matchesLoose(name, resourceId, "chemical", TerminalCategory.FLUIDS);
    }

    public boolean matchesSource(String name) {
        return this.matchesLoose(name + " source jar", "ars_nouveau:source", "source",
                TerminalCategory.FLUIDS, TerminalCategory.MAGIC);
    }

    public boolean matchesSoul(String name) {
        return this.matchesLoose(name + " warden souls", "industrialforegoingsouls:soul", "soul",
                TerminalCategory.FLUIDS, TerminalCategory.MAGIC);
    }

    private boolean matchesLoose(String name, String resourceId, String extra, TerminalCategory... categories) {
        if (this.groups.isEmpty()) {
            return true;
        }

        String id = resourceId == null ? "" : resourceId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(58);
        String namespace = colon > 0 ? id.substring(0, colon) : "minecraft";
        String path = colon > 0 ? id.substring(colon + 1) : id;
        String blob = (name == null ? "" : name.toLowerCase(Locale.ROOT)) + " " + namespace + " "
                + path.replace('_', ' ') + " " + extra;

        for (List<Token> group : this.groups) {
            boolean all = true;
            Iterator<Token> iterator = group.iterator();

            while (iterator.hasNext()) {
                Token token = iterator.next();

                boolean matched = switch (token.kind()) {
                    case NAME, TOOLTIP -> blob.contains(token.text());
                    case MOD -> modBlob(namespace).contains(token.text());
                    case TAG -> false;
                    case ID -> id.contains(token.text());
                    case CATEGORY -> {
                        TerminalCategory category = TerminalCategory.byId(token.text());
                        if (category != null && category != TerminalCategory.ALL
                                && !Arrays.asList(categories).contains(category)) {
                            yield false;
                        }

                        yield true;
                    }
                };
                if (matched != token.negate()) {
                    continue;
                }

                all = false;
            }

            if (all) {
                return true;
            }
        }

        return false;
    }

    private boolean matchesGroup(String name, List<Item> items, List<Token> tokens) {
        for (Token token : tokens) {
            boolean matched = token.kind() == Kind.NAME ? name.contains(token.text()) : anyItem(items, token);
            if (matched == token.negate()) {
                return false;
            }
        }

        return true;
    }

    private static boolean anyItem(List<Item> items, Token token) {
        for (Item item : items) {
            String blob = switch (token.kind()) {
                case NAME -> "";
                case MOD -> modBlob(item);
                case TAG -> orEmpty(tagBlob(item));
                case ID -> idBlob(item);
                case TOOLTIP -> orEmpty(tooltipBlob(StackKey.of(item)));
                case CATEGORY -> {
                    TerminalCategory category = TerminalCategory.byId(token.text());
                    yield category != null && !category.matches(StackKey.of(item)) ? "" : token.text();
                }
            };
            if (blob.contains(token.text())) {
                return true;
            }
        }

        return false;
    }

    public static List<Component> help(boolean extended) {
        ArrayList<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("scc.gui.terminal.search.tip").withStyle(ChatFormatting.AQUA));
        int last = extended ? 7 : 6;

        for (int index = 1; index <= last; index++) {
            lines.add(Component.translatable("scc.gui.terminal.search.tip" + index).withStyle(ChatFormatting.GRAY));
        }

        return lines;
    }

    private static String idBlob(Item item) {
        String cached = ID_BLOB.get(item);
        if (cached != null) {
            return cached;
        }

        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        String blob = id == null ? "" : id.toString().toLowerCase(Locale.ROOT);
        ID_BLOB.put(item, blob);
        return blob;
    }

    private static String modBlob(Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        return modBlob(id == null ? "minecraft" : id.getNamespace());
    }

    private static String modBlob(String modId) {
        String cached = MOD_NAMES.get(modId);
        if (cached != null) {
            return cached;
        }

        String displayName = modId;

        try {
            displayName = FabricLoader.getInstance().getModContainer(modId)
                    .map(container -> container.getMetadata().getName())
                    .orElse(modId);
        } catch (Throwable ignored) {
            // Loader not available (e.g. a plain unit-test JVM): the id alone is the blob.
        }

        String blob = (modId + " " + displayName).toLowerCase(Locale.ROOT);
        MOD_NAMES.put(modId, blob);
        return blob;
    }

    @Nullable
    private static String tagBlob(Item item) {
        String cached = TAG_BLOB.get(item);
        if (cached != null) {
            return cached;
        } else if (!mayCompute()) {
            PENDING_TAGS.add(item);
            missed = true;
            return null;
        } else {
            return buildTagBlob(item);
        }
    }

    private static String buildTagBlob(Item item) {
        StringBuilder blob = new StringBuilder();

        try {
            for (TagKey<?> tag : item.builtInRegistryHolder().tags().toList()) {
                blob.append(tag.location().getPath()).append(' ').append(tag.location()).append(' ');
            }
        } catch (Throwable ignored) {
            // Unregistered item: an empty tag blob is still a valid answer.
        }

        String value = blob.toString().toLowerCase(Locale.ROOT);
        TAG_BLOB.put(item, value);
        return value;
    }

    @Nullable
    private static String tooltipBlob(StackKey key) {
        String cached = TOOLTIP_BLOB.get(key);
        if (cached != null) {
            return cached;
        } else if (!mayCompute()) {
            PENDING_TIPS.add(key);
            missed = true;
            return null;
        } else {
            return buildTooltipBlob(key);
        }
    }

    private static String buildTooltipBlob(StackKey key) {
        StringBuilder blob = new StringBuilder();

        try {
            Minecraft minecraft = Minecraft.getInstance();
            ItemStack stack = key.display();

            for (Component line : stack.getTooltipLines(TooltipContext.of(minecraft.level), minecraft.player, Default.NORMAL)) {
                blob.append(line.getString()).append(' ');
            }
        } catch (Throwable ignored) {
            // No client/level yet: the blob stays partial and is cached as such.
        }

        String value = blob.toString().toLowerCase(Locale.ROOT);
        TOOLTIP_BLOB.put(key, value);
        return value;
    }

    private static String orEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }

    public static boolean takeMissed() {
        boolean value = missed;
        missed = false;
        return value;
    }

    private static boolean mayCompute() {
        return inlineUntil != 0L && System.nanoTime() < inlineUntil;
    }

    public static void allowInline(long nanos) {
        inlineUntil = nanos <= 0L ? 0L : System.nanoTime() + nanos;
    }

    public static void endInline() {
        inlineUntil = 0L;
    }

    public boolean isSlow() {
        for (List<Token> group : this.groups) {
            for (Token token : group) {
                if (token.kind() == Kind.TOOLTIP || token.kind() == Kind.TAG) {
                    return true;
                }
            }
        }

        return false;
    }

    public static boolean pending() {
        return !PENDING_TIPS.isEmpty() || !PENDING_TAGS.isEmpty();
    }

    public static boolean refilterDue(boolean filtering, int seenGeneration, long lastRefilterMillis) {
        if (!filtering) {
            return false;
        }

        if (pending()) {
            pump(WINDOW_PUMP_NANOS);
        }

        return generation() == seenGeneration ? false : !pending() || Util.getMillis() - lastRefilterMillis >= 200L;
    }

    public static int pendingTooltips() {
        return PENDING_TIPS.size();
    }

    public static int pendingCount() {
        return PENDING_TIPS.size() + PENDING_TAGS.size();
    }

    public static int doneCount() {
        return doneSinceIdle;
    }

    public static int generation() {
        return generation;
    }

    public static boolean pump(long nanos) {
        if (!pending()) {
            doneSinceIdle = 0;
            return false;
        }

        long deadline = System.nanoTime() + nanos;
        int done = 0;

        for (Iterator<Item> iterator = PENDING_TAGS.iterator(); iterator.hasNext() && (done == 0 || System.nanoTime() < deadline); done++) {
            Item item = iterator.next();
            iterator.remove();
            if (!TAG_BLOB.containsKey(item)) {
                buildTagBlob(item);
            }
        }

        for (Iterator<StackKey> iterator = PENDING_TIPS.iterator(); iterator.hasNext() && (done == 0 || System.nanoTime() < deadline); done++) {
            StackKey key = iterator.next();
            iterator.remove();
            if (!TOOLTIP_BLOB.containsKey(key)) {
                buildTooltipBlob(key);
            }
        }

        if (done > 0) {
            doneSinceIdle += done;
            generation++;
        }

        return done > 0;
    }

    public static void dropPending() {
        PENDING_TIPS.clear();
        PENDING_TAGS.clear();
        doneSinceIdle = 0;
    }

    public static void clearCaches() {
        ID_BLOB.clear();
        TAG_BLOB.clear();
        MOD_NAMES.clear();
        TOOLTIP_BLOB.clear();
        dropPending();
        TerminalCategory.clearCaches();
    }

    private enum Kind {
        NAME,
        MOD,
        TAG,
        ID,
        TOOLTIP,
        CATEGORY;
    }

    private record Token(Kind kind, String text, boolean negate) {
    }
}
