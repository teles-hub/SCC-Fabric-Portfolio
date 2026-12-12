package de.scc.calculator.platform;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.FuelOrders;
import de.scc.calculator.network.MonitorBlocks;
import de.scc.calculator.network.MonitorWalls;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccParts;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.StorageMonitorBlockEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Fabric replacement for the handlers of the original {@code de.scc.calculator.SccEvents}
 * that are not already covered by {@link PlatformEvents}, {@code WirelessPose} or
 * {@code PanelPlacement}.
 *
 * <p>NeoForge to Fabric adaptations:</p>
 * <ul>
 *   <li>{@code LevelEvent.Load} becomes {@link ServerLifecycleEvents#SERVER_STARTED}:
 *       every dimension shares the same registry access, so one call per server is
 *       enough. The client counterpart lives in {@code SccEventsClientWorld}.</li>
 *   <li>{@code BlockEvent.EntityPlaceEvent} becomes {@code UseBlockCallback}: Fabric
 *       has no block placement event, so the same adjacency check runs before the
 *       block item is used and {@link InteractionResult#FAIL} cancels the placement.
 *       Because only real player item use reaches it, the original
 *       {@code SccProtection.probing()} guard is unnecessary (the port has no
 *       probing flag).</li>
 *   <li>{@code PlayerInteractEvent.LeftClickBlock} becomes {@link AttackBlockCallback}.
 *       Fabric has no START/STOP action, but the callback is only fired on the START
 *       edge for survival players; the monitor part is resolved from the clicked face
 *       instead of a ray pick.</li>
 *   <li>{@code ServerStoppedEvent} becomes {@link ServerLifecycleEvents#SERVER_STOPPED}.
 *       The {@code WirelessPose.clearAll()} part belongs to its own track.</li>
 *   <li>Not ported because the backing feature does not exist in the port:
 *       {@code JustDireRecipes.forgetFluids}, the goo drop table
 *       ({@code GooDrops}/{@code GooDropsPayload}) and
 *       {@code ServerConfigPayload.sendTo} (no server-config payload or client mirror).
 *       {@code LevelEvent.Unload} was empty in the original and has no equivalent.</li>
 * </ul>
 */
public final class SccEventsCommon {

    private SccEventsCommon() {
    }

    /** Registers the missing common handlers; call once from PlatformEvents. */
    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                StackKey.setRegistries(server.registryAccess(), true);
            } catch (Throwable failure) {
                SccLog.warn("key", "world registries not reachable: " + failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            StackKey.forgetRegistries();
            SccNetworkCache.clear();
            FuelOrders.forgetAll();
        });
        AttackBlockCallback.EVENT.register(SccEventsCommon::onAttackBlock);
        UseBlockCallback.EVENT.register(SccEventsCommon::onUseBlock);
    }

    /**
     * Original {@code SccEvents.onLeftClickMonitor}: a left click on a storage
     * monitor that watches an item/fluid hands the stock out instead of breaking
     * the block. Security is checked server-side with the TAKE right; a denied
     * player still gets the click cancelled and the notice from
     * {@link SccSecurity#check}.
     */
    private static InteractionResult onAttackBlock(Player player, Level world, InteractionHand hand,
                                                   BlockPos pos, Direction direction) {
        if (player.isSpectator() || player.isShiftKeyDown() || player.getAbilities().instabuild) {
            return InteractionResult.PASS;
        }
        BlockEntity part = SccParts.at(world, pos, direction.get3DDataValue());
        if (!(part instanceof StorageMonitorBlockEntity monitor)) {
            return InteractionResult.PASS;
        }
        StorageMonitorBlockEntity master = (StorageMonitorBlockEntity) MonitorWalls.master(monitor);
        if (master.watchedKey() == null && !master.fluidMode()) {
            return InteractionResult.PASS;
        }
        if (!world.isClientSide) {
            if (SccSecurity.check(player, MonitorBlocks.network(master), SccSecurity.Right.TAKE)) {
                master.handOut(player, Integer.MAX_VALUE);
            }
            return InteractionResult.FAIL;
        }
        // CONSUME keeps the server informed (the handout runs there) without a hand swing.
        return InteractionResult.CONSUME;
    }

    /**
     * Original {@code SccEvents.onSecurityPlace}: a placed SCC block may not join a
     * network whose controller denies BUILD to the player. Runs before the item is
     * used; only the server decides, the client keeps vanilla prediction.
     */
    private static InteractionResult onUseBlock(Player player, Level world, InteractionHand hand,
                                               BlockHitResult hit) {
        if (world.isClientSide || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof BlockItem item)) {
            return InteractionResult.PASS;
        }
        if (!"scc".equals(BuiltInRegistries.BLOCK.getKey(item.getBlock()).getNamespace())) {
            return InteractionResult.PASS;
        }
        BlockPlaceContext placement = item.updatePlacementContext(
                new BlockPlaceContext(player, hand, stack, hit));
        if (placement == null || !placement.canPlace()) {
            return InteractionResult.PASS;
        }
        BlockPos placed = placement.getClickedPos();
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = placed.relative(direction);
            if (!world.isLoaded(neighbor)) {
                continue;
            }
            if (!(world.getBlockEntity(neighbor) instanceof SccNetworkBlockEntity)) {
                continue;
            }
            if (!SccSecurity.mayJoin(player, SccNetworkCache.view(world, neighbor), placed)) {
                SccNotices.say(player, Component.translatable("scc.msg.security.denied",
                        Component.translatable("scc.right.build")));
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }
}
