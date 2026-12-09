package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Fabric port of the Item Collector block entity. It sweeps an axis-aligned
 * cube around itself and inserts matching item entities into the SCC network,
 * keeping the original range/interval/filter/counter contract in NBT.
 */
public final class ItemCollectorBlockEntity extends SccNetworkBlockEntity {
    public static final int MIN_RANGE = 1;
    public static final int MAX_RANGE = 8;
    public static final int MIN_EVERY = 1;
    public static final int MAX_EVERY = 100;
    private static final int DEFAULT_RANGE = 3;
    private static final int DEFAULT_EVERY = 10;

    private int range = DEFAULT_RANGE;
    private int every = DEFAULT_EVERY;
    private final ConstructorFilter filter = new ConstructorFilter();
    private int cooldown;
    private long collected;

    public ItemCollectorBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_ITEM_COLLECTOR.get(), pos, state);
    }

    @Override
    public boolean canConnect(net.minecraft.core.Direction face) {
        if (face == null) return false;
        BlockState state = getBlockState();
        return state.hasProperty(ItemCollectorBlock.propertyFor(face))
                && state.getValue(ItemCollectorBlock.propertyFor(face));
    }

    public int range() { return range; }
    public int every() { return every; }
    public ConstructorFilter filter() { return filter; }
    public long collected() { return collected; }

    public void setRange(int value) {
        range = Math.max(MIN_RANGE, Math.min(MAX_RANGE, value));
        cooldown = 0;
        sync();
    }

    public void setEvery(int value) {
        every = Math.max(MIN_EVERY, Math.min(MAX_EVERY, value));
        cooldown = 0;
        sync();
    }

    public void setFilterEntry(int index, @Nullable String value) {
        filter.set(index, value);
        sync();
    }

    public void setFilterBlacklist(boolean value) {
        filter.setBlacklist(value);
        sync();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  ItemCollectorBlockEntity collector) {
        if (level.isClientSide) return;
        if (collector.cooldown-- <= 0) {
            collector.cooldown = collector.every;
            collector.sweep(level, pos);
        }
    }

    private void sweep(Level level, BlockPos pos) {
        AABB box = new AABB(pos).inflate(range);
        List<ItemEntity> entities = level.getEntitiesOfClass(ItemEntity.class, box,
                entity -> entity.isAlive() && !entity.getItem().isEmpty() && !entity.hasPickUpDelay()
                        && !freshlyThrown(entity));
        if (entities.isEmpty()) return;
        SccNetworkView view = null;
        boolean changed = false;
        for (ItemEntity entity : entities) {
            ItemStack stack = entity.getItem();
            if (!filter.accepts(stack)) continue;
            if (view == null) view = SccNetworkCache.view(level, pos);
            if (view.storages().isEmpty()) break;
            ItemStack remainder = view.insert(stack, false);
            int moved = stack.getCount() - remainder.getCount();
            if (moved <= 0) continue;
            changed = true;
            collected += moved;
            if (remainder.isEmpty()) entity.discard();
            else entity.setItem(remainder);
        }
        if (changed) setChanged();
    }

    /** Items thrown by SCC machines keep the original 200-tick grace window. */
    private static boolean freshlyThrown(ItemEntity entity) {
        return entity.tickCount < 200 && entity.getTags().contains(ConstructorBlockEntity.THROWN_TAG);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("collected", collected);
        tag.putInt("range", range);
        tag.putInt("every", every);
        filter.save(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        collected = Math.max(0L, tag.getLong("collected"));
        range = tag.contains("range") ? Math.max(MIN_RANGE, Math.min(MAX_RANGE, tag.getInt("range"))) : DEFAULT_RANGE;
        every = tag.contains("every") ? Math.max(MIN_EVERY, Math.min(MAX_EVERY, tag.getInt("every"))) : DEFAULT_EVERY;
        filter.load(tag);
        cooldown = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
