package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** Auto-feed from the wireless terminal network, ported from SCC 1.6.5. */
public final class AutoFeed {
   private static final int HUNGRY = 6;

   private AutoFeed() {
   }

   static void feed(ServerPlayer player, SccNetworkView network, RestockConfig config) {
      if (player.isCreative() || player.isSpectator() || player.isUsingItem()) {
         return;
      }

      FoodData food = player.getFoodData();
      int missing = 20 - food.getFoodLevel();
      if (missing <= 0) {
         return;
      }

      int budget = missing + config.feedWaste();
      boolean hurt = config.feedWhenHurt() && player.getHealth() < player.getMaxHealth();
      ItemFilter filter = filterOf(config);
      StackKey best = null;
      int bestNutrition = 0;
      float bestSaturation = -1.0F;
      StackKey fallback = null;
      int fallbackNutrition = Integer.MAX_VALUE;

      for (StackKey key : foods(network, player.level().getGameTime())) {
         ItemStack stack = key.display();
         FoodProperties properties = stack.get(DataComponents.FOOD);
         if (properties == null || properties.nutrition() <= 0 || !allowed(stack, properties, filter)) {
            continue;
         }

         int nutrition = properties.nutrition();
         if (nutrition <= budget) {
            if (properties.saturation() > bestSaturation
                    || properties.saturation() == bestSaturation && nutrition > bestNutrition) {
               best = key;
               bestSaturation = properties.saturation();
               bestNutrition = nutrition;
            }
         } else if (nutrition < fallbackNutrition) {
            fallback = key;
            fallbackNutrition = nutrition;
         }
      }

      StackKey chosen = best != null ? best : (food.getFoodLevel() > HUNGRY && !hurt ? null : fallback);
      if (chosen == null) {
         return;
      }

      ItemStack eaten = network.extractFree(chosen, chosen.display(), 1, false);
      if (eaten.isEmpty()) {
         return;
      }

      ItemStack leftover = eaten.finishUsingItem(player.level(), player);
      if (!leftover.isEmpty() && !player.getInventory().add(leftover)) {
         leftover = network.insert(leftover, false);
         if (!leftover.isEmpty()) {
            player.drop(leftover, false);
         }
      }
   }

   @Nullable
   private static ItemFilter filterOf(RestockConfig config) {
      if (config.feedFilter().isEmpty()) {
         return null;
      }

      ItemFilter filter = new ItemFilter();
      for (int slot = 0; slot < config.feedFilter().size() && slot < 9; slot++) {
         filter.set(slot, config.feedFilter().get(slot));
      }

      filter.setBlacklist(config.feedBlacklist());
      return filter;
   }

   static boolean allowed(ItemStack stack, FoodProperties properties, @Nullable ItemFilter filter) {
      if (filter != null && !filter.accepts(stack)) {
         return false;
      }
      return !harmful(stack, properties) || filter != null && filter.prefers(stack);
   }

   static boolean harmful(ItemStack stack, FoodProperties properties) {
      if (!stack.is(Items.CHORUS_FRUIT) && !stack.is(Items.SUSPICIOUS_STEW)) {
         for (FoodProperties.PossibleEffect possible : properties.effects()) {
            Holder<MobEffect> effect = possible.effect().getEffect();
            if (effect.value().getCategory() == MobEffectCategory.HARMFUL) {
               return true;
            }
         }

         return false;
      }
      return true;
   }

   private static List<StackKey> foods(SccNetworkView network, long gameTime) {
      // shortcut: the original cached the food list by NetworkView.Snapshot identity.
      // The port's stock view is one stable map updated in place, so identity caching
      // would go stale; rebuild the list instead (feed runs every 40 ticks).
      List<StackKey> result = new ArrayList<>();

      for (Map.Entry<StackKey, Long> entry : network.stockLookup(gameTime, 0).entrySet()) {
         if (entry.getValue() > 0L && entry.getKey().display().get(DataComponents.FOOD) != null) {
            result.add(entry.getKey());
         }
      }

      return result;
   }
}
