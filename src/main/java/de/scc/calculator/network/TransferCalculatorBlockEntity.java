package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.Arrays;

/**
 * Transfer Calculator: bounded item, fluid and energy movement between the SCC
 * network and the inventories adjacent to it.
 *
 * <p>Two 27-slot filter lists (import/export) keep the original whitelist,
 * blacklist, deny, keep-count and tag semantics. Mode, redstone gating and
 * per-side routing are persisted. A filter can also carry an aspect
 * (fluid/chemical/source) exactly like the original: the aspect slots are
 * excluded from plain item matching and are persisted in NBT. Chemicals and
 * source items degrade to their original behaviour without Mekanism and
 * Ars Nouveau (no handler is ever detected). "Craft missing" orders absent
 * export filters through the terminal's order book ({@link FuelOrders}); the
 * original's client export planner is not part of the port, so the order is
 * placed directly.</p>
 */
public class TransferCalculatorBlockEntity extends SccNetworkBlockEntity {
    public static final int FILTER_SLOTS = 27;
    public static final int LIST_IMPORT = 0;
    public static final int LIST_EXPORT = 1;
    public static final int MODE_IMPORT = 0;
    public static final int MODE_EXPORT = 1;
    public static final int MODE_BOTH = 2;
    public static final int REDSTONE_IGNORE = 0;
    public static final int REDSTONE_HIGH = 1;
    public static final int REDSTONE_LOW = 2;
    public static final int KEEP_MAX = 9999;

    final ItemStack[][] filters = new ItemStack[2][FILTER_SLOTS];
    final String[][] tags = new String[2][FILTER_SLOTS];
    final ItemFilter[][] matchers = new ItemFilter[2][FILTER_SLOTS];
    final int[][] tagTurn = new int[2][FILTER_SLOTS];
    final boolean[][] deny = new boolean[2][FILTER_SLOTS];
    final boolean[][] exact = new boolean[2][FILTER_SLOTS];
    final boolean[][] asFluid = new boolean[2][FILTER_SLOTS];
    final boolean[][] asChemical = new boolean[2][FILTER_SLOTS];
    final String[][] chemIds = new String[2][FILTER_SLOTS];
    final boolean[][] asSource = new boolean[2][FILTER_SLOTS];
    final int[][] keep = new int[2][FILTER_SLOTS];
    final int[] denyCount = new int[2];
    final ProcessingCalculatorSideModes sides = new ProcessingCalculatorSideModes();
    final TransferCalculatorMovement movement = new TransferCalculatorMovement(this);
    int mode;
    int redstone;
    boolean importBlacklist;
    boolean orderLoud;
    boolean energyMode;
    boolean craftExports;
    int orderCooldown;
    String status = "";
    int cooldown;
    int nextImport;

    public TransferCalculatorBlockEntity(BlockPos pos, BlockState state) {
        this(ProcessingCalculatorRegistry.TRANSFER_BE.get(), pos, state);
    }

    protected TransferCalculatorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        for (ItemStack[] list : filters) Arrays.fill(list, ItemStack.EMPTY);
    }

    public SccTier tierFromBlock() {
        return getBlockState().getBlock() instanceof TransferCalculatorBlock calculator
                ? calculator.tier() : SccTier.BASIC;
    }

    public Direction facing() {
        BlockState state = getBlockState();
        return state.hasProperty(TransferCalculatorBlock.FACING)
                ? state.getValue(TransferCalculatorBlock.FACING) : Direction.NORTH;
    }

    public BlockPos machinePos() {
        return worldPosition.relative(facing());
    }

    @Override public boolean canConnect(Direction face) {
        return face != null && face != facing();
    }

    public SccNetworkView networkView() {
        if (level == null) return SccNetworkView.empty(null, worldPosition);
        SccNetworkView cached = SccNetworkCache.peek(level, worldPosition);
        if (cached != null && !cached.nodes().isEmpty()) return cached;
        if (sccHost() != null) return SccNetworkCache.view(level, sccHost().getBlockPos());
        for (Direction side : Direction.values()) {
            BlockPos neighbor = worldPosition.relative(side);
            if (level.getBlockEntity(neighbor) instanceof SccCableBusBlockEntity
                    || level.getBlockEntity(neighbor) instanceof SccCableBlockEntity
                    || level.getBlockState(neighbor).getBlock() instanceof SccCableBlock) {
                return SccNetworkCache.view(level, neighbor);
            }
        }
        return SccNetworkCache.view(level, worldPosition);
    }

    // ------------------------------------------------------------------ filters

    public ItemStack filter(int list, int slot) {
        return valid(list, slot) ? filters[list][slot] : ItemStack.EMPTY;
    }

    public void setFilter(int list, int slot, ItemStack stack) {
        wake();
        if (!valid(list, slot)) return;
        if (stack == null || stack.isEmpty()) keep[list][slot] = 0;
        ItemStack value = stack == null ? ItemStack.EMPTY : stack.copyWithCount(1);
        if (!value.isEmpty() && indexOfSameFilter(list, value) >= 0) return;
        filters[list][slot] = value;
        if (value.isEmpty() && deny[list][slot]) {
            deny[list][slot] = false;
            denyCount[list]--;
        }
        tags[list][slot] = null;
        matchers[list][slot] = null;
        tagTurn[list][slot] = 0;
        asFluid[list][slot] = false;
        asChemical[list][slot] = false;
        asSource[list][slot] = false;
        chemIds[list][slot] = null;
        exact[list][slot] = false;
        setChanged();
        sync();
    }

    public boolean addFilter(int list, ItemStack stack) {
        if (stack == null || stack.isEmpty() || !validList(list)) return false;
        if (indexOfSameFilter(list, stack) >= 0) return false;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (filters[list][slot].isEmpty()) {
                filters[list][slot] = stack.copyWithCount(1);
                setChanged();
                sync();
                return true;
            }
        }
        return false;
    }

    public int indexOfFilter(int list, ItemStack stack) {
        if (stack == null || stack.isEmpty() || !validList(list)) return -1;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (asFluid[list][slot] || asChemical[list][slot] || asSource[list][slot]) continue;
            if (matches(list, slot, stack)) return slot;
        }
        return -1;
    }

    private int indexOfSameFilter(int list, ItemStack stack) {
        if (stack == null || stack.isEmpty() || !validList(list)) return -1;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (asFluid[list][slot] || asChemical[list][slot] || asSource[list][slot]) continue;
            if (tags[list][slot] != null) continue;
            if (ItemStack.isSameItemSameComponents(filters[list][slot], stack)) return slot;
        }
        return -1;
    }

    public boolean filterDenied(int list, int slot) {
        return valid(list, slot) && deny[list][slot];
    }

    public boolean toggleFilterDeny(int list, int slot) {
        if (!valid(list, slot) || filters[list][slot].isEmpty()) return false;
        deny[list][slot] = !deny[list][slot];
        denyCount[list] += deny[list][slot] ? 1 : -1;
        setChanged();
        sync();
        return deny[list][slot];
    }

    public boolean filterIsExact(int list, int slot) {
        return valid(list, slot) && exact[list][slot];
    }

    public boolean toggleFilterExact(int list, int slot) {
        if (!valid(list, slot) || filters[list][slot].isEmpty()) return false;
        if (tags[list][slot] != null || asFluid[list][slot] || asChemical[list][slot] || asSource[list][slot]) return false;
        exact[list][slot] = !exact[list][slot];
        setChanged();
        sync();
        return exact[list][slot];
    }

    /** 0 = plain item, 1 = fluid, 2 = chemical, 3 = source (original aspect order). */
    public int filterAspect(int list, int slot) {
        if (!valid(list, slot)) return 0;
        if (asFluid[list][slot]) return 1;
        if (asChemical[list][slot]) return 2;
        return asSource[list][slot] ? 3 : 0;
    }

    public boolean filterIsFluid(int list, int slot) {
        return filterAspect(list, slot) == 1;
    }

    public boolean filterIsChemical(int list, int slot) {
        return filterAspect(list, slot) == 2;
    }

    @Nullable public String filterChemical(int list, int slot) {
        return valid(list, slot) && asChemical[list][slot] ? chemIds[list][slot] : null;
    }

    public boolean filterIsSource(int list, int slot) {
        return filterAspect(list, slot) == 3;
    }

    @Nullable public String filterTag(int list, int slot) {
        return valid(list, slot) ? tags[list][slot] : null;
    }

    public void setFilterTag(int list, int slot, @Nullable String tag) {
        wake();
        if (!valid(list, slot) || filters[list][slot].isEmpty()) return;
        tags[list][slot] = tag != null && !tag.isBlank() ? tag : null;
        matchers[list][slot] = null;
        tagTurn[list][slot] = 0;
        if (tags[list][slot] != null) {
            asFluid[list][slot] = false;
            asChemical[list][slot] = false;
            asSource[list][slot] = false;
            chemIds[list][slot] = null;
            exact[list][slot] = false;
        }
        setChanged();
        sync();
    }

    /**
     * Cycles the filter aspect (none -> fluid -> chemical -> source) over the
     * aspects this stack actually provides. The original checked NeoForge
     * capabilities; Fabric checks {@link FluidStorage#ITEM} and the port's
     * synthetic substance item. Ars Nouveau is not part of the port, so source
     * is never detected (exactly the original without that mod).
     */
    public boolean toggleFilterFluid(int list, int slot) {
        wake();
        if (!valid(list, slot) || tags[list][slot] != null) return false;
        ItemStack filter = filters[list][slot];
        Fluid fluid = fluidOf(filter);
        String chemical = SubstanceItem.chemicalOf(filter);
        boolean source = false;
        if (fluid == null && chemical == null && !source) {
            boolean had = asFluid[list][slot] || asChemical[list][slot] || asSource[list][slot];
            asFluid[list][slot] = false;
            asChemical[list][slot] = false;
            asSource[list][slot] = false;
            chemIds[list][slot] = null;
            if (had) {
                setChanged();
                sync();
            }
            return false;
        }
        int current = filterAspect(list, slot);
        boolean[] available = new boolean[]{true, fluid != null, chemical != null, source};
        int next = 0;
        for (int aspect = current + 1; aspect <= 3; aspect++) {
            if (available[aspect]) {
                next = aspect;
                break;
            }
        }
        asFluid[list][slot] = next == 1;
        asChemical[list][slot] = next == 2;
        asSource[list][slot] = next == 3;
        chemIds[list][slot] = asChemical[list][slot] ? chemical : null;
        if (next != 0) exact[list][slot] = false;
        setChanged();
        sync();
        return next != 0;
    }

    public int keep(int list, int slot) {
        return valid(list, slot) ? keep[list][slot] : 0;
    }

    public void setKeep(int list, int slot, int value) {
        wake();
        if (!valid(list, slot)) return;
        keep[list][slot] = Math.max(0, Math.min(KEEP_MAX, value));
        setChanged();
        sync();
    }

    boolean matches(int list, int slot, ItemStack stack) {
        if (deny[list][slot]) return false;
        if (!hits(list, slot, stack)) return false;
        return denyCount[list] <= 0 || !vetoed(list, stack);
    }

    private boolean vetoed(int list, ItemStack stack) {
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (deny[list][slot] && hits(list, slot, stack)) return true;
        }
        return false;
    }

    private boolean hits(int list, int slot, ItemStack stack) {
        ItemStack filter = filters[list][slot];
        if (filter.isEmpty()) return false;
        String tag = tags[list][slot];
        if (tag == null) {
            return exact[list][slot]
                    ? ItemStack.isSameItemSameComponents(filter, stack)
                    : filter.getItem() == stack.getItem();
        }
        ItemFilter matcher = matchers[list][slot];
        if (matcher == null) {
            matcher = new ItemFilter();
            matcher.set(0, ItemFilter.tagEntry(tag, null));
            matchers[list][slot] = matcher;
        }
        return matcher.accepts(stack);
    }

    /** Original whitelist/blacklist rule: an all-empty list allows everything. */
    public boolean allowed(int list, ItemStack stack) {
        if (denyCount[list] > 0 && vetoed(list, stack)) return list == LIST_IMPORT && importBlacklist;
        boolean hasPositive = false;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            if (filters[list][slot].isEmpty() || deny[list][slot]) continue;
            hasPositive = true;
            if (!asSource[list][slot] && !asFluid[list][slot] && !asChemical[list][slot]
                    && matches(list, slot, stack)) {
                return list != LIST_IMPORT || !importBlacklist;
            }
        }
        return !hasPositive || (list == LIST_IMPORT && importBlacklist);
    }

    // ------------------------------------------------------------ configuration

    public int mode() { return mode; }

    public void setMode(int value) {
        wake();
        int previous = mode;
        mode = Math.floorMod(value, 3);
        if (previous != mode) {
            if (mode == MODE_EXPORT && emptyList(LIST_EXPORT) && !emptyList(LIST_IMPORT) && !importBlacklist) {
                copyList(LIST_IMPORT, LIST_EXPORT);
            } else if (mode == MODE_IMPORT && emptyList(LIST_IMPORT) && !emptyList(LIST_EXPORT)) {
                copyList(LIST_EXPORT, LIST_IMPORT);
                importBlacklist = false;
            }
        }
        status = "";
        setChanged();
        sync();
    }

    private void copyList(int from, int to) {
        denyCount[to] = 0;
        for (int slot = 0; slot < FILTER_SLOTS; slot++) {
            filters[to][slot] = filters[from][slot].copy();
            tags[to][slot] = tags[from][slot];
            matchers[to][slot] = null;
            tagTurn[to][slot] = 0;
            deny[to][slot] = deny[from][slot];
            if (deny[to][slot]) denyCount[to]++;
            asFluid[to][slot] = asFluid[from][slot];
            asChemical[to][slot] = asChemical[from][slot];
            asSource[to][slot] = asSource[from][slot];
            chemIds[to][slot] = chemIds[from][slot];
            exact[to][slot] = exact[from][slot];
            keep[to][slot] = keep[from][slot];
        }
    }

    private boolean emptyList(int list) {
        for (ItemStack stack : filters[list]) if (!stack.isEmpty()) return false;
        return true;
    }

    public int redstone() { return redstone; }

    public void setRedstone(int value) {
        wake();
        redstone = Math.floorMod(value, 3);
        status = "";
        setChanged();
        sync();
    }

    public boolean importBlacklist() { return importBlacklist; }

    public void setImportBlacklist(boolean value) {
        wake();
        importBlacklist = value;
        setChanged();
        sync();
    }

    public boolean quiet() { return !orderLoud; }

    public void toggleQuiet() {
        orderLoud = !orderLoud;
        setChanged();
        sync();
    }

    public boolean craftExports() { return craftExports; }

    public void setCraftExports(boolean value) {
        wake();
        if (craftExports == value) return;
        craftExports = value;
        setChanged();
        sync();
    }

    public boolean energyMode() { return energyMode; }

    public void setEnergyMode(boolean value) {
        wake();
        if (energyMode == value) return;
        energyMode = value;
        status = "";
        setChanged();
        sync();
    }

    /** Resolves the calculator at a position, including parts hosted inside a Cable Bus. */
    public static @Nullable TransferCalculatorBlockEntity findAt(Level level, BlockPos pos) {
        return findAt(level, pos, null);
    }

    public static @Nullable TransferCalculatorBlockEntity findAt(Level level, BlockPos pos,
                                                                  @Nullable Direction preferredSide) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        net.minecraft.world.level.block.entity.BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof TransferCalculatorBlockEntity transfer) return transfer;
        if (entity instanceof SccCableBusBlockEntity bus) {
            Direction side = preferredSide != null ? preferredSide : bus.lastMenuSide();
            if (side != null && bus.part(side) instanceof TransferCalculatorBlockEntity transfer) return transfer;
            for (net.minecraft.world.level.block.entity.BlockEntity part : bus.parts()) {
                if (part instanceof TransferCalculatorBlockEntity transfer) return transfer;
            }
        }
        return null;
    }

    public int sideMode(int resource, Direction side) { return sides.get(resource, side); }

    public boolean sidesManual(int resource) { return sides.manual(resource); }

    public void cycleSide(int resource, Direction side, boolean backwards) {
        sides.cycle(resource, side, false, backwards);
        sidesChanged();
    }

    public void cycleAllSides(int resource) {
        sides.cycleAll(resource, false);
        sidesChanged();
    }

    public void sidesOff(int resource) {
        sides.allOff(resource);
        sidesChanged();
    }

    public void sidesAuto(int resource) {
        sides.reset(resource);
        sidesChanged();
    }

    private void sidesChanged() {
        wake();
        status = "";
        setChanged();
        sync();
    }

    public String status() { return status; }

    public int batch() {
        return Math.min(4096, 32 * Math.max(1, tierFromBlock().parallelJobs));
    }

    public void wake() {
        cooldown = 0;
    }

    // -------------------------------------------------------------------- tick

    public static void serverTick(Level level, BlockPos pos, BlockState state, TransferCalculatorBlockEntity transfer) {
        if (level == null || level.isClientSide || transfer.isRemoved()) return;
        if (transfer.orderCooldown > 0) transfer.orderCooldown--;
        if (transfer.cooldown-- > 0) return;
        transfer.cooldown = Math.max(1, transfer.tierFromBlock().ticksPerOperation);
        boolean moved = transfer.movement.work(level);
        transfer.applyActive(moved);
    }

    /**
     * Original {@code orderMissing} ({@code ExportOrders.join} + {@code FuelOrders.request}).
     * The port has no client export planner, so the missing amount is queued
     * directly on the terminal's order book; without a terminal nothing
     * happens, exactly like the original.
     */
    void orderMissingExports(SccNetworkView view, Storage<ItemVariant> items, int budget) {
        if (!craftExports || orderCooldown > 0 || level == null || budget <= 0) return;
        for (int slot = 0; slot < FILTER_SLOTS && orderCooldown <= 0; slot++) {
            ItemStack filter = filters[LIST_EXPORT][slot];
            if (filter.isEmpty() || deny[LIST_EXPORT][slot] || tags[LIST_EXPORT][slot] != null
                    || asFluid[LIST_EXPORT][slot] || asChemical[LIST_EXPORT][slot] || asSource[LIST_EXPORT][slot]) {
                continue;
            }
            StackKey key = StackKey.of(filter);
            if (key == null || view.count(key) > 0) continue;
            ItemStack wanted = key.display().copy();
            if (wanted.isEmpty()) continue;
            wanted.setCount(Math.min(budget, Math.max(1, wanted.getMaxStackSize())));
            int room = wanted.getCount() - TransferCalculatorMovement.insertInto(items, wanted, true).getCount();
            if (room <= 0) continue;
            int cap = Math.min(batch(), 32 * SccTier.NEUTRON_STAR.parallelJobs);
            if (FuelOrders.request(level, worldPosition, view, key, Math.min(room, cap),
                    FuelOrders.withSide(FuelOrders.EXPORT_ROW, facing().ordinal()))) {
                orderCooldown = 200;
                setStatus("ordering");
            }
        }
    }

    void setStatus(String value) {
        if (status.equals(value)) return;
        status = value;
        if (!quiet() && !value.isEmpty() && !"working".equals(value) && !"idle".equals(value)) {
            de.scc.calculator.SccLog.warn("transfer", "Transfer Calculator at "
                    + worldPosition.toShortString() + ": " + value);
        }
        sync();
    }

    void applyActive(boolean active) {
        BlockState state = getBlockState();
        if (!state.hasProperty(TransferCalculatorBlock.ACTIVE)
                || state.getValue(TransferCalculatorBlock.ACTIVE) == active) return;
        BlockState next = state.setValue(TransferCalculatorBlock.ACTIVE, active);
        if (sccHost() != null && sccHostSide() != null) sccHost().updatePartState(sccHostSide(), next);
        else if (level != null) level.setBlock(worldPosition, next, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    static boolean validList(int list) { return list == LIST_IMPORT || list == LIST_EXPORT; }
    static boolean valid(int list, int slot) { return validList(list) && slot >= 0 && slot < FILTER_SLOTS; }

    /** Fluid carried by a filter stack, the Fabric equivalent of the original {@code fluidOf}. */
    @Nullable
    static Fluid fluidOf(ItemStack stack) {
        Fluid substance = SubstanceItem.fluidOf(stack);
        if (substance != null) return substance;
        if (stack == null || stack.isEmpty()) return null;
        try {
            Storage<FluidVariant> storage = ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM);
            if (storage == null) return null;
            try (Transaction transaction = Transaction.openOuter()) {
                for (StorageView<FluidVariant> view : storage) {
                    if (!view.isResourceBlank() && view.getAmount() > 0L) return view.getResource().getFluid();
                }
            }
        } catch (Throwable ignored) {
            // Unregistered item or no fluid component.
        }
        return null;
    }

    // ------------------------------------------------------- machine endpoints

    @Nullable Storage<ItemVariant> targetItems(Level level) {
        if (!level.hasChunkAt(machinePos())) return null;
        Direction side = facing().getOpposite();
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, machinePos(), side);
        if (storage == null && level.getBlockEntity(machinePos()) instanceof Container container) {
            storage = InventoryStorage.of(container, side);
        }
        return storage;
    }

    @Nullable Storage<FluidVariant> targetFluids(Level level) {
        if (!level.hasChunkAt(machinePos())) return null;
        return FluidStorage.SIDED.find(level, machinePos(), facing().getOpposite());
    }

    @Nullable EnergyStorage targetEnergy(Level level) {
        if (!level.hasChunkAt(machinePos())) return null;
        return EnergyStorage.SIDED.find(level, machinePos(), facing().getOpposite());
    }

    long drawNetworkEnergy(long amount, boolean simulate) {
        return SccPowerGrid.draw(networkView(), SccPowerGrid.EXPORT, amount, simulate);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("mode", mode);
        tag.putInt("redstone", redstone);
        tag.putBoolean("blacklist", importBlacklist);
        if (orderLoud) tag.putBoolean("orderLoud", true);
        tag.putBoolean("energy", energyMode);
        tag.putBoolean("craftExports", craftExports);
        tag.putString("state", status);
        tag.put("sides", sides.save());
        ListTag list = new ListTag();
        for (int filterList = 0; filterList < 2; filterList++) {
            for (int slot = 0; slot < FILTER_SLOTS; slot++) {
                if (filters[filterList][slot].isEmpty() && keep[filterList][slot] == 0
                        && !deny[filterList][slot] && !exact[filterList][slot]
                        && !asFluid[filterList][slot] && !asChemical[filterList][slot]
                        && !asSource[filterList][slot] && tags[filterList][slot] == null) continue;
                CompoundTag entry = new CompoundTag();
                entry.putInt("list", filterList);
                entry.putInt("slot", slot);
                if (!filters[filterList][slot].isEmpty()) {
                    entry.put("filter", filters[filterList][slot].save(registries));
                }
                entry.putBoolean("deny", deny[filterList][slot]);
                entry.putBoolean("exact", exact[filterList][slot]);
                entry.putBoolean("fluid", asFluid[filterList][slot]);
                if (asChemical[filterList][slot]) {
                    entry.putBoolean("chem", true);
                    if (chemIds[filterList][slot] != null) entry.putString("chemId", chemIds[filterList][slot]);
                }
                if (asSource[filterList][slot]) entry.putBoolean("source", true);
                if (tags[filterList][slot] != null) entry.putString("tag", tags[filterList][slot]);
                entry.putInt("keep", keep[filterList][slot]);
                list.add(entry);
            }
        }
        tag.put("filters", list);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        mode = Math.floorMod(tag.getInt("mode"), 3);
        redstone = Math.floorMod(tag.getInt("redstone"), 3);
        importBlacklist = tag.getBoolean("blacklist");
        orderLoud = tag.getBoolean("orderLoud");
        energyMode = tag.getBoolean("energy");
        craftExports = tag.getBoolean("craftExports");
        status = tag.getString("state");
        sides.load(tag.getCompound("sides"));
        for (int list = 0; list < 2; list++) {
            Arrays.fill(filters[list], ItemStack.EMPTY);
            Arrays.fill(tags[list], null);
            Arrays.fill(matchers[list], null);
            Arrays.fill(tagTurn[list], 0);
            Arrays.fill(deny[list], false);
            Arrays.fill(exact[list], false);
            Arrays.fill(asFluid[list], false);
            Arrays.fill(asChemical[list], false);
            Arrays.fill(chemIds[list], null);
            Arrays.fill(asSource[list], false);
            Arrays.fill(keep[list], 0);
            denyCount[list] = 0;
        }
        ListTag list = tag.getList("filters", 10);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            int filterList = entry.getInt("list");
            int slot = entry.getInt("slot");
            if (!valid(filterList, slot)) continue;
            if (entry.contains("filter")) {
                filters[filterList][slot] = ItemStack.parseOptional(registries, entry.getCompound("filter"));
            }
            deny[filterList][slot] = entry.getBoolean("deny");
            if (deny[filterList][slot]) denyCount[filterList]++;
            exact[filterList][slot] = entry.getBoolean("exact");
            keep[filterList][slot] = Math.max(0, Math.min(KEEP_MAX, entry.getInt("keep")));
            if (filters[filterList][slot].isEmpty()) continue;
            asFluid[filterList][slot] = entry.getBoolean("fluid");
            asChemical[filterList][slot] = entry.getBoolean("chem");
            asSource[filterList][slot] = entry.getBoolean("source");
            String chemical = entry.getString("chemId");
            chemIds[filterList][slot] = chemical.isEmpty() ? null : chemical;
            if (asChemical[filterList][slot] && chemIds[filterList][slot] == null) {
                asChemical[filterList][slot] = false;
            }
            String filterTag = entry.getString("tag");
            tags[filterList][slot] = filterTag.isEmpty() ? null : filterTag;
            matchers[filterList][slot] = null;
            tagTurn[filterList][slot] = 0;
        }
        cooldown = 0;
        orderCooldown = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
