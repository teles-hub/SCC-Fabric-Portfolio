package de.scc.calculator.network;

import de.scc.calculator.SccLang;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.BredTraits;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Grid/recipe helpers behind the original order path.
 *
 * <p>Ported from SCC 1.6.5. The original started an in-memory job on a
 * Calculation Crafter; the Fabric port has no such job slots, so {@link #order}
 * queues through the terminal's planner instead (the same path the crafting
 * terminal uses). The report payload also has no port equivalent, so the
 * detailed missing-materials report is delivered as a chat message.</p>
 */
public final class CraftOrders {
   public static final int MAX_ORDER = 1000000;
   public static final int MAX_ORDER_MB = 1000000000;
   private static final Map<String, ResourceLocation> GRID_MEMO = Collections.synchronizedMap(new HashMap<>());
   private static volatile Object gridOwner;
   private static volatile Object indexOwner;
   private static volatile Map<Item, List<RecipeHolder<CraftingRecipe>>> index;

   private CraftOrders() {
   }

   public static int limit(@Nullable StackKey key) {
      return SubstanceItem.is(key) ? 1000000000 : 1000000;
   }

   public static boolean order(AbstractContainerMenu menu, Player player, SccTerminalBlockEntity terminal,
                               StackKey target, int requested) {
      if (target == null) {
         return true;
      }

      Item item = target.item();
      Level level = player.level();
      SccNetworkView network = terminal.network();
      RecipeHolder<CraftingRecipe> recipe = findRecipe(level, network, item);
      if (recipe == null) {
         tell(player, "scc.msg.order.norecipe", target.display().getHoverName().getString());
         return true;
      }

      ItemStack[] grid = buildGrid(level, network, recipe);
      if (grid == null) {
         tell(player, "scc.msg.order.missing", target.display().getHoverName().getString());
         return true;
      }

      int perCraft = Math.max(1, recipe.value().getResultItem(level.registryAccess()).getCount());
      long crafts;
      if (requested <= 0) {
         crafts = maxCrafts(network, grid);
         if (crafts <= 0L) {
            tell(player, "scc.msg.order.missing", target.display().getHoverName().getString());
            return true;
         }
      } else {
         crafts = Math.max(1L, (requested + perCraft - 1L) / perCraft);
      }

      Map<StackKey, Long> missing = shortages(network, grid, crafts);
      if (!missing.isEmpty()) {
         tellMissing(player, missing);
         return true;
      }

      if (!(level instanceof ServerLevel serverLevel)) {
         tell(player, "scc.msg.craft.nocrafter");
         return true;
      }
      if (network.crafters().isEmpty()) {
         tell(player, "scc.msg.craft.nocrafter");
         return true;
      }
      long amount;
      try {
         amount = Math.multiplyExact(crafts, (long) perCraft);
      } catch (ArithmeticException overflow) {
         amount = Long.MAX_VALUE;
      }
      amount = Math.min(amount, SccCraftJobQueue.MAX_AMOUNT);
      SccServerRecipePlanner.Outcome outcome = SccServerRecipePlanner.plan(serverLevel,
              terminal.getBlockPos(), target.encode(), amount, player.getUUID());
      if (outcome.successful()) {
         tell(player, "scc.msg.order.started", amount, target.display().getHoverName().getString());
         terminal.refresh();
         return true;
      }
      String failureKey = "screen.scc.terminal." + outcome.status();
      tell(player, SccLang.has(failureKey) ? failureKey : "scc.msg.craft.nocrafter");
      return true;
   }

   public static Map<StackKey, Long> shortages(SccNetworkView network, ItemStack[] grid, long crafts) {
      LinkedHashMap<StackKey, Long> needed = new LinkedHashMap<>();

      for (ItemStack stack : grid) {
         if (stack != null && !stack.isEmpty()) {
            StackKey key = StackKey.of(stack);
            if (key != null) {
               needed.merge(key, 1L, Long::sum);
            }
         }
      }

      LinkedHashMap<StackKey, Long> missing = new LinkedHashMap<>();

      for (Entry<StackKey, Long> entry : needed.entrySet()) {
         long required = entry.getValue() * Math.max(1L, crafts);
         long stored = network.count(entry.getKey());
         if (stored < required) {
            missing.put(entry.getKey(), required - stored);
         }
      }

      return missing;
   }

   public static void tellMissing(Player player, Map<StackKey, Long> missing) {
      if (!(player instanceof ServerPlayer)) {
         player.displayClientMessage(
                 Component.translatable("scc.msg.order.notenough").withStyle(ChatFormatting.RED), false);
      } else {
         StringBuilder text = new StringBuilder(SccLang.tr("scc.msg.order.notenough"));
         text.append(' ').append(SccLang.tr("scc.gui.report.missing.head")).append(':');
         for (Entry<StackKey, Long> entry : missing.entrySet()) {
            text.append(' ')
                    .append(entry.getValue())
                    .append("x ")
                    .append(entry.getKey().display().getHoverName().getString())
                    .append(" (")
                    .append(entry.getKey().encode())
                    .append(')');
         }
         player.displayClientMessage(Component.literal(text.toString()).withStyle(ChatFormatting.RED), false);
      }
   }

   public static long maxCrafts(SccNetworkView network, ItemStack[] grid) {
      HashMap<StackKey, Integer> needed = new HashMap<>();

      for (ItemStack stack : grid) {
         if (stack != null && !stack.isEmpty()) {
            StackKey key = StackKey.of(stack);
            if (key != null) {
               needed.merge(key, 1, Integer::sum);
            }
         }
      }

      if (needed.isEmpty()) {
         return 0L;
      }

      long limit = Long.MAX_VALUE;

      for (Entry<StackKey, Integer> entry : needed.entrySet()) {
         long stored = network.count(entry.getKey());
         limit = Math.min(limit, stored / Math.max(1, entry.getValue()));
      }

      return limit == Long.MAX_VALUE ? 0L : Math.min(limit, 1000000L);
   }

   @Nullable
   public static RecipeHolder<CraftingRecipe> findRecipe(Level level, SccNetworkView network, Item item) {
      RecipeHolder<CraftingRecipe> fallback = null;

      for (RecipeHolder<CraftingRecipe> holder : recipesFor(level, item)) {
         try {
            if (fallback == null) {
               fallback = holder;
            }

            if (buildGrid(level, network, holder) != null) {
               return holder;
            }
         } catch (Throwable ignored) {
         }
      }

      return fallback;
   }

   public static boolean usable(Recipe<?> recipe) {
      return !recipe.isSpecial() || recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe
              || RecipeUtil.shapedPattern(recipe) != null;
   }

   public static boolean hasRecipeFor(Level level, Item item) {
      return !recipesFor(level, item).isEmpty();
   }

   @Nullable
   public static CraftOrders.Choice alternative(Level level, SccNetworkView network, StackKey target,
                                                Set<StackKey> planned, ResourceLocation recipeId) {
      boolean plain = target.stack(1).getComponentsPatch().isEmpty();

      for (RecipeHolder<CraftingRecipe> holder : recipesFor(level, target.item())) {
         if (!holder.id().equals(recipeId)) {
            try {
               ItemStack[] grid = buildGrid(level, network, holder, planned);
               if (grid != null) {
                  ItemStack result = holder.value().assemble(
                          CraftingInput.of(3, 3, Arrays.asList(grid)), level.registryAccess());
                  if (!result.isEmpty() && result.getItem() == target.item()
                          && (plain || target.equals(StackKey.of(result)))) {
                     return new CraftOrders.Choice(holder, grid);
                  }
               }
            } catch (Throwable ignored) {
            }
         }
      }

      return null;
   }

   @Nullable
   public static CraftOrders.Choice byGrid(Level level, SccNetworkView network, StackKey target,
                                           List<CraftStep.Ing> ingredients, String recipeId) {
      if (ingredients != null && !ingredients.isEmpty()) {
         String memoKey = recipeId + "|" + target.encode();
         RecipeManager recipeManager = level.getRecipeManager();
         if (gridOwner != recipeManager) {
            GRID_MEMO.clear();
            gridOwner = recipeManager;
         }

         ItemStack[] grid = new ItemStack[9];
         Arrays.fill(grid, ItemStack.EMPTY);
         int filled = 0;

         for (CraftStep.Ing ingredient : ingredients) {
            if (ingredient != null && ingredient.item() != null) {
               for (int copy = 0; copy < Math.max(1, ingredient.count()); copy++) {
                  if (filled >= 9) {
                     return null;
                  }

                  grid[filled++] = ingredient.item().stack(1);
               }
            }
         }

         if (filled == 0) {
            return null;
         }

         CraftingInput input = CraftingInput.of(3, 3, Arrays.asList(grid));
         ResourceLocation memoized = GRID_MEMO.get(memoKey);
         RecipeHolder<CraftingRecipe> holder = null;
         if (memoized != null) {
            RecipeHolder<?> known = level.getRecipeManager().byKey(memoized).orElse(null);
            if (known != null && known.value() instanceof CraftingRecipe) {
               holder = new RecipeHolder<>(known.id(), (CraftingRecipe) known.value());
            }
         } else if (GRID_MEMO.containsKey(memoKey)) {
            return null;
         }

         try {
            if (holder == null) {
               holder = level.getRecipeManager()
                       .getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null);
            } else if (!holder.value().matches(input, level)) {
               holder = null;
            }

            if (holder != null) {
               ItemStack result = holder.value().assemble(input, level.registryAccess());
               if (result.isEmpty() || result.getItem() != target.item()) {
                  holder = null;
               }
            }
         } catch (Throwable ignored) {
            holder = null;
         }

         if (!GRID_MEMO.containsKey(memoKey)) {
            StringBuilder encoded = new StringBuilder();

            for (ItemStack stack : grid) {
               if (!stack.isEmpty()) {
                  StackKey key = StackKey.of(stack);
                  if (key != null) {
                     encoded.append(' ').append(key.encode().replace('\n', '|'));
                  }
               }
            }

            SccLog.info("craft", recipeId + " -> " + (holder == null ? "no real recipe" : holder.id())
                    + " for grid" + encoded);
         }

         GRID_MEMO.put(memoKey, holder == null ? null : holder.id());
         if (holder == null) {
            return null;
         }

         if (network != null) {
            for (int slot = 0; slot < 9; slot++) {
               if (grid[slot].isEmpty()) {
                  continue;
               }
               StackKey key = StackKey.of(grid[slot]);
               if (key != null && !key.plain() && network.count(key) <= 0L) {
                  StackKey plain = StackKey.of(grid[slot].getItem());
                  if (network.count(plain) > 0L) {
                     ItemStack[] swapped = grid.clone();
                     swapped[slot] = new ItemStack(grid[slot].getItem());
                     if (plain.equals(StackKey.of(swapped[slot]))) {
                        try {
                           CraftingInput plainInput = CraftingInput.of(3, 3, Arrays.asList(swapped));
                           if (holder.value().matches(plainInput, level)) {
                              ItemStack result = holder.value().assemble(
                                      plainInput, level.registryAccess());
                              if (!result.isEmpty() && result.getItem() == target.item()) {
                                 grid = swapped;
                              }
                           }
                        } catch (Throwable ignored) {
                        }
                     }
                  }
               }
            }
         }

         return new CraftOrders.Choice(holder, grid);
      } else {
         return null;
      }
   }

   private static List<RecipeHolder<CraftingRecipe>> recipesFor(Level level, Item item) {
      RecipeManager recipeManager = level.getRecipeManager();
      Map<Item, List<RecipeHolder<CraftingRecipe>>> current = index;
      if (current == null || indexOwner != recipeManager) {
         synchronized (CraftOrders.class) {
            current = index;
            if (current == null || indexOwner != recipeManager) {
               current = buildIndex(level);
               index = current;
               indexOwner = recipeManager;
            }
         }
      }

      return current.getOrDefault(item, List.of());
   }

   private static Map<Item, List<RecipeHolder<CraftingRecipe>>> buildIndex(Level level) {
      HashMap<Item, List<RecipeHolder<CraftingRecipe>>> built = new HashMap<>(4096);

      for (RecipeHolder<CraftingRecipe> holder : level.getRecipeManager()
              .getAllRecipesFor(RecipeType.CRAFTING)) {
         try {
            if (usable(holder.value())) {
               ItemStack result = holder.value().getResultItem(level.registryAccess());
               if (!result.isEmpty()) {
                  built.computeIfAbsent(result.getItem(), ignored -> new ArrayList<>(2)).add(holder);
               }
            }
         } catch (Throwable ignored) {
         }
      }

      SccLog.info("craft", "recipe index built: " + built.size() + " results");
      return built;
   }

   @Nullable
   public static ItemStack[] buildGrid(Level level, SccNetworkView network,
                                       RecipeHolder<CraftingRecipe> holder) {
      return buildGrid(level, network, holder, Set.of());
   }

   @Nullable
   public static ItemStack[] buildGrid(Level level, SccNetworkView network,
                                       RecipeHolder<CraftingRecipe> holder, Set<StackKey> planned) {
      ItemStack[] grid = new ItemStack[9];

      for (int slot = 0; slot < 9; slot++) {
         grid[slot] = ItemStack.EMPTY;
      }

      ShapedRecipePattern pattern = holder.value() instanceof ShapedRecipe
              ? null : RecipeUtil.shapedPattern(holder.value());

      NonNullList<Ingredient> ingredients;
      try {
         ingredients = pattern != null ? pattern.ingredients() : holder.value().getIngredients();
      } catch (Throwable ignored) {
         return null;
      }

      if (ingredients.isEmpty()) {
         return null;
      }

      int width = 3;
      boolean shaped = holder.value() instanceof ShapedRecipe || pattern != null;
      if (shaped) {
         try {
            width = Math.max(1, pattern != null ? pattern.width() : ((ShapedRecipe) holder.value()).getWidth());
         } catch (Throwable ignored) {
            width = 3;
         }
      }

      HashMap<StackKey, Integer> used = new HashMap<>(4);

      for (int position = 0; position < ingredients.size(); position++) {
         Ingredient ingredient = ingredients.get(position);
         int slot = shaped ? position / width * 3 + position % width : position;
         if (slot < 0 || slot >= 9) {
            return null;
         }

         if (ingredient != null && !ingredient.isEmpty()) {
            StackKey key = pickAvailable(level, network, ingredient, planned, used);
            if (key == null) {
               SccLog.debug("craft", holder.id() + ": nothing in storage for slot " + slot);
               return null;
            }

            used.merge(key, 1, Integer::sum);
            grid[slot] = key.stack(1);
         }
      }

      if (fits(level, holder, grid)) {
         return grid;
      }

      ItemStack[] swapped = swapVariants(level, network, holder, grid, planned);
      if (swapped != null) {
         return swapped;
      }

      if (SccLog.on()) {
         StringBuilder text = new StringBuilder();

         for (ItemStack stack : grid) {
            StackKey key = stack.isEmpty() ? null : StackKey.of(stack);
            text.append(key == null ? "-" : key.encode()).append(' ');
         }

         SccLog.debug("craft", holder.id() + ": grid does not match - " + text);
      }

      return null;
   }

   public static boolean acceptsVariant(Level level, RecipeHolder<CraftingRecipe> holder, StackKey target) {
      try {
         ShapedRecipePattern pattern = holder.value() instanceof ShapedRecipe
                 ? null : RecipeUtil.shapedPattern(holder.value());
         NonNullList<Ingredient> ingredients = pattern != null
                 ? pattern.ingredients() : holder.value().getIngredients();
         if (ingredients.isEmpty()) {
            return true;
         }

         boolean shaped = holder.value() instanceof ShapedRecipe || pattern != null;
         int width = !shaped ? 3 : Math.max(1,
                 pattern != null ? pattern.width() : ((ShapedRecipe) holder.value()).getWidth());
         ItemStack[] grid = new ItemStack[9];
         Arrays.fill(grid, ItemStack.EMPTY);
         ItemStack stack = target.stack(1);
         boolean placed = false;

         for (int position = 0; position < ingredients.size(); position++) {
            Ingredient ingredient = ingredients.get(position);
            int slot = shaped ? position / width * 3 + position % width : position;
            if (slot < 0 || slot >= 9) {
               return true;
            }

            if (ingredient != null && !ingredient.isEmpty()) {
               if (!placed && ingredient.test(stack)) {
                  grid[slot] = stack;
                  placed = true;
               } else {
                  ItemStack[] options = ingredient.getItems();
                  if (options == null || options.length == 0 || options[0].isEmpty()) {
                     return true;
                  }

                  grid[slot] = options[0].copyWithCount(1);
               }
            }
         }

         return !placed || fits(level, holder, grid);
      } catch (Throwable ignored) {
         return true;
      }
   }

   private static boolean fits(Level level, RecipeHolder<CraftingRecipe> holder, ItemStack[] grid) {
      try {
         return holder.value().matches(CraftingInput.of(3, 3, Arrays.asList(grid)), level);
      } catch (Throwable ignored) {
         return false;
      }
   }

   @Nullable
   private static ItemStack[] swapVariants(Level level, SccNetworkView network,
                                           RecipeHolder<CraftingRecipe> holder, ItemStack[] grid,
                                           Set<StackKey> planned) {
      try {
         boolean variants = false;

         for (ItemStack stack : grid) {
            if (!stack.isEmpty() && !stack.getComponentsPatch().isEmpty()) {
               variants = true;
               break;
            }
         }

         if (!variants) {
            return null;
         }

         Map<StackKey, Long> stock = network.stockLookup(level.getGameTime(), 20);
         ItemStack[] swapped = grid.clone();

         for (int slot = 0; slot < 9; slot++) {
            ItemStack current = grid[slot];
            if (!current.isEmpty() && !current.getComponentsPatch().isEmpty()) {
               StackKey key = StackKey.of(current);
               ArrayList<StackKey> options = new ArrayList<>();

               for (StackKey candidate : stock.keySet()) {
                  if (candidate.item() == current.getItem() && !candidate.equals(key)) {
                     options.add(candidate);
                  }
               }

               options.sort((left, right) -> {
                  if (left.plain() != right.plain()) {
                     return left.plain() ? -1 : 1;
                  }
                  boolean leftPlanned = planned.contains(left);
                  boolean rightPlanned = planned.contains(right);
                  if (leftPlanned != rightPlanned) {
                     return leftPlanned ? -1 : 1;
                  }
                  return Long.compare(network.count(right), network.count(left));
               });

               for (StackKey candidate : options) {
                  ItemStack stack = candidate.stack(1);
                  if (!enchanted(stack) && network.has(candidate)) {
                     ItemStack previous = swapped[slot];
                     swapped[slot] = stack;
                     if (fits(level, holder, swapped)) {
                        return swapped;
                     }

                     if (candidate.plain()) {
                        break;
                     }

                     swapped[slot] = previous;
                  }
               }
            }
         }
      } catch (Throwable ignored) {
      }

      return null;
   }

   static boolean enchanted(ItemStack stack) {
      try {
         Optional<?> enchantments = stack.getComponentsPatch().get(DataComponents.ENCHANTMENTS);
         return enchantments != null && enchantments.isPresent()
                 && enchantments.get() instanceof ItemEnchantments value && !value.isEmpty();
      } catch (Throwable ignored) {
         return false;
      }
   }

   private static boolean left(SccNetworkView network, StackKey key, Map<StackKey, Integer> used) {
      int count = used.getOrDefault(key, 0);
      return count <= 0 ? network.has(key) : network.count(key) > count;
   }

   @Nullable
   private static StackKey pickAvailable(Level level, SccNetworkView network, Ingredient ingredient,
                                         Set<StackKey> planned, Map<StackKey, Integer> used) {
      try {
         for (StackKey key : planned) {
            if (key != null && ingredient.test(key.stack(1)) && left(network, key, used)) {
               return key;
            }
         }

         ItemStack[] options = ingredient.getItems();
         if (options == null) {
            return null;
         }

         StackKey best = null;
         long bestCount = 0L;
         HashSet<Item> items = new HashSet<>();

         for (ItemStack option : options) {
            if (option != null && !option.isEmpty()) {
               items.add(option.getItem());
               StackKey key = StackKey.of(option);
               if (key != null) {
                  long available = network.count(key) - used.getOrDefault(key, 0);
                  if (available > bestCount) {
                     bestCount = available;
                     best = key;
                  }
               }
            }
         }

         if (best != null) {
            return best;
         }

         for (Item item : items) {
            for (StackKey bred : network.bredFor(StackKey.of(item))) {
               ItemStack stack = bred.stack(1);
               if (ingredient.test(stack) && network.count(bred) > used.getOrDefault(bred, 0)) {
                  return bred;
               }
            }
         }

         for (Entry<StackKey, Long> entry : network.stockLookup(level.getGameTime(), 20).entrySet()) {
            StackKey key = entry.getKey();
            if (items.contains(key.item()) && !BredTraits.isBred(key)) {
               long available = network.count(key) - used.getOrDefault(key, 0);
               if (available > bestCount) {
                  ItemStack stack = key.stack(1);
                  if (!enchanted(stack) && ingredient.test(stack)) {
                     bestCount = available;
                     best = key;
                  }
               }
            }
         }

         return best;
      } catch (Throwable ignored) {
         return null;
      }
   }

   private static void tell(Player player, String key, Object... arguments) {
      player.displayClientMessage(Component.translatable(key, arguments), false);
   }

   public record Choice(RecipeHolder<CraftingRecipe> holder, ItemStack[] grid) {
   }
}
