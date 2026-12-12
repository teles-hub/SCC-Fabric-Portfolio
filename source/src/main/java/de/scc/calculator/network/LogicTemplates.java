package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** Ready-made logic plans offered by the editor's template list. */
public final class LogicTemplates {
    public static final String[] IDS = new String[]{
            "iron_alarm", "keep_stock", "overflow", "power_saver", "night_shift", "storage_display"};

    private LogicTemplates() {
    }

    public static String key(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id != null && BuiltInRegistries.ITEM.containsKey(id)
                ? StackKey.of(BuiltInRegistries.ITEM.get(id)).encode() : "";
    }

    private static LogicPlan.Node node(LogicPlan plan, String type, int x, int y, String... params) {
        LogicPlan.Node node = new LogicPlan.Node(plan.nextId(), type, x, y);
        for (int index = 0; index + 1 < params.length; index += 2) {
            node.params.put(params[index], params[index + 1]);
        }
        plan.nodes.add(node);
        return node;
    }

    private static void link(LogicPlan plan, LogicPlan.Node from, LogicPlan.Node to, int in) {
        plan.links.add(new LogicPlan.Link(from.id, 0, to.id, in));
    }

    public static LogicPlan build(String template, Function<String, String> text) {
        LogicPlan plan = new LogicPlan();
        String note = text.apply("scc.logic.tpl." + template + ".note");
        switch (template) {
            case "iron_alarm" -> {
                node(plan, "note", 0, -86, "note", note, "w", "300", "color", "3");
                LogicPlan.Node stock = node(plan, "stock", 0, 0, "item", key("minecraft:iron_ingot"));
                LogicPlan.Node compare = node(plan, "compare", 150, 0, "op", "<", "b", "1000");
                LogicPlan.Node order = node(plan, "order", 300, 0,
                        "item", key("minecraft:iron_ingot"), "target", "1000", "batch", "64");
                LogicPlan.Node route = node(plan, "route", 150, 96);
                LogicPlan.setRouteEntries(route, ironRoute());
                LogicPlan.Node blink = node(plan, "blink", 450, 0, "high", "5", "low", "5");
                LogicPlan.Node out = node(plan, "redstone_out", 600, 0, "side", "all", "mode", "switch");
                link(plan, stock, compare, 0);
                link(plan, compare, order, 0);
                link(plan, route, order, 2);
                link(plan, order, blink, 0);
                link(plan, blink, out, 0);
            }
            case "keep_stock" -> {
                node(plan, "note", 0, -76, "note", note, "w", "300", "color", "1");
                LogicPlan.Node stock = node(plan, "stock", 0, 0, "item", key("minecraft:iron_ingot"));
                LogicPlan.Node compare = node(plan, "compare", 150, 0, "op", "<", "b", "1000");
                LogicPlan.Node order = node(plan, "order", 300, 0,
                        "item", key("minecraft:iron_ingot"), "target", "1000");
                LogicPlan.Node display = node(plan, "display", 150, 96);
                link(plan, stock, compare, 0);
                link(plan, compare, order, 0);
                link(plan, stock, display, 0);
            }
            case "overflow" -> {
                node(plan, "note", 0, -76, "note", note, "w", "300", "color", "3");
                LogicPlan.Node stock = node(plan, "stock", 0, 0, "item", key("minecraft:cobblestone"));
                LogicPlan.Node compare = node(plan, "compare", 150, 0, "op", ">", "b", "10000");
                LogicPlan.Node message = node(plan, "message", 300, 0,
                        "text", text.apply("scc.logic.tpl.overflow.msg"), "cooldown", "300", "style", "bar");
                LogicPlan.Node out = node(plan, "redstone_out", 300, 96, "side", "all", "mode", "switch");
                link(plan, stock, compare, 0);
                link(plan, compare, message, 0);
                link(plan, compare, out, 0);
            }
            case "power_saver" -> {
                node(plan, "note", 0, -86, "note", note, "w", "300", "color", "2");
                LogicPlan.Node power = node(plan, "power", 0, 30);
                LogicPlan.Node low = node(plan, "compare", 150, 0, "op", "<", "b", "20");
                LogicPlan.Node high = node(plan, "compare", 150, 96, "op", ">", "b", "50");
                LogicPlan.Node latch = node(plan, "latch", 300, 30);
                LogicPlan.Node out = node(plan, "redstone_out", 450, 30, "side", "all", "mode", "switch");
                link(plan, power, low, 0);
                link(plan, power, high, 0);
                link(plan, low, latch, 0);
                link(plan, high, latch, 1);
                link(plan, latch, out, 0);
            }
            case "night_shift" -> {
                node(plan, "note", 0, -76, "note", note, "w", "300", "color", "2");
                LogicPlan.Node daytime = node(plan, "daytime", 0, 0, "night", "1");
                LogicPlan.Node order = node(plan, "order", 150, 0,
                        "item", key("minecraft:stone_bricks"), "target", "4096", "batch", "512", "cooldown", "30");
                LogicPlan.Node stock = node(plan, "stock", 0, 96, "item", key("minecraft:stone_bricks"));
                LogicPlan.Node display = node(plan, "display", 150, 120);
                link(plan, daytime, order, 0);
                link(plan, stock, display, 0);
            }
            default -> {
                node(plan, "note", 0, -86, "note", note, "w", "300", "color", "1");
                LogicPlan.Node stock = node(plan, "stock", 0, 0, "item", key("minecraft:cobblestone"));
                LogicPlan.Node divide = node(plan, "math", 150, 0, "op", "/", "b", "1000");
                LogicPlan.Node clamp = node(plan, "math", 300, 0, "op", "min", "b", "15");
                LogicPlan.Node out = node(plan, "redstone_out", 450, 0, "side", "all", "mode", "level");
                LogicPlan.Node display = node(plan, "display", 150, 96);
                LogicPlan.Node compare = node(plan, "compare", 300, 96, "op", ">=", "b", "15000");
                LogicPlan.Node message = node(plan, "message", 450, 96,
                        "text", text.apply("scc.logic.tpl.storage_display.msg"), "cooldown", "600", "style", "bar");
                link(plan, stock, divide, 0);
                link(plan, divide, clamp, 0);
                link(plan, clamp, out, 0);
                link(plan, stock, display, 0);
                link(plan, stock, compare, 0);
                link(plan, compare, message, 0);
            }
        }
        return plan;
    }

    private static List<LogicPlan.RouteEntry> ironRoute() {
        ArrayList<LogicPlan.RouteEntry> entries = new ArrayList<>();
        StackKey iron = StackKey.decode(key("minecraft:iron_ingot"));
        StackKey rawIron = StackKey.decode(key("minecraft:raw_iron"));
        String dustId = key("mekanism:dust_iron");
        StackKey dust = dustId.isEmpty() ? null : StackKey.decode(dustId);
        if (iron != null && rawIron != null) {
            if (dust != null) {
                entries.add(new LogicPlan.RouteEntry(dust, null, "mekanism:enriching", 4, List.of(rawIron), List.of(3)));
                entries.add(new LogicPlan.RouteEntry(iron, null, "minecraft:smelting", 1, List.of(dust), List.of(1)));
            } else {
                entries.add(new LogicPlan.RouteEntry(iron, null, "minecraft:blasting", 1, List.of(rawIron), List.of(1)));
            }
        }
        return entries;
    }
}
