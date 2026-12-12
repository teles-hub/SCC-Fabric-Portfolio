package de.scc.calculator.network;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import de.scc.calculator.SccServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent.Action;

/**
 * Ported from SCC 1.7.1 {@code network/SccHelp}: the {@code /scc help} overview,
 * per-topic detail pages and the paginated server-setting list. Texts and
 * permissions are the original ones; only the platform-specific command
 * registration stays with the caller.
 */
public final class SccHelp {
    static final List<SccHelp.Topic> TOPICS = List.of(
            new SccHelp.Topic("help", "/scc help [command|settings]", "/scc help trust", SccHelp.Perm.ALL),
            new SccHelp.Topic("guide", "/scc guide [chapter] [heading]", "/scc guide quarry", SccHelp.Perm.ALL),
            new SccHelp.Topic("sky", "/scc sky", "/scc sky", SccHelp.Perm.ALL),
            new SccHelp.Topic("shower", "/scc sky shower", "/scc sky shower", SccHelp.Perm.ALL),
            new SccHelp.Topic("order", "/scc order <item> [amount]", "/scc order minecraft:iron_ingot 64", SccHelp.Perm.ALL),
            new SccHelp.Topic("trust", "/scc trust <player> [rights]", "/scc trust Steve take,order", SccHelp.Perm.OWNER),
            new SccHelp.Topic("untrust", "/scc untrust <player>", "/scc untrust Steve", SccHelp.Perm.OWNER),
            new SccHelp.Topic("rights", "/scc rights", "/scc rights", SccHelp.Perm.OWNER),
            new SccHelp.Topic("settings", "/scc <setting> [value|on|off]", "/scc meteorChance 25", SccHelp.Perm.OP),
            new SccHelp.Topic("power", "/scc power [on|off]", "/scc power off", SccHelp.Perm.OP),
            new SccHelp.Topic("list", "/scc list", "/scc list", SccHelp.Perm.OP),
            new SccHelp.Topic("reloadconfig", "/scc reloadconfig", "/scc reloadconfig", SccHelp.Perm.OP),
            new SccHelp.Topic("doctor", "/scc doctor", "/scc doctor", SccHelp.Perm.OP),
            new SccHelp.Topic("selftest", "/scc selftest", "/scc selftest", SccHelp.Perm.OP),
            new SccHelp.Topic("unstick", "/scc unstick", "/scc unstick", SccHelp.Perm.OP),
            new SccHelp.Topic("drain", "/scc drain [chunks]", "/scc drain 4", SccHelp.Perm.OP),
            new SccHelp.Topic("profile", "/scc profile [on|off|reset]", "/scc profile on", SccHelp.Perm.OP),
            new SccHelp.Topic("balance", "/scc balance", "/scc balance", SccHelp.Perm.OP),
            new SccHelp.Topic("meteor", "/scc meteor [x y z]", "/scc meteor ~ ~ ~20", SccHelp.Perm.OP),
            new SccHelp.Topic("conjunction", "/scc sky conjunction", "/scc sky conjunction", SccHelp.Perm.OP),
            new SccHelp.Topic("showerjump", "/scc sky shower jump", "/scc sky shower jump", SccHelp.Perm.OP)
    );
    private static final int PER_PAGE = 8;
    private static final String[] TIERED = new String[]{
            "breakBlocks",
            "breakTicks",
            "quarryTicks",
            "quarryFe",
            "distRate",
            "distTargets",
            "storageItems",
            "storageTanks",
            "storageFluidPerTank",
            "storageChemicalPerTank",
            "storageEnergy",
            "storageSource",
            "storageSouls",
            "calcTicksPerOperation",
            "calcParallelJobs",
            "calcEnergyPerTick",
            "calcRangeBonus"
    };
    private static final String[] TIER_NAMES = new String[]{"Basic", "RedDwarf", "YellowStar", "BlueGiant", "NeutronStar", "Singularity"};
    private static final String[] TIER_KEYS = new String[]{"basic", "red_dwarf", "yellow_star", "blue_giant", "neutron_star", "singularity"};
    private static Predicate<CommandSourceStack> admin;

    private SccHelp() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root, Predicate<CommandSourceStack> adminPredicate) {
        admin = adminPredicate;
        root.then(
                Commands.literal("help").executes(context -> overview(context.getSource()))
                        .then(
                                Commands.literal("settings").requires(adminPredicate)
                                        .executes(context -> settings(context.getSource(), 1))
                                        .then(
                                                Commands.argument("page", IntegerArgumentType.integer(1))
                                                        .executes(context -> settings(context.getSource(), IntegerArgumentType.getInteger(context, "page")))
                                        )
                        )
                        .then(
                                Commands.argument("command", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(suggestions(context.getSource()), builder))
                                        .executes(context -> detail(context.getSource(), StringArgumentType.getString(context, "command")))
                        )
        );
    }

    private static boolean may(CommandSourceStack source, SccHelp.Perm perm) {
        return perm != SccHelp.Perm.OP || admin.test(source);
    }

    private static List<String> suggestions(CommandSourceStack source) {
        ArrayList<String> result = new ArrayList<>();

        for (SccHelp.Topic topic : TOPICS) {
            if (may(source, topic.perm())) {
                result.add(topic.id());
            }
        }

        if (admin.test(source)) {
            for (SccServerConfig.Setting setting : SccServerConfig.settings().values()) {
                result.add(setting.name());
            }
        }

        return result;
    }

    private static int overview(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("scc.help.title").withStyle(ChatFormatting.AQUA), false);

        for (SccHelp.Topic topic : TOPICS) {
            if (may(source, topic.perm())) {
                String filled = fill(topic);
                MutableComponent line = Component.literal(topic.syntax())
                        .withStyle(style -> style.withColor(ChatFormatting.YELLOW)
                                .withClickEvent(suggest(filled))
                                .withHoverEvent(hover(Component.translatable("scc.help.suggest.tip"))));
                line.append(Component.literal(" - ").withStyle(ChatFormatting.DARK_GRAY));
                line.append(Component.translatable("scc.help.cmd." + topic.id()).withStyle(ChatFormatting.GRAY));
                line.append(Component.literal(" "));
                line.append(
                        Component.translatable("scc.help.details")
                                .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                                        .withClickEvent(run("/scc help " + topic.id()))
                                        .withHoverEvent(hover(Component.translatable("scc.help.cmd." + topic.id() + ".more"))))
                );
                source.sendSuccess(() -> line, false);
            }
        }

        String footer = admin.test(source) ? "scc.help.footer.op" : "scc.help.footer";
        source.sendSuccess(() -> Component.translatable(footer).withStyle(ChatFormatting.DARK_GRAY), false);
        return 1;
    }

    static String fill(SccHelp.Topic topic) {
        if (topic.id().equals("settings")) {
            return "/scc ";
        }

        String syntax = topic.syntax();
        int end = syntax.length();

        for (String marker : new String[]{" [", " <"}) {
            int at = syntax.indexOf(marker);
            if (at >= 0 && at < end) {
                end = at;
            }
        }

        return end < syntax.length() ? syntax.substring(0, end) + " " : syntax;
    }

    private static int detail(CommandSourceStack source, String command) {
        String id = command.toLowerCase(Locale.ROOT);

        for (SccHelp.Topic topic : TOPICS) {
            if (topic.id().equals(id) && may(source, topic.perm())) {
                source.sendSuccess(() -> Component.translatable("scc.help.head", topic.id()).withStyle(ChatFormatting.AQUA), false);
                source.sendSuccess(
                        () -> Component.translatable("scc.help.syntax", Component.literal(topic.syntax()).withStyle(ChatFormatting.YELLOW)), false
                );
                source.sendSuccess(() -> Component.translatable("scc.help.cmd." + topic.id() + ".more").withStyle(ChatFormatting.GRAY), false);
                source.sendSuccess(
                        () -> Component.translatable(
                                "scc.help.example",
                                Component.literal(topic.example())
                                        .withStyle(style -> style.withColor(ChatFormatting.YELLOW)
                                                .withClickEvent(suggest(topic.example()))
                                                .withHoverEvent(hover(Component.translatable("scc.help.suggest.tip"))))
                        ),
                        false
                );
                source.sendSuccess(
                        () -> Component.translatable(
                                        "scc.help.who", Component.translatable("scc.help.perm." + topic.perm().name().toLowerCase(Locale.ROOT))
                                )
                                .withStyle(ChatFormatting.DARK_GRAY),
                        false
                );
                return 1;
            }
        }

        if (admin.test(source)) {
            SccServerConfig.Setting setting = SccServerConfig.settings().get(id);
            if (setting != null) {
                source.sendSuccess(() -> Component.translatable("scc.help.head", setting.name()).withStyle(ChatFormatting.AQUA), false);

                for (Component line : settingLines(setting)) {
                    source.sendSuccess(() -> line, false);
                }

                return 1;
            }
        }

        source.sendFailure(Component.translatable("scc.help.unknown", command));
        return 0;
    }

    private static int settings(CommandSourceStack source, int page) {
        ArrayList<SccServerConfig.Setting> all = new ArrayList<>(SccServerConfig.settings().values());
        int pages = (all.size() + PER_PAGE - 1) / PER_PAGE;
        int current = Math.max(1, Math.min(page, pages));
        source.sendSuccess(() -> Component.translatable("scc.help.settings.title", current, pages).withStyle(ChatFormatting.AQUA), false);

        for (int index = (current - 1) * PER_PAGE; index < Math.min(all.size(), current * PER_PAGE); index++) {
            for (Component line : settingLines(all.get(index))) {
                source.sendSuccess(() -> line, false);
            }
        }

        MutableComponent footer = Component.empty();
        if (current > 1) {
            footer.append(
                    Component.translatable("scc.help.settings.prev")
                            .withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(run("/scc help settings " + (current - 1))))
            );
            footer.append(Component.literal("   "));
        }

        if (current < pages) {
            footer.append(
                    Component.translatable("scc.help.settings.next")
                            .withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(run("/scc help settings " + (current + 1))))
            );
            footer.append(Component.literal("   "));
        }

        footer.append(Component.translatable("scc.help.settings.file").withStyle(ChatFormatting.DARK_GRAY));
        source.sendSuccess(() -> footer, false);
        return 1;
    }

    private static List<Component> settingLines(SccServerConfig.Setting setting) {
        String range = setting.bool() ? null : setting.min() + "-" + setting.max();
        MutableComponent name = Component.literal(setting.name())
                .withStyle(style -> style.withColor(ChatFormatting.YELLOW)
                        .withClickEvent(suggest("/scc " + setting.name() + " "))
                        .withHoverEvent(hover(Component.translatable("scc.help.suggest.tip"))));
        name.append(Component.literal(" "));
        name.append(
                Component.translatable(
                                "scc.help.settings.values",
                                Component.literal(setting.show()).withStyle(ChatFormatting.WHITE),
                                defaultShow(setting),
                                range == null ? Component.translatable("scc.help.settings.onoff") : Component.literal(range)
                        )
                        .withStyle(ChatFormatting.GRAY)
        );
        MutableComponent meaning = Component.literal("   ").append(meaning(setting)).withStyle(ChatFormatting.DARK_GRAY);
        return List.of(name, meaning);
    }

    static String defaultShow(SccServerConfig.Setting setting) {
        try {
            Object defaults = new Gson().fromJson("{}", SccServerConfig.class);
            Object value = SccServerConfig.class.getField(setting.name()).get(defaults);
            if (value instanceof Boolean flag) {
                return flag ? "on" : "off";
            } else {
                return String.valueOf(value);
            }
        } catch (Throwable error) {
            return "?";
        }
    }

    static Component meaning(SccServerConfig.Setting setting) {
        String name = setting.name();

        for (String tiered : TIERED) {
            if (name.startsWith(tiered)) {
                String suffix = name.substring(tiered.length());

                for (int tier = 0; tier < TIER_NAMES.length; tier++) {
                    if (TIER_NAMES[tier].equals(suffix)) {
                        String key = "scc.help.setting." + tiered + (tiered.equals("distRate") && tier == TIER_NAMES.length - 1 ? ".unlimited" : "");
                        return Component.translatableWithFallback(key, setting.help(), Component.translatable("scc.tier." + TIER_KEYS[tier]));
                    }
                }
            }
        }

        if (name.startsWith("dilationStep") || name.startsWith("overdriveCost")) {
            String prefix = name.startsWith("dilationStep") ? "dilationStep" : "overdriveCost";

            try {
                int step = Integer.parseInt(name.substring(prefix.length()));
                return Component.translatableWithFallback("scc.help.setting." + prefix, setting.help(), step, 1 << step);
            } catch (NumberFormatException ignored) {
            }
        }

        return Component.translatableWithFallback("scc.help.setting." + name, setting.help());
    }

    private static ClickEvent suggest(String command) {
        return new ClickEvent(Action.SUGGEST_COMMAND, command);
    }

    private static ClickEvent run(String command) {
        return new ClickEvent(Action.RUN_COMMAND, command);
    }

    private static HoverEvent hover(Component text) {
        return new HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, text);
    }

    enum Perm {
        ALL,
        OWNER,
        OP;
    }

    record Topic(String id, String syntax, String example, SccHelp.Perm perm) {
    }
}
