package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Fabric port of the Destructor block entity.
 *
 * <p>Breaks one block in front per cycle with the tool in its single tool slot
 * (Silk Touch/Fortune are applied by vanilla's drop calculation), collects the
 * drops straight into the SCC network and refuses to break its own network or
 * inventories that still hold items. The NeoForge break event, XP mending and
 * the fake-player protection hooks are not available in this port; the block is
 * removed through the vanilla server path and the tool wears down manually.</p>
 */
public final class DestructorBlockEntity extends SccNetworkBlockEntity {
    public static final int MIN_EVERY = 1;
    public static final int MAX_EVERY = 100;
    private static final int DEFAULT_EVERY = 10;

    private final ConstructorFilter filter = new ConstructorFilter();
    private final SccItemStackHandler tool = new SccItemStackHandler(1) {
        @Override protected void onContentsChanged(int slot) {
            DestructorBlockEntity.this.setChanged();
            DestructorBlockEntity.this.sync();
        }
        @Override public int getSlotLimit(int slot) { return 1; }
    };
    private int every = DEFAULT_EVERY;
    private int cooldown;
    private long broken;
    private String status = "";

    public DestructorBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_DESTRUCTOR.get(), pos, state);
    }

    @Override
    public boolean canConnect(Direction face) {
        return face != null && face != ConstructorTurn.of(getBlockState());
    }

    public ConstructorFilter filter() { return filter; }
    public int every() { return every; }
    public long broken() { return broken; }
    public String status() { return status; }
    public SccItemStackHandler toolSlot() { return tool; }
    public ItemStack tool() { return tool.getStackInSlot(0); }

    public void setFilterEntry(int index, @Nullable String value) {
        filter.set(index, value);
        sync();
    }

    public void setBlacklist(boolean value) {
        filter.setBlacklist(value);
        sync();
    }

    public boolean addFilter(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String entry = ConstructorFilter.itemEntry(stack.getItem());
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            if (entry.equals(filter.entry(i))) return true;
        }
        int free = filter.firstFree();
        if (free < 0) return false;
        setFilterEntry(free, entry);
        return true;
    }

    public void setEvery(int value) {
        every = Math.max(MIN_EVERY, Math.min(MAX_EVERY, value));
        cooldown = 0;
        sync();
    }

    public void dropTool(Level level, BlockPos pos) {
        ItemStack stack = tool.extractItem(0, 64, false);
        if (!stack.isEmpty()) Block.popResource(level, pos, stack);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  DestructorBlockEntity destructor) {
        if (level.isClientSide) return;
        if (destructor.cooldown > 0) {
            destructor.cooldown--;
            return;
        }
        destructor.cooldown = destructor.every;
        if (level.hasNeighborSignal(pos)) {
            destructor.setStatus("redstone");
            return;
        }
        if (level instanceof ServerLevel server) {
            try {
                destructor.run(server, pos, state);
            } catch (Throwable error) {
                SccLog.caught("destructor", "breaking failed at " + pos, error);
            }
        }
    }

    private void setStatus(String value) {
        if (status.equals(value)) return;
        status = value;
        sync();
    }

    private boolean run(ServerLevel level, BlockPos pos, BlockState state) {
        Direction facing = state.hasProperty(BlockStateProperties.FACING)
                ? state.getValue(BlockStateProperties.FACING) : Direction.NORTH;
        BlockPos target = pos.relative(facing);
        if (!level.isLoaded(target)) { setStatus("idle"); return false; }
        BlockState targetState = level.getBlockState(target);
        if (targetState.isAir() || targetState.getBlock() instanceof LiquidBlock
                || targetState.is(Blocks.BUBBLE_COLUMN)) { setStatus("idle"); return false; }
        if (targetState.getDestroySpeed(level, target) < 0.0F) { setStatus("unbreakable"); return false; }
        if (!listed(targetState)) { setStatus("filtered"); return false; }

        BlockEntity targetEntity = level.getBlockEntity(target);
        if (targetEntity instanceof NetworkNode && SccNetworkCache.view(level, pos).nodes().contains(target)) {
            setStatus("own");
            return false;
        }
        SccNetworkView view = SccNetworkCache.view(level, pos);
        if (!view.online() || view.storages().isEmpty()) { setStatus("offline"); return false; }
        if (holdsItems(level, target, targetEntity)) { setStatus("inventory"); return false; }

        ItemStack toolStack = tool();
        if (toolSpent()) { setStatus("spent"); return false; }
        if (targetState.requiresCorrectToolForDrops()
                && (toolStack.isEmpty() || !toolStack.isCorrectToolForDrops(targetState))) {
            setStatus("tool");
            return false;
        }
        return breakBlock(level, view, target, targetState, targetEntity, toolStack);
    }

    private boolean breakBlock(ServerLevel level, SccNetworkView view, BlockPos target,
                               BlockState state, @Nullable BlockEntity targetEntity, ItemStack toolStack) {
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(state, level, target, targetEntity, null, toolStack));
        for (ItemStack drop : drops) {
            if (!drop.isEmpty() && !view.insert(drop.copy(), true).isEmpty()) {
                setStatus("full");
                return false;
            }
        }
        if (!level.destroyBlock(target, false)) { setStatus("protected"); return false; }
        for (ItemStack drop : drops) {
            ItemStack remainder = view.insert(drop.copy(), false);
            if (!remainder.isEmpty()) Block.popResource(level, target, remainder);
        }
        damageTool(level, target, state);
        broken++;
        setChanged();
        setStatus("working");
        SccNetworkCache.invalidate(level);
        return true;
    }

    private void damageTool(ServerLevel level, BlockPos target, BlockState state) {
        ItemStack stack = tool.getStackInSlot(0);
        if (stack.isEmpty() || !stack.isDamageableItem()) return;
        if (state.getDestroySpeed(level, target) == 0.0F) return;
        int damage = stack.getDamageValue() + 1;
        if (damage >= stack.getMaxDamage()) {
            tool.setStackInSlot(0, ItemStack.EMPTY);
        } else {
            stack.setDamageValue(damage);
            tool.setStackInSlot(0, stack);
        }
    }

    private boolean listed(BlockState state) {
        if (filter.isEmpty()) return true;
        var item = state.getBlock().asItem();
        return item == Items.AIR ? filter.blacklist() : filter.accepts(new ItemStack(item));
    }

    /** True when the target still exposes items through a vanilla container or Transfer API. */
    private static boolean holdsItems(ServerLevel level, BlockPos pos, @Nullable BlockEntity entity) {
        if (entity == null) return false;
        if (entity instanceof Container container) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                if (!container.getItem(i).isEmpty()) return true;
            }
        }
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, pos, null);
        if (storage != null) {
            for (StorageView<ItemVariant> view : storage) {
                if (!view.isResourceBlank() && view.getAmount() > 0L) return true;
            }
        }
        return false;
    }

    private boolean toolSpent() {
        ItemStack stack = tool();
        return !stack.isEmpty() && stack.isDamageableItem()
                && stack.getMaxDamage() - stack.getDamageValue() <= 1;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        filter.save(tag);
        tag.put("tool", tool.serializeNBT(registries));
        tag.putInt("every", every);
        tag.putString("state", status);
        if (broken != 0L) tag.putLong("broken", broken);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        filter.load(tag);
        if (tag.contains("tool")) tool.deserializeNBT(registries, tag.getCompound("tool"));
        every = tag.contains("every") ? Math.max(MIN_EVERY, Math.min(MAX_EVERY, tag.getInt("every"))) : DEFAULT_EVERY;
        status = tag.getString("state");
        broken = Math.max(0L, tag.getLong("broken"));
        cooldown = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
