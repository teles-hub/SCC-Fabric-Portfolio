package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import de.scc.calculator.registry.SccSounds;
import org.jetbrains.annotations.Nullable;

/**
 * Original {@code SettingsCardItem}: shift-use copies one SCC block's settings
 * to the card, use pastes them onto a block of the same kind, and shift-use in
 * the air clears the card.
 *
 * <p>shortcut: the module transfer ({@code ModuleSlots.copyForCard/applyCard},
 * {@code ProcessorModules.applyCard}) is omitted until those helpers exist in
 * the port; the block settings themselves are copied and pasted.</p>
 */
public class SettingsCardItem extends Item {
    private static final String DATA = "scc_settings";
    private static final String SOURCE = "scc_source";
    private static final String MODULES = "scc_modules";

    public SettingsCardItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) {
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (stack.get(DataComponents.CUSTOM_DATA) == null) {
            say(player, "scc.msg.card.alreadyempty");
            return InteractionResultHolder.pass(stack);
        }
        stack.remove(DataComponents.CUSTOM_DATA);
        say(player, "scc.msg.card.cleared");
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        BlockEntity entity = SccParts.at(level, pos, new BlockHitResult(context.getClickLocation(),
                context.getClickedFace(), pos, context.isInside()));
        if (!(entity instanceof SccNetworkBlockEntity part) || entity instanceof SccCableBusBlockEntity) {
            say(player, "scc.msg.card.wrongblock");
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        BlockState state = part.getBlockState();
        String blockId = String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        return player != null && player.isShiftKeyDown()
                ? copy(level, part, stack, player, blockId, pos)
                : paste(level, part, stack, player, blockId, pos);
    }

    private InteractionResult copy(Level level, SccNetworkBlockEntity part, ItemStack stack,
                                   Player player, String blockId, BlockPos pos) {
        CompoundTag settings = part.copySettings(level.registryAccess());
        for (String key : new String[]{"jobout", "jobin", "jobuse", "jobfilter", "await"}) {
            settings.remove(key);
        }
        settings.remove("SccLabel");
        settings.remove("modPending");
        stripItems(settings);
        CompoundTag data = new CompoundTag();
        data.put(DATA, settings);
        data.putString(SOURCE, blockId);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        level.playSound(null, pos, SccSounds.UI_CLICK.get(), SoundSource.BLOCKS, 0.5F, 1.5F);
        say(player, "scc.msg.card.copied", part.getBlockState().getBlock().getName());
        return InteractionResult.CONSUME;
    }

    private InteractionResult paste(Level level, SccNetworkBlockEntity part, ItemStack stack,
                                    Player player, String blockId, BlockPos pos) {
        CompoundTag stored = stored(stack);
        if (stored == null) {
            say(player, "scc.msg.card.empty");
            return InteractionResult.FAIL;
        }
        String source = stored.getString(SOURCE);
        if (!sameKind(source, blockId)) {
            say(player, "scc.msg.card.mismatch", name(source), part.getBlockState().getBlock().getName());
            return InteractionResult.FAIL;
        }
        CompoundTag settings = stored.getCompound(DATA).copy();
        stripItems(settings);
        keepItems(part.copySettings(level.registryAccess()), settings);
        part.pasteSettings(settings, level.registryAccess());
        level.playSound(null, pos, SccSounds.UI_CLICK.get(), SoundSource.BLOCKS, 0.5F, 0.95F);
        say(player, "scc.msg.card.pasted", part.getBlockState().getBlock().getName());
        return InteractionResult.CONSUME;
    }

    /** Removes stacks and inventories from a settings tag before it is written. */
    private static int stripItems(@Nullable CompoundTag tag) {
        if (tag == null) return 0;
        int removed = 0;
        for (String key : java.util.List.copyOf(tag.getAllKeys())) {
            Tag value = tag.get(key);
            if (value instanceof CompoundTag compound) {
                if (!isStack(compound) && !isInventory(compound)) {
                    removed += stripItems(compound);
                } else {
                    tag.remove(key);
                    removed++;
                }
            } else if (value instanceof ListTag list) {
                boolean holdsItems = false;
                for (int index = 0; index < list.size(); index++) {
                    if (list.get(index) instanceof CompoundTag entry
                            && (isStack(entry) || isInventory(entry))) {
                        holdsItems = true;
                        break;
                    }
                }
                if (holdsItems) {
                    tag.remove(key);
                    removed++;
                } else {
                    for (int index = 0; index < list.size(); index++) {
                        if (list.get(index) instanceof CompoundTag entry) {
                            removed += stripItems(entry);
                        }
                    }
                }
            }
        }
        return removed;
    }

    /** Restores the live block's own stacks and inventories into the pasted tag. */
    private static void keepItems(@Nullable CompoundTag live, @Nullable CompoundTag pasted) {
        if (live == null || pasted == null) return;
        for (String key : live.getAllKeys()) {
            Tag value = live.get(key);
            if (value instanceof CompoundTag compound) {
                if (!isStack(compound) && !isInventory(compound)) {
                    if (pasted.get(key) instanceof CompoundTag target) keepItems(compound, target);
                } else {
                    pasted.put(key, compound.copy());
                }
            } else if (value instanceof ListTag list) {
                for (int index = 0; index < list.size(); index++) {
                    if (list.get(index) instanceof CompoundTag entry
                            && (isStack(entry) || isInventory(entry))) {
                        pasted.put(key, list.copy());
                        break;
                    }
                }
            }
        }
    }

    private static boolean isStack(CompoundTag tag) {
        return tag.contains("id", 8) && (tag.contains("count") || tag.contains("Count"));
    }

    private static boolean isInventory(CompoundTag tag) {
        return tag.contains("Items", 9) || tag.contains("Size") && tag.contains("Items");
    }

    private static boolean sameKind(@Nullable String source, String target) {
        if (source == null || source.isEmpty()) return false;
        if (source.equals(target)) return true;
        Block first = blockOf(source);
        Block second = blockOf(target);
        if (first == null || second == null) return false;
        Block replacement = LegacyCalculators.replacement(first);
        if (replacement != null) first = replacement;
        replacement = LegacyCalculators.replacement(second);
        if (replacement != null) second = replacement;
        BlockEntityType<?> firstType = typeOf(first);
        BlockEntityType<?> secondType = typeOf(second);
        return firstType != null && firstType == secondType;
    }

    @Nullable
    private static Block blockOf(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        return location != null && BuiltInRegistries.BLOCK.containsKey(location)
                ? BuiltInRegistries.BLOCK.get(location)
                : null;
    }

    @Nullable
    private static BlockEntityType<?> typeOf(Block block) {
        if (block instanceof net.minecraft.world.level.block.EntityBlock entityBlock) {
            try {
                BlockEntity probe = entityBlock.newBlockEntity(BlockPos.ZERO, block.defaultBlockState());
                return probe == null ? null : probe.getType();
            } catch (Throwable failure) {
                return null;
            }
        }
        return null;
    }

    @Nullable
    private static CompoundTag stored(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        return tag.contains(DATA) ? tag : null;
    }

    private static Component name(String id) {
        Block block = blockOf(id);
        return block == null ? Component.literal(id) : block.getName();
    }

    private static void say(@Nullable Player player, String key, Object... args) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key, args), true);
        }
    }
}
