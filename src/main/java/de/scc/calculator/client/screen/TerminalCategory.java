package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Terminal filter categories, ported from SCC 1.6.5 with no platform-specific
 * code: the original already used only vanilla item/tag/component APIs.
 */
public enum TerminalCategory {
    ALL("all", Items.CHEST, stack -> true),
    ORES("ores", Items.IRON_ORE, stack -> tag(stack, "c", "ores") || tag(stack, "c", "raw_materials")),
    MATERIALS(
            "materials",
            Items.IRON_INGOT,
            stack -> tag(stack, "c", "ingots")
                    || tag(stack, "c", "gems")
                    || tag(stack, "c", "dusts")
                    || tag(stack, "c", "nuggets")
                    || tag(stack, "c", "plates")
                    || tag(stack, "c", "gears")
                    || tag(stack, "c", "rods")
    ),
    BLOCKS("blocks", Items.STONE_BRICKS, stack -> stack.getItem() instanceof BlockItem),
    GEAR("gear", Items.IRON_PICKAXE,
            stack -> stack.isDamageableItem() || tag(stack, "c", "tools") || tag(stack, "c", "armors")),
    FOOD("food", Items.BREAD, stack -> stack.has(DataComponents.FOOD)),
    PLANTS(
            "plants",
            Items.OAK_SAPLING,
            stack -> tag(stack, "c", "seeds")
                    || tag(stack, "c", "crops")
                    || tag(stack, "minecraft", "saplings")
                    || tag(stack, "minecraft", "flowers")
                    || tag(stack, "minecraft", "logs")
    ),
    MAGIC("magic", Items.ENCHANTED_BOOK,
            stack -> stack.has(DataComponents.STORED_ENCHANTMENTS)
                    || stack.has(DataComponents.POTION_CONTENTS)
                    || stack.isEnchanted()),
    FLUIDS("fluids", Items.WATER_BUCKET, stack -> tag(stack, "c", "buckets") || stack.getItem() instanceof BucketItem);

    private final String id;
    private final Item icon;
    private final Predicate<ItemStack> test;
    private final Map<Item, Boolean> plainCache = new IdentityHashMap<>();

    TerminalCategory(String id, Item icon, Predicate<ItemStack> test) {
        this.id = id;
        this.icon = icon;
        this.test = test;
    }

    public String id() {
        return this.id;
    }

    public ItemStack icon() {
        return new ItemStack(this.icon);
    }

    public String label() {
        return Component.translatable("scc.gui.terminal.category." + this.id).getString();
    }

    @Nullable
    public static TerminalCategory byId(String id) {
        for (TerminalCategory category : values()) {
            if (category.id.equals(id)) {
                return category;
            }
        }

        return null;
    }

    public boolean matches(StackKey key) {
        if (this == ALL) {
            return true;
        } else {
            return this != MAGIC && this != GEAR
                    ? this.plainCache.computeIfAbsent(key.item(), item -> this.safe(key.display()))
                    : this.safe(key.display());
        }
    }

    private boolean safe(ItemStack stack) {
        try {
            return this.test.test(stack);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean tag(ItemStack stack, String namespace, String path) {
        return stack.is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(namespace, path)));
    }

    public static void clearCaches() {
        for (TerminalCategory category : values()) {
            category.plainCache.clear();
        }
    }
}
