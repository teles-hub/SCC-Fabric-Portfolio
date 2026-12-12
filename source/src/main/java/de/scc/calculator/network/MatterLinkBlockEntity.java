package de.scc.calculator.network;

import de.scc.calculator.api.SccMachines;
import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Matter Link endpoint. It keeps the original nine extract-only output slots,
 * the matter fluid buffer (four million mB) and the Replication job queue in
 * NBT. The Replication mod itself is NeoForge-only and is not present in the
 * Fabric port, so the link keeps the original inert base behaviour and reports
 * that the mod is required.
 */
public class MatterLinkBlockEntity extends SccNetworkBlockEntity implements SccMachines.Machine {
    public static final int OUT_SLOTS = 9;
    public static final long BUFFER_MAX = 4_000_000L;
    private static final int MAX_QUEUE = 256;

    protected final SccItemStackHandler output = new SccItemStackHandler(OUT_SLOTS) {
        @Override protected void onContentsChanged(int slot) {
            MatterLinkBlockEntity.this.setChanged();
        }
    };
    protected final Map<String, Long> buffer = new LinkedHashMap<>();
    protected final ArrayDeque<String> queue = new ArrayDeque<>();

    private final SccItemHandler outputView = new SccItemHandler() {
        @Override public int getSlots() { return OUT_SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return output.getStackInSlot(slot); }
        @Override public void setStackInSlot(int slot, ItemStack stack) { output.setStackInSlot(slot, stack); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return output.extractItem(slot, amount, simulate);
        }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
    };

    private final Storage<ItemVariant> outputStorage = new Storage<>() {
        @Override public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            return 0L;
        }
        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            return output.asStorage().extract(resource, maxAmount, transaction);
        }
        @Override public Iterator<StorageView<ItemVariant>> iterator() {
            return output.asStorage().iterator();
        }
    };

    private final Storage<FluidVariant> fluidView = new MatterFluidStorage();

    /**
     * Matter buffer endpoint. Insertions are transactional: the buffer map is
     * snapshotted through {@link SnapshotParticipant}, so a rolled-back Fabric
     * transaction restores it instead of duplicating fluid.
     */
    private final class MatterFluidStorage extends SnapshotParticipant<Map<String, Long>>
            implements Storage<FluidVariant> {
        @Override public long insert(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            if (resource == null || resource.isBlank() || maxAmount <= 0L
                    || !MatterLinkMatter.isMatter(resource.getFluid())) return 0L;
            long total = 0L;
            for (long amount : buffer.values()) total += amount;
            long accepted = Math.max(0L, Math.min(maxAmount, BUFFER_MAX - total));
            if (accepted <= 0L) return 0L;
            if (transaction != null) updateSnapshots(transaction);
            buffer.merge(BuiltInRegistries.FLUID.getKey(resource.getFluid()).toString(),
                    accepted, Long::sum);
            setChanged();
            return accepted;
        }

        @Override public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            return 0L;
        }

        @Override public Iterator<StorageView<FluidVariant>> iterator() {
            List<StorageView<FluidVariant>> views = new ArrayList<>(buffer.size());
            for (Map.Entry<String, Long> entry : buffer.entrySet()) {
                ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
                if (id == null) continue;
                Fluid fluid = BuiltInRegistries.FLUID.get(id);
                if (fluid == Fluids.EMPTY || entry.getValue() <= 0L) continue;
                views.add(new BufferedView(FluidVariant.of(fluid), entry.getValue()));
            }
            return views.iterator();
        }

        @Override protected Map<String, Long> createSnapshot() {
            return new LinkedHashMap<>(buffer);
        }

        @Override protected void readSnapshot(Map<String, Long> snapshot) {
            buffer.clear();
            buffer.putAll(snapshot);
        }
    }

    public MatterLinkBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.MATTER_LINK.get(), pos, state);
    }

    /** Resolves the link from a standalone block or from a Cable Bus hosted part. */
    @Nullable
    public static MatterLinkBlockEntity find(Level level, BlockPos pos, @Nullable net.minecraft.core.Direction side) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof MatterLinkBlockEntity link) return link;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (side != null && bus.part(side) instanceof MatterLinkBlockEntity link) return link;
            for (BlockEntity part : bus.parts()) {
                if (part instanceof MatterLinkBlockEntity link) return link;
            }
        }
        return null;
    }

    public List<Component> status() {
        return List.of(Component.translatable("scc.tip.requires_replication"));
    }

    @Override
    public boolean sccRunsStep(String step, String recipeId) {
        if (!MatterLinkMatter.REPLICATION_CATEGORY.toString().equals(step)) return true;
        return recipeId != null && canReplicate(recipeId);
    }

    /** The base link cannot finish Replication steps; the mod-specific subclass could. */
    protected boolean canReplicate(String recipeId) {
        return false;
    }

    @Override
    public void sccStepPushed(String step, String recipeId) {
        if (recipeId == null || !MatterLinkMatter.REPLICATION_CATEGORY.toString().equals(step)) return;
        if (queue.size() < MAX_QUEUE) queue.add(recipeId);
        setChanged();
    }

    public SccItemHandler outputHandler() {
        return outputView;
    }

    /** Fabric endpoint for the extract-only output slots. */
    public Storage<ItemVariant> outputStorage() {
        return outputStorage;
    }

    public Storage<FluidVariant> fluidHandler() {
        return fluidView;
    }

    /** No energy endpoint without the Replication bridge, which is not present in this port. */
    public EnergyStorage energyHandler() {
        return null;
    }

    /** Stores a finished item in the first output slot that accepts it. */
    protected ItemStack store(ItemStack stack) {
        ItemStack remaining = stack;
        for (int slot = 0; slot < OUT_SLOTS && !remaining.isEmpty(); slot++) {
            remaining = output.insertItem(slot, remaining, false);
        }
        return remaining;
    }

    protected boolean outputFull() {
        for (int slot = 0; slot < OUT_SLOTS; slot++) {
            if (output.getStackInSlot(slot).isEmpty()) return false;
        }
        return true;
    }

    protected long buffered(Fluid fluid) {
        return buffer.getOrDefault(BuiltInRegistries.FLUID.getKey(fluid).toString(), 0L);
    }

    protected void takeBuffered(Fluid fluid, long amount) {
        String key = BuiltInRegistries.FLUID.getKey(fluid).toString();
        long left = buffer.getOrDefault(key, 0L) - amount;
        if (left > 0L) buffer.put(key, left);
        else buffer.remove(key);
    }

    /**
     * Item-form drops: the nine output slots plus the matter buffer converted
     * to bucket items for every matter fluid that has one. Matter without a
     * bucket item, and the Replication queue, have no item form; they are kept
     * in {@link #preservedData()} on the dropped link item instead.
     */
    public List<ItemStack> contents() {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < OUT_SLOTS; slot++) {
            ItemStack stack = output.getStackInSlot(slot);
            if (!stack.isEmpty()) result.add(stack.copy());
        }
        for (Map.Entry<String, Long> entry : buffer.entrySet()) {
            long amount = entry.getValue() == null ? 0L : entry.getValue();
            if (amount <= 0L) continue;
            ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
            Fluid fluid = id == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(id);
            if (fluid == Fluids.EMPTY) continue;
            Item bucket = fluid.getBucket();
            if (bucket == Items.AIR) continue;
            int stackSize = Math.max(1, new ItemStack(bucket).getMaxStackSize());
            long left = amount;
            while (left >= 1000L) {
                int moved = (int) Math.min(stackSize, left / 1000L);
                result.add(new ItemStack(bucket, moved));
                left -= moved * 1000L;
            }
        }
        return result;
    }

    /**
     * Block entity state that cannot be dropped as items: matter remainders
     * below one bucket (or fluids without a bucket item) and the queued
     * Replication recipes. {@link MatterLinkBlock} stores it on the dropped
     * link item, and {@link #loadAdditional} restores it when the link is
     * placed again.
     */
    public CompoundTag preservedData() {
        CompoundTag tag = new CompoundTag();
        CompoundTag matter = new CompoundTag();
        for (Map.Entry<String, Long> entry : buffer.entrySet()) {
            long amount = entry.getValue() == null ? 0L : entry.getValue();
            if (amount <= 0L) continue;
            ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
            Fluid fluid = id == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(id);
            long leftover = fluid != Fluids.EMPTY && fluid.getBucket() != Items.AIR
                    ? amount % 1000L : amount;
            if (leftover > 0L) matter.putLong(entry.getKey(), leftover);
        }
        if (!matter.isEmpty()) tag.put("Matter", matter);
        if (!queue.isEmpty()) {
            ListTag queued = new ListTag();
            for (String id : queue) queued.add(StringTag.valueOf(id));
            tag.put("Queue", queued);
        }
        return tag;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Out", output.serializeNBT(registries));
        CompoundTag matter = new CompoundTag();
        buffer.forEach(matter::putLong);
        tag.put("Matter", matter);
        ListTag queued = new ListTag();
        for (String id : queue) queued.add(StringTag.valueOf(id));
        tag.put("Queue", queued);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Out")) output.deserializeNBT(registries, tag.getCompound("Out"));
        buffer.clear();
        CompoundTag matter = tag.getCompound("Matter");
        for (String key : matter.getAllKeys()) buffer.put(key, matter.getLong(key));
        queue.clear();
        ListTag queued = tag.getList("Queue", 8);
        for (int i = 0; i < queued.size() && queue.size() < MAX_QUEUE; i++) {
            String id = queued.getString(i);
            if (!id.isEmpty()) queue.add(id);
        }
    }

    private static final class BufferedView implements StorageView<FluidVariant> {
        private final FluidVariant variant;
        private final long amount;

        private BufferedView(FluidVariant variant, long amount) {
            this.variant = variant;
            this.amount = amount;
        }

        @Override public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            return 0L;
        }
        @Override public boolean isResourceBlank() { return variant.isBlank(); }
        @Override public FluidVariant getResource() { return variant; }
        @Override public long getAmount() { return amount; }
        @Override public long getCapacity() { return BUFFER_MAX; }
    }
}
