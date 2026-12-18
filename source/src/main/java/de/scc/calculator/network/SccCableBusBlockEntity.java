package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Multipart host with six independent face slots. Parts are reconstructed from
 * their registered BlockEntityType and saved BlockState; no NeoForge capability
 * or model API is used.
 */
public final class SccCableBusBlockEntity extends SccNetworkBlockEntity implements MonitorWalls.WallLinked {
    /** Full part payload written to disk (and read back on load). */
    private static final String SAVED_PARTS = "Parts";
    /** Minimal part payload sent to clients: side + BlockState only. */
    private static final String CLIENT_PARTS = "ClientParts";

    private boolean clientDirty;
    private final BlockEntity[] parts = new BlockEntity[6];
    private final BlockState[] partStates = new BlockState[6];
    private BlockState shapeState;
    private BlockState[] shapeParts = new BlockState[6];
    private net.minecraft.world.phys.shapes.VoxelShape cachedShape;
    private volatile Direction lastMenuSide = Direction.NORTH;
    /** Last tag actually pushed to clients, used to coalesce redundant updates. */
    private CompoundTag sentClientTag = emptyClientTag();
    @SuppressWarnings("unchecked")
    private final BlockEntityTicker<BlockEntity>[] tickers = (BlockEntityTicker<BlockEntity>[]) new BlockEntityTicker<?>[6];

    public SccCableBusBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_CABLE_BUS.get(), pos, state);
    }

    @Override public BlockPos getBlockPos() { return worldPosition; }

    @Nullable public BlockEntity part(Direction side) {
        return side == null ? null : parts[side.get3DDataValue()];
    }

    @Nullable public BlockState partState(Direction side) {
        return side == null ? null : partStates[side.get3DDataValue()];
    }

    /**
     * Collision/selection shape for this bus. The block state and the six part
     * states fully determine it, so the cache is validated by comparing them
     * instead of relying on explicit invalidation.
     */
    public net.minecraft.world.phys.shapes.VoxelShape cachedShape(BlockState state) {
        if (this.cachedShape != null && this.shapeState == state && this.sameShapeParts()) {
            return this.cachedShape;
        }
        net.minecraft.world.phys.shapes.VoxelShape shape = SccCableBusBlock.shapeOf(state, this);
        this.shapeState = state;
        this.shapeParts = this.partStates.clone();
        this.cachedShape = shape;
        return shape;
    }

    private boolean sameShapeParts() {
        for (int i = 0; i < 6; i++) {
            if (this.shapeParts[i] != this.partStates[i]) return false;
        }
        return true;
    }

    public List<BlockEntity> parts() {
        List<BlockEntity> result = new ArrayList<>(6);
        for (BlockEntity part : parts) if (part != null) result.add(part);
        return List.copyOf(result);
    }

    public int partCount() {
        int count = 0;
        for (BlockEntity part : parts) if (part != null) count++;
        return count;
    }

    public boolean hasCable() {
        return getBlockState().hasProperty(SccCableBusBlock.CABLE)
                && getBlockState().getValue(SccCableBusBlock.CABLE);
    }

    public synchronized Direction lastMenuSide() {
        // The remembered side is only a hint: never resolve a removed part.
        return lastMenuSide != null && parts[lastMenuSide.get3DDataValue()] != null ? lastMenuSide : null;
    }

    public synchronized void setLastMenuSide(Direction side) {
        if (side == null || lastMenuSide == side) return;
        // Menu side is session-only server state: it is not persisted and it has
        // never been part of the client update tag, so it must not dirty the
        // chunk or force a block update.
        lastMenuSide = side;
    }

    @Override public boolean canConnect(Direction face) {
        if (face == null || level == null || !level.hasChunkAt(worldPosition) || !hasCable()) return false;
        // Same rule the graph uses for this bus (NetworkBlockEntity.joins):
        // the face is a port when the neighbour joins, not when an arm happens
        // to be drawn.
        return SccCableBusBlock.hasNetworkPort(level, worldPosition.relative(face), face.getOpposite());
    }

    public boolean conducts() {
        // Original CableBusBlockEntity.conducts(): hasCable() && super.conducts().
        if (!hasCable()) return false;
        // One graph node per bus position, so a hosted gate cuts all six faces.
        for (BlockEntity part : parts) {
            if (part instanceof SccCableBusParts.ConductivePart conductive && !conductive.conducts()) return false;
        }
        return true;
    }

    public synchronized boolean addPart(Direction side, BlockState state, BlockEntity part) {
        if (side == null || state == null || part == null || level == null || level.isClientSide) return false;
        if (!(part instanceof SccHostedNetworkPart hosted) || !(part instanceof NetworkNode)) return false;
        int slot = side.get3DDataValue();
        // A hosted BlockEntity occupies exactly one face slot. Reject an
        // already-attached instance even when it belongs to this same host;
        // otherwise one mutable part could be ticked and serialized twice.
        if (parts[slot] != null || hosted.sccHost() != null
                || !part.getBlockPos().equals(worldPosition)) return false;
        BlockState mounted = SccPanelProps.hosted(state, hasCable());
        part.setBlockState(mounted);
        parts[slot] = part;
        partStates[slot] = mounted;
        tickers[slot] = null;
        // A part item can carry a facade in its BlockEntity data. The bus owns
        // the shell for every hosted face, so adopt it instead of leaving it
        // hidden on the part (facade() delegates to the host once attached).
        Block carried = part instanceof SccNetworkBlockEntity network ? network.facade() : null;
        hosted.sccAttachTo(this, side);
        setPartLevel(part, level);
        part.clearRemoved();
        if (carried != null && facade() == null) setFacade(carried);
        refreshPort(side);
        topologyChanged();
        changedParts();
        return true;
    }

    @Nullable public synchronized BlockEntity removePart(Direction side) {
        if (side == null) return null;
        int slot = side.get3DDataValue();
        BlockEntity part = parts[slot];
        if (part == null) return null;
        parts[slot] = null;
        partStates[slot] = null;
        tickers[slot] = null;
        if (lastMenuSide == side) lastMenuSide = null;
        // Do not drop the crafting grid here: the dropped part item carries the
        // full BlockEntity payload (loot copy_components), and callers such as
        // TierUpgrades restore it into a replacement part. Dropping it too
        // duplicated the items.
        if (part instanceof SccHostedNetworkPart hosted) hosted.sccAttachTo(null, null);
        part.setRemoved();
        refreshPort(side);
        topologyChanged();
        changedParts();
        return part;
    }

    public void cableChanged() {
        boolean cable = hasCable();
        for (int i = 0; i < 6; i++) {
            BlockEntity part = parts[i];
            if (part instanceof SccHostedNetworkPart hosted) {
                hosted.sccAttachTo(this, Direction.from3DDataValue(i));
            }
            if (part != null && partStates[i] != null) {
                // The neck is part of the part model and follows the central
                // cable: it must disappear when the cable is removed.
                BlockState updated = SccPanelProps.hosted(partStates[i], cable);
                if (updated != partStates[i]) {
                    partStates[i] = updated;
                    part.setBlockState(updated);
                }
            }
            tickers[i] = null;
            refreshPort(Direction.from3DDataValue(i));
        }
        topologyChanged();
        changedParts();
    }

    private void refreshPort(Direction side) {
        if (level == null || side == null || !level.hasChunkAt(worldPosition.relative(side))) return;
        boolean linked = hasCable()
                && SccCableBusBlock.hasNetworkPort(level, worldPosition.relative(side), side.getOpposite());
        BlockState state = getBlockState();
        BooleanProperty property = SccCableBusBlock.propertyFor(side);
        if (state.getValue(property) != linked) {
            level.setBlock(worldPosition, state.setValue(property, linked), 3);
        }
    }

    /** Updates one hosted part's state without replacing the world host block. */
    public synchronized void updatePartState(Direction side, BlockState state) {
        if (side == null || state == null) return;
        int slot = side.get3DDataValue();
        BlockEntity part = parts[slot];
        if (part == null || state.getBlock() != partStates[slot].getBlock()) return;
        state = SccPanelProps.hosted(state, hasCable());
        if (partStates[slot] == state) return;
        partStates[slot] = state;
        part.setBlockState(state);
        tickers[slot] = null;
        changedParts();
    }

    /**
     * Persists the host and pushes a client update only when something the
     * client can observe actually changed. Hosted-part inventory or config
     * changes still dirty the chunk (their data is saved through the host) but
     * no longer re-send the part payload on every machine tick.
     */
    /**
     * Marks the bus dirty. The client payload is built once per tick (see
     * {@link #flushClient()}): hosted machines call this many times per tick,
     * and serializing all six parts for every call was pure overhead.
     */
    private void changedParts() {
        setChanged();
        if (level == null || level.isClientSide) return;
        clientDirty = true;
    }

    /** Sends at most one client update per tick, and only when the payload changed. */
    private void flushClient() {
        if (!clientDirty || level == null || level.isClientSide) return;
        clientDirty = false;
        CompoundTag tag = getUpdateTag(level.registryAccess());
        if (tag.equals(sentClientTag)) return;
        sentClientTag = tag;
        BlockState state = getBlockState();
        level.sendBlockUpdated(worldPosition, state, state, 3);
        level.updateNeighbourForOutputSignal(worldPosition, state.getBlock());
    }

    /**
     * A hosted part was added/removed or the central cable changed: cached
     * network views for the dimension are no longer valid. Content changes
     * (items, energy, progress, filters) keep the topology and must not clear
     * the cache.
     */
    private void topologyChanged() {
        if (level != null && !level.isClientSide) SccNetworkCache.invalidate(level);
        MonitorWalls.changed();
    }

    @Override protected void sync() {
        // Facade/onCable changes use the same dedupe as part changes.
        changedParts();
    }

    private static CompoundTag emptyClientTag() {
        CompoundTag tag = new CompoundTag();
        tag.put(CLIENT_PARTS, new ListTag());
        return tag;
    }

    /** Public lifecycle bridge for hosted parts whose data changes outside a tick. */
    public void syncParts() { changedParts(); }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SccCableBusBlockEntity bus) {
        if (level.isClientSide) return;
        for (int i = 0; i < 6; i++) {
            BlockEntity part = bus.parts[i];
            BlockState partState = bus.partStates[i];
            if (part == null || partState == null || part.isRemoved()) continue;
            BlockEntityTicker<BlockEntity> ticker = bus.tickers[i];
            if (ticker == null) {
                if (!(partState.getBlock() instanceof EntityBlock entityBlock)) continue;
                ticker = tickerFor(entityBlock, level, partState, part);
                if (ticker == null) continue;
                bus.tickers[i] = ticker;
            }
            ticker.tick(level, pos, partState, part);
        }
        bus.flushClient();
    }

    @Override public void setRemoved() {
        Level current = level;
        super.setRemoved();
        // A hosted part is not an independently registered world BlockEntity.
        // Detach it before forwarding the lifecycle callback so its setRemoved()
        // cannot dirty/synchronize a host that is itself being unloaded/removed.
        for (int i = 0; i < 6; i++) {
            BlockEntity part = parts[i];
            if (part == null) continue;
            if (part instanceof SccHostedNetworkPart hosted) hosted.sccAttachTo(null, null);
            part.setRemoved();
        }
        if (current != null) SccNetworkCache.invalidate(current);
    }

    @Override public void clearRemoved() {
        super.clearRemoved();
        for (int i = 0; i < 6; i++) {
            BlockEntity part = parts[i];
            if (part == null) continue;
            if (part instanceof SccHostedNetworkPart hosted) {
                hosted.sccAttachTo(this, Direction.from3DDataValue(i));
            }
            part.clearRemoved();
        }
    }

    /**
     * Original bus kept a cached link mask for its model data. This port's
     * renderers resolve the wall mask on demand through {@link MonitorWalls#of},
     * so there is nothing to cache.
     */
    @Override public void refreshWallLinks() { }

    @Override public void setLevel(Level level) {
        super.setLevel(level);
        for (BlockEntity part : parts) if (part != null) setPartLevel(part, level);
    }


    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockEntityTicker<BlockEntity> tickerFor(EntityBlock block, Level level,
                                                               BlockState state, BlockEntity part) {
        return (BlockEntityTicker) block.getTicker(level, state, (net.minecraft.world.level.block.entity.BlockEntityType) part.getType());
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (int i = 0; i < 6; i++) {
            BlockEntity part = parts[i];
            BlockState state = partStates[i];
            if (part == null || state == null) continue;
            ResourceLocation typeId = BlockEntityTypeId.key(part);
            if (typeId == null) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("Side", i);
            entry.put("State", NbtUtils.writeBlockState(state));
            CompoundTag data = part.saveWithoutMetadata(registries);
            data.putString("id", typeId.toString());
            entry.put("Data", data);
            list.add(entry);
        }
        tag.put(SAVED_PARTS, list);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(SAVED_PARTS, 9)) {
            loadSavedParts(tag, registries);
        } else if (tag.contains(CLIENT_PARTS, 9)) {
            loadClientParts(tag, registries);
        }
    }

    /** Disk/block-item path: restore every part with its full BlockEntity data. */
    private void loadSavedParts(CompoundTag tag, HolderLookup.Provider registries) {
        boolean[] loaded = new boolean[6];
        ListTag list = tag.getList(SAVED_PARTS, 10);
        var blocks = registries.lookupOrThrow(Registries.BLOCK);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int side = entry.getInt("Side");
            if (side < 0 || side >= 6) continue;
            BlockState state = NbtUtils.readBlockState(blocks, entry.getCompound("State"));
            if (!(state.getBlock() instanceof EntityBlock)) continue;
            BlockEntity restored = BlockEntity.loadStatic(worldPosition, state, entry.getCompound("Data"), registries);
            if (!(restored instanceof SccHostedNetworkPart hosted)) continue;
            replacePart(side, restored, state, hosted);
            loaded[side] = true;
        }
        clearUnloadedParts(loaded);
    }

    /**
     * Client path: the update tag carries only side + BlockState (plus the
     * shared non-inventory metadata of the part base). The BlockEntity is
     * rebuilt from its block so type-based lookups (menus, pick block) keep
     * working without shipping inventories over the wire.
     */
    private void loadClientParts(CompoundTag tag, HolderLookup.Provider registries) {
        boolean[] loaded = new boolean[6];
        ListTag list = tag.getList(CLIENT_PARTS, 10);
        var blocks = registries.lookupOrThrow(Registries.BLOCK);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int side = entry.getInt("Side");
            if (side < 0 || side >= 6) continue;
            BlockState state = NbtUtils.readBlockState(blocks, entry.getCompound("State"));
            if (!(state.getBlock() instanceof EntityBlock entityBlock)) continue;
            BlockEntity part = entityBlock.newBlockEntity(worldPosition, state);
            if (!(part instanceof SccHostedNetworkPart hosted)) continue;
            replacePart(side, part, state, hosted);
            // Configure only after attaching: with a host, facade and cable
            // anchor updates are routed to the bus instead of writing the
            // hosted part's BlockState into the bus position.
            if (part instanceof SccNetworkBlockEntity network) {
                if (entry.contains("Facade")) {
                    ResourceLocation facadeId = ResourceLocation.tryParse(entry.getString("Facade"));
                    Block facade = facadeId == null ? null : BuiltInRegistries.BLOCK.get(facadeId);
                    if (facade != null && facade != Blocks.AIR) network.setFacade(facade);
                }
                network.setOnCable(entry.getBoolean("OnCable"));
            }
            loaded[side] = true;
        }
        clearUnloadedParts(loaded);
    }

    private void replacePart(int side, BlockEntity part, BlockState state, SccHostedNetworkPart hosted) {
        BlockEntity old = parts[side];
        if (old != null && old != part) {
            // Repeated/corrupt side entries must not leave the replaced
            // instance attached to this host while it is being removed.
            if (old instanceof SccHostedNetworkPart oldHosted) oldHosted.sccAttachTo(null, null);
            old.setRemoved();
        }
        state = SccPanelProps.hosted(state, hasCable());
        parts[side] = part;
        partStates[side] = state;
        tickers[side] = null;
        part.setBlockState(state);
        hosted.sccAttachTo(this, Direction.from3DDataValue(side));
        // Hosted parts are not world BlockEntities: without this their level
        // stays null after a client update tag or a saved-part reload.
        if (level != null) setPartLevel(part, level);
    }

    /**
     * Forwards setLevel without letting the part mirror its shell into the
     * host position: SccNetworkBlockEntity.setLevel() writes the part's
     * BlockState into the world when COVERED disagrees with its facade. The
     * hosted guard in setLevel already skips that write; aligning the state
     * here keeps the protection if a subclass ever overrides it. The state is
     * aligned only for the duration of the call.
     */
    private static void setPartLevel(BlockEntity part, Level level) {
        BlockState state = part.getBlockState();
        BlockState aligned = alignedCovered(state, part);
        if (aligned != state) part.setBlockState(aligned);
        try {
            part.setLevel(level);
        } finally {
            if (aligned != state) part.setBlockState(state);
        }
    }

    private static BlockState alignedCovered(BlockState state, BlockEntity part) {
        if (!state.hasProperty(SccFacadeShell.COVERED)) return state;
        boolean covered = part instanceof SccNetworkBlockEntity network && network.facade() != null;
        return state.getValue(SccFacadeShell.COVERED) == covered
                ? state : state.setValue(SccFacadeShell.COVERED, covered);
    }

    private void clearUnloadedParts(boolean[] loaded) {
        boolean dropped = false;
        for (int i = 0; i < 6; i++) {
            if (loaded[i] || parts[i] == null) continue;
            if (parts[i] instanceof SccHostedNetworkPart hosted) hosted.sccAttachTo(null, null);
            parts[i].setRemoved();
            parts[i] = null;
            partStates[i] = null;
            tickers[i] = null;
            dropped = true;
        }
        if (dropped) topologyChanged();
    }

    /**
     * Minimal client tag: the host's own non-inventory metadata plus each
     * part's BlockState. Only rendering/shape data is mirrored; inventories,
     * filters and GUI configuration stay server-side.
     */
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (int i = 0; i < 6; i++) {
            BlockState state = partStates[i];
            if (state == null) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("Side", i);
            entry.put("State", NbtUtils.writeBlockState(state));
            if (parts[i] instanceof SccNetworkBlockEntity network) {
                if (network.onCable()) entry.putBoolean("OnCable", true);
                Block facade = network.facade();
                if (facade != null) {
                    ResourceLocation facadeId = BuiltInRegistries.BLOCK.getKey(facade);
                    if (facadeId != null) entry.putString("Facade", facadeId.toString());
                }
            }
            list.add(entry);
        }
        tag.put(CLIENT_PARTS, list);
        return tag;
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Drops each hosted part through its own loot function, preserving its BE payload. */
    public void dropHostedParts() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        boolean ownedCable = onCable();
        if (facade() != null) Block.popResource(level, worldPosition, SccFacadeItem.of(facade()));
        if (ownedCable) {
            Block.popResource(level, worldPosition, new ItemStack(de.scc.calculator.registry.SccNetworkBlocks.CABLE.get()));
        }
        for (int i = 0; i < 6; i++) {
            BlockEntity part = parts[i];
            BlockState state = partStates[i];
            if (part == null || state == null) continue;
            for (ItemStack drop : Block.getDrops(state, serverLevel, worldPosition, part, null, ItemStack.EMPTY)) {
                if (ownedCable && drop.is(de.scc.calculator.registry.SccNetworkBlocks.CABLE.get().asItem())) continue;
                Block.popResource(level, worldPosition, drop);
            }
            if (part instanceof SccHostedNetworkPart hosted) hosted.sccAttachTo(null, null);
            part.setRemoved();
            parts[i] = null;
            partStates[i] = null;
            tickers[i] = null;
        }
    }

    private static final class BlockEntityTypeId {
        private static ResourceLocation key(BlockEntity entity) {
            return net.minecraft.world.level.block.entity.BlockEntityType.getKey(entity.getType());
        }
    }
}
