package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.storage.SccTransactions;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fabric port of the Constructor block entity.
 *
 * <p>It pulls one configured item per cycle from the attached SCC network and
 * either places it as a block in front of the facing side or throws it into the
 * world. Network access goes through {@link SccNetworkView}'s transactional
 * item storage; the filter, mode, order and counters persist in NBT.</p>
 */
public final class ConstructorBlockEntity extends SccNetworkBlockEntity {
    public static final int MIN_EVERY = 1;
    public static final int MAX_EVERY = 100;
    public static final String THROWN_TAG = "scc_thrown";
    private static final int DEFAULT_EVERY = 10;

    private final ConstructorFilter filter = new ConstructorFilter();
    private Mode mode = Mode.PLACE;
    private Order order = Order.FIRST;
    private int every = DEFAULT_EVERY;
    private int cooldown;
    private int cursor;
    private long placed;

    public ConstructorBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_CONSTRUCTOR.get(), pos, state);
    }

    @Override
    public boolean canConnect(Direction face) {
        return face != null && face != ConstructorTurn.of(getBlockState());
    }

    public ConstructorFilter filter() { return filter; }
    public Mode mode() { return mode; }
    public Order order() { return order; }
    public int every() { return every; }
    public long placed() { return placed; }

    public void setFilterEntry(int index, @Nullable String value) {
        filter.set(index, value);
        sync();
    }

    public void cycleMode() {
        mode = mode.next();
        sync();
    }

    public void cycleOrder() {
        order = order.next();
        sync();
    }

    public void setEvery(int value) {
        every = Math.max(MIN_EVERY, Math.min(MAX_EVERY, value));
        cooldown = 0;
        sync();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  ConstructorBlockEntity constructor) {
        if (level.isClientSide) return;
        if (constructor.cooldown > 0) {
            constructor.cooldown--;
            return;
        }
        constructor.cooldown = constructor.every;
        if (level.hasNeighborSignal(pos)) return;
        try {
            constructor.run(level, pos, state);
        } catch (Throwable error) {
            SccLog.caught("constructor", "placing failed at " + pos, error);
        }
    }

    private boolean run(Level level, BlockPos pos, BlockState state) {
        SccNetworkView view = SccNetworkCache.view(level, pos);
        if (!view.online() || view.storages().isEmpty()) return false;
        Direction facing = state.hasProperty(BlockStateProperties.FACING)
                ? state.getValue(BlockStateProperties.FACING) : Direction.NORTH;
        BlockPos target = pos.relative(facing);
        List<Item> wanted = wanted();
        if (wanted.isEmpty()) return false;
        if (mode == Mode.DROP) return dropOne(level, view, target, facing, wanted);
        BlockState targetState = level.getBlockState(target);
        if (!targetState.canBeReplaced()) return false;
        return placeOne(level, view, target, wanted);
    }

    private List<Item> wanted() {
        List<Item> items = new ArrayList<>(ConstructorFilter.SLOTS);
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            String entry = filter.entry(i);
            if (entry == null || ConstructorFilter.tagOf(entry) != null) continue;
            Item item = ConstructorFilter.iconOf(entry);
            if (item != null) items.add(item);
        }
        if (items.size() <= 1) return items;
        return switch (order) {
            case ROUND -> {
                int start = Math.floorMod(cursor, items.size());
                List<Item> rotated = new ArrayList<>(items.size());
                for (int i = 0; i < items.size(); i++) rotated.add(items.get((start + i) % items.size()));
                cursor = start + 1;
                yield rotated;
            }
            case RANDOM -> {
                List<Item> shuffled = new ArrayList<>(items);
                Collections.shuffle(shuffled);
                yield shuffled;
            }
            default -> items;
        };
    }

    private boolean placeOne(Level level, SccNetworkView view, BlockPos target, List<Item> wanted) {
        for (Item item : wanted) {
            if (!(item instanceof BlockItem blockItem) || blockItem.getBlock() == Blocks.AIR) continue;
            ItemStack exemplar = new ItemStack(item);
            if (available(view, exemplar) < 1L) continue;
            ItemStack extracted = extractOne(view, exemplar);
            if (extracted.isEmpty()) continue;
            BlockState placeState = blockItem.getBlock().defaultBlockState();
            if (!placeState.canSurvive(level, target)) {
                giveBack(view, extracted);
                continue;
            }
            if (level.setBlock(target, placeState, 3)) {
                level.playSound(null, target, placeState.getSoundType().getPlaceSound(),
                        SoundSource.BLOCKS, 0.7F, 1.0F);
                placed++;
                setChanged();
                return true;
            }
            giveBack(view, extracted);
        }
        return false;
    }

    private boolean dropOne(Level level, SccNetworkView view, BlockPos target,
                            Direction facing, List<Item> wanted) {
        if (!level.isLoaded(target)) return false;
        for (Item item : wanted) {
            ItemStack exemplar = new ItemStack(item);
            if (available(view, exemplar) < 1L) continue;
            ItemStack extracted = extractOne(view, exemplar);
            if (extracted.isEmpty()) continue;
            if (throwStack(level, target, facing, extracted)) {
                placed++;
                setChanged();
                return true;
            }
            giveBack(view, extracted);
        }
        return false;
    }

    /** Spawns the item in front of the machine, honouring the target block shape. */
    private static boolean throwStack(Level level, BlockPos target, Direction facing, ItemStack stack) {
        VoxelShape shape = level.getBlockState(target).getCollisionShape(level, target);
        double floor = shape.isEmpty() ? 0.0D : shape.max(net.minecraft.core.Direction.Axis.Y);
        ItemEntity entity;
        if (floor < 1.0D) {
            entity = new ItemEntity(level, target.getX() + 0.5D, target.getY() + floor + 0.02D,
                    target.getZ() + 0.5D, stack.copy());
            entity.setDeltaMovement(0.0D, 0.0D, 0.0D);
        } else {
            double dx = facing.getStepX();
            double dy = facing.getStepY();
            double dz = facing.getStepZ();
            double lift = facing.getAxis().isHorizontal() ? 0.15D : 0.0D;
            entity = new ItemEntity(level,
                    target.getX() + 0.5D + dx * 0.7D,
                    target.getY() + 0.5D + dy * 0.7D - lift,
                    target.getZ() + 0.5D + dz * 0.7D, stack.copy());
            entity.setDeltaMovement(dx * 0.12D, dy * 0.12D, dz * 0.12D);
        }
        entity.setPickUpDelay(10);
        // Marks items thrown by SCC machines so Item Collectors ignore them for
        // the same 200-tick grace window as the original ItemThrower.
        entity.addTag(THROWN_TAG);
        level.addFreshEntity(entity);
        return true;
    }

    private static long available(SccNetworkView view, ItemStack stack) {
        Long count = view.itemCountsByItem().get(stack.getItem());
        return count == null ? 0L : count;
    }

    private static ItemStack extractOne(SccNetworkView view, ItemStack exemplar) {
        try (Transaction transaction = SccTransactions.open()) {
            long extracted = view.itemTransferStorage().extract(ItemVariant.of(exemplar), 1L, transaction);
            if (extracted <= 0L) return ItemStack.EMPTY;
            transaction.commit();
            return exemplar.copyWithCount((int) Math.min(extracted, exemplar.getMaxStackSize()));
        }
    }

    private static void giveBack(SccNetworkView view, ItemStack stack) {
        ItemStack remainder = view.insert(stack, false);
        if (!remainder.isEmpty() && view.level() != null && view.origin() != null) {
            net.minecraft.world.level.block.Block.popResource(view.level(), view.origin(), remainder);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        filter.save(tag);
        tag.putString("mode", mode.id());
        tag.putString("order", order.id());
        tag.putInt("every", every);
        if (placed != 0L) tag.putLong("placed", placed);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        filter.load(tag);
        mode = Mode.of(tag.getString("mode"));
        order = Order.of(tag.getString("order"));
        every = tag.contains("every") ? Math.max(MIN_EVERY, Math.min(MAX_EVERY, tag.getInt("every"))) : DEFAULT_EVERY;
        placed = Math.max(0L, tag.getLong("placed"));
        cooldown = 0;
        cursor = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public enum Mode {
        PLACE("place"), DROP("drop");
        private final String id;
        Mode(String id) { this.id = id; }
        public String id() { return id; }
        public Mode next() { return this == PLACE ? DROP : PLACE; }
        public static Mode of(String value) { return DROP.id.equals(value) ? DROP : PLACE; }
    }

    public enum Order {
        FIRST("first"), ROUND("round"), RANDOM("random");
        private final String id;
        Order(String id) { this.id = id; }
        public String id() { return id; }
        public Order next() { return values()[(ordinal() + 1) % values().length]; }
        public static Order of(String value) {
            for (Order order : values()) if (order.id.equals(value)) return order;
            return FIRST;
        }
    }
}
