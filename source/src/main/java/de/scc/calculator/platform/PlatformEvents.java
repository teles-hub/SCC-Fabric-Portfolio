package de.scc.calculator.platform;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import de.scc.calculator.SccConfig;
import de.scc.calculator.network.GravityLift;
import de.scc.calculator.network.MagnetPickup;
import de.scc.calculator.network.ModuleSlots;
import de.scc.calculator.network.OrbitalOres;
import de.scc.calculator.network.RestockTicker;
import de.scc.calculator.network.SccCommands;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccCraftingTerminalNetwork;
import de.scc.calculator.network.SccCableBusBlock;
import de.scc.calculator.network.SccHostedNetworkPart;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.registry.SccNetworkBlocks;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.world.InteractionResult;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

/**
 * Eventos COMUNS (servidor). Os eventos de cliente ficam em client/PlatformClientEvents.
 * Os hooks registrados ligam-se a implementacoes reais do mod; os hooks sem
 * contrato de jogo sao mantidos apenas para documentar a ausencia deliberada.
 */
public final class PlatformEvents {

    private PlatformEvents() {
    }

    public static void registerCommonEvents() {
        de.scc.calculator.data.BalanceLoader.init();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> SccCommands.onServerStarting());
        ServerLifecycleEvents.SERVER_STARTED.register(PlatformCatalystTags::reload);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resourceManager, success) -> {
            if (success) {
                PlatformCatalystTags.reload(server);
                de.scc.calculator.data.BalanceLoader.syncAll(server);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            StarQuarryBlockEntity.pauseAll(server);
            GravityLift.clearAll();
            ModuleSlots.forgetAll();
            OrbitalOres.clear();
            de.scc.calculator.network.LegacyNotice.clear();
            SccConfig.save();
            PlatformNetwork.clearSessionState();
            SccCraftingTerminalNetwork.clearAll();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            PlatformNetwork.clearPlayerSession(handler.player.getUUID());
            SccCraftingTerminalNetwork.clearPlayer(handler.player.getUUID());
            GravityLift.clear(handler.player.getUUID());
            MagnetPickup.forget(handler.player);
        });
        // Vanilla 1.21.1 has no NeoForge-style BlockEntity.onLoad callback.
        // Invalidate network topology at chunk lifecycle boundaries instead.
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> SccNetworkCache.invalidate(world));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> SccNetworkCache.invalidate(world));
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            // Original SccEvents: placing a wall panel goes through PanelPlacement.
            if (de.scc.calculator.network.PanelPlacement.onUse(
                    world, hit.getBlockPos(), player, player.getItemInHand(hand), hit)) {
                return InteractionResult.sidedSuccess(world.isClientSide);
            }
            // Original SccEvents RightClickBlock: a network block needs BUILD rights.
            if (!world.isClientSide
                    && world.getBlockEntity(hit.getBlockPos()) instanceof de.scc.calculator.network.SccNetworkBlockEntity) {
                var view = de.scc.calculator.network.SccNetworkCache.view(world, hit.getBlockPos());
                if (!de.scc.calculator.network.SccSecurity.check(
                        player, view, de.scc.calculator.network.SccSecurity.Right.BUILD)) {
                    return InteractionResult.FAIL;
                }
            }
            if (!player.getItemInHand(hand).is(SccNetworkBlocks.CABLE.get().asItem())) {
                return InteractionResult.PASS;
            }
            if (!(world.getBlockEntity(hit.getBlockPos()) instanceof SccHostedNetworkPart)) {
                return InteractionResult.PASS;
            }
            if (world.isClientSide) return InteractionResult.SUCCESS;
            if (!SccCableBusBlock.convertPartToBus(world, hit.getBlockPos(), hit.getDirection())) {
                return InteractionResult.FAIL;
            }
            if (!player.getAbilities().instabuild) player.getItemInHand(hand).shrink(1);
            return InteractionResult.CONSUME;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            // Fabric has no per-player tick event; the original PlayerTickEvent.Post
            // becomes one restock pass per online player per server tick.
            for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
                RestockTicker.tick(player);
            }
            de.scc.calculator.network.LegacyNotice.tick(server);
        });
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            // No global world tick hook: BlockEntity tickers own their own work.
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            // A new connection starts a fresh throttle window; discard stale per-player state.
            PlatformNetwork.clearPlayerSession(handler.player.getUUID());
            SccCraftingTerminalNetwork.clearPlayer(handler.player.getUUID());
            de.scc.calculator.data.BalanceLoader.sync(handler.player);
        });
        ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
            // Respawn and dimension changes keep the UUID; clear stale rate-limit entries.
            PlatformNetwork.clearPlayerSession(newPlayer.getUUID());
            SccCraftingTerminalNetwork.clearPlayer(newPlayer.getUUID());
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            // false cancela a quebra (equivale a BlockEvent.BreakEvent.setCanceled(true))
            if (blockEntity instanceof de.scc.calculator.network.SccNetworkBlockEntity network) {
                return de.scc.calculator.network.SccSecurity.checkBreak(player, network);
            }
            return true;
        });
        de.scc.calculator.platform.SccEventsCommon.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            SccCommands.register(dispatcher);
            de.scc.calculator.data.BalanceLoader.registerCommand(dispatcher);
        });
    }
}
