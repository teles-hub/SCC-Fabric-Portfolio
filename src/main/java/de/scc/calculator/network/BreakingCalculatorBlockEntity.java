package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.DropEvents;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Breaking Calculator block entity, ported from SCC 1.7.1. It keeps the
 * original filter/plan/escrow logic; platform differences are limited to the
 * Fabric item/energy/network APIs.
 */
public class BreakingCalculatorBlockEntity extends SccNetworkBlockEntity {
    public static final int FILTER_SLOTS = 27;
    private static final int PLAN_TTL = 20;
    private static final int MEND_POINTS = 500;
    private static final long BREAK_BUDGET_NANOS = 2_000_000L;

    private final SccItemStackHandler tool = new SccItemStackHandler(1) {
        @Override protected void onContentsChanged(int slot) {
            BreakingCalculatorBlockEntity.this.setChanged();
            BreakingCalculatorBlockEntity.this.sync();
        }

        @Override public int getSlotLimit(int slot) {
            return 1;
        }
    };
    private final String[] filters = new String[FILTER_SLOTS];
    private final ItemFilter[] matchers = new ItemFilter[FILTER_SLOTS];
    private final Map<StackKey, Long> taken = new HashMap<>();
    private final Map<StackKey, int[]> owed = new HashMap<>();
    @Nullable private List<List<StackKey>> planCache;
    private long planAt = Long.MIN_VALUE;
    private final int[] tagTurn = new int[FILTER_SLOTS];
    private int cooldown;
    private int next;
    private String status = "";
    private int redstone;
    private boolean keepTool = true;
    private long mendAt = Long.MIN_VALUE;
    private boolean overdriveOn;
    private int odStep;
    private int odTimer;
    private int odCredit;
    private boolean odStarved;
    private int odGrace;
    private int odRetry;
    private transient double odAcc;
    private transient long lastWorkedAt = Long.MIN_VALUE / 2;
    private transient int carry;
    private transient long broken;

    public BreakingCalculatorBlockEntity(BlockPos pos, BlockState state) {
        super(BreakingCalculatorRegistry.BREAKING_BE.get(), pos, state);
    }

    public @Nullable SccNetworkView network() {
        return level == null ? null : SccNetworkCache.view(level, worldPosition);
    }

    public SccItemStackHandler toolSlot() {
        return tool;
    }

    public ItemStack tool() {
        return tool.getStackInSlot(0);
    }

    public BreakingGrade grade() {
        return BreakingGrade.of(getBlockState().getBlock());
    }

    public int bonusFortune() {
        return grade().bonusFortune;
    }

    public int blocksPerOperation() {
        return grade().configuredBlocks();
    }

    public boolean toolWears() {
        return grade() != BreakingGrade.SINGULARITY;
    }

    public boolean keepTool() {
        return keepTool;
    }

    public void setKeepTool(boolean value) {
        keepTool = value;
        status = "";
        setChanged();
        sync();
    }

    public void setKeepToolLocal(boolean value) {
        keepTool = value;
    }

    public int redstone() {
        return redstone;
    }

    public void setRedstone(int value) {
        redstone = Math.floorMod(value, 3);
        status = "";
        setChanged();
        sync();
    }

    public void setRedstoneLocal(int value) {
        redstone = Math.floorMod(value, 3);
    }

    public boolean overdriveOn() {
        return overdriveOn;
    }

    public void setOverdriveOn(boolean value) {
        overdriveOn = value;
        if (!value) {
            odStep = 0;
            odTimer = 0;
            odStarved = false;
        }
        setChanged();
        sync();
    }

    public void setOverdriveOnLocal(boolean value) {
        overdriveOn = value;
        if (!value) odStep = 0;
    }

    public int overdriveStep() {
        return BreakingOverdrive.available(grade()) && overdriveOn ? odStep : 0;
    }

    public boolean overdriveStarved() {
        return odStarved;
    }

    public double currentRate() {
        return BreakingOverdrive.rate(grade(), overdriveStep());
    }

    public int currentChrononCost() {
        return BreakingOverdrive.cost(overdriveStep());
    }

    public String status() {
        return status;
    }

    public long brokenSinceLoad() {
        return broken;
    }

    @Nullable
    public String filterEntry(int slot) {
        return slot >= 0 && slot < FILTER_SLOTS ? filters[slot] : null;
    }

    public void setFilterEntry(int slot, @Nullable String entry) {
        if (slot < 0 || slot >= FILTER_SLOTS) return;
        String value = entry != null && !entry.isBlank() && entry.length() <= ItemFilter.MAX_LENGTH ? entry : null;
        if (value != null) {
            int existing = indexOfFilter(value);
            if (existing >= 0 && existing != slot) return;
        }
        filters[slot] = value;
        matchers[slot] = null;
        tagTurn[slot] = 0;
        planCache = null;
        setChanged();
        sync();
    }

    public int indexOfFilter(@Nullable String entry) {
        String rule = ruleOf(entry);
        if (rule == null) return -1;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (rule.equalsIgnoreCase(ruleOf(filters[slot]))) return slot;
        }
        return -1;
    }

    @Nullable
    private static String ruleOf(@Nullable String entry) {
        if (entry == null) return null;
        String tag = ItemFilter.tagOf(entry);
        return tag == null ? entry : "t:" + tag;
    }

    public boolean addFilter(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        String entry = ItemFilter.itemEntry(stack.getItem());
        if (indexOfFilter(entry) >= 0) return false;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (filters[slot] == null) {
                setFilterEntry(slot, entry);
                return true;
            }
        }
        return false;
    }

    private ItemFilter matcher(int slot) {
        ItemFilter cached = matchers[slot];
        if (cached != null) return cached;
        ItemFilter created = new ItemFilter();
        created.set(0, ItemFilter.body(filters[slot]));
        matchers[slot] = created;
        return created;
    }

    private boolean vetoed(ItemStack stack) {
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (filters[slot] != null && ItemFilter.denied(filters[slot]) && matcher(slot).accepts(stack)) {
                return true;
            }
        }
        return false;
    }

    private boolean anyDeny() {
        for (String filter : filters) if (filter != null && ItemFilter.denied(filter)) return true;
        return false;
    }

    private boolean redstoneOk(Level level, BlockPos pos) {
        if (redstone == 0) return true;
        boolean powered = level.hasNeighborSignal(pos);
        return redstone == 1 ? powered : !powered;
    }

    private boolean toolSpent() {
        if (!keepTool || !toolWears()) return false;
        ItemStack stack = tool();
        return !stack.isEmpty() && stack.isDamageableItem()
                && stack.getMaxDamage() - stack.getDamageValue() <= 1;
    }

    private boolean wearTool(ServerLevel level) {
        if (!toolWears()) return true;
        ItemStack stack = tool.getStackInSlot(0);
        if (stack.isEmpty()) return false;
        if (!stack.isDamageableItem()) return true;
        int nextDamage = stack.getDamageValue() + 1;
        if (nextDamage >= stack.getMaxDamage()) tool.setStackInSlot(0, ItemStack.EMPTY);
        else stack.setDamageValue(nextDamage);
        setChanged();
        sync();
        return !tool.getStackInSlot(0).isEmpty();
    }

    private void mend(ServerLevel level, ItemStack stack) {
        long now = level.getGameTime();
        if (now - mendAt >= 20L || now < mendAt || toolSpent()) {
            mendAt = now;
            if (XpRepair.wants(level, stack)) {
                SccNetworkView view = network();
                if (view != null && XpRepair.repair(level, view, stack, MEND_POINTS, XpRepair.fluids(view)) > 0) {
                    setChanged();
                    sync();
                }
            }
        }
    }

    private boolean charge(ItemStack stack) {
        if (stack.isEmpty()) return true;
        // 1.7.1 fixed a double draw by simulating the storage insert before
        // drawing. This port inserts inside the same transaction as the draw,
        // so a short draw rolls the insert back: the invariant already holds.
        // The context must be the real tool slot: the item energy storage writes the
        // charged variant back through it, which a constant context cannot do.
        EnergyStorage storage = EnergyStorage.ITEM.find(stack,
                ContainerItemContext.ofSingleSlot(tool.getSlot(0)));
        if (storage == null || !storage.supportsInsertion()) return true;
        long missing = storage.getCapacity() - storage.getAmount();
        if (missing > 0L) {
            SccNetworkView view = network();
            long available = SccPowerGrid.draw(view, SccPowerGrid.MACHINES, missing, true);
            if (available > 0L) {
                try (Transaction transaction = SccTransactions.open()) {
                    long inserted = storage.insert(available, transaction);
                    // The draw nests in this transaction, so a short draw rolls back together.
                    if (inserted > 0L && SccPowerGrid.draw(view, SccPowerGrid.MACHINES, inserted, false) >= inserted) {
                        transaction.commit();
                        setChanged();
                    }
                }
            }
        }
        return storage.getAmount() > 0L;
    }

    private void overdriveTick(ServerLevel level) {
        if (!overdriveOn || !BreakingOverdrive.available(grade())) {
            if (odStep != 0 || odStarved) {
                odStep = 0;
                odTimer = 0;
                odStarved = false;
                sync();
            }
            return;
        }
        boolean workedRecently = level.getGameTime() - lastWorkedAt
                <= Math.max(20, grade().configuredTicks() + 2);
        if (!workedRecently) return;
        if (odGrace > 0) {
            odGrace--;
            return;
        }
        if (odStep > 0 && !payChronon(BreakingOverdrive.cost(odStep))) {
            odStep--;
            odTimer = 0;
            odGrace = 20;
            setOdStarved(true);
            setChanged();
            sync();
            SccLog.info("breaking", "overdrive at " + worldPosition.toShortString()
                    + " short of Chronon - down to step " + odStep);
            return;
        }
        odTimer++;
        if (odStep < BreakingOverdrive.STEPS && odTimer >= BreakingOverdrive.rampTicks()) {
            if (payChronon(BreakingOverdrive.cost(odStep + 1))) {
                odStep++;
                odTimer = 0;
                setOdStarved(false);
                setChanged();
                sync();
            } else {
                odTimer = 0;
                setOdStarved(true);
            }
        } else if (odStep > 0) {
            setOdStarved(false);
        }
    }

    private boolean payChronon(int amount) {
        if (amount <= 0) return true;
        if (odCredit < amount) {
            if (odRetry > 0) {
                odRetry--;
                return false;
            }
            Item chronon = BreakingOverdrive.chronon();
            SccNetworkView view = network();
            ItemStack paid = chronon != null && view != null && view.online()
                    ? view.extractFree(StackKey.of(chronon), new ItemStack(chronon), amount, false)
                    : ItemStack.EMPTY;
            if (!paid.isEmpty()) {
                odCredit += paid.getCount() * 20;
                setChanged();
            }
            if (odCredit < amount) {
                odRetry = 20;
                return false;
            }
        }
        odCredit -= amount;
        return true;
    }

    private void setOdStarved(boolean value) {
        if (odStarved == value) return;
        odStarved = value;
        sync();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, BreakingCalculatorBlockEntity calculator) {
        if (level instanceof ServerLevel server) calculator.overdriveTick(server);
        if (calculator.overdriveStep() > 0) {
            calculator.odAcc += calculator.currentRate() / 20.0;
            int whole = (int) calculator.odAcc;
            calculator.odAcc -= whole;
            int count = (int) Math.min((long) whole + calculator.carry,
                    Math.max(1L, (long) Math.ceil(calculator.currentRate())));
            calculator.carry = 0;
            if (count > 0) {
                if (!SccPowerGrid.powered(calculator.network(), SccPowerGrid.MACHINES)) {
                    calculator.setStatus("shed");
                    calculator.setWorking(false, 1);
                } else {
                    calculator.work(level, pos, count);
                    calculator.setWorking("working".equals(calculator.status()), 1);
                }
            }
            return;
        }
        int baseCooldown = Math.max(0, calculator.grade().configuredTicks() - 1);
        if (calculator.carry > 0) {
            calculator.cooldown = baseCooldown;
        } else {
            if (calculator.cooldown-- > 0) return;
            calculator.cooldown = baseCooldown;
        }
        if (!SccPowerGrid.powered(calculator.network(), SccPowerGrid.MACHINES)) {
            calculator.setStatus("shed");
            calculator.setWorking(false, calculator.cooldown);
        } else {
            calculator.work(level, pos, calculator.carry > 0 ? calculator.carry : calculator.blocksPerOperation());
            calculator.setWorking("working".equals(calculator.status()), calculator.cooldown);
        }
    }

    private void setWorking(boolean active, int ignored) {
        if (level == null) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(BreakingCalculatorBlock.ACTIVE)) return;
        if (state.getValue(BreakingCalculatorBlock.ACTIVE) == active) return;
        BlockState updated = state.setValue(BreakingCalculatorBlock.ACTIVE, active);
        if (sccHost() != null && sccHostSide() != null) {
            sccHost().updatePartState(sccHostSide(), updated);
        } else if (level != null) {
            level.setBlock(worldPosition, updated, 3);
        }
    }

    private void work(Level level, BlockPos pos, int amount) {
        if (!(level instanceof ServerLevel server)) return;
        if (!redstoneOk(level, pos)) {
            setStatus("redstone");
            return;
        }
        ItemStack toolStack = tool();
        if (toolStack.isEmpty()) {
            setStatus("notool");
            return;
        }
        mend(server, toolStack);
        if (toolSpent()) {
            setStatus("spent");
            return;
        }
        SccItemHandler output = outputAbove(level, pos);
        if (output == null) {
            setStatus("nooutput");
            return;
        }
        SccNetworkView view = network();
        if (view == null) {
            setStatus("nooutput");
            return;
        }
        List<List<StackKey>> plan = cachedPlan(view, server);
        Map<StackKey, Long> stock = view.itemContents();
        taken.clear();
        owed.clear();
        ItemStack toolWithFortune = withBonusFortune(server, toolStack);
        boolean charged = charge(toolStack);
        int budget = amount;
        carry = 0;
        long started = System.nanoTime();
        boolean brokeAny = false;
        boolean budgetStarted = false;
        try {
            while (budget > 0) {
                if (budgetStarted && System.nanoTime() - started > BREAK_BUDGET_NANOS) {
                    carry = budget;
                    break;
                }
                boolean progress = false;
                for (int offset = 0; offset < FILTER_SLOTS && budget > 0; offset++) {
                    int slot = (next + offset) % FILTER_SLOTS;
                    if (filters[slot] == null) continue;
                    StackKey key = turn(slot, plan);
                    if (key == null) {
                        setStatus("empty");
                        continue;
                    }
                    if (breakOne(view, server, pos, key, toolWithFortune, output, stock, budget)) {
                        next = (slot + 1) % FILTER_SLOTS;
                        budget--;
                        broken++;
                        progress = true;
                        brokeAny = true;
                        budgetStarted = true;
                        if (!wearTool(server) || toolSpent()) budget = 0;
                        break;
                    }
                }
                if (!progress) break;
            }
        } finally {
            // 1.7.1: reserved materials are settled even when the loop throws.
            for (Map.Entry<StackKey, int[]> entry : owed.entrySet()) {
                settle(view, entry.getKey(), entry.getValue());
            }
            owed.clear();
        }
        if (!charged) setStatus("noenergy");
        if (!brokeAny) {
            if (status.isEmpty()) setStatus("idle");
        } else {
            lastWorkedAt = server.getGameTime();
            setStatus(tool().isEmpty() ? "notool" : "working");
        }
    }

    private List<List<StackKey>> cachedPlan(SccNetworkView view, ServerLevel level) {
        long now = level.getGameTime();
        if (planCache != null && now - planAt < PLAN_TTL && now >= planAt) return planCache;
        planAt = now;
        planCache = plan(view, level);
        return planCache;
    }

    private List<List<StackKey>> plan(SccNetworkView view, ServerLevel level) {
        List<List<StackKey>> slots = new ArrayList<>(FILTER_SLOTS);
        List<Integer> tagSlots = new ArrayList<>(FILTER_SLOTS);
        boolean anyDeny = anyDeny();
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            String filter = filters[slot];
            if (filter == null || ItemFilter.denied(filter)) {
                slots.add(null);
            } else if (ItemFilter.tagOf(filter) != null) {
                slots.add(new ArrayList<>(4));
                tagSlots.add(slot);
            } else {
                Item icon = ItemFilter.iconOf(filter);
                slots.add(icon != null && (!anyDeny || !vetoed(new ItemStack(icon)))
                        ? List.of(StackKey.of(icon)) : null);
            }
        }
        if (tagSlots.isEmpty()) return slots;
        for (Map.Entry<StackKey, Long> entry : view.itemContents().entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0L) continue;
            StackKey key = entry.getKey();
            if (Block.byItem(key.item()) == Blocks.AIR) continue;
            ItemStack display = key.display();
            if (anyDeny && vetoed(display)) continue;
            for (int slot : tagSlots) {
                if (matcher(slot).accepts(display)) ((List<StackKey>) slots.get(slot)).add(key);
            }
        }
        for (int slot : tagSlots) {
            if (slots.get(slot).isEmpty()) slots.set(slot, null);
        }
        return slots;
    }

    @Nullable
    private StackKey turn(int slot, List<List<StackKey>> plan) {
        List<StackKey> keys = plan.get(slot);
        if (keys == null || keys.isEmpty()) return null;
        int index = Math.floorMod(tagTurn[slot], keys.size());
        tagTurn[slot] = index + 1;
        return keys.get(index);
    }

    private boolean breakOne(SccNetworkView view, ServerLevel level, BlockPos pos, StackKey key,
                             ItemStack fortuneTool, SccItemHandler output,
                             Map<StackKey, Long> stock, int amount) {
        if (key == null) return false;
        long available = stock.getOrDefault(key, 0L) - taken.getOrDefault(key, 0L);
        if (available <= 0L) {
            setStatus("empty");
            return false;
        }
        Block block = Block.byItem(key.item());
        if (block == Blocks.AIR) {
            setStatus("noblock");
            return false;
        }
        Object sampleKey = DropSampler.key(block, fortuneTool, level.dimension());
        List<ItemStack> drops = DropSampler.roll(sampleKey, level.getRandom(),
                () -> simulate(level, pos, block, fortuneTool));
        if (drops.isEmpty()) {
            setStatus("nodrops");
            return false;
        }
        if (!fits(output, drops)) {
            setStatus("full");
            return false;
        }
        if (!consume(view, key, amount)) {
            setStatus("empty");
            taken.merge(key, stock.getOrDefault(key, 0L), Long::sum);
            return false;
        }
        taken.merge(key, 1L, Long::sum);
        for (ItemStack drop : drops) {
            ItemStack remainder = output.insertItemAnySlot(drop.copy(), false);
            if (!remainder.isEmpty()) {
                // 1.7.1: a network that refuses the overflow must not destroy it.
                ItemStack refused = view.insert(remainder, false);
                if (!refused.isEmpty()) Block.popResource(level, pos.above(), refused);
            }
        }
        return true;
    }

    private boolean consume(SccNetworkView view, StackKey key, int amount) {
        int[] reservation = owed.computeIfAbsent(key, ignored -> new int[2]);
        if (reservation[1] >= reservation[0]) {
            settle(view, key, reservation);
            ItemStack extracted = view.extractFree(key, key.display(), Math.max(1, amount), true);
            reservation[0] = extracted.getCount();
            if (reservation[0] <= 0) return false;
        }
        reservation[1]++;
        return true;
    }

    private void settle(SccNetworkView view, StackKey key, int[] reservation) {
        int remaining = reservation[1];
        reservation[0] = 0;
        reservation[1] = 0;
        for (int attempt = 0; remaining > 0 && attempt < 16; attempt++) {
            ItemStack extracted = view.extractFree(key, key.display(), remaining, false);
            if (extracted.isEmpty()) break;
            remaining -= extracted.getCount();
        }
        if (remaining > 0) {
            SccLog.warn("breaking", "the network gave " + remaining + "x " + key
                    + " less than promised to the breaking calculator at " + worldPosition);
        }
    }

    private List<ItemStack> simulate(ServerLevel level, BlockPos pos, Block block, ItemStack tool) {
        try {
            BlockState state = block.defaultBlockState();
            List<ItemStack> drops = new ArrayList<>(!ProtectedOres.is(state)
                    ? Block.getDrops(state, level, pos, null, null, tool)
                    : (tool.isCorrectToolForDrops(state) ? ProtectedOres.drops(level, pos, state, tool) : List.of()));
            return DropEvents.apply(level, pos, state, drops, tool, null);
        } catch (Throwable error) {
            SccLog.caught("breaking", "compute drops for " + BuiltInRegistries.BLOCK.getKey(block), error);
            return List.of();
        }
    }

    private ItemStack withBonusFortune(ServerLevel level, ItemStack stack) {
        int bonus = bonusFortune();
        if (bonus <= 0) return stack;
        try {
            Holder<Enchantment> fortune = level.registryAccess()
                    .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE);
            int current = EnchantmentHelper.getItemEnchantmentLevel(fortune, stack);
            if (current <= 0) return stack;
            ItemStack copy = stack.copy();
            EnchantmentHelper.updateEnchantments(copy, mutable -> mutable.set(fortune, current + bonus));
            return copy;
        } catch (Throwable error) {
            SccLog.caught("breaking", "set fortune bonus", error);
            return stack;
        }
    }

    private static boolean fits(SccItemHandler output, List<ItemStack> drops) {
        for (ItemStack drop : drops) {
            if (!output.insertItemAnySlot(drop.copy(), true).isEmpty()) return false;
        }
        return true;
    }

    @Nullable
    private static SccItemHandler outputAbove(Level level, BlockPos pos) {
        return PlatformCapabilities.getItemHandler(level, pos.above(), Direction.DOWN);
    }

    private void setStatus(String value) {
        if (status.equals(value)) return;
        status = value;
        sync();
    }

    public void dropTool(Level level, BlockPos pos) {
        ItemStack stack = tool.extractItem(0, 64, false);
        if (!stack.isEmpty()) Block.popResource(level, pos, stack);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("tool", tool.serializeNBT(registries));
        tag.putString("state", status);
        tag.putInt("redstone", redstone);
        tag.putBoolean("keepTool", keepTool);
        if (overdriveOn) tag.putBoolean("overdrive", true);
        if (odStep > 0) tag.putInt("odStep", odStep);
        if (odCredit > 0) tag.putInt("odCredit", odCredit);
        if (odStarved) tag.putBoolean("odStarved", true);
        ListTag entries = new ListTag();
        for (String filter : filters) entries.add(StringTag.valueOf(filter == null ? "" : filter));
        tag.put("filterEntries", entries);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("tool")) tool.deserializeNBT(registries, tag.getCompound("tool"));
        status = tag.getString("state");
        redstone = Math.floorMod(tag.getInt("redstone"), 3);
        keepTool = !tag.contains("keepTool") || tag.getBoolean("keepTool");
        overdriveOn = tag.getBoolean("overdrive");
        odStep = Math.max(0, Math.min(BreakingOverdrive.STEPS, tag.getInt("odStep")));
        odCredit = Math.max(0, tag.getInt("odCredit"));
        odStarved = tag.getBoolean("odStarved");
        Arrays.fill(filters, null);
        Arrays.fill(matchers, null);
        Arrays.fill(tagTurn, 0);
        if (!tag.contains("filterEntries")) {
            ListTag legacy = tag.getList("filters", 10);
            for (int index = 0; index < legacy.size(); index++) {
                CompoundTag entry = legacy.getCompound(index);
                int slot = entry.getInt("slot");
                if (slot < 0 || slot >= FILTER_SLOTS) continue;
                ResourceLocation id = ResourceLocation.tryParse(entry.getString("id"));
                if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                    filters[slot] = ItemFilter.itemEntry(BuiltInRegistries.ITEM.get(id));
                }
            }
        } else {
            ListTag entries = tag.getList("filterEntries", 8);
            for (int slot = 0; slot < Math.min(FILTER_SLOTS, entries.size()); slot++) {
                String value = entries.getString(slot);
                filters[slot] = !value.isEmpty() && value.length() <= ItemFilter.MAX_LENGTH ? value : null;
            }
        }
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Nullable
    public static BreakingCalculatorBlockEntity findAt(Level level, BlockPos pos) {
        return findAt(level, pos, null);
    }

    @Nullable
    public static BreakingCalculatorBlockEntity findAt(Level level, BlockPos pos, @Nullable Direction preferredSide) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof BreakingCalculatorBlockEntity calculator) return calculator;
        if (entity instanceof SccCableBusBlockEntity bus) {
            Direction side = preferredSide != null ? preferredSide : bus.lastMenuSide();
            if (side != null && bus.part(side) instanceof BreakingCalculatorBlockEntity calculator) return calculator;
            for (BlockEntity part : bus.parts()) {
                if (part instanceof BreakingCalculatorBlockEntity calculator) return calculator;
            }
        }
        return null;
    }
}
