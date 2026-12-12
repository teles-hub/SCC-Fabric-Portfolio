package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Fabric port of SCC 1.7.1 {@code LegacyCalculators}: migrates the pre-1.4
 * Advanced and Custom Processing Calculators to the unified Processing
 * Calculator plus its modules.
 *
 * <p>The original {@code SccRegistry} tier catalogue is
 * {@link ProcessingCalculatorRegistry} here and {@code NetworkView} is
 * {@link SccNetworkView}. Converted blocks are counted by
 * {@link LegacyNotice}; the original {@code CableBusBlock.setQuietly}
 * maps to a plain {@link Level#setBlock} because the Fabric bus has no moving
 * flag.</p>
 */
public final class LegacyCalculators {
    public static final int ADVANCED = 3;
    public static final int CUSTOM = 7;
    private static final int PASS_TICKS = 200;
    private static final int PASS_MAX = 64;
    private static final Map<SccNetworkView, Long> PASSES = new WeakHashMap<>();

    private LegacyCalculators() {
    }

    public static int grantFor(@Nullable BlockEntityType<?> type) {
        if (type == null) {
            return 0;
        } else if (type == ProcessingCalculatorRegistry.ADVANCED_BE.get()) {
            return ADVANCED;
        } else {
            return type == ProcessingCalculatorRegistry.CUSTOM_BE.get() ? CUSTOM : 0;
        }
    }

    public static boolean isLegacy(@Nullable BlockEntity entity) {
        return entity != null && grantFor(entity.getType()) != 0;
    }

    public static int grantForBlock(@Nullable Block block) {
        if (block == null) {
            return 0;
        } else if (in(ProcessingCalculatorRegistry.ADVANCED, block)
                || in(ProcessingCalculatorRegistry.WALL_ADVANCED, block)) {
            return ADVANCED;
        } else {
            return in(ProcessingCalculatorRegistry.CUSTOM, block)
                    || in(ProcessingCalculatorRegistry.WALL_CUSTOM, block) ? CUSTOM : 0;
        }
    }

    public static boolean isLegacyItem(Item item) {
        return item instanceof BlockItem blockItem && grantForBlock(blockItem.getBlock()) != 0;
    }

    @Nullable
    public static Block replacement(@Nullable Block block) {
        if (block == null) {
            return null;
        }

        boolean wall = in(ProcessingCalculatorRegistry.WALL_ADVANCED, block)
                || in(ProcessingCalculatorRegistry.WALL_CUSTOM, block);
        boolean standalone = in(ProcessingCalculatorRegistry.ADVANCED, block)
                || in(ProcessingCalculatorRegistry.CUSTOM, block);
        if (!wall && !standalone) {
            return null;
        }

        SccTier tier = ProcessingCalculatorRegistry.tierOf(block);
        SccHolder<? extends Block> holder;
        if (wall) {
            holder = ProcessingCalculatorRegistry.WALL_PROCESSING.get(tier);
        } else {
            holder = ProcessingCalculatorRegistry.PROCESSING.get(tier);
        }
        return holder == null || !holder.isBound() ? null : holder.get();
    }

    private static boolean in(Map<SccTier, ? extends SccHolder<? extends Block>> family, Block block) {
        for (SccHolder<? extends Block> holder : family.values()) {
            if (holder != null && holder.isBound() && holder.get() == block) {
                return true;
            }
        }
        return false;
    }

    public static boolean convert(Level level, BlockPos pos, ProcessingCalculatorBlockEntity old) {
        if (level.isClientSide) {
            return false;
        }

        BlockState oldState = old.getBlockState();
        Block target = replacement(oldState.getBlock());
        if (!(target instanceof EntityBlock entityBlock)) {
            return false;
        }

        RegistryAccess registries = level.registryAccess();
        CompoundTag saved;
        try {
            saved = old.saveWithoutMetadata(registries);
        } catch (Throwable failure) {
            SccLog.warn("migrate", "old calculator at " + pos.toShortString()
                    + " could not be saved, left as it is: " + failure);
            return false;
        }

        int modules = (old.modules() | grantFor(old.getType())) & 7;
        saved.putInt("modules", modules);
        BlockState fresh = TierUpgradeItem.carryOver(oldState, target.defaultBlockState());
        String oldId = String.valueOf(BuiltInRegistries.BLOCK.getKey(oldState.getBlock()));
        SccCableBusBlockEntity host = old.sccHost();
        Direction side = old.sccHostSide();
        if (host != null && side != null) {
            if (!(entityBlock.newBlockEntity(pos, fresh) instanceof ProcessingCalculatorBlockEntity replacement)) {
                return false;
            }
            try {
                replacement.loadWithComponents(saved, registries);
            } catch (Throwable failure) {
                SccLog.warn("migrate", "old calculator panel at " + pos.toShortString()
                        + " could not be converted, left as it is: " + failure);
                return false;
            }
            host.removePart(side);
            if (!host.addPart(side, fresh, replacement)) {
                SccLog.warn("migrate", "old calculator panel at " + pos.toShortString()
                        + " could not be re-attached after conversion");
                return false;
            }
            replacement.setChanged();
        } else {
            level.setBlock(pos, fresh, 3);
            if (level.getBlockEntity(pos) instanceof ProcessingCalculatorBlockEntity replacement) {
                try {
                    replacement.loadWithComponents(saved, registries);
                    replacement.setChanged();
                } catch (Throwable failure) {
                    replacement.setModules(modules);
                    SccLog.warn("migrate", "settings of the old calculator at " + pos.toShortString()
                            + " could not be written back: " + failure);
                }
            }
        }

        SccNetworkCache.invalidate(level);
        SccLog.info("migrate", oldId + " at " + pos.toShortString()
                + (side != null ? " (panel " + side.getSerializedName() + ")" : "")
                + " is now a Processing Calculator with modules " + ProcessorModules.describe(modules));
        LegacyNotice.count(level, 1);
        return true;
    }

    @Nullable
    public static Item replacementItem(@Nullable Item item) {
        if (item instanceof BlockItem blockItem) {
            Block block = replacement(blockItem.getBlock());
            return block == null ? null : block.asItem();
        }
        return null;
    }

    @Nullable
    public static StackKey replacementKey(@Nullable StackKey key) {
        if (key == null) {
            return null;
        }
        Item item = replacementItem(key.item());
        return item == null ? null : StackKey.of(item);
    }

    @Nullable
    public static StackKey remap(@Nullable StackKey key, String where) {
        StackKey replacement = replacementKey(key);
        if (replacement == null) {
            return key;
        }
        SccLog.info("migrate", where + ": " + key.encode() + " is no longer built - now " + replacement.encode());
        return replacement;
    }

    public static String remapEncoded(String encoded, String where) {
        if (encoded == null || encoded.isEmpty()) {
            return encoded;
        }
        int split = encoded.indexOf('~');
        ResourceLocation id = ResourceLocation.tryParse(split < 0 ? encoded : encoded.substring(0, split));
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            return encoded;
        }
        Item replacement = replacementItem(BuiltInRegistries.ITEM.get(id));
        if (replacement == null) {
            return encoded;
        }
        String name = String.valueOf(BuiltInRegistries.ITEM.getKey(replacement));
        SccLog.info("migrate", where + ": " + encoded + " is no longer built - now " + name);
        return name;
    }

    public static void storagePass(Level level, SccNetworkView view, @Nullable BlockPos pos) {
        if (level == null || level.isClientSide || view == null
                || (view.storages().isEmpty() && view.connectors().isEmpty())) {
            return;
        }
        long gameTime = level.getGameTime();
        synchronized (PASSES) {
            Long last = PASSES.get(view);
            if (last != null && gameTime - last < PASS_TICKS && gameTime >= last) {
                return;
            }
            PASSES.put(view, gameTime);
        }

        List<StackKey> legacy = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : view.itemContents().entrySet()) {
            if (entry.getValue() > 0L && isLegacyItem(entry.getKey().item())) {
                legacy.add(entry.getKey());
            }
        }
        if (legacy.isEmpty()) {
            return;
        }

        int budget = PASS_MAX;
        for (StackKey key : legacy) {
            if (budget <= 0) {
                break;
            }
            Item target = replacementItem(key.item());
            if (target == null) {
                continue;
            }
            int modules = grantForBlock(((BlockItem) key.item()).getBlock());
            int done = 0;
            while (true) {
                if (budget > 0) {
                    List<ItemStack> partList = parts(key, target, modules);
                    boolean room = true;
                    for (ItemStack part : partList) {
                        if (!view.insert(part.copy(), true).isEmpty()) {
                            room = false;
                            break;
                        }
                    }
                    if (!room) {
                        SccLog.warn("migrate", "storage: no room for a Processing Calculator and its modules - "
                                + key.encode() + " stays in storage for now");
                    } else {
                        ItemStack taken = view.extractFree(key, key.stack(1), 1, false);
                        if (!taken.isEmpty()) {
                            for (ItemStack part : partList) {
                                ItemStack left = view.insert(part, false);
                                if (!left.isEmpty()) {
                                    giveBack(view, left, level, pos);
                                }
                            }
                            done++;
                            budget--;
                            continue;
                        }
                    }
                }
                if (done > 0) {
                    SccLog.info("migrate", "storage: " + done + "x " + key.encode() + " -> " + done + "x "
                            + BuiltInRegistries.ITEM.getKey(target) + " + modules "
                            + ProcessorModules.describe(modules) + " each");
                }
                break;
            }
        }
    }

    private static List<ItemStack> parts(StackKey key, Item item, int modules) {
        List<ItemStack> result = new ArrayList<>(4);
        ItemStack stack = new ItemStack(item);
        Component name = key.display().get(DataComponents.CUSTOM_NAME);
        if (name != null) {
            stack.set(DataComponents.CUSTOM_NAME, name);
        }
        result.add(stack);
        for (int bit : ProcessorModules.BITS) {
            if ((modules & bit) != 0) {
                result.add(ProcessorModules.stack(bit));
            }
        }
        return result;
    }

    private static void giveBack(SccNetworkView view, ItemStack stack, Level level, @Nullable BlockPos pos) {
        ItemStack remainder = view.insert(stack, false);
        if (remainder.isEmpty()) {
            return;
        }
        String label = remainder.getCount() + "x " + remainder.getHoverName().getString();
        if (level != null && pos != null) {
            Block.popResource(level, pos, remainder);
            SccLog.warn("storage", label + " did not fit into the network - now lying at " + pos);
        } else {
            SccLog.warn("storage", "LOST: " + label + " - no storage and no place to put it");
        }
    }
}
