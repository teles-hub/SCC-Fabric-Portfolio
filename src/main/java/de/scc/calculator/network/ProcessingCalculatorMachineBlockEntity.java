package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Live machine layer of the Processing Calculator.
 *
 * <p>Bridges the Fabric Transfer API inventory of the machine in front, keeps
 * planned inputs stocked from the SCC network, drains results back, and draws
 * the tier's energy rate from real SCC energy stores while the device works.
 * All item movement is transactional and bounded; no chunk is ever loaded.</p>
 */
public class ProcessingCalculatorMachineBlockEntity extends ProcessingCalculatorBlockEntity {
    private static final int DETECT_INTERVAL = 100;

    public ProcessingCalculatorMachineBlockEntity(BlockPos pos, BlockState state) {
        this(ProcessingCalculatorRegistry.PROCESSING_BE.get(), pos, state);
    }

    protected ProcessingCalculatorMachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Resolves the aggregate network view through the cable this device sits on. */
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

    @Nullable private ComposterStation composter;
    @Nullable private StoneSaw stoneSaw;
    @Nullable private SmithingBench bench;
    @Nullable private ItemHandlerStorage benchStorage;
    @Nullable private EnderEnchanter.View enderEnchanter;
    @Nullable private ItemHandlerStorage enchanterStorage;

    @Override
    protected void saveAdditional(net.minecraft.nbt.CompoundTag tag,
                                  net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (stoneSaw != null) stoneSaw.save(tag, registries);
        if (bench != null) bench.save(tag, registries);
    }

    @Override
    protected void loadAdditional(net.minecraft.nbt.CompoundTag tag,
                                  net.minecraft.core.HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (level == null) return;
        if (StoneSaw.isSaw(level.getBlockState(machinePos()))) {
            if (stoneSaw == null) stoneSaw = new StoneSaw(() -> level, this::expectedOutputKey, this::setChanged);
            stoneSaw.load(tag, registries);
        }
        if (SmithingBench.isTable(level.getBlockState(machinePos())) || tag.contains("bench", 10)) {
            if (bench == null) bench = new SmithingBench(() -> level, this::setChanged);
            bench.load(tag, registries);
        }
    }

    @Nullable public ProcessingCalculatorMachine machineHandler() {
        if (level == null || !level.hasChunkAt(machinePos())) return null;
        BlockState machineState = level.getBlockState(machinePos());
        if (ComposterStation.isComposter(machineState)) {
            if (composter == null) composter = new ComposterStation(() -> level, this::machinePos);
            return new ProcessingCalculatorMachine(composter.storage());
        }
        if (StoneSaw.isSaw(machineState)) {
            if (stoneSaw == null) stoneSaw = new StoneSaw(() -> level, this::expectedOutputKey, this::setChanged);
            return new ProcessingCalculatorMachine(stoneSaw.at(machineState).storage());
        }
        if (SmithingBench.isTable(machineState)) {
            if (bench == null) bench = new SmithingBench(() -> level, this::setChanged);
            if (benchStorage == null) benchStorage = new ItemHandlerStorage(bench);
            return new ProcessingCalculatorMachine(benchStorage);
        }
        if (!level.isClientSide && EnderEnchanter.isEnchanter(level.getBlockEntity(machinePos()))) {
            if (enderEnchanter == null || !enderEnchanter.samePos(machinePos())) {
                enderEnchanter = new EnderEnchanter.View(() -> level, machinePos(), worldPosition,
                        this::networkView, () -> {
                            StackKey key = expectedOutputKey();
                            return key == null ? ItemStack.EMPTY : key.stack(1);
                        });
                enchanterStorage = null;
            }
            if (enchanterStorage == null) enchanterStorage = new ItemHandlerStorage(enderEnchanter);
            return new ProcessingCalculatorMachine(enchanterStorage);
        }

        Direction side = facing().getOpposite();
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, machinePos(), side);
        if (storage == null && level.getBlockEntity(machinePos()) instanceof Container container) {
            storage = InventoryStorage.of(container, side);
        }
        return storage == null ? null : new ProcessingCalculatorMachine(storage);
    }

    /** Fluid storage of the machine in front, the port equivalent of the original {@code fluidHandler()}. */
    @Nullable public Storage<FluidVariant> machineFluidHandler() {
        if (level == null || !level.hasChunkAt(machinePos())) return null;
        return FluidStorage.SIDED.find(level, machinePos(), facing().getOpposite());
    }

    public void detect() {
        if (level == null || level.isClientSide) return;
        if (!level.hasChunkAt(machinePos())) return;
        BlockState machineState = level.getBlockState(machinePos());
        String id = machineState.isAir() ? ""
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(machineState.getBlock()).toString();
        boolean inventory = machineHandler() != null;
        boolean changed = !id.equals(machineId) || inventory != hasInventory;
        machineId = id;
        hasInventory = inventory;
        if (category.isEmpty() && !id.isEmpty()) category = id;
        if (changed) sync();
    }

    public int countInMachine(StackKey key) {
        if (key == null) return 0;
        ProcessingCalculatorMachine machine = machineHandler();
        if (machine == null) return 0;
        return (int) Math.min(Integer.MAX_VALUE, machine.countMatching(key::matches));
    }

    public long storedEnergy() {
        long total = 0L;
        for (SccStorageBlockEntity storage : networkView().storages()) {
            if (storage.kind() != SccStorageBlock.Kind.ENERGY) continue;
            SccEnergyStore store = storage.storage().energy();
            if (store != null) total = saturatedAdd(total, store.storedExact());
        }
        return total;
    }

    public long energyCapacity() {
        long total = 0L;
        for (SccStorageBlockEntity storage : networkView().storages()) {
            if (storage.kind() != SccStorageBlock.Kind.ENERGY) continue;
            SccEnergyStore store = storage.storage().energy();
            if (store != null) total = saturatedAdd(total, store.capacityExact());
        }
        return total;
    }

    /** Draws real energy from the network's energy stores. */
    public boolean consumeEnergy(long amount, boolean simulate) {
        if (amount <= 0L) return true;
        long remaining = amount;
        for (SccStorageBlockEntity storage : networkView().storages()) {
            if (storage.kind() != SccStorageBlock.Kind.ENERGY) continue;
            SccEnergyStore store = storage.storage().energy();
            if (store == null) continue;
            remaining -= store.take(remaining, simulate);
            if (remaining <= 0L) return true;
        }
        return remaining <= 0L;
    }

    public long energyPerWork() {
        return Math.max(0L, tierFromBlock().energyRate() / 20L);
    }

    public ItemStack pushInto(ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        if (lockedNow()) return stack;
        return pushInternal(stack, simulate);
    }

    protected ItemStack pushInternal(ItemStack stack, boolean simulate) {
        ProcessingCalculatorMachine machine = machineHandler();
        if (machine == null) return stack;
        ItemStack remaining = stack.copy();
        if (reverseInsert) {
            for (int slot = machine.getSlots() - 1; slot >= 0 && !remaining.isEmpty(); slot--) {
                remaining = machine.insertItem(slot, remaining, simulate);
            }
        } else {
            for (int slot = 0; slot < machine.getSlots() && !remaining.isEmpty(); slot++) {
                remaining = machine.insertItem(slot, remaining, simulate);
            }
        }
        return remaining;
    }

    public ItemStack takeBack(@Nullable StackKey key, int amount) {
        if (key == null || amount <= 0) return ItemStack.EMPTY;
        ProcessingCalculatorMachine machine = machineHandler();
        return machine == null ? ItemStack.EMPTY : machine.extractMatching(key::matches, amount);
    }

    /** Every inventory the calculator may push into or take back from. */
    public List<ProcessingCalculatorMachine> reachableHandlers() {
        ProcessingCalculatorMachine machine = machineHandler();
        return machine == null ? List.of() : List.of(machine);
    }

    @Override public boolean stillWorking() {
        for (StackKey key : decodeKeys(jobConsumed)) {
            if (countInMachine(key) > 0) return true;
        }
        return false;
    }

    public long ingredientLoad() {
        long total = 0L;
        for (StackKey key : decodeKeys(jobConsumed)) total += countInMachine(key);
        return total;
    }

    public boolean canAccept(ItemStack stack) {
        return stack != null && !stack.isEmpty() && pushInto(stack, true).isEmpty();
    }

    public String refusalReason(ItemStack stack) {
        ProcessingCalculatorMachine machine = machineHandler();
        if (machine == null) return "no machine inventory behind " + facing();
        return machine.getSlots() + " slots, accepts "
                + (stack.getCount() - pushInto(stack, true).getCount()) + "/" + stack.getCount();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  ProcessingCalculatorMachineBlockEntity calculator) {
        if (level == null || level.isClientSide) return;
        calculator.tickServer(level);
    }

    protected void tickServer(Level level) {
        if (isRemoved()) return;
        ModuleSlots.tickHost(level, worldPosition);
        if (cooldown-- > 0) return;
        int step = Math.max(1, (int) Math.round(tierFromBlock().ticksPerOperation / 10.0));
        cooldown = awaitingResult ? 1 : step;

        if ((detectCooldown -= step) <= 0) {
            detectCooldown = DETECT_INTERVAL;
            detect();
        }
        if (awaitingResult) awaitTicks += step;

        // Ordered modules become active after a short delay, mirroring the
        // original installPending cycle: the item is taken from the network,
        // never granted for free.
        if (pendingModules != 0 && (moduleTicks -= step) <= 0) {
            moduleTicks = 40;
            int pending = pendingModules;
            for (int bit : ProcessorModules.BITS) {
                if ((pending & bit) == 0) continue;
                int slot = ProcessorModules.indexOf(bit);
                StackKey key = StackKey.of(ProcessorModules.stack(bit));
                if (slot < 0 || key == null) continue;
                ModuleSlots.installMany(null, this, slot, key, 1);
            }
            sync();
        }

        boolean working = stillWorking();
        if (jobFilterTicks > 0 && !awaitingResult && !working) jobFilterTicks = Math.max(0, jobFilterTicks - step);

        // The original machine only runs while the network can power it. Higher
        // tiers advertise a lower energy rate; the last two advertise none.
        long cost = energyPerWork() * step;
        boolean powered = cost <= 0L || consumeEnergy(cost, true);
        if (powered && cost > 0L) consumeEnergy(cost, false);
        this.powered = powered;

        SccNetworkView view = networkView();
        if (view.online() && powered) {
            if (autoDrain) drainMachine(view);
            if (autoPull && !lockedNow()) pullIntoMachine(view);
            tickFuel(view);
        }

        StackKey expected = expectedOutputKey();
        if (expected != null && expectedUnits > 0L && gotUnits >= expectedUnits) releaseLock();
        if (awaitingResult && awaitTicks > lockTimeout()) releaseLock();

        applyActive(awaitingResult || working || jobFilterTicks > 0);
    }

    private void tickFuel(SccNetworkView view) {
        if (!supplyModule() || fuelItem.isEmpty()) return;
        if ((fuelCooldown -= 1) > 0) return;
        fuelCooldown = 40;
        StackKey key = StackKey.decode(fuelItem);
        if (key == null) return;
        int have = countInMachine(key);
        if (have >= fuelKeep) return;
        ItemStack pulled = view.extract(key, key.stack(1), fuelKeep - have, false);
        if (pulled.isEmpty()) return;
        ItemStack remaining = pushInternal(pulled, false);
        if (!remaining.isEmpty()) insertIntoNetwork(remaining);
    }

    private void pullIntoMachine(SccNetworkView view) {
        java.util.Set<StackKey> planned = decodeKeys(jobInputs);
        if (!planned.isEmpty()) {
            for (StackKey key : planned) {
                ItemStack exemplar = key.stack(1);
                if (exemplar.isEmpty()) continue;
                int room = Math.max(0, 64 - countInMachine(key));
                if (room <= 0) continue;
                ItemStack pulled = view.extract(key, exemplar, room, false);
                if (pulled.isEmpty()) continue;
                ItemStack remaining = pushInternal(pulled, false);
                if (!remaining.isEmpty()) insertIntoNetwork(remaining);
            }
            return;
        }
        int rounds = 0;
        for (var entry : view.itemContents().entrySet()) {
            if (rounds++ >= 8) break;
            StackKey key = entry.getKey();
            if (key == null) continue;
            ItemStack exemplar = key.stack(1);
            if (exemplar.isEmpty()) continue;
            int wanted = Math.min(64, (int) Math.min(64L, entry.getValue()));
            int accepted = wanted - pushInto(exemplar.copyWithCount(wanted), true).getCount();
            if (accepted <= 0) continue;
            ItemStack pulled = view.extract(key, exemplar, accepted, false);
            if (pulled.isEmpty()) continue;
            ItemStack remaining = pushInternal(pulled, false);
            if (!remaining.isEmpty()) insertIntoNetwork(remaining);
        }
    }

    private void drainMachine(SccNetworkView view) {
        ProcessingCalculatorMachine machine = machineHandler();
        if (machine == null) return;
        StackKey expected = expectedOutputKey();
        int moved = 0;
        for (int slot = 0; slot < machine.getSlots(); slot++) {
            ItemStack stack = machine.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            StackKey key = StackKey.of(stack);
            if (key == null) continue;
            // The product of a dispatched operation stays in the machine until
            // the processor observed and acknowledged it. A manual batch lock
            // only releases the expected result, never the inputs.
            if (expected != null && ((jobFilterTicks > 0 && expected.equals(key))
                    || (awaitingResult && !expected.equals(key)))) continue;
            ItemStack simulated = view.insert(stack.copy(), true);
            int movable = stack.getCount() - simulated.getCount();
            if (movable <= 0) continue;
            ItemStack extracted = machine.extractItem(slot, movable, false);
            if (extracted.isEmpty()) continue;
            ItemStack remaining = view.insert(extracted, false);
            if (!remaining.isEmpty()) machine.insertItem(slot, remaining, false);
            int movedNow = extracted.getCount() - remaining.getCount();
            moved += movedNow;
            countTowardsExpected(key, movedNow);
        }
        // Original: furnace experience is collected only when items actually moved.
        if (moved > 0) FurnaceXp.collect(this, view);
    }

    protected void insertIntoNetwork(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        ItemStack remaining = networkView().insert(stack, false);
        if (!remaining.isEmpty() && level != null) {
            net.minecraft.world.Containers.dropItemStack(level, worldPosition.getX() + 0.5,
                    worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, remaining);
        }
    }

    protected void applyActive(boolean active) {
        BlockState state = getBlockState();
        if (!state.hasProperty(ProcessingCalculatorBlock.ACTIVE)
                || state.getValue(ProcessingCalculatorBlock.ACTIVE) == active) return;
        BlockState next = state.setValue(ProcessingCalculatorBlock.ACTIVE, active);
        if (sccHost() != null && sccHostSide() != null) sccHost().updatePartState(sccHostSide(), next);
        else if (level != null) level.setBlock(worldPosition, next, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }
}
