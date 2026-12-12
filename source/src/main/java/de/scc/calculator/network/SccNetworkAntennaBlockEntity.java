package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Network antenna endpoint. It reuses the existing network terminal storage/job
 * state while keeping the original antenna range-upgrade contract.
 *
 * <p>Optional AE2 integration from the original mod is intentionally not loaded
 * here; it requires a separately verified Fabric-compatible adapter.</p>
 */
public final class SccNetworkAntennaBlockEntity extends SccTerminalBlockEntity
        implements ModuleSlots.Host {
    public static final int BASE_RANGE = 32;
    public static final int RANGE_PER_UPGRADE = 32;
    public static final int MAX_RANGE_UPGRADES = 8;
    /** Upgrade slots shown by the antenna screen: range, infinite range, dimensional. */
    public static final int UPGRADE_SLOTS = 3;
    public static final int UPGRADE_RANGE = 0;
    public static final int UPGRADE_INFINITE = 1;
    public static final int UPGRADE_DIMENSIONAL = 2;

    private int rangeUpgrades;
    private boolean dimensional;
    private boolean infinite;
    private UUID placedBy;

    public SccNetworkAntennaBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_NETWORK_ANTENNA.get(), pos, state);
    }

    public void setPlacedBy(UUID owner) {
        if (java.util.Objects.equals(placedBy, owner)) return;
        placedBy = owner;
        sync();
    }

    public UUID placedBy() { return placedBy; }
    public int rangeUpgrades() { return rangeUpgrades; }
    public boolean dimensional() { return dimensional; }
    public boolean infinite() { return infinite; }
    public int range() { return BASE_RANGE + rangeUpgrades * RANGE_PER_UPGRADE; }

    public boolean reaches(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                           net.minecraft.core.BlockPos target) {
        if (level == null || dimension == null || target == null) return false;
        if (dimensional) return true;
        if (!level.dimension().equals(dimension)) return false;
        return infinite || worldPosition.distSqr(target) <= (double) range() * range();
    }

    public boolean addRangeUpgrade() {
        if (rangeUpgrades >= MAX_RANGE_UPGRADES) return false;
        rangeUpgrades++;
        upgradesChanged();
        return true;
    }

    public boolean addInfiniteUpgrade() {
        if (infinite) return false;
        infinite = true;
        upgradesChanged();
        return true;
    }

    public boolean addDimensionalUpgrade() {
        if (dimensional) return false;
        dimensional = true;
        upgradesChanged();
        return true;
    }

    public int takeRangeUpgrades() {
        int result = rangeUpgrades;
        if (result != 0) { rangeUpgrades = 0; upgradesChanged(); }
        return result;
    }

    public boolean takeInfiniteUpgrade() {
        if (!infinite) return false;
        infinite = false;
        upgradesChanged();
        return true;
    }

    public boolean takeDimensionalUpgrade() {
        if (!dimensional) return false;
        dimensional = false;
        upgradesChanged();
        return true;
    }

    public void refresh() {
        if (level != null) SccNetworkCache.invalidate(level);
    }

    /** How many upgrades of a slot are installed (range can hold several, the others one). */
    public int upgradeCount(int slot) {
        return switch (slot) {
            case UPGRADE_RANGE -> rangeUpgrades;
            case UPGRADE_INFINITE -> infinite ? 1 : 0;
            case UPGRADE_DIMENSIONAL -> dimensional ? 1 : 0;
            default -> 0;
        };
    }

    /** How many more upgrades of a slot fit. */
    public int upgradeRoom(int slot) {
        return switch (slot) {
            case UPGRADE_RANGE -> Math.max(0, MAX_RANGE_UPGRADES - rangeUpgrades);
            case UPGRADE_INFINITE -> infinite ? 0 : 1;
            case UPGRADE_DIMENSIONAL -> dimensional ? 0 : 1;
            default -> 0;
        };
    }

    /** Installs exactly one upgrade of a slot; false when it is already full. */
    public boolean insertUpgrade(int slot) {
        return switch (slot) {
            case UPGRADE_RANGE -> addRangeUpgrade();
            case UPGRADE_INFINITE -> addInfiniteUpgrade();
            case UPGRADE_DIMENSIONAL -> addDimensionalUpgrade();
            default -> false;
        };
    }

    /** Removes exactly one upgrade of a slot; false when it is empty. */
    public boolean extractUpgrade(int slot) {
        if (slot == UPGRADE_RANGE) {
            if (rangeUpgrades <= 0) return false;
            rangeUpgrades--;
            upgradesChanged();
            return true;
        }
        return slot == UPGRADE_INFINITE ? takeInfiniteUpgrade()
                : slot == UPGRADE_DIMENSIONAL && takeDimensionalUpgrade();
    }

    // ---- ModuleSlots.Host: the three reach upgrades are virtual slots ----

    @Override public @Nullable SccNetworkView network() {
        return level == null ? null : SccNetworkCache.view(level, worldPosition);
    }

    @Override public List<Item> moduleCandidates(int slot) {
        Item item = SccRangeUpgradeItem.itemFor(slot);
        return item == null ? List.of() : List.of(item);
    }

    @Override public boolean moduleEmpty(int slot) {
        return upgradeRoom(slot) > 0;
    }

    @Override public boolean moduleInsert(int slot, ItemStack stack, boolean simulate) {
        Item expected = SccRangeUpgradeItem.itemFor(slot);
        if (expected == null || stack == null || !stack.is(expected) || upgradeRoom(slot) <= 0) return false;
        return simulate || insertUpgrade(slot);
    }

    @Override public int moduleRoom(int slot, Item item) {
        Item expected = SccRangeUpgradeItem.itemFor(slot);
        return expected != null && expected == item ? upgradeRoom(slot) : 0;
    }

    @Override public ItemStack moduleRemove(int slot) {
        Item item = SccRangeUpgradeItem.itemFor(slot);
        if (item == null || !extractUpgrade(slot)) return ItemStack.EMPTY;
        return new ItemStack(item);
    }

    @Override public ItemStack moduleCopy(int slot) {
        Item item = SccRangeUpgradeItem.itemFor(slot);
        return item == null || upgradeCount(slot) <= 0 ? ItemStack.EMPTY : new ItemStack(item, upgradeCount(slot));
    }

    private void upgradesChanged() {
        // The antenna screen reads the client BlockEntity, so an upgrade must
        // be pushed through the normal block-entity update packet as well as
        // invalidating the server topology cache.
        sync();
        if (level != null) SccNetworkCache.invalidate(level);
    }

    /**
     * The antenna screen renders its range from the client BlockEntity, so the
     * upgrade counters must travel in the normal block-entity update packet.
     * Without this override the server accepted upgrades but every client kept
     * showing the base range.
     */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("range", rangeUpgrades);
        tag.putBoolean("dimensional", dimensional);
        tag.putBoolean("infinite", infinite);
        if (placedBy != null) tag.putUUID("placedBy", placedBy);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        rangeUpgrades = Math.max(0, Math.min(MAX_RANGE_UPGRADES, tag.getInt("range")));
        dimensional = tag.getBoolean("dimensional");
        infinite = tag.getBoolean("infinite");
        placedBy = tag.hasUUID("placedBy") ? tag.getUUID("placedBy") : null;
    }
}
