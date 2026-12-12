package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.chisel.ChiselStation;
import de.scc.calculator.compat.chisel.Chisels;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Chisel Calculator block entity.
 *
 * <p>It owns a {@link ChiselStation} (one input, six outputs) and drives it with
 * the original pace model: every tick the pace grows by {@code 0.8} times the
 * network job speed, capped at 64, and the whole part is spent on conversions.
 * The station is also the machine inventory of the calculator, so the shared
 * processing pipeline can plan a job, insert its inputs and read its outputs.
 * The port's "always full" energy policy keeps {@code nopower} reachable in the
 * state model but never starves the machine.</p>
 */
public class ChiselCalculatorBlockEntity extends ProcessingCalculatorMachineBlockEntity {
    public static final int PER_SECOND = 16;
    public static final int STATE_NOMOD = 0;
    public static final int STATE_IDLE = 1;
    public static final int STATE_WORKING = 2;
    public static final int STATE_NOPOWER = 3;
    public static final String[] STATE_KEYS = {"nomod", "idle", "working", "nopower"};

    @Nullable private ChiselStation chisel;
    @Nullable private transient ProcessingCalculatorMachine chiselMachine;
    private transient double pace;
    private transient boolean starved;

    public ChiselCalculatorBlockEntity(BlockPos pos, BlockState state) {
        super(ChiselCalculatorRegistry.CHISEL_CALCULATOR_BE.get(), pos, state);
    }

    @Nullable
    public ChiselStation chisel() {
        if (!Chisels.anyLoaded()) return null;
        if (chisel == null) {
            chisel = new ChiselStation(() -> level, this::expectedOutputKey, this::setChanged);
        }
        return chisel;
    }

    @Nullable
    public Storage<ItemVariant> itemStorage(@Nullable Direction side) {
        ChiselStation station = chisel();
        return station == null ? null : station.storage();
    }

    @Nullable
    @Override
    public ProcessingCalculatorMachine machineHandler() {
        ChiselStation station = chisel();
        if (station == null) return null;
        if (chiselMachine == null) chiselMachine = new ProcessingCalculatorMachine(station.storage());
        return chiselMachine;
    }

    /** The station is the machine, so this calculator never draws network energy. */
    @Override
    public long energyPerWork() {
        return 0L;
    }

    @Override
    protected void tickServer(Level level) {
        if (isRemoved()) return;
        super.tickServer(level);
        tickChisel(level);
    }

    private void tickChisel(Level level) {
        ChiselStation station = chisel();
        if (station == null || !station.busy()) {
            pace = 0.0;
            starved = false;
            return;
        }
        // Sandbox policy: machines see SccMachineEnergySupply, always full.
        if (!powered) {
            starved = true;
            return;
        }
        starved = false;
        double speed = JobAcceleratorBlockEntity.speedFactor(level, worldPosition);
        pace = Math.min(pace + 0.8 * speed, 64.0);
        int step = (int) pace;
        if (step > 0) pace -= station.work(step) > 0 ? step : 0.0;
    }

    @Override
    public void detect() {
        if (level == null || level.isClientSide) return;
        boolean present = Chisels.anyLoaded();
        String primary = Chisels.primaryCategory();
        String machine = Chisels.MACHINE.toString();
        boolean changed = !machine.equals(machineId) || hasInventory != present
                || !primary.equals(category);
        machineId = machine;
        category = primary;
        hasInventory = present;
        if (changed) sync();
    }

    public int chiselState() {
        if (!Chisels.anyLoaded()) return STATE_NOMOD;
        if (chisel != null && chisel.busy()) return starved ? STATE_NOPOWER : STATE_WORKING;
        return STATE_IDLE;
    }

    public long made() {
        return chisel == null ? 0L : chisel.made();
    }

    public ItemStack working() {
        return chisel != null && chisel.busy() ? chisel.input() : ItemStack.EMPTY;
    }

    public ItemStack target() {
        StackKey expected = expectedOutputKey();
        return expected != null && chisel != null && chisel.busy() ? expected.stack(1) : ItemStack.EMPTY;
    }

    public ItemStack lastMade() {
        return chisel == null ? ItemStack.EMPTY : chisel.last();
    }

    public int waiting() {
        return chisel == null ? 0 : chisel.waiting();
    }

    /**
     * Ends the station job after the processor durably acknowledged its output.
     * Clearing the wanted output stops further conversions of leftover input,
     * and clearing the planned keys stops the shared auto-pull from topping the
     * input up for a job that no longer exists.
     */
    public void finishChiselJob() {
        expectedOutput = "";
        jobInputs = "";
        jobConsumed = "";
        jobFilterTicks = 0;
        releaseLock();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (chisel != null) chisel.save(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ChiselStation station = chisel();
        if (tag.contains("chisel") && station != null) station.load(tag, registries);
        pace = 0.0;
        starved = false;
        chiselMachine = null;
    }
}
