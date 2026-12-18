package de.scc.calculator.network;

import de.scc.calculator.data.SccBalance;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import de.scc.calculator.registry.SccBlockEntities;
import de.scc.calculator.registry.SccNetworkBlocks;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent server-side controller for the Star Quarry.
 *
 * <p>The block never force-loads chunks. Mining is delegated to the registered
 * {@link QuarryExecutionAccess.Engine}, consumes SCC network energy
 * transactionally, and stops when an engine, power provider or protection
 * provider is unavailable. Drops use vanilla loot tables before any optional
 * compatibility hook is applied.</p>
 */
public final class StarQuarryBlockEntity extends BlockEntity implements MenuProvider, NetworkNode, SccPowerGrid.Consumer {
    public static final int CARD_SLOTS = 6;
    public static final int BUFFER_SLOTS = 9;
    public static final int FIELDS = 6;
    public static final int ORBITAL_FE = 250_000;
    /**
     * Cap for the persisted refill holes (8 bytes each, so 32 KiB of NBT).
     * Refill is best-effort: once the cap is reached the oldest hole is
     * discarded and that single block simply is not refilled later.
     */
    private static final int MAX_HOLES = 4_096;
    /** Cap for the transient settle columns (falling blocks left above the pit). */
    private static final int MAX_SETTLE = 4_096;
    private static final Logger LOGGER = LoggerFactory.getLogger("SCC-Quarry");

    /** Sealing order used by replace-fluids, identical to the original SEAL_ORDER. */
    private static final Item[] SEAL_ORDER = {Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.NETHERRACK};

    /** Fluid work results mirroring the original mine() Step for liquid blocks. */
    public static final int FLUID_SKIP = 0;
    public static final int FLUID_MINED = 1;
    public static final int FLUID_WAIT = 2;

    private final int[] fields = {8, 8, 8, 1, -3, 0};
    private final SccItemStackHandler cards = new SccItemStackHandler(CARD_SLOTS) {
        @Override protected void onContentsChanged(int slot) { setChanged(); }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return stack.getItem() instanceof QuarryCardItem;
        }
    };
    private final SccItemStackHandler buffer = new SccItemStackHandler(BUFFER_SLOTS) {
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private final SccItemStackHandler survey = new SccItemStackHandler(1) {
        @Override protected void onContentsChanged(int slot) { setChanged(); }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return stack.getItem() instanceof QuarrySurveyItem;
        }
    };
    // Insertion-ordered so the cap below can discard the oldest hole.
    private final Set<Long> holes = new LinkedHashSet<>();
    // Columns (packed x,0,z) where a removed block may have let a falling block
    // drop in behind the cursor; transient like the original settle set.
    private final Set<Long> settle = new LinkedHashSet<>();
    // Original estimate scan: sampled ore counts per block id, unknown samples and step.
    private final Map<String, Integer> estimateOres = new HashMap<>();
    private long scanCursor = -1L;
    private int estimateStep = 1;
    private int unknownOres;
    private boolean estimateDone;
    @Nullable private Object filterSource;
    @Nullable private ItemFilter filterCache;
    private long settleAt;
    private static final Set<StarQuarryBlockEntity> ACTIVE = Collections.synchronizedSet(
            Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    @Nullable private UUID owner;
    private String ownerName = "";
    private boolean running;
    private String status = "idle";
    private long cursor;
    private long mined;
    private long skipped;
    private long voided;
    private int energy;
    private int lastCost;
    private long filled;
    private long sealed;
    private boolean refillPit;
    private boolean replaceFluids;
    private String fillItem = "minecraft:cobblestone";
    private SccTier tier = SccTier.BASIC;
    private int operationTick;
    private int orbitalKinds;

    public StarQuarryBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.STAR_QUARRY.get(), pos, state);
    }

    public void setOwner(Player player) {
        if (player == null) return;
        owner = player.getUUID();
        ownerName = player.getGameProfile().getName();
        setChanged();
    }

    @Nullable public UUID owner() { return owner; }

    /**
     * Original {@code StarQuarryBlockEntity.mayEdit}: the network ACL decides
     * first, then the security switch and the admin bypass, then - only without
     * a controller - the owner. The port keeps the quarry's own owner field.
     */
    public boolean mayEdit(Player player) {
        if (player == null) return false;
        SccNetworkView view = network();
        if (!SccSecurity.may(player, view, SccSecurity.Right.BUILD)) return false;
        if (!de.scc.calculator.SccServerConfig.get().security || player.hasPermissions(2)) return true;
        if (view != null && !ControllerRegistry.controllers(view).isEmpty()) return true;
        return owner == null || owner.equals(player.getUUID());
    }

    public void setTier(SccTier value) {
        tier = value == null ? SccTier.BASIC : value;
        setChanged();
    }

    public SccTier tier() { return tier; }

    public SccTier tierFromBlock() {
        Block block = getBlockState().getBlock();
        return SccNetworkBlocks.tierOf(block);
    }

    public QuarryTierProfile profile() { return QuarryTierProfile.defaults(tier); }

    public QuarryArea area() {
        int[] effective = new int[FIELDS];
        for (int field = 0; field < FIELDS; field++) effective[field] = effective(field);
        return QuarryArea.from(worldPosition, back(), effective,
                level == null ? -64 : level.getMinBuildHeight(),
                level == null ? 319 : level.getMaxBuildHeight() - 1,
                profile().layers());
    }

    public long estimate() { return area().total(); }

    public Map<String, Integer> estimateOres() { return estimateOres; }
    public int unknownOres() { return unknownOres; }
    public boolean estimateDone() { return estimateDone; }
    public int estimateStep() { return estimateStep; }

    /** Original requestEstimate(): clears the sampled map and restarts the scan. */
    public void requestEstimate() {
        estimateOres.clear();
        unknownOres = 0;
        estimateDone = false;
        scanCursor = 0L;
        setChanged();
        pushEstimate();
    }

    /**
     * Original tickEstimate(): samples the work area every {@code estimateStep}
     * blocks, counting ore blocks. A sample whose chunk is not loaded is added
     * to {@code unknown} instead of loading it. Bounded to 2048 samples a tick.
     */
    public void tickEstimate(ServerLevel serverLevel) {
        if (scanCursor < 0L || estimateDone) return;
        QuarryArea area = area();
        if (scanCursor == 0L) {
            double factor = area.volume() / 3_000_000.0;
            estimateStep = factor <= 1.0 ? 1 : (int) Math.ceil(Math.sqrt(factor));
        }
        int step = Math.max(1, estimateStep);
        int columnsX = (area.sizeX() + step - 1) / step;
        int columnsZ = (area.sizeZ() + step - 1) / step;
        long total = (long) columnsX * columnsZ * area.sizeY();
        int sample = step * step;
        int budget = 2048;
        long chunkKey = Long.MIN_VALUE;
        net.minecraft.world.level.chunk.LevelChunk chunk = null;
        while (budget-- > 0 && scanCursor < total) {
            long index = scanCursor++;
            int columnX = (int) (index % columnsX);
            int columnZ = (int) (index / columnsX % columnsZ);
            int layer = (int) (index / ((long) columnsX * columnsZ));
            int x = area.minX() + Math.min(area.sizeX() - 1, columnX * step + step / 2);
            int z = area.minZ() + Math.min(area.sizeZ() - 1, columnZ * step + step / 2);
            BlockPos samplePos = new BlockPos(x, area.maxY() - layer, z);
            long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
            if (key != chunkKey) {
                chunkKey = key;
                chunk = serverLevel.getChunkSource().getChunkNow(x >> 4, z >> 4);
            }
            if (chunk == null) {
                unknownOres += sample;
            } else {
                BlockState sampled = chunk.getBlockState(samplePos);
                if (!sampled.isAir() && QuarryOreTags.isOre(sampled)) {
                    estimateOres.merge(BuiltInRegistries.BLOCK.getKey(sampled.getBlock()).toString(),
                            sample, Integer::sum);
                }
            }
        }
        if (scanCursor >= total) {
            estimateDone = true;
            scanCursor = -1L;
            setChanged();
            pushEstimate();
        } else if (serverLevel.getGameTime() % 40L == 0L) {
            pushEstimate();
        }
    }

    /** Sends the bounded estimate view to players tracking this quarry (original markClient/sync). */
    private void pushEstimate() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        List<String> ores = new ArrayList<>(estimateOres.size());
        List<Integer> counts = new ArrayList<>(estimateOres.size());
        estimateOres.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(de.scc.calculator.network.payload.QuarryEstimatePayload.MAX_ORES)
                .forEach(entry -> { ores.add(entry.getKey()); counts.add(entry.getValue()); });
        de.scc.calculator.platform.PlatformNetwork.sendToPlayersTrackingBlock(serverLevel, worldPosition,
                new de.scc.calculator.network.payload.QuarryEstimatePayload(worldPosition,
                        estimateDone, estimateStep, unknownOres, ores, counts));
    }

    /**
     * Re-applies the tier and world limits to one configured field. Persisted
     * fields are re-clamped here so old or damaged NBT cannot build an area
     * that lies outside the world or overflows the traversal.
     */
    private int effective(int field) {
        QuarryTierProfile limits = profile();
        return QuarrySurvey.clampField(field, fields[field], limits.maxSide(), limits.maxSide(),
                limits.maxDepth(), maxHeight(), fields[1], fields[0]);
    }

    private int maxHeight() {
        return level == null ? 384 : Math.max(0, level.getMaxBuildHeight() - 1 - worldPosition.getY());
    }

    private void normalizeFields() {
        QuarryTierProfile limits = profile();
        for (int field : new int[]{0, 1, 2, 5, 3, 4}) {
            fields[field] = QuarrySurvey.clampField(field, fields[field], limits.maxSide(), limits.maxSide(),
                    limits.maxDepth(), maxHeight(), fields[1], fields[0]);
        }
    }

    public void toggleRunning() {
        running = !running;
        if (running && !orbital()) {
            // A finished area must not turn the run button into a no-op.
            if (cursor >= area().total() && holes.isEmpty()) cursor = 0L;
        }
        status = running ? "starting" : "idle";
        operationTick = 0;
        syncActive();
        setChanged();
    }

    public void setStatus(String value) {
        status = value == null ? "unknown" : value;
        setChanged();
    }

    public void pause(String reason) {
        running = false;
        ACTIVE.remove(this);
        status = reason;
        syncActive();
        setChanged();
    }

    /** Transient wait: keeps the machine armed so it retries on the next tick. */
    public void await(String reason) {
        status = reason;
        setChanged();
    }

    public boolean running() { return running; }
    public String status() { return status; }
    public String ownerName() { return ownerName; }
    public long cursor() { return cursor; }
    public long mined() { return mined; }
    public long skipped() { return skipped; }
    public long voided() { return voided; }
    public int energy() { return energy; }
    public int lastCost() { return lastCost; }
    public long filled() { return filled; }
    public boolean refillPit() { return refillPit; }
    public boolean replaceFluids() { return replaceFluids; }
    public Set<Long> holes() { return Collections.unmodifiableSet(holes); }
    public int field(int index) { return index >= 0 && index < FIELDS ? fields[index] : 0; }
    public Direction back() {
        BlockState state = getBlockState();
        Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
        // Placement faces the block towards the player, so the work area lies
        // on the opposite side - same convention as the original quarry.
        return facing.getOpposite();
    }
    public int unlockedCards() { return Math.min(CARD_SLOTS, tier.ordinal() + 1); }

    public boolean hasCard(QuarryCardItem.Kind kind) {
        if (kind == null) return false;
        for (int slot = 0; slot < unlockedCards(); slot++) {
            ItemStack stack = cards.getStackInSlot(slot);
            if (stack.getItem() instanceof QuarryCardItem card && card.kind() == kind) return true;
        }
        return false;
    }

    /** Orbital mode replaces the area traversal; it never digs a hole. */
    public boolean orbital() {
        return hasCard(QuarryCardItem.Kind.ORBITAL);
    }

    public static int orbitalFe() {
        return Math.max(0, SccBalance.orbital().fePerHaul());
    }

    public int orbitalKinds() { return orbitalKinds; }

    public void setOrbitalKinds(int value) {
        orbitalKinds = Math.max(0, value);
        setChanged();
    }

    public long energyCost() {
        long cost = profile().energyPerBlock();
        for (int slot = 0; slot < unlockedCards(); slot++) {
            ItemStack stack = cards.getStackInSlot(slot);
            if (stack.getItem() instanceof QuarryCardItem card && card.kind().contributesSurcharge()) {
                cost += card.kind().surcharge();
            }
        }
        return Math.max(1L, cost);
    }

    /** Bounded operation clock: area work uses tier speed, orbital work uses haul speed. */
    public boolean operationReady() {
        QuarryTierProfile profile = profile();
        int period = orbital() ? profile.orbitalTicks() : profile.ticksPerOperation();
        operationTick++;
        if (operationTick < period) return false;
        operationTick = 0;
        return true;
    }

    public boolean applySurvey(QuarrySurvey selected, Player actor) {
        if (!mayEdit(actor) || selected == null || level == null || !selected.dimension().equals(level.dimension())
                || !selected.core().equals(worldPosition) || selected.back() != back()) return false;
        int[] selectedFields = selected.clampAll(selected.fields());
        System.arraycopy(selectedFields, 0, fields, 0, FIELDS);
        cursor = 0L;
        holes.clear();
        settle.clear();
        // Original areaChanged(): the ore estimate belongs to the old area.
        estimateOres.clear();
        unknownOres = 0;
        estimateDone = false;
        scanCursor = 0L;
        // Orbital mining never reads the area fields, so a survey must not stop it.
        if (!orbital()) {
            running = false;
            status = "survey_applied";
            syncActive();
        }
        setChanged();
        return true;
    }

    public void toggleRefill() { refillPit = !refillPit; setChanged(); }
    public void toggleReplaceFluids() { replaceFluids = !replaceFluids; setChanged(); }

    public void adjust(int field, int delta) {
        if (field < 0 || field >= FIELDS) return;
        setField(field, fields[field] + delta);
    }

    public void setField(int field, int value) {
        if (field < 0 || field >= FIELDS) return;
        QuarryTierProfile limits = profile();
        fields[field] = QuarrySurvey.clampField(field, value, limits.maxSide(), limits.maxSide(),
                limits.maxDepth(), maxHeight(), fields[1], fields[0]);
        ItemStack tool = survey.getStackInSlot(0);
        if (!tool.isEmpty()) {
            QuarrySurveyItem.setFields(tool, fields);
            survey.setStackInSlot(0, tool);
        }
        cursor = 0L;
        holes.clear();
        settle.clear();
        estimateOres.clear();
        unknownOres = 0;
        estimateDone = false;
        scanCursor = 0L;
        setChanged();
    }

    public SccItemStackHandler cards() { return cards; }
    public SccItemStackHandler buffer() { return buffer; }
    public SccItemStackHandler survey() { return survey; }

    public int comparatorLevel() {
        if (orbital()) return 0;
        if (running) return 15;
        if (mined > 0) return 8;
        return owner == null ? 0 : 1;
    }

    public void restart() {
        cursor = 0L;
        mined = skipped = voided = filled = 0L;
        orbitalKinds = 0;
        holes.clear();
        settle.clear();
        operationTick = 0;
        running = false;
        status = "idle";
        syncActive();
        setChanged();
    }

    public void advanceCursor() {
        cursor++;
        setChanged();
    }

    public void skip(BlockPos pos) {
        skipped++;
        // Holes only matter for pit refilling; not recording them keeps very
        // large areas from growing an unbounded persisted set.
        if (refillPit) recordHole(pos);
        advanceCursor();
    }

    public void recordMined(BlockPos pos, long dropCount) {
        mined++;
        filled += dropCount;
        if (refillPit) recordHole(pos);
        advanceCursor();
    }

    /** Adds a refill hole, discarding the oldest one when {@link #MAX_HOLES} is reached. */
    private void recordHole(@Nullable BlockPos pos) {
        if (pos == null) return;
        holes.add(pos.asLong());
        Iterator<Long> oldest = holes.iterator();
        while (holes.size() > MAX_HOLES && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }

    /** Records one orbital haul: no cursor advance and no hole, because nothing is dug. */
    public void recordOrbitalHaul() {
        mined++;
        setChanged();
    }

    public void addVoided(long count) {
        voided += Math.max(0L, count);
        setChanged();
    }

    /** Original StarQuarry power group: machines. */
    @Override
    public String powerGroup() {
        return SccPowerGrid.MACHINES;
    }

    public boolean consumeEnergy(SccNetworkView network, long cost) {        long drawn = QuarryPowerAccess.draw(network, cost, false);
        if (drawn <= 0L) return false;
        energy = Math.min(Integer.MAX_VALUE, energy + (int) Math.min(drawn, Integer.MAX_VALUE));
        lastCost = (int) Math.min(drawn, Integer.MAX_VALUE);
        setChanged();
        return true;
    }

    /**
     * Live network for this quarry.
     *
     * <p>The quarry's own cell is always the scan origin, but a storage
     * connector that sits against the quarry exposes no network port on its
     * storage face, so the adjacent cable component would stay invisible.
     * Rooting the view at an adjacent recognised node keeps that network
     * reachable - the same fallback the Interface uses. A quarry that is
     * already part of an online component keeps its own view untouched.</p>
     */
    public SccNetworkView network() {
        if (level == null) return SccNetworkView.empty(null, worldPosition);
        SccNetworkView view = SccNetworkCache.view(level, worldPosition);
        if (view.online()) return view;
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = worldPosition.relative(direction);
            if (!level.hasChunkAt(neighbour) || !SccNetworkScanner.isNode(level, neighbour)) continue;
            SccNetworkView adjacent = SccNetworkCache.view(level, neighbour);
            if (adjacent.online()) return adjacent;
        }
        return view;
    }

    /**
     * Delivers a drop into the SCC network first, then adjacent inventories,
     * then the local buffer, and only physically drops what nothing accepted.
     */
    public void routeDrops(List<ItemStack> drops, SccNetworkView network) {
        if (drops == null || drops.isEmpty()) return;
        for (ItemStack drop : smelted(drops)) {
            if (drop == null || drop.isEmpty()) continue;
            try {
                ItemStack remainder = insertNetwork(network, drop.copy());
                remainder = insertNeighbours(remainder);
                if (!remainder.isEmpty()) remainder = buffer.insertItemAnySlot(remainder, false);
                if (!remainder.isEmpty() && level != null) {
                    Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                            worldPosition.getZ() + 0.5, remainder.copy());
                }
            } catch (RuntimeException failure) {
                LOGGER.warn("Star Quarry could not route {}: {}", drop, failure.toString());
            }
        }
        setChanged();
    }

    /**
     * Smelting card: a drop with a smelting recipe leaves the quarry already
     * processed (ore to ingot). Drops without a recipe pass through untouched,
     * and the original stack is kept when the recipe yields nothing.
     */
    private List<ItemStack> smelted(List<ItemStack> drops) {
        if (!hasCard(QuarryCardItem.Kind.SMELT) || !(level instanceof ServerLevel server)) return drops;
        List<ItemStack> processed = new ArrayList<>(drops.size());
        for (ItemStack drop : drops) {
            if (drop == null || drop.isEmpty()) continue;
            var recipe = server.getRecipeManager()
                    .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(drop), server);
            if (recipe.isEmpty()) {
                processed.add(drop);
                continue;
            }
            ItemStack result = recipe.get().value().getResultItem(server.registryAccess());
            if (result.isEmpty()) {
                processed.add(drop);
                continue;
            }
            ItemStack out = result.copy();
            out.setCount(result.getCount() * drop.getCount());
            processed.add(out);
        }
        return processed;
    }

    /** Drains the machine buffer into the network and adjacent chests when possible. */
    public void flushBuffer(SccNetworkView network) {
        boolean changed = false;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            ItemStack stack = buffer.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            // Keep the refill material local; it is consumed by refillOne.
            if (refillPit && isFillStack(stack)) continue;
            ItemStack remainder = insertNetwork(network, stack.copy());
            remainder = insertNeighbours(remainder);
            if (remainder.getCount() != stack.getCount()) {
                buffer.setStackInSlot(slot, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
                changed = true;
            }
        }
        if (changed) setChanged();
    }

    private ItemStack insertNetwork(SccNetworkView network, ItemStack stack) {
        if (network == null || stack.isEmpty()) return stack;
        try (Transaction transaction = SccTransactions.open()) {
            long moved = network.itemTransferStorage().insert(
                    ItemVariant.of(stack), stack.getCount(), transaction);
            if (moved > 0L) {
                transaction.commit();
                stack.shrink((int) Math.min(stack.getCount(), moved));
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Star Quarry could not insert into the network: {}", failure.toString());
        }
        return stack;
    }

    public long sealed() { return sealed; }

    /** Slot of the active FILTER card, or -1. */
    public int filterCardSlot() {
        int unlocked = Math.min(unlockedCards(), cards.getSlots());
        for (int slot = 0; slot < unlocked; slot++) {
            if (cards.getStackInSlot(slot).getItem() instanceof QuarryCardItem card
                    && card.kind() == QuarryCardItem.Kind.FILTER) return slot;
        }
        return -1;
    }

    @Nullable
    private ItemFilter activeFilter() {
        int slot = filterCardSlot();
        if (slot < 0) return null;
        ItemStack stack = cards.getStackInSlot(slot);
        Object source = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (filterCache == null || source != filterSource) {
            filterCache = QuarryCardItem.filterOf(stack);
            filterSource = source;
        }
        return filterCache.isEmpty() ? null : filterCache;
    }

    /** FILTER card: true when the quarry may mine this block. */
    public boolean filterAccepts(BlockState state) {
        ItemFilter filter = activeFilter();
        if (filter == null || state == null) return true;
        Item item = state.getBlock().asItem();
        // Blocks without an item (e.g. fire) follow the blacklist flag, like the original.
        return item == Items.AIR ? filter.blacklist() : filter.accepts(new ItemStack(item));
    }

    /** Updates one filter slot (-1 = blacklist) on the installed FILTER card. */
    public void editFilter(int slot, @Nullable String entry) {
        int cardSlot = filterCardSlot();
        if (cardSlot < 0) return;
        ItemStack stack = cards.getStackInSlot(cardSlot).copy();
        ItemFilter filter = QuarryCardItem.filterOf(stack);
        if (slot < 0) {
            filter.setBlacklist("1".equals(entry));
        } else {
            filter.set(slot, entry);
        }
        QuarryCardItem.writeFilter(stack, filter);
        cards.setStackInSlot(cardSlot, stack);
        setChanged();
    }

    /** Remembers a column when a removed block may unblock a falling block above. */
    public void watchAbove(BlockPos pos) {
        if (level == null || settle.size() >= MAX_SETTLE) return;
        BlockState above = level.getBlockState(pos.above());
        if (above.getBlock() instanceof FallingBlock) {
            settle.add(BlockPos.asLong(pos.getX(), 0, pos.getZ()));
        }
    }

    public boolean hasSettle() { return !settle.isEmpty(); }

    @Nullable
    public Long firstSettle() { return settle.isEmpty() ? null : settle.iterator().next(); }

    public long settleAt() { return settleAt; }

    public void deferSettle(long ticks) {
        settleAt = (level == null ? 0L : level.getGameTime()) + Math.max(0L, ticks);
    }

    /** Re-queues a column that still dropped blocks, exactly like the original. */
    public void finishSettleColumn(long column, int dropped, long now) {
        settle.remove(column);
        if (dropped > 0) {
            settle.add(column);
            settleAt = now + 40L;
        }
    }

    /** True for the blocks the original mine() handles through its liquid branch. */
    public static boolean isFluidTarget(BlockState state) {
        return state != null && (state.getBlock() instanceof LiquidBlock || state.is(Blocks.BUBBLE_COLUMN));
    }

    /**
     * Original mine() liquid branch: replace-fluids seals a source with filler,
     * otherwise the FLUIDS card pumps it into the network. Returns the
     * {@code FLUID_*} step the engine must apply to the area cursor.
     */
    public int handleFluid(ServerLevel serverLevel, SccNetworkView network, BlockPos pos, BlockState state) {
        FluidState fluid = state.getFluidState();
        if (replaceFluids && fluid.isSource()) return replaceFluid(serverLevel, network, pos, state);
        if (hasCard(QuarryCardItem.Kind.FLUIDS)) return removeFluid(serverLevel, network, pos, state);
        return FLUID_SKIP;
    }

    private int replaceFluid(ServerLevel serverLevel, SccNetworkView network, BlockPos pos, BlockState state) {
        long cost = fillCost();
        if (QuarryPowerAccess.draw(network, cost, true) < cost) {
            setStatus("no_energy");
            return FLUID_WAIT;
        }
        if (!QuarryProtection.mayEdit(serverLevel, owner, pos)) return FLUID_SKIP;
        ItemStack filler = takeFiller(network, sealOrder());
        if (filler.isEmpty() || !(filler.getItem() instanceof BlockItem blockItem)) {
            setStatus("nofill");
            return FLUID_WAIT;
        }
        FluidState fluid = state.getFluidState();
        if (hasCard(QuarryCardItem.Kind.FLUIDS) && fluid.isSource()) insertFluid(network, fluid);
        consumeEnergy(network, cost);
        serverLevel.setBlock(pos, blockItem.getBlock().defaultBlockState(), 3);
        filled++;
        advanceCursor();
        setStatus("mining");
        return FLUID_MINED;
    }

    private int removeFluid(ServerLevel serverLevel, SccNetworkView network, BlockPos pos, BlockState state) {
        long cost = Math.max(1L, profile().energyPerBlock() / 2);
        if (QuarryPowerAccess.draw(network, cost, true) < cost) {
            setStatus("no_energy");
            return FLUID_WAIT;
        }
        if (!QuarryProtection.mayEdit(serverLevel, owner, pos)) return FLUID_SKIP;
        FluidState fluid = state.getFluidState();
        if (fluid.isSource()) insertFluid(network, fluid);
        consumeEnergy(network, cost);
        serverLevel.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        advanceCursor();
        seal(serverLevel, network, pos);
        if (hasCard(QuarryCardItem.Kind.FILL) && fluid.isSource()) fill(serverLevel, network, pos, state);
        setStatus("mining");
        return FLUID_MINED;
    }

    /**
     * Seals source liquids that touch the work-area border so the pit does not
     * flood, taking filler from the buffer first and then from the network.
     */
    public void seal(ServerLevel serverLevel, SccNetworkView network, BlockPos pos) {
        if (serverLevel == null) return;
        QuarryArea area = area();
        boolean border = pos.getX() == area.minX() || pos.getX() == area.maxX()
                || pos.getZ() == area.minZ() || pos.getZ() == area.maxZ()
                || pos.getY() == area.maxY();
        if (!border) return;
        for (Direction direction : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH,
                Direction.WEST, Direction.EAST}) {
            BlockPos neighbour = pos.relative(direction);
            if (area.contains(neighbour) || neighbour.equals(worldPosition) || !serverLevel.isLoaded(neighbour)) continue;
            if (!(serverLevel.getBlockState(neighbour).getBlock() instanceof LiquidBlock)) continue;
            if (!QuarryProtection.mayEdit(serverLevel, owner, neighbour)) continue;
            ItemStack filler = takeFiller(network, replaceFluids ? sealOrder() : SEAL_ORDER);
            if (filler.isEmpty() || !(filler.getItem() instanceof BlockItem blockItem)) return;
            serverLevel.setBlock(neighbour, blockItem.getBlock().defaultBlockState(), 3);
            sealed++;
        }
    }

    private Item[] sealOrder() {
        Item[] order = new Item[SEAL_ORDER.length + 1];
        order[0] = fillBlock().asItem();
        System.arraycopy(SEAL_ORDER, 0, order, 1, SEAL_ORDER.length);
        return order;
    }

    private long fillCost() {
        return Math.max(1L, profile().energyPerBlock() * QuarryCardItem.Kind.FILL.surcharge / 100);
    }

    /**
     * Original FILL card: the just-mined position is refilled with a block from
     * the buffer or the network, chosen by the kind of block that was mined.
     */
    public void fill(ServerLevel serverLevel, SccNetworkView network, BlockPos pos, BlockState state) {
        if (serverLevel == null || state == null) return;
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        Item[] order = path.contains("deepslate")
                ? new Item[]{Items.COBBLED_DEEPSLATE, Items.COBBLESTONE, Items.DIRT, Items.NETHERRACK}
                : path.contains("nether")
                    ? new Item[]{Items.NETHERRACK, Items.COBBLESTONE, Items.DIRT}
                    : new Item[]{Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.NETHERRACK};
        ItemStack filler = takeFiller(network, order);
        if (filler.isEmpty() || !(filler.getItem() instanceof BlockItem blockItem)) return;
        consumeEnergy(network, fillCost());
        serverLevel.setBlock(pos, blockItem.getBlock().defaultBlockState(), 3);
        filled++;
    }

    private ItemStack takeFiller(SccNetworkView network, Item[] order) {
        Storage<ItemVariant> storage = network == null ? null : network.itemTransferStorage();
        for (Item item : order) {
            if (!(item instanceof BlockItem)) continue;
            for (int slot = 0; slot < buffer.getSlots(); slot++) {
                ItemStack stack = buffer.getStackInSlot(slot);
                if (stack.isEmpty() || !stack.is(item)) continue;
                stack.shrink(1);
                if (stack.isEmpty()) buffer.setStackInSlot(slot, ItemStack.EMPTY);
                setChanged();
                return new ItemStack(item);
            }
            if (storage == null) continue;
            try (Transaction transaction = SccTransactions.open()) {
                long moved = storage.extract(ItemVariant.of(item), 1, transaction);
                if (moved > 0L) {
                    transaction.commit();
                    return new ItemStack(item);
                }
            } catch (RuntimeException failure) {
                LOGGER.warn("Star Quarry could not take filler from the network: {}", failure.toString());
            }
        }
        return ItemStack.EMPTY;
    }

    private void insertFluid(SccNetworkView network, FluidState fluid) {
        if (network == null || fluid == null || fluid.isEmpty()) return;
        Storage<FluidVariant> storage = network.fluidTransferStorage();
        if (storage == null) return;
        try (Transaction transaction = SccTransactions.open()) {
            long moved = storage.insert(FluidVariant.of(fluid.getType()), 1000L, transaction);
            if (moved > 0L) transaction.commit();
        } catch (RuntimeException failure) {
            LOGGER.warn("Star Quarry could not pump fluid into the network: {}", failure.toString());
        }
    }

    private ItemStack insertNeighbours(ItemStack stack) {
        if (stack.isEmpty() || level == null) return stack;
        for (Direction side : Direction.values()) {
            BlockPos neighbour = worldPosition.relative(side);
            if (!level.hasChunkAt(neighbour)) continue;
            try {
                BlockEntity target = level.getBlockEntity(neighbour);
                if (target == null || target instanceof NetworkNode) continue;
                Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, neighbour, side.getOpposite());
                if (storage == null && target instanceof Container container) {
                    storage = InventoryStorage.of(container, side.getOpposite());
                }
                if (storage == null) continue;
                storage = withTransaction(storage);
                long moved = storage.insert(ItemVariant.of(stack), stack.getCount(), null);
                if (moved > 0L) stack.shrink((int) Math.min(stack.getCount(), moved));
                if (stack.isEmpty()) break;
            } catch (RuntimeException failure) {
                LOGGER.warn("Star Quarry could not deliver to {} at {}", side, neighbour, failure);
            }
        }
        return stack;
    }

    /**
     * Adapter around a foreign item storage. Fabric's transfer contract expects
     * a live transaction context, and vanilla inventories (and modded storages)
     * call back into it while inserting; passing {@code null} directly throws.
     * The adapter also keeps a broken neighbour from tearing down the tick.
     */
    private static Storage<ItemVariant> withTransaction(Storage<ItemVariant> storage) {
        return new Storage<>() {
            @Override
            public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
                if (transaction != null) return storage.insert(resource, maxAmount, transaction);
                try (Transaction opened = SccTransactions.open()) {
                    long moved = storage.insert(resource, maxAmount, opened);
                    if (moved > 0L) opened.commit();
                    return moved;
                }
            }

            @Override
            public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
                if (transaction != null) return storage.extract(resource, maxAmount, transaction);
                try (Transaction opened = SccTransactions.open()) {
                    long moved = storage.extract(resource, maxAmount, opened);
                    if (moved > 0L) opened.commit();
                    return moved;
                }
            }

            @Override
            public Iterator<StorageView<ItemVariant>> iterator() {
                return storage.iterator();
            }
        };
    }

    /** Places one fill block from the local buffer into a persisted hole. */
    public void refillOne(ServerLevel serverLevel) {
        if (!refillPit || holes.isEmpty()) return;
        Block fillBlock = fillBlock();
        ItemStack fill = findFillStack(fillBlock);
        if (fill.isEmpty()) return;
        Iterator<Long> iterator = holes.iterator();
        while (iterator.hasNext()) {
            long packed = iterator.next();
            BlockPos target = BlockPos.of(packed);
            if (!QuarryChunkAccess.mayProcess(serverLevel, worldPosition, target)) continue;
            if (!serverLevel.getBlockState(target).isAir()) {
                iterator.remove();
                continue;
            }
            if (!QuarryProtection.mayEdit(serverLevel, owner, target)) return;
            try {
                serverLevel.setBlock(target, fillBlock.defaultBlockState(), 3);
            } catch (RuntimeException failure) {
                iterator.remove();
                LOGGER.warn("Star Quarry could not refill {}: {}", target, failure.toString());
                continue;
            }
            fill.shrink(1);
            iterator.remove();
            filled++;
            setChanged();
            return;
        }
    }

    private Block fillBlock() {
        ResourceLocation requested = ResourceLocation.tryParse(fillItem);
        Block block = requested == null ? Blocks.COBBLESTONE : BuiltInRegistries.BLOCK.get(requested);
        return block == null || block == Blocks.AIR ? Blocks.COBBLESTONE : block;
    }

    private boolean isFillStack(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == fillBlock().asItem();
    }

    private ItemStack findFillStack(Block block) {
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            ItemStack stack = buffer.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.getItem() == block.asItem()) return stack;
        }
        return ItemStack.EMPTY;
    }

    private void syncActive() {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (state.hasProperty(StarQuarryBlock.ACTIVE)
                && state.getValue(StarQuarryBlock.ACTIVE) != running) {
            level.setBlock(worldPosition, state.setValue(StarQuarryBlock.ACTIVE, running), 3);
        }
        level.updateNeighbourForOutputSignal(worldPosition, state.getBlock());
    }

    public void dropContents(Level level, BlockPos pos) {
        for (int slot = 0; slot < cards.getSlots(); slot++) {
            ItemStack stack = cards.getStackInSlot(slot);
            if (!stack.isEmpty()) pop(level, pos, stack.copy());
            cards.setStackInSlot(slot, ItemStack.EMPTY);
        }
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            ItemStack stack = buffer.getStackInSlot(slot);
            if (!stack.isEmpty()) pop(level, pos, stack.copy());
            buffer.setStackInSlot(slot, ItemStack.EMPTY);
        }
        ItemStack tool = survey.getStackInSlot(0);
        if (!tool.isEmpty()) pop(level, pos, tool.copy());
        survey.setStackInSlot(0, ItemStack.EMPTY);
    }

    private static void pop(Level level, BlockPos pos, ItemStack stack) {
        if (!level.isClientSide && !stack.isEmpty()) {
            Containers.dropItemStack(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, stack);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, StarQuarryBlockEntity quarry) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        quarry.tickEstimate(serverLevel);
        if (!quarry.running) {
            ACTIVE.remove(quarry);
            if (state.hasProperty(StarQuarryBlock.ACTIVE) && state.getValue(StarQuarryBlock.ACTIVE)) {
                level.setBlock(pos, state.setValue(StarQuarryBlock.ACTIVE, false), 3);
            }
            return;
        }
        ACTIVE.add(quarry);
        if (!QuarryExecutionAccess.available()) {
            quarry.pause("engine_not_bound");
            return;
        }
        if (!QuarryPowerAccess.available() || !QuarryProtection.hasProviders()) {
            quarry.pause("providers_unavailable");
            return;
        }
        try {
            QuarryExecutionAccess.tick(serverLevel, pos, quarry);
        } catch (Throwable failure) {
            // Vanilla does not guard block entity tickers. An exception from a
            // modded loot table, worldgen feature or inventory must stop this
            // quarry, not the game.
            LOGGER.error("Star Quarry operation failed at {} in {}", pos,
                    serverLevel.dimension().location(), failure);
            try {
                quarry.pause("error");
            } catch (Throwable secondary) {
                LOGGER.error("Star Quarry could not pause after a failure", secondary);
                quarry.running = false;
                quarry.status = "error";
            }
        }
    }

    /** Graceful shutdown: persist a stopped state before the server saves the level. */
    public static void pauseAll(MinecraftServer server) {
        if (server == null) return;
        List<StarQuarryBlockEntity> active;
        synchronized (ACTIVE) {
            active = List.copyOf(ACTIVE);
        }
        for (StarQuarryBlockEntity quarry : active) {
            if (quarry.running) quarry.pause("paused_on_shutdown");
        }
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("scc.gui.quarry.title");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new StarQuarryMenu(containerId, inventory, worldPosition);
    }

    @Override
    public void setRemoved() {
        Level current = level;
        super.setRemoved();
        if (current != null) SccNetworkCache.invalidate(current);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putString("OwnerName", ownerName);
        tag.putBoolean("Running", running);
        tag.putString("Status", status);
        tag.putLong("Cursor", cursor);
        tag.putLong("Mined", mined);
        tag.putLong("Skipped", skipped);
        tag.putLong("Voided", voided);
        tag.putInt("Energy", energy);
        tag.putInt("LastCost", lastCost);
        tag.putLong("Filled", filled);
        tag.putBoolean("RefillPit", refillPit);
        tag.putBoolean("ReplaceFluids", replaceFluids);
        tag.putString("FillItem", fillItem);
        tag.putString("Tier", tier.id());
        tag.putInt("OperationTick", operationTick);
        tag.putInt("OrbKinds", orbitalKinds);
        tag.putLongArray("Holes", holes.stream().mapToLong(Long::longValue).toArray());
        tag.putInt("estStep", estimateStep);
        tag.putBoolean("estDone", estimateDone);
        tag.putInt("unknown", unknownOres);
        CompoundTag storedEstimate = new CompoundTag();
        estimateOres.forEach(storedEstimate::putInt);
        tag.put("est", storedEstimate);
        tag.putIntArray("Fields", fields);
        tag.put("Cards", cards.serializeNBT(registries));
        tag.put("Buffer", buffer.serializeNBT(registries));
        tag.put("Survey", survey.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        ownerName = tag.getString("OwnerName");
        running = tag.getBoolean("Running");
        status = tag.getString("Status");
        cursor = Math.max(0L, tag.getLong("Cursor"));
        mined = Math.max(0L, tag.getLong("Mined"));
        skipped = Math.max(0L, tag.getLong("Skipped"));
        voided = Math.max(0L, tag.getLong("Voided"));
        energy = Math.max(0, tag.getInt("Energy"));
        lastCost = Math.max(0, tag.getInt("LastCost"));
        filled = Math.max(0L, tag.getLong("Filled"));
        refillPit = tag.getBoolean("RefillPit");
        replaceFluids = tag.getBoolean("ReplaceFluids");
        fillItem = tag.contains("FillItem") ? tag.getString("FillItem") : "minecraft:cobblestone";
        SccTier savedTier = tag.contains("Tier") ? SccTier.byId(tag.getString("Tier")) : null;
        tier = savedTier == null ? tierFromBlock() : savedTier;
        operationTick = Math.max(0, tag.getInt("OperationTick"));
        orbitalKinds = tag.contains("OrbKinds") ? Math.max(0, tag.getInt("OrbKinds")) : 0;
        estimateStep = Math.max(1, tag.getInt("estStep"));
        estimateDone = tag.getBoolean("estDone");
        unknownOres = Math.max(0, tag.getInt("unknown"));
        estimateOres.clear();
        CompoundTag storedEstimate = tag.getCompound("est");
        for (String key : storedEstimate.getAllKeys()) {
            estimateOres.put(key, Math.max(0, storedEstimate.getInt(key)));
        }
        // The scan cursor is not persisted: an unfinished scan restarts on demand,
        // exactly like the original loadAdditional + requestEstimate path.
        scanCursor = -1L;
        holes.clear();
        long[] savedHoles = tag.getLongArray("Holes");
        // Old saves may predate the cap: keep the newest positions.
        for (int i = Math.max(0, savedHoles.length - MAX_HOLES); i < savedHoles.length; i++) {
            holes.add(savedHoles[i]);
        }
        int[] savedFields = tag.getIntArray("Fields");
        if (savedFields.length == FIELDS) {
            System.arraycopy(savedFields, 0, fields, 0, FIELDS);
            normalizeFields();
        }
        if (tag.contains("Cards")) cards.deserializeNBT(registries, tag.getCompound("Cards"));
        if (tag.contains("Buffer")) buffer.deserializeNBT(registries, tag.getCompound("Buffer"));
        if (tag.contains("Survey")) survey.deserializeNBT(registries, tag.getCompound("Survey"));
        // Do not resume destructive work automatically after a world load.
        if (running) {
            running = false;
            status = "paused_after_load";
        }
        syncActive();
    }
}
