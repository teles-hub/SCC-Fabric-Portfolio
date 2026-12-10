package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;


/** Server-authoritative inventory and control menu for the Star Quarry. */
public final class StarQuarryMenu extends AbstractContainerMenu {
    public static final int ACTION_RUN = 0;
    public static final int ACTION_RESTART = 1;
    public static final int ACTION_SCAN = 3;
    public static final int ACTION_REFILL = 4;
    public static final int ACTION_REPLACE_FLUIDS = 5;
    public static final int ACTION_FIELD = 100;
    public static final int ACTION_SET = 1_000_000;
    public static final int SET_OFFSET = 5_000;
    public static final int[] STEPS = {-1, 1, -16, 16, -64, 64, -256, 256};

    private static final java.util.List<String> STATUS_CODES = java.util.List.of(
            "idle", "starting", "mining", "survey_applied", "paused_after_load", "paused_on_shutdown",
            "waiting_for_chunk", "no_energy_network", "no_energy", "protected", "engine_not_bound",
            "providers_unavailable", "estimate", "orbital", "area_complete", "filling", "error");

    // Vanilla data slots only carry 16 reliable bits each, so MenuData splits
    // the int/long counters of the screen across consecutive slots.
    private static final int DATA_ENERGY = 0;     // 2 slots (int)
    private static final int DATA_LAST_COST = 2;  // 2 slots (int)
    private static final int DATA_FILLED = 4;     // 4 slots (long)
    private static final int DATA_VOIDED = 8;     // 4 slots (long)
    private static final int DATA_COUNT = 12;

    private final BlockPos pos;
    private final StarQuarryBlockEntity quarry;
    private final DataSlot runningSlot = DataSlot.standalone();
    private final DataSlot statusSlot = DataSlot.standalone();
    private final DataSlot estimateSlot = DataSlot.standalone();
    private final DataSlot minedSlot = DataSlot.standalone();
    private final DataSlot orbitalSlot = DataSlot.standalone();
    private final DataSlot orbitalKindsSlot = DataSlot.standalone();
    private final DataSlot[] fieldSlots = new DataSlot[6];
    private final SccHostedNetworkPart.MenuData data;

    public StarQuarryMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.QUARRY.get(), containerId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        this.quarry = level.getBlockEntity(pos) instanceof StarQuarryBlockEntity value ? value : null;
        Container machine = quarry == null ? new SimpleContainer(16) : new QuarryContainer(quarry);

        addDataSlot(runningSlot);
        addDataSlot(statusSlot);
        addDataSlot(estimateSlot);
        addDataSlot(minedSlot);
        addDataSlot(orbitalSlot);
        addDataSlot(orbitalKindsSlot);
        for (int i = 0; i < fieldSlots.length; i++) {
            fieldSlots[i] = DataSlot.standalone();
            addDataSlot(fieldSlots[i]);
        }
        data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);

        for (int i = 0; i < 6; i++) {
            final int slotIndex = i;
            addSlot(new Slot(machine, i, 8 + i * 18, 94) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return slotIndex < unlockedCards() && stack.getItem() instanceof QuarryCardItem;
                }
                @Override public int getMaxStackSize() { return 1; }
            });
        }
        for (int i = 0; i < 9; i++) {
            addSlot(new Slot(machine, 6 + i, 124 + i * 18, 94) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 65 + column * 18, 198 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 65 + column * 18, 256));
        }
        addSlot(new Slot(machine, 15, 27, 248) {
            @Override public boolean mayPlace(ItemStack stack) { return stack.getItem() instanceof QuarrySurveyItem; }
            @Override public int getMaxStackSize() { return 1; }
        });
    }

    public BlockPos pos() { return pos; }
    public StarQuarryBlockEntity quarry() { return quarry; }

    /**
     * The client BlockEntity does not receive server NBT updates, so the screen must
     * read these vanilla data slots instead of the raw persisted fields.
     */
    public String status() {
        int index = statusSlot.get();
        if (index >= 0 && index < STATUS_CODES.size()) {
            String code = STATUS_CODES.get(index);
            return code.equals("estimate") ? "estimate_" + estimateSlot.get() : code;
        }
        return quarry == null ? "unknown" : quarry.status();
    }

    public boolean running() { return runningSlot.get() != 0; }
    public long mined() { return minedSlot.get() & 0xFFFFFFFFL; }
    public boolean orbital() { return orbitalSlot.get() != 0; }
    public int orbitalKinds() { return Math.max(0, orbitalKindsSlot.get()); }
    /** Energy held by the quarry, in FE. */
    public int energy() { return data.joined(DATA_ENERGY); }
    /** FE drawn for the last mined block; 0 before the first block. */
    public int lastCost() { return data.joined(DATA_LAST_COST); }
    /** The quarry's fill counter (placements and gathered drops share it). */
    public long filled() { return data.wideValue(DATA_FILLED); }
    /** Blocks voided by the quarry. */
    public long voided() { return data.wideValue(DATA_VOIDED); }

    /** Block-derived so the screen knows the orbital period before the BE NBT reaches the client. */
    public SccTier tier() { return quarry == null ? SccTier.BASIC : quarry.tierFromBlock(); }

    public int field(int index) {
        return index >= 0 && index < fieldSlots.length ? fieldSlots[index].get() : 0;
    }

    @Override
    public void broadcastChanges() {
        if (quarry != null && quarry.getLevel() != null && !quarry.getLevel().isClientSide) {
            runningSlot.set(quarry.running() ? 1 : 0);
            String raw = quarry.status() == null ? "unknown" : quarry.status();
            int index = raw.startsWith("estimate_") ? STATUS_CODES.indexOf("estimate") : STATUS_CODES.indexOf(raw);
            if (index < 0) index = STATUS_CODES.indexOf(raw.replaceAll("[0-9].*$", ""));
            statusSlot.set(index);
            if (raw.startsWith("estimate_")) {
                try { estimateSlot.set(Integer.parseInt(raw.substring("estimate_".length()))); }
                catch (NumberFormatException ignored) { estimateSlot.set(0); }
            }
            minedSlot.set((int) Math.min(Integer.MAX_VALUE, Math.max(0L, quarry.mined())));
            orbitalSlot.set(quarry.orbital() ? 1 : 0);
            orbitalKindsSlot.set(quarry.orbitalKinds());
            for (int i = 0; i < fieldSlots.length; i++) fieldSlots[i].set(quarry.field(i));
            data.split(DATA_ENERGY, quarry.energy());
            data.split(DATA_LAST_COST, quarry.lastCost());
            data.wide(DATA_FILLED, quarry.filled());
            data.wide(DATA_VOIDED, quarry.voided());
        }
        super.broadcastChanges();
    }

    public int unlockedCards() {
        return quarry == null ? 1 : quarry.unlockedCards();
    }

    public static int setButton(int field, int value) {
        return ACTION_SET + field * 10_000 + Math.max(-SET_OFFSET, Math.min(SET_OFFSET - 1, value)) + SET_OFFSET;
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (player.level().isClientSide || quarry == null || !quarry.mayEdit(player)
                || player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 64.0) return false;
        if (buttonId == ACTION_RUN) {
            if (!QuarryExecutionAccess.available()) {
                quarry.setStatus("engine_not_bound");
                return true;
            }
            if (!QuarryPowerAccess.available() || !QuarryProtection.hasProviders()) {
                quarry.setStatus("providers_unavailable");
                return true;
            }
            // After a finished area the run button would otherwise re-pause on
            // the same cursor; start the traversal again instead.
            if (!quarry.running() && !quarry.orbital() && quarry.cursor() >= quarry.estimate()
                    && quarry.holes().isEmpty()) {
                quarry.restart();
            }
            quarry.toggleRunning();
            return true;
        }
        if (buttonId == ACTION_RESTART) { quarry.restart(); return true; }
        if (buttonId == ACTION_REFILL) { quarry.toggleRefill(); return true; }
        if (buttonId == ACTION_REPLACE_FLUIDS) { quarry.toggleReplaceFluids(); return true; }
        if (buttonId == ACTION_SCAN) {
            quarry.setStatus("estimate_" + quarry.estimate());
            return true;
        }
        if (buttonId >= ACTION_SET && buttonId < ACTION_SET + 60_000) {
            int packed = buttonId - ACTION_SET;
            quarry.setField(packed / 10_000, packed % 10_000 - SET_OFFSET);
            return true;
        }
        int adjust = buttonId - ACTION_FIELD;
        if (adjust >= 0 && adjust < 48) {
            quarry.adjust(adjust / 8, STEPS[adjust % 8]);
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        if (slotIndex < 0 || slotIndex >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(slotIndex);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack source = slot.getItem();
        ItemStack original = source.copy();
        if (slotIndex >= 15 && slotIndex < 51) {
            if (source.getItem() instanceof QuarrySurveyItem) {
                if (slots.get(51).hasItem() || !moveItemStackTo(source, 51, 52, false)) return ItemStack.EMPTY;
            } else if (source.getItem() instanceof QuarryCardItem) {
                boolean moved = false;
                for (int i = 0; i < unlockedCards() && !moved; i++) {
                    if (!slots.get(i).hasItem()) moved = moveItemStackTo(source, i, i + 1, false);
                }
                if (!moved) return ItemStack.EMPTY;
            } else {
                return ItemStack.EMPTY;
            }
        } else if (slotIndex == 51) {
            if (!moveItemStackTo(source, 15, 51, true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(source, 15, 51, true)) {
            return ItemStack.EMPTY;
        }
        if (source.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return quarry != null && quarry.mayEdit(player)
                && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64.0;
    }

    private static final class QuarryContainer implements Container {
        private final StarQuarryBlockEntity quarry;
        private QuarryContainer(StarQuarryBlockEntity quarry) { this.quarry = quarry; }
        private SccItemStackHandler handler(int slot) {
            if (slot < 6) return quarry.cards();
            if (slot < 15) return quarry.buffer();
            return quarry.survey();
        }
        private int local(int slot) { return slot < 6 ? slot : slot < 15 ? slot - 6 : 0; }
        @Override public int getContainerSize() { return 16; }
        @Override public boolean isEmpty() {
            for (int i = 0; i < 16; i++) if (!getItem(i).isEmpty()) return false;
            return true;
        }
        @Override public ItemStack getItem(int slot) { return handler(slot).getStackInSlot(local(slot)); }
        @Override public ItemStack removeItem(int slot, int amount) { return handler(slot).extractItem(local(slot), amount, false); }
        @Override public ItemStack removeItemNoUpdate(int slot) { return removeItem(slot, getItem(slot).getCount()); }
        @Override public void setItem(int slot, ItemStack stack) { handler(slot).setStackInSlot(local(slot), stack); }
        @Override public void setChanged() { quarry.setChanged(); }
        @Override public boolean stillValid(Player player) { return quarry.mayEdit(player); }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) {
            return (slot < 6 && stack.getItem() instanceof QuarryCardItem)
                    || (slot == 15 && stack.getItem() instanceof QuarrySurveyItem);
        }
        @Override public int getMaxStackSize() { return 64; }
        @Override public void clearContent() {
            for (int i = 0; i < 16; i++) setItem(i, ItemStack.EMPTY);
        }
    }
}
