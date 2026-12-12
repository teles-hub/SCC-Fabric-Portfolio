package de.scc.calculator.network;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import de.scc.calculator.SccLang;
import de.scc.calculator.SccLog;
import de.scc.calculator.SccProfiler;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.payload.GuideOpenPayload;
import de.scc.calculator.platform.PlatformNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * Ported from SCC 1.7.1 {@code network/SccCommands}: the server-side {@code /scc}
 * command tree (power, settings, network tools, security rights, guide) plus the
 * {@code /scc help} tree from {@link SccHelp}.
 *
 * <p>The NeoForge event hooks became explicit calls from
 * {@code PlatformEvents}: {@code onServerStarting} runs on
 * {@code ServerLifecycleEvents.SERVER_STARTING} and {@code register} runs inside
 * {@code CommandRegistrationCallback}. Subcommands whose backing subsystem is
 * not part of this port are listed where the tree is built.</p>
 */
public final class SccCommands {
    private static final Predicate<CommandSourceStack> ADMIN = source -> source.hasPermission(2);

    private SccCommands() {
    }

    /** Original {@code SccCommands.onServerStarting}: refresh the server settings per server. */
    public static void onServerStarting() {
        SccServerConfig.load();
    }

    /** Original {@code SccCommands.onRegister}. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("scc");
        root.then(
                Commands.literal("power").requires(ADMIN)
                        .executes(context -> show(context.getSource(), "power"))
                        .then(Commands.literal("on").executes(context -> set(context.getSource(), "power", 1L)))
                        .then(Commands.literal("off").executes(context -> set(context.getSource(), "power", 0L)))
        );
        root.then(Commands.literal("list").requires(ADMIN).executes(context -> list(context.getSource())));
        root.then(Commands.literal("reloadconfig").requires(ADMIN).executes(context -> reloadConfig(context.getSource())));
        root.then(Commands.literal("profile").requires(ADMIN)
                .executes(context -> profile(context.getSource()))
                .then(Commands.literal("on").executes(context -> profileSet(context.getSource(), true)))
                .then(Commands.literal("off").executes(context -> profileSet(context.getSource(), false)))
                .then(Commands.literal("reset").executes(context -> {
                    SccProfiler.reset();
                    context.getSource().sendSuccess(
                            () -> Component.literal(SccLang.tr("scc.cmd.profile.reset")), false);
                    return 1;
                })));
        root.then(Commands.literal("selftest").requires(ADMIN)
                .executes(context -> selftest(context.getSource())));
        // Omitted because their source API is not part of this port:
        //  - doctor   (SccCommands.java:73, 163-194: NetworkReport and DoctorPayload)
        //  - unstick  (SccCommands.java:75, 222-256: ProcessingCalculatorBlockEntity.clearStepFilter)
        root.then(
                Commands.literal("drain").requires(ADMIN)
                        .executes(context -> drain(context.getSource(), 8))
                        .then(
                                Commands.argument("chunks", IntegerArgumentType.integer(1, 32))
                                        .executes(context -> drain(context.getSource(), IntegerArgumentType.getInteger(context, "chunks")))
                        )
        );

        for (Map.Entry<String, SccServerConfig.Setting> entry : SccServerConfig.settings().entrySet()) {
            SccServerConfig.Setting setting = entry.getValue();
            LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(setting.name()).requires(ADMIN)
                    .executes(context -> show(context.getSource(), setting.name()));
            if (setting.bool()) {
                literal.then(Commands.literal("on").executes(context -> set(context.getSource(), setting.name(), 1L)));
                literal.then(Commands.literal("off").executes(context -> set(context.getSource(), setting.name(), 0L)));
            } else {
                literal.then(
                        Commands.argument("value", LongArgumentType.longArg(setting.min(), setting.max()))
                                .executes(context -> set(context.getSource(), setting.name(), LongArgumentType.getLong(context, "value")))
                );
            }

            root.then(literal);
        }

        root.then(
                Commands.literal("trust")
                        .then(
                                Commands.argument("player", EntityArgument.player())
                                        .executes(context -> trust(context.getSource(), EntityArgument.getPlayer(context, "player"), null))
                                        .then(
                                                Commands.argument("rights", StringArgumentType.string())
                                                        .executes(
                                                                context -> trust(
                                                                        context.getSource(),
                                                                        EntityArgument.getPlayer(context, "player"),
                                                                        StringArgumentType.getString(context, "rights")
                                                                )
                                                        )
                                        )
                        )
        );
        root.then(
                Commands.literal("untrust")
                        .then(
                                Commands.argument("player", EntityArgument.player())
                                        .executes(context -> untrust(context.getSource(), EntityArgument.getPlayer(context, "player")))
                        )
        );
        root.then(Commands.literal("rights").executes(context -> rightsList(context.getSource())));
        root.then(
                Commands.literal("guide").executes(context -> guide(context.getSource(), "", ""))
                        .then(
                                Commands.argument("chapter", StringArgumentType.word())
                                        .executes(context -> guide(context.getSource(), StringArgumentType.getString(context, "chapter"), ""))
                                        .then(
                                                Commands.argument("head", StringArgumentType.word())
                                                        .executes(
                                                                context -> guide(
                                                                        context.getSource(),
                                                                        StringArgumentType.getString(context, "chapter"),
                                                                        StringArgumentType.getString(context, "head")
                                                                )
                                                        )
                                        )
                        )
        );
        SccOrderCommand.register(root);
        SccHelp.register(root, ADMIN);
        dispatcher.register(root);
    }

    /** Original {@code guide}: truncates both anchors to the payload's 64 chars. */
    private static int guide(CommandSourceStack source, String chapter, String head) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Only players can open the SCC Manual."));
            return 0;
        }

        PlatformNetwork.sendToPlayer(player, new GuideOpenPayload(
                chapter.length() > 64 ? chapter.substring(0, 64) : chapter,
                head.length() > 64 ? head.substring(0, 64) : head));
        return 1;
    }

    /**
     * Original {@code drain}; {@code Waterlog.wet/dry} are inlined over the
     * WATERLOGGED block-state property.
     */
    private static int drain(CommandSourceStack source, int chunks) {
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        int chunkX = center.getX() >> 4;
        int chunkZ = center.getZ() >> 4;
        int drained = 0;
        int visited = 0;

        for (int x = chunkX - chunks; x <= chunkX + chunks; x++) {
            for (int z = chunkZ - chunks; z <= chunkZ + chunks; z++) {
                if (level.hasChunk(x, z)) {
                    visited++;

                    for (BlockEntity entity : new ArrayList<>(level.getChunk(x, z).getBlockEntities().values())) {
                        if (entity instanceof SccNetworkBlockEntity) {
                            BlockState state = entity.getBlockState();
                            if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
                                level.setBlock(entity.getBlockPos(), state.setValue(BlockStateProperties.WATERLOGGED, false), 3);
                                drained++;
                            }
                        }
                    }
                }
            }
        }

        int drainedCount = drained;
        int visitedCount = visited;
        source.sendSuccess(
                () -> Component.translatable("scc.cmd.drain", drainedCount)
                        .withStyle(ChatFormatting.WHITE)
                        .append(Component.translatable("scc.cmd.drain.chunks", visitedCount).withStyle(ChatFormatting.DARK_GRAY)),
                true
        );
        return drained;
    }

    /**
     * Original {@code list}: for a player it opened the settings window through
     * {@code DoctorPayload} and otherwise printed the chat form. That payload is
     * not ported, so the chat form is always used (SccCommands.java:300-308).
     */
    private static int list(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("SCC").withStyle(ChatFormatting.AQUA), false);

        for (SccServerConfig.Setting setting : SccServerConfig.settings().values()) {
            source.sendSuccess(
                    () -> Component.literal("  " + setting.name() + " = ")
                            .withStyle(ChatFormatting.GRAY)
                            .append(Component.literal(setting.show()).withStyle(ChatFormatting.WHITE))
                            .append(Component.literal("   " + setting.help()).withStyle(ChatFormatting.DARK_GRAY)),
                    false
            );
        }

        return 1;
    }

    /**
     * Original {@code reloadConfig} also pushed the new values to every client
     * through {@code ServerConfigPayload.sendToAll} (SccCommands.java:386-392);
     * that payload is not ported. The original {@code NetworkCache.invalidate()}
     * dropped every dimension; this port's cache is dimension-scoped, so only the
     * source level is dropped.
     */
    private static int reloadConfig(CommandSourceStack source) {
        SccServerConfig.load();
        SccNetworkCache.invalidate(source.getLevel());
        source.sendSuccess(() -> Component.translatable("scc.cmd.reloadconfig").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** Original {@code profile}: report window for players, chat lines otherwise. */
    private static int profile(CommandSourceStack source) {
        if (!SccProfiler.on()) {
            source.sendSuccess(() -> SccLang.trc("scc.cmd.profile.off"), false);
            return 0;
        }
        StringBuilder text = new StringBuilder();
        text.append("H\t").append(SccLang.tr("scc.gui.report.profile.head")).append('\n');
        for (String line : SccProfiler.report()) {
            SccLog.warn("timing", line);
            text.append(line.startsWith("Measured") ? "M\t" : "T\t").append(line).append('\n');
        }
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            PlatformNetwork.sendToPlayer(player,
                    new de.scc.calculator.network.payload.DoctorPayload(
                            "scc.gui.report.profile.title", text.toString()));
        } else {
            for (String line : SccProfiler.report()) {
                source.sendSuccess(() -> Component.literal(line), false);
            }
        }
        return 1;
    }

    private static int selftest(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("scc.cmd.needplayer"));
            return 0;
        }
        List<SccSelfTest.Line> lines = SccSelfTest.run(player.serverLevel(), player.blockPosition());
        int failures = 0;
        for (SccSelfTest.Line line : lines) {
            if (line.ok()) continue;
            failures++;
            source.sendFailure(Component.literal(line.what() + ": " + line.detail()));
        }
        int count = failures;
        source.sendSuccess(() -> Component.translatable("scc.cmd.selftest", lines.size() - 1, count), false);
        return failures == 0 ? 1 : 0;
    }

    private static int profileSet(CommandSourceStack source, boolean value) {
        SccProfiler.setOn(value);
        source.sendSuccess(() -> SccLang.trc(value ? "scc.cmd.profile.on" : "scc.cmd.profile.stopped"), false);
        return 1;
    }

    private static int show(CommandSourceStack source, String name) {
        SccServerConfig.Setting setting = find(source, name);
        if (setting == null) {
            return 0;
        }

        source.sendSuccess(() -> Component.literal(setting.name() + " = " + setting.show()), false);
        return 1;
    }

    private static int set(CommandSourceStack source, String name, long value) {
        SccServerConfig.Setting setting = find(source, name);
        if (setting == null) {
            return 0;
        }

        setting.write().accept(value);
        SccServerConfig.save();
        SccServerConfig.changed();
        SccNetworkCache.invalidate(source.getLevel());
        source.sendSuccess(() -> Component.literal(setting.name() + " = " + setting.show()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static SccServerConfig.Setting find(CommandSourceStack source, String name) {
        SccServerConfig.Setting setting = SccServerConfig.settings().get(name.toLowerCase(Locale.ROOT));
        if (setting == null) {
            source.sendFailure(Component.translatable("scc.cmd.unknown", name));
        }

        return setting;
    }

    @Nullable
    private static CalculatorControllerBlockEntity controllerNear(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos origin = BlockPos.containing(source.getPosition());
        BlockPos node = nearestNode(level, origin);
        if (node == null) {
            return null;
        }

        SccNetworkView view;
        try {
            view = SccNetworkScanner.scan(level, node);
        } catch (Throwable error) {
            return null;
        }

        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        return controllers.isEmpty() ? null : controllers.get(0);
    }

    @Nullable
    private static BlockPos nearestNode(ServerLevel level, BlockPos origin) {
        int radius = 12;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius))) {
            if (level.getBlockEntity(pos) instanceof NetworkNode) {
                double distance = pos.distSqr(origin);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = pos.immutable();
                }
            }
        }

        return best;
    }

    private static int trust(CommandSourceStack source, ServerPlayer player, @Nullable String rights) {
        CalculatorControllerBlockEntity controller = controllerNear(source);
        if (controller == null) {
            source.sendFailure(Component.translatable("scc.msg.security.nocontroller"));
            return 0;
        }

        if (!mayManage(source, controller)) {
            return 0;
        }

        int bits = SccSecurity.parse(rights);
        controller.trust(player.getUUID(), player.getGameProfile().getName(), bits);
        String shown = SccSecurity.show(bits);
        source.sendSuccess(
                () -> Component.translatable("scc.msg.security.trusted", player.getGameProfile().getName(), shown).withStyle(ChatFormatting.AQUA), false
        );
        return 1;
    }

    private static int untrust(CommandSourceStack source, ServerPlayer player) {
        CalculatorControllerBlockEntity controller = controllerNear(source);
        if (controller == null) {
            source.sendFailure(Component.translatable("scc.msg.security.nocontroller"));
            return 0;
        }

        if (!mayManage(source, controller)) {
            return 0;
        }

        controller.untrust(player.getUUID());
        source.sendSuccess(
                () -> Component.translatable("scc.msg.security.untrusted", player.getGameProfile().getName()).withStyle(ChatFormatting.AQUA), false
        );
        return 1;
    }

    /**
     * Original {@code rightsList}. {@code CalculatorControllerBlockEntity.trustList()}
     * (original CalculatorControllerBlockEntity.java:1127-1132) is not ported, so the
     * same entries are rebuilt from the ACL's trusted players and teams.
     */
    private static int rightsList(CommandSourceStack source) {
        CalculatorControllerBlockEntity controller = controllerNear(source);
        if (controller == null) {
            source.sendFailure(Component.translatable("scc.msg.security.nocontroller"));
            return 0;
        }

        if (!mayManage(source, controller)) {
            source.sendFailure(Component.translatable("scc.msg.security.notowner"));
            return 0;
        }

        source.sendSuccess(
                () -> Component.translatable("scc.msg.security.owner", controller.ownerName().isEmpty() ? "?" : controller.ownerName())
                        .withStyle(ChatFormatting.AQUA),
                false
        );
        List<String> entries = new ArrayList<>();
        for (SccSecurity.Trusted trusted : SccSecurity.trusted(controller)) {
            entries.add((trusted.name().isEmpty() ? trusted.id().toString() : trusted.name()) + ": " + SccSecurity.show(trusted.bits()));
        }
        if (controller.getLevel() != null) {
            for (SccSecurity.TeamTrust team : SccSecurity.teams(controller, controller.getLevel())) {
                entries.add("[team] " + (team.name().isEmpty() ? team.id().toString() : team.name()) + ": " + SccSecurity.show(team.bits()));
            }
        }
        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("scc.msg.security.none"), false);
            return 1;
        }

        source.sendSuccess(() -> Component.translatable("scc.msg.security.list"), false);

        for (String entry : entries) {
            source.sendSuccess(() -> Component.literal("  " + entry), false);
        }

        return 1;
    }

    private static boolean mayManage(CommandSourceStack source, CalculatorControllerBlockEntity controller) {
        if (source.hasPermission(2)) {
            return true;
        } else if (source.getEntity() instanceof Player player && SccSecurity.mayManage(player, controller)) {
            return true;
        } else {
            source.sendFailure(Component.translatable("scc.msg.security.notowner"));
            return false;
        }
    }
}
