package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Standing orders of an SCC network, ported from SCC 1.6.5
 * {@code StandingOrders}.
 *
 * <p>The rule model, limits ({@value #MAX_RULES} rules, {@value #MAX_JOBS} jobs),
 * inflow/overflow modes, priming, ratio learning and persistence are unchanged;
 * the rule editor/codec lives in {@link StandingOrderCodec}. The source talked
 * to {@code TerminalBlockEntity} and {@code FuelOrders}; both are replaced by
 * the {@link JobSink} hook (default unavailable) and by
 * {@link ControllerRegistry.ControllerHooks#requestStones}. Without a planner a
 * rule reports {@code noterminal}/{@code noplanner} instead of failing.</p>
 */
public final class StandingOrders {
    public static final int MAX_RULES = 16;
    public static final int MODE_INFLOW = 0;
    public static final int MODE_OVERFLOW = 1;
    public static final String SMELT = "@smelt";
    public static final int MAX_JOBS = 8;
    static final int MAX_BATCH = 256;
    private static final int FAIL_WAIT = 10;
    private static final long ASK_TTL = 1200L;

    final List<Rule> rules = new ArrayList<>();
    private int lastStorages = -1;
    private final Deque<Asked> asked = new ArrayDeque<>();
    private static final Map<Item, Item> SMELTED = new IdentityHashMap<>();
    @Nullable private static Object smeltedFor;

    /** Replacement for the terminal job machinery used by the original rule step. */
    public interface JobSink {
        JobSink NONE = new JobSink() { };

        default boolean available(CalculatorControllerBlockEntity controller, SccNetworkView view) { return false; }
        default int jobsOfRule(CalculatorControllerBlockEntity controller, SccNetworkView view, String ruleId) { return 0; }

        @Nullable
        default Planned start(CalculatorControllerBlockEntity controller, SccNetworkView view,
                              String ruleId, StackKey input, StackKey output, long amount) {
            return null;
        }

        record Planned(StackKey result, long resultCount) { }
    }

    public static volatile JobSink jobSink = JobSink.NONE;

    public List<Rule> rules() { return rules; }

    boolean tick(CalculatorControllerBlockEntity controller, SccNetworkView view, long gameTime) {
        if (rules.isEmpty()) return false;
        while (!asked.isEmpty() && gameTime - asked.peekFirst().time() > ASK_TTL) {
            Asked stale = asked.pollFirst();
            Rule rule = find(stale.rule());
            if (rule != null && "waiting".equals(rule.status)) rule.status = "noanswer";
        }
        String before = displaySignature();
        if (!view.online()) {
            for (Rule rule : rules) if (rule.enabled) rule.status = "offline";
            return !before.equals(displaySignature());
        }
        Map<StackKey, Long> contents = view.itemContents();
        int storages = view.storageCount();
        if (storages != lastStorages) {
            lastStorages = storages;
            for (Rule rule : rules) rule.primed = false;
        }
        for (Rule rule : rules) {
            try {
                step(controller, view, rule, contents, gameTime);
            } catch (Throwable failure) {
                SccLog.warn("rules", "rule " + rule.id + " failed: " + failure);
            }
        }
        return !before.equals(displaySignature());
    }

    private void step(CalculatorControllerBlockEntity controller, SccNetworkView view, Rule rule,
                      Map<StackKey, Long> contents, long gameTime) {
        if (!rule.enabled) {
            rule.status = "off";
            rule.seen.clear();
            rule.primed = false;
            rule.pending.clear();
            return;
        }
        ArrayList<StackKey> matching = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : contents.entrySet()) {
            if (entry.getValue() <= 0L || !rule.filter().accepts(entry.getKey().display())) continue;
            matching.add(entry.getKey());
            if (rule.mode == MODE_INFLOW) {
                long count = entry.getValue();
                Long previous = rule.seen.put(entry.getKey(), count);
                long baseline = !rule.primed ? count : (previous != null ? previous : 0L);
                if (count > baseline) rule.pending.merge(entry.getKey(), count - baseline, Long::sum);
            }
            if (matching.size() >= 64) break;
        }
        if (rule.mode == MODE_INFLOW) {
            if (matching.size() < 64) {
                rule.seen.keySet().retainAll(matching);
                rule.pending.keySet().retainAll(matching);
            }
            rule.primed = true;
        }
        if (rule.wait > 0) {
            rule.wait--;
            return;
        }
        for (Asked outstanding : asked) if (outstanding.rule().equals(rule.id)) return;
        if (!jobSink.available(controller, view)) {
            rule.status = "noterminal";
            return;
        }
        if (jobSink.jobsOfRule(controller, view, rule.id) >= rule.maxJobs) {
            rule.status = "busy";
            return;
        }
        String status = "idle";
        for (StackKey input : matching) {
            long free = view.free(input);
            long amount = rule.mode == MODE_OVERFLOW
                    ? free - Math.max(rule.threshold, 0L)
                    : Math.min(rule.pending.getOrDefault(input, 0L), free);
            if (amount <= 0L) continue;
            StackKey output = outputFor(rule, input, view.level());
            if (output == null) {
                status = "nooutput";
                continue;
            }
            if (output.item() == input.item() || rule.filter().accepts(output.display())) {
                status = "loop";
                continue;
            }
            Double ratio = rule.ratio.get(input);
            long planned = ratio == null ? 1L : (long) Math.floor(amount / Math.max(ratio, 1.0E-6));
            if (planned <= 0L) continue;
            planned = Math.min(planned, MAX_BATCH);
            if (!ControllerRegistry.hooks().requestStones(controller.getLevel(), controller.getBlockPos(),
                    view, output, (int) planned, -5)) {
                rule.status = "noplanner";
                rule.wait = 5;
                return;
            }
            asked.addLast(new Asked(rule.id, input, output, planned, gameTime));
            rule.status = "waiting";
            return;
        }
        rule.status = status;
    }

    @Nullable
    static StackKey outputFor(Rule rule, StackKey input, Level level) {
        if (SMELT.equals(rule.output)) {
            if (smeltedFor != level.getRecipeManager()) {
                SMELTED.clear();
                smeltedFor = level.getRecipeManager();
            }
            Item smelted = SMELTED.computeIfAbsent(input.item(), item -> smelt(level, item));
            return smelted != null && smelted != Items.AIR ? StackKey.of(smelted) : null;
        }
        // LegacyCalculators is not consulted here: the configured item is used as-is.
        Item item = rule.output.startsWith("i:") ? ItemFilter.itemOf(rule.output.substring(2)) : null;
        return item == null ? null : StackKey.of(item);
    }

    private static Item smelt(Level level, Item item) {
        try {
            Optional<RecipeHolder<SmeltingRecipe>> recipe = level.getRecipeManager()
                    .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(new ItemStack(item)), level);
            if (recipe.isEmpty()) return Items.AIR;
            ItemStack result = recipe.get().value().getResultItem(level.registryAccess());
            return result.isEmpty() ? Items.AIR : result.getItem();
        } catch (Throwable failure) {
            return Items.AIR;
        }
    }

    /**
     * Answer from the craft planner. The original parsed a {@code CraftJob} and
     * validated that the plan consumes the rule input; the craft engine is not
     * part of this slice, so a non-blank plan is acknowledged for the oldest
     * outstanding ask and an empty one marks it as not craftable.
     */
    void planned(CalculatorControllerBlockEntity controller, @Nullable String encodedPlan, long gameTime) {
        Asked ask = asked.pollFirst();
        if (ask == null) return;
        Rule rule = find(ask.rule());
        if (rule == null || !rule.enabled) return;
        if (encodedPlan == null || encodedPlan.isBlank()) {
            rule.status = "nocraft";
            rule.wait = FAIL_WAIT;
            return;
        }
        rule.pending.computeIfPresent(ask.input(),
                (key, pending) -> pending - ask.amount() <= 0L ? null : pending - ask.amount());
        rule.status = "ok";
        rule.lastItem = ask.output().encode();
        rule.lastCount = ask.amount();
        rule.lastTime = gameTime;
        rule.total += ask.amount();
    }

    @Nullable
    Rule find(String id) {
        for (Rule rule : rules) if (rule.id.equals(id)) return rule;
        return null;
    }

    /** Drops a rule and any outstanding planner question for it (original '-' case). */
    void forget(String ruleId) {
        rules.removeIf(rule -> rule.id.equals(ruleId));
        asked.removeIf(ask -> ask.rule().equals(ruleId));
    }

    @Nullable
    String apply(String encoded) {
        return StandingOrderCodec.apply(this, encoded);
    }

    String encode() {
        return StandingOrderCodec.encode(rules);
    }

    public static List<Rule> decode(String encoded) {
        return StandingOrderCodec.decode(encoded);
    }

    public static String describe(Rule rule) {
        return StandingOrderCodec.describe(rule);
    }

    private String displaySignature() {
        StringBuilder result = new StringBuilder();
        for (Rule rule : rules) {
            result.append(rule.status).append(rule.lastTime).append(rule.enabled).append('|');
        }
        return result.toString();
    }

    void save(CompoundTag tag) {
        if (!rules.isEmpty()) tag.putString("rules", encode());
    }

    void load(CompoundTag tag) {
        asked.clear();
        List<Rule> decoded = decode(tag.getString("rules"));
        Map<String, Rule> previous = new java.util.LinkedHashMap<>();
        for (Rule rule : rules) previous.put(rule.id, rule);
        rules.clear();
        for (Rule rule : decoded) {
            Rule old = previous.get(rule.id);
            if (old != null && old.input.equals(rule.input) && old.mode == rule.mode) {
                rule.seen.putAll(old.seen);
                rule.primed = old.primed;
                rule.pending.putAll(old.pending);
                rule.ratio.putAll(old.ratio);
                rule.wait = old.wait;
            }
            rules.add(rule);
        }
    }

    record Asked(String rule, StackKey input, StackKey output, long amount, long time) { }

    public static final class Rule {
        String id;
        String input;
        String output;
        int mode;
        long threshold;
        int maxJobs;
        boolean enabled;
        String status = "";
        String lastItem = "";
        long lastCount;
        long lastTime = -1L;
        long total;
        int wait;
        @Nullable ItemFilter filter;
        final Map<StackKey, Long> seen = new HashMap<>();
        boolean primed;
        final Map<StackKey, Long> pending = new HashMap<>();
        final Map<StackKey, Double> ratio = new HashMap<>();

        public String id() { return id; }
        public String input() { return input; }
        public String output() { return output; }
        public int mode() { return mode; }
        public long threshold() { return threshold; }
        public int maxJobs() { return maxJobs; }
        public boolean enabled() { return enabled; }
        public String status() { return status; }
        public String lastItem() { return lastItem; }
        public long lastCount() { return lastCount; }
        public long lastTime() { return lastTime; }
        public long total() { return total; }

        ItemFilter filter() {
            if (filter == null) {
                filter = new ItemFilter();
                filter.set(0, input);
            }
            return filter;
        }
    }
}
