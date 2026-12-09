package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registration and shared services for the Calculator Controller core.
 *
 * <p>The controller is the network's power meter and (in SCC 1.6.5) the owner of
 * the network security list, the standing-order engine and the tier-upgrade job.
 * This class keeps the pieces that several controller classes need: the
 * registry holders, the power-group catalogue (the original {@code SccPowerGrid}
 * is not part of this port slice), configuration values that still live in the
 * original {@code SccServerConfig}, NBT text helpers (the original {@code SccNbt})
 * and the hook surface for subsystems that have not been ported yet.</p>
 *
 * <p>Nothing here is wired into the mod yet: the integration owner calls
 * {@link #init()} once during common initialization and registers the screen on
 * the client. See the controller integration note in the task report.</p>
 */
public final class ControllerRegistry {
    // ---------------------------------------------------------------------
    // Configuration (originals: SccServerConfig.power/controllerCapacity/
    // controllerTransfer/security). SccConfig currently only keeps
    // powerFactor, so these values keep the SCC 1.6.5 defaults and can be
    // replaced by config-backed suppliers without touching the controller.
    // ---------------------------------------------------------------------
    public static final int ORIGINAL_CONTROLLER_CAPACITY = 4_000_000;
    public static final int ORIGINAL_CONTROLLER_TRANSFER = 100_000;

    private static volatile int controllerCapacity = ORIGINAL_CONTROLLER_CAPACITY;
    private static volatile int controllerTransfer = ORIGINAL_CONTROLLER_TRANSFER;
    private static volatile boolean powerEnabled = true;
    private static volatile boolean securityEnabled = false;
    private static final ControllerHooks DEFAULT_HOOKS = new DefaultHooks();
    private static volatile ControllerHooks hooks = DEFAULT_HOOKS;
    /** Source of unloaded-area spots; SccNetworkView has no asleep data yet. */
    public static volatile java.util.function.Function<SccNetworkView, List<AsleepAreas.Spot>> asleepSource =
            view -> List.of();

    // ---------------------------------------------------------------------
    // Registration
    // ---------------------------------------------------------------------
    public static final SccHolder<CalculatorControllerBlock> CONTROLLER_BLOCK =
            PlatformRegistry.registerBlockWithItem("calculator_controller",
                    () -> new CalculatorControllerBlock(CalculatorControllerBlock.deviceProperties()),
                    new net.minecraft.world.item.Item.Properties());
    public static final SccHolder<BlockEntityType<CalculatorControllerBlockEntity>> CONTROLLER_BE =
            PlatformRegistry.registerBlockEntity("calculator_controller",
                    CalculatorControllerBlockEntity::new, CONTROLLER_BLOCK.get());
    public static final SccHolder<ExtendedScreenHandlerType<CalculatorControllerMenu, BlockPos>> CONTROLLER_MENU =
            PlatformRegistry.registerBlockMenu("calculator_controller", CalculatorControllerMenu::new);

    private static boolean initialized;

    private ControllerRegistry() { }

    /**
     * Registers the controller's energy endpoint. Call once from common mod
     * initialization, next to {@code ProcessingCalculatorRegistry.init()}.
     */
    public static void init() {
        if (initialized) return;
        initialized = true;
        // The SCC controller buffer is insert-only: the original Buffer was an
        // EnergyStorage with maxExtract = 0. Cables may charge it, nothing may
        // drain it from outside; billing consumes it internally.
        PlatformCapabilities.registerEnergyStorage(CONTROLLER_BE.get(), (controller, side) -> new team.reborn.energy.api.EnergyStorage() {
            @Override
            public long insert(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
                return controller.energyStorage().insert(maxAmount, transaction);
            }

            @Override
            public long extract(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
                return 0L;
            }

            @Override public long getAmount() { return controller.energyStorage().getAmount(); }
            @Override public long getCapacity() { return controller.energyStorage().getCapacity(); }
            @Override public boolean supportsExtraction() { return false; }
        });
    }

    public static int controllerCapacity() {
        return controllerCapacity;
    }

    public static void setControllerCapacity(int value) {
        controllerCapacity = Math.max(0, value);
    }

    public static int controllerTransfer() {
        return controllerTransfer;
    }

    public static void setControllerTransfer(int value) {
        controllerTransfer = Math.max(0, value);
    }

    public static boolean powerEnabled() {
        return powerEnabled;
    }

    public static void setPowerEnabled(boolean value) {
        powerEnabled = value;
    }

    public static boolean securityEnabled() {
        return securityEnabled;
    }

    public static void setSecurityEnabled(boolean value) {
        securityEnabled = value;
    }

    public static ControllerHooks hooks() {
        return hooks;
    }    public static void setHooks(ControllerHooks value) {
        hooks = value == null ? DEFAULT_HOOKS : value;
    }

    // ---------------------------------------------------------------------
    // Power groups (the original SccPowerGrid catalogue, rank-ordered)
    // ---------------------------------------------------------------------
    public record PowerGroup(String id, boolean sheddable, int rank) { }

    private static final List<PowerGroup> POWER_GROUPS = List.of(
            new PowerGroup("cables", false, 0),
            new PowerGroup("storage", false, 0),
            new PowerGroup("terminals", false, 0),
            new PowerGroup("wireless", false, 0),
            new PowerGroup("logistics", false, 0),
            new PowerGroup("other", false, 0),
            new PowerGroup("harvesters", true, 10),
            new PowerGroup("distributor", true, 20),
            new PowerGroup("charging", true, 30),
            new PowerGroup("export", true, 35),
            new PowerGroup("forge", true, 40),
            new PowerGroup("accelerators", true, 50),
            new PowerGroup("machines", true, 60),
            new PowerGroup("crafters", true, 70)
    );

    /** Sheddable groups in the order the ledger may switch them off (original defaultOrder). */
    public static List<String> defaultPowerOrder() {
        return POWER_GROUPS.stream().filter(PowerGroup::sheddable)
                .sorted(Comparator.comparingInt(PowerGroup::rank))
                .map(PowerGroup::id).toList();
    }

    /** Every group id the ledger accepts from NBT, including non-sheddable ones. */
    public static Set<String> powerGroupIds() {
        Set<String> result = new java.util.LinkedHashSet<>();
        for (PowerGroup group : POWER_GROUPS) result.add(group.id());
        return Set.copyOf(result);
    }

    /** Mirrors SccPowerGrid.groupOf for the classes that exist in this port. */
    public static String powerGroupOf(@Nullable BlockEntity entity) {
        if (entity == null) return "other";
        if (entity instanceof SccCableBlockEntity || entity instanceof SccCableBusBlockEntity) return "cables";
        if (entity instanceof SccStorageConnectorBlockEntity) return "storage";
        if (entity instanceof SccNetworkAntennaBlockEntity
                || entity instanceof SccWirelessTransmitterBlockEntity
                || entity instanceof SccWirelessReceiverBlockEntity) return "wireless";
        if (entity instanceof SccTerminalBlockEntity
                || entity instanceof SccCraftingTerminalBlockEntity
                || entity instanceof CalculatorMonitorBlockEntity
                || entity instanceof StorageMonitorBlockEntity
                || entity instanceof CraftingMonitorBlockEntity
                || entity instanceof SecurityTerminalBlockEntity
                || entity instanceof SccRedstoneEmitterBlockEntity) return "terminals";
        if (entity instanceof SccCalculationCrafterBlockEntity) return "crafters";
        if (entity instanceof JobAcceleratorBlockEntity) return "accelerators";
        if (entity instanceof ProcessingCalculatorBlockEntity
                || entity instanceof BreakingCalculatorBlockEntity) return "machines";
        if (entity instanceof TransferCalculatorBlockEntity
                || entity instanceof InterfaceBlockEntity
                || entity instanceof ConstructorBlockEntity
                || entity instanceof DestructorBlockEntity
                || entity instanceof ItemCollectorBlockEntity
                || entity instanceof SccRequesterBlockEntity) return "logistics";
        return "other";
    }

    // ---------------------------------------------------------------------
    // Network lookups
    // ---------------------------------------------------------------------

    /**
     * Every controller in the network, ordered by position so the "lead"
     * controller (the first one) is deterministic. Cable Bus parts share the
     * bus position and are visited exactly once.
     */
    public static List<CalculatorControllerBlockEntity> controllers(@Nullable SccNetworkView view) {
        if (view == null || view.level() == null) return List.of();
        List<CalculatorControllerBlockEntity> result = new ArrayList<>();
        Set<CalculatorControllerBlockEntity> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (BlockPos pos : view.nodes()) {
            BlockEntity entity = view.level().getBlockEntity(pos);
            addController(entity, result, seen);
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) addController(part, result, seen);
            }
        }
        result.sort(Comparator.comparingLong(controller -> controller.getBlockPos().asLong()));
        return List.copyOf(result);
    }

    private static void addController(@Nullable BlockEntity entity,
                                      List<CalculatorControllerBlockEntity> result,
                                      Set<CalculatorControllerBlockEntity> seen) {
        if (entity instanceof CalculatorControllerBlockEntity controller && seen.add(controller)) {
            result.add(controller);
        }
    }

    /** Original SccSecurity.inReach: 12 blocks and only in loaded chunks. */
    public static boolean inReach(@Nullable ServerPlayer player, @Nullable BlockPos pos) {
        return SccSecurity.inReach(player, pos);
    }

    // ---------------------------------------------------------------------
    // NBT text helpers (original SccNbt)
    // ---------------------------------------------------------------------
    private static final int STRING_LIMIT = 60_000;

    public static void putText(CompoundTag tag, String key, @Nullable String value) {
        String text = value == null ? "" : value;
        if (text.length() < 20_000) {
            tag.putString(key, text);
            return;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= STRING_LIMIT) tag.putString(key, text);
        else tag.putByteArray(key, bytes);
    }

    public static String getText(CompoundTag tag, String key) {
        return tag.contains(key, 7)
                ? new String(tag.getByteArray(key), StandardCharsets.UTF_8)
                : tag.getString(key);
    }

    /** Original OrderTimeouts.clamp: -1 means "never", otherwise at most one week. */
    public static int clampOrderTimeout(int seconds) {
        return OrderTimeouts.clamp(seconds);
    }

    // ---------------------------------------------------------------------
    // Hooks for the subsystems that are not part of this port slice
    // ---------------------------------------------------------------------

    /**
     * Adapter over the component that currently owns the network tier-upgrade
     * job. The Fabric port moved the original controller job into
     * {@link SccTerminalBlockEntity}; installing a controller-owned host later
     * only needs to implement this interface.
     */
    public interface UpgradeHost {
        @Nullable SccTier target();
        int done();
        int total();
        int blocks();
        int of();
        int reached();
        String result();
        long resultAt();
        String priority();
        String waiting();
        int skipped();
        int start(@Nullable SccTier target, @Nullable long[] budget,
                  @Nullable String priority, @Nullable ServerPlayer player);
        void stop(@Nullable ServerPlayer player);
    }

    /** Adapts the terminal-owned upgrade job to the controller's original API. */
    public static UpgradeHost terminalUpgradeHost(SccTerminalBlockEntity terminal) {
        return new TerminalUpgradeHost(terminal);
    }

    private record TerminalUpgradeHost(SccTerminalBlockEntity terminal) implements UpgradeHost {
        @Nullable public SccTier target() { return terminal.upgradeTarget(); }
        public int done() { return terminal.upgradeDone(); }
        public int total() { return terminal.upgradeTotal(); }
        public int blocks() { return terminal.upgradeBlocks(); }
        public int of() { return terminal.upgradeOf(); }
        public int reached() { return terminal.upgradeReached(); }
        public String result() { return terminal.upgradeResult(); }
        public long resultAt() { return terminal.upgradeResultAt(); }
        public String priority() { return terminal.upgradePriority(); }
        public String waiting() { return terminal.upgradeActive() ? "terminal" : ""; }
        public int skipped() { return 0; }
        public int start(@Nullable SccTier target, @Nullable long[] budget,
                         @Nullable String priority, @Nullable ServerPlayer player) {
            return terminal.startUpgrade(target, budget, priority, player);
        }
        public void stop(@Nullable ServerPlayer player) { terminal.stopUpgrade(player); }
    }

    /**
     * Delegation surface for the controller subsystems.
     *
     * <p>{@link DefaultHooks} now drives the ported {@link StandingOrders},
     * {@link StockWatch}, {@link StockHistory} and {@link RecipeRules}. Only the
     * pieces that still lack a source API stay guarded: the factory log and
     * auto-compress are no-ops, asleep areas have no source in
     * {@link SccNetworkView} yet, and the material planner is an order-book
     * request. A later integration can replace any of them through
     * {@link #setHooks(ControllerHooks)}.</p>
     */
    public interface ControllerHooks {
        /** Ticked every 40 ticks; return true when the order payload changed. */
        default boolean tickOrders(CalculatorControllerBlockEntity controller, SccNetworkView view, long gameTime) {
            return false;
        }

        /** Applies an encoded standing-order rule; returns an error code or null on success. */
        @Nullable
        default String applyRule(CalculatorControllerBlockEntity controller, String encodedRule) {
            return "unavailable";
        }

        /** Records that a rule was planned; the original published the updated rules. */
        default void rulePlanned(CalculatorControllerBlockEntity controller, String encodedRule, long gameTime) { }

        /** Applies a recipe rule edit; returns an error code or null on success. */
        @Nullable
        default String applyRecipeRule(CalculatorControllerBlockEntity controller, String key, String playerName) {
            return "unavailable";
        }

        /** Imports another player's recipe rules; -1 when the import was already done. */
        default int importRecipeRules(CalculatorControllerBlockEntity controller, java.util.UUID player,
                                      String data, String by) {
            return -1;
        }

        /** Ticked every second; return true when persisted state changed. */
        default boolean tickStockWatch(CalculatorControllerBlockEntity controller, SccNetworkView view) {
            return false;
        }

        default void tickStockHistory(CalculatorControllerBlockEntity controller, SccNetworkView view) { }

        default void tickFactoryLog(CalculatorControllerBlockEntity controller, SccNetworkView view) { }

        /** Auto-compress mode configured on the network, or 0. */
        default int compressMode(SccNetworkView view) {
            return 0;
        }

        default void tickAutoCompress(CalculatorControllerBlockEntity controller, SccNetworkView view, int mode) { }

        /** Encoded AsleepAreas payload for the network, or an empty string. */
        default String asleepAreas(SccNetworkView view) {
            return "";
        }

        /** Items already ordered or being built for one key on this network. */
        default long comingOf(SccNetworkView view, StackKey key) {
            return 0L;
        }

        default boolean buildingAny(SccNetworkView view, StackKey key) {
            return false;
        }

        /** Original FuelOrders.request; false when no material planner is available. */
        default boolean requestStones(Level level, BlockPos pos, SccNetworkView view,
                                      StackKey stone, int amount, int priority) {
            return requestOrder(level, pos, view, stone, amount, priority);
        }

        /** Requests a craft/order for one key; the default hook writes the order book. */
        default boolean requestOrder(Level level, BlockPos pos, SccNetworkView view,
                                     StackKey key, int amount, int priority) {
            return false;
        }

        /** Component owning the upgrade job, or null to fall back to the network terminal. */
        @Nullable
        default UpgradeHost upgradeHost(CalculatorControllerBlockEntity controller) {
            return null;
        }

        default void spark(Level level, BlockPos pos) { }

        default void notice(ServerPlayer player, Component message, boolean warning) {
            player.displayClientMessage(message, !warning);
        }
    }

    /** Default wiring: the ported subsystems, with guarded no-ops for the rest. */
    private static final class DefaultHooks implements ControllerHooks {
        @Override
        public boolean tickOrders(CalculatorControllerBlockEntity controller, SccNetworkView view, long gameTime) {
            return controller.orders().tick(controller, view, gameTime);
        }

        @Override
        @Nullable
        public String applyRule(CalculatorControllerBlockEntity controller, String encodedRule) {
            return controller.orders().apply(encodedRule);
        }

        @Override
        public void rulePlanned(CalculatorControllerBlockEntity controller, String encodedRule, long gameTime) {
            controller.orders().planned(controller, encodedRule, gameTime);
        }

        @Override
        @Nullable
        public String applyRecipeRule(CalculatorControllerBlockEntity controller, String key, String playerName) {
            return controller.recipeRules().apply(key, playerName, System.currentTimeMillis());
        }

        @Override
        public int importRecipeRules(CalculatorControllerBlockEntity controller, java.util.UUID player,
                                     String data, String by) {
            return controller.recipeRules().importFrom(player, data, by, System.currentTimeMillis());
        }

        @Override
        public boolean tickStockWatch(CalculatorControllerBlockEntity controller, SccNetworkView view) {
            return controller.getLevel() != null && controller.stockWatch().tick(controller.getLevel(), view);
        }

        @Override
        public void tickStockHistory(CalculatorControllerBlockEntity controller, SccNetworkView view) {
            StockHistory.tick(controller, view);
        }

        @Override
        public String asleepAreas(SccNetworkView view) {
            return AsleepAreas.encode(asleepSource.apply(view));
        }

        @Override
        public boolean requestOrder(Level level, BlockPos pos, SccNetworkView view,
                                    StackKey key, int amount, int priority) {
            if (level == null || pos == null || key == null || amount <= 0) return false;
            CalculatorControllerBlockEntity controller = CalculatorControllerBlockEntity.findAt(level, pos);
            if (controller == null) return false;
            String name = key.display().getHoverName().getString();
            if (name.length() > OrderBook.MAX_NAME) name = name.substring(0, OrderBook.MAX_NAME);
            String id = controller.orderBook().put("", name, true,
                    List.of(new OrderBook.Line(key.encode(), Math.min(OrderBook.MAX_AMOUNT, amount))));
            if (id == null) return false;
            controller.setChanged();
            return true;
        }
    }
}
