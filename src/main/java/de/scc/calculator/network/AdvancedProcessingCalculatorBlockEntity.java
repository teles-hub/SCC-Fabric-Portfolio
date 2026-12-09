package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Advanced Processing Calculator: per-side item/fluid/chemical routing plus up
 * to sixteen remote ports (the original {@code Port} model).
 *
 * <p>Ports are positions relative to the calculator with a face and a mode
 * bitmask (input, output, fuel). They give the machine access to inventories
 * that are not directly adjacent without turning them into SCC storage.</p>
 */
public class AdvancedProcessingCalculatorBlockEntity extends ProcessingCalculatorMachineBlockEntity {
    public static final int MODE_OFF = 0;
    public static final int MODE_IN = 1;
    public static final int MODE_OUT = 2;
    public static final int MODE_BOTH = 3;
    public static final int MODE_FUEL = 4;
    public static final int MODE_COUNT = 5;
    public static final int MAX_PORTS = 16;
    public static final int PORT_RANGE = 16;

    public enum PortResult { ADDED, REMOVED, INPUT, OUTPUT, FUEL, RANGE, OWN, FULL, NOACCESS }

    public record Port(BlockPos offset, Direction face, int mode) {
        public Port {
            offset = offset == null ? BlockPos.ZERO : offset.immutable();
            face = face == null ? Direction.UP : face;
            mode = mode & 7;
        }
        public boolean input() { return (mode & 1) != 0; }
        public boolean output() { return (mode & 2) != 0; }
        public boolean fuel() { return (mode & 4) != 0; }
        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("x", offset.getX());
            tag.putInt("y", offset.getY());
            tag.putInt("z", offset.getZ());
            tag.putInt("face", face.get3DDataValue());
            tag.putInt("mode", mode);
            return tag;
        }
        static Port read(CompoundTag tag) {
            return new Port(new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")),
                    Direction.from3DDataValue(tag.getInt("face")), tag.getInt("mode"));
        }
    }

    private int inputMask;
    private int outputMask;
    private int fuelMask;
    private boolean configured;
    private final ProcessingCalculatorSideModes resources = new ProcessingCalculatorSideModes();
    private final List<Port> ports = new ArrayList<>();

    public AdvancedProcessingCalculatorBlockEntity(BlockPos pos, BlockState state) {
        this(ProcessingCalculatorRegistry.ADVANCED_BE.get(), pos, state);
    }

    protected AdvancedProcessingCalculatorBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                                                       BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    private void ensureDefaults() {
        if (configured) return;
        configured = true;
        Direction machineSide = facing().getOpposite();
        inputMask = 1 << machineSide.ordinal();
        outputMask = inputMask;
    }

    public int modeOf(Direction side) {
        ensureDefaults();
        int bit = 1 << side.ordinal();
        if ((fuelMask & bit) != 0) return MODE_FUEL;
        int mode = 0;
        if ((inputMask & bit) != 0) mode |= MODE_IN;
        if ((outputMask & bit) != 0) mode |= MODE_OUT;
        return mode;
    }

    public void setMode(Direction side, int mode) {
        ensureDefaults();
        applyMode(side, mode);
        detect();
        sync();
    }

    private void applyMode(Direction side, int mode) {
        int bit = 1 << side.ordinal();
        boolean fuel = mode == MODE_FUEL;
        fuelMask = fuel ? fuelMask | bit : fuelMask & ~bit;
        inputMask = !fuel && (mode & MODE_IN) != 0 ? inputMask | bit : inputMask & ~bit;
        outputMask = !fuel && (mode & MODE_OUT) != 0 ? outputMask | bit : outputMask & ~bit;
    }

    public void cycleMode(Direction side) {
        setMode(side, (modeOf(side) + 1) % MODE_COUNT);
    }

    public void cycleAll() {
        ensureDefaults();
        for (Direction side : Direction.values()) applyMode(side, (modeOf(side) + 1) % MODE_COUNT);
        detect();
        sync();
    }

    public void setAll(boolean enabled) {
        ensureDefaults();
        inputMask = enabled ? 63 : 0;
        outputMask = enabled ? 63 : 0;
        fuelMask = 0;
        detect();
        sync();
    }

    public int resourceMode(int resource, Direction side) {
        return resources.get(resource, side);
    }

    public boolean resourceManual(int resource) {
        return resources.manual(resource);
    }

    public void cycleResource(int resource, Direction side, boolean backwards) {
        resources.cycle(resource, side, resource == ProcessingCalculatorSideModes.RESOURCE_ITEM, backwards);
        resourcesChanged();
    }

    public void cycleAllResources(int resource) {
        resources.cycleAll(resource, resource == ProcessingCalculatorSideModes.RESOURCE_ITEM);
        resourcesChanged();
    }

    public void resourcesOff(int resource) {
        resources.allOff(resource);
        resourcesChanged();
    }

    public void resourcesAuto(int resource) {
        resources.reset(resource);
        resourcesChanged();
    }

    private void resourcesChanged() {
        if (level == null || level.isClientSide) return;
        detect();
        setChanged();
        sync();
        SccNetworkCache.invalidate(level);
    }

    public List<Direction> resourceSides(int resource, boolean input) {
        List<Direction> sides = new ArrayList<>(6);
        Direction machineSide = facing().getOpposite();
        for (Direction side : Direction.values()) {
            boolean allowed = input ? resources.input(resource, side, machineSide)
                    : resources.output(resource, side, machineSide);
            if (allowed) sides.add(side);
        }
        return sides;
    }

    public List<Port> ports() {
        return Collections.unmodifiableList(ports);
    }

    public BlockPos portPos(Port port) {
        return worldPosition.offset(port.offset());
    }

    public PortResult cyclePort(BlockPos target, Direction face) {
        if (level == null || target == null || face == null) return PortResult.NOACCESS;
        if (target.equals(worldPosition)) return PortResult.OWN;
        BlockPos offset = target.subtract(worldPosition);
        for (int index = 0; index < ports.size(); index++) {
            Port port = ports.get(index);
            if (!port.offset().equals(offset) || port.face() != face) continue;
            PortResult result;
            if (port.mode() == 3) {
                ports.set(index, new Port(offset, face, 1));
                result = PortResult.INPUT;
            } else if (port.mode() == 1) {
                ports.set(index, new Port(offset, face, 2));
                result = PortResult.OUTPUT;
            } else if (port.mode() == 2) {
                ports.set(index, new Port(offset, face, 4));
                result = PortResult.FUEL;
            } else {
                ports.remove(index);
                result = PortResult.REMOVED;
            }
            portsChanged();
            return result;
        }
        if (Math.abs(offset.getX()) > PORT_RANGE || Math.abs(offset.getY()) > PORT_RANGE
                || Math.abs(offset.getZ()) > PORT_RANGE) return PortResult.RANGE;
        if (ports.size() >= MAX_PORTS) return PortResult.FULL;
        Port port = new Port(offset, face, 3);
        if (portItems(port) == null && portFluids(port) == null) return PortResult.NOACCESS;
        ports.add(port);
        portsChanged();
        return PortResult.ADDED;
    }

    public void clearPorts() {
        if (ports.isEmpty()) return;
        ports.clear();
        portsChanged();
    }

    private void portsChanged() {
        detect();
        setChanged();
        sync();
        if (level != null) SccNetworkCache.invalidate(level);
    }

    @Nullable public ProcessingCalculatorMachine portItems(Port port) {
        if (level == null) return null;
        BlockPos pos = portPos(port);
        if (!level.hasChunkAt(pos)) return null;
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, pos, port.face());
        if (storage == null && level.getBlockEntity(pos) instanceof net.minecraft.world.Container container) {
            storage = net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage.of(container, port.face());
        }
        return storage == null ? null : new ProcessingCalculatorMachine(storage);
    }

    @Nullable public Storage<FluidVariant> portFluids(Port port) {
        if (level == null) return null;
        BlockPos pos = portPos(port);
        return level.hasChunkAt(pos) ? FluidStorage.SIDED.find(level, pos, port.face()) : null;
    }

    /** Machine inventory plus every configured port, used for pulling and taking back. */
    @Override public List<ProcessingCalculatorMachine> reachableHandlers() {
        List<ProcessingCalculatorMachine> handlers = new ArrayList<>(4);
        ProcessingCalculatorMachine machine = machineHandler();
        if (machine != null) handlers.add(machine);
        if (!routingModule()) return handlers;
        for (Port port : ports) {
            ProcessingCalculatorMachine portHandler = portItems(port);
            if (portHandler != null && !handlers.contains(portHandler)) handlers.add(portHandler);
        }
        return handlers;
    }

    @Override public ItemStack takeBack(@Nullable StackKey key, int amount) {
        if (key == null || amount <= 0) return ItemStack.EMPTY;
        ItemStack result = ItemStack.EMPTY;
        int remaining = amount;
        for (ProcessingCalculatorMachine handler : reachableHandlers()) {
            ItemStack taken = handler.extractMatching(key::matches, remaining);
            if (taken.isEmpty()) continue;
            if (result.isEmpty()) result = taken;
            else result.grow(taken.getCount());
            remaining -= taken.getCount();
            if (remaining <= 0) break;
        }
        return result;
    }

    @Override protected ItemStack pushInternal(ItemStack stack, boolean simulate) {
        ItemStack remaining = super.pushInternal(stack, simulate);
        if (remaining.isEmpty() || !routingModule()) return remaining;
        for (Port port : ports) {
            if (!port.input()) continue;
            ProcessingCalculatorMachine handler = portItems(port);
            if (handler == null) continue;
            for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
                remaining = handler.insertItem(slot, remaining, simulate);
            }
            if (remaining.isEmpty()) break;
        }
        return remaining;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("inputMask", inputMask);
        tag.putInt("outputMask", outputMask);
        tag.putInt("fuelMask", fuelMask);
        tag.putBoolean("configured", configured);
        tag.put("resources", resources.save());
        ListTag list = new ListTag();
        for (Port port : ports) list.add(port.write());
        tag.put("ports", list);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inputMask = tag.getInt("inputMask");
        outputMask = tag.getInt("outputMask");
        fuelMask = tag.getInt("fuelMask");
        configured = tag.getBoolean("configured");
        resources.load(tag.getCompound("resources"));
        ports.clear();
        ListTag list = tag.getList("ports", 10);
        for (int index = 0; index < list.size() && ports.size() < MAX_PORTS; index++) {
            ports.add(Port.read(list.getCompound(index)));
        }
    }

    /** The machine position's handler on one face, matching the original side probes. */
    @Nullable public ProcessingCalculatorMachine handlerOn(Direction side) {
        if (level == null || side == null || !level.hasChunkAt(machinePos())) return null;
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, machinePos(), side);
        if (storage == null && level.getBlockEntity(machinePos()) instanceof net.minecraft.world.Container container) {
            storage = net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage.of(container, side);
        }
        return storage == null ? null : new ProcessingCalculatorMachine(storage);
    }
}
