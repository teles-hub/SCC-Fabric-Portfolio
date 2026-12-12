package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

public final class LogicPlan {
    public static final String HEADER = "SCCLOGIC1";
    public static final int MAX_NODES = 96;
    public static final int MAX_LINKS = 256;
    public static final int MAX_TEXT = 98304;
    public static final int MAX_ROUTE_ENTRIES = 16;
    public static final int MAX_OWN_INPUTS = 9;
    public static final int MAX_MESSAGE = 120;
    public static final int MAX_COORD = 20000;
    public static final int MAX_NOTE = 300;
    public static final int MAX_CHANNEL = 32;
    public static final int MAX_BLINK = 1200;
    public static final int MAX_RANGE = 64;
    public static final int MAX_RATE = 1024;
    public static final String SHARE_PREFIX = "SCC-LOGIC:";
    private static final String[] NONE = new String[0];
    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    public static final String[] COMPARE_OPS = new String[]{"<", "<=", "=", ">=", ">", "!="};
    public static final String[] MATH_OPS = new String[]{"+", "-", "*", "/", "min", "max"};
    public static final String[] SIDES = new String[]{"all", "down", "up", "north", "south", "west", "east"};
    public static final String[] TARGET_SIDES = new String[]{"down", "up", "north", "south", "west", "east"};
    public final List<Node> nodes = new ArrayList<>();
    public final List<Link> links = new ArrayList<>();

    private static void type(String id, Kind kind, String[] ins, String[] outs, boolean memory, String... params) {
        TYPES.put(id, new Type(id, kind, ins, outs, params, memory));
    }

    private static String[] p(String... values) {
        return values;
    }

    public static Collection<Type> types() {
        return TYPES.values();
    }

    @Nullable
    public static Type type(@Nullable String id) {
        return id == null ? null : TYPES.get(id);
    }

    public static String portKind(String nodeType, String port, boolean out) {
        if (port.equals("route")) {
            return "route";
        }

        if (out) {
            return switch (nodeType) {
                case "compare", "and", "or", "xor", "not", "edge", "latch", "blink", "daytime", "clock", "jobend", "order", "calc" -> "bool";
                default -> "num";
            };
        } else {
            return switch (port) {
                case "on", "set", "reset" -> "bool";
                case "a", "b" -> switch (nodeType) {
                    case "and", "or", "xor" -> "bool";
                    default -> "num";
                };
                case "in" -> switch (nodeType) {
                    case "not", "edge", "counter" -> "bool";
                    default -> "num";
                };
                default -> "num";
            };
        }
    }

    public static boolean boolOut(Node node) {
        if ("machine".equals(node.type)) {
            return !"fill".equals(node.param("what"));
        } else {
            return "player".equals(node.type) ? !node.param("name").isBlank() : "bool".equals(portKind(node.type, "out", true));
        }
    }

    @Nullable
    public Node node(int id) {
        for (Node node : this.nodes) {
            if (node.id == id) {
                return node;
            }
        }

        return null;
    }

    @Nullable
    public Link into(int to, int in) {
        for (Link link : this.links) {
            if (link.to() == to && link.in() == in) {
                return link;
            }
        }

        return null;
    }

    public int nextId() {
        int max = 0;

        for (Node node : this.nodes) {
            max = Math.max(max, node.id);
        }

        return max + 1;
    }

    public LogicPlan copy() {
        LogicPlan copy = new LogicPlan();

        for (Node node : this.nodes) {
            copy.nodes.add(node.copy());
        }

        copy.links.addAll(this.links);
        return copy;
    }

    public static long parseNum(@Nullable String value) {
        if (value != null && !value.isBlank()) {
            try {
                return Long.parseLong(value.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        } else {
            return 0L;
        }
    }

    public String encode() {
        StringBuilder out = new StringBuilder(64 + this.nodes.size() * 48);
        out.append(HEADER).append('\n');

        for (Node node : this.nodes) {
            out.append("N ").append(node.id).append(' ').append(node.type).append(' ').append(node.x).append(' ').append(node.y).append(' ');
            boolean first = true;

            for (Entry<String, String> param : node.params.entrySet()) {
                if (!first) {
                    out.append(';');
                }

                first = false;
                out.append(esc(param.getKey())).append('=').append(esc(param.getValue()));
            }

            out.append('\n');
        }

        for (Link link : this.links) {
            out.append("L ").append(link.from()).append(' ').append(link.out()).append(' ').append(link.to()).append(' ').append(link.in()).append('\n');
        }

        return out.toString();
    }

    @Nullable
    public static LogicPlan decode(@Nullable String text) {
        if (text != null && text.length() <= MAX_TEXT) {
            String[] lines = text.replace("\r", "").split("\n");
            int start = 0;

            while (start < lines.length && (lines[start].trim().isEmpty() || lines[start].trim().startsWith("#"))) {
                start++;
            }

            if (start < lines.length && lines[start].trim().equals(HEADER)) {
                LogicPlan plan = new LogicPlan();

                try {
                    for (int i = start + 1; i < lines.length; i++) {
                        String line = lines[i].trim();
                        if (!line.isEmpty() && !line.startsWith("#")) {
                            if (line.startsWith("N ")) {
                                String[] parts = line.split(" ", 6);
                                if (parts.length < 5) {
                                    return null;
                                }

                                Node node = new Node(Integer.parseInt(parts[1]), parts[2], Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
                                if (parts.length == 6 && !parts[5].isEmpty()) {
                                    for (String param : parts[5].split(";")) {
                                        int eq = param.indexOf('=');
                                        if (eq > 0) {
                                            node.params.put(unesc(param.substring(0, eq)), unesc(param.substring(eq + 1)));
                                        }
                                    }
                                }

                                plan.nodes.add(node);
                                if (plan.nodes.size() > MAX_NODES) {
                                    return null;
                                }
                            } else if (line.startsWith("L ")) {
                                String[] parts = line.split(" ");
                                if (parts.length < 5) {
                                    return null;
                                }

                                plan.links
                                        .add(new Link(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4])));
                                if (plan.links.size() > MAX_LINKS) {
                                    return null;
                                }
                            }
                        }
                    }

                    return plan;
                } catch (NumberFormatException ignored) {
                    return null;
                }
            } else {
                return null;
            }
        } else {
            return null;
        }
    }

    public static String esc(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '%' && c != ';' && c != '=' && c != ' ' && c != '\n' && c != '\r' && c != '\t' && c >= ' ') {
                out.append(c);
            } else {
                out.append('%').append(String.format("%02X", c & 255));
            }
        }

        return out.toString();
    }

    public static String unesc(String value) {
        if (value.indexOf('%') < 0) {
            return value;
        }

        StringBuilder out = new StringBuilder(value.length());

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' && i + 2 < value.length()) {
                try {
                    out.append((char) Integer.parseInt(value.substring(i + 1, i + 3), 16));
                    i += 2;
                    continue;
                } catch (RuntimeException ignored) {
                }
            }

            out.append(c);
        }

        return out.toString();
    }

    @Nullable
    public String validate() {
        if (this.nodes.size() > MAX_NODES) {
            return "nodes";
        }

        if (this.links.size() > MAX_LINKS) {
            return "links";
        }

        HashMap<Integer, Node> byId = new HashMap<>();

        for (Node node : this.nodes) {
            if (node.kind() == null) {
                return "type";
            }

            if (node.id > 0 && node.id <= 100000 && byId.put(node.id, node) == null) {
                if (Math.abs(node.x) <= MAX_COORD && Math.abs(node.y) <= MAX_COORD) {
                    if (node.params.size() > 48) {
                        return "params";
                    }

                    for (Entry<String, String> param : node.params.entrySet()) {
                        if (param.getKey().length() > 16 || param.getValue().length() > 2048) {
                            return "params";
                        }
                    }

                    if (node.param("text").length() > MAX_MESSAGE) {
                        return "params";
                    }

                    if (node.param("note").length() > MAX_NOTE) {
                        return "params";
                    }

                    if (node.param("channel").length() <= MAX_CHANNEL && node.param("name").length() <= 32) {
                        if (!node.param("pos").isEmpty() && parsePos(node.param("pos")) == null) {
                            return "params";
                        }

                        if ("route".equals(node.type) && routeEntries(node).size() > MAX_ROUTE_ENTRIES) {
                            return "params";
                        }
                        continue;
                    }

                    return "params";
                }

                return "coord";
            }

            return "id";
        }

        HashSet<Long> seen = new HashSet<>();

        for (Link link : this.links) {
            Node from = byId.get(link.from());
            Node to = byId.get(link.to());
            if (from != null && to != null && link.from() != link.to()) {
                if (link.out() >= 0 && link.out() < from.kind().outs().length) {
                    if (link.in() >= 0 && link.in() < to.kind().ins().length) {
                        boolean routeOut = from.kind().kind() == Kind.ROUTE;
                        boolean routeIn = "route".equals(to.kind().ins()[link.in()]);
                        if (routeOut != routeIn) {
                            return "routelink";
                        }

                        if (!seen.add((long) link.to() << 8 | link.in())) {
                            return "double";
                        }
                        continue;
                    }

                    return "link";
                }

                return "link";
            }

            return "link";
        }

        return this.order() == null ? "cycle" : null;
    }

    @Nullable
    public List<Node> order() {
        HashMap<Integer, Integer> indegree = new HashMap<>();
        HashMap<Integer, List<Integer>> outgoing = new HashMap<>();

        for (Node node : this.nodes) {
            indegree.put(node.id, 0);
        }

        for (Link link : this.links) {
            Node to = this.node(link.to());
            if (to != null && to.kind() != null && !to.kind().memory() && indegree.containsKey(link.from())) {
                indegree.merge(link.to(), 1, Integer::sum);
                outgoing.computeIfAbsent(link.from(), ignored -> new ArrayList<>()).add(link.to());
            }
        }

        ArrayDeque<Integer> queue = new ArrayDeque<>();

        for (Node node : this.nodes) {
            if (indegree.get(node.id) == 0) {
                queue.add(node.id);
            }
        }

        ArrayList<Node> ordered = new ArrayList<>(this.nodes.size());

        while (!queue.isEmpty()) {
            int id = queue.poll();
            ordered.add(this.node(id));

            for (int next : outgoing.getOrDefault(id, List.of())) {
                if (indegree.merge(next, -1, Integer::sum) == 0) {
                    queue.add(next);
                }
            }
        }

        return ordered.size() == this.nodes.size() ? ordered : null;
    }

    public boolean needsTicks() {
        for (Node node : this.nodes) {
            if ("blink".equals(node.type)) {
                return true;
            }
        }

        return false;
    }

    @Nullable
    public static BlockPos parsePos(@Nullable String value) {
        if (value != null && !value.isBlank()) {
            String[] parts = value.trim().split(",");
            if (parts.length != 3) {
                return null;
            }

            try {
                int x = Integer.parseInt(parts[0].trim());
                int y = Integer.parseInt(parts[1].trim());
                int z = Integer.parseInt(parts[2].trim());
                return Math.abs(x) <= 30000000 && Math.abs(z) <= 30000000 && Math.abs(y) <= 4096 ? new BlockPos(x, y, z) : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        } else {
            return null;
        }
    }

    public static String posText(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static String shareCode(String text) {
        byte[] input = text.getBytes(StandardCharsets.UTF_8);
        Deflater deflater = new Deflater(9);
        deflater.setInput(input);
        deflater.finish();
        ByteArrayOutputStream payload = new ByteArrayOutputStream(input.length / 2 + 16);
        CRC32 crc = new CRC32();
        crc.update(input);
        long checksum = crc.getValue();
        payload.write((int) (checksum >>> 24) & 0xFF);
        payload.write((int) (checksum >>> 16) & 0xFF);
        payload.write((int) (checksum >>> 8) & 0xFF);
        payload.write((int) checksum & 0xFF);
        byte[] buffer = new byte[4096];

        while (!deflater.finished()) {
            payload.write(buffer, 0, deflater.deflate(buffer));
        }

        deflater.end();
        return SHARE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray());
    }

    public static Unpacked unpack(@Nullable String code) {
        if (code != null && !code.isBlank()) {
            String text = code.trim();
            int start = text.indexOf(SHARE_PREFIX);
            if (start >= 0) {
                StringBuilder encoded = new StringBuilder();

                for (int i = start + SHARE_PREFIX.length(); i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (!Character.isWhitespace(c)) {
                        if (c >= 128 || !Character.isLetterOrDigit(c) && c != '-' && c != '_') {
                            break;
                        }

                        encoded.append(c);
                    }
                }

                if (encoded.length() > 196608) {
                    return new Unpacked(null, "toolarge");
                }

                byte[] raw;
                try {
                    raw = Base64.getUrlDecoder().decode(encoded.toString());
                } catch (IllegalArgumentException ignored) {
                    return new Unpacked(null, "damaged");
                }

                if (raw.length < 5) {
                    return new Unpacked(null, "damaged");
                }

                long expected = (raw[0] & 255L) << 24 | (raw[1] & 255L) << 16 | (raw[2] & 255L) << 8 | raw[3] & 255L;
                Inflater inflater = new Inflater();
                inflater.setInput(raw, 4, raw.length - 4);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];

                try {
                    while (!inflater.finished()) {
                        int read = inflater.inflate(buffer);
                        if (read == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                            return new Unpacked(null, "damaged");
                        }

                        output.write(buffer, 0, read);
                        if (output.size() > MAX_TEXT) {
                            return new Unpacked(null, "toolarge");
                        }
                    }
                } catch (DataFormatException ignored) {
                    return new Unpacked(null, "damaged");
                } finally {
                    inflater.end();
                }

                byte[] data = output.toByteArray();
                CRC32 crc = new CRC32();
                crc.update(data);
                return crc.getValue() != expected
                        ? new Unpacked(null, "damaged")
                        : new Unpacked(new String(data, StandardCharsets.UTF_8), null);
            } else if (text.contains(HEADER)) {
                return text.length() > MAX_TEXT ? new Unpacked(null, "toolarge") : new Unpacked(text, null);
            } else {
                return new Unpacked(null, "notcode");
            }
        } else {
            return new Unpacked(null, "empty");
        }
    }

    public static Map<String, Integer> missingMods(LogicPlan plan) {
        TreeMap<String, Integer> missing = new TreeMap<>();

        for (Node node : plan.nodes) {
            for (Entry<String, String> param : node.params.entrySet()) {
                String key = param.getKey();
                if (key.equals("item")) {
                    checkItem(param.getValue(), missing);
                } else if (key.length() > 1 && key.charAt(0) == 'e' && Character.isDigit(key.charAt(1))) {
                    RouteEntry entry = RouteEntry.decode(param.getValue());
                    if (entry == null) {
                        for (String part : param.getValue().split("\t")) {
                            if (part.indexOf(':') > 0 && !part.startsWith("scc:logic")) {
                                checkItem(part, missing);
                            }
                        }
                    }
                }
            }
        }

        return missing;
    }

    private static void checkItem(String id, Map<String, Integer> missing) {
        if (id != null && !id.isEmpty()) {
            int end;
            for (end = 0; end < id.length(); end++) {
                char c = id.charAt(end);
                if (c >= 128 || !Character.isLetterOrDigit(c) && c != '_' && c != ':' && c != '.' && c != '-' && c != '/') {
                    break;
                }
            }

            String trimmed = id.substring(0, end);
            if (trimmed.indexOf(':') > 0) {
                ResourceLocation location = ResourceLocation.tryParse(trimmed);
                if (location != null) {
                    if (!BuiltInRegistries.ITEM.containsKey(location)) {
                        if (!BuiltInRegistries.FLUID.containsKey(location)) {
                            missing.merge(location.getNamespace(), 1, Integer::sum);
                        }
                    }
                }
            }
        }
    }

    public static boolean ownCategoryAllowed(ResourceLocation category) {
        String id = category.toString();
        if (id.equals("minecraft:crafting") || id.startsWith("scc:extra")) {
            return false;
        } else {
            // Inlined equivalent of CustomRecipe.isCustomCategory; same check as SccAutocraftingPlanner.
            boolean custom = "scc".equals(category.getNamespace())
                    && category.getPath().startsWith(CustomProcessingCalculatorBlockEntity.CATEGORY_PREFIX);
            return !custom && !CraftStep.isExternal(category);
        }
    }

    public static List<RouteEntry> routeEntries(Node node) {
        ArrayList<RouteEntry> entries = new ArrayList<>();
        int count = (int) Math.max(0L, Math.min(17L, node.num("n")));

        for (int i = 0; i < count; i++) {
            RouteEntry entry = RouteEntry.decode(node.params.get("e" + i));
            if (entry != null) {
                entries.add(entry);
            }
        }

        return entries;
    }

    public static void setRouteEntries(Node node, List<RouteEntry> entries) {
        node.params.keySet().removeIf(key -> key.startsWith("e") && key.length() > 1 && Character.isDigit(key.charAt(1)));
        int count = Math.min(MAX_ROUTE_ENTRIES, entries.size());

        for (int i = 0; i < count; i++) {
            node.params.put("e" + i, entries.get(i).encode());
        }

        node.params.put("n", Integer.toString(count));
    }

    public static String routeText(Node node) {
        StringBuilder text = new StringBuilder();
        int index = 0;

        for (RouteEntry entry : routeEntries(node)) {
            String encoded = entry.encode();
            if (entry.own()) {
                encoded = "O\tscc:logic/" + node.id + "/" + index + encoded.substring(1);
            }

            text.append(encoded).append('\n');
            index++;
        }

        return text.toString();
    }

    public static boolean isOwnRecipeId(@Nullable String id) {
        return id != null && id.startsWith("scc:logic/");
    }

    static {
        type("stock", Kind.SOURCE, NONE, p("out"), false, "item", "");
        type("onorder", Kind.SOURCE, NONE, p("out"), false, "item", "");
        type("power", Kind.SOURCE, NONE, p("out"), false);
        type("redstone", Kind.SOURCE, NONE, p("out"), false);
        type("clock", Kind.SOURCE, NONE, p("out"), false, "secs", "10");
        type("daytime", Kind.SOURCE, NONE, p("out"), false, "night", "0");
        type("const", Kind.SOURCE, NONE, p("out"), false, "value", "1");
        type("jobs", Kind.SOURCE, NONE, p("out"), false);
        type("machine", Kind.SOURCE, NONE, p("out"), false, "pos", "", "what", "idle");
        type("jobend", Kind.SOURCE, NONE, p("out"), false, "item", "", "what", "done");
        type("radio_rx", Kind.SOURCE, NONE, p("out"), false, "channel", "");
        type("player", Kind.SOURCE, NONE, p("out"), false, "name", "", "what", "online", "range", "16");
        type("compare", Kind.LOGIC, p("a", "b"), p("out"), false, "op", "<", "a", "0", "b", "1000");
        type("and", Kind.LOGIC, p("a", "b"), p("out"), false, "a", "1", "b", "1");
        type("or", Kind.LOGIC, p("a", "b"), p("out"), false, "a", "0", "b", "0");
        type("xor", Kind.LOGIC, p("a", "b"), p("out"), false, "a", "0", "b", "0");
        type("not", Kind.LOGIC, p("a"), p("out"), false, "a", "0");
        type("math", Kind.LOGIC, p("a", "b"), p("out"), false, "op", "+", "a", "0", "b", "0");
        type("delay", Kind.LOGIC, p("in"), p("out"), true, "secs", "5", "in", "0");
        type("edge", Kind.LOGIC, p("in"), p("out"), false, "in", "0");
        type("latch", Kind.LOGIC, p("set", "reset"), p("out"), true, "set", "0", "reset", "0");
        type("counter", Kind.LOGIC, p("in", "reset"), p("out"), true, "in", "0", "reset", "0");
        type("blink", Kind.LOGIC, p("on"), p("out"), false, "on", "1", "high", "5", "low", "5");
        type(
                "order",
                Kind.ACTION,
                p("on", "target", "route"),
                p("busy"),
                false,
                "item",
                "",
                "mode",
                "fill",
                "on",
                "1",
                "target",
                "1000",
                "amount",
                "64",
                "batch",
                "0",
                "cooldown",
                "10"
        );
        type("redstone_out", Kind.ACTION, p("in"), NONE, false, "side", "all", "mode", "switch", "in", "0");
        type("message", Kind.ACTION, p("on"), NONE, false, "text", "", "to", "owner", "style", "chat", "cooldown", "30", "on", "0");
        type("display", Kind.ACTION, p("in"), NONE, false, "in", "0");
        type("radio_tx", Kind.ACTION, p("in"), NONE, false, "channel", "", "in", "0");
        type("calc", Kind.ACTION, p("on"), p("out"), false, "pos", "", "on", "1");
        type("surplus", Kind.ACTION, p("on"), p("out"), false, "item", "", "keep", "1000", "side", "down", "rate", "64", "destroy", "0", "on", "1");
        type("route", Kind.ROUTE, NONE, p("route"), false, "n", "0");
        type("note", Kind.NOTE, NONE, NONE, false, "note", "", "color", "0", "w", "180");
    }

    public enum Kind {
        SOURCE,
        LOGIC,
        ACTION,
        ROUTE,
        NOTE
    }

    public record Link(int from, int out, int to, int in) {
    }

    public static final class Node {
        public int id;
        public String type;
        public int x;
        public int y;
        public final LinkedHashMap<String, String> params = new LinkedHashMap<>();

        public Node(int id, String type, int x, int y) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.y = y;
        }

        public Type kind() {
            return TYPES.get(this.type);
        }

        public String param(String name) {
            String value = this.params.get(name);
            if (value != null) {
                return value;
            }

            Type kind = this.kind();
            String fallback = kind == null ? null : kind.paramDefault(name);
            return fallback == null ? "" : fallback;
        }

        public long num(String name) {
            return parseNum(this.param(name));
        }

        public Node copy() {
            Node copy = new Node(this.id, this.type, this.x, this.y);
            copy.params.putAll(this.params);
            return copy;
        }
    }

    public record RouteEntry(StackKey item, @Nullable String recipeId, @Nullable String category, int count, List<StackKey> inputs, List<Integer> counts) {
        public boolean own() {
            return this.recipeId == null;
        }

        public String encode() {
            StringBuilder out = new StringBuilder();
            if (!this.own()) {
                out.append("R\t").append(this.item.encode()).append('\t').append(this.recipeId);
                return out.toString();
            }

            out.append("O\t").append(this.category).append('\t').append(this.item.encode()).append('\t').append(this.count);

            for (int i = 0; i < this.inputs.size(); i++) {
                out.append('\t').append(this.inputs.get(i).encode()).append('\t').append(this.counts.get(i));
            }

            return out.toString();
        }

        @Nullable
        public static RouteEntry decode(@Nullable String text) {
            if (text != null && !text.isEmpty()) {
                String[] parts = text.split("\t");

                try {
                    if (parts[0].equals("R") && parts.length >= 3) {
                        StackKey item = StackKey.decode(parts[1]);
                        return item != null && !parts[2].isBlank() && parts[2].length() <= 256
                                ? new RouteEntry(item, parts[2], null, 0, List.of(), List.of())
                                : null;
                    }

                    if (parts[0].equals("O") && parts.length >= 4) {
                        StackKey item = StackKey.decode(parts[2]);
                        ResourceLocation category = ResourceLocation.tryParse(parts[1]);
                        if (item != null && category != null && ownCategoryAllowed(category)) {
                            int count = Math.max(1, Math.min(4096, Integer.parseInt(parts[3])));
                            ArrayList<StackKey> inputs = new ArrayList<>();
                            ArrayList<Integer> counts = new ArrayList<>();

                            for (int i = 4; i + 1 < parts.length && inputs.size() < MAX_OWN_INPUTS; i += 2) {
                                StackKey input = StackKey.decode(parts[i]);
                                if (input != null) {
                                    inputs.add(input);
                                    counts.add(Math.max(1, Math.min(4096, Integer.parseInt(parts[i + 1]))));
                                }
                            }

                            return new RouteEntry(item, null, category.toString(), count, List.copyOf(inputs), List.copyOf(counts));
                        } else {
                            return null;
                        }
                    } else {
                        return null;
                    }
                } catch (RuntimeException ignored) {
                    return null;
                }
            } else {
                return null;
            }
        }
    }

    public record Type(String id, Kind kind, String[] ins, String[] outs, String[] params, boolean memory) {
        public int in(String name) {
            for (int i = 0; i < this.ins.length; i++) {
                if (this.ins[i].equals(name)) {
                    return i;
                }
            }

            return -1;
        }

        @Nullable
        public String paramDefault(String name) {
            for (int i = 0; i + 1 < this.params.length; i += 2) {
                if (this.params[i].equals(name)) {
                    return this.params[i + 1];
                }
            }

            return null;
        }
    }

    public record Unpacked(@Nullable String text, @Nullable String error) {
    }
}
