package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.Ae2Book;
import de.scc.calculator.client.SccBigClient;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.LegacyCalculators;
import de.scc.calculator.network.payload.CraftPlanPayload;
import de.scc.calculator.registry.SccSounds;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Places an order for a terminal item: plan first, then send it.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.OrderClient}. Fabric
 * adaptations:</p>
 * <ul>
 *   <li>{@code SccBig.toServer} becomes {@link SccBigClient#toServer}.</li>
 *   <li>{@code TerminalStock} lives in this package in the port.</li>
 *   <li>{@code SccSounds} comes from the port's registry package.</li>
 *   <li>{@code SccConfig.reuseContainers} is not carried by the port's
 *       {@code SccConfig} yet (the full config migration is a separate task),
 *       so the reuse preference is a session flag here, defaulting to the
 *       original {@code true}.</li>
 * </ul>
 */
public final class OrderClient {
   /**
    * Session copy of {@code reuseContainers}. The port's {@code SccConfig}
    * does not expose this option yet; the original default is {@code true}.
    */
   private static boolean reuseContainers = true;

   private OrderClient() {
   }

   static boolean reuseWanted() {
      return reuseContainers;
   }

   static void reuseWanted(boolean value) {
      reuseContainers = value;
   }

   public static boolean order(BlockPos terminal, StackKey item, int amount, Map<StackKey, Long> stock, int containerId) {
      return order(terminal, item, amount, stock, containerId, null);
   }

   public static boolean order(BlockPos terminal, StackKey item, int amount, Map<StackKey, Long> stock, int containerId, @Nullable OrderClient.Planned planned) {
      if (item == null) {
         return false;
      }

      if (refuseLegacy(item)) {
         return false;
      }

      if (planned != null && (planned.item() != item || planned.amount() != amount)) {
         planned = null;
      }

      SccSoundGate.uiThrottled(SccSounds.ORDER_PLACED, 0.6F, 1.0F, 150L);
      List<CraftStep> steps = null;
      SccLog.debug("order", "AE2 patterns known to this client: " + Ae2Book.results().size());
      if (planned != null) {
         steps = planned.steps();
      } else {
         try {
            steps = Ae2Book.plan(item, amount);
            if (steps == null || steps.isEmpty()) {
               steps = planned(item, amount, stock);
            }

            if (steps == null || steps.isEmpty()) {
               steps = TradeBook.plan(item, amount, stock);
            }
         } catch (Throwable failure) {
            // The original swallowed planning failures here too; the fallback below explains the refusal.
         }
      }

      if (steps != null && !steps.isEmpty()) {
         SccLog.info("order", amount + "x " + RecipeUtil.nameOf(item) + " - plan with " + steps.size() + " steps sent");

         for (CraftStep step : steps) {
            if (!SccLog.on()) {
               break;
            }

            SccLog.info("order", "  " + describe(step));
            SccLog.debug("order", "    raw: " + step.encode());
         }

         if (SccLog.on()) {
            try {
               SccLog.block("why", "recipe choice for " + RecipeUtil.nameOf(item), planned != null ? planned.why() : CraftSim.whyRecipe(item, stock));
            } catch (Throwable failure) {
               SccLog.caught("why", "recipe report", failure);
            }
         }

         IngredientChoices.remember(terminal, item, amount, steps);
         SccBigClient.toServer(new CraftPlanPayload(terminal, CraftSim.encode(steps)));
         return true;
      } else {
         explain(item);
         IngredientChoices.remember(terminal, item, amount, null);
         /*
          * O original ainda pedia o item sem plano com
          * TerminalItemPayload(pos, key, MODE_ORDER, amount). Esse payload não
          * faz parte do port e não há equivalente C2S registrado, então o envio
          * é omitido (original OrderClient.java:94-96).
          */
         return false;
      }
   }

   @Nullable
   public static List<CraftStep> planOnly(StackKey item, int amount, Map<StackKey, Long> stock) {
      if (item == null || amount <= 0) {
         return null;
      }

      if (LegacyCalculators.replacementKey(item) != null) {
         return null;
      }

      List<CraftStep> steps = null;

      try {
         steps = Ae2Book.plan(item, amount);
         if (steps == null || steps.isEmpty()) {
            steps = planned(item, amount, stock);
         }

         if (steps == null || steps.isEmpty()) {
            steps = TradeBook.plan(item, amount, stock);
         }
      } catch (Throwable failure) {
         SccLog.caught("order", "plan for " + RecipeUtil.nameOf(item), failure);
         return null;
      }

      return steps != null && !steps.isEmpty() ? steps : null;
   }

   @Nullable
   private static List<CraftStep> planned(StackKey item, int amount, Map<StackKey, Long> stock) {
      return CraftSim.withReuse(reuseWanted(), () -> CraftSim.plan(item, amount, stock));
   }

   private static String describe(CraftStep step) {
      StringBuilder text = new StringBuilder(96);
      text.append(step.crafts()).append("x ").append(RecipeUtil.nameOf(step.output())).append("  <- ").append(step.recipeId());
      if (step.inputs().isEmpty()) {
         return text.toString();
      }

      text.append("  [");
      boolean first = true;

      for (CraftStep.Ing input : step.inputs()) {
         if (!first) {
            text.append(", ");
         }

         first = false;
         text.append(RecipeUtil.nameOf(input.item())).append(" x").append(input.count());
         if (!input.consumed()) {
            text.append(" (tool)");
         }
      }

      text.append(']');

      for (CraftStep.Ing back : step.returns()) {
         text.append(" +returns ").append(RecipeUtil.nameOf(back.item())).append(" x").append(back.count());
      }

      return text.toString();
   }

   public static boolean refuseLegacy(StackKey item) {
      StackKey replacement = LegacyCalculators.replacementKey(item);
      if (replacement == null) {
         return false;
      }

      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         minecraft.player.displayClientMessage(
                 Component.translatable("scc.msg.legacy.order", item.display().getHoverName(), replacement.display().getHoverName())
                         .withStyle(ChatFormatting.GOLD),
                 false
         );
      }

      SccLog.info("order", RecipeUtil.nameOf(item) + " is an old calculator (before 1.4.0) - not built any more, replaced by " + RecipeUtil.nameOf(replacement));
      return true;
   }

   private static void explain(StackKey item) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         try {
            List<String> lines = CraftSim.diagnose(item, TerminalStock.current());
            SccLog.block("order", "no plan for " + RecipeUtil.nameOf(item), lines);
            ReportScreen.open(minecraft.screen, item, TerminalStock.current());
         } catch (Throwable failure) {
            // Same silent degradation as the original.
         }
      }
   }

   public static void send(int containerId, int button) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.gameMode != null) {
         minecraft.gameMode.handleInventoryButtonClick(containerId, button);
      }
   }

   public record Planned(StackKey item, long amount, @Nullable List<CraftStep> steps, List<String> why) {
   }
}
