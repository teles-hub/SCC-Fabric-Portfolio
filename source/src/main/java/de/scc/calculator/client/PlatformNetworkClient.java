package de.scc.calculator.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import de.scc.calculator.client.screen.StorageOverviewScreen;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.client.screen.ScannerScreen;
import de.scc.calculator.client.screen.JobsPanel;
import de.scc.calculator.network.payload.StorageOverviewPayload;
import de.scc.calculator.network.payload.StorageOverviewRequestPayload;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotRequestPayload;
import de.scc.calculator.network.payload.QuarryEstimatePayload;
import de.scc.calculator.network.payload.ConnectorFilterPayload;
import de.scc.calculator.network.payload.ScannerViewPayload;
import de.scc.calculator.network.payload.NetworkDepositRequestPayload;
import de.scc.calculator.network.payload.NetworkActionResultPayload;
import de.scc.calculator.network.payload.NetworkWithdrawRequestPayload;
import de.scc.calculator.network.payload.NetworkFluidContainerRequestPayload;
import de.scc.calculator.network.payload.NetworkEnergyContainerRequestPayload;
import de.scc.calculator.network.payload.OrderBookPayload;
import de.scc.calculator.network.payload.OrderBookSyncPayload;
import de.scc.calculator.network.payload.CraftJobRequestPayload;
import de.scc.calculator.network.payload.CraftJobSyncPayload;
import de.scc.calculator.network.payload.CraftChoicesPayload;
import de.scc.calculator.network.payload.CraftingGridTransferPayload;
import de.scc.calculator.network.payload.UpgradeFxPayload;
import de.scc.calculator.network.payload.JobDetailPayload;
import de.scc.calculator.network.payload.JobToastPayload;
import de.scc.calculator.network.payload.NoticePayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import de.scc.calculator.network.payload.ControllerRemotePayload;
import de.scc.calculator.network.payload.StockHistoryPayload;
import de.scc.calculator.network.payload.RecentOrdersPayload;
import de.scc.calculator.network.payload.LocateResultPayload;
import de.scc.calculator.network.payload.NetCheckPayload;
import de.scc.calculator.network.payload.NetworkToolPayload;
import de.scc.calculator.data.BalanceLoader;
import de.scc.calculator.network.payload.DoctorPayload;
import de.scc.calculator.network.payload.GuideOpenPayload;
import de.scc.calculator.network.payload.WirelessPosePayload;
import de.scc.calculator.client.guide.GuideOpener;
import de.scc.calculator.client.screen.NetCheckScreen;
import de.scc.calculator.client.screen.NetworkToolScreen;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.TerminalSnapshotDeltas;
import de.scc.calculator.network.WirelessAccess;
import de.scc.calculator.network.payload.LogicPayload;
import de.scc.calculator.network.payload.MachineStatusPayload;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.OrderBook;
import de.scc.calculator.calc.StackKey;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Lado CLIENTE da rede. Substitui PacketDistributor.sendToServer e os handlers S2C de IPayloadContext. */
@Environment(EnvType.CLIENT)
public final class PlatformNetworkClient {

    private PlatformNetworkClient() {
    }

    private static boolean clientReceiversRegistered;
    private static final Consumer<JobDetailPayload> JOB_DETAIL_RECEIVER = JobsPanel::receive;
    private static final Consumer<JobToastPayload> JOB_TOAST_RECEIVER = JobToast::show;
    private static final Consumer<NoticePayload> NOTICE_RECEIVER = PlatformNetworkClient::receiveNotice;
    private static Consumer<NetworkActionResultPayload> secondaryActionReceiver;
    private static Consumer<OrderBookSyncPayload> secondaryOrderBookReceiver;
    private static Consumer<CraftJobSyncPayload> secondaryCraftJobReceiver;
    private static Consumer<CraftChoicesPayload> secondaryCraftChoicesReceiver;

    /** Latest stock-tooltip reply (original {@code NetStockTooltip} cache); rendering is still pending. */
    private static final Map<String, Long> STOCK_COUNTS = new ConcurrentHashMap<>();
    private static final Map<String, Long> STOCK_RESERVED = new ConcurrentHashMap<>();

    public static long stockCount(String key) { return STOCK_COUNTS.getOrDefault(key, -1L); }
    public static long stockReserved(String key) { return STOCK_RESERVED.getOrDefault(key, 0L); }

    /** Allows terminal screens to receive bounded action results without coupling this transport to a screen class. */
    public static void registerSecondaryScreenReceivers(Consumer<NetworkActionResultPayload> actionReceiver) {
        secondaryActionReceiver = actionReceiver;
    }

    public static void registerSecondaryOrderBookReceiver(Consumer<OrderBookSyncPayload> receiver) {
        secondaryOrderBookReceiver = receiver;
    }

    public static void registerSecondaryCraftJobReceiver(Consumer<CraftJobSyncPayload> receiver) {
        secondaryCraftJobReceiver = receiver;
    }

    public static void registerSecondaryCraftChoicesReceiver(Consumer<CraftChoicesPayload> receiver) {
        secondaryCraftChoicesReceiver = receiver;
    }

    public static synchronized void registerClientReceivers() {
        if (clientReceiversRegistered) return;
        handleS2C(StorageOverviewPayload.TYPE, (payload, context) -> {
            StorageOverviewScreen.accept(payload);
        });
        handleS2C(TerminalSnapshotPayload.TYPE, (payload, context) -> {
            TerminalSnapshotPayload complete = payload;
            if (payload.baseRevision() > 0) {
                // Original TerminalDeltaPayload: only a delta with the exact
                // base the client holds can be merged; otherwise drop it and
                // let the next request ask for the real base (full answer).
                TerminalSnapshotPayload base = SccNetworkTerminalScreen.baseSnapshot(payload.pos());
                complete = TerminalSnapshotDeltas.apply(base, payload);
                if (complete == null) return;
            }
            SccNetworkTerminalScreen.accept(complete);
        });
        handleS2C(ScannerViewPayload.TYPE, (payload, context) -> {
            ScannerScreen.receive(payload);
        });
        handleS2C(QuarryEstimatePayload.TYPE, (payload, context) -> {
            QuarryEstimateClient.accept(payload);
        });
        handleS2C(NetworkActionResultPayload.TYPE, (payload, context) -> {
            StorageOverviewScreen.acceptActionResult(payload);
            if (secondaryActionReceiver != null) secondaryActionReceiver.accept(payload);
        });
        handleS2C(OrderBookSyncPayload.TYPE, (payload, context) -> {
            OrderBookClient.accept(payload.pos(), payload.data());
            if (secondaryOrderBookReceiver != null) secondaryOrderBookReceiver.accept(payload);
        });
        handleS2C(CraftJobSyncPayload.TYPE, (payload, context) -> {
            if (secondaryCraftJobReceiver != null) secondaryCraftJobReceiver.accept(payload);
        });
        handleS2C(CraftChoicesPayload.TYPE, (payload, context) -> {
            if (secondaryCraftChoicesReceiver != null) secondaryCraftChoicesReceiver.accept(payload);
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null
                    && minecraft.player.containerMenu instanceof SccCraftingTerminalMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.setChoices(payload.results(), payload.selected());
            }
        });
        handleS2C(UpgradeFxPayload.TYPE, (payload, context) -> {
            de.scc.calculator.client.UpgradeFxClient.start(payload.pos(), payload.from(), payload.to());
        });
        handleS2C(JobToastPayload.TYPE, (payload, context) -> {
            JOB_TOAST_RECEIVER.accept(payload);
        });
        handleS2C(JobDetailPayload.TYPE, (payload, context) -> {
            JOB_DETAIL_RECEIVER.accept(payload);
        });
        JobsPanel.setSender(PlatformNetworkClient::sendToServer);
        handleS2C(NoticePayload.TYPE, (payload, context) -> {
            NOTICE_RECEIVER.accept(payload);
        });
        handleS2C(UpgradePreviewPayload.TYPE, (payload, context) -> {
            de.scc.calculator.client.screen.SccTerminalScreen.acceptUpgradePreview(payload);
            de.scc.calculator.client.screen.CalculatorControllerScreen.receivePreview(payload);
        });
        handleS2C(ControllerRemotePayload.TYPE, (payload, context) -> {
            de.scc.calculator.client.screen.CalculatorControllerScreen.receiveRemote(payload);
        });
        handleS2C(StockHistoryPayload.TYPE, (payload, context) -> {
            StockHistoryClient.receive(payload);
        });
        handleS2C(RecentOrdersPayload.TYPE, (payload, context) -> {
            if (payload.op() == RecentOrdersPayload.OP_LIST) {
                RecentOrdersClient.receive(payload.keys(), payload.amounts());
            }
        });
        handleS2C(LocateResultPayload.TYPE, (payload, context) -> {
            LocateResultPayload.clientHandler.accept(payload);
        });
        handleS2C(NetCheckPayload.TYPE, (payload, context) -> {
            NetCheckScreen.receive(payload);
        });
        handleS2C(NetworkToolPayload.TYPE, (payload, context) -> {
            NetworkToolScreen.open(payload.text());
        });
        handleS2C(GuideOpenPayload.TYPE, (payload, context) -> {
            GuideOpener.open(payload.chapter(), payload.head());
        });
        handleS2C(DoctorPayload.TYPE, (payload, context) -> {
            SccDoctor.show(payload);
        });
        handleS2C(WirelessPosePayload.TYPE, (payload, context) -> {
            WirelessPoseClient.accept(payload.player(), payload.kind());
        });
        handleS2C(BalanceLoader.SyncPayload.TYPE, (payload, context) -> {
            payload.handle();
        });
        handleS2C(MachineStatusPayload.TYPE, (payload, context) -> {
            MachineStatusClient.receive(payload);
        });
        handleS2C(LogicPayload.TYPE, (payload, context) -> {
            LogicEditorClient.receive(payload);
        });
        handleS2C(SccBig.Part.TYPE, (payload, context) -> {
            RegistryAccess registryAccess = context.player().level().registryAccess();
            SccBig.receiveOnClient(payload, registryAccess, received -> {
                if (received instanceof MachineStatusPayload status) {
                    MachineStatusClient.receive(status);
                } else if (received instanceof LogicPayload logic) {
                    LogicEditorClient.receive(logic);
                } else if (received instanceof JobDetailPayload detail) {
                    JOB_DETAIL_RECEIVER.accept(detail);
                }
            });
        });
        handleS2C(WirelessAccess.StockQueryPayload.TYPE, (payload, context) -> {
            List<String> keys = payload.keys();
            List<Long> counts = payload.counts();
            STOCK_COUNTS.clear();
            STOCK_RESERVED.clear();
            for (int index = 0; index < keys.size(); index++) {
                STOCK_COUNTS.put(keys.get(index), index < counts.size() ? counts.get(index) : -1L);
                STOCK_RESERVED.put(keys.get(index), index + keys.size() < counts.size()
                        ? counts.get(index + keys.size()) : 0L);
            }
        });
        clientReceiversRegistered = true;
    }

    /** Original NoticePayload.handle: AutocraftNotices gate, item icon, corner notice and chime. */
    private static void receiveNotice(NoticePayload payload) {
        if (AutocraftNotices.allows(payload.text())) {
            Item item = payload.iconId() <= 0 ? null : BuiltInRegistries.ITEM.byId(payload.iconId());
            ItemStack icon = item != null && item != Items.AIR ? new ItemStack(item) : ItemStack.EMPTY;
            SccNotice.show(icon, payload.text(), payload.good());
            StorageWarnings.chime(payload.text());
        }
    }

    public static void requestStorageOverview(BlockPos pos) { requestStorageOverview(pos, 0); }

    public static void requestStorageOverview(BlockPos pos, int pageIndex) {
        sendToServer(new StorageOverviewRequestPayload(pos, pageIndex));
    }

    public static void depositHeldItem(BlockPos pos, int pageIndex) {
        sendToServer(new NetworkDepositRequestPayload(pos, pageIndex));
    }

    public static void withdrawItem(BlockPos pos, String variantKey, int pageIndex) {
        withdrawItem(pos, variantKey, pageIndex, 1);
    }

    public static void withdrawItem(BlockPos pos, String variantKey, int pageIndex, int amount) {
        sendToServer(new NetworkWithdrawRequestPayload(pos, variantKey, pageIndex, amount));
    }

    public static void requestTerminalSnapshot(BlockPos pos) {
        requestTerminalSnapshot(pos, 0);
    }

    /** Requests a delta against {@code baseRevision}; the server answers full when it lost that base. */
    public static void requestTerminalSnapshot(BlockPos pos, int baseRevision) {
        sendToServer(new TerminalSnapshotRequestPayload(pos, baseRevision));
    }

    public static void sendConnectorFilter(BlockPos pos, int slot, String value) {
        sendToServer(new ConnectorFilterPayload(pos, slot, value));
    }

    public static void sendTerminalLayout(BlockPos pos, int kind, int rows, int cols) {
        sendToServer(new TerminalLayoutPayload(pos, kind, rows, cols));
    }

    public static void interactFluidContainer(BlockPos pos, int pageIndex) {
        sendToServer(new NetworkFluidContainerRequestPayload(pos, pageIndex));
    }

    public static void interactEnergyContainer(BlockPos pos, int pageIndex) {
        sendToServer(new NetworkEnergyContainerRequestPayload(pos, pageIndex));
    }

    public static void requestOrderBook(BlockPos pos) {
        OrderBookClient.refresh(pos, true);
    }

    /** Saves the held stack as a new persisted terminal order list. */
    public static boolean saveHeldItemAsOrderList(BlockPos pos) {
        return saveHeldItemAsOrderList(pos, false);
    }

    /** Saves the held stack as a top-up reserve that refills its own stock. */
    public static boolean reserveHeldItem(BlockPos pos) {
        return saveHeldItemAsOrderList(pos, true);
    }

    private static boolean saveHeldItemAsOrderList(BlockPos pos, boolean topUp) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return false;
        ItemStack held = client.player.getMainHandItem();
        if (held == null || held.isEmpty()) return false;
        StackKey key = StackKey.of(held);
        if (key == null) return false;
        String name = held.getHoverName().getString();
        if (name.length() > OrderBook.MAX_NAME) name = name.substring(0, OrderBook.MAX_NAME);
        OrderBookClient.send(pos, "save", OrderBookClient.encode("", name, topUp,
                java.util.List.of(new OrderBookClient.Line(key, held.getCount()))));
        return true;
    }

    public static void removeOrderList(BlockPos pos, String id) {
        CompoundTag data = new CompoundTag();
        data.putString("id", id == null ? "" : id);
        OrderBookClient.send(pos, "delete", data);
    }

    /** Creates craft jobs for the bounded recipe targets in a saved order list. */
    public static void planOrderList(BlockPos pos, String id) {
        if (id == null || id.isBlank()) return;
        CompoundTag data = new CompoundTag();
        data.putString("list", id);
        OrderBookClient.send(pos, "order", data);
    }

    public static void transferCraftingRecipe(BlockPos pos, int containerId, String recipeId, java.util.List<String> patternKeys) {
        sendToServer(new CraftingGridTransferPayload(pos, containerId, recipeId, patternKeys));
    }

    public static void requestCraftJobs(BlockPos pos) {
        sendToServer(CraftJobRequestPayload.sync(pos));
    }

    /** Creates a server-side material plan for the held output variant and count. */
    public static boolean planHeldItem(BlockPos pos) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return false;
        ItemStack held = client.player.getMainHandItem();
        if (held == null || held.isEmpty()) return false;
        StackKey key = StackKey.of(held);
        if (key == null) return false;
        sendToServer(new CraftJobRequestPayload(pos, "plan", key.encode(), held.getCount(), 0L));
        return true;
    }

    public static void cancelCraftJob(BlockPos pos, long jobId) {
        sendToServer(new CraftJobRequestPayload(pos, "cancel", "", 0L, jobId));
    }

    /** O handler ja roda na thread do cliente (Fabric API 1.21). */
    public static <T extends CustomPacketPayload> void handleS2C(
            CustomPacketPayload.Type<T> type, BiConsumer<T, ClientPlayNetworking.Context> handler) {
        ClientPlayNetworking.registerGlobalReceiver(type, handler::accept);
    }

    public static void sendToServer(CustomPacketPayload payload) {
        if (ClientPlayNetworking.canSend(payload.type())) {
            ClientPlayNetworking.send(payload);
        }
    }
}
