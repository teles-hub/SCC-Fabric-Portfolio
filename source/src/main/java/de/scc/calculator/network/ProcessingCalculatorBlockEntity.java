package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared Processing Calculator state for all six SCC tiers.
 *
 * <p>This base owns the persisted configuration and job bookkeeping of the
 * original device: machine identity, auto pull/drain, batch multiplier,
 * priority, modules, lock mode, the bounded step filter and fuel settings.
 * Live machine and network access lives in
 * {@link ProcessingCalculatorMachineBlockEntity}, so the persisted contract can
 * be reasoned about without a loaded world.</p>
 */
public abstract class ProcessingCalculatorBlockEntity extends SccNetworkBlockEntity
        implements ModuleSlots.Host {
    public enum LockMode {
        OFF("off"), RESULT("result"), EMPTY("empty"), REDSTONE("redstone");
        private final String id;
        LockMode(String id) { this.id = id; }
        public String id() { return id; }
        public LockMode next() { return values()[(ordinal() + 1) % values().length]; }
        public static LockMode of(String value) {
            for (LockMode mode : values()) if (mode.id.equals(value)) return mode;
            return OFF;
        }
    }

    public static final int MAX_BATCH = 4096;
    public static final int PRIORITY_MAX = 64;
    public static final int MODULE_ROUTING = 1;
    public static final int MODULE_SUPPLY = 2;
    public static final int MODULE_PATTERN = 4;
    public static final int MODULE_ALL = 7;
    public static final int FILTER_TICKS = 2400;
    private static final int LOCK_TIMEOUT = 1200;
    private static final int LOCK_TIMEOUT_MAX = 12000;

    protected String machineId = "";
    protected String category = "";
    protected boolean hasInventory;
    protected boolean autoPull = true;
    protected boolean autoDrain;
    protected boolean reverseInsert;
    protected int batchMultiplier = 1;
    protected int priority;
    protected int modules;
    protected int pendingModules;
    protected int orderTimeout;
    protected LockMode lockMode = LockMode.OFF;
    protected boolean lockUntilResult;
    protected boolean awaitingResult;
    protected int awaitTicks;
    protected long expectedUnits;
    protected long gotUnits;
    protected String expectedOutput = "";
    protected String jobInputs = "";
    protected String jobConsumed = "";
    protected int jobFilterTicks;
    protected String stepRecipe = "";
    protected String fuelItem = "";
    protected int fuelKeep = 8;
    protected int cooldown;
    protected int detectCooldown;
    protected int fuelCooldown;
    protected int moduleTicks;
    protected transient boolean powered = true;
    /** Tick until which a logic calculator's {@code calc} node keeps this machine paused. */
    private transient long logicHoldUntil;
    @Nullable protected String manualMachine;
    @Nullable protected String manualCategory;
    @Nullable private TableStation tableStation;
    private transient long lastFlow = -4611686018427387904L;
    private transient String machineWait = "";

    public boolean powered() { return powered; }

    public ProcessingCalculatorBlockEntity(BlockPos pos, BlockState state) {
        this(ProcessingCalculatorRegistry.PROCESSING_BE.get(), pos, state);
    }

    protected ProcessingCalculatorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public SccTier tierFromBlock() {
        return getBlockState().getBlock() instanceof ProcessingCalculatorBlock calculator
                ? calculator.tier() : SccTier.BASIC;
    }

    public TableStation tableStation() {
        if (tableStation == null) tableStation = new TableStation(this);
        return tableStation;
    }

    public int stationKind() {
        if (tableStation != null) return tableStation.kind();
        return level != null && level.isLoaded(machinePos())
                ? TableStation.kindOf(level.getBlockState(machinePos())) : TableStation.NONE;
    }

    public boolean isStation() {
        return stationKind() != TableStation.NONE;
    }

    /**
     * The queued job currently bound to this calculator, or {@code 0}.
     *
     * <p>The original renewed a transient {@code reservedBy}/{@code reserveTicks}
     * lease from the scheduler. The port has no lease: the durable operation
     * journal records the job id together with the machine position, and the
     * Processing Calculator ledger records the operation being executed. Both
     * are read back here instead of keeping a second, unsaved copy of the lease.</p>
     */
    public long heldJob() {
        if (level == null || level.isClientSide) return 0L;
        String operationId = activeOperationId();
        if (operationId == null) return 0L;
        long job = jobOf(operationId);
        return Math.max(0L, job);
    }

    @Nullable
    private String activeOperationId() {
        String machineKey = worldPosition.getX() + "," + worldPosition.getY() + "," + worldPosition.getZ();
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.peek(level);
        if (ledger != null) {
            for (ProcessingCalculatorLedger.Entry entry : ledger.entries()) {
                if (entry.phase() == ProcessingCalculatorLedger.Phase.PREPARING
                        && machineKey.equals(entry.machineKey())) return entry.operationId();
            }
        }
        // Before the processor writes its ledger intent, the scheduler already
        // journaled the operation for this machine position.
        for (SccOperationJournal.Entry entry : worldJournal()) {
            SccOperationJournal.Phase phase = SccOperationJournal.Phase.from(entry.phase());
            if (phase == null || phase.terminal()) continue;
            if (entry.machineX() == worldPosition.getX()
                    && entry.machineY() == worldPosition.getY()
                    && entry.machineZ() == worldPosition.getZ()) return entry.operationId();
        }
        return null;
    }

    private long jobOf(String operationId) {
        SccNetworkView view = network();
        if (view != null) {
            for (BlockPos terminalPos : view.terminals()) {
                SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, terminalPos);
                if (terminal == null) continue;
                for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                    SccCraftJobQueue.Escrow escrow = job.escrow();
                    if (escrow != null && operationId.equals(escrow.operationId())) return job.id();
                }
            }
        }
        for (SccOperationJournal.Entry entry : worldJournal()) {
            if (operationId.equals(entry.operationId())) return entry.jobId();
        }
        return 0L;
    }

    private List<SccOperationJournal.Entry> worldJournal() {
        if (level == null || level.getServer() == null) return List.of();
        return SccWorldOperationData.get(level.getServer()).journal().entries();
    }

    public Direction facing() {
        BlockState state = getBlockState();
        return state.hasProperty(ProcessingCalculatorBlock.FACING)
                ? state.getValue(ProcessingCalculatorBlock.FACING) : Direction.NORTH;
    }

    public BlockPos machinePos() {
        return worldPosition.relative(facing());
    }

    @Override public boolean canConnect(Direction face) {
        return face != null && face != facing();
    }

    public String machineId() { return machineId; }
    public String category() { return category; }
    public boolean hasInventory() { return hasInventory; }
    public boolean hasMachine() { return !machineId.isEmpty() && !"minecraft:air".equals(machineId); }
    public String machineName() { return machineId.isEmpty() ? "nothing" : machineId; }

    public boolean manualPick() {
        return manualMachine != null && !manualMachine.isBlank()
                || manualCategory != null && !manualCategory.isBlank();
    }

    @Nullable
    public String manualMachine() {
        return manualMachine != null && !manualMachine.isBlank() ? manualMachine : null;
    }

    @Nullable
    public String manualCategory() {
        return manualCategory != null && !manualCategory.isBlank() ? manualCategory : null;
    }

    public void setManualPick(@Nullable String machine, @Nullable String pickedCategory) {
        String nextMachine = machine != null && !machine.isBlank() ? machine : null;
        String nextCategory = pickedCategory != null && !pickedCategory.isBlank() ? pickedCategory : null;
        if (nextCategory == null && nextMachine != null) nextCategory = nextMachine;
        manualMachine = nextMachine;
        manualCategory = nextCategory;
        if (nextMachine == null && nextCategory == null) category = "";
        // The original lives on the concrete calculator; the port splits it into a
        // machine subclass, so the live inventory detection happens there.
        if (this instanceof ProcessingCalculatorMachineBlockEntity machineBlock) machineBlock.detect();
        setChanged();
        sync();
    }

    /** The furnace in front has input but no fuel, so it would never make progress. */
    public boolean unfueledFurnace() {
        if (level == null || !level.hasChunkAt(machinePos())) return false;
        if (!(level.getBlockEntity(machinePos()) instanceof AbstractFurnaceBlockEntity furnace)) return false;
        BlockState state = furnace.getBlockState();
        boolean lit = state.hasProperty(AbstractFurnaceBlock.LIT) && state.getValue(AbstractFurnaceBlock.LIT);
        return !lit && !furnace.getItem(0).isEmpty() && furnace.getItem(1).isEmpty();
    }

    public boolean autoPull() { return autoPull; }
    public boolean autoDrain() { return autoDrain; }
    public boolean reverseInsert() { return reverseInsert; }
    public int priority() { return priority; }
    public int modules() { return modules; }
    public int pendingModules() { return pendingModules; }
    public int orderTimeout() { return orderTimeout; }
    public LockMode lockMode() { return lockMode; }

    public boolean hasModule(int bit) { return (modules & bit) != 0; }
    public boolean routingModule() { return hasModule(MODULE_ROUTING); }
    public boolean supplyModule() { return hasModule(MODULE_SUPPLY); }
    public boolean patternModule() { return hasModule(MODULE_PATTERN); }
    public boolean takesModules() { return true; }

    // ---- ModuleSlots.Host: the three processor modules are virtual slots ----

    @Override public @Nullable SccNetworkView network() {
        return level == null ? null : SccNetworkCache.view(level, worldPosition);
    }

    @Override public List<Item> moduleCandidates(int slot) {
        Item item = ProcessorModules.item(ProcessorModules.bitOf(slot));
        return item == null ? List.of() : List.of(item);
    }

    @Override public boolean moduleEmpty(int slot) {
        int bit = ProcessorModules.bitOf(slot);
        return bit != 0 && !hasModule(bit);
    }

    @Override public boolean moduleInsert(int slot, ItemStack stack, boolean simulate) {
        int bit = ProcessorModules.bitOf(slot);
        if (bit == 0 || ProcessorModules.bitOfItem(stack) != bit || hasModule(bit)) return false;
        if (!simulate) {
            setModules(modules | bit);
            if ((pendingModules & bit) != 0) setPendingModules(pendingModules & ~bit);
        }
        return true;
    }

    @Override public ItemStack moduleRemove(int slot) {
        int bit = ProcessorModules.bitOf(slot);
        if (bit == 0 || !hasModule(bit)) return ItemStack.EMPTY;
        ItemStack removed = ProcessorModules.stack(bit);
        setModules(modules & ~bit);
        return removed;
    }

    @Override public ItemStack moduleCopy(int slot) {
        int bit = ProcessorModules.bitOf(slot);
        return bit != 0 && hasModule(bit) ? ProcessorModules.stack(bit) : ItemStack.EMPTY;
    }

    public void setAutoPull(boolean value) {
        if (autoPull == value) return;
        autoPull = value;
        sync();
    }

    public void setAutoDrain(boolean value) {
        if (autoDrain == value) return;
        autoDrain = value;
        sync();
    }

    public void setReverseInsert(boolean value) {
        if (reverseInsert == value) return;
        reverseInsert = value;
        sync();
    }

    public void setBatchMultiplier(int value) {
        int bounded = Math.max(1, Math.min(MAX_BATCH, value));
        if (batchMultiplier == bounded) return;
        batchMultiplier = bounded;
        sync();
    }

    public int batchMultiplier() {
        return Math.max(1, Math.min(MAX_BATCH, batchMultiplier));
    }

    public void setPriority(int value) {
        int bounded = Math.max(-PRIORITY_MAX, Math.min(PRIORITY_MAX, value));
        if (priority == bounded) return;
        priority = bounded;
        sync();
    }

    public void setOrderTimeout(int value) {
        orderTimeout = OrderTimeouts.clamp(value);
        sync();
    }

    public void setModules(int value) {
        int bounded = value & MODULE_ALL;
        if (modules == bounded) return;
        modules = bounded;
        pendingModules &= ~bounded;
        sync();
    }

    public void setPendingModules(int value) {
        int bounded = value & MODULE_ALL & ~modules;
        if (pendingModules == bounded) return;
        pendingModules = bounded;
        sync();
    }

    public void setLockMode(@Nullable LockMode mode) {
        lockMode = mode == null ? LockMode.OFF : mode;
        lockUntilResult = lockMode == LockMode.RESULT || lockMode == LockMode.EMPTY;
        if (lockMode == LockMode.OFF) {
            awaitingResult = false;
            awaitTicks = 0;
        }
        sync();
    }

    public void cycleLockMode() {
        setLockMode(lockMode.next());
    }

    public void setFuelItem(@Nullable StackKey key) {
        fuelItem = key == null ? "" : key.encode();
        sync();
    }

    public void setFuelKeep(int value) {
        fuelKeep = Math.max(1, Math.min(64, value));
        sync();
    }

    public static int nextMultiplier(int current) {
        int value = Math.max(1, Math.min(MAX_BATCH, current));
        return value >= MAX_BATCH ? 1 : value * 2;
    }

    /** Logic calculator {@code calc} node: pause the machine until the given game time. */
    public void holdByLogic(long until) {
        this.logicHoldUntil = until;
    }

    public boolean logicPaused() {
        return this.level != null && this.level.getGameTime() < this.logicHoldUntil;
    }

    public boolean lockedNow() {
        if (logicPaused()) {
            return true;
        }
        return switch (lockMode) {
            case REDSTONE -> level != null && level.hasNeighborSignal(worldPosition);
            case EMPTY -> awaitingResult && stillWorking();
            case RESULT -> awaitingResult;
            case OFF -> false;
        };
    }

    public boolean locksBatches() {
        return lockMode == LockMode.RESULT || lockMode == LockMode.EMPTY;
    }

    public int lockTimeout() {
        int base = Math.min(LOCK_TIMEOUT_MAX, LOCK_TIMEOUT * Math.max(1, batchMultiplier()));
        if (orderTimeout == 0) return base;
        int chosen = OrderTimeouts.ticks(orderTimeout, 0);
        return chosen <= 0 ? base : Math.max(base, chosen);
    }

    public int redstonePower() {
        return awaitingResult || lockedNow() ? 15 : 0;
    }

    public Set<StackKey> lastJobInputs() {
        return decodeKeys(jobInputs);
    }

    public @Nullable StackKey expectedOutputKey() {
        return expectedOutput.isEmpty() ? null : StackKey.decode(expectedOutput);
    }

    public long expectedUnits() { return expectedUnits; }
    public long gotUnits() { return gotUnits; }

    public int progressPercent() {
        if (expectedUnits <= 0L) return 0;
        return (int) Math.max(0L, Math.min(100L, gotUnits * 100L / expectedUnits));
    }

    /** {produced, expected} units of the result the active step is waiting for. */
    public long[] resultProgress() {
        return new long[]{gotUnits, expectedUnits};
    }

    /**
     * The batch lock is the only waiting source in the port; the original also
     * counted create/assembly stations, Extended Crafting tables and Draconic
     * fusion machines, which do not exist here.
     */
    public boolean awaitingResult() {
        return locksBatches() && awaitingResult;
    }

    public long lastFlow() {
        return lastFlow;
    }

    public String machineWait() {
        return machineWait;
    }

    /**
     * True while a dispatched operation is still being driven at this
     * calculator. The original polled the external machine's own running flag;
     * in the port the durable operation ledger is the authoritative record.
     */
    public boolean machineRunning() {
        if (level == null) return false;
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.peek(level);
        if (ledger == null) return false;
        String key = worldPosition.getX() + "," + worldPosition.getY() + "," + worldPosition.getZ();
        for (ProcessingCalculatorLedger.Entry entry : ledger.entries()) {
            if (entry.phase() == ProcessingCalculatorLedger.Phase.PREPARING
                    && key.equals(entry.machineKey())) return true;
        }
        return false;
    }

    public void noteStepRecipe(@Nullable String recipeId, @Nullable net.minecraft.resources.ResourceLocation typeId) {
        if (level == null || level.isClientSide) return;
        if (recipeId != null && !recipeId.isEmpty()) stepRecipe = recipeId;
        jobFilterTicks = FILTER_TICKS;
        setChanged();
    }

    public void beginJob(Set<StackKey> inputs, Set<StackKey> consumed,
                         @Nullable StackKey output, long units) {
        jobInputs = encodeKeys(inputs);
        jobConsumed = encodeKeys(consumed);
        expectedOutput = output == null ? "" : output.encode();
        expectedUnits = Math.max(0L, units);
        gotUnits = 0L;
        jobFilterTicks = FILTER_TICKS;
        if (lockUntilResult) {
            awaitingResult = true;
            awaitTicks = 0;
        }
        sync();
    }

    public void countTowardsExpected(@Nullable StackKey key, int amount) {
        if (key == null || amount <= 0 || expectedOutput.isEmpty()) return;
        if (!key.encode().equals(expectedOutput)) return;
        gotUnits += amount;
        if (level != null) lastFlow = level.getGameTime();
    }

    public void releaseLock() {
        awaitingResult = false;
        awaitTicks = 0;
        expectedUnits = 0L;
        gotUnits = 0L;
        sync();
    }

    /** True while the machine still holds ingredients of the active step. */
    public abstract boolean stillWorking();

    protected static String encodeKeys(Set<StackKey> keys) {
        if (keys == null || keys.isEmpty()) return "";
        StringBuilder encoded = new StringBuilder(64);
        for (StackKey key : keys) {
            if (encoded.length() > 0) encoded.append('\n');
            encoded.append(key.encode());
        }
        return encoded.toString();
    }

    protected static Set<StackKey> decodeKeys(String encoded) {
        if (encoded == null || encoded.isBlank()) return Set.of();
        LinkedHashSet<StackKey> keys = new LinkedHashSet<>();
        for (String part : encoded.split("\n")) {
            StackKey key = StackKey.decode(part.trim());
            if (key != null) keys.add(key);
        }
        return keys;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!machineId.isEmpty()) tag.putString("machine", machineId);
        if (!category.isEmpty()) tag.putString("category", category);
        tag.putBoolean("hasInv", hasInventory);
        tag.putBoolean("autoPull", autoPull);
        if (autoDrain) tag.putBoolean("autoDrain", true);
        if (reverseInsert) tag.putBoolean("reverseInsert", true);
        tag.putInt("priority", priority);
        tag.putInt("batch", batchMultiplier);
        tag.putInt("modules", modules);
        if (pendingModules != 0) tag.putInt("modPending", pendingModules);
        if (orderTimeout != 0) tag.putInt("orderTimeout", orderTimeout);
        tag.putBoolean("lock", lockUntilResult);
        if (lockMode != LockMode.OFF) tag.putString("lockmode", lockMode.id());
        tag.putBoolean("await", awaitingResult);
        tag.putLong("awaitWant", expectedUnits);
        tag.putLong("awaitGot", gotUnits);
        if (!expectedOutput.isEmpty()) tag.putString("jobout", expectedOutput);
        tag.putString("jobin", jobInputs);
        tag.putString("jobuse", jobConsumed);
        tag.putInt("jobfilter", jobFilterTicks);
        tag.putString("step", stepRecipe);
        tag.putString("fuel", fuelItem);
        tag.putInt("fuelKeep", fuelKeep);
        if (manualMachine != null) tag.putString("manualMachine", manualMachine);
        if (manualCategory != null) tag.putString("manualCategory", manualCategory);
        if (tableStation != null) tableStation.save(tag, registries);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        machineId = tag.getString("machine");
        category = tag.getString("category");
        hasInventory = tag.getBoolean("hasInv");
        autoPull = !tag.contains("autoPull") || tag.getBoolean("autoPull");
        autoDrain = tag.getBoolean("autoDrain");
        reverseInsert = tag.getBoolean("reverseInsert");
        priority = Math.max(-PRIORITY_MAX, Math.min(PRIORITY_MAX, tag.getInt("priority")));
        batchMultiplier = Math.max(1, Math.min(MAX_BATCH, tag.contains("batch") ? tag.getInt("batch") : 1));
        modules = tag.getInt("modules") & MODULE_ALL;
        pendingModules = tag.getInt("modPending") & MODULE_ALL & ~modules;
        orderTimeout = OrderTimeouts.clamp(tag.getInt("orderTimeout"));
        lockUntilResult = tag.getBoolean("lock");
        lockMode = tag.contains("lockmode") ? LockMode.of(tag.getString("lockmode"))
                : (lockUntilResult ? LockMode.RESULT : LockMode.OFF);
        lockUntilResult = lockMode == LockMode.RESULT || lockMode == LockMode.EMPTY;
        awaitingResult = tag.getBoolean("await");
        awaitTicks = 0;
        expectedUnits = Math.max(0L, tag.getLong("awaitWant"));
        gotUnits = Math.max(0L, tag.getLong("awaitGot"));
        expectedOutput = tag.getString("jobout");
        jobInputs = tag.getString("jobin");
        jobConsumed = tag.getString("jobuse");
        jobFilterTicks = Math.max(0, Math.min(FILTER_TICKS, tag.getInt("jobfilter")));
        stepRecipe = tag.getString("step");
        fuelItem = tag.getString("fuel");
        fuelKeep = Math.max(1, Math.min(64, tag.contains("fuelKeep") ? tag.getInt("fuelKeep") : 8));
        manualMachine = tag.contains("manualMachine") ? tag.getString("manualMachine") : null;
        manualCategory = tag.contains("manualCategory") ? tag.getString("manualCategory") : null;
        tableStation().load(tag, registries);
        cooldown = 0;
        detectCooldown = 0;
        fuelCooldown = 0;
        moduleTicks = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /**
     * Resolves the calculator at a position, including parts hosted inside a
     * Cable Bus (the bus is the block entity the world returns).
     */
    public static @Nullable ProcessingCalculatorBlockEntity findAt(Level level, BlockPos pos) {
        return findAt(level, pos, null);
    }

    public static @Nullable ProcessingCalculatorBlockEntity findAt(Level level, BlockPos pos,
                                                                    @Nullable Direction preferredSide) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof ProcessingCalculatorBlockEntity calculator) return calculator;
        if (entity instanceof SccCableBusBlockEntity bus) {
            Direction side = preferredSide != null ? preferredSide : bus.lastMenuSide();
            if (side != null && bus.part(side) instanceof ProcessingCalculatorBlockEntity calculator) {
                return calculator;
            }
            for (BlockEntity part : bus.parts()) {
                if (part instanceof ProcessingCalculatorBlockEntity calculator) return calculator;
            }
        }
        return null;
    }
}
