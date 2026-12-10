package de.scc.calculator.network;

import de.scc.calculator.SccLang;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.NetworkToolPayload;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Network inspection and distributor-linking tool, ported from SCC 1.6.5.
 *
 * <p>Right-clicking a network block builds a text report on the server and
 * sends it to the client's {@code NetworkToolScreen}. Shift-right-clicking
 * binds or unbinds a Stellar Distributor through {@link DistributorLinks}.</p>
 *
 * <p>Fabric adaptations: {@code Constellation.toolPos} and the Constellation
 * screen are not part of the port, so a click has no remembered map position;
 * the report reads the port's {@link SccNetworkView} (controller lookup by
 * {@link ControllerRegistry}, slot usage summed from storages, sites from the
 * view's node lists, jobs from each terminal's craft queue and a generic
 * offline reason because the port has no offline-reason flag).</p>
 */
public class NetworkToolItem extends Item {
    private static final int MAX_KINDS = 24;
    private static final int MAX_JOBS = 8;

    public NetworkToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        InteractionResult linked = DistributorLinks.use(context);
        if (linked != null) {
            return linked;
        }

        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockEntity(pos) instanceof NetworkNode)) {
            return InteractionResult.PASS;
        }

        if (level.isClientSide) {
            // Original remembered the position for the Constellation screen; unported.
            return InteractionResult.SUCCESS;
        }

        if (context.getPlayer() instanceof ServerPlayer serverPlayer) {
            String text;
            try {
                text = report(level, pos);
            } catch (Throwable error) {
                SccLog.warn("tool", "network report failed: " + error);
                text = "b|" + tr("scc.gui.tool.failed");
            }

            SccBig.toPlayer(serverPlayer, new NetworkToolPayload(text));
            return InteractionResult.CONSUME;
        }

        return InteractionResult.PASS;
    }

    private static String report(Level level, BlockPos pos) {
        SccNetworkView view = SccNetworkCache.view(level, pos);
        StringBuilder out = new StringBuilder(512);
        line(out, 't', tr("scc.gui.tool.title"));
        line(out, 'm', pos.getX() + " / " + pos.getY() + " / " + pos.getZ());
        boolean online = view.online();
        line(out, (char) (online ? 'g' : 'b'), online
                ? tr("scc.gui.tool.online")
                : tr("scc.gui.tool.offline", tr("scc.jade.reason.unknown")));
        line(out, 'n', tr("scc.gui.tool.nodes", view.nodeCount()));
        if (view.truncated()) {
            line(out, 'w', tr("scc.gui.tool.truncated"));
        }

        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        if (controllers.isEmpty()) {
            line(out, 'm', tr("scc.gui.tool.nocontroller"));
        } else {
            CalculatorControllerBlockEntity controller = controllers.get(0);
            line(out, 'n', tr("scc.gui.tool.energy", num(controller.stored()), num(controller.capacity()),
                    String.format(Locale.ROOT, "%.2f", controller.ratePerTick() / 100.0)));
            BlockPos controllerPos = controller.getBlockPos();
            line(out, 'm', tr("scc.gui.tool.controller_at",
                    controllerPos.getX() + " / " + controllerPos.getY() + " / " + controllerPos.getZ()));
            if (controllers.size() > 1) {
                line(out, 'w', tr("scc.gui.tool.controllers", controllers.size()));
            }
        }

        long[] usage = slotUsage(view);
        line(out, 'a', tr("scc.gui.tool.storage.head"));
        line(out, 'n', tr("scc.gui.tool.storages", view.storages().size()));
        if (usage.length >= 2 && usage[1] > 0L) {
            long percent = usage[0] * 100L / Math.max(1L, usage[1]);
            line(out, (char) (percent >= 90L ? 'b' : 'n'),
                    tr("scc.gui.tool.slots", num(usage[0]), num(usage[1]), percent));
        }

        LinkedHashMap<String, Integer> kinds = new LinkedHashMap<>();
        for (BlockPos site : sites(view)) {
            BlockEntity entity = level.getBlockEntity(site);
            if (entity != null) {
                String name = entity.getBlockState().getBlock().getName().getString();
                kinds.merge(name, 1, Integer::sum);
            }
        }

        if (!kinds.isEmpty()) {
            line(out, 'a', tr("scc.gui.tool.blocks.head"));
            ArrayList<Entry<String, Integer>> sorted = new ArrayList<>(kinds.entrySet());
            sorted.sort((left, right) -> right.getValue() - left.getValue());
            int shown = 0;
            for (Entry<String, Integer> entry : sorted) {
                if (shown++ >= MAX_KINDS) {
                    line(out, 'm', tr("scc.gui.tool.more", sorted.size() - MAX_KINDS));
                    break;
                }

                line(out, 'n', entry.getValue() + "x  " + entry.getKey());
            }
        }

        int jobs = 0;
        StringBuilder jobLines = new StringBuilder();
        for (BlockPos terminalPos : view.terminals()) {
            if (!(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity terminal)) {
                continue;
            }

            for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                if (job.terminal()) {
                    continue;
                }
                if (jobs++ >= MAX_JOBS) {
                    break;
                }

                StackKey key = StackKey.decode(job.targetKey());
                jobLines.append('n').append('|')
                        .append(key == null ? job.targetKey() : RecipeUtil.nameOf(key))
                        .append("  x").append(job.amount()).append('\n');
            }
        }

        line(out, 'a', tr("scc.gui.tool.jobs.head"));
        if (jobs == 0) {
            line(out, 'm', tr("scc.gui.tool.nojobs"));
        } else {
            out.append(jobLines);
        }

        return out.toString();
    }

    /** Sums the used/total slot counters of every storage in the component. */
    private static long[] slotUsage(SccNetworkView view) {
        long[] usage = new long[2];
        for (SccStorageBlockEntity storage : view.storages()) {
            long[] slots = storage.slotUsage();
            if (slots.length >= 2) {
                usage[0] += slots[0];
                usage[1] += slots[1];
            }
        }

        return usage;
    }

    /** Every position the network component owns, for the block-kind tally. */
    private static List<BlockPos> sites(SccNetworkView view) {
        List<BlockPos> sites = new ArrayList<>();
        sites.addAll(view.nodes());
        sites.addAll(view.cables());
        for (SccStorageBlockEntity storage : view.storages()) {
            sites.add(storage.getBlockPos());
        }
        for (SccStorageConnectorBlockEntity connector : view.connectors()) {
            sites.add(connector.getBlockPos());
        }
        sites.addAll(view.terminals());
        sites.addAll(view.devices());
        for (SccNetworkView.MachineEndpoint machine : view.machines()) {
            sites.add(machine.position());
        }

        return sites;
    }

    private static void line(StringBuilder out, char tone, String text) {
        out.append(tone).append('|').append(text.replace('\n', ' ')).append('\n');
    }

    private static String tr(String key, Object... args) {
        return SccLang.tr(key, args);
    }

    private static String num(long value) {
        if (value < 10000L) {
            return String.valueOf(value);
        }

        return value < 10000000L ? value / 1000L + "k" : value / 1000000L + "M";
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        return DistributorLinks.unbind(player, stack)
                ? InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
                : super.use(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        Component link = DistributorLinks.tooltip(stack);
        if (link != null) {
            tooltip.add(link);
        }
    }
}
