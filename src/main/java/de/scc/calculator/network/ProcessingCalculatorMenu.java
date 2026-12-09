package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Server-authoritative configuration menu for the Processing Calculator
 * family.
 *
 * <p>Every edit is an integer menu button validated on the server, matching
 * the original {@code ProcessorConfigMenu}. Screen values that the client block
 * entity may not have received yet travel through vanilla data slots.</p>
 */
public final class ProcessingCalculatorMenu extends AbstractContainerMenu implements ModuleSlots.Menu {
    public static final int INV_Y = 140;
    public static final int ACTION_LOCK = 1;
    public static final int ACTION_AUTOPULL = 2;
    public static final int ACTION_AUTODRAIN = 3;
    public static final int ACTION_PRIORITY_DOWN = 4;
    public static final int ACTION_PRIORITY_UP = 5;
    public static final int ACTION_BATCH = 6;
    public static final int ACTION_DETECT = 7;
    public static final int ACTION_MODULE_BASE = 100;
    public static final int ACTION_CLEAR_PORTS = 110;
    public static final int ACTION_SIDE_BASE = 200;
    public static final int ACTION_RES_BASE = 300;
    public static final int ACTION_RES_ALL = 400;
    public static final int ACTION_RES_OFF = 410;
    public static final int ACTION_RES_AUTO = 420;

    public static final int DATA_TIER = 0;
    public static final int DATA_MACHINE = 1;
    public static final int DATA_INVENTORY = 2;
    public static final int DATA_MODULES = 3;
    public static final int DATA_PENDING = 4;
    public static final int DATA_LOCK = 5;
    public static final int DATA_AWAITING = 6;
    public static final int DATA_AWAIT_TICKS = 7;
    public static final int DATA_EXPECTED = 8;
    public static final int DATA_GOT = 9;
    public static final int DATA_PROGRESS = 10;
    public static final int DATA_PRIORITY = 11;
    public static final int DATA_BATCH = 12;
    public static final int DATA_FILTER_TICKS = 13;
    public static final int DATA_ENERGY = 14;
    public static final int DATA_CAPACITY = 15;
    public static final int DATA_REDSTONE = 16;
    public static final int DATA_ADVANCED = 17;
    public static final int DATA_MACHINE_BLOCK = 18;
    public static final int DATA_SIDE_MODE = 20;
    public static final int DATA_RESOURCE_MANUAL = 26;
    public static final int DATA_PRESENT = 27;
    public static final int DATA_COUNT = 28;

    private final BlockPos pos;
    private final Player player;
    private final DataSlot[] data = new DataSlot[DATA_COUNT];

    public ProcessingCalculatorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(ProcessingCalculatorRegistry.PROCESSING_MENU.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, INV_Y + 58));
        }
        for (int index = 0; index < DATA_COUNT; index++) {
            data[index] = DataSlot.standalone();
            addDataSlot(data[index]);
        }
    }

    public BlockPos pos() { return pos; }

    @Override public BlockPos moduleHostPos() { return pos; }

    /** Virtual module indices are {@code -1 - module}, matching the antenna menu. */
    @Override public int moduleSlotOf(int index) {
        return index < 0 && index >= -ProcessorModules.BITS.length ? -1 - index : -1;
    }

    @Override public Class<?> moduleHostType() {
        return ProcessingCalculatorBlockEntity.class;
    }

    public ProcessingCalculatorBlockEntity calculator() {
        if (player == null || player.level() == null) return null;
        return ProcessingCalculatorBlockEntity.findAt(player.level(), pos);
    }

    public int data(int index) {
        return index >= 0 && index < DATA_COUNT ? data[index].get() : 0;
    }

    public SccTier tier() {
        SccTier[] tiers = SccTier.values();
        int ordinal = data(DATA_TIER);
        return ordinal >= 0 && ordinal < tiers.length ? tiers[ordinal] : SccTier.BASIC;
    }

    public boolean hasMachine() { return data(DATA_MACHINE) != 0; }
    public boolean hasInventory() { return data(DATA_INVENTORY) != 0; }
    public int modules() { return data(DATA_MODULES); }
    public int pendingModules() { return data(DATA_PENDING); }
    public int lockOrdinal() { return data(DATA_LOCK); }
    public boolean awaiting() { return data(DATA_AWAITING) != 0; }
    public int awaitTicks() { return data(DATA_AWAIT_TICKS); }
    public long expectedUnits() { return Math.max(0, data(DATA_EXPECTED)); }
    public long gotUnits() { return Math.max(0, data(DATA_GOT)); }
    public int progress() { return data(DATA_PROGRESS); }
    public int priority() { return data(DATA_PRIORITY) - ProcessingCalculatorBlockEntity.PRIORITY_MAX; }
    public int batch() { return data(DATA_BATCH); }
    public int filterTicks() { return data(DATA_FILTER_TICKS); }
    public long energy() { return Math.max(0, data(DATA_ENERGY)); }
    public long capacity() { return Math.max(0, data(DATA_CAPACITY)); }
    public int redstone() { return data(DATA_REDSTONE); }

    public boolean present() { return data(DATA_PRESENT) != 0; }

    public boolean advanced() {
        return data(DATA_ADVANCED) != 0;
    }

    /** Machine block id, rebuilt from the registry id published by the server. */
    public String machineId() {
        int id = joined(DATA_MACHINE_BLOCK) - 1;
        net.minecraft.world.level.block.Block block = id < 0
                ? null : net.minecraft.core.registries.BuiltInRegistries.BLOCK.byId(id);
        return block == null ? ""
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    public int sideMode(int side) {
        return side >= 0 && side < 6 ? data(DATA_SIDE_MODE + side) : 0;
    }

    public boolean resourceManual(int resource) {
        return (data(DATA_RESOURCE_MANUAL) & (1 << resource)) != 0;
    }

    private int joined(int index) {
        return (data(index + 1) << 16) | (data(index) & 0xFFFF);
    }

    private void split(int index, int value) {
        data[index].set(value & 0xFFFF);
        data[index + 1].set((value >>> 16) & 0xFFFF);
    }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) {
            ProcessingCalculatorBlockEntity calculator = calculator();
            data[DATA_PRESENT].set(calculator == null ? 0 : 1);
            if (calculator != null) publishData(calculator);
        }
        super.broadcastChanges();
    }

    private void publishData(ProcessingCalculatorBlockEntity calculator) {
        data[DATA_TIER].set(calculator.tierFromBlock().ordinal());
        data[DATA_MACHINE].set(calculator.hasMachine() ? 1 : 0);
        data[DATA_INVENTORY].set(calculator.hasInventory() ? 1 : 0);
        data[DATA_MODULES].set(calculator.modules());
        data[DATA_PENDING].set(calculator.pendingModules());
        data[DATA_LOCK].set(calculator.lockMode().ordinal());
        data[DATA_AWAITING].set(calculator.awaitingResult ? 1 : 0);
        data[DATA_AWAIT_TICKS].set(calculator.awaitTicks);
        data[DATA_EXPECTED].set((int) Math.min(Integer.MAX_VALUE, calculator.expectedUnits()));
        data[DATA_GOT].set((int) Math.min(Integer.MAX_VALUE, calculator.gotUnits()));
        data[DATA_PROGRESS].set(calculator.progressPercent());
        data[DATA_PRIORITY].set(calculator.priority() + ProcessingCalculatorBlockEntity.PRIORITY_MAX);
        data[DATA_BATCH].set(calculator.batchMultiplier());
        data[DATA_FILTER_TICKS].set(calculator.jobFilterTicks);
        data[DATA_ENERGY].set((int) Math.min(Integer.MAX_VALUE, energyOf(calculator)));
        data[DATA_CAPACITY].set((int) Math.min(Integer.MAX_VALUE, capacityOf(calculator)));
        data[DATA_REDSTONE].set(calculator.redstonePower());
        data[DATA_ADVANCED].set(calculator instanceof AdvancedProcessingCalculatorBlockEntity ? 1 : 0);
        int machineBlock = 0;
        if (calculator.hasMachine()) {
            net.minecraft.resources.ResourceLocation machineKey =
                    net.minecraft.resources.ResourceLocation.tryParse(calculator.machineId());
            net.minecraft.world.level.block.Block machine = machineKey == null ? null
                    : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(machineKey);
            if (machine != null) {
                machineBlock = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getId(machine) + 1;
            }
        }
        split(DATA_MACHINE_BLOCK, machineBlock);
        if (calculator instanceof AdvancedProcessingCalculatorBlockEntity advanced) {
            for (int side = 0; side < 6; side++) {
                data[DATA_SIDE_MODE + side].set(advanced.modeOf(net.minecraft.core.Direction.values()[side]));
            }
            int manual = 0;
            for (int resource = 1; resource <= 3; resource++) {
                if (advanced.resourceManual(resource)) manual |= 1 << resource;
            }
            data[DATA_RESOURCE_MANUAL].set(manual);
        } else {
            for (int side = 0; side < 6; side++) data[DATA_SIDE_MODE + side].set(0);
            data[DATA_RESOURCE_MANUAL].set(0);
        }
    }

    private static long energyOf(ProcessingCalculatorBlockEntity calculator) {
        return calculator instanceof ProcessingCalculatorMachineBlockEntity machine ? machine.storedEnergy() : 0L;
    }

    private static long capacityOf(ProcessingCalculatorBlockEntity calculator) {
        return calculator instanceof ProcessingCalculatorMachineBlockEntity machine ? machine.energyCapacity() : 0L;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        ProcessingCalculatorBlockEntity calculator = calculator();
        if (calculator == null || !stillValid(player)) return false;
        if (id == ACTION_LOCK) { calculator.cycleLockMode(); return true; }
        if (id == ACTION_AUTOPULL) { calculator.setAutoPull(!calculator.autoPull()); return true; }
        if (id == ACTION_AUTODRAIN) { calculator.setAutoDrain(!calculator.autoDrain()); return true; }
        if (id == ACTION_PRIORITY_DOWN) { calculator.setPriority(calculator.priority() - 1); return true; }
        if (id == ACTION_PRIORITY_UP) { calculator.setPriority(calculator.priority() + 1); return true; }
        if (id == ACTION_BATCH) {
            calculator.setBatchMultiplier(ProcessingCalculatorBlockEntity.nextMultiplier(calculator.batchMultiplier()));
            return true;
        }
        if (id == ACTION_DETECT && calculator instanceof ProcessingCalculatorMachineBlockEntity machine) {
            machine.detect();
            return true;
        }
        if (id >= ACTION_MODULE_BASE && id < ACTION_MODULE_BASE + 3) {
            // Compatibility path for screens that still send the old button id:
            // install the slot's real item through ModuleSlots, or remove it.
            if (!(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) return false;
            int index = -1 - (id - ACTION_MODULE_BASE);
            var keys = ModuleSlots.candidateKeys(player.level(), this, index);
            if (keys.isEmpty()) {
                ModuleSlots.click(serverPlayer, containerId, index, "", ModuleSlots.CLICK_REMOVE, 1);
            } else {
                ModuleSlots.click(serverPlayer, containerId, index, keys.get(0).encode(), ModuleSlots.CLICK, 1);
            }
            return true;
        }
        if (calculator instanceof AdvancedProcessingCalculatorBlockEntity advanced) {
            if (id == ACTION_CLEAR_PORTS) { advanced.clearPorts(); return true; }
            if (id >= ACTION_SIDE_BASE && id < ACTION_SIDE_BASE + 6) {
                advanced.cycleMode(net.minecraft.core.Direction.values()[id - ACTION_SIDE_BASE]);
                return true;
            }
            if (id >= ACTION_RES_BASE && id < ACTION_RES_BASE + 18) {
                int packed = id - ACTION_RES_BASE;
                advanced.cycleResource(packed / 6 + 1, net.minecraft.core.Direction.values()[packed % 6], false);
                return true;
            }
            if (id >= ACTION_RES_ALL && id < ACTION_RES_ALL + 3) {
                advanced.cycleAllResources(id - ACTION_RES_ALL + 1);
                return true;
            }
            if (id >= ACTION_RES_OFF && id < ACTION_RES_OFF + 3) {
                advanced.resourcesOff(id - ACTION_RES_OFF + 1);
                return true;
            }
            if (id >= ACTION_RES_AUTO && id < ACTION_RES_AUTO + 3) {
                advanced.resourcesAuto(id - ACTION_RES_AUTO + 1);
                return true;
            }
        }
        return false;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        ItemStack moving = source.getItem();
        if (index < 27) {
            if (!moveItemStackTo(moving, 27, 36, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(moving, 0, 27, false)) {
            return ItemStack.EMPTY;
        }
        if (moving.isEmpty()) source.set(ItemStack.EMPTY);
        else source.setChanged();
        return original;
    }

    @Override public boolean stillValid(Player player) {
        return calculator() != null && player.blockPosition().distSqr(pos) <= 64.0D;
    }
}
