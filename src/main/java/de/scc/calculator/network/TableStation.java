package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformUtils;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Enchanting-table and anvil automation of the Processing Calculator.
 *
 * <p>Ported from the original SCC 1.6.5 {@code TableStation}. The vanilla menu
 * flow (fake player, XP levels, anvil cost and enchant options) is unchanged.
 * NeoForge's {@code FakePlayerFactory} becomes the Fabric fake player, and the
 * original {@code NetworkView} helpers are expressed through the aggregate
 * {@link SccNetworkView} Transfer API view.</p>
 */
public final class TableStation {
    public static final int NONE = 0;
    public static final int ENCHANT = 1;
    public static final int ANVIL = 2;
    public static final int SLOT_BEST = 0;
    public static final int MAX_LEVELS = 39;
    public static final int MAX_KEEP = 9999;
    private static final int IDLE_TICKS = 100;
    private static final int ORDER_TICKS = 600;
    private final ProcessingCalculatorBlockEntity owner;
    @Nullable private StackKey item;
    @Nullable private StackKey extra;
    private int keep = 1;
    private int maxLevels = 39;
    private int slotMode = 0;
    private boolean anvilLost;
    private Direction anvilFacing = Direction.NORTH;
    private Component status = Component.empty();
    private int statusLevel;
    private transient int cooldown;
    private transient int orderWait;

    TableStation(ProcessingCalculatorBlockEntity owner) {
        this.owner = owner;
    }

    public static int kindOf(@Nullable BlockState state) {
        if (state == null) return NONE;
        if (state.getBlock() instanceof EnchantingTableBlock) return ENCHANT;
        return state.is(BlockTags.ANVIL) ? ANVIL : NONE;
    }

    public int kind() {
        Level level = owner.getLevel();
        if (level == null) return NONE;
        BlockPos pos = owner.machinePos();
        if (!level.isLoaded(pos)) return NONE;
        BlockState state = level.getBlockState(pos);
        int kind = kindOf(state);
        return kind == NONE && anvilLost && state.isAir() ? ANVIL : kind;
    }

    @Nullable public StackKey item() { return item; }
    @Nullable public StackKey extra() { return extra; }
    public int keep() { return keep; }
    public int maxLevels() { return maxLevels; }
    public int slotMode() { return slotMode; }
    public Component status() { return status; }
    public int statusLevel() { return statusLevel; }

    public void setItem(int slot, @Nullable StackKey key) {
        if (slot == 0) {
            item = key == null ? null : StackKey.of(key.item());
        } else {
            extra = key;
        }
        cooldown = 0;
        say("scc.station.ready", 0);
        changed();
    }

    public void adjust(int delta) {
        if (kind() == ANVIL) {
            maxLevels = Math.max(1, Math.min(MAX_LEVELS, maxLevels + delta));
        } else {
            keep = Math.max(0, Math.min(MAX_KEEP, keep + delta));
        }
        cooldown = 0;
        changed();
    }

    public void cycleSlot() {
        slotMode = (slotMode + 1) % 4;
        cooldown = 0;
        changed();
    }

    public void setLocal(@Nullable StackKey item, @Nullable StackKey extra, int keep,
                         int maxLevels, int slotMode) {
        this.item = item;
        this.extra = extra;
        this.keep = keep;
        this.maxLevels = maxLevels;
        this.slotMode = slotMode;
    }

    boolean awaitingPlan() {
        return orderWait > 0;
    }

    private void changed() {
        owner.setChanged();
        owner.sync();
    }

    private void say(String key, int level, Object... args) {
        MutableComponent text = Component.translatable(key, args);
        if (!text.equals(status) || level != statusLevel) {
            status = text;
            statusLevel = level;
            changed();
        }
    }

    void tick(ServerLevel level, SccNetworkView view, int ticks) {
        if (orderWait > 0) orderWait -= ticks;
        if ((cooldown -= ticks) <= 0) {
            cooldown = Math.max(10, owner.tierFromBlock().ticksPerOperation);
            if (!view.storages().isEmpty()) {
                int kind = kind();
                try {
                    if (kind == ENCHANT) enchant(level, view);
                    else if (kind == ANVIL) anvil(level, view);
                } catch (Throwable error) {
                    SccLog.caught("station", "table station at " + owner.getBlockPos(), error);
                    say("scc.station.error", 2);
                    cooldown = 200;
                }
            }
        }
    }

    @Nullable
    private ServerPlayer player(ServerLevel level) {
        ServerPlayer fake = PlatformUtils.getFakePlayer(level);
        if (fake == null) return null;
        setLevel(fake, 0);
        return fake;
    }

    private static void setLevel(ServerPlayer player, int level) {
        player.experienceLevel = level;
        player.experienceProgress = 0.0F;
        player.totalExperience = (int) Math.min(Integer.MAX_VALUE, XpRepair.pointsForLevel(level));
    }

    @Nullable
    private static AbstractContainerMenu menuAt(ServerLevel level, BlockPos pos, ServerPlayer player) {
        BlockState state = level.getBlockState(pos);
        MenuProvider provider = state.getMenuProvider(level, pos);
        return provider == null ? null : provider.createMenu(0, player.getInventory(), player);
    }

    private void order(SccNetworkView view, StackKey key, int amount) {
        if (orderWait <= 0) {
            orderWait = ORDER_TICKS;
            FuelOrders.request(owner.getLevel(), owner.getBlockPos(), view, key,
                    Math.max(1, amount), FuelOrders.FUEL_ROW);
        }
    }

    private void giveBack(SccNetworkView view, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack remaining = view.insert(stack, false);
        if (remaining.isEmpty()) return;
        Level level = owner.getLevel();
        BlockPos pos = owner.getBlockPos();
        String text = remaining.getCount() + "x " + remaining.getHoverName().getString();
        if (level != null) {
            Block.popResource(level, pos, remaining);
            SccLog.warn("storage", text + " did not fit into the network - now lying at " + pos);
        } else {
            SccLog.warn("storage", "LOST: " + text + " - no storage and no place to put it");
        }
    }

    private static boolean plain(ItemStack stack) {
        return !stack.isEnchanted() && !stack.has(DataComponents.STORED_ENCHANTMENTS)
                && stack.copyWithCount(1).isEnchantable();
    }

    private static long enchantedCount(SccNetworkView view, Item item, int limit) {
        if (item == Items.BOOK) return countAllVariants(view, Items.ENCHANTED_BOOK);
        long total = 0L;
        for (ItemStack stack : find(view, item, ItemStack::isEnchanted, limit)) total += stack.getCount();
        return total;
    }

    private void enchant(ServerLevel level, SccNetworkView view) {
        if (item == null) {
            say("scc.station.enchant.idle", 0);
        } else if (keep <= 0) {
            say("scc.station.off", 0);
        } else {
            Item target = item.item();
            long owned = enchantedCount(view, target, keep + 1);
            if (owned >= keep) {
                say("scc.station.enchant.done", 1, owned, target.getDescription());
                cooldown = IDLE_TICKS;
            } else {
                List<ItemStack> candidates = find(view, target, TableStation::plain, 1);
                if (candidates.isEmpty()) {
                    say("scc.station.enchant.noitem", 2, target.getDescription());
                    if (target == Items.BOOK) order(view, StackKey.of(target), (int) Math.min(64L, keep - owned));
                    cooldown = IDLE_TICKS;
                } else {
                    ItemStack stack = candidates.get(0).copyWithCount(1);
                    StackKey lapisKey = StackKey.of(Items.LAPIS_LAZULI);
                    int lapis = extractFree(view, lapisKey, 3, true).getCount();
                    if (lapis <= 0) {
                        say("scc.station.enchant.nolapis", 2);
                        order(view, lapisKey, 9);
                        cooldown = IDLE_TICKS;
                    } else {
                        ServerPlayer player = player(level);
                        BlockPos pos = owner.machinePos();
                        if (player != null && menuAt(level, pos, player) instanceof EnchantmentMenu menu) {
                            menu.getSlot(0).set(stack.copy());
                            long points = XpRepair.points(view);
                            int choice = -1;
                            int[] costs = menu.costs;
                            if (slotMode == SLOT_BEST) {
                                for (int option = 2; option >= 0; option--) {
                                    if (costs[option] > 0 && lapis >= option + 1
                                            && points >= XpRepair.pointsForLevel(costs[option])) {
                                        choice = option;
                                        break;
                                    }
                                }
                            } else {
                                choice = slotMode - 1;
                            }

                            if (choice >= 0 && costs[choice] > 0) {
                                int cost = costs[choice];
                                long needed = XpRepair.pointsForLevel(cost);
                                long price = needed - XpRepair.pointsForLevel(Math.max(0, cost - (choice + 1)));
                                if (lapis < choice + 1) {
                                    say("scc.station.enchant.nolapis", 2);
                                    order(view, lapisKey, 9);
                                    cooldown = IDLE_TICKS;
                                } else if (points >= needed && XpRepair.drainPoints(view, price, true)) {
                                    ItemStack taken = extractExact(view, stack, 1, false);
                                    if (!taken.isEmpty()) {
                                        ItemStack takenLapis = extractFree(view, lapisKey, choice + 1, false);
                                        if (takenLapis.getCount() < choice + 1) {
                                            giveBack(view, taken);
                                            giveBack(view, takenLapis);
                                        } else {
                                            menu.getSlot(1).set(takenLapis);
                                            menu.getSlot(0).set(taken);
                                            setLevel(player, cost);
                                            boolean clicked = menu.clickMenuButton(player, choice);
                                            ItemStack result = menu.getSlot(0).getItem().copy();
                                            ItemStack leftover = menu.getSlot(1).getItem().copy();
                                            menu.getSlot(0).set(ItemStack.EMPTY);
                                            menu.getSlot(1).set(ItemStack.EMPTY);
                                            setLevel(player, 0);
                                            boolean enchanted = clicked && leftover.getCount() < choice + 1
                                                    && (result.isEnchanted()
                                                    || result.has(DataComponents.STORED_ENCHANTMENTS));
                                            if (enchanted) XpRepair.drainPoints(view, price, false);
                                            giveBack(view, result);
                                            giveBack(view, leftover);
                                            if (!enchanted) {
                                                say("scc.station.enchant.cannot", 2, stack.getHoverName());
                                                cooldown = IDLE_TICKS;
                                            } else {
                                                say("scc.station.enchant.ok", 1, result.getHoverName(),
                                                        describe(result), choice + 1, price);
                                                SccLog.info("station", "enchanted "
                                                        + result.getHoverName().getString()
                                                        + " at " + owner.getBlockPos().toShortString()
                                                        + " (option " + (choice + 1)
                                                        + ", level " + cost
                                                        + ", paid " + price
                                                        + " XP): " + describe(result).getString());
                                            }
                                        }
                                    }
                                } else {
                                    say("scc.station.nexp", 2, cost, needed, points);
                                    cooldown = IDLE_TICKS;
                                }
                            } else {
                                boolean any = costs[0] > 0 || costs[1] > 0 || costs[2] > 0;
                                if (!any) {
                                    say("scc.station.enchant.cannot", 2, stack.getHoverName());
                                } else {
                                    int cheapest = costs[0] > 0 ? costs[0] : (costs[1] > 0 ? costs[1] : costs[2]);
                                    say("scc.station.nexp", 2, cheapest,
                                            XpRepair.pointsForLevel(cheapest), points);
                                }
                                cooldown = IDLE_TICKS;
                            }
                        } else {
                            say("scc.station.unsupported", 2);
                            cooldown = 200;
                        }
                    }
                }
            }
        }
    }

    private static Component describe(ItemStack stack) {
        ItemEnchantments enchantments = stack.has(DataComponents.STORED_ENCHANTMENTS)
                ? stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY)
                : stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        MutableComponent text = Component.empty();
        boolean first = true;
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            if (!first) text.append(", ");
            first = false;
            text.append(Enchantment.getFullname(entry.getKey(), entry.getIntValue()));
        }
        return text;
    }

    private AnvilMode anvilMode() {
        if (item != null && extra != null && extra.item() != item.item()) {
            ItemStack example = new ItemStack(item.item());
            return example.isDamageableItem() && item.item().isValidRepairItem(example, extra.stack(1))
                    ? AnvilMode.MATERIAL : AnvilMode.APPLY;
        }
        return AnvilMode.COMBINE;
    }

    private static int quarter(ItemStack stack) {
        return Math.max(1, stack.getMaxDamage() / 4);
    }

    private void anvil(ServerLevel level, SccNetworkView view) {
        BlockPos pos = owner.machinePos();
        BlockState state = level.getBlockState(pos);
        if (!state.is(BlockTags.ANVIL)) {
            if (anvilLost && state.isAir() && item != null && extra != null) replaceAnvil(level, view, pos);
            return;
        }
        if (anvilLost) {
            anvilLost = false;
            changed();
        }
        if (state.hasProperty(AnvilBlock.FACING)) anvilFacing = state.getValue(AnvilBlock.FACING);
        if (item == null || extra == null) {
            say("scc.station.anvil.idle", 0);
            return;
        }

        Item target = item.item();
        AnvilMode mode = anvilMode();
        StackKey reservedKey = null;
        ItemStack first;
        ItemStack second;
        switch (mode) {
            case COMBINE -> {
                List<ItemStack> damaged = find(view, target, ItemStack::isDamaged, 64);
                damaged.sort(Comparator.comparingInt(ItemStack::getDamageValue).reversed());
                if (damaged.size() == 1 && damaged.get(0).getCount() >= 2) damaged.add(damaged.get(0));
                if (damaged.size() < 2) {
                    say("scc.station.anvil.nocombine", 0, target.getDescription());
                    cooldown = IDLE_TICKS;
                    return;
                }
                first = damaged.get(0).copyWithCount(1);
                second = damaged.get(1).copyWithCount(1);
            }
            case MATERIAL -> {
                List<ItemStack> damaged = find(view, target,
                        stack -> stack.isDamaged() && stack.getDamageValue() >= quarter(stack), 64);
                damaged.sort(Comparator.comparingInt(ItemStack::getDamageValue).reversed());
                if (damaged.isEmpty()) {
                    say("scc.station.anvil.nodamaged", 0, target.getDescription());
                    cooldown = IDLE_TICKS;
                    return;
                }
                first = damaged.get(0).copyWithCount(1);
                reservedKey = extra;
                int pieces = (first.getDamageValue() + quarter(first) - 1) / quarter(first);
                int available = extractFree(view, extra, Math.min(64, pieces), true).getCount();
                if (available <= 0) {
                    say("scc.station.anvil.noextra", 2, extra.display().getHoverName());
                    cooldown = IDLE_TICKS;
                    return;
                }
                second = extra.stack(available);
            }
            default -> {
                reservedKey = extra;
                if (extractFree(view, extra, 1, true).isEmpty()) {
                    say("scc.station.anvil.noextra", 0, extra.display().getHoverName());
                    cooldown = IDLE_TICKS;
                    return;
                }
                second = extractFree(view, extra, 1, true).copyWithCount(1);
                first = ItemStack.EMPTY;
            }
        }

        ServerPlayer player = player(level);
        if (player == null) {
            say("scc.station.unsupported", 2);
            cooldown = 200;
            return;
        }
        long points = XpRepair.points(view);
        int cost;
        if (mode == AnvilMode.APPLY) {
            AnvilMenu chosen = null;
            cost = 0;
            int cheapest = 0;
            for (ItemStack candidate : find(view, target, stack -> true, 32)) {
                ItemStack single = candidate.copyWithCount(1);
                AnvilMenu menu = prepare(level, pos, player, single, second);
                if (menu == null) continue;
                ItemStack out = menu.getSlot(2).getItem();
                if (out.isEmpty() || !changes(single, out)) continue;
                if (menu.getCost() <= maxLevels) {
                    chosen = menu;
                    cost = menu.getCost();
                    first = single;
                    break;
                }
                cheapest = cheapest == 0 ? menu.getCost() : Math.min(cheapest, menu.getCost());
            }
            if (chosen == null) {
                if (cheapest > 0) say("scc.station.anvil.expensive", 2, cheapest, maxLevels);
                else say("scc.station.anvil.nofit", 0, second.getHoverName(), target.getDescription());
                cooldown = IDLE_TICKS;
                return;
            }
        } else {
            AnvilMenu menu = prepare(level, pos, player, first, second);
            if (menu == null) {
                say("scc.station.unsupported", 2);
                cooldown = 200;
                return;
            }
            cost = menu.getCost();
            if (menu.getSlot(2).getItem().isEmpty()) {
                if (cost >= 40) say("scc.station.anvil.expensive", 2, cost, maxLevels);
                else say("scc.station.anvil.cannot", 2, first.getHoverName());
                cooldown = IDLE_TICKS;
                return;
            }
            if (cost > maxLevels) {
                say("scc.station.anvil.expensive", 2, cost, maxLevels);
                cooldown = IDLE_TICKS;
                return;
            }
        }

        long needed = XpRepair.pointsForLevel(cost);
        if (points >= needed && XpRepair.drainPoints(view, needed, true)) {
            ItemStack takenFirst = extractExact(view, first, 1, false);
            if (!takenFirst.isEmpty()) {
                ItemStack takenSecond = reservedKey == null
                        ? extractExact(view, second, 1, false)
                        : extractFree(view, reservedKey, second.getCount(), false);
                if (takenSecond.getCount() < second.getCount()) {
                    giveBack(view, takenFirst);
                    giveBack(view, takenSecond);
                } else {
                    AnvilMenu menu = prepare(level, pos, player, takenFirst, takenSecond);
                    ItemStack result = menu == null ? ItemStack.EMPTY : menu.getSlot(2).getItem().copy();
                    if (menu != null && !result.isEmpty() && menu.getCost() == cost) {
                        setLevel(player, cost);
                        if (!menu.getSlot(2).mayPickup(player)) {
                            setLevel(player, 0);
                            giveBack(view, takenFirst);
                            giveBack(view, takenSecond);
                            say("scc.station.anvil.cannot", 2, first.getHoverName());
                            cooldown = IDLE_TICKS;
                        } else {
                            menu.getSlot(2).onTake(player, result);
                            ItemStack slot0 = menu.getSlot(0).getItem().copy();
                            ItemStack slot1 = menu.getSlot(1).getItem().copy();
                            menu.getSlot(0).set(ItemStack.EMPTY);
                            menu.getSlot(1).set(ItemStack.EMPTY);
                            menu.getSlot(2).set(ItemStack.EMPTY);
                            setLevel(player, 0);
                            XpRepair.drainPoints(view, needed, false);
                            giveBack(view, result);
                            giveBack(view, slot0);
                            giveBack(view, slot1);
                            String message = mode == AnvilMode.APPLY
                                    ? "scc.station.anvil.applied" : "scc.station.anvil.repaired";
                            say(message, 1, result.getHoverName(), cost);
                            SccLog.info("station", "anvil at " + pos.toShortString()
                                    + ": " + mode + " " + result.getHoverName().getString()
                                    + " for " + cost + " levels (" + needed + " XP), damage "
                                    + first.getDamageValue() + " -> " + result.getDamageValue()
                                    + ", enchantments " + describe(result).getString());
                            BlockState after = level.getBlockState(pos);
                            if (!after.is(BlockTags.ANVIL)) {
                                anvilLost = true;
                                say("scc.station.anvil.broke", 2);
                                changed();
                            }
                        }
                    } else {
                        giveBack(view, takenFirst);
                        giveBack(view, takenSecond);
                        say("scc.station.anvil.cannot", 2, first.getHoverName());
                        cooldown = IDLE_TICKS;
                    }
                }
            }
        } else {
            say("scc.station.nexp", 2, cost, needed, points);
            cooldown = IDLE_TICKS;
        }
    }

    private static boolean changes(ItemStack before, ItemStack after) {
        if (after.getDamageValue() < before.getDamageValue()) return true;
        ItemEnchantments first = EnchantmentHelper.getEnchantmentsForCrafting(before);
        ItemEnchantments second = EnchantmentHelper.getEnchantmentsForCrafting(after);
        return !first.equals(second);
    }

    @Nullable
    private static AnvilMenu prepare(ServerLevel level, BlockPos pos, ServerPlayer player,
                                     ItemStack left, ItemStack right) {
        if (menuAt(level, pos, player) instanceof AnvilMenu menu) {
            menu.getSlot(0).set(left.copy());
            menu.getSlot(1).set(right.copy());
            menu.setItemName(left.getHoverName().getString());
            return menu;
        }
        return null;
    }

    private void replaceAnvil(ServerLevel level, SccNetworkView view, BlockPos pos) {
        StackKey anvilKey = StackKey.of(Items.ANVIL);
        ItemStack anvil = extractFree(view, anvilKey, 1, false);
        if (anvil.isEmpty()) {
            say("scc.station.anvil.waiting", 2);
            order(view, anvilKey, 1);
            cooldown = IDLE_TICKS;
        } else {
            level.setBlockAndUpdate(pos, Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, anvilFacing));
            level.levelEvent(1030, pos, 0);
            anvilLost = false;
            say("scc.station.anvil.replaced", 1);
            SccLog.info("station", "placed a new anvil at " + pos.toShortString());
        }
    }

    public boolean isEmpty() {
        return item == null && extra == null && !anvilLost && keep == 1 && maxLevels == MAX_LEVELS
                && slotMode == 0 && statusText().isEmpty();
    }

    private String statusText() {
        return status.getContents() instanceof TranslatableContents contents
                ? contents.getKey() : status.getString();
    }

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        if (isEmpty()) return;
        CompoundTag table = new CompoundTag();
        if (item != null) table.putString("item", item.encode());
        if (extra != null) table.putString("extra", extra.encode());
        table.putInt("keep", keep);
        table.putInt("maxLevels", maxLevels);
        table.putInt("slot", slotMode);
        if (anvilLost) table.putBoolean("lost", true);
        table.putString("facing", anvilFacing.getSerializedName());
        try {
            table.putString("status", Component.Serializer.toJson(status, registries));
        } catch (Throwable ignored) {
            // A component that cannot be serialized is dropped with the rest of the status.
        }
        table.putInt("statusLevel", statusLevel);
        tag.put("tableStation", table);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag table = tag.getCompound("tableStation");
        String itemText = table.getString("item");
        item = itemText.isEmpty() ? null : StackKey.decode(itemText);
        String extraText = table.getString("extra");
        extra = extraText.isEmpty() ? null : StackKey.decode(extraText);
        keep = table.contains("keep") ? Math.max(0, Math.min(MAX_KEEP, table.getInt("keep"))) : 1;
        maxLevels = table.contains("maxLevels")
                ? Math.max(1, Math.min(MAX_LEVELS, table.getInt("maxLevels"))) : MAX_LEVELS;
        slotMode = Math.floorMod(table.getInt("slot"), 4);
        anvilLost = table.getBoolean("lost");
        Direction facing = Direction.byName(table.getString("facing"));
        anvilFacing = facing != null && !facing.getAxis().isVertical() ? facing : Direction.NORTH;
        MutableComponent text = null;
        String statusText = table.getString("status");
        if (!statusText.isEmpty()) {
            try {
                text = Component.Serializer.fromJson(statusText, registries);
            } catch (Throwable ignored) {
                text = null;
            }
        }
        status = text == null ? Component.empty() : text;
        statusLevel = table.getInt("statusLevel");
    }

    // ---- SccNetworkView helpers mirroring the original NetworkView methods ----

    private static long countAllVariants(SccNetworkView view, Item item) {
        if (item == null) return 0L;
        return view.itemCountsByItem().getOrDefault(item, 0L);
    }

    /** Variant stacks of {@code item} that pass {@code filter}, at most {@code limit} entries. */
    private static List<ItemStack> find(SccNetworkView view, Item item, Predicate<ItemStack> filter,
                                       int limit) {
        List<ItemStack> result = new ArrayList<>();
        if (view == null || item == null || limit <= 0) return result;
        for (Map.Entry<StackKey, Long> entry : view.itemContents().entrySet()) {
            if (result.size() >= limit) break;
            StackKey key = entry.getKey();
            long amount = entry.getValue();
            if (key == null || key.item() != item || amount <= 0L) continue;
            ItemStack sample = key.stack(1);
            if (sample.isEmpty() || !filter.test(sample)) continue;
            result.add(key.stack((int) Math.min(amount, Integer.MAX_VALUE)));
        }
        return result;
    }

    private static ItemStack extractFree(SccNetworkView view, StackKey key, int amount, boolean simulate) {
        if (view == null || key == null) return ItemStack.EMPTY;
        return view.extractFree(key, key.stack(1), amount, simulate);
    }

    private static ItemStack extractExact(SccNetworkView view, ItemStack stack, int amount, boolean simulate) {
        if (view == null || stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        StackKey key = StackKey.of(stack);
        return key == null ? ItemStack.EMPTY : view.extract(key, stack, amount, simulate);
    }

    private enum AnvilMode {
        COMBINE,
        MATERIAL,
        APPLY
    }
}
