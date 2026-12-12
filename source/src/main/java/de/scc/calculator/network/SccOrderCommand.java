package de.scc.calculator.network;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import de.scc.calculator.SccLog;
import de.scc.calculator.api.SccMachines;
import de.scc.calculator.calc.StackKey;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ported from SCC 1.7.1 {@code network/SccOrderCommand}: the
 * {@code /scc order <item> [amount]} chat command, its item suggestions and the
 * callback that turns an encoded craft plan into a tracked job.
 *
 * <p>NeoForge APIs were replaced by the port's real Fabric/vanilla equivalents:</p>
 * <ul>
 *   <li>{@code NetworkAntennaBlockEntity} is {@link SccNetworkAntennaBlockEntity}
 *       and {@code NetworkView} is {@link SccNetworkView}; the wireless lookup,
 *       dimension link and range check come from {@link WirelessAccess}, which
 *       already ports the original ones.</li>
 *   <li>{@code TerminalBlockEntity} is {@link SccTerminalBlockEntity}.</li>
 *   <li>{@code FuelOrders.request} keeps the {@link FuelOrders#ORDER_ROW}
 *       bookkeeping, but this port has no client-side planner answering with a
 *       plan payload (the original {@code RequesterPlanPayload} row {@code -11}
 *       branch). The top-up order list it creates is planned by
 *       {@link SccAutoReserve}, so {@link #planned} has no payload caller yet;
 *       it stays as the manual callback for an encoded plan.</li>
 *   <li>{@code CraftJob.startJobTracked} has no port counterpart; the job is
 *       started through the server-authoritative
 *       {@link SccServerRecipePlanner#plan}, which re-plans the target instead
 *       of trusting the client's steps.</li>
 *   <li>{@code CraftJob.verify} has no port counterpart, so {@link #missing}
 *       reproduces its stock simulation with the port's
 *       {@code countFor(key, enchantedAllowed)} and
 *       {@link SccMachines#heldTools}. The original {@code countFor(key, job)}
 *       excluded what the job itself held; the port's view only knows the
 *       network-wide stock, so the same pool is used here.</li>
 *   <li>{@code NetworkView.jobSpeed()} is not on the port's view; the identical
 *       accelerator bonus is read from
 *       {@link JobAcceleratorBlockEntity#speedFactor(Level, net.minecraft.core.BlockPos)}.</li>
 *   <li>{@code CraftJob.stepsView()} is the plan's own step list, so the ETA is
 *       computed from the decoded {@link CraftStep} lines of the plan.</li>
 *   <li>{@code CraftJob.releaseResult()} has no equivalent: the port's job
 *       queue owns outputs through escrow and the scheduler.</li>
 * </ul>
 */
public final class SccOrderCommand {
    private static final int MAX_AMOUNT = 1_000_000;
    private static final Map<UUID, Deque<Pending>> OPEN = new ConcurrentHashMap<>();
    private static final long TTL = 60_000L;

    private SccOrderCommand() {
    }

    /** Original {@code SccOrderCommand.register}: adds {@code /scc order}. */
    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(
                Commands.literal("order")
                        .then(
                                Commands.argument("item", ResourceLocationArgument.id())
                                        .suggests(SccOrderCommand::suggest)
                                        .executes(context -> order(context.getSource(),
                                                ResourceLocationArgument.getId(context, "item"), 1))
                                        .then(
                                                Commands.argument("amount", IntegerArgumentType.integer(1, MAX_AMOUNT))
                                                        .executes(context -> order(
                                                                context.getSource(),
                                                                ResourceLocationArgument.getId(context, "item"),
                                                                IntegerArgumentType.getInteger(context, "amount")
                                                        ))
                                        )
                        )
        );
    }

    /**
     * Original {@code suggest}: items stocked by the network reachable from the
     * player's wireless terminal first, then every registered item except air.
     * Suggestions must never break the command, so every failure is swallowed
     * exactly like the original {@code catch (Throwable)}.
     */
    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> context,
                                                          SuggestionsBuilder builder) {
        LinkedHashSet<ResourceLocation> ids = new LinkedHashSet<>();
        ServerPlayer player = context.getSource().getPlayer();
        if (player != null) {
            try {
                ItemStack terminal = WirelessAccess.findAny(player);
                SccNetworkAntennaBlockEntity antenna =
                        terminal.isEmpty() ? null : WirelessAccess.antenna(player, terminal, false);
                if (antenna != null && antenna.getLevel() != null) {
                    SccNetworkView view = antenna.network();
                    if (view != null) {
                        List<ResourceLocation> stocked = new ArrayList<>();
                        for (StackKey key : view.stockLookup(antenna.getLevel().getGameTime(), 100).keySet()) {
                            stocked.add(BuiltInRegistries.ITEM.getKey(key.item()));
                        }

                        stocked.sort(null);
                        ids.addAll(stocked);
                    }
                }
            } catch (Throwable ignored) {
                // Same as the original: a broken terminal or network must not break suggestions.
            }
        }

        ids.addAll(BuiltInRegistries.ITEM.keySet());
        ids.remove(BuiltInRegistries.ITEM.getKey(Items.AIR));
        return SharedSuggestionProvider.suggestResource(ids, builder);
    }

    /** Original {@code order}: validates the wireless link and queues the order. */
    private static int order(CommandSourceStack source, ResourceLocation id, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("scc.cmd.needplayer"));
            return 0;
        }

        Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null || item == Items.AIR) {
            source.sendFailure(Component.translatable("scc.cmd.order.unknown", id.toString()));
            return 0;
        }

        ItemStack terminal = WirelessAccess.findAny(player);
        if (terminal.isEmpty()) {
            source.sendFailure(Component.translatable("scc.cmd.order.noterminal"));
            return 0;
        }

        ResourceKey<Level> dimension = WirelessAccess.linkedDim(terminal);
        SccNetworkAntennaBlockEntity antenna = WirelessAccess.antenna(player, terminal);
        if (antenna == null || dimension == null) {
            source.sendFailure(Component.translatable("scc.msg.wireless.noantenna"));
            return 0;
        }

        if (!WirelessAccess.inRange(player, antenna, dimension)) {
            source.sendFailure(Component.translatable("scc.msg.wireless.outofrange", antenna.range()));
            return 0;
        }

        SccNetworkView view = antenna.network();
        if (view == null) {
            // Port note: SccTerminalBlockEntity.network() is nullable where the original never returned null.
            source.sendFailure(Component.translatable("scc.cmd.order.offline"));
            return 0;
        }

        if (!SccSecurity.check(player, view, SccSecurity.Right.ORDER)) {
            return 0;
        }

        if (!view.online()) {
            source.sendFailure(Component.translatable("scc.cmd.order.offline"));
            return 0;
        }

        if (!(antenna.getLevel() instanceof ServerLevel level)) {
            return 0;
        }

        StackKey key = StackKey.of(item);
        boolean requested = FuelOrders.request(level, antenna.getBlockPos(), view, key, amount,
                FuelOrders.ORDER_ROW, player);
        if (!requested) {
            source.sendFailure(Component.translatable("scc.cmd.order.noplanner"));
            return 0;
        }

        long now = System.currentTimeMillis();
        Deque<Pending> open = OPEN.computeIfAbsent(player.getUUID(), ignored -> new ArrayDeque<>());
        synchronized (open) {
            open.removeIf(pending -> now - pending.asked() > TTL);
            open.addLast(new Pending(key, amount, now));
        }

        Component name = key.display().getHoverName();
        source.sendSuccess(() -> Component.translatable("scc.cmd.order.planning", amount, name)
                .withStyle(ChatFormatting.GRAY), false);
        SccLog.info("order", player.getGameProfile().getName() + " ordered " + amount + "x " + id
                + " by chat command");
        return 1;
    }

    /**
     * Original {@code planned}: consumes the oldest pending order for the player
     * and reports the plan result. The caller is expected to have claimed the
     * matching {@link FuelOrders} request first, as the original payload did.
     */
    public static void planned(ServerPlayer player, SccTerminalBlockEntity terminal,
                               @Nullable String plan) {
        if (player == null || terminal == null) {
            return;
        }

        Pending pending = poll(player);
        Component pendingName = pending == null
                ? Component.literal("?") : pending.item().display().getHoverName();
        int pendingAmount = pending == null ? 0 : pending.amount();
        SccNetworkView view = terminal.network();
        if (plan != null && !plan.isBlank() && !plan.startsWith("#gap:")) {
            List<CraftStep> steps = steps(plan);
            OrderBook.Line line = line(steps);
            SccServerRecipePlanner.Outcome outcome = null;
            if (line != null && terminal.getLevel() instanceof ServerLevel level) {
                outcome = SccServerRecipePlanner.plan(level, terminal.getBlockPos(), line.key(),
                        line.amount(), player.getUUID());
            }
            if (outcome != null && outcome.successful()) {
                SccCraftJobQueue.Job job = outcome.job();
                StackKey target = StackKey.decode(job.targetKey());
                RecentOrders.record(player, target, pendingAmount);
                String eta = eta(view, steps);
                Component name = target == null ? pendingName : target.display().getHoverName();
                SccLog.info("order", "chat order started: " + job.amount() + "x " + name.getString()
                        + " in " + job.stepCount() + " steps, eta " + eta);
                player.sendSystemMessage((eta.isEmpty()
                        ? Component.translatable("scc.cmd.order.started.notime", job.amount(), name)
                        : Component.translatable("scc.cmd.order.started", job.amount(), name, eta))
                        .withStyle(ChatFormatting.GREEN));
            } else {
                MutableComponent missing =
                        missingList(encode(missing(view, steps, EnchantedUse.allows(player.getUUID()))));
                if (missing != null) {
                    fail(player, Component.translatable("scc.cmd.order.missing", pendingAmount,
                            pendingName, missing));
                } else {
                    fail(player, Component.translatable("scc.msg.job.full"));
                }
            }
        } else {
            String gap = plan != null && plan.startsWith("#gap:") ? plan.substring("#gap:".length()) : "";
            MutableComponent missing = missingList(gap);
            SccLog.info("order", "chat order " + pendingAmount + "x " + pendingName.getString() + ": "
                    + (missing == null ? "no way to craft" : "missing " + missing.getString()));
            if (missing == null) {
                fail(player, Component.translatable("scc.cmd.order.norecipe", pendingName));
            } else {
                fail(player, Component.translatable("scc.cmd.order.missing", pendingAmount,
                        pendingName, missing));
            }
        }
    }

    @Nullable
    private static Pending poll(ServerPlayer player) {
        Deque<Pending> open = OPEN.get(player.getUUID());
        if (open == null) {
            return null;
        }

        synchronized (open) {
            return open.pollFirst();
        }
    }

    private static void fail(ServerPlayer player, Component message) {
        player.sendSystemMessage(message.copy().withStyle(ChatFormatting.RED));
    }

    /** Original {@code missingList}: parses {@code key=amount} lines into "Nx name, ...". */
    @Nullable
    private static MutableComponent missingList(String encoded) {
        MutableComponent list = Component.empty();
        int shown = 0;

        for (String line : encoded.split("\n")) {
            int split = line.lastIndexOf('=');
            if (split <= 0) {
                continue;
            }

            StackKey key = StackKey.decode(line.substring(0, split));
            if (key == null) {
                continue;
            }

            long amount;
            try {
                amount = Long.parseLong(line.substring(split + 1).trim());
            } catch (NumberFormatException ignored) {
                continue;
            }

            if (shown++ > 0) {
                list.append(", ");
            }

            list.append(amount + "x ").append(key.display().getHoverName());
        }

        return shown == 0 ? null : list;
    }

    /** Decodes every plan line; an unreadable step invalidates the whole plan, like {@code CraftJob.parse}. */
    private static List<CraftStep> steps(String plan) {
        List<CraftStep> steps = new ArrayList<>();
        for (String encoded : plan.split("\n")) {
            if (encoded.isBlank()) {
                continue;
            }

            CraftStep step = CraftStep.decode(encoded.trim());
            if (step == null) {
                return List.of();
            }

            steps.add(step);
        }

        return steps;
    }

    /**
     * Target and promised amount of an encoded plan, mirroring the port's own
     * {@code PlatformNetwork.planLine}/{@code CraftJob.trailingPromised}: the
     * last run of steps with the same output is the target.
     */
    @Nullable
    private static OrderBook.Line line(List<CraftStep> steps) {
        StackKey target = null;
        long amount = 0L;
        for (CraftStep step : steps) {
            if (target != null && !target.equals(step.output())) {
                amount = 0L;
            }

            target = step.output();
            long promised = Math.max(1L, step.promised());
            amount = amount > Long.MAX_VALUE - promised ? Long.MAX_VALUE : amount + promised;
        }

        if (target == null) {
            return null;
        }

        return new OrderBook.Line(target.encode(), Math.max(1L, Math.min(OrderBook.MAX_AMOUNT, amount)));
    }

    private static String encode(Map<StackKey, Long> missing) {
        StringBuilder text = new StringBuilder();
        missing.forEach((key, amount) -> text.append(key.encode()).append('=').append(amount).append('\n'));
        return text.toString();
    }

    /**
     * Original {@code CraftJob.verify}: simulates the plan against network
     * stock and returns what is missing per item. Steps are fresh, so every
     * step still has all of its crafts left.
     */
    private static Map<StackKey, Long> missing(@Nullable SccNetworkView view, List<CraftStep> steps,
                                               boolean enchantedAllowed) {
        Map<StackKey, Long> missing = new LinkedHashMap<>();
        if (view == null || steps.isEmpty()) {
            return missing;
        }

        Map<StackKey, Long> stock = new HashMap<>();
        for (CraftStep step : steps) {
            long runs = Math.max(0L, step.crafts());
            if (runs <= 0L) {
                continue;
            }

            long seeded = 0L;
            for (CraftStep.Ing input : step.inputs()) {
                long have = stockOf(stock, view, input.item(), enchantedAllowed);
                if (step.seeds(input)) {
                    if (have < input.count()) {
                        missing.merge(input.item(), input.count() - have, Long::sum);
                    } else {
                        seeded += mul(input.count(), runs);
                    }
                } else if (input.consumed()) {
                    long need = mul(input.count(), runs);
                    long used = Math.min(have, need);
                    stock.put(input.item(), have - used);
                    if (used < need) {
                        missing.merge(input.item(), need - used, Long::sum);
                    }
                } else if (have < input.count() && !heldInMachine(view, input.item())) {
                    missing.merge(input.item(), input.count() - have, Long::sum);
                }
            }

            stock.put(step.output(), Math.max(0L, stockOf(stock, view, step.output(), enchantedAllowed)
                    + promisedFor(step, runs) - seeded));
            for (CraftStep.Ing returned : step.returns()) {
                stock.merge(returned.item(), mul(returned.count(), runs), Long::sum);
            }
        }

        return missing;
    }

    /** Original {@code verify}'s stock function: substance items never count as stock. */
    private static long stockOf(Map<StackKey, Long> stock, SccNetworkView view, StackKey key,
                                boolean enchantedAllowed) {
        return stock.computeIfAbsent(key,
                item -> item.item() instanceof SubstanceItem ? 0L : view.countFor(item, enchantedAllowed));
    }

    /** Original {@code CraftJob.heldInMachine}. */
    private static boolean heldInMachine(SccNetworkView view, StackKey key) {
        if (view.level() == null) {
            return false;
        }

        for (ProcessingCalculatorBlockEntity processor : view.processors()) {
            for (ItemStack held : SccMachines.heldTools(view.level(), processor.machinePos())) {
                if (key.matches(held)) {
                    return true;
                }
            }
        }

        return false;
    }

    /** Original {@code CraftJob.promisedFor}. */
    private static long promisedFor(CraftStep step, long runs) {
        if (runs <= 0L) {
            return 0L;
        }

        if (!step.chancy()) {
            return mul(step.outputCount(), runs);
        }

        long total = Math.max(1L, step.crafts());
        return runs >= total
                ? step.want()
                : Math.min(step.want(), (long) Math.ceil((double) step.want() * runs / total));
    }

    /** Original {@code CraftJob.mul}: saturating multiply. */
    private static long mul(long a, long b) {
        if (a > 0L && b > 0L) {
            long result = a * b;
            return result / b == a ? result : 2305843009213693951L;
        }

        return 0L;
    }

    /**
     * Original {@code eta}: the slowest processor and crafter bound the plan,
     * then the accelerator bonus shortens the wall time.
     */
    static String eta(@Nullable SccNetworkView view, List<CraftStep> steps) {
        if (view == null || steps == null || steps.isEmpty()) {
            return "";
        }

        int processingTicks = 40;
        int craftingTicks = 40;
        int capacity = 1;
        for (ProcessingCalculatorBlockEntity processor : view.processors()) {
            processingTicks = Math.min(processingTicks, processor.tierFromBlock().ticksPerOperation);
        }

        for (SccCalculationCrafterBlockEntity crafter : view.crafters()) {
            craftingTicks = Math.min(craftingTicks, Math.max(1, crafter.speed()));
            capacity = Math.max(capacity, crafter.capacity());
        }

        long ticks = 0L;
        for (CraftStep step : steps) {
            if (!step.isAe2()) {
                if (step.isCrafting()) {
                    ticks += Math.max(1L, (step.crafts() + capacity - 1L) / capacity) * craftingTicks;
                } else {
                    ticks += step.crafts() * Math.max(1, processingTicks);
                }
            }
        }

        if (ticks <= 0L) {
            return "";
        }

        double speed = Math.max(1.0,
                JobAcceleratorBlockEntity.speedFactor(view.level(), view.origin()));
        long seconds = Math.max(1L, Math.round(ticks / 20.0 / speed));
        long hours = seconds / 3600L;
        long minutes = seconds % 3600L / 60L;
        long rest = seconds % 60L;
        return hours > 0L
                ? String.format("~%d:%02d:%02d", hours, minutes, rest)
                : String.format("~%d:%02d", minutes, rest);
    }

    private record Pending(StackKey item, int amount, long asked) {
    }
}
