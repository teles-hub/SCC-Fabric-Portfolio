package de.scc.calculator.network;

import de.scc.calculator.platform.registry.SccHolder;
import de.scc.calculator.registry.SccNetworkBlocks;
import de.scc.calculator.registry.SccStorageBlocks;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Maps every tiered SCC block in the Fabric port to a family id and a tier.
 *
 * <p>The original {@code SccRegistry.sameFamily/sharedTierOf} covered the whole
 * NeoForge block catalogue. The port has fewer families, so this class is the
 * single place that knows which blocks actually share a progression. A family
 * id is stable across tiers; upgrading replaces a block with the same family at
 * the next tier.</p>
 */
public final class SccTierFamilies {
    private static final String STORAGE = "storage:";
    private static final String PROCESSING = "processing:";

    private SccTierFamilies() {
    }

    @Nullable
    public static String familyOf(@Nullable Block block) {
        if (block == null) return null;
        if (block instanceof SccStorageBlock storage) return STORAGE + storage.kind().name();
        String processing = processingFamilyOf(block);
        if (processing != null) return PROCESSING + processing;
        if (indexOf(SccNetworkBlocks.crafterBlocks(), block) >= 0) return "calculation_crafter";
        if (indexOf(SccNetworkBlocks.quarryBlocks(), block) >= 0) return "star_quarry";
        if (indexOf(SccNetworkBlocks.distributorBlocks(), block) >= 0) return "stellar_distributor";
        return null;
    }

    @Nullable
    public static SccTier tierOf(@Nullable Block block) {
        if (block == null) return null;
        if (block instanceof SccStorageBlock storage) {
            StorageTier tier = storage.tier();
            return tier == null ? null : tier.tier();
        }
        if (processingFamilyOf(block) != null) return ProcessingCalculatorRegistry.tierOf(block);
        int crafter = indexOf(SccNetworkBlocks.crafterBlocks(), block);
        if (crafter >= 0) return SccTier.values()[crafter];
        int quarry = indexOf(SccNetworkBlocks.quarryBlocks(), block);
        if (quarry >= 0) return SccTier.values()[quarry];
        int distributor = indexOf(SccNetworkBlocks.distributorBlocks(), block);
        if (distributor >= 0) return SccTier.values()[distributor];
        return null;
    }

    @Nullable
    public static Block blockOf(@Nullable String family, @Nullable SccTier tier) {
        if (family == null || tier == null) return null;
        if (family.startsWith(STORAGE)) {
            SccStorageBlock.Kind kind = storageKind(family.substring(STORAGE.length()));
            SccHolder<? extends FabricSccStorageBlock> holder =
                    SccStorageBlocks.get(kind, StorageTier.matching(tier));
            return holder == null || !holder.isBound() ? null : holder.get();
        }
        if (family.startsWith(PROCESSING)) {
            var map = processingMap(family.substring(PROCESSING.length()));
            SccHolder<? extends Block> holder = map == null ? null : map.get(tier);
            return holder == null || !holder.isBound() ? null : holder.get();
        }
        if (family.equals("calculation_crafter")) {
            var blocks = SccNetworkBlocks.crafterBlocks();
            return tier.ordinal() < blocks.size() ? blocks.get(tier.ordinal()).get() : null;
        }
        if (family.equals("star_quarry")) {
            var blocks = SccNetworkBlocks.quarryBlocks();
            return tier.ordinal() < blocks.size() ? blocks.get(tier.ordinal()).get() : null;
        }
        if (family.equals("stellar_distributor")) {
            var blocks = SccNetworkBlocks.distributorBlocks();
            return tier.ordinal() < blocks.size() ? blocks.get(tier.ordinal()).get() : null;
        }
        return null;
    }

    @Nullable
    public static Block sameFamily(@Nullable Block block, @Nullable SccTier tier) {
        return blockOf(familyOf(block), tier);
    }

    @Nullable
    public static SccStorageBlock.Kind storageKind(String name) {
        for (SccStorageBlock.Kind kind : SccStorageBlock.Kind.values()) {
            if (kind.name().equals(name)) return kind;
        }
        return null;
    }

    @Nullable
    private static String processingFamilyOf(Block block) {
        for (String family : processingFamilies()) {
            var map = processingMap(family);
            if (map != null && indexOf(map.values(), block) >= 0) return family;
        }
        return null;
    }

    private static final String[] PROCESSING_FAMILIES = {
            "processing", "advanced", "custom", "transfer",
            "wall_processing", "wall_advanced", "wall_custom", "wall_transfer"
    };

    private static String[] processingFamilies() {
        return PROCESSING_FAMILIES;
    }

    @Nullable
    private static java.util.EnumMap<SccTier, ? extends SccHolder<? extends Block>> processingMap(String family) {
        return switch (family) {
            case "processing" -> ProcessingCalculatorRegistry.PROCESSING;
            case "advanced" -> ProcessingCalculatorRegistry.ADVANCED;
            case "custom" -> ProcessingCalculatorRegistry.CUSTOM;
            case "transfer" -> ProcessingCalculatorRegistry.TRANSFER;
            case "wall_processing" -> ProcessingCalculatorRegistry.WALL_PROCESSING;
            case "wall_advanced" -> ProcessingCalculatorRegistry.WALL_ADVANCED;
            case "wall_custom" -> ProcessingCalculatorRegistry.WALL_CUSTOM;
            case "wall_transfer" -> ProcessingCalculatorRegistry.WALL_TRANSFER;
            default -> null;
        };
    }

    private static int indexOf(java.util.List<? extends SccHolder<? extends Block>> holders, Block block) {
        for (int index = 0; index < holders.size(); index++) {
            SccHolder<? extends Block> holder = holders.get(index);
            if (holder != null && holder.isBound() && holder.get() == block) return index;
        }
        return -1;
    }

    private static int indexOf(java.util.Collection<? extends SccHolder<? extends Block>> holders, Block block) {
        int index = 0;
        for (SccHolder<? extends Block> holder : holders) {
            if (holder != null && holder.isBound() && holder.get() == block) return index;
            index++;
        }
        return -1;
    }
}
