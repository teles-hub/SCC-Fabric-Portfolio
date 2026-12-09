package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Interface endpoint. Nine template slots are kept stocked from the network,
 * while the nine buffer slots are what other mods see. Items and fluids pushed
 * into the buffer go back into the network; templates are never consumed by
 * balancing. The original soul supply/accept mode and the
 * {@code scc:sees_whole_network} read-only handler are preserved.
 */
public final class InterfaceBlockEntity extends SccNetworkBlockEntity {
    public static final int SLOTS = 9;
    public static final int MAX_AMOUNT = 99999;
    public static final int SOUL_SUPPLY = 0;
    public static final int SOUL_ACCEPT = 1;
    public static final int SOUL_OFF = 2;
    public static final TagKey<Block> SEES_WHOLE_NETWORK =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "sees_whole_network"));

    private static final int EVERY = 10;
    private static final int FILL_ROUNDS = 8;
    /** Cap for the persisted return/pending overflow lists (items are never silently dropped). */
    private static final int MAX_QUEUED_STACKS = 256;

    private final InterfaceBuffer buffer = new InterfaceBuffer(SLOTS, this::limitOf, this::onBufferChanged);
    private final InterfaceFilter filter = new InterfaceFilter(SLOTS, this::onFilterChanged);
    private final InterfaceWholeNetworkHandler whole = new InterfaceWholeNetworkHandler(this);
    private final int[] amounts = new int[SLOTS];
    private final List<ItemStack> returns = new ArrayList<>();
    private final List<Integer> pendingCount = new ArrayList<>();
    @Nullable private List<ItemStack> pending;
    @Nullable private InterfaceFluidStorage fluids;
    @Nullable private UUID placedBy;
    private int cooldown;
    private int returnWait;
    private int soulMode = SOUL_SUPPLY;

    public InterfaceBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.INTERFACE.get(), pos, state);
    }

    // --- public state ---------------------------------------------------

    public int amount(int slot) {
        return slot >= 0 && slot < SLOTS ? amounts[slot] : 0;
    }

    public int held(int slot) {
        return buffer.amount(slot);
    }

    public void setAmount(int slot, int amount) {
        if (slot < 0 || slot >= SLOTS) return;
        amounts[slot] = Math.max(0, Math.min(MAX_AMOUNT, amount));
        setChanged();
        sync();
    }

    public InterfaceFilter filter() {
        return filter;
    }

    public InterfaceBuffer buffer() {
        return buffer;
    }

    public int soulMode() {
        return soulMode;
    }

    public void cycleSoulMode() {
        setSoulMode((soulMode + 1) % 3);
    }

    public void setSoulMode(int mode) {
        if (mode < 0 || mode > 2 || mode == soulMode) return;
        soulMode = mode;
        setChanged();
        sync();
        if (level != null && !level.isClientSide) {
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }
    }

    public void setPlacedBy(@Nullable UUID owner) {
        placedBy = owner;
        setChanged();
    }

    @Nullable public UUID placedBy() {
        return placedBy;
    }

    // --- handlers -------------------------------------------------------

    public SccItemHandler handler() {
        return buffer.outside();
    }

    public SccItemHandler handlerFor(@Nullable Direction direction) {
        if (direction != null && level != null && !level.isClientSide) {
            BlockPos target = worldPosition.relative(direction);
            if (level.isLoaded(target) && level.getBlockState(target).is(SEES_WHOLE_NETWORK)
                    && mayTakeWhole(networkView())) {
                return whole;
            }
        }
        return handler();
    }

    /** Fabric endpoint registered by the integration layer. */
    public Storage<ItemVariant> itemTransferStorage(@Nullable Direction direction) {
        if (direction != null && level != null && !level.isClientSide) {
            BlockPos target = worldPosition.relative(direction);
            if (level.isLoaded(target) && level.getBlockState(target).is(SEES_WHOLE_NETWORK)
                    && mayTakeWhole(networkView())) {
                return whole;
            }
        }
        return buffer;
    }

    public Storage<FluidVariant> fluidTransferStorage() {
        return fluids();
    }

    public InterfaceFluidStorage fluids() {
        if (fluids == null) fluids = new InterfaceFluidStorage(this);
        return fluids;
    }

    public List<Fluid> exportedFluids() {
        return filter.exportedFluids();
    }

    @Nullable
    public SoulHandler soulFor(@Nullable Direction direction) {
        if (soulMode == SOUL_OFF) return null;
        boolean supply = soulMode == SOUL_SUPPLY;
        return new SoulHandler() {
            private LongStoreHandler pool() {
                if (level == null || level.isClientSide || isRemoved()) return null;
                SccNetworkView view = networkView();
                return view.online() ? view.soulTransferStorage() : null;
            }
            @Override public long stored() {
                LongStoreHandler pool = pool();
                return pool == null ? 0L : pool.stored();
            }
            @Override public long capacity() {
                LongStoreHandler pool = pool();
                return pool == null ? 0L : pool.capacity();
            }
            @Override public long receive(long amount, boolean simulate) {
                if (supply) return 0L;
                LongStoreHandler pool = pool();
                return pool == null ? 0L : pool.receive(amount, simulate);
            }
            @Override public long extract(long amount, boolean simulate) {
                if (!supply) return 0L;
                LongStoreHandler pool = pool();
                return pool == null ? 0L : pool.extract(amount, simulate);
            }
        };
    }

    // --- network helpers used by the family helpers ---------------------

    SccNetworkView networkView() {
        Level level = this.level;
        if (level == null) return SccNetworkView.empty(null, worldPosition);
        SccNetworkView view = SccNetworkCache.view(level, worldPosition);
        if (view.online()) return view;
        // Until this part is registered in SccNetworkScanner, root the view at
        // an adjacent recognised node so a connected cable network is found.
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = worldPosition.relative(direction);
            if (!level.hasChunkAt(neighbor) || !SccNetworkScanner.isNode(level, neighbor)) continue;
            SccNetworkView adjacent = SccNetworkCache.view(level, neighbor);
            if (adjacent.online()) return adjacent;
        }
        return view;
    }

    @Nullable Storage<ItemVariant> networkItems() {
        SccNetworkView view = networkView();
        return view.online() ? view.itemTransferStorage() : null;
    }

    @Nullable Storage<FluidVariant> networkFluids() {
        SccNetworkView view = networkView();
        return view.online() ? view.fluidTransferStorage() : null;
    }

    public ItemStack extractFromNetwork(StackKey key, int amount, boolean simulate) {
        SccNetworkView view = networkView();
        if (key == null || amount <= 0) return ItemStack.EMPTY;
        return view.extract(key, key.display(), amount, simulate);
    }

    /** True when no Security Terminal on this network denies the saved owner. */
    private boolean mayTakeWhole(SccNetworkView view) {
        if (view == null || !view.online()) return true;
        Level world = level;
        if (world == null) return true;
        List<SecurityTerminalBlockEntity> terminals = new ArrayList<>();
        for (BlockPos node : view.nodes()) {
            if (!world.hasChunkAt(node)) continue;
            if (world.getBlockEntity(node) instanceof SecurityTerminalBlockEntity terminal) terminals.add(terminal);
            if (world.getBlockEntity(node) instanceof SccCableBusBlockEntity bus) {
                for (var part : bus.parts()) {
                    if (part instanceof SecurityTerminalBlockEntity terminal) terminals.add(terminal);
                }
            }
        }
        for (SecurityTerminalBlockEntity terminal : terminals) {
            if (!terminal.may(placedBy, SecurityTerminalAcl.Right.TAKE)) return false;
        }
        return true;
    }

    // --- tick -----------------------------------------------------------

    public static void serverTick(Level level, BlockPos pos, BlockState state, InterfaceBlockEntity entity) {
        if (level.isClientSide) return;
        if (entity.cooldown > 0) {
            entity.cooldown--;
            return;
        }
        entity.cooldown = EVERY;
        try {
            entity.flushReturns();
            entity.flushPending();
            entity.balance();
        } catch (RuntimeException error) {
            SccLog.caught("interface", "slots could not be balanced at " + pos, error);
        }
    }

    private void balance() {
        SccNetworkView view = networkView();
        if (!view.online()) return;
        int[] before = new int[SLOTS];
        for (int slot = 0; slot < SLOTS; slot++) before[slot] = buffer.amount(slot);

        for (int slot = 0; slot < SLOTS; slot++) {
            StackKey wanted = wantedAt(slot);
            ItemStack prototype = buffer.prototype(slot);
            int held = buffer.amount(slot);
            if (wanted == null) {
                if (held > 0) giveBack(view, slot, held);
                continue;
            }
            if (held > 0 && !wanted.equals(StackKey.of(prototype))) {
                giveBack(view, slot, held);
                continue;
            }
            int limit = limitOf(slot, wanted.display());
            if (held > limit) {
                giveBack(view, slot, held - limit);
                continue;
            }
            int missing = limit - held;
            int rounds = 0;
            while (missing > 0 && rounds++ < FILL_ROUNDS) {
                int chunk = Math.min(missing, Math.max(1, wanted.display().getMaxStackSize()));
                ItemStack pulled = view.extract(wanted, wanted.display(), chunk, false);
                if (pulled.isEmpty()) break;
                int added = buffer.add(slot, pulled, pulled.getCount());
                if (added < pulled.getCount()) {
                    view.insert(pulled.copyWithCount(pulled.getCount() - added), false);
                }
                if (added <= 0) break;
                missing -= added;
            }
        }

        for (int slot = 0; slot < SLOTS; slot++) {
            if (before[slot] != buffer.amount(slot)) {
                sync();
                break;
            }
        }
    }

    private void giveBack(SccNetworkView view, int slot, int amount) {
        ItemStack prototype = buffer.prototype(slot);
        if (prototype.isEmpty() || amount <= 0) return;
        int chunkLimit = Math.max(1, prototype.getMaxStackSize());
        int left = amount;
        while (left > 0) {
            ItemStack taken = buffer.take(slot, Math.min(chunkLimit, left));
            if (taken.isEmpty()) break;
            ItemStack remainder = view.insert(taken, false);
            if (!remainder.isEmpty()) {
                buffer.add(slot, remainder, remainder.getCount());
                break;
            }
            left -= taken.getCount();
        }
    }

    @Nullable
    private StackKey wantedAt(int slot) {
        ItemStack entry = filter.entry(slot);
        if (entry.isEmpty() || !filter.fluidEntry(slot).isBlank()) return null;
        try {
            return StackKey.of(entry.copyWithCount(1));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private int limitOf(int slot, @Nullable ItemStack stack) {
        if (slot < 0 || slot >= SLOTS) return 0;
        if (amounts[slot] > 0) return amounts[slot];
        return stack != null && !stack.isEmpty() ? Math.max(1, stack.getMaxStackSize()) : 64;
    }

    private void flushReturns() {
        if (returns.isEmpty() || level == null || level.isClientSide) return;
        SccNetworkView view = networkView();
        boolean online = view.online();
        if (!online && ++returnWait < 120) return;
        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack stack : returns) {
            if (!online) {
                Block.popResource(level, worldPosition.above(), stack.copy());
                continue;
            }
            ItemStack remainder = view.insert(stack.copy(), false);
            // A full network must not discard the return; retry it next pass.
            if (!remainder.isEmpty()) kept.add(remainder);
        }
        returns.clear();
        returns.addAll(kept);
        returnWait = 0;
        setChanged();
    }

    private void flushPending() {
        if (pending == null || pending.isEmpty()) {
            pending = null;
            pendingCount.clear();
            return;
        }
        SccNetworkView view = networkView();
        boolean online = view.online();
        List<ItemStack> kept = new ArrayList<>();
        List<Integer> keptCount = new ArrayList<>();
        for (int i = 0; i < pending.size(); i++) {
            ItemStack stack = pending.get(i);
            int left = i < pendingCount.size() ? pendingCount.get(i) : 0;
            if (stack.isEmpty() || left <= 0) continue;
            int chunk = Math.max(1, stack.getMaxStackSize());
            while (left > 0) {
                int moved = Math.min(chunk, left);
                ItemStack piece = stack.copyWithCount(moved);
                if (online) {
                    ItemStack remainder = view.insert(piece, false);
                    int accepted = moved - (remainder.isEmpty() ? 0 : remainder.getCount());
                    left -= accepted;
                    // Nothing (or only part) was accepted: keep the rest queued.
                    if (accepted < moved) break;
                } else if (level != null) {
                    Block.popResource(level, worldPosition.above(), piece);
                    left -= moved;
                } else {
                    break;
                }
            }
            if (left > 0) {
                kept.add(stack.copyWithCount(1));
                keptCount.add(left);
            }
        }
        pending = kept.isEmpty() ? null : kept;
        pendingCount.clear();
        pendingCount.addAll(keptCount);
        setChanged();
    }

    private void onBufferChanged() {
        if (level != null && level.isClientSide) return;
        setChanged();
    }

    private void onFilterChanged() {
        if (level != null && level.isClientSide) return;
        setChanged();
        sync();
    }

    // --- drops and persistence -----------------------------------------

    public void dropContents(Level level, BlockPos pos) {
        SccNetworkView view = null;
        try {
            SccNetworkView candidate = networkView();
            if (candidate.online()) view = candidate;
        } catch (RuntimeException error) {
            SccLog.caught("interface", "network for giving back at " + pos, error);
        }
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack prototype = buffer.prototype(slot);
            if (prototype.isEmpty()) continue;
            int chunk = Math.max(1, prototype.getMaxStackSize());
            while (buffer.amount(slot) > 0) {
                ItemStack taken = buffer.take(slot, chunk);
                if (taken.isEmpty()) break;
                ItemStack remainder = view == null ? taken : view.insert(taken, false);
                if (!remainder.isEmpty()) Block.popResource(level, pos, remainder);
            }
        }
        for (ItemStack stack : queuedContents()) Block.popResource(level, pos, stack);
        returns.clear();
        pending = null;
        pendingCount.clear();
    }

    /** Legacy upgrade returns plus queued pending stacks, in item form. */
    public List<ItemStack> queuedContents() {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : returns) if (!stack.isEmpty()) result.add(stack.copy());
        if (pending == null) return result;
        for (int i = 0; i < pending.size(); i++) {
            ItemStack prototype = pending.get(i);
            long left = i < pendingCount.size() ? pendingCount.get(i) : 0L;
            if (prototype.isEmpty() || left <= 0L) continue;
            int chunk = Math.max(1, prototype.getMaxStackSize());
            while (left > 0L) {
                int moved = (int) Math.min(chunk, left);
                result.add(prototype.copyWithCount(moved));
                left -= moved;
            }
        }
        return result;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("buffer", buffer.save(registries));
        if (placedBy != null) tag.putUUID("placedBy", placedBy);
        filter.save(tag, registries);
        boolean anyAmount = false;
        for (int amount : amounts) if (amount > 0) anyAmount = true;
        if (anyAmount) tag.putIntArray("amounts", amounts.clone());
        if (soulMode != SOUL_SUPPLY) tag.putInt("soulMode", soulMode);
        if (!returns.isEmpty()) {
            ListTag list = new ListTag();
            for (ItemStack stack : returns) list.add(stack.save(registries));
            tag.put("returns", list);
        }
        if (pending != null && !pending.isEmpty()) {
            ListTag list = new ListTag();
            for (int i = 0; i < pending.size(); i++) {
                int count = i < pendingCount.size() ? pendingCount.get(i) : 0;
                ItemStack stack = pending.get(i);
                if (stack.isEmpty() || count <= 0) continue;
                CompoundTag entry = new CompoundTag();
                entry.put("item", stack.save(registries));
                entry.putInt("n", count);
                list.add(entry);
            }
            if (!list.isEmpty()) tag.put("pending", list);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("buffer")) buffer.load(registries, tag.getCompound("buffer"));
        placedBy = tag.hasUUID("placedBy") ? tag.getUUID("placedBy") : null;
        filter.load(tag, registries);
        returns.clear();
        ListTag returnList = tag.getList("returns", 10);
        for (int i = 0; i < returnList.size() && returns.size() < MAX_QUEUED_STACKS; i++) {
            ItemStack.parse(registries, returnList.getCompound(i)).ifPresent(returns::add);
        }
        pending = null;
        pendingCount.clear();
        ListTag pendingList = tag.getList("pending", 10);
        for (int i = 0; i < pendingList.size() && pendingCount.size() < MAX_QUEUED_STACKS; i++) {
            CompoundTag entry = pendingList.getCompound(i);
            ItemStack stack = ItemStack.parse(registries,
                    entry.contains("item") ? entry.getCompound("item") : entry).orElse(ItemStack.EMPTY);
            int count = (int) Math.min(MAX_AMOUNT, entry.getInt("n"));
            if (!stack.isEmpty() && count > 0) queuePending(stack.copyWithCount(1), count);
        }
        if (level == null) migrateUpgrades(tag, registries);
        soulMode = Math.max(0, Math.min(2, tag.getInt("soulMode")));
        Arrays.fill(amounts, 0);
        int[] savedAmounts = tag.getIntArray("amounts");
        for (int i = 0; i < SLOTS && i < savedAmounts.length; i++) {
            amounts[i] = Math.max(0, Math.min(MAX_AMOUNT, savedAmounts[i]));
        }
        ListTag reserve = tag.getList("reserve", 10);
        for (int i = 0; i < reserve.size(); i++) {
            CompoundTag entry = reserve.getCompound(i);
            int slot = entry.getInt("slot");
            if (slot < 0 || slot >= SLOTS) continue;
            ItemStack stack = ItemStack.parse(registries,
                    entry.contains("item") ? entry.getCompound("item") : entry).orElse(ItemStack.EMPTY);
            int count = (int) Math.min(MAX_AMOUNT, entry.getInt("n"));
            if (stack.isEmpty() || count <= 0) continue;
            int added = buffer.add(slot, stack.copyWithCount(1), count);
            if (added < count) queuePending(stack.copyWithCount(1), count - added);
        }
    }

    private void queuePending(ItemStack prototype, int count) {
        if (prototype == null || prototype.isEmpty() || count <= 0) return;
        count = (int) Math.min(MAX_AMOUNT, count);
        if (pending == null) pending = new ArrayList<>();
        pending.add(prototype.copyWithCount(1));
        pendingCount.add(count);
    }

    private void migrateUpgrades(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("upgrades")) return;
        SccItemStackHandler old = new SccItemStackHandler(2);
        old.deserializeNBT(registries, tag.getCompound("upgrades"));
        for (int i = 0; i < old.getSlots(); i++) {
            ItemStack stack = old.getStackInSlot(i);
            if (!stack.isEmpty()) returns.add(stack.copy());
        }
        if (!returns.isEmpty()) {
            SccLog.info("interface", returns.size() + " old upgrade stack(s) at "
                    + worldPosition + " will go back into the network");
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
