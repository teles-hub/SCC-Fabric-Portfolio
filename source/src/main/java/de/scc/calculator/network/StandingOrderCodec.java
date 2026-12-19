package de.scc.calculator.network;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Rule editor and wire format of {@link StandingOrders}, split out of the
 * engine to keep both files under the project's 500-line limit.
 */
final class StandingOrderCodec {
    private StandingOrderCodec() { }

    @Nullable
    static String apply(StandingOrders orders, String encoded) {
        if (encoded == null || encoded.isEmpty()) return "bad";
        char operation = encoded.charAt(0);
        String body = encoded.substring(1);
        switch (operation) {
            case '!' -> {
                StandingOrders.Rule rule = orders.find(body);
                if (rule == null) return "bad";
                rule.enabled = !rule.enabled;
                rule.wait = 0;
                rule.seen.clear();
                rule.primed = false;
                rule.pending.clear();
                return null;
            }
            case '+', '=' -> {
                return edit(orders, operation, body);
            }
            case '-' -> {
                orders.forget(body);
                return null;
            }
            default -> {
                return "bad";
            }
        }
    }

    @Nullable
    private static String edit(StandingOrders orders, char operation, String body) {
        String[] parts = body.split("\t", -1);
        int offset = operation == '=' ? 1 : 0;
        if (parts.length < offset + 5) return "bad";
        StandingOrders.Rule rule;
        if (operation == '=') {
            rule = orders.find(parts[0]);
            if (rule == null) return "bad";
        } else {
            if (orders.rules.size() >= StandingOrders.MAX_RULES) return "full";
            rule = new StandingOrders.Rule();
            rule.id = newId(orders);
            rule.enabled = true;
        }
        String input = parts[offset].trim();
        String output = parts[offset + 1].trim();
        if (!validInput(input)) return "input";
        if (!StandingOrders.SMELT.equals(output)
                && !(output.startsWith("i:") && ItemFilter.itemOf(output.substring(2)) != null)) return "output";
        int mode;
        long threshold;
        int maxJobs;
        try {
            mode = Integer.parseInt(parts[offset + 2]) == 1 ? 1 : 0;
            threshold = Math.max(0L, Math.min(1_000_000_000L, Long.parseLong(parts[offset + 3])));
            maxJobs = Math.max(1, Math.min(StandingOrders.MAX_JOBS, Integer.parseInt(parts[offset + 4])));
        } catch (NumberFormatException invalid) {
            return "bad";
        }
        if (undoesAnother(orders, rule, input, output)) return "loop";
        rule.input = input;
        rule.output = output;
        rule.mode = mode;
        rule.threshold = threshold;
        rule.maxJobs = maxJobs;
        rule.filter = null;
        rule.seen.clear();
        rule.primed = false;
        rule.pending.clear();
        rule.ratio.clear();
        rule.wait = 0;
        rule.status = "";
        if (operation == '+') orders.rules.add(rule);
        return null;
    }

    static boolean validInput(String input) {
        if (input == null || input.length() < 3 || input.length() > 200) return false;
        for (int index = 0; index < input.length(); index++) {
            char character = input.charAt(index);
            if (character < ' ' || character == 127) return false;
        }
        return input.startsWith("i:")
                ? ItemFilter.itemOf(input.substring(2)) != null
                : input.startsWith("t:") && !input.substring(2).isBlank();
    }

    private static boolean undoesAnother(StandingOrders orders, StandingOrders.Rule candidate,
                                         String input, String output) {
        Item item = output.startsWith("i:") ? ItemFilter.itemOf(output.substring(2)) : null;
        if (item == null) return false;
        ItemFilter filter = new ItemFilter();
        filter.set(0, input);
        for (StandingOrders.Rule rule : orders.rules) {
            if (rule == candidate || !rule.enabled || !rule.output.startsWith("i:")) continue;
            Item produced = ItemFilter.itemOf(rule.output.substring(2));
            if (produced != null && rule.filter().accepts(new ItemStack(item))
                    && filter.accepts(new ItemStack(produced))) return true;
        }
        return false;
    }

    private static String newId(StandingOrders orders) {
        String id;
        do {
            id = Integer.toHexString(ThreadLocalRandom.current().nextInt(4096, 65536));
        } while (orders.find(id) != null);
        return id;
    }

    static String encode(List<StandingOrders.Rule> rules) {
        StringBuilder result = new StringBuilder(rules.size() * 96);
        for (StandingOrders.Rule rule : rules) {
            if (result.length() > 0) result.append('\n');
            result.append(rule.id).append('\t')
                    .append(rule.input).append('\t')
                    .append(rule.output).append('\t')
                    .append(rule.mode).append('\t')
                    .append(rule.threshold).append('\t')
                    .append(rule.maxJobs).append('\t')
                    .append(rule.enabled ? 1 : 0).append('\t')
                    .append(rule.status).append('\t')
                    .append(rule.lastItem).append('\t')
                    .append(rule.lastCount).append('\t')
                    .append(rule.lastTime).append('\t')
                    .append(rule.total);
        }
        return result.toString();
    }

    static List<StandingOrders.Rule> decode(String encoded) {
        ArrayList<StandingOrders.Rule> rules = new ArrayList<>();
        if (encoded == null || encoded.isBlank()) return rules;
        for (String line : encoded.split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length < 7) continue;
            try {
                StandingOrders.Rule rule = new StandingOrders.Rule();
                rule.id = parts[0];
                rule.input = parts[1];
                rule.output = parts[2];
                rule.mode = Integer.parseInt(parts[3]);
                rule.threshold = Long.parseLong(parts[4]);
                rule.maxJobs = Math.max(1, Math.min(StandingOrders.MAX_JOBS, Integer.parseInt(parts[5])));
                rule.enabled = "1".equals(parts[6]);
                if (parts.length > 7) rule.status = parts[7];
                if (parts.length > 8) rule.lastItem = parts[8];
                if (parts.length > 9) rule.lastCount = Long.parseLong(parts[9]);
                if (parts.length > 10) rule.lastTime = Long.parseLong(parts[10]);
                if (parts.length > 11) rule.total = Long.parseLong(parts[11]);
                rules.add(rule);
            } catch (NumberFormatException ignored) {
                // A malformed row only loses that rule, like the original.
            }
            if (rules.size() >= StandingOrders.MAX_RULES) break;
        }
        return rules;
    }

    static String describe(StandingOrders.Rule rule) {
        String input = rule.input;
        if (input.length() >= 2) {
            input = input.startsWith("i:") ? input.substring(2) : "#" + input.substring(2);
        }
        return input + " -> " + rule.output
                + (rule.mode == StandingOrders.MODE_OVERFLOW ? " above " + rule.threshold : " on arrival");
    }

    /** Re-encodes a rule map for diagnostics without exposing mutable state. */
    static Map<String, String> summary(List<StandingOrders.Rule> rules) {
        Map<String, String> result = new LinkedHashMap<>();
        for (StandingOrders.Rule rule : rules) result.put(rule.id, describe(rule) + " [" + rule.status + "]");
        return result;
    }
}
