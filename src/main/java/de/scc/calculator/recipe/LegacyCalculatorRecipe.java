package de.scc.calculator.recipe;

import de.scc.calculator.network.LegacyCalculators;
import de.scc.calculator.network.ProcessorModules;
import de.scc.calculator.registry.SccRecipes;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Converts one legacy Advanced/Custom Processing Calculator into the unified
 * Processing Calculator, ported from the original.
 *
 * <p>NeoForge exposes the crafting player through {@code CommonHooks}; Fabric
 * has no such context, so the original's no-player branch always applies:
 * granted modules are returned as remaining items instead of being inserted
 * into the crafter's inventory.</p>
 */
public final class LegacyCalculatorRecipe extends CustomRecipe {
    public LegacyCalculatorRecipe(CraftingBookCategory category) {
        super(category);
    }

    private static ItemStack single(CraftingInput input) {
        ItemStack found = ItemStack.EMPTY;
        for (int index = 0; index < input.size(); index++) {
            ItemStack stack = input.getItem(index);
            if (stack.isEmpty()) continue;
            if (!found.isEmpty() || !LegacyCalculators.isLegacyItem(stack.getItem())) return ItemStack.EMPTY;
            found = stack;
        }
        return found;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !single(input).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack stack = single(input);
        if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem) {
            Block replacement = LegacyCalculators.replacement(blockItem.getBlock());
            return replacement == null ? ItemStack.EMPTY : new ItemStack(replacement);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 1;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = super.getRemainingItems(input);
        ItemStack stack = single(input);
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) return remaining;
        int modules = LegacyCalculators.grantForBlock(blockItem.getBlock());
        if (modules == 0) return remaining;

        NonNullList<ItemStack> result =
                NonNullList.withSize(remaining.size() + Integer.bitCount(modules), ItemStack.EMPTY);
        for (int index = 0; index < remaining.size(); index++) result.set(index, remaining.get(index));
        int next = remaining.size();
        for (int bit : ProcessorModules.BITS) {
            if ((modules & bit) != 0) result.set(next++, ProcessorModules.stack(bit));
        }
        return result;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SccRecipes.LEGACY_CALCULATOR_SERIALIZER.get();
    }
}
