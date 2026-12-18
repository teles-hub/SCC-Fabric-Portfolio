package de.scc.calculator.platform;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccTerminalMenus;
import de.scc.calculator.network.SccTerminalSnapshots;
import de.scc.calculator.network.TerminalSnapshotDeltas;
import de.scc.calculator.network.TerminalSnapshotStreams;
import de.scc.calculator.network.OrderBook;
import de.scc.calculator.network.OrderTimeouts;
import de.scc.calculator.network.ScannerContents;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.EnchantedUse;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.BuiltInRegistries;
import de.scc.calculator.network.payload.StorageOverviewPayload;
import de.scc.calculator.network.payload.NetworkDepositRequestPayload;
import de.scc.calculator.network.payload.NetworkActionResultPayload;
import de.scc.calculator.network.payload.NetworkWithdrawRequestPayload;
import de.scc.calculator.network.payload.NetworkFluidContainerRequestPayload;
import de.scc.calculator.network.payload.NetworkEnergyContainerRequestPayload;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorageUtil;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import team.reborn.energy.api.EnergyStorage;
import team.reborn.energy.api.EnergyStorageUtil;
import de.scc.calculator.network.payload.StorageOverviewRequestPayload;
import de.scc.calculator.network.payload.OrderBookPayload;
import de.scc.calculator.network.payload.OrderBookSyncPayload;
import de.scc.calculator.network.payload.CraftJobRequestPayload;
import de.scc.calculator.network.payload.CraftPlanPayload;
import de.scc.calculator.network.payload.CraftJobSyncPayload;
import de.scc.calculator.network.payload.CraftChoicesPayload;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotRequestPayload;
import de.scc.calculator.network.payload.ScannerRefreshPayload;
import de.scc.calculator.network.payload.ScannerViewPayload;
import de.scc.calculator.network.payload.QuarryEstimatePayload;
import de.scc.calculator.network.payload.ConnectorFilterPayload;
import de.scc.calculator.network.payload.UpgradeFxPayload;
import de.scc.calculator.network.payload.JobDetailPayload;
import de.scc.calculator.network.payload.JobToastPayload;
import de.scc.calculator.network.payload.NoticePayload;
import de.scc.calculator.network.payload.ModuleSlotClickPayload;
import de.scc.calculator.network.payload.ModuleSlotOrderPayload;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccServerRecipePlanner;
import de.scc.calculator.network.BreakingCalculatorBlockEntity;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.StockHistory;
import de.scc.calculator.network.StockWatch;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.RecentOrders;
import de.scc.calculator.network.payload.StockHistoryPayload;
import de.scc.calculator.network.payload.RecentOrdersPayload;
import de.scc.calculator.network.payload.LocateResultPayload;
import de.scc.calculator.network.payload.LocatePayload;
import de.scc.calculator.network.payload.LocateSearchPayload;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.SccLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import de.scc.calculator.network.payload.BreakingFilterPayload;
import de.scc.calculator.network.payload.DesignBrushPayload;
import de.scc.calculator.network.payload.QuarrySurveyPayload;
import de.scc.calculator.network.payload.WrenchModePayload;
import de.scc.calculator.network.payload.RestockPayload;
import de.scc.calculator.network.payload.WirelessOpenPayload;
import de.scc.calculator.network.payload.WirelessToolPayload;
import de.scc.calculator.network.payload.DoctorPayload;
import de.scc.calculator.network.payload.GuideOpenPayload;
import de.scc.calculator.network.payload.WirelessPosePayload;
import de.scc.calculator.network.payload.NetworkToolPayload;
import de.scc.calculator.network.payload.ReportRequestPayload;
import de.scc.calculator.network.payload.ControllerConfigPayload;
import de.scc.calculator.network.payload.ControllerRemotePayload;
import de.scc.calculator.network.payload.RecipeRulePayload;
import de.scc.calculator.network.NetCheck;
import de.scc.calculator.network.payload.NetCheckPayload;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.payload.MachineStatusPayload;
import de.scc.calculator.network.payload.LogicEditPayload;
import de.scc.calculator.network.payload.LogicPayload;
import de.scc.calculator.network.payload.MachinePickPayload;
import de.scc.calculator.network.payload.CustomRecipePayload;
import net.minecraft.network.protocol.PacketFlow;

import java.util.function.BiConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Lado COMUM da rede (servidor + registro de tipos). Substitui RegisterPayloadHandlersEvent e PacketDistributor.
 * CORRECAO: o lado cliente (ClientPlayNetworking) foi movido para client/PlatformNetworkClient. Importar classes
 * de cliente numa classe comum pode derrubar o servidor dedicado.
 * Os ~89 payloads devem ser registrados por script (registerC2S/registerS2C) em registerPayloads().
 */
public final class PlatformNetwork {

    private PlatformNetwork() {
    }

    private static boolean payloadsRegistered;
    private static boolean serverReceiversRegistered;
    private static final ConcurrentMap<UUID, Long> LAST_STORAGE_OVERVIEW_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_NETWORK_DEPOSIT_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_NETWORK_WITHDRAW_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_NETWORK_FLUID_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_NETWORK_ENERGY_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_ORDER_BOOK_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_ORDER_PLAN_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_CRAFT_JOB_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_CRAFT_PLAN_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_TERMINAL_SNAPSHOT_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_SCANNER_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_CONNECTOR_FILTER = new ConcurrentHashMap<>();    private static final ConcurrentMap<UUID, Long> LAST_TERMINAL_LAYOUT_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_CONTROLLER_UPGRADE_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_BREAKING_FILTER_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_DESIGN_BRUSH_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_REPORT_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentMap<UUID, Long> LAST_CONTROLLER_CONFIG_REQUEST = new ConcurrentHashMap<>();

    public static synchronized void registerPayloads() {
        if (payloadsRegistered) return;
        registerC2S(StorageOverviewRequestPayload.TYPE, StorageOverviewRequestPayload.STREAM_CODEC);
        registerS2C(StorageOverviewPayload.TYPE, StorageOverviewPayload.STREAM_CODEC);
        registerC2S(TerminalSnapshotRequestPayload.TYPE, TerminalSnapshotRequestPayload.STREAM_CODEC);
        registerS2C(TerminalSnapshotPayload.TYPE, TerminalSnapshotPayload.STREAM_CODEC);
        registerC2S(ScannerRefreshPayload.TYPE, ScannerRefreshPayload.STREAM_CODEC);
        registerS2C(ScannerViewPayload.TYPE, ScannerViewPayload.STREAM_CODEC);
        registerS2C(QuarryEstimatePayload.TYPE, QuarryEstimatePayload.STREAM_CODEC);
        registerC2S(ConnectorFilterPayload.TYPE, ConnectorFilterPayload.STREAM_CODEC);
        registerC2S(EnchantedUse.Payload.TYPE, EnchantedUse.Payload.STREAM_CODEC);
        registerC2S(TerminalLayoutPayload.TYPE, TerminalLayoutPayload.STREAM_CODEC);
        registerC2S(NetworkDepositRequestPayload.TYPE, NetworkDepositRequestPayload.STREAM_CODEC);
        registerC2S(NetworkWithdrawRequestPayload.TYPE, NetworkWithdrawRequestPayload.STREAM_CODEC);
        registerC2S(NetworkFluidContainerRequestPayload.TYPE, NetworkFluidContainerRequestPayload.STREAM_CODEC);
        registerC2S(NetworkEnergyContainerRequestPayload.TYPE, NetworkEnergyContainerRequestPayload.STREAM_CODEC);
        registerC2S(BreakingFilterPayload.TYPE, BreakingFilterPayload.STREAM_CODEC);
        registerC2S(DesignBrushPayload.TYPE, DesignBrushPayload.STREAM_CODEC);
        registerC2S(WrenchModePayload.TYPE, WrenchModePayload.STREAM_CODEC);
        registerC2S(OrderTimeouts.Payload.TYPE, OrderTimeouts.Payload.CODEC);
        // Quarry survey field save is serverbound (original SccPackets playToServer).
        registerC2S(QuarrySurveyPayload.TYPE, QuarrySurveyPayload.STREAM_CODEC);
        registerS2C(NetworkToolPayload.TYPE, NetworkToolPayload.STREAM_CODEC);
        SccBig.allow(NetworkToolPayload.TYPE, NetworkToolPayload.STREAM_CODEC, PacketFlow.CLIENTBOUND);
        // GuideOpenPayload is clientbound (original playToClient).
        registerS2C(GuideOpenPayload.TYPE, GuideOpenPayload.STREAM_CODEC);
        registerS2C(DoctorPayload.TYPE, DoctorPayload.STREAM_CODEC);
        registerS2C(WirelessPosePayload.TYPE, WirelessPosePayload.STREAM_CODEC);
        de.scc.calculator.data.BalanceLoader.registerPayloads();
        registerC2S(ReportRequestPayload.TYPE, ReportRequestPayload.STREAM_CODEC);
        registerS2C(NetworkActionResultPayload.TYPE, NetworkActionResultPayload.STREAM_CODEC);
        registerC2S(OrderBookPayload.TYPE, OrderBookPayload.STREAM_CODEC);
        registerS2C(OrderBookSyncPayload.TYPE, OrderBookSyncPayload.STREAM_CODEC);
        registerC2S(CraftJobRequestPayload.TYPE, CraftJobRequestPayload.STREAM_CODEC);
        registerC2S(CraftPlanPayload.TYPE, CraftPlanPayload.STREAM_CODEC);
        registerS2C(CraftJobSyncPayload.TYPE, CraftJobSyncPayload.STREAM_CODEC);
        registerS2C(CraftChoicesPayload.TYPE, CraftChoicesPayload.STREAM_CODEC);
        registerS2C(UpgradeFxPayload.TYPE, UpgradeFxPayload.STREAM_CODEC);
        // JobToastPayload and NoticePayload are clientbound (original SccPackets playToClient).
        registerS2C(JobToastPayload.TYPE, JobToastPayload.STREAM_CODEC);
        // JobDetailPayload is bidirectional (original playBidirectional) and the
        // answer can be large, so it travels in parts on the clientbound flow.
        registerC2S(JobDetailPayload.TYPE, JobDetailPayload.STREAM_CODEC);
        registerS2C(JobDetailPayload.TYPE, JobDetailPayload.STREAM_CODEC);
        SccBig.allow(JobDetailPayload.TYPE, JobDetailPayload.STREAM_CODEC, PacketFlow.CLIENTBOUND);
        registerS2C(NoticePayload.TYPE, NoticePayload.STREAM_CODEC);
        registerC2S(ModuleSlotClickPayload.TYPE, ModuleSlotClickPayload.STREAM_CODEC);
        registerC2S(ModuleSlotOrderPayload.TYPE, ModuleSlotOrderPayload.STREAM_CODEC);
        registerC2S(ControllerUpgradePayload.TYPE, ControllerUpgradePayload.STREAM_CODEC);
        registerS2C(UpgradePreviewPayload.TYPE, UpgradePreviewPayload.STREAM_CODEC);
        registerC2S(ControllerConfigPayload.TYPE, ControllerConfigPayload.STREAM_CODEC);
        registerS2C(ControllerRemotePayload.TYPE, ControllerRemotePayload.STREAM_CODEC);
        // StockHistoryPayload is bidirectional (original playBidirectional).
        registerC2S(StockHistoryPayload.TYPE, StockHistoryPayload.STREAM_CODEC);
        registerS2C(StockHistoryPayload.TYPE, StockHistoryPayload.STREAM_CODEC);
        // LocateResultPayload is clientbound (original playToClient).
        registerS2C(LocateResultPayload.TYPE, LocateResultPayload.STREAM_CODEC);
        // Locate requests are serverbound; the reply travels on the clientbound flow above.
        registerC2S(LocatePayload.TYPE, LocatePayload.STREAM_CODEC);
        registerC2S(LocateSearchPayload.TYPE, LocateSearchPayload.STREAM_CODEC);
        // NetCheckPayload is bidirectional (original playBidirectional).
        registerC2S(NetCheckPayload.TYPE, NetCheckPayload.STREAM_CODEC);
        registerS2C(NetCheckPayload.TYPE, NetCheckPayload.STREAM_CODEC);
        // RecentOrdersPayload is bidirectional (original playBidirectional).
        registerC2S(RecentOrdersPayload.TYPE, RecentOrdersPayload.STREAM_CODEC);
        registerS2C(RecentOrdersPayload.TYPE, RecentOrdersPayload.STREAM_CODEC);
        // MachineStatusPayload is bidirectional (original playBidirectional) and
        // travels in parts on the clientbound flow (original SccBig.allow).
        registerC2S(MachineStatusPayload.TYPE, MachineStatusPayload.STREAM_CODEC);
        registerS2C(MachineStatusPayload.TYPE, MachineStatusPayload.STREAM_CODEC);
        registerC2S(MachinePickPayload.TYPE, MachinePickPayload.STREAM_CODEC);
        // SccBig.Part is the split envelope for the payloads above (original playBidirectional).
        registerC2S(SccBig.Part.TYPE, SccBig.Part.CODEC);
        registerS2C(SccBig.Part.TYPE, SccBig.Part.CODEC);
        SccBig.allow(MachineStatusPayload.TYPE, MachineStatusPayload.STREAM_CODEC, PacketFlow.CLIENTBOUND);
        registerC2S(RestockPayload.TYPE, RestockPayload.STREAM_CODEC);
        registerC2S(WirelessOpenPayload.TYPE, WirelessOpenPayload.STREAM_CODEC);
        registerC2S(WirelessToolPayload.TYPE, WirelessToolPayload.STREAM_CODEC);
        registerC2S(de.scc.calculator.network.WirelessAccess.PickPayload.TYPE,
                de.scc.calculator.network.WirelessAccess.PickPayload.STREAM_CODEC);
        // Stock tooltips: the client asks for hovered keys, the server answers (bidirectional in the original).
        registerC2S(de.scc.calculator.network.WirelessAccess.StockQueryPayload.TYPE,
                de.scc.calculator.network.WirelessAccess.StockQueryPayload.STREAM_CODEC);
        registerS2C(de.scc.calculator.network.WirelessAccess.StockQueryPayload.TYPE,
                de.scc.calculator.network.WirelessAccess.StockQueryPayload.STREAM_CODEC);
        // Logic editor: server snapshots and live values are large, so the
        // clientbound payload travels through SccBig; edits go back the same way.
        registerS2C(LogicPayload.TYPE, LogicPayload.STREAM_CODEC);
        SccBig.allow(LogicPayload.TYPE, LogicPayload.STREAM_CODEC, PacketFlow.CLIENTBOUND);
        registerC2S(LogicEditPayload.TYPE, LogicEditPayload.STREAM_CODEC);
        SccBig.allow(LogicEditPayload.TYPE, LogicEditPayload.STREAM_CODEC, PacketFlow.SERVERBOUND);
        // Recipe rules are serverbound; an import of a player's own choices can be large.
        registerC2S(RecipeRulePayload.TYPE, RecipeRulePayload.STREAM_CODEC);
        SccBig.allow(RecipeRulePayload.TYPE, RecipeRulePayload.STREAM_CODEC, PacketFlow.SERVERBOUND);
        // Custom recipe book save, serverbound like the original SccPackets playToServer.
        registerC2S(CustomRecipePayload.TYPE, CustomRecipePayload.STREAM_CODEC);
        payloadsRegistered = true;
    }

    public static synchronized void registerServerReceivers() {
        if (serverReceiversRegistered) return;
        handleC2S(StorageOverviewRequestPayload.TYPE, PlatformNetwork::handleStorageOverviewRequest);
        handleC2S(TerminalSnapshotRequestPayload.TYPE, PlatformNetwork::handleTerminalSnapshotRequest);
        handleC2S(ScannerRefreshPayload.TYPE, PlatformNetwork::handleScannerRefresh);
        handleC2S(ConnectorFilterPayload.TYPE, PlatformNetwork::handleConnectorFilter);
        handleC2S(EnchantedUse.Payload.TYPE, EnchantedUse::handle);
        handleC2S(TerminalLayoutPayload.TYPE, PlatformNetwork::handleTerminalLayoutRequest);
        handleC2S(NetworkDepositRequestPayload.TYPE, PlatformNetwork::handleNetworkDepositRequest);
        handleC2S(NetworkWithdrawRequestPayload.TYPE, PlatformNetwork::handleNetworkWithdrawRequest);
        handleC2S(NetworkFluidContainerRequestPayload.TYPE, PlatformNetwork::handleNetworkFluidContainerRequest);
        handleC2S(NetworkEnergyContainerRequestPayload.TYPE, PlatformNetwork::handleNetworkEnergyContainerRequest);
        handleC2S(BreakingFilterPayload.TYPE, PlatformNetwork::handleBreakingFilter);
        handleC2S(DesignBrushPayload.TYPE, PlatformNetwork::handleDesignBrush);
        handleC2S(WrenchModePayload.TYPE, WrenchModePayload::handle);
        handleC2S(OrderTimeouts.Payload.TYPE, OrderTimeouts.Payload::handle);
        handleC2S(QuarrySurveyPayload.TYPE, QuarrySurveyPayload::handle);
        handleC2S(ReportRequestPayload.TYPE, PlatformNetwork::handleReportRequest);
        handleC2S(OrderBookPayload.TYPE, PlatformNetwork::handleOrderBookRequest);
        handleC2S(CraftJobRequestPayload.TYPE, PlatformNetwork::handleCraftJobRequest);
        handleC2S(CraftPlanPayload.TYPE, PlatformNetwork::handleCraftPlan);
        handleC2S(ModuleSlotClickPayload.TYPE, PlatformNetwork::handleModuleSlotClick);
        handleC2S(ModuleSlotOrderPayload.TYPE, PlatformNetwork::handleModuleSlotOrder);
        handleC2S(ControllerUpgradePayload.TYPE, PlatformNetwork::handleControllerUpgrade);
        handleC2S(ControllerConfigPayload.TYPE, PlatformNetwork::handleControllerConfig);
        handleC2S(StockHistoryPayload.TYPE, PlatformNetwork::handleStockHistoryRequest);
        handleC2S(NetCheckPayload.TYPE, PlatformNetwork::handleNetCheckRequest);
        handleC2S(RecentOrdersPayload.TYPE, PlatformNetwork::handleRecentOrders);
        handleC2S(MachineStatusPayload.TYPE, MachineStatusPayload::handle);
        handleC2S(JobDetailPayload.TYPE, JobDetailPayload::handle);
        handleC2S(MachinePickPayload.TYPE, MachinePickPayload::handle);
        handleC2S(SccBig.Part.TYPE, PlatformNetwork::handleBigPart);
        handleC2S(RestockPayload.TYPE, RestockPayload::handle);
        handleC2S(WirelessOpenPayload.TYPE, WirelessOpenPayload::handle);
        handleC2S(WirelessToolPayload.TYPE, WirelessToolPayload::handle);
        handleC2S(de.scc.calculator.network.WirelessAccess.PickPayload.TYPE,
                de.scc.calculator.network.WirelessAccess::handlePick);
        handleC2S(de.scc.calculator.network.WirelessAccess.StockQueryPayload.TYPE,
                de.scc.calculator.network.WirelessAccess::handleStockQuery);
        handleC2S(LocatePayload.TYPE, LocatePayload::handle);
        handleC2S(LocateSearchPayload.TYPE, LocateSearchPayload::handle);
        handleC2S(LogicEditPayload.TYPE, LogicEditPayload::handle);
        handleC2S(RecipeRulePayload.TYPE, RecipeRulePayload::handle);
        handleC2S(CustomRecipePayload.TYPE, CustomRecipePayload::handle);
        serverReceiversRegistered = true;
    }

    private static void handleControllerUpgrade(ControllerUpgradePayload payload, ServerPlayer player) {
        BlockPos pos = payload.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_CONTROLLER_UPGRADE_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 250_000_000L) return;
        if (!(player.containerMenu instanceof de.scc.calculator.network.SccTerminalView view)
                || !pos.equals(view.pos())) return;
        // A wireless terminal lives in the antenna's dimension, not the player's.
        ServerLevel hostLevel = networkLevel(player, pos);
        if (hostLevel == null || !hostLevel.hasChunkAt(pos)) return;
        SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(hostLevel, pos);
        if (terminal == null) return;
        // Original ControllerUpgradePayload: BUILD rights on the controller network.
        if (!SccSecurity.check(player, SccNetworkCache.view(hostLevel, pos), SccSecurity.Right.BUILD)) return;
        String request = payload.tier();
        if (request.startsWith("?")) {
            de.scc.calculator.network.SccTier target =
                    de.scc.calculator.network.SccTier.byId(request.substring(1));
            if (target != null) sendToPlayer(player, terminal.preview(target));
            return;
        }
        if (request.startsWith("!")) {
            String[] parts = request.substring(1).split(";", -1);
            de.scc.calculator.network.SccTier target =
                    de.scc.calculator.network.SccTier.byId(parts[0]);
            if (target == null) return;
            long[] budget = parts.length > 1 && !parts[1].isEmpty()
                    ? ControllerUpgradePayload.parseBudget(parts[1]) : null;
            String priority = parts.length > 2 ? parts[2] : null;
            int blocks = terminal.startUpgrade(target, budget, priority, player);
            if (blocks <= 0) {
                SccNotices.say(player, Component.translatable("scc.msg.upgrade.net.nothing"));
            } else {
                SccNotices.say(player, Component.translatable("scc.msg.upgrade.net.started",
                        Component.translatable("scc.tier." + target.id()), blocks,
                        terminal.upgradeTotal()));
            }
            sendToPlayer(player, terminal.preview(target));
            return;
        }
        terminal.stopUpgrade(player);
        sendToPlayer(player, terminal.preview(null));
    }

    private static void handleModuleSlotClick(ModuleSlotClickPayload payload, ServerPlayer player) {
        de.scc.calculator.network.ModuleSlots.click(player, payload.containerId(), payload.slot(),
                payload.item(), payload.how(), payload.count());
    }

    private static void handleModuleSlotOrder(ModuleSlotOrderPayload payload, ServerPlayer player) {
        de.scc.calculator.network.ModuleSlots.ordered(player, payload.containerId(), payload.slot(),
                payload.item(), payload.amount());
    }

    private static void handleStorageOverviewRequest(StorageOverviewRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        // The request is read-only and bounded to a nearby loaded block. Never force-load a chunk.
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_STORAGE_OVERVIEW_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 150_000_000L) return;
        // Port-only read payload (the original has no equivalent): the panel
        // shows stored contents, so it needs the same TAKE right as the
        // terminal/monitor interfaces.
        ServerLevel level = networkLevel(player, pos);
        if (level == null || !level.hasChunkAt(pos)) return;
        if (!SccSecurity.check(player, SccNetworkCache.view(level, pos), SccSecurity.Right.TAKE)) return;
        sendStorageOverview(player, pos, request.pageIndex());
    }

    private static void handleTerminalSnapshotRequest(TerminalSnapshotRequestPayload request,
                                                      ServerPlayer player) {
        BlockPos pos = request.pos();
        UUID playerId = player.getUUID();
        if (!withinTerminalRange(player, pos)) {
            TerminalSnapshotStreams.reset(playerId);
            sendToPlayer(player, TerminalSnapshotPayload.unavailable(pos));
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_TERMINAL_SNAPSHOT_REQUEST.put(playerId, now);
        if (previous != null && now - previous < 200_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        if (level == null || !level.hasChunkAt(pos)) {
            TerminalSnapshotStreams.reset(playerId);
            sendToPlayer(player, TerminalSnapshotPayload.unavailable(pos));
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0) {
            TerminalSnapshotStreams.reset(playerId);
            sendToPlayer(player, TerminalSnapshotPayload.unavailable(pos));
            return;
        }
        // Port-only read payload (the original has no equivalent): reading the
        // network contents requires the same TAKE right as the terminal/monitor.
        if (!SccSecurity.check(player, network, SccSecurity.Right.TAKE)) {
            TerminalSnapshotStreams.reset(playerId);
            sendToPlayer(player, TerminalSnapshotPayload.unavailable(pos));
            return;
        }

        // Original SCC streamed deltas after a full sync. The stream keeps the
        // last revision sent to this player; a request that names it gets a
        // delta, anything else a complete bounded snapshot.
        TerminalSnapshotStreams.StreamKey key = new TerminalSnapshotStreams.StreamKey(
                level.dimension().location().toString(), pos);
        int streamRevision = TerminalSnapshotStreams.nextRevision(playerId, key, now);
        int revision = streamRevision <= 0 ? 1 : streamRevision + 1;
        TerminalSnapshotPayload full = SccTerminalSnapshots.build(
                network, pos, level.getGameTime(), revision);
        TerminalSnapshotStreams.Stored base = streamRevision <= 0
                ? null : TerminalSnapshotStreams.current(playerId, key);
        if (base == null || base.revision() != streamRevision
                || request.baseRevision() != streamRevision) {
            // Fit before both: the retained delta base must equal what the client received.
            TerminalSnapshotPayload fitted = TerminalSnapshotPayload.fit(full, level.registryAccess());
            sendToPlayer(player, fitted);
            TerminalSnapshotStreams.remember(playerId, key, revision, fitted);
            return;
        }
        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(full, streamRevision, revision,
                base.counts(), base.kinds(), base.reservations(), base.headerStamp());
        if (delta == null) return;
        TerminalSnapshotPayload fitted = TerminalSnapshotPayload.fit(delta, level.registryAccess());
        sendToPlayer(player, fitted);
        TerminalSnapshotStreams.remember(playerId, key, revision, fitted);
    }

    private static void handleScannerRefresh(ScannerRefreshPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_SCANNER_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 100_000_000L) return;
        ServerLevel level = networkLevel(player, pos);
        if (level == null || !level.hasChunkAt(pos)) return;
        ScannerContents.send(player, level, pos, request.side(), request.face(), false);
    }

    private static void handleConnectorFilter(ConnectorFilterPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_CONNECTOR_FILTER.put(player.getUUID(), now);
        if (previous != null && now - previous < 100_000_000L) return;
        ServerLevel level = networkLevel(player, pos);
        if (level == null || !level.hasChunkAt(pos)) return;
        if (!(level.getBlockEntity(pos) instanceof StarQuarryBlockEntity quarry)) return;
        if (!quarry.mayEdit(player)) return;
        quarry.editFilter(request.slot(), request.value().isEmpty() ? null : request.value());
        quarry.setChanged();
    }

    private static void handleTerminalLayoutRequest(TerminalLayoutPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_TERMINAL_LAYOUT_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 100_000_000L) return;
        SccTerminalMenus.applyLayout(player, pos, request.kind(),
                request.rows(), request.cols());
    }

    private static void sendStorageOverview(ServerPlayer player, BlockPos pos, int requestedPage) {
        ServerLevel level = networkLevel(player, pos);
        if (!level.hasChunkAt(pos)) {
            sendToPlayer(player, StorageOverviewPayload.unavailable(pos));
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0 || network.storageCount() == 0) {
            sendToPlayer(player, StorageOverviewPayload.unavailable(pos));
            return;
        }

        List<StorageOverviewPayload.ResourceSummary> allResources = new ArrayList<>();
        network.itemContents().entrySet().stream()
                .sorted((left, right) -> Long.compare(right.getValue(), left.getValue()))
                .limit(2048)
                .forEach(entry -> {
                    StackKey key = entry.getKey();
                    String encoded = key.encode();
                    allResources.add(new StorageOverviewPayload.ResourceSummary(
                            BuiltInRegistries.ITEM.getKey(key.item()).toString(), entry.getValue(), "items",
                            encoded.length() <= 4096 ? encoded : ""));
                });
        network.fluidContents().entrySet().stream()
                .sorted((left, right) -> Long.compare(right.getValue(), left.getValue()))
                .limit(Math.max(0, 2048 - allResources.size()))
                .forEach(entry -> allResources.add(new StorageOverviewPayload.ResourceSummary(
                        BuiltInRegistries.FLUID.getKey(entry.getKey()).toString(), entry.getValue(), "mB")));
        network.chemicalContents().entrySet().stream()
                .sorted((left, right) -> Long.compare(right.getValue(), left.getValue()))
                .limit(Math.max(0, 2048 - allResources.size()))
                .forEach(entry -> allResources.add(new StorageOverviewPayload.ResourceSummary(
                        entry.getKey(), entry.getValue(), "units")));
        addResourceIfPresent(allResources, "scc:energy", network.energyStored(), "FE");
        addResourceIfPresent(allResources, "scc:source", network.sourceStored(), "units");
        addResourceIfPresent(allResources, "scc:soul", network.soulStored(), "units");

        int totalPages = Math.max(1, Math.min(256, (allResources.size() + 7) / 8));
        int pageIndex = Math.max(0, Math.min(totalPages - 1, requestedPage));
        int from = Math.min(allResources.size(), pageIndex * 8);
        int to = Math.min(allResources.size(), from + 8);
        List<StorageOverviewPayload.ResourceSummary> page = List.copyOf(allResources.subList(from, to));

        StorageOverviewPayload response = new StorageOverviewPayload(
                pos,
                true,
                "network",
                "mixed",
                0L,
                0L,
                false,
                network.empty(),
                page,
                network.nodeCount(),
                network.cableCount(),
                network.storageCount(),
                network.terminalCount(),
                network.truncated(),
                pageIndex,
                totalPages
        );
        sendToPlayer(player, response);
    }

    private static void handleBreakingFilter(BreakingFilterPayload payload, ServerPlayer player) {
        BlockPos pos = payload.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_BREAKING_FILTER_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 250_000_000L) return;
        BreakingCalculatorBlockEntity calculator = BreakingCalculatorBlockEntity.findAt(player.level(), pos);
        if (calculator == null) return;
        // Original ConnectorFilterPayload: filter edits require BUILD.
        if (!SccSecurity.check(player, calculator.network(), SccSecurity.Right.BUILD)) return;
        calculator.setFilterEntry(payload.slot(), payload.entry().isEmpty() ? null : payload.entry());
    }

    private static void handleDesignBrush(DesignBrushPayload payload, ServerPlayer player) {
        long now = System.nanoTime();
        Long previous = LAST_DESIGN_BRUSH_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 200_000_000L) return;
        DesignBrushPayload.handle(payload, player);
    }

    private static void handleReportRequest(ReportRequestPayload payload, ServerPlayer player) {
        BlockPos pos = payload.pos();
        if (!withinTerminalRange(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_REPORT_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 500_000_000L) return;
        ReportRequestPayload.handle(payload, player);
    }

    private static void handleControllerConfig(ControllerConfigPayload payload, ServerPlayer player) {
        BlockPos pos = payload.pos();
        if (!ControllerRegistry.inReach(player, pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_CONTROLLER_CONFIG_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 200_000_000L) return;
        ControllerConfigPayload.handle(payload, player);
    }

    /**
     * Original {@code StockHistoryPayload.handle} (serverbound branch): the answer
     * resolves the network from the open terminal menu and rate-limits per player.
     */
    private static void handleStockHistoryRequest(StockHistoryPayload payload, ServerPlayer player) {
        StockHistory.answer(player, payload.key());
    }

    /** Reassembles a split SccBig transfer and dispatches the payload it carries. */
    private static void handleBigPart(SccBig.Part part, ServerPlayer player) {
        SccBig.receiveOnServer(part, player, received -> {
            if (received instanceof MachineStatusPayload status) {
                MachineStatusPayload.handle(status, player);
            } else if (received instanceof LogicEditPayload edit) {
                LogicEditPayload.handle(edit, player);
            } else if (received instanceof RecipeRulePayload rule) {
                RecipeRulePayload.handle(rule, player);
            }
        });
    }

    /** Original {@code NetCheckPayload.handle} serverbound branch. */
    private static void handleNetCheckRequest(NetCheckPayload payload, ServerPlayer player) {
        NetCheck.answer(player, payload);
    }

    /** Original {@code RecentOrdersPayload.handle} serverbound branch. */
    private static void handleRecentOrders(RecentOrdersPayload payload, ServerPlayer player) {
        if (payload.op() == RecentOrdersPayload.OP_WISH) {
            if (!payload.keys().isEmpty() && !payload.amounts().isEmpty()) {
                RecentOrders.wish(player, payload.keys().get(0), payload.amounts().get(0));
            }
        } else if (payload.op() == RecentOrdersPayload.OP_FORGET) {
            for (String key : payload.keys()) {
                RecentOrders.forget(player, key);
            }
        } else {
            RecentOrders.send(player);
        }
    }

    private static void handleNetworkDepositRequest(NetworkDepositRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_NETWORK_DEPOSIT_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 250_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        if (!level.hasChunkAt(pos)) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0 || network.storageCount() == 0 || network.itemStorageCount() == 0) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        // A truncated graph is a partial view; writes are refused to avoid silently
        // choosing an arbitrary subset of a larger storage network.
        if (network.truncated()) {
            sendActionResult(player, pos, "truncated", 0L);
            return;
        }
        if (!SccSecurity.check(player, network, SccSecurity.Right.PUT)) {
            sendActionResult(player, pos, "denied", 0L);
            return;
        }

        ItemStack held = player.getMainHandItem();
        if (held == null || held.isEmpty()) {
            sendActionResult(player, pos, "empty_hand", 0L);
            return;
        }

        long requested = held.getCount();
        long inserted = 0L;
        try (Transaction transaction = Transaction.openOuter()) {
            inserted = network.itemTransferStorage().insert(ItemVariant.of(held), requested, transaction);
            if (inserted > 0L) {
                transaction.commit();
                held.shrink((int) inserted);
                player.getInventory().setChanged();
            }
        }
        String status = inserted >= requested ? "inserted" : inserted > 0L ? "partial" : "full";
        sendActionResult(player, pos, status, inserted);
        sendStorageOverview(player, pos, request.pageIndex());
    }


    private static void handleNetworkWithdrawRequest(NetworkWithdrawRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_NETWORK_WITHDRAW_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 250_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        if (!level.hasChunkAt(pos)) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0 || network.storageCount() == 0 || network.itemStorageCount() == 0) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        if (network.truncated()) {
            sendActionResult(player, pos, "truncated", 0L);
            return;
        }
        if (!SccSecurity.check(player, network, SccSecurity.Right.TAKE)) {
            sendActionResult(player, pos, "denied", 0L);
            return;
        }

        StackKey key;
        ItemStack single;
        try {
            key = StackKey.decode(request.variantKey());
            if (key == null || key.item() == null) throw new IllegalArgumentException("Invalid item key");
            single = network.exemplar(key);
            if (single.isEmpty()) throw new IllegalArgumentException("Invalid item variant");
        } catch (RuntimeException invalidKey) {
            sendActionResult(player, pos, "not_found", 0L);
            return;
        }
        String status = "not_found";
        long extracted = 0L;
        long requested = Math.max(1, Math.min(NetworkWithdrawRequestPayload.MAX_AMOUNT, request.amount()));
        int maxStack = Math.max(1, single.getMaxStackSize());
        // Original TerminalMenu.handleExtract: the cursor is the first target.
        // A different item on the cursor falls back to the inventory.
        if (!(player.containerMenu instanceof net.minecraft.world.inventory.AbstractContainerMenu menu)) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        ItemStack carried = menu.getCarried();
        boolean cursorTarget = carried.isEmpty()
                || (ItemStack.isSameItemSameComponents(carried, single)
                && carried.getCount() < maxStack);
        if (!carried.isEmpty() && cursorTarget) {
            requested = Math.min(requested, maxStack - carried.getCount());
        }
        ItemStack taken = ItemStack.EMPTY;
        try (Transaction transaction = Transaction.openOuter()) {
            long remaining = requested;
            while (remaining > 0L) {
                int chunk = (int) Math.min(remaining, maxStack);
                long moved = network.itemTransferStorage().extract(ItemVariant.of(single), chunk, transaction);
                if (moved <= 0L) break;
                taken = taken.isEmpty()
                        ? single.copyWithCount((int) moved)
                        : taken.copyWithCount(taken.getCount() + (int) moved);
                extracted += moved;
                remaining -= moved;
                if (moved < chunk) break;
            }
            if (extracted > 0L) {
                transaction.commit();
                status = extracted >= requested ? "extracted" : "partial";
            }
        }
        if (!taken.isEmpty()) {
            if (carried.isEmpty()) {
                menu.setCarried(taken);
            } else if (cursorTarget) {
                carried.grow(taken.getCount());
                menu.setCarried(carried);
            } else if (!player.getInventory().add(taken)) {
                // A failed inventory insert must not lose the committed extraction.
                player.drop(taken, false);
            }
            player.getInventory().setChanged();
            menu.broadcastChanges();
        }
        sendActionResult(player, pos, status, extracted);
        if (extracted > 0L) sendStorageOverview(player, pos, request.pageIndex());
    }

    private static void handleNetworkFluidContainerRequest(NetworkFluidContainerRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_NETWORK_FLUID_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 350_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        if (!level.hasChunkAt(pos)) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0 || network.storageCount() == 0 || network.fluidStorageCount() == 0) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        if (network.truncated()) {
            sendActionResult(player, pos, "truncated", 0L);
            return;
        }

        // Filling the held container drains the network (TAKE); emptying it
        // stores fluid (PUT). When both directions are possible, require both
        // rights (fail closed) because the helper tries fill first, then drain.
        Storage<FluidVariant> heldFluid = ContainerItemContext.ofPlayerHand(player, InteractionHand.MAIN_HAND)
                .find(FluidStorage.ITEM);
        if (heldFluid == null) {
            sendActionResult(player, pos, "fluid_unavailable", 0L);
            return;
        }
        boolean canAccept = false;
        boolean canGive = false;
        for (net.fabricmc.fabric.api.transfer.v1.storage.StorageView<FluidVariant> view : heldFluid) {
            if (view.getAmount() < view.getCapacity()) canAccept = true;
            if (view.getAmount() > 0L) canGive = true;
        }
        if ((canAccept && !SccSecurity.check(player, network, SccSecurity.Right.TAKE))
                || (canGive && !SccSecurity.check(player, network, SccSecurity.Right.PUT))) {
            sendActionResult(player, pos, "denied", 0L);
            return;
        }

        // Fabric's helper checks the main-hand item's FluidStorage API, tries to fill
        // the container from the network first, then empties it into the network.
        // It owns the inventory exchange and transaction semantics (including buckets).
        boolean moved = FluidStorageUtil.interactWithFluidStorage(
                network.fluidTransferStorage(), player, InteractionHand.MAIN_HAND);
        sendActionResult(player, pos, moved ? "fluid_moved" : "fluid_unavailable", moved ? 1L : 0L);
        if (moved) sendStorageOverview(player, pos, request.pageIndex());
    }

    private static void handleNetworkEnergyContainerRequest(NetworkEnergyContainerRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_NETWORK_ENERGY_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 350_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        if (!level.hasChunkAt(pos)) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.nodeCount() == 0) {
            sendActionResult(player, pos, "unavailable", 0L);
            return;
        }
        if (network.truncated()) {
            sendActionResult(player, pos, "truncated", 0L);
            return;
        }

        EnergyStorage heldStorage = ContainerItemContext.ofPlayerHand(player, InteractionHand.MAIN_HAND)
                .find(EnergyStorage.ITEM);
        if (heldStorage == null) {
            sendActionResult(player, pos, "energy_unavailable", 0L);
            return;
        }
        // Charging the held item takes energy from the network (TAKE); discharging
        // it stores energy (PUT). Require every right the attempted direction uses.
        boolean canChargeHeld = heldStorage.getAmount() < heldStorage.getCapacity();
        boolean canDischargeHeld = heldStorage.getAmount() > 0L;
        if ((canChargeHeld && !SccSecurity.check(player, network, SccSecurity.Right.TAKE))
                || (canDischargeHeld && !SccSecurity.check(player, network, SccSecurity.Right.PUT))) {
            sendActionResult(player, pos, "denied", 0L);
            return;
        }

        // Prefer charging the held item from the network. If it cannot accept energy,
        // reverse the direction and deposit the held item's energy into the network.
        long moved = EnergyStorageUtil.move(network.energyTransferStorage(), heldStorage, Long.MAX_VALUE, null);
        if (moved <= 0L) {
            moved = EnergyStorageUtil.move(heldStorage, network.energyTransferStorage(), Long.MAX_VALUE, null);
        }
        sendActionResult(player, pos, moved > 0L ? "energy_moved" : "energy_unavailable", moved);
        if (moved > 0L) sendStorageOverview(player, pos, request.pageIndex());
    }

    private static final int MAX_PLAN_CHARS = 400_000;

    /**
     * Serves the original order-book operations against this terminal.
     *
     * <p>The original resolved the controller from the open terminal menu and
     * kept lists and watches on it. This port keeps lists on the durable
     * {@link SccTerminalBlockEntity} order book but watches on the controller's
     * {@link StockWatch}, so both owners are resolved from the same network
     * view. The original 20-block check is replaced by the port's
     * {@code withinTerminalRange} gate, which also validates an active
     * wireless session.</p>
     */
    private static void handleOrderBookRequest(OrderBookPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        if ("order".equals(request.op())) {
            Long previous = LAST_ORDER_PLAN_REQUEST.put(player.getUUID(), now);
            if (previous != null && now - previous < 750_000_000L) return;
        } else {
            Long previous = LAST_ORDER_BOOK_REQUEST.put(player.getUUID(), now);
            if (previous != null && now - previous < 200_000_000L) return;
        }

        ServerLevel level = networkLevel(player, pos);
        SccTerminalBlockEntity terminal = level == null || !level.hasChunkAt(pos)
                ? null : SccTerminalBlockEntity.findAt(level, pos);
        SccNetworkView network = level == null ? null : SccNetworkCache.view(level, pos);
        CalculatorControllerBlockEntity controller = ControllerRegistry.controllers(network).stream()
                .findFirst().orElse(null);
        if (terminal == null || network == null || level == null
                || network.truncated() || !network.terminals().contains(pos)) {
            CompoundTag reply = new CompoundTag();
            reply.putBoolean("nocontroller", true);
            sendToPlayer(player, new OrderBookSyncPayload(pos, reply));
            return;
        }

        String select = "";
        CompoundTag extra = new CompoundTag();
        boolean includeWatch = true;
        switch (request.op()) {
            case "open" -> { }
            case "save" -> {
                if (SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
                    CompoundTag list = request.data().copy();
                    list.putString("owner", player.getUUID().toString());
                    String id = terminal.orderBook().put(list);
                    if (id == null) {
                        SccNotices.warn(player,
                                Component.translatable("scc.msg.orderlist.full", OrderBook.MAX_LISTS));
                    } else {
                        terminal.setChanged();
                        select = id;
                    }
                }
                includeWatch = false;
            }
            case "delete" -> {
                if (SccSecurity.check(player, network, SccSecurity.Right.ORDER)
                        && terminal.orderBook().remove(request.data().getString("id"))) {
                    terminal.setChanged();
                }
                includeWatch = false;
            }
            case "watch" -> {
                if (controller != null && SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
                    StackKey key = StackKey.decode(request.data().getString("k"));
                    long count = key == null ? 0L : network.itemContents().getOrDefault(key, 0L);
                    String message = controller.stockWatch().watch(request.data().getString("k"),
                            request.data().getBoolean("on"), player.getUUID(), level.getGameTime(), count);
                    if (message != null) {
                        SccNotices.warn(player, Component.translatable(message, StockWatch.MAX));
                    } else {
                        controller.setChanged();
                    }
                }
            }
            case "watchcfg" -> {
                if (controller != null && SccSecurity.check(player, network, SccSecurity.Right.ORDER)
                        && controller.stockWatch().configure(request.data().getString("k"),
                        request.data().getBoolean("alarm"), request.data().getLong("min"),
                        request.data().getInt("stall"), player.getUUID())) {
                    controller.setChanged();
                }
            }
            case "order" -> {
                if (SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
                    orderFromBook(player, level, pos, terminal, request.data());
                }
            }
            case "clipboard" -> {
                importChecklist(player, network, extra);
                includeWatch = false;
            }
            case "blueprint" -> {
                blueprint(player, network, extra);
                includeWatch = false;
            }
            default -> { }
        }
        sendOrderBook(player, pos, terminal, controller, select, includeWatch, extra);
    }

    /**
     * Starts jobs for an original plan batch ({@code plans}) or for a saved list
     * id ({@code list}). Plan strings are decoded only to their target and
     * promised amount; the server planner recomputes the steps, so a client
     * cannot inject arbitrary craft steps or duplicate items.
     */
    private static void orderFromBook(ServerPlayer player, ServerLevel level, BlockPos pos,
                                      SccTerminalBlockEntity terminal, CompoundTag data) {
        SccServerRecipePlanner.BatchOutcome outcome = null;
        String name = data.getString("name");
        if (name.length() > OrderBook.MAX_NAME) name = name.substring(0, OrderBook.MAX_NAME);
        int unreadable = Math.max(0, data.getInt("skipped"));
        if (data.contains("list")) {
            OrderBook.OrderList list = terminal.orderBook().byId(data.getString("list"));
            if (list != null && name.isEmpty()) name = list.name();
            outcome = SccServerRecipePlanner.planOrderList(
                    level, pos, data.getString("list"), player.getUUID());
        } else {
            ListTag plans = data.getList("plans", Tag.TAG_STRING);
            List<OrderBook.Line> lines = new ArrayList<>();
            for (int index = 0; index < plans.size() && index < OrderBook.MAX_BATCH; index++) {
                OrderBook.Line line = planLine(plans.getString(index));
                if (line == null) unreadable++;
                else lines.add(line);
            }
            if (!lines.isEmpty()) {
                outcome = SccServerRecipePlanner.planLines(level, pos, lines, player.getUUID());
            }
        }
        int accepted = outcome == null ? 0 : outcome.created();
        int rejected = outcome == null ? 0 : outcome.failed();
        SccLog.info("orderlist", "\"" + name + "\": " + accepted + " job(s) accepted, "
                + rejected + " rejected, " + unreadable + " line(s) not buildable");
        if (accepted > 0) {
            SccNotices.say(player,
                    Component.translatable("scc.msg.orderlist.ordered", name, accepted));
            sendToPlayer(player, CraftJobSyncPayload.from(pos, terminal.craftJobs(), player.getUUID()));
        }
        if (rejected + unreadable > 0) {
            SccNotices.warn(player,
                    Component.translatable("scc.msg.orderlist.partial", rejected + unreadable));
        }
    }

    /**
     * Derives the target and promised amount from an encoded craft plan. The
     * last run of steps with the same output is the job target, mirroring
     * {@code CraftJob.trailingPromised}; every step must still decode.
     */
    private static OrderBook.Line planLine(String plan) {
        if (plan == null || plan.isEmpty() || plan.length() > MAX_PLAN_CHARS) return null;
        StackKey target = null;
        long amount = 0L;
        for (String encoded : plan.split("\n")) {
            if (encoded.isBlank()) continue;
            CraftStep step = CraftStep.decode(encoded.trim());
            if (step == null || step.output() == null) return null;
            if (target != null && !target.equals(step.output())) amount = 0L;
            target = step.output();
            long promised = Math.max(1L, step.promised());
            amount = amount > Long.MAX_VALUE - promised ? Long.MAX_VALUE : amount + promised;
        }
        if (target == null) return null;
        return new OrderBook.Line(target.encode(), Math.max(1L, Math.min(OrderBook.MAX_AMOUNT, amount)));
    }

    /**
     * Create's Material Checklist is not part of the Fabric port, so the import
     * degrades with the port's explicit "nomod" state instead of inventing
     * order lines. The reply keeps the original shape ({@code r}/{@code net}).
     */
    private static void importChecklist(ServerPlayer player, SccNetworkView network, CompoundTag reply) {
        if (!SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
            reply.putString("r", "denied");
            return;
        }
        reply.putBoolean("net", false);
        reply.putString("r", "nomod");
    }

    /** Building Gadgets is not part of the Fabric port; keep the original "nomod" reply. */
    private static void blueprint(ServerPlayer player, SccNetworkView network, CompoundTag reply) {
        CompoundTag result = new CompoundTag();
        result.putString("r",
                SccSecurity.check(player, network, SccSecurity.Right.ORDER) ? "nomod" : "denied");
        reply.put("bp", result);
    }

    private static void sendOrderBook(ServerPlayer player, BlockPos pos, SccTerminalBlockEntity terminal,
                                      CalculatorControllerBlockEntity controller, String select,
                                      boolean includeWatch, CompoundTag extra) {
        CompoundTag data = new CompoundTag();
        if (!extra.isEmpty()) data.put("clip", extra);
        if (terminal != null) data.put("lists", terminal.orderBook().write());
        if (controller == null) {
            data.putBoolean("nocontroller", true);
        } else {
            if (includeWatch) {
                long now = controller.getLevel() == null ? 0L : controller.getLevel().getGameTime();
                data.put("watch", controller.stockWatch().writeForClient(now));
            }
            data.putInt("tpm", StockWatch.TICKS_PER_MINUTE);
        }
        if (!select.isEmpty()) data.putString("select", select);
        sendToPlayer(player, new OrderBookSyncPayload(pos, data));
    }

    private static void handleCraftJobRequest(CraftJobRequestPayload request, ServerPlayer player) {
        BlockPos pos = request.pos();
        if (!withinTerminalRange(player, pos)) {
            sendActionResult(player, pos, "too_far", 0L);
            return;
        }
        long now = System.nanoTime();
        Long previous = LAST_CRAFT_JOB_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 500_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        SccTerminalBlockEntity terminal = level.hasChunkAt(pos)
                ? SccTerminalBlockEntity.findAt(level, pos) : null;
        if (terminal == null) {
            sendToPlayer(player, new CraftJobSyncPayload(pos, false, List.of()));
            sendActionResult(player, pos, "job_unavailable", 0L);
            return;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        if (network.truncated() || !network.terminals().contains(pos)) {
            sendToPlayer(player, new CraftJobSyncPayload(pos, false, List.of()));
            sendActionResult(player, pos, "job_network_unavailable", 0L);
            return;
        }
        if (("plan".equals(request.action()) || "cancel".equals(request.action()))
                && !SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
            sendActionResult(player, pos, "denied", 0L);
            sendToPlayer(player, CraftJobSyncPayload.from(pos, terminal.craftJobs(), player.getUUID()));
            return;
        }

        String status = "job_unavailable";
        if ("plan".equals(request.action())) {
            SccServerRecipePlanner.Outcome outcome = SccServerRecipePlanner.plan(
                    level, pos, request.targetKey(), request.amount(), player.getUUID());
            status = outcome.status();
        } else if ("cancel".equals(request.action())) {
            SccCraftJobQueue.Job job = terminal.craftJobs().byId(request.jobId());
            if (job == null || job.terminal()) status = "job_not_found";
            else if (!player.getUUID().toString().equals(job.owner())) status = "job_not_owner";
            else if (terminal.craftJobs().cancel(request.jobId(), player.getUUID(), level.getGameTime())) {
                terminal.setChanged();
                status = "job_cancelled";
            } else status = "job_unavailable"; // an active escrow blocks an unsafe cancel
        } else if ("sync".equals(request.action())) {
            status = "job_ready";
        }
        sendActionResult(player, pos, status, 0L);
        sendToPlayer(player, CraftJobSyncPayload.from(pos, terminal.craftJobs(), player.getUUID()));
    }

    /**
     * Original {@code CraftPlanPayload.handle}: only the player with the matching
     * terminal menu open may submit a plan. The port's terminal job flow is
     * server-authoritative, so the plan is decoded to its target/promised amount
     * and replanned by {@link SccServerRecipePlanner} instead of trusting the
     * client's steps.
     */
    private static void handleCraftPlan(CraftPlanPayload payload, ServerPlayer player) {
        BlockPos pos = payload.pos();
        if (!withinTerminalRange(player, pos)) return;
        if (!(player.containerMenu instanceof de.scc.calculator.network.SccTerminalView menu)
                || !menu.pos().equals(pos)) return;
        long now = System.nanoTime();
        Long previous = LAST_CRAFT_PLAN_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < 500_000_000L) return;

        ServerLevel level = networkLevel(player, pos);
        SccTerminalBlockEntity terminal = level != null && level.hasChunkAt(pos)
                ? SccTerminalBlockEntity.findAt(level, pos) : null;
        if (terminal == null) return;
        if (!SccSecurity.check(player, SccNetworkCache.view(level, pos), SccSecurity.Right.ORDER)) {
            sendActionResult(player, pos, "denied", 0L);
            return;
        }

        OrderBook.Line line = planLine(payload.plan());
        if (line == null) {
            player.displayClientMessage(Component.translatable("scc.msg.job.badplan"), false);
            return;
        }
        SccServerRecipePlanner.Outcome outcome =
                SccServerRecipePlanner.plan(level, pos, line.key(), line.amount(), player.getUUID());
        sendActionResult(player, pos, outcome.status(), 0L);
        if (outcome.successful()) {
            sendToPlayer(player, CraftJobSyncPayload.from(pos, terminal.craftJobs(), player.getUUID()));
        }
    }

    private static ServerLevel networkLevel(ServerPlayer player, BlockPos pos) {
        return de.scc.calculator.network.WirelessAccess.networkLevel(player, pos);
    }

    private static boolean withinTerminalRange(ServerPlayer player, BlockPos pos) {
        if (pos == null) return false;
        ServerLevel level = networkLevel(player, pos);
        if (level == null) return false;
        if (!level.hasChunkAt(pos)) {
            return level == player.serverLevel() && player.distanceToSqr(
                    pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
        }
        if (level.getBlockEntity(pos) instanceof de.scc.calculator.network.SccNetworkAntennaBlockEntity) {
            if (!de.scc.calculator.network.WirelessAccess.activeSession(player, pos, level)) return false;
            return de.scc.calculator.network.WirelessAccess.allowsAccess(player, pos, level);
        }
        return level == player.serverLevel() && player.distanceToSqr(
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }

    private static void sendActionResult(ServerPlayer player, BlockPos pos, String status, long amount) {
        sendToPlayer(player, new NetworkActionResultPayload(pos, status, amount));
    }

    private static void addResourceIfPresent(
            List<StorageOverviewPayload.ResourceSummary> target, String id, long amount, String unit) {
        if (amount > 0L && target.size() < 2048) {
            target.add(new StorageOverviewPayload.ResourceSummary(id, amount, unit));
        }
    }

    public static void clearPlayerSession(UUID playerId) {
        if (playerId != null) {
            TerminalSnapshotStreams.reset(playerId);
            SccBig.clearPlayer(playerId);
            LAST_STORAGE_OVERVIEW_REQUEST.remove(playerId);
            LAST_NETWORK_DEPOSIT_REQUEST.remove(playerId);
            LAST_NETWORK_WITHDRAW_REQUEST.remove(playerId);
            LAST_NETWORK_FLUID_REQUEST.remove(playerId);
            LAST_NETWORK_ENERGY_REQUEST.remove(playerId);
            LAST_ORDER_BOOK_REQUEST.remove(playerId);
            LAST_ORDER_PLAN_REQUEST.remove(playerId);
            LAST_CRAFT_JOB_REQUEST.remove(playerId);
            LAST_CRAFT_PLAN_REQUEST.remove(playerId);
            LAST_TERMINAL_SNAPSHOT_REQUEST.remove(playerId);
            LAST_TERMINAL_LAYOUT_REQUEST.remove(playerId);
            LAST_CONTROLLER_UPGRADE_REQUEST.remove(playerId);
            LAST_SCANNER_REQUEST.remove(playerId);
            LAST_CONNECTOR_FILTER.remove(playerId);
            LAST_BREAKING_FILTER_REQUEST.remove(playerId);
            LAST_DESIGN_BRUSH_REQUEST.remove(playerId);
            LAST_REPORT_REQUEST.remove(playerId);
            LAST_CONTROLLER_CONFIG_REQUEST.remove(playerId);
        }
    }

    public static void clearSessionState() {
        TerminalSnapshotStreams.clear();
        SccBig.clearAll();
        LAST_STORAGE_OVERVIEW_REQUEST.clear();
        LAST_NETWORK_DEPOSIT_REQUEST.clear();
        LAST_NETWORK_WITHDRAW_REQUEST.clear();
        LAST_NETWORK_FLUID_REQUEST.clear();
        LAST_NETWORK_ENERGY_REQUEST.clear();
        LAST_ORDER_BOOK_REQUEST.clear();
        LAST_ORDER_PLAN_REQUEST.clear();
        LAST_CRAFT_JOB_REQUEST.clear();
        LAST_CRAFT_PLAN_REQUEST.clear();
        LAST_TERMINAL_SNAPSHOT_REQUEST.clear();
        LAST_TERMINAL_LAYOUT_REQUEST.clear();
        LAST_CONTROLLER_UPGRADE_REQUEST.clear();
        LAST_SCANNER_REQUEST.clear();
        LAST_CONNECTOR_FILTER.clear();
        LAST_BREAKING_FILTER_REQUEST.clear();
        LAST_DESIGN_BRUSH_REQUEST.clear();
        LAST_REPORT_REQUEST.clear();
        LAST_CONTROLLER_CONFIG_REQUEST.clear();
    }

    public static <T extends CustomPacketPayload> void registerC2S(
            CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        PayloadTypeRegistry.playC2S().register(type, codec);
    }

    public static <T extends CustomPacketPayload> void registerS2C(
            CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
        PayloadTypeRegistry.playS2C().register(type, codec);
    }

    /** O handler ja roda na thread do servidor (Fabric API 1.21): nao precisa de server.execute(). */
    public static <T extends CustomPacketPayload> void handleC2S(
            CustomPacketPayload.Type<T> type, BiConsumer<T, ServerPlayer> handler) {
        ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(payload, context.player()));
    }

    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.type())) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    public static void sendToAllPlayers(MinecraftServer server, CustomPacketPayload payload) {
        for (ServerPlayer player : PlayerLookup.all(server)) {
            sendToPlayer(player, payload);
        }
    }

    public static void sendToPlayersTrackingBlock(ServerLevel level, BlockPos pos, CustomPacketPayload payload) {
        for (ServerPlayer player : PlayerLookup.tracking(level, pos)) {
            sendToPlayer(player, payload);
        }
    }

    public static void sendToPlayersTrackingChunk(ServerLevel level, ChunkPos pos, CustomPacketPayload payload) {
        for (ServerPlayer player : PlayerLookup.tracking(level, pos)) {
            sendToPlayer(player, payload);
        }
    }
}
