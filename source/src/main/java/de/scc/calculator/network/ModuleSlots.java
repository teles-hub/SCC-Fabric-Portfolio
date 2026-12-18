package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Virtual module slots shared by machines, the network antenna and terminals.
 *
 * <p>Ported from the original {@code ModuleSlots} contract. The original order
 * path goes through {@code FuelOrders}; the Fabric port has no such planner, so
 * an order becomes a top-up list in the terminal's own {@link OrderBook} and the
 * existing auto-reserve/crafting scheduler takes it from there. Everything else
 * (candidate filtering, room calculation, storage-first installation, waiting
 * installs) follows the original.</p>
 */
public final class ModuleSlots {
    public static final int CLICK = 0;
    public static final int CLICK_ORDER = 1;
    public static final int CLICK_REMOVE = 2;
    private static final long WAIT_MS = 3_600_000L;
    private static final Map<Spot, Waiting> WAITING = new HashMap<>();

    private ModuleSlots() {
    }

    public interface Host {
        @Nullable SccNetworkView network();

        List<Item> moduleCandidates(int slot);

        boolean moduleEmpty(int slot);

        boolean moduleInsert(int slot, ItemStack stack, boolean simulate);

        default boolean moduleAdd(int slot, ItemStack stack, boolean simulate) {
            return moduleInsert(slot, stack, simulate);
        }

        /** Removes one module and returns exactly what was removed. */
        default ItemStack moduleRemove(int slot) {
            return ItemStack.EMPTY;
        }

        default ItemStack moduleCopy(int slot) {
            return ItemStack.EMPTY;
        }

        default int moduleRoom(int slot, Item item) {
            if (item == null) return 0;
            ItemStack stack = new ItemStack(item);
            return !moduleInsert(slot, stack, true) && !moduleAdd(slot, stack, true) ? 0 : 1;
        }

        default int moduleRoomFor(int slot, ItemStack stack) {
            if (stack == null || stack.isEmpty()) return 0;
            if (stack.getComponentsPatch().isEmpty()) return moduleRoom(slot, stack.getItem());
            ItemStack single = stack.copyWithCount(1);
            return !moduleInsert(slot, single, true) && !moduleAdd(slot, single, true) ? 0 : 1;
        }
    }

    public interface Menu {
        BlockPos moduleHostPos();

        /** Maps a menu slot index (negative indices are virtual slots) to a host slot. */
        int moduleSlotOf(int index);

        /**
         * Host type this menu belongs to. A Cable Bus can carry several module
         * hosts at one position, so the menu states which one it means.
         */
        default Class<?> moduleHostType() {
            return null;
        }
    }

    @Nullable
    public static Host host(@Nullable Level level, AbstractContainerMenu menu) {
        if (level == null || !(menu instanceof Menu moduleMenu)) return null;
        BlockPos pos = moduleMenu.moduleHostPos();
        if (pos == null) return null;
        List<Host> hosts = hosts(level, pos);
        Class<?> preferred = moduleMenu.moduleHostType();
        if (preferred != null) {
            for (Host host : hosts) {
                if (preferred.isInstance(host)) return host;
            }
        }
        return hosts.isEmpty() ? null : hosts.get(0);
    }

    /**
     * Every module host at a position. A Cable Bus hosts its parts at the bus
     * position, so the world BlockEntity alone is not enough: the configured
     * part (remembered by the bus) comes first, then the remaining parts.
     */
    public static List<Host> hosts(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null) return List.of();
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return List.of();
        List<Host> result = new ArrayList<>(2);
        if (entity instanceof Host host) {
            result.add(host);
            return List.copyOf(result);
        }
        if (entity instanceof SccCableBusBlockEntity bus) {
            Direction side = bus.lastMenuSide();
            if (side != null && bus.part(side) instanceof Host host) result.add(host);
            for (BlockEntity part : bus.parts()) {
                if (part instanceof Host host && !result.contains(host)) result.add(host);
            }
        }
        return List.copyOf(result);
    }

    public static List<StackKey> candidateKeys(Host host, int slot) {
        if (host == null) return List.of();
        List<Item> items;
        try {
            items = host.moduleCandidates(slot);
        } catch (RuntimeException failure) {
            return List.of();
        }
        if (items == null || items.isEmpty()) return List.of();
        LinkedHashSet<StackKey> keys = new LinkedHashSet<>();
        for (Item item : items) {
            if (item == null) continue;
            StackKey key = StackKey.of(new ItemStack(item));
            if (key != null) keys.add(key);
        }
        return List.copyOf(keys);
    }

    public static List<StackKey> candidateKeys(@Nullable Level level, AbstractContainerMenu menu, int index) {
        Host host = host(level, menu);
        if (host == null || !(menu instanceof Menu moduleMenu)) return List.of();
        int slot = moduleMenu.moduleSlotOf(index);
        if (slot < 0) return List.of();
        Slot realSlot = index >= 0 && index < menu.slots.size() ? menu.slots.get(index) : null;
        if (realSlot != null && realSlot.hasItem()) return List.of();
        if (index < 0 && !host.moduleEmpty(slot)) return List.of();
        List<StackKey> result = new ArrayList<>();
        for (StackKey key : candidateKeys(host, slot)) {
            ItemStack stack = key.stack(1);
            if ((realSlot == null || realSlot.mayPlace(stack)) && host.moduleInsert(slot, stack, true)) {
                result.add(key);
            }
        }
        return result;
    }

    public static int room(Host host, int slot, @Nullable StackKey key) {
        if (host == null || key == null || !candidateKeys(host, slot).contains(key)) return 0;
        return Math.max(0, host.moduleRoomFor(slot, key.stack(1)));
    }

    public static int room(@Nullable Level level, AbstractContainerMenu menu, int index, @Nullable StackKey key) {
        Host host = host(level, menu);
        if (host == null || key == null || !(menu instanceof Menu moduleMenu)) return 0;
        int slot = moduleMenu.moduleSlotOf(index);
        Slot realSlot = index >= 0 && index < menu.slots.size() ? menu.slots.get(index) : null;
        return realSlot != null && !realSlot.mayPlace(key.stack(1)) ? 0 : room(host, slot, key);
    }

    /** Server entry point for a virtual-slot click payload. */
    public static void click(ServerPlayer player, int containerId, int index, String encoded, int how, int count) {
        if (player == null) return;
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null || menu.containerId != containerId || !menu.stillValid(player)) return;
        Host host = host(player.level(), menu);
        if (host == null || !(menu instanceof Menu moduleMenu)) return;
        int slot = moduleMenu.moduleSlotOf(index);
        BlockPos hostPos = moduleMenu.moduleHostPos();
        if (slot < 0 || hostPos == null) return;

        if (how == CLICK_REMOVE) {
            remove(player, host, slot);
            return;
        }

        StackKey key = pick(candidateKeys(player.level(), menu, index), encoded);
        if (key == null) return;
        SccNetworkView network = host.network();
        boolean connected = network != null
                && (!network.storages().isEmpty() || !network.terminals().isEmpty());
        // Original ModuleSlots.click: a connected network requires BUILD before
        // anything is installed, and ORDER before the rest is ordered.
        if (connected && !SccSecurity.check(player, network, SccSecurity.Right.BUILD)) return;
        int room = room(host, slot, key);
        if (room <= 0) return;
        int wanted = count == 0 ? room : Math.max(1, Math.min(count, room));
        int installed = installMany(player, host, slot, key, wanted);
        if (installed >= wanted) {
            forget(player.level(), hostPos, slot);
        } else if (waiting(player.level(), hostPos, slot, key)) {
            say(player, "scc.msg.module.waiting", key.display().getHoverName());
        } else if (connected) {
            if (SccSecurity.check(player, network, SccSecurity.Right.ORDER)) {
                order(player, player.level(), hostPos, network, slot, key, wanted - installed);
            }
        } else {
            // No network: installs from the player inventory still work, ordering does not.
            say(player, "scc.msg.moduleslot.nonetwork", key.display().getHoverName());
        }
    }

    /** Server entry point for an explicit order amount chosen in the client dialog. */
    public static void ordered(ServerPlayer player, int containerId, int index, String encoded, int amount) {
        if (player == null) return;
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null || menu.containerId != containerId || !menu.stillValid(player)) return;
        Host host = host(player.level(), menu);
        if (host == null || !(menu instanceof Menu moduleMenu)) return;
        int slot = moduleMenu.moduleSlotOf(index);
        BlockPos hostPos = moduleMenu.moduleHostPos();
        StackKey key = pick(candidateKeys(player.level(), menu, index), encoded);
        if (slot < 0 || hostPos == null || key == null) return;
        SccNetworkView network = host.network();
        if (!SccSecurity.check(player, network, SccSecurity.Right.ORDER)) return;
        int room = room(host, slot, key);
        if (room <= 0) return;
        order(player, player.level(), hostPos, network, slot, key,
                Math.max(1, Math.min(amount, room)));
    }

    @Nullable
    private static StackKey pick(List<StackKey> candidates, @Nullable String encoded) {
        if (encoded == null || encoded.isEmpty()) return null;
        for (StackKey key : candidates) {
            if (key.encode().equals(encoded)) return key;
        }
        return null;
    }

    public static int installMany(@Nullable Player player, Host host, int slot, StackKey key, int limit) {
        if (host == null || key == null || limit <= 0) return 0;
        int fromStorage = 0;
        int fromPlayer = 0;
        for (int moved = 0; moved < limit; moved++) {
            int source = installOne(player, host, slot, key);
            if (source == 0) break;
            if (source == 1) fromStorage++;
            else fromPlayer++;
        }
        int total = fromStorage + fromPlayer;
        if (total > 0 && player != null) {
            Component message = total == 1
                    ? Component.translatable(fromStorage == 1
                            ? "scc.msg.module.added.storage" : "scc.msg.module.added",
                            key.display().getHoverName())
                    : Component.translatable(fromPlayer == 0
                            ? "scc.msg.moduleslot.added.many.storage" : "scc.msg.moduleslot.added.many",
                            total, key.display().getHoverName());
            say(player, message);
        }
        return total;
    }

    /** 1 = from network storage, 2 = from the player (or creative), 0 = nothing installed. */
    private static int installOne(@Nullable Player player, Host host, int slot, StackKey key) {
        ItemStack stack = key.stack(1);
        boolean adding = !host.moduleInsert(slot, stack, true);
        if (adding && !host.moduleAdd(slot, stack, true)) return 0;
        SccNetworkView network = host.network();
        ItemStack taken = network != null && !network.storages().isEmpty()
                ? network.extract(key, stack, 1, false) : ItemStack.EMPTY;
        boolean fromStorage = !taken.isEmpty();
        if (!fromStorage && player != null && !player.getAbilities().instabuild) {
            int inventorySlot = findInInventory(player, key);
            if (inventorySlot >= 0) taken = player.getInventory().removeItem(inventorySlot, 1);
        }
        if (taken.isEmpty() && player != null && player.getAbilities().instabuild) {
            taken = stack.copy();
        }
        if (taken.isEmpty()) return 0;
        boolean inserted = adding
                ? host.moduleAdd(slot, taken.copyWithCount(1), false)
                : host.moduleInsert(slot, taken.copyWithCount(1), false);
        if (!inserted) {
            giveBack(player, host, taken);
            return 0;
        }
        return fromStorage ? 1 : 2;
    }

    private static int findInInventory(Player player, StackKey key) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && key.matches(stack)) return slot;
        }
        return -1;
    }

    private static void giveBack(@Nullable Player player, Host host, ItemStack stack) {
        if (stack.isEmpty()) return;
        SccNetworkView network = host.network();
        ItemStack remaining = network == null ? stack : network.insert(stack, false);
        if (remaining.isEmpty()) return;
        if (player != null) {
            if (!player.getInventory().add(remaining)) player.drop(remaining, false);
        }
    }

    private static void remove(Player player, Host host, int slot) {
        ItemStack removed = host.moduleRemove(slot);
        if (removed.isEmpty()) return;
        SccNetworkView network = host.network();
        ItemStack remaining = network == null ? removed : network.insert(removed, false);
        boolean toStorage = network != null && remaining.isEmpty();
        if (!remaining.isEmpty() && !player.getInventory().add(remaining)) {
            player.drop(remaining, false);
            toStorage = false;
        }
        say(player, Component.translatable(toStorage
                ? "scc.msg.module.removed.storage" : "scc.msg.module.removed",
                removed.getHoverName()));
    }

    private static void order(ServerPlayer player, Level level, BlockPos hostPos,
                              @Nullable SccNetworkView network, int slot, StackKey key, int amount) {
        if (network == null || amount <= 0) return;
        SccTerminalBlockEntity terminal = terminalOf(level, network);
        if (terminal == null) {
            say(player, "scc.msg.module.noterminal", key.display().getHoverName());
            return;
        }
        String name = key.display().getHoverName().getString();
        if (name.length() > OrderBook.MAX_NAME) name = name.substring(0, OrderBook.MAX_NAME);
        String id = terminal.orderBook().put("", name, true,
                List.of(new OrderBook.Line(key.encode(), amount)), player.getUUID().toString());
        if (id == null) {
            say(player, "scc.msg.module.cantbuild", key.display().getHoverName());
            return;
        }
        terminal.setChanged();
        expect(level, hostPos, slot, key, amount);
        say(player, Component.translatable("scc.msg.module.ordered", key.display().getHoverName()));
    }

    @Nullable
    private static SccTerminalBlockEntity terminalOf(Level level, SccNetworkView network) {
        for (BlockPos pos : network.terminals()) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SccTerminalBlockEntity terminal) return terminal;
            // A terminal hosted in a Cable Bus is not the world BlockEntity.
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (part instanceof SccTerminalBlockEntity terminal) return terminal;
                }
            }
        }
        return null;
    }

    public static void expect(Level level, BlockPos pos, int slot, StackKey key, int amount) {
        if (level == null || pos == null || key == null) return;
        WAITING.put(new Spot(level.dimension().location().toString(), pos.immutable(), slot),
                new Waiting(key, System.currentTimeMillis(), Math.max(1, amount)));
    }

    public static boolean waiting(Level level, BlockPos pos, int slot, StackKey key) {
        Waiting waiting = WAITING.get(spot(level, pos, slot));
        return waiting != null && waiting.key().equals(key)
                && System.currentTimeMillis() - waiting.since() < WAIT_MS;
    }

    public static boolean isWaiting(Level level, BlockPos pos, int slot) {
        Waiting waiting = WAITING.get(spot(level, pos, slot));
        return waiting != null && System.currentTimeMillis() - waiting.since() < WAIT_MS;
    }

    public static int waitingLeft(Level level, BlockPos pos, int slot) {
        Waiting waiting = WAITING.get(spot(level, pos, slot));
        return waiting != null && System.currentTimeMillis() - waiting.since() < WAIT_MS
                ? waiting.left() : 0;
    }

    private static void forget(Level level, BlockPos pos, int slot) {
        WAITING.remove(spot(level, pos, slot));
    }

    private static Spot spot(Level level, BlockPos pos, int slot) {
        return new Spot(level.dimension().location().toString(), pos, slot);
    }

    /**
     * Completes waiting installs from the network once the ordered items arrive.
     * Called by the host's server ticker, so no global tick hook is needed.
     */
    public static void tickHost(Level level, BlockPos pos) {
        if (level == null || pos == null || level.isClientSide || WAITING.isEmpty()) return;
        if (level.getGameTime() % 20L != 0L) return;
        List<Host> hosts = hosts(level, pos);
        List<Spot> expired = new ArrayList<>();
        for (Map.Entry<Spot, Waiting> entry : WAITING.entrySet()) {
            Spot spot = entry.getKey();
            Waiting waiting = entry.getValue();
            // Expire first: a removed machine no longer ticks, so its entry must not wait for forgetAll.
            if (System.currentTimeMillis() - waiting.since() >= WAIT_MS) {
                expired.add(spot);
                continue;
            }
            if (!spot.pos().equals(pos) || !spot.dimension().equals(level.dimension().location().toString())) continue;
            for (Host host : hosts) {
                int room = room(host, spot.slot(), waiting.key());
                if (room <= 0) continue;
                int moved = installMany(null, host, spot.slot(), waiting.key(), Math.min(room, waiting.left()));
                if (moved >= waiting.left()) expired.add(spot);
                else if (moved > 0) entry.setValue(new Waiting(waiting.key(), waiting.since(), waiting.left() - moved));
                break;
            }
        }
        for (Spot spot : expired) WAITING.remove(spot);
    }

    /** Drops every waiting entry (used when a world unloads). */
    public static void forgetAll() {
        WAITING.clear();
    }

    private static void say(Player player, String key, Object... arguments) {
        if (player == null) return;
        player.displayClientMessage(Component.translatable(key, arguments), true);
    }

    private static void say(Player player, Component message) {
        if (player != null) player.displayClientMessage(message, true);
    }

    private record Spot(String dimension, BlockPos pos, int slot) { }

    private record Waiting(StackKey key, long since, int left) { }
}
