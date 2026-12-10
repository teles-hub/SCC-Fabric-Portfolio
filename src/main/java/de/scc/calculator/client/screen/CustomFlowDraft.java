package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.CustomRecipe;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Editable draft of the custom recipe flow options, ported from SCC 1.6.5
 * {@code de.scc.calculator.client.screen.CustomFlowDraft}.
 *
 * <p>This class is a direct dependency of both {@link CustomRecipeScreen} and
 * {@link CustomFlowScreen}; it was not part of the port yet, so it is ported
 * unchanged. It only uses the ported rich {@link CustomRecipe} model and
 * {@link StackKey}, so no platform API needed replacing.</p>
 */
public final class CustomFlowDraft {
   final int[] target = new int[18];
   final int[] slot = new int[18];
   final int[] wave = new int[18];
   final int[] fluidTarget = new int[2];
   int waveDelay;
   boolean waitEmpty;
   int maxWait;
   int resultFrom;
   int redstoneOut;
   int redstoneIn;
   int energy;
   int batch;
   int priority;
   int cycle;
   String name = "";
   @Nullable
   StackKey icon;
   static final String[] TEMPLATES = new String[]{"fusion", "pedestals", "center_last", "redstone", "two_waves", "reset"};

   CustomFlowDraft() {
      this.reset();
   }

   void reset() {
      Arrays.fill(this.target, 0);
      Arrays.fill(this.slot, -1);
      Arrays.fill(this.wave, 0);
      Arrays.fill(this.fluidTarget, 0);
      this.waveDelay = 0;
      this.waitEmpty = false;
      this.maxWait = 0;
      this.resultFrom = 0;
      this.redstoneOut = 0;
      this.redstoneIn = 0;
      this.energy = 0;
      this.batch = 0;
      this.priority = 0;
      this.cycle = 0;
      this.name = "";
      this.icon = null;
   }

   CustomFlowDraft copy() {
      CustomFlowDraft var1 = new CustomFlowDraft();
      var1.set(this);
      return var1;
   }

   void set(CustomFlowDraft var1) {
      System.arraycopy(var1.target, 0, this.target, 0, this.target.length);
      System.arraycopy(var1.slot, 0, this.slot, 0, this.slot.length);
      System.arraycopy(var1.wave, 0, this.wave, 0, this.wave.length);
      System.arraycopy(var1.fluidTarget, 0, this.fluidTarget, 0, this.fluidTarget.length);
      this.waveDelay = var1.waveDelay;
      this.waitEmpty = var1.waitEmpty;
      this.maxWait = var1.maxWait;
      this.resultFrom = var1.resultFrom;
      this.redstoneOut = var1.redstoneOut;
      this.redstoneIn = var1.redstoneIn;
      this.energy = var1.energy;
      this.batch = var1.batch;
      this.priority = var1.priority;
      this.cycle = var1.cycle;
      this.name = var1.name;
      this.icon = var1.icon;
   }

   void resetRoutes() {
      Arrays.fill(this.target, 0);
      Arrays.fill(this.slot, -1);
      Arrays.fill(this.wave, 0);
      Arrays.fill(this.fluidTarget, 0);
   }

   void clearInput(int var1) {
      this.target[var1] = 0;
      this.slot[var1] = -1;
      this.wave[var1] = 0;
   }

   CustomRecipe.Route route(int var1) {
      return new CustomRecipe.Route(this.target[var1], this.slot[var1], this.wave[var1]);
   }

   void setRoute(int var1, CustomRecipe.Route var2) {
      this.target[var1] = var2.target();
      this.slot[var1] = var2.slot();
      this.wave[var1] = var2.wave();
   }

   void load(CustomRecipe.Options var1) {
      this.reset();

      for (int var2 = 0; var2 < 18; var2++) {
         this.setRoute(var2, var1.route(var2));
      }

      for (int var3 = 0; var3 < 2; var3++) {
         this.fluidTarget[var3] = var1.fluidTarget(var3);
      }

      this.waveDelay = var1.waveDelay();
      this.waitEmpty = var1.waitEmpty();
      this.maxWait = var1.maxWait();
      this.resultFrom = var1.resultFrom();
      this.redstoneOut = var1.redstoneOut();
      this.redstoneIn = var1.redstoneIn();
      this.energy = var1.energy();
      this.batch = var1.batch();
      this.priority = var1.priority();
      this.cycle = var1.cycle();
      this.name = var1.name();
      this.icon = var1.icon();
   }

   CustomRecipe.Options build(List<Integer> var1, List<Integer> var2) {
      ArrayList var3 = new ArrayList(var1.size());

      for (int var5 : var1) {
         var3.add(this.route(var5));
      }

      ArrayList var7 = new ArrayList(var2.size());

      for (int var6 : var2) {
         var7.add(this.fluidTarget[var6]);
      }

      return new CustomRecipe.Options(
         var3,
         var7,
         this.waveDelay,
         this.waitEmpty,
         this.maxWait,
         this.resultFrom,
         this.redstoneOut,
         this.redstoneIn,
         this.energy,
         this.batch,
         this.priority,
         this.cycle,
         this.name,
         this.icon
      );
   }

   boolean anySet(boolean[] var1) {
      for (int var2 = 0; var2 < 18; var2++) {
         if (var1[var2] && !this.route(var2).isDefault()) {
            return true;
         }
      }

      for (int var5 : this.fluidTarget) {
         if (var5 != 0) {
            return true;
         }
      }

      return this.waveDelay != 0
         || this.waitEmpty
         || this.maxWait != 0
         || this.resultFrom != 0
         || this.redstoneOut != 0
         || this.redstoneIn != 0
         || this.energy != 0
         || this.batch != 0
         || this.priority != 0
         || this.cycle != 0
         || !this.name.isEmpty()
         || this.icon != null;
   }

   @Override
   public String toString() {
      StringBuilder var1 = new StringBuilder("routes[");

      for (int var2 = 0; var2 < this.target.length; var2++) {
         if (!this.route(var2).isDefault()) {
            var1.append(var2).append('=').append(this.target[var2]).append('/').append(this.slot[var2]).append('/').append(this.wave[var2]).append(' ');
         }
      }

      return var1.append("] delay=")
         .append(this.waveDelay)
         .append(" empty=")
         .append(this.waitEmpty)
         .append(" timeout=")
         .append(this.maxWait)
         .append(" from=")
         .append(this.resultFrom)
         .append(" rsOut=")
         .append(this.redstoneOut)
         .append(" rsIn=")
         .append(this.redstoneIn)
         .append(" energy=")
         .append(this.energy)
         .append(" batch=")
         .append(this.batch)
         .append(" prio=")
         .append(this.priority)
         .append(" cycle=")
         .append(this.cycle)
         .append(" name=")
         .append(this.name)
         .toString();
   }

   void apply(String var1, boolean[] var2, int var3) {
      int var4 = -1;
      int var5 = -1;

      for (int var6 = 0; var6 < var2.length; var6++) {
         if (var2[var6]) {
            if (var4 < 0) {
               var4 = var6;
            }

            var5 = var6;
         }
      }

      switch (var1) {
         case "fusion":
            this.resetRoutes();

            for (int var13 = 0; var13 < var2.length; var13++) {
               if (var2[var13] && var13 != var4) {
                  this.target[var13] = -1;
               }
            }

            this.redstoneOut = 1;
            this.batch = 1;
            break;
         case "pedestals":
            this.resetRoutes();

            for (int var12 = 0; var12 < var2.length; var12++) {
               if (var2[var12] && var12 != var4) {
                  this.target[var12] = -1;
               }
            }

            this.batch = 1;
            break;
         case "center_last":
            this.resetRoutes();

            for (int var11 = 0; var11 < var2.length; var11++) {
               if (var2[var11] && var11 != var4) {
                  this.target[var11] = -1;
               }
            }

            if (var4 >= 0) {
               this.wave[var4] = 1;
            }

            this.waveDelay = 10;
            this.batch = 1;
            break;
         case "redstone":
            this.resetRoutes();
            this.redstoneOut = 2;
            this.batch = 1;
            break;
         case "two_waves":
            this.resetRoutes();
            if (var5 >= 0 && var5 != var4) {
               this.wave[var5] = 1;
            }

            this.waveDelay = 20;
            this.batch = 1;
            break;
         default:
            String var8 = this.name;
            StackKey var9 = this.icon;
            this.reset();
            this.name = var8;
            this.icon = var9;
      }
   }
}
