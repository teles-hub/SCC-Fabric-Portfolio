package de.scc.calculator.network;

import de.scc.calculator.compat.accessories.SccAccessoriesCompat;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformNetwork;
import de.scc.calculator.platform.PlatformUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Wireless terminal address handling and guarded remote access.
 * Remote endpoint lookup is deliberately limited to already-loaded chunks.
 */
public final class WirelessAccess {
    private static final String TAG_POS = "scc_antenna";
    private static final String TAG_DIM = "scc_dim";

    private WirelessAccess() { }

    public static void link(ItemStack stack, BlockPos pos, ResourceKey<Level> dimension) {
        if (stack == null || stack.isEmpty() || pos == null || dimension == null) return;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putLong(TAG_POS, pos.asLong());
        tag.putString(TAG_DIM, dimension.location().toString());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static void unlink(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.remove(TAG_POS);
        tag.remove(TAG_DIM);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Nullable public static BlockPos linkedPos(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_POS) ? BlockPos.of(tag.getLong(TAG_POS)) : null;
    }

    @Nullable public static ResourceKey<Level> linkedDim(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains(TAG_DIM)) return null;
        ResourceLocation id = ResourceLocation.tryParse(tag.getString(TAG_DIM));
        return id == null ? null : WirelessLink.dimFromName(id.toString());
    }

    @Nullable public static String linkedDimName(ItemStack stack) {
        ResourceKey<Level> dimension = linkedDim(stack);
        return dimension == null ? null : dimension.location().toString();
    }

    public static ItemStack findTerminal(Player player) {
        ItemStack crafting = findTerminal(player, true);
        return crafting.isEmpty() ? findTerminal(player, false) : crafting;
    }

    public static ItemStack findTerminal(Player player, boolean crafting) {
        return find(player, stack -> stack.getItem() instanceof WirelessTerminalItem terminal
                && terminal.crafting() == crafting);
    }

    public static ItemStack find(Player player, Predicate<ItemStack> predicate) {
        if (player == null || predicate == null) return ItemStack.EMPTY;
        Predicate<ItemStack> effective =
                stack -> (matches(stack, true) || matches(stack, false)) && predicate.test(stack);
        ItemStack main = player.getMainHandItem();
        if (effective.test(main)) return main;
        ItemStack off = player.getOffhandItem();
        if (effective.test(off)) return off;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (effective.test(stack)) return stack;
        }
        // Accessories is optional at the mod boundary but is shipped by Cobbleverse 1.8.0.
        // Isolate API linkage in SccAccessoriesCompat so SCC still loads without Accessories.
        if (PlatformUtils.isModLoaded("accessories")) {
            return SccAccessoriesCompat.findEquipped(player, effective);
        }
        return ItemStack.EMPTY;
    }

    public static ItemStack findAny(Player player) {
        ItemStack crafting = findTerminal(player, true);
        return !crafting.isEmpty() ? crafting : findTerminal(player, false);
    }

    private static boolean matches(ItemStack stack, boolean crafting) {
        return !stack.isEmpty() && stack.getItem() instanceof WirelessTerminalItem terminal
                && terminal.crafting() == crafting && linkedPos(stack) != null;
    }

    public static boolean hasLinkedTerminal(Player player, BlockPos pos, ResourceKey<Level> dimension) {
        if (player == null || pos == null || dimension == null) return false;
        return !find(player, stack -> stack.getItem() instanceof WirelessTerminalItem
                && pos.equals(linkedPos(stack)) && dimension.equals(linkedDim(stack))).isEmpty();
    }

    public static boolean keepsWindowOpen(Player player, ItemStack stack,
                                           @Nullable BlockPos pos, @Nullable ResourceKey<Level> dimension) {
        if (pos == null || dimension == null || stack == null || stack.isEmpty()
                || !(stack.getItem() instanceof WirelessTerminalItem)
                || !pos.equals(linkedPos(stack)) || !dimension.equals(linkedDim(stack))) return false;
        return find(player, candidate -> candidate != stack
                && candidate.getItem() instanceof WirelessTerminalItem
                && pos.equals(linkedPos(candidate)) && dimension.equals(linkedDim(candidate))).isEmpty();
    }

    public static boolean refuseOwnTerminal(Player player, ItemStack stack,
                                            @Nullable BlockPos pos, @Nullable ResourceKey<Level> dimension) {
        if (!keepsWindowOpen(player, stack, pos, dimension)) return false;
        SccNotices.say(player, Component.translatable("scc.msg.wireless.inuse"));
        return true;
    }

    @Nullable public static SccNetworkAntennaBlockEntity antenna(Player player, ItemStack stack) {
        return antenna(player, stack, false);
    }

    /**
     * Resolves the antenna stored on a linked item.
     *
     * <p>Only an explicit user action (opening the portable terminal) may load
     * the linked chunk. Read-only checks such as {@code stillValid} must never
     * force-load chunks, so they keep using the default overload.</p>
     */
    @Nullable public static SccNetworkAntennaBlockEntity antenna(Player player, ItemStack stack,
                                                                 boolean loadChunk) {
        BlockPos pos = linkedPos(stack);
        ResourceKey<Level> dimension = linkedDim(stack);
        if (pos == null || dimension == null || player.getServer() == null) return null;
        ServerLevel target = player.getServer().getLevel(dimension);
        if (target == null) return null;
        if (!target.hasChunkAt(pos)) {
            if (!loadChunk) return null;
            target.getChunkAt(pos);
        }
        return target.getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna ? antenna : null;
    }

    public static boolean inRange(Player player, SccNetworkAntennaBlockEntity antenna,
                                  ResourceKey<Level> antennaDimension) {
        if (antenna == null || antenna.getLevel() == null
                || !antenna.getLevel().dimension().equals(antennaDimension)) return false;
        if (antenna.dimensional()) return true;
        if (!player.level().dimension().equals(antennaDimension)) return false;
        if (antenna.infinite()) return true;
        BlockPos antennaPos = antenna.getBlockPos();
        double range = antenna.range();
        return player.distanceToSqr(antennaPos.getX() + 0.5D, antennaPos.getY() + 0.5D,
                antennaPos.getZ() + 0.5D) <= range * range;
    }

    /** Antenna configuration follows the original TAKE ACL (NetworkAntennaMenu). */
    public static boolean canConfigure(Player player, SccNetworkAntennaBlockEntity antenna) {
        if (player == null || antenna == null) return false;
        if (player.hasPermissions(2)) return true;
        if (antenna.getLevel() instanceof ServerLevel server) {
            return SccSecurity.may(player, SccNetworkCache.view(server, antenna.getBlockPos()),
                    SccSecurity.Right.TAKE);
        }
        return antenna.placedBy() != null && player.getUUID().equals(antenna.placedBy());
    }

    /** Transmitter configuration follows the original wireless TAKE ACL. */
    public static boolean canConfigure(Player player, SccWirelessTransmitterBlockEntity transmitter) {
        if (player == null || transmitter == null) return false;
        if (player.hasPermissions(2)) return true;
        if (transmitter.getLevel() instanceof ServerLevel server) {
            return SccSecurity.may(player, SccNetworkCache.view(server, transmitter.getBlockPos()),
                    SccSecurity.Right.TAKE);
        }
        return transmitter.owner() != null && player.getUUID().equals(transmitter.owner());
    }

    /** Receiver configuration follows the original wireless TAKE ACL. */
    public static boolean canConfigure(Player player, SccWirelessReceiverBlockEntity receiver) {
        if (player == null || receiver == null) return false;
        if (player.hasPermissions(2)) return true;
        if (receiver.getLevel() instanceof ServerLevel server) {
            return SccSecurity.may(player, SccNetworkCache.view(server, receiver.getBlockPos()),
                    SccSecurity.Right.TAKE);
        }
        return receiver.owner() != null && player.getUUID().equals(receiver.owner());
    }

    public static boolean ownerCanAccess(ServerPlayer player, BlockPos pos, ResourceKey<Level> dimension) {
        if (player == null || pos == null || dimension == null || player.getServer() == null) return false;
        ServerLevel target = player.getServer().getLevel(dimension);
        if (target == null || !target.hasChunkAt(pos)
                || !(target.getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity)) return false;
        return SccSecurity.may(player, SccNetworkCache.view(target, pos), SccSecurity.Right.TAKE);
    }

    /** Wireless access uses the original SccSecurity TAKE ACL instead of owner-only. */
    public static boolean allowsAccess(ServerPlayer player, BlockPos pos, ResourceKey<Level> dimension) {
        if (!hasLinkedTerminal(player, pos, dimension) || player.getServer() == null) return false;
        ServerLevel target = player.getServer().getLevel(dimension);
        if (target == null || !target.hasChunkAt(pos)
                || !(target.getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna)) return false;
        return inRange(player, antenna, dimension)
                && SccSecurity.may(player, SccNetworkCache.view(target, pos), SccSecurity.Right.TAKE);
    }

    public static ServerLevel networkLevel(ServerPlayer player, BlockPos pos) {
        if (player.containerMenu instanceof SccTerminalView menu && menu.wireless()) {
            if (!pos.equals(menu.pos())) return player.serverLevel();
            if (menu.remoteDimension() == null || player.getServer() == null) return null;
            return player.getServer().getLevel(menu.remoteDimension());
        }
        return player.serverLevel();
    }

    public static boolean activeSession(ServerPlayer player, BlockPos pos, ServerLevel level) {
        return player.containerMenu instanceof SccTerminalView menu
                && menu.wireless() && menu.pos().equals(pos)
                && menu.remoteDimension() != null && menu.remoteDimension().equals(level.dimension());
    }

    public static boolean allowsAccess(ServerPlayer player, BlockPos pos, ServerLevel level) {
        return allowsAccess(player, pos, level.dimension());
    }

    public static boolean open(ServerPlayer player, ItemStack stack) {
        boolean crafting = stack != null && stack.getItem() instanceof WirelessTerminalItem terminal && terminal.crafting();
        boolean opened = open(player, stack, crafting);
        if (opened) WirelessPose.set(player, crafting);
        return opened;
    }

    /** Fecha uma sessão remota de tipo diferente antes de abrir o terminal solicitado. */
    public static void closeMismatchedWirelessSession(ServerPlayer player, boolean crafting) {
        if (player.containerMenu instanceof SccTerminalMenu menu && menu.wireless()
                && menu.wirelessCrafting() != crafting) {
            player.doCloseContainer();
        }
        if (player.containerMenu instanceof SccCraftingTerminalMenu menu && menu.wireless()
                && menu.wirelessCrafting() != crafting) {
            player.doCloseContainer();
        }
    }

    public static boolean open(ServerPlayer player, ItemStack stack, boolean crafting) {
        closeMismatchedWirelessSession(player, crafting);
        BlockPos pos = linkedPos(stack);
        ResourceKey<Level> dimension = linkedDim(stack);
        if (pos == null || dimension == null) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.unlinked"));
            return false;
        }
        // Opening a portable terminal is an explicit request for the linked
        // antenna; unlike passive validation it may load that single chunk.
        SccNetworkAntennaBlockEntity antenna = antenna(player, stack, true);
        if (antenna == null) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.noantenna"));
            return false;
        }
        if (!inRange(player, antenna, dimension)) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.outofrange", antenna.range()));
            return false;
        }
        if (!allowsAccess(player, pos, dimension)) {
            player.displayClientMessage(Component.translatable("scc.msg.wireless.permission"), true);
            return false;
        }
        if (player.containerMenu instanceof SccTerminalMenu current && current.wireless()
                && current.wirelessCrafting() == crafting
                && pos.equals(current.pos()) && dimension.equals(current.remoteDimension())) return true;

        antenna.refresh();
        int layoutRows = crafting ? SccTerminalLayouts.craftingRowsOf(player)
                : SccTerminalLayouts.rowsOf(player);
        int layoutCols = crafting ? SccTerminalLayouts.craftingColsOf(player)
                : SccTerminalLayouts.colsOf(player);
        TerminalMenuOpenData data = new TerminalMenuOpenData(pos, dimension, true, crafting)
                .withLayout(layoutRows, layoutCols);
        if (crafting) {
            PlatformMenuHelper.openExtendedMenu(player,
                    new SimpleMenuProvider((id, inventory, user) ->
                            new SccCraftingTerminalMenu(id, inventory, data),
                            Component.translatable("scc.gui.crafting_terminal.title")), data);
        } else {
            PlatformMenuHelper.openExtendedMenu(player,
                    new SimpleMenuProvider((id, inventory, user) ->
                            new SccTerminalMenu(id, inventory, data),
                            Component.translatable("scc.gui.terminal.title")), data);
        }
        // The original awards this when the terminal is bound on the antenna;
        // binding is a menu action outside this file, so opening the bound
        // terminal is the closest reachable point here.
        SccAdvancements.wirelessBound(player);
        return true;
    }

    public static boolean openFromInventory(ServerPlayer player) {
        ItemStack terminal = findTerminal(player);
        if (terminal.isEmpty()) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.none"));
            return false;
        }
        return open(player, terminal);
    }

    /** Original {@code openFromInventory(player, crafting)}: prefer the requested terminal kind. */
    public static void openFromInventory(ServerPlayer player, boolean crafting) {
        ItemStack terminal = findTerminal(player, crafting);
        if (terminal.isEmpty()) {
            terminal = findAny(player);
        }

        if (terminal.isEmpty()) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.none"));
        } else {
            boolean isCrafting = terminal.getItem() instanceof WirelessTerminalItem item && item.crafting();
            open(player, terminal, isCrafting);
        }
    }

    public static boolean stillValid(Player player, BlockPos pos,
                                      @Nullable ResourceKey<Level> dimension, boolean crafting) {
        if (!(player instanceof ServerPlayer serverPlayer) || dimension == null) return false;
        if (!(serverPlayer.containerMenu instanceof SccTerminalView menu)
                || !menu.wireless() || menu.wirelessCrafting() != crafting
                || !pos.equals(menu.pos()) || !dimension.equals(menu.remoteDimension())) {
            return false;
        }
        ItemStack matching = findTerminal(serverPlayer, crafting);
        if (matching.isEmpty() || !pos.equals(linkedPos(matching))
                || !dimension.equals(linkedDim(matching))) return false;
        return allowsAccess(serverPlayer, pos, dimension);
    }

    private static final int STOCK_MIN_TICKS = 4;
    private static final Map<UUID, Long> STOCK_LAST = new HashMap<>();

    /** Original {@code WirelessAccess.pickFromNetwork} with the default hotbar options. */
    public static void pickFromNetwork(ServerPlayer player, int itemId, boolean fullStack, boolean order) {
        pickFromNetwork(player, itemId, fullStack, order, 0, true);
    }

    /**
     * Original {@code WirelessAccess.pickFromNetwork}: pulls the picked item from
     * the linked wireless network into the hotbar, or opens the terminal when it
     * is not in stock and {@code order} is set.
     */
    public static void pickFromNetwork(ServerPlayer player, int itemId, boolean fullStack,
                                       boolean order, int locked, boolean keepTools) {
        Item item = BuiltInRegistries.ITEM.byId(itemId);
        if (player == null || item == null || item == Items.AIR) return;
        StackKey key = StackKey.of(item);
        ItemStack terminal = findAny(player);
        if (terminal.isEmpty()) return;
        ResourceKey<Level> dimension = linkedDim(terminal);
        SccNetworkAntennaBlockEntity antenna = antenna(player, terminal);
        if (antenna == null || dimension == null || antenna.getLevel() == null
                || !inRange(player, antenna, dimension)) return;
        int amount = fullStack ? item.getDefaultInstance().getMaxStackSize() : 1;
        SccNetworkView view = SccNetworkCache.view(antenna.getLevel(), antenna.getBlockPos());
        if (!SccSecurity.check(player, view, SccSecurity.Right.TAKE)) return;
        ItemStack taken = view.extractFree(key, key.display(), amount, false);
        if (!taken.isEmpty()) {
            if (!intoHotbar(player, view, taken, locked & 511, keepTools)) {
                ItemStack remainder = view.insert(taken, false);
                if (!remainder.isEmpty() && !player.getInventory().add(remainder)) {
                    player.drop(remainder, false);
                }
                SccNotices.warn(player, Component.translatable("scc.msg.wireless.pickfull",
                        player.getMainHandItem().getHoverName()));
            }
            antenna.refresh();
            player.containerMenu.broadcastChanges();
        } else {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.notinstock",
                    item.getDefaultInstance().getHoverName()));
            if (order) {
                boolean crafting = terminal.getItem() instanceof WirelessTerminalItem wireless
                        && wireless.crafting();
                open(player, terminal, crafting);
            }
        }
    }

    private static boolean intoSelectedSlot(ServerPlayer player, SccNetworkView view, ItemStack stack) {
        Inventory inventory = player.getInventory();
        int selected = inventory.selected;
        ItemStack current = inventory.getItem(selected);
        if (current.isEmpty()) {
            inventory.setItem(selected, stack);
            return true;
        }
        if (ItemStack.isSameItemSameComponents(current, stack)) {
            if (!inventory.add(stack) && !stack.isEmpty()) {
                ItemStack remainder = view.insert(stack, false);
                if (!remainder.isEmpty()) player.drop(remainder, false);
            }
            return true;
        }
        boolean canStore = !(current.getItem() instanceof WirelessTerminalItem)
                && SccSecurity.may(player, view, SccSecurity.Right.PUT);
        int leftover = canStore ? view.insert(current.copy(), true).getCount() : current.getCount();
        if (leftover > roomFor(inventory, current, selected)) return false;

        ItemStack previous = current.copy();
        inventory.setItem(selected, stack);
        if (canStore) {
            previous = view.insert(previous, false);
        }
        if (!previous.isEmpty() && !inventory.add(previous) && !previous.isEmpty()) {
            player.drop(previous, false);
        }
        return true;
    }

    private static boolean intoHotbar(ServerPlayer player, SccNetworkView view, ItemStack stack,
                                      int locked, boolean keepTools) {
        Inventory inventory = player.getInventory();
        int selected = inventory.selected;
        ItemStack current = inventory.getItem(selected);
        boolean lockedHere = (locked & 1 << selected) != 0;
        boolean keeping = keepTools && keeps(current);
        if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack) && (lockedHere || keeping)
                || lockedHere && current.isEmpty()) {
            for (int slot = 0; slot < 9; slot++) {
                if (slot != selected && (locked & 1 << slot) == 0 && inventory.getItem(slot).isEmpty()) {
                    inventory.setItem(slot, stack);
                    select(player, slot);
                    return true;
                }
            }
            for (int slot = 0; slot < 9; slot++) {
                if (slot != selected && (locked & 1 << slot) == 0) {
                    ItemStack candidate = inventory.getItem(slot);
                    if (!keepTools || !keeps(candidate)) {
                        int previous = inventory.selected;
                        inventory.selected = slot;
                        if (intoSelectedSlot(player, view, stack)) {
                            select(player, slot);
                            return true;
                        }
                        inventory.selected = previous;
                    }
                }
            }
            if (!lockedHere && !current.isEmpty()) {
                for (int slot = 9; slot < 36; slot++) {
                    if (inventory.getItem(slot).isEmpty()) {
                        inventory.setItem(slot, current);
                        inventory.setItem(selected, stack);
                        return true;
                    }
                }
            }
            for (int slot = 9; slot < 36; slot++) {
                if (inventory.getItem(slot).isEmpty()) {
                    inventory.setItem(slot, stack);
                    SccNotices.say(player, Component.translatable("scc.msg.wireless.picklocked"));
                    return true;
                }
            }
            return false;
        }
        return intoSelectedSlot(player, view, stack);
    }

    private static boolean keeps(ItemStack stack) {
        return !stack.isEmpty() && (stack.isDamageableItem() || stack.getMaxStackSize() == 1);
    }

    private static void select(ServerPlayer player, int slot) {
        player.getInventory().selected = slot;
        player.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }

    private static int roomFor(Inventory inventory, ItemStack stack, int ignoredSlot) {
        int room = 0;
        int max = stack.getMaxStackSize();
        for (int slot = 0; slot < 36; slot++) {
            if (slot == ignoredSlot) continue;
            ItemStack found = inventory.getItem(slot);
            if (found.isEmpty()) room += max;
            else if (ItemStack.isSameItemSameComponents(found, stack)) {
                room += Math.max(0, max - found.getCount());
            }
            if (room >= stack.getCount()) break;
        }
        return room;
    }

    public static void handlePick(PickPayload payload, ServerPlayer player) {
        if (payload != null) pickFromNetwork(player, payload.itemId(), payload.fullStack(),
                payload.order(), payload.locked(), payload.keepTools());
    }

    /** Original {@code WirelessPickPayload}: quick pick from the wireless network. */
    public record PickPayload(int itemId, boolean fullStack, boolean order, int locked,
                              boolean keepTools) implements CustomPacketPayload {
        public static final Type<PickPayload> TYPE =
                new Type<>(de.scc.calculator.SuperCoolCalculator.id("wireless_pick"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PickPayload> STREAM_CODEC =
                StreamCodec.of(PickPayload::encode, PickPayload::decode);

        private static void encode(RegistryFriendlyByteBuf buffer, PickPayload payload) {
            buffer.writeVarInt(payload.itemId());
            buffer.writeBoolean(payload.fullStack());
            buffer.writeBoolean(payload.order());
            buffer.writeVarInt(payload.locked());
            buffer.writeBoolean(payload.keepTools());
        }

        private static PickPayload decode(RegistryFriendlyByteBuf buffer) {
            return new PickPayload(buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(),
                    buffer.readVarInt(), buffer.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Original {@code StockTooltips.answer}: rate-limited (4 ticks) stock and
     * reservation reply for the wireless terminal's hovered keys.
     */
    public static void answerStockQuery(ServerPlayer player, List<String> requested) {
        if (player == null || requested == null || requested.isEmpty()) return;
        long now = player.serverLevel().getGameTime();
        Long last = STOCK_LAST.get(player.getUUID());
        if (last != null && now - last >= 0L && now - last < STOCK_MIN_TICKS) return;
        STOCK_LAST.put(player.getUUID(), now);
        int size = Math.min(requested.size(), StockQueryPayload.MAX_KEYS);
        List<String> keys = new ArrayList<>(requested.subList(0, size));
        List<Long> counts = new ArrayList<>(size * 2);
        List<Long> reserved = new ArrayList<>(size);
        SccNetworkView view = SccServerConfig.get().stockTooltips ? stockView(player) : null;
        Map<StackKey, Long> lookup = view == null ? null : view.stockLookup(view.level().getGameTime(), 40);
        for (String encoded : keys) {
            long count = -1L;
            long held = 0L;
            if (lookup != null) {
                StackKey key = StackKey.decode(encoded);
                if (key != null) {
                    held = view.reserved(key);
                    if (SubstanceItem.is(key)) {
                        net.minecraft.world.level.material.Fluid fluid = SubstanceItem.fluidOf(key);
                        count = fluid == null ? 0L : view.fluidContents().getOrDefault(fluid, 0L);
                    } else {
                        Long found = lookup.get(key);
                        count = (found == null ? 0L : found) + AutoCompress.virtual(view, key);
                    }
                }
            }
            counts.add(count);
            reserved.add(held);
        }
        counts.addAll(reserved);
        PlatformNetwork.sendToPlayer(player, new StockQueryPayload(keys, counts));
    }

    /** Original {@code StockTooltips.viewFor}: a linked, in-range antenna the player may TAKE from. */
    @Nullable
    private static SccNetworkView stockView(ServerPlayer player) {
        ItemStack terminal = findAny(player);
        if (terminal.isEmpty()) return null;
        ResourceKey<Level> dimension = linkedDim(terminal);
        if (dimension == null) return null;
        SccNetworkAntennaBlockEntity antenna = antenna(player, terminal, false);
        if (antenna == null || antenna.getLevel() == null || !inRange(player, antenna, dimension)) return null;
        SccNetworkView view = SccNetworkCache.view(antenna.getLevel(), antenna.getBlockPos());
        return SccSecurity.may(player, view, SccSecurity.Right.TAKE) ? view : null;
    }

    public static void handleStockQuery(StockQueryPayload payload, ServerPlayer player) {
        if (payload != null) answerStockQuery(player, payload.keys());
    }

    /** Stock-tooltip request/reply (original {@code StockQueryPayload}, bidirectional). */
    public record StockQueryPayload(List<String> keys, List<Long> counts) implements CustomPacketPayload {
        public static final int MAX_KEYS = 24;
        public static final int MAX_KEY_CHARS = 1024;
        public static final Type<StockQueryPayload> TYPE =
                new Type<>(de.scc.calculator.SuperCoolCalculator.id("stock_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StockQueryPayload> STREAM_CODEC =
                StreamCodec.of(StockQueryPayload::encode, StockQueryPayload::decode);

        public StockQueryPayload {
            keys = keys == null ? List.of() : List.copyOf(keys);
            counts = counts == null ? List.of() : List.copyOf(counts);
        }

        private static void encode(RegistryFriendlyByteBuf buffer, StockQueryPayload payload) {
            int keyCount = Math.min(payload.keys().size(), MAX_KEYS);
            buffer.writeVarInt(keyCount);
            for (int index = 0; index < keyCount; index++) {
                buffer.writeUtf(payload.keys().get(index), MAX_KEY_CHARS);
            }
            int countCount = Math.min(payload.counts().size(), MAX_KEYS * 2);
            buffer.writeVarInt(countCount);
            for (int index = 0; index < countCount; index++) {
                buffer.writeVarLong(payload.counts().get(index));
            }
        }

        private static StockQueryPayload decode(RegistryFriendlyByteBuf buffer) {
            int keyCount = buffer.readVarInt();
            if (keyCount < 0 || keyCount > MAX_KEYS) {
                throw new IllegalArgumentException("stock query: " + keyCount + " keys");
            }
            List<String> keys = new ArrayList<>(keyCount);
            for (int index = 0; index < keyCount; index++) keys.add(buffer.readUtf(MAX_KEY_CHARS));
            int countCount = buffer.readVarInt();
            if (countCount < 0 || countCount > MAX_KEYS * 2) {
                throw new IllegalArgumentException("stock query: " + countCount + " counts");
            }
            List<Long> counts = new ArrayList<>(countCount);
            for (int index = 0; index < countCount; index++) counts.add(buffer.readVarLong());
            return new StockQueryPayload(keys, counts);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
