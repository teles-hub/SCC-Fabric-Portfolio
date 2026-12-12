package de.scc.calculator.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.OrbitalOres;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.SccWire;
import de.scc.calculator.platform.PlatformNetwork;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.Map.Entry;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Loads {@code data/scc/scc_balance/**&#47;*.json} from the server datapack, syncs the raw files to
 * clients and serves the {@code /scc balance} command. Port of the NeoForge 1.7.1
 * {@code de.scc.calculator.data.BalanceLoader}.
 *
 * <p>NeoForge hooks were replaced by their Fabric equivalents: {@code AddReloadListenerEvent}
 * became a {@link ResourceManagerHelper#get(PackType)} reload listener on
 * {@link PackType#SERVER_DATA}; {@code RegisterPayloadHandlersEvent} became explicit
 * {@link PlatformNetwork#registerS2C} + {@link SccBig#allow} calls in {@link #registerPayloads()};
 * {@code OnDatapackSyncEvent} became the explicit {@link #sync(ServerPlayer)} and
 * {@link #syncAll(MinecraftServer)} calls; {@code RegisterCommandsEvent} became
 * {@link #registerCommand(CommandDispatcher)}; and {@code IPayloadContext} became
 * {@link SyncPayload#handle()}, invoked from the client receiver.</p>
 *
 * <p>Adaptation: this Fabric core port's {@link SccBalance} is a reduced immutable snapshot
 * without the original {@code load/get/describe} API. This class therefore owns the subset of
 * the balance parser that the port still consumes: {@code tier/*} is applied to
 * {@link SccTier} (with the {@link SccServerConfig} overlay, like the original) and
 * {@code orbital/ores} is exposed through {@link #orbital()}. {@code lens/*},
 * {@code sky_object/*} and {@code star_class/*} stay in the synced file map but are not
 * applied because those systems are not part of this port. The original
 * {@code isMemoryConnection()} check has no Fabric counterpart on the client side, so the
 * payload handler applies unconditionally; in single player that is a harmless idempotent
 * reload, since the server already applied the same files.</p>
 */
public final class BalanceLoader {
    public static final String FOLDER = "scc_balance";
    private static final Gson GSON = new GsonBuilder().create();
    private static final ResourceLocation RELOAD_ID = ResourceLocation.fromNamespaceAndPath("scc", "balance");
    private static volatile Map<String, JsonElement> lastFiles = Map.of();
    private static volatile Map<SccTier, SccBalance.TierValues> tiers = builtInTiers();
    private static volatile SccBalance.OrbitalValues orbital = SccBalance.OrbitalValues.defaults();
    private static boolean registered;

    private BalanceLoader() {
    }

    /**
     * Registers the server datapack listener. Fabric 1.21.1 has no event bus for reload
     * listeners, so this must be called once from the mod initializer.
     */
    public static synchronized void init() {
        if (registered) {
            return;
        }
        registered = true;
        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(new Listener());
    }

    /**
     * Registers the sync payload. Call from {@code PlatformNetwork.registerPayloads()} before
     * the receivers are registered.
     */
    public static void registerPayloads() {
        PlatformNetwork.registerS2C(SyncPayload.TYPE, SyncPayload.CODEC);
        SccBig.allow(SyncPayload.TYPE, SyncPayload.CODEC, PacketFlow.CLIENTBOUND);
    }

    /** Registers {@code /scc balance}; Brigadier merges it into the existing {@code /scc} root. */
    public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> balance = Commands.literal("balance")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    for (String line : describe()) {
                        context.getSource().sendSuccess(() -> Component.literal(line), false);
                    }
                    return 1;
                });
        dispatcher.register(Commands.literal("scc").then(balance));
    }

    /** Sends the currently loaded files to one player (original {@code OnDatapackSyncEvent}). */
    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        SccBig.toPlayer(player, new SyncPayload(GSON.toJson(toJson(lastFiles))));
    }

    /** Sends the currently loaded files to every online player (original datapack sync). */
    public static void syncAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        SyncPayload payload = new SyncPayload(GSON.toJson(toJson(lastFiles)));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            SccBig.toPlayer(player, payload);
        }
    }

    /**
     * Re-applies the last loaded tier files on top of the current server config. Call it after
     * {@link SccServerConfig#changed()}, which otherwise overwrites the datapack tiers with the
     * built-in ones.
     */
    public static void reapply() {
        applyTiers();
    }

    /** The orbital values of the last server/client load, or the shipped defaults. */
    public static SccBalance.OrbitalValues orbital() {
        return orbital;
    }

    /** Original {@code SccBalance.describe()} for the values this port supports. */
    public static List<String> describe() {
        List<String> lines = new ArrayList<>();
        Map<SccTier, SccBalance.TierValues> snapshot = tiers;
        for (SccTier tier : SccTier.values()) {
            SccBalance.TierValues base = snapshot.getOrDefault(tier, tier.builtIn());
            SccBalance.TierValues values = withConfig(tier, base);
            lines.add("tier/" + tier.id() + ": "
                    + (values == base ? "" : "[server config] ")
                    + values.ticksPerOperation() + " ticks/op, "
                    + values.parallelJobs() + " jobs, "
                    + (values.energyPerTick() <= 0L ? "unlimited" : values.energyPerTick() + " FE/t")
                    + ", +" + values.rangeBonus() + " range");
        }
        SccBalance.OrbitalValues values = orbital;
        StringBuilder ticks = new StringBuilder();
        for (SccTier tier : SccTier.values()) {
            ticks.append(ticks.length() == 0 ? "" : "/").append(values.ticksPerHaul(tier));
        }
        lines.add("orbital/ores: "
                + (values.useWorldgen() ? "worldgen ores" : "loot tables only")
                + ", " + values.fePerHaul() + " FE/haul, ticks " + ticks
                + ", " + values.weights().size() + " weight(s)"
                + ", " + values.extra().size() + " extra dimension(s)");
        return lines;
    }

    private static JsonObject toJson(Map<String, JsonElement> files) {
        JsonObject json = new JsonObject();
        files.forEach(json::add);
        return json;
    }

    private static Map<String, JsonElement> fromJson(String raw) {
        return new LinkedHashMap<>(JsonParser.parseString(raw).getAsJsonObject().asMap());
    }

    private static void applyFiles(Map<String, JsonElement> files, String where) {
        Snapshot snapshot = new Snapshot();
        int loaded = 0;
        for (Entry<String, JsonElement> entry : files.entrySet()) {
            String path = entry.getKey();
            if (!entry.getValue().isJsonObject()) {
                SccLog.warn("balance", path + ": not a JSON object - ignored");
                continue;
            }
            try {
                if (snapshot.read(path, entry.getValue().getAsJsonObject())) {
                    loaded++;
                }
            } catch (RuntimeException error) {
                SccLog.warn("balance", path + ": " + error.getMessage() + " - file ignored");
            }
        }
        tiers = Collections.unmodifiableMap(snapshot.tiers);
        orbital = snapshot.orbital;
        applyTiers();
        OrbitalOres.clear();
        SccLog.info("balance", "loaded " + loaded + " balance file(s) on the " + where);
    }

    private static void applyTiers() {
        Map<SccTier, SccBalance.TierValues> snapshot = tiers;
        for (SccTier tier : SccTier.values()) {
            SccBalance.TierValues values = withConfig(tier, snapshot.getOrDefault(tier, tier.builtIn()));
            tier.balance(values.ticksPerOperation(), values.parallelJobs(),
                    values.energyRate(), values.rangeBonus());
        }
    }

    /** Original {@code SccBalance.withConfig}. */
    private static SccBalance.TierValues withConfig(SccTier tier, SccBalance.TierValues values) {
        SccServerConfig config = SccServerConfig.get();
        int index = tier.ordinal();
        long ticks = config.tiered("calcTicksPerOperation", index);
        long jobs = config.tiered("calcParallelJobs", index);
        long energy = config.tiered("calcEnergyPerTick", index);
        long range = config.tiered("calcRangeBonus", index);
        return ticks <= 0L && jobs <= 0L && energy < 0L && range < 0L
                ? values
                : new SccBalance.TierValues(
                        ticks > 0L ? (int) Math.min(72000L, ticks) : values.ticksPerOperation(),
                        jobs > 0L ? (int) Math.min(4096L, jobs) : values.parallelJobs(),
                        energy >= 0L ? energy : values.energyPerTick(),
                        range >= 0L ? (int) Math.min(1000000L, range) : values.rangeBonus());
    }

    private static Map<SccTier, SccBalance.TierValues> builtInTiers() {
        EnumMap<SccTier, SccBalance.TierValues> values = new EnumMap<>(SccTier.class);
        for (SccTier tier : SccTier.values()) {
            values.put(tier, tier.builtIn());
        }
        return Collections.unmodifiableMap(values);
    }

    private static ResourceLocation parseId(String raw) {
        return ResourceLocation.tryParse(raw.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean unknown(String path) {
        SccLog.warn("balance", path + ": unknown file name - see docs/PACKMAKER.md for the list");
        return false;
    }

    private static final class Snapshot {
        private final EnumMap<SccTier, SccBalance.TierValues> tiers = new EnumMap<>(SccTier.class);
        private SccBalance.OrbitalValues orbital = SccBalance.OrbitalValues.defaults();

        private Snapshot() {
            for (SccTier tier : SccTier.values()) {
                tiers.put(tier, tier.builtIn());
            }
        }

        private boolean read(String path, JsonObject json) {
            int slash = path.indexOf('/');
            if (slash < 0) {
                SccLog.warn("balance", path + ": expected <category>/<name>.json - ignored");
                return false;
            }
            String category = path.substring(0, slash);
            String name = path.substring(slash + 1);
            Fields fields = new Fields(path, json);
            switch (category) {
                case "tier" -> {
                    SccTier tier = SccTier.byId(name);
                    if (tier == null || !tier.id().equals(name)) {
                        return unknown(path);
                    }
                    SccBalance.TierValues old = tiers.get(tier);
                    tiers.put(tier, new SccBalance.TierValues(
                            fields.integer("ticks_per_operation", old.ticksPerOperation(), 1, 72000),
                            fields.integer("parallel_jobs", old.parallelJobs(), 1, 4096),
                            fields.longValue("energy_per_tick", old.energyPerTick(), 0L, 9007199254740991L),
                            fields.integer("range_bonus", old.rangeBonus(), 0, 1000000)));
                }
                case "orbital" -> readOrbital(name, path, fields);
                default -> {
                    return unknown(path);
                }
            }
            fields.reportUnused();
            return true;
        }

        /** Original {@code SccBalance.readOrbital}, with resource ids kept as strings. */
        private void readOrbital(String name, String path, Fields fields) {
            if (!"ores".equals(name)) {
                unknown(path);
                return;
            }
            SccBalance.OrbitalValues old = orbital;
            EnumMap<SccTier, Integer> ticks = new EnumMap<>(SccTier.class);
            ticks.putAll(old.ticks());
            EnumMap<SccTier, Double> exponents = new EnumMap<>(SccTier.class);
            exponents.putAll(old.exponents());
            JsonObject tickObject = fields.object("ticks_per_haul");
            if (tickObject != null) {
                for (Entry<String, JsonElement> entry : tickObject.entrySet()) {
                    SccTier tier = SccTier.byId(entry.getKey());
                    if (tier != null && tier.id().equals(entry.getKey())) {
                        ticks.put(tier, (int) Math.max(1L, Math.min(72000L, entry.getValue().getAsLong())));
                    } else {
                        SccLog.warn("balance", path + ": ticks_per_haul - unknown tier " + entry.getKey());
                    }
                }
            }
            JsonObject exponentObject = fields.object("rarity_exponent");
            if (exponentObject != null) {
                for (Entry<String, JsonElement> entry : exponentObject.entrySet()) {
                    SccTier tier = SccTier.byId(entry.getKey());
                    if (tier != null && tier.id().equals(entry.getKey())) {
                        exponents.put(tier, Math.max(0.05, Math.min(2.0, entry.getValue().getAsDouble())));
                    } else {
                        SccLog.warn("balance", path + ": rarity_exponent - unknown tier " + entry.getKey());
                    }
                }
            }
            HashMap<String, Double> weights = new HashMap<>(old.weights());
            JsonObject weightObject = fields.object("weights");
            if (weightObject != null) {
                for (Entry<String, JsonElement> entry : weightObject.entrySet()) {
                    ResourceLocation id = parseId(entry.getKey());
                    if (id == null) {
                        SccLog.warn("balance", path + ": weights - '" + entry.getKey() + "' is not a block id");
                    } else {
                        weights.put(id.toString(), Math.max(0.0, entry.getValue().getAsDouble()));
                    }
                }
            }
            HashMap<String, Map<String, Double>> extra = new HashMap<>(old.extra());
            JsonObject extraObject = fields.object("extra");
            if (extraObject != null) {
                for (Entry<String, JsonElement> entry : extraObject.entrySet()) {
                    ResourceLocation dimension = parseId(entry.getKey());
                    if (dimension != null && entry.getValue().isJsonObject()) {
                        HashMap<String, Double> ores = new HashMap<>();
                        for (Entry<String, JsonElement> ore : entry.getValue().getAsJsonObject().entrySet()) {
                            ResourceLocation id = parseId(ore.getKey());
                            if (id != null) {
                                ores.put(id.toString(), Math.max(0.0, ore.getValue().getAsDouble()));
                            }
                        }
                        extra.put(dimension.toString(), Map.copyOf(ores));
                    } else {
                        SccLog.warn("balance", path + ": extra - '" + entry.getKey()
                                + "' is not a dimension id with an object");
                    }
                }
            }
            orbital = new SccBalance.OrbitalValues(
                    fields.bool("use_worldgen", old.useWorldgen()),
                    fields.integer("fe_per_haul", old.fePerHaul(), 0, 2000000000),
                    ticks,
                    exponents,
                    Map.copyOf(weights),
                    Map.copyOf(extra));
        }
    }

    /**
     * Original {@code SccBalance.Fields}: reads one JSON object, clamps numbers and reports
     * fields nobody consumed (keys starting with {@code _} are documentation).
     */
    private static final class Fields {
        private final String path;
        private final JsonObject object;
        private final Set<String> used = new HashSet<>();

        private Fields(String path, JsonObject object) {
            this.path = path;
            this.object = object;
        }

        private JsonElement take(String name) {
            used.add(name);
            JsonElement value = object.get(name);
            return value != null && !value.isJsonNull() ? value : null;
        }

        private JsonObject object(String name) {
            JsonElement value = take(name);
            if (value == null) return null;
            if (!value.isJsonObject()) throw new IllegalArgumentException(name + " must be an object");
            return value.getAsJsonObject();
        }

        private int integer(String name, int fallback, int min, int max) {
            return (int) longValue(name, fallback, min, max);
        }

        private long longValue(String name, long fallback, long min, long max) {
            JsonElement value = take(name);
            return value == null ? fallback : clamp(name, number(name, value).longValue(), min, max);
        }

        private boolean bool(String name, boolean fallback) {
            JsonElement value = take(name);
            if (value == null) return fallback;
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
            throw new IllegalArgumentException(name + " must be true or false");
        }

        private Number number(String name, JsonElement value) {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) return value.getAsNumber();
            throw new IllegalArgumentException(name + " must be a number");
        }

        private long clamp(String name, long value, long min, long max) {
            if (value >= min && value <= max) return value;
            SccLog.warn("balance", path + ": " + name + " = " + value + " is outside " + min + ".." + max);
            return Math.max(min, Math.min(max, value));
        }

        private void reportUnused() {
            for (String name : object.keySet()) {
                if (!used.contains(name) && !name.startsWith("_")) {
                    SccLog.warn("balance", path + ": unknown field '" + name + "' - ignored");
                }
            }
        }
    }

    /**
     * Server-to-client balance file sync (original {@code BalanceLoader.SyncPayload}). The JSON
     * text travels through {@link SccWire} and, when large, through {@link SccBig} parts.
     */
    public record SyncPayload(String json) implements CustomPacketPayload {
        public static final Type<SyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("scc", "balance_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncPayload> CODEC = StreamCodec.of(
                (buffer, payload) -> SccWire.write(buffer, payload.json()),
                buffer -> new SyncPayload(SccWire.read(buffer)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        /**
         * Client-side apply (original {@code SyncPayload.handle}). Runs on the client thread
         * through {@code ClientPlayNetworking}; no client-only type is referenced here.
         */
        public void handle() {
            Map<String, JsonElement> files;
            try {
                files = fromJson(json);
            } catch (RuntimeException error) {
                SccLog.warn("balance", "could not read the balance values from the server: " + error.getMessage());
                return;
            }
            applyFiles(files, "client");
        }
    }

    private static final class Listener extends SimpleJsonResourceReloadListener
            implements IdentifiableResourceReloadListener {
        private Listener() {
            super(GSON, FOLDER);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager resources,
                             ProfilerFiller profiler) {
            TreeMap<String, JsonElement> accepted = new TreeMap<>();
            for (Entry<ResourceLocation, JsonElement> entry : files.entrySet()) {
                ResourceLocation id = entry.getKey();
                if (!"scc".equals(id.getNamespace())) {
                    SccLog.warn("balance", id + ": balance files must live under data/scc/scc_balance/"
                            + " to override the defaults - ignored");
                } else {
                    accepted.put(id.getPath(), entry.getValue());
                }
            }
            lastFiles = Collections.unmodifiableMap(accepted);
            applyFiles(lastFiles, "server");
        }

        @Override
        public ResourceLocation getFabricId() {
            return RELOAD_ID;
        }

        @Override
        public String getName() {
            return "scc:balance";
        }
    }
}
