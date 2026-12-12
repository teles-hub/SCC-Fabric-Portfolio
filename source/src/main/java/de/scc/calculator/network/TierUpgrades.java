package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.registry.SccItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Replaces a tiered block by its same-family counterpart while carrying over
 * the block state and the complete BlockEntity payload.
 *
 * <p>This is the Fabric reconstruction of the original {@code TierUpgrades}:
 * the old entity is saved first, the new block is placed, the payload is loaded
 * into the new entity and - when any saved key did not survive - the swap is
 * reverted. A swap guard lets blocks that normally drop their contents on
 * removal know that this is a controlled replacement.</p>
 */
public final class TierUpgrades {
    private static final Set<GlobalPos> SWAPPING = new HashSet<>();

    private TierUpgrades() {
    }

    /** True while {@link #swap} is replacing this exact block. */
    public static boolean swapping(Level level, BlockPos pos) {
        return level != null && pos != null
                && SWAPPING.contains(GlobalPos.of(level.dimension(), pos));
    }

    @Nullable
    public static Item stepStone(SccTier tier) {
        if (tier == null) return null;
        return switch (tier) {
            case BASIC -> SccItems.UPGRADE_BASIC_RED_DWARF.get();
            case RED_DWARF -> SccItems.UPGRADE_RED_DWARF_YELLOW_STAR.get();
            case YELLOW_STAR -> SccItems.UPGRADE_YELLOW_STAR_BLUE_GIANT.get();
            case BLUE_GIANT -> SccItems.UPGRADE_BLUE_GIANT_NEUTRON_STAR.get();
            case NEUTRON_STAR -> SccItems.UPGRADE_NEUTRON_STAR_SINGULARITY.get();
            case SINGULARITY -> null;
        };
    }

    @Nullable
    public static SccTier next(@Nullable SccTier tier) {
        if (tier == null) return null;
        SccTier[] tiers = SccTier.values();
        int index = tier.ordinal() + 1;
        return index < tiers.length ? tiers[index] : null;
    }

    /**
     * Upgrades a block hosted inside a Cable Bus part, preserving the part's
     * block state properties and BlockEntity data.
     */
    public static boolean swapPart(Level level, BlockPos pos, Direction side, Block target) {
        if (level == null || pos == null || side == null || target == null) return false;
        if (!(level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus)) return false;
        BlockState oldState = bus.partState(side);
        BlockEntity oldPart = bus.part(side);
        if (oldState == null || oldPart == null || !(target instanceof net.minecraft.world.level.block.EntityBlock entityBlock)) {
            return false;
        }
        CompoundTag saved;
        try {
            saved = oldPart.saveWithoutMetadata(level.registryAccess());
        } catch (Throwable failure) {
            SccLog.warn("upgrade", "could not save the cable-bus part at " + pos.toShortString() + ": " + failure);
            return false;
        }
        BlockState fresh = TierUpgradeItem.carryOver(oldState, target.defaultBlockState());
        BlockEntity replacement = entityBlock.newBlockEntity(pos, fresh);
        if (replacement == null || replacement.getClass() != oldPart.getClass()) return false;
        prepare(saved, target);
        try {
            replacement.loadWithComponents(saved, level.registryAccess());
        } catch (Throwable failure) {
            SccLog.warn("upgrade", "could not restore the cable-bus part at " + pos.toShortString() + ": " + failure);
            return false;
        }
        bus.removePart(side);
        if (!bus.addPart(side, fresh, replacement)) {
            // Best effort: put a freshly loaded original part back, built by the
            // original block (the target block may be a different class).
            if (oldState.getBlock() instanceof net.minecraft.world.level.block.EntityBlock oldBlock) {
                BlockEntity restored = oldBlock.newBlockEntity(pos, oldState);
                if (restored != null) {
                    try {
                        restored.loadWithComponents(oldPart.saveWithoutMetadata(level.registryAccess()), level.registryAccess());
                    } catch (Throwable ignored) {
                        // The caller reports the failed upgrade.
                    }
                    bus.addPart(side, oldState, restored);
                }
            }
            return false;
        }
        replacement.setChanged();
        return true;
    }

    public static boolean swap(Level level, BlockPos pos, Block target) {
        if (level == null || pos == null || target == null) return false;
        BlockState oldState = level.getBlockState(pos);
        BlockEntity oldEntity = level.getBlockEntity(pos);
        Class<?> oldClass = oldEntity == null ? null : oldEntity.getClass();
        CompoundTag saved = null;
        if (oldEntity != null) {
            try {
                saved = oldEntity.saveWithoutMetadata(level.registryAccess());
            } catch (Throwable failure) {
                SccLog.warn("upgrade", "contents of " + oldClass.getSimpleName() + " at "
                        + pos.toShortString() + " could not be saved: " + failure);
            }
        }

        BlockState fresh = TierUpgradeItem.carryOver(oldState, target.defaultBlockState());
        GlobalPos guard = GlobalPos.of(level.dimension(), pos.immutable());
        // The guard also covers a possible revert: the replacement entity already
        // carries the saved payload, so a second removal must not drop it again.
        boolean guarded = oldEntity != null;
        if (guarded) SWAPPING.add(guard);
        try {
            if (!level.setBlock(pos, fresh, Block.UPDATE_ALL)) return false;

            BlockEntity replacement = level.getBlockEntity(pos);
            boolean restored = false;
            if (replacement != null && saved != null && replacement.getClass() == oldClass) {
                prepare(saved, target);
                try {
                    replacement.loadWithComponents(saved, level.registryAccess());
                    replacement.setChanged();
                    restored = true;
                } catch (Throwable failure) {
                    SccLog.warn("upgrade", "contents could not be written back into "
                            + replacement.getClass().getSimpleName() + " at " + pos.toShortString() + ": " + failure);
                }
            }

            if (saved != null && !contentSurvived(saved, replacement, level)) {
                SccLog.warn("upgrade", "upgrade at " + pos.toShortString()
                        + " reverted - the contents would not have survived the swap.");
                level.setBlock(pos, oldState, Block.UPDATE_ALL);
                BlockEntity reverted = level.getBlockEntity(pos);
                if (reverted != null && reverted.getClass() == oldClass) {
                    try {
                        reverted.loadWithComponents(saved, level.registryAccess());
                        reverted.setChanged();
                    } catch (Throwable ignored) {
                        // The original payload could not be restored; the block itself is back.
                    }
                }
                return false;
            }
            if (!restored && replacement != null) replacement.setChanged();
            return true;
        } finally {
            if (guarded) SWAPPING.remove(guard);
            // The topology cache may still hold the replaced BlockEntity.
            SccNetworkCache.invalidate(level);
        }
    }

    /** Adjusts saved data that would otherwise pin the block to its old tier. */
    private static void prepare(CompoundTag saved, Block target) {
        if (saved == null) return;
        SccTier tier = SccTierFamilies.tierOf(target);
        if (tier == null) return;
        // Star Quarry derives its tier from the block unless an old saved value wins.
        if (SccTierFamilies.familyOf(target) != null
                && SccTierFamilies.familyOf(target).equals("star_quarry")) {
            saved.remove("Tier");
        }
    }

    private static boolean contentSurvived(CompoundTag saved, @Nullable BlockEntity entity, Level level) {
        if (saved == null || saved.isEmpty()) return true;
        if (entity == null) return false;
        CompoundTag current;
        try {
            current = entity.saveWithoutMetadata(level.registryAccess());
        } catch (Throwable failure) {
            return false;
        }
        for (String key : saved.getAllKeys()) {
            if (!current.contains(key)) return false;
        }
        return true;
    }
}
