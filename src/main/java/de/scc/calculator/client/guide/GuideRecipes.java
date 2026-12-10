package de.scc.calculator.client.guide;

import de.scc.calculator.SuperCoolCalculator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 guide recipe lookup.
 *
 * <p>Resolution order, cache invalidation per {@link RecipeManager}, shaped vs
 * shapeless grid placement and the one-second ingredient cycling of
 * {@link Shown#at(int)} mirror the original.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>{@code StarForgingRecipe}/{@code SccRegistry.STAR_FORGING} are not
 *    ported (original GuideRecipes.java:5,70-75), so only vanilla crafting
 *    recipes are resolved; {@link Shown#forge()} is always {@code false} and
 *    {@link Shown#energy()} is always {@code 0}.</li>
 * </ul>
 */
public final class GuideRecipes {
   private static final GuideRecipes.Shown NONE = new GuideRecipes.Shown(List.of(), ItemStack.EMPTY, false, 0L);
   private static final Map<Item, GuideRecipes.Shown> CACHE = new HashMap<>();
   @Nullable
   private static Object cachedFor;

   private GuideRecipes() {
   }

   @Nullable
   public static GuideRecipes.Shown of(ItemStack var0) {
      ClientLevel var1 = Minecraft.getInstance().level;
      if (var1 != null && !var0.isEmpty()) {
         RecipeManager var2 = var1.getRecipeManager();
         if (cachedFor != var2) {
            CACHE.clear();
            cachedFor = var2;
         }

         GuideRecipes.Shown var3 = CACHE.computeIfAbsent(var0.getItem(), var1x -> find(var2, var1x));
         return var3 == NONE ? null : var3;
      } else {
         return null;
      }
   }

   private static GuideRecipes.Shown find(RecipeManager var0, Item var1) {
      try {
         ClientLevel var2 = Minecraft.getInstance().level;
         RecipeHolder<CraftingRecipe> var3 = null;

         for (RecipeHolder<CraftingRecipe> var5 : var0.getAllRecipesFor(RecipeType.CRAFTING)) {
            if (!var5.value().isSpecial()) {
               ItemStack var6 = var5.value().getResultItem(var2.registryAccess());
               if (var6.getItem() == var1 && (var3 == null || rank(var5) < rank(var3))) {
                  var3 = var5;
               }
            }
         }

         if (var3 != null) {
            return crafting(var3.value(), var3.value().getResultItem(var2.registryAccess()));
         }
      } catch (Throwable var7) {
         SuperCoolCalculator.LOGGER.debug("[SCC] guide recipe for {} not shown: {}", BuiltInRegistries.ITEM.getKey(var1), var7.toString());
      }

      return NONE;
   }

   private static int rank(RecipeHolder<CraftingRecipe> var0) {
      ResourceLocation var1 = var0.id();
      int var2 = "scc".equals(var1.getNamespace()) ? 0 : 2;
      if (var1.getPath().contains("from_")) {
         var2++;
      }

      return var2;
   }

   private static GuideRecipes.Shown crafting(CraftingRecipe var0, ItemStack var1) {
      ArrayList<ItemStack[]> var2 = new ArrayList<>(9);

      for (int var3 = 0; var3 < 9; var3++) {
         var2.add(new ItemStack[0]);
      }

      NonNullList<Ingredient> var12 = var0.getIngredients();
      if (var0 instanceof ShapedRecipe var4) {
         int var5 = var4.getWidth();
         int var6 = var4.getHeight();
         int var7 = var5 == 1 ? 1 : 0;
         int var8 = var6 == 1 ? 1 : 0;

         for (int var9 = 0; var9 < var6; var9++) {
            for (int var10 = 0; var10 < var5; var10++) {
               Ingredient var11 = var12.get(var9 * var5 + var10);
               var2.set((var9 + var8) * 3 + var10 + var7, var11.getItems());
            }
         }
      } else {
         for (int var13 = 0; var13 < var12.size() && var13 < 9; var13++) {
            var2.set(var13, var12.get(var13).getItems());
         }
      }

      var2.replaceAll(var0x -> Arrays.stream(var0x).filter(var0xx -> !var0xx.isEmpty()).toArray(ItemStack[]::new));
      return new GuideRecipes.Shown(var2, var1.copy(), false, 0L);
   }

   public record Shown(List<ItemStack[]> slots, ItemStack result, boolean forge, long energy) {
      public ItemStack at(int var1) {
         ItemStack[] var2 = this.slots.get(var1);
         return var2.length == 0 ? ItemStack.EMPTY : var2[(int)(System.currentTimeMillis() / 1000L % var2.length)];
      }
   }
}
