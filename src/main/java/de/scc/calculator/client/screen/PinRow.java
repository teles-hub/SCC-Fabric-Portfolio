package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.PinStore;
import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccTerminalBlockEntity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of the original {@code PinRow}.
 *
 * <p>Fabric adaptation: the original read {@code TerminalBlockEntity.jobReport()};
 * this port derives the same report lines from {@link SccTerminalBlockEntity#craftJobs()}.
 * The {@code step} line carries the queue's per-step crafts/done counters
 * ({@link SccCraftJobQueue.Job#doneAt(int)}, {@link SccCraftJobQueue.Job#perRun(int)}),
 * so the progress bar keeps the original within-step fraction.</p>
 */
public final class PinRow {
   public static final int COLS = 9;
   private int cols = 9;
   public static final int CELL = 18;
   private static final long HOLD_MILLIS = 60000L;
   private final List<PinRow.Pin> auto = new ArrayList<>();
   private final List<StackKey> manual = new ArrayList<>();
   private final List<PinRow.Pin> view = new ArrayList<>();
   private final Set<StackKey> announced = new LinkedHashSet<>();
   private final Set<StackKey> dismissed = new LinkedHashSet<>();
   private String lastReport = " ";
   @Nullable
   private List<String> manualSource;
   private int manualHash = -1;
   private int x;
   private int y;
   @Nullable
   private PinRow.Pin tipFor;
   private long tipSig = Long.MIN_VALUE;
   private List<Component> tipLines = List.of();

   public void cols(int var1) {
      this.cols = Math.max(1, var1);
   }

   public boolean isEmpty() {
      return this.view.isEmpty();
   }

   public int size() {
      return this.view.size();
   }

   public void update(@Nullable SccTerminalBlockEntity var1) {
      long var2 = Util.getMillis();
      boolean var4 = this.expire(var2);
      String var5 = var1 == null ? "" : report(var1);
      if (var5 == null) {
         var5 = "";
      }

      if (!var5.equals(this.lastReport)) {
         this.lastReport = var5;
         this.readReport(var5, var2);
         var4 = true;
      }

      List<String> var6 = PinStore.get().pinned;
      int var7 = var6.hashCode();
      if (var6 != this.manualSource || var7 != this.manualHash) {
         this.manualSource = var6;
         this.manualHash = var7;
         this.manual.clear();

         for (String var9 : var6) {
            StackKey var10 = StackKey.decode(var9);
            if (var10 != null && !this.manual.contains(var10)) {
               this.manual.add(var10);
            }
         }

         var4 = true;
      }

      if (var4) {
         this.rebuildView();
      }
   }

   private boolean expire(long var1) {
      boolean var3 = false;

      for (int var4 = this.auto.size() - 1; var4 >= 0; var4--) {
         PinRow.Pin var5 = this.auto.get(var4);
         if (var5.finished && var1 - var5.finishedAt >= 60000L) {
            this.auto.remove(var4);
            var3 = true;
         }
      }

      return var3;
   }

   /**
    * Rebuilds the original {@code jobReport()} grammar from the port's craft queue:
    * active jobs, queued jobs and finished jobs.
    */
   private static String report(SccTerminalBlockEntity var0) {
      SccCraftJobQueue var1 = var0.craftJobs();
      if (var1 == null) {
         return "";
      }

      List<SccCraftJobQueue.Job> var2 = var1.jobs();
      StringBuilder var3 = new StringBuilder(256);

      for (SccCraftJobQueue.Job var5 : var2) {
         SccCraftJobQueue.Status var6 = status(var5);
         if ((var6 == SccCraftJobQueue.Status.COMPLETED
               || var6 == SccCraftJobQueue.Status.CANCELLED
               || var6 == SccCraftJobQueue.Status.FAILED)
               && StackKey.decode(var5.targetKey()) != null) {
            var3.append("end|")
               .append(var5.targetKey())
               .append('|')
               .append(var5.amount())
               .append('|')
               .append(var6 == SccCraftJobQueue.Status.COMPLETED ? 1 : 0)
               .append('\n');
         }
      }

      for (SccCraftJobQueue.Job var8 : var2) {
         SccCraftJobQueue.Status var9 = status(var8);
         if ((var9 == SccCraftJobQueue.Status.WAITING_FOR_MATERIALS
               || var9 == SccCraftJobQueue.Status.WAITING_FOR_MACHINE
               || var9 == SccCraftJobQueue.Status.RUNNING)
               && StackKey.decode(var8.targetKey()) != null) {
            var3.append("job|")
               .append(var8.targetKey())
               .append('|')
               .append(var8.amount())
               .append('|')
               .append(Math.min(var8.completedSteps() + 1, var8.stepCount()))
               .append('|')
               .append(var8.stepCount())
               .append('|')
               .append(reason(var9))
               .append('\n');
            int var12 = var8.completedSteps();
            if (var12 >= 0 && var12 < var8.plannedSteps().size()) {
               SccCraftJobQueue.PlannedStep var13 = var8.plannedSteps().get(var12);
               var3.append("step|")
                  .append(var13.outputKey())
                  .append('|')
                  .append(var8.perRun(var12))
                  .append('|')
                  .append(var13.crafts())
                  .append('|')
                  .append(var8.doneAt(var12))
                  .append('|')
                  .append(var13.recipeType())
                  .append('\n');
            }
         }
      }

      for (SccCraftJobQueue.Job var10 : var2) {
         SccCraftJobQueue.Status var11 = status(var10);
         if ((var11 == SccCraftJobQueue.Status.PLANNED || var11 == SccCraftJobQueue.Status.READY)
               && StackKey.decode(var10.targetKey()) != null) {
            var3.append("q|").append(var10.targetKey()).append('|').append(var10.amount()).append('\n');
         }
      }

      return var3.toString();
   }

   private static SccCraftJobQueue.Status status(SccCraftJobQueue.Job var0) {
      SccCraftJobQueue.Status var1 = SccCraftJobQueue.Status.from(var0.status());
      return var1 == null ? SccCraftJobQueue.Status.FAILED : var1;
   }

   private static String reason(SccCraftJobQueue.Status var0) {
      return switch (var0) {
         case WAITING_FOR_MATERIALS -> "missing";
         case WAITING_FOR_MACHINE -> "locked";
         default -> "processing";
      };
   }

   private void readReport(String var1, long var2) {
      ArrayList<PinRow.Pin> var4 = new ArrayList<>(this.auto.size());

      for (PinRow.Pin var6 : this.auto) {
         if (var6.finished) {
            var4.add(var6);
         }
      }

      this.auto.clear();
      LinkedHashSet<StackKey> var17 = new LinkedHashSet<>();
      PinRow.Pin var18 = null;

      for (String var10 : var1.split("\n")) {
         String[] var11 = var10.split("\\|", -1);
         if (var11.length != 0) {
            switch (var11[0]) {
               case "job":
                  var18 = null;
                  if (var11.length >= 6) {
                     StackKey var20 = StackKey.decode(var11[1]);
                     if (var20 != null) {
                        var17.add(var20);
                        this.announced.remove(var20);
                        var4.removeIf(var1x -> var1x.item == var20);
                        if (!this.dismissed.contains(var20)) {
                           PinRow.Pin var22 = new PinRow.Pin(var20);
                           var22.running = true;
                           var22.want = parse(var11[2]);
                           var22.step = (int)parse(var11[3]);
                           var22.steps = (int)parse(var11[4]);
                           var22.state = var11[5];
                           this.auto.add(var22);
                           var18 = var22;
                        }
                     }
                  }
                  break;
               case "step":
                  if (var18 != null && var11.length >= 6) {
                     var18.crafts = parse(var11[3]);
                     var18.done = parse(var11[4]);
                  }
                  break;
               case "q":
                  if (var11.length >= 3) {
                     StackKey var19 = StackKey.decode(var11[1]);
                     if (var19 != null) {
                        var17.add(var19);
                        this.announced.remove(var19);
                        if (!this.dismissed.contains(var19)) {
                           PinRow.Pin var21 = new PinRow.Pin(var19);
                           var21.queued = true;
                           var21.state = "queued";
                           var21.want = parse(var11[2]);
                           this.auto.add(var21);
                        }
                     }
                  }
                  break;
               case "end":
                  if (var11.length >= 4) {
                     StackKey var14 = StackKey.decode(var11[1]);
                     if (var14 != null) {
                        var17.add(var14);
                        boolean var15 = "1".equals(var11[3]);
                        if (!var15) {
                           var4.removeIf(var1x -> var1x.item == var14);
                           this.announced.add(var14);
                        } else if (this.announced.add(var14) && !this.dismissed.contains(var14)) {
                           var4.removeIf(var1x -> var1x.item == var14);
                           PinRow.Pin var16 = new PinRow.Pin(var14);
                           var16.finished = true;
                           var16.state = "done";
                           var16.want = parse(var11[2]);
                           var16.finishedAt = var2;
                           var4.add(var16);
                        }
                     }
                  }
            }
         }
      }

      this.dismissed.retainAll(var17);
      this.auto.sort((var0, var1x) -> Boolean.compare(var0.queued, var1x.queued));
      this.auto.addAll(var4);
   }

   private void rebuildView() {
      this.view.clear();

      for (PinRow.Pin var2 : this.auto) {
         var2.manual = false;
         if (this.view.size() < this.cols) {
            this.view.add(var2);
         }
      }

      for (StackKey var6 : this.manual) {
         PinRow.Pin var3 = this.find(var6);
         if (var3 != null) {
            var3.manual = true;
         } else {
            if (this.view.size() >= this.cols) {
               break;
            }

            PinRow.Pin var4 = new PinRow.Pin(var6);
            var4.manual = true;
            this.view.add(var4);
         }
      }
   }

   @Nullable
   private PinRow.Pin find(StackKey var1) {
      for (PinRow.Pin var3 : this.view) {
         if (var3.item == var1) {
            return var3;
         }
      }

      return null;
   }

   public void render(GuiGraphics var1, Font var2, int var3, int var4, int var5, int var6, Map<StackKey, Long> var7) {
      this.x = var3;
      this.y = var4;
      if (!this.view.isEmpty()) {
         for (int var8 = 0; var8 < this.cols; var8++) {
            SccGui.slot(var1, var3 + var8 * 18, var4);
         }

         for (int var17 = 0; var17 < this.view.size(); var17++) {
            PinRow.Pin var9 = this.view.get(var17);
            int var10 = var3 + var17 * 18;
            boolean var11 = var9.running || var9.queued || var9.finished;
            long var12 = var7.getOrDefault(var9.item, 0L);
            ItemStack var14 = var9.item.display();
            if (!var11 && var12 <= 0L) {
               var1.setColor(1.0F, 1.0F, 1.0F, 0.45F);
               var1.renderItem(var14, var10 + 1, var4 + 1);
               var1.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            } else {
               var1.renderItem(var14, var10 + 1, var4 + 1);
            }

            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 260.0F);
            if (this.over(var5, var6, var17)) {
               var1.fill(var10 + 1, var4 + 1, var10 + 17, var4 + 17, SccGui.ITEM_VEIL);
            }

            int var15 = var9.manual && !var9.running && !var9.queued && !var9.finished ? SccGui.ACCENT : colorOf(var9.state);
            var1.fill(var10 + 1, var4 + 1, var10 + 17, var4 + 2, var15);
            if (var9.manual && (var9.running || var9.queued || var9.finished)) {
               var1.fill(var10 + 1, var4 + 1, var10 + 5, var4 + 2, SccGui.ACCENT);
            }

            if (var9.running) {
               int var16 = (int)(16.0F * progress(var9));
               var1.fill(var10 + 1, var4 + 15, var10 + 17, var4 + 17, SccGui.PLATE_BG);
               if (var16 > 0) {
                  var1.fill(var10 + 1, var4 + 15, var10 + 1 + var16, var4 + 17, var15);
               }
            } else if (var9.finished) {
               var1.fill(var10 + 1, var4 + 15, var10 + 17, var4 + 17, SccGui.PLATE_GOOD);
               var1.fill(var10 + 1, var4 + 15, var10 + 17, var4 + 16, SccGui.GOOD);
            }

            var1.pose().popPose();
            SccGui.count(var1, var2, var10, var4, countText(var9, var12, var11));
         }

         var1.pose().pushPose();
         var1.pose().translate(0.0F, 0.0F, 260.0F);
         var1.fill(var3, var4 + 18 - 1, var3 + this.cols * 18, var4 + 18, SccGui.WELL_HI);
         var1.pose().popPose();
      }
   }

   private static String countText(PinRow.Pin var0, long var1, boolean var3) {
      if (var1 == var0.countValue) {
         return var0.countText;
      }

      var0.countValue = var1;
      var0.countText = !var3 && var1 <= 1L ? "" : SccGui.shortNumber(var1);
      return var0.countText;
   }

   private static float progress(PinRow.Pin var0) {
      if (var0.steps <= 0) {
         return 0.0F;
      }

      float var1 = Math.max(0, var0.step - 1);
      float var2 = var0.crafts > 0L ? Math.min(1.0F, (float)var0.done / (float)var0.crafts) : 0.0F;
      return Math.max(0.0F, Math.min(1.0F, (var1 + var2) / var0.steps));
   }

   public boolean tooltip(GuiGraphics var1, Font var2, int var3, int var4, Map<StackKey, Long> var5) {
      int var6 = this.at(var3, var4);
      if (var6 < 0) {
         return false;
      }

      PinRow.Pin var7 = this.view.get(var6);
      long var8 = var5.getOrDefault(var7.item, 0L);
      long var10 = signature(var7, var8);
      if (var7 != this.tipFor || var10 != this.tipSig) {
         this.tipFor = var7;
         this.tipSig = var10;
         this.tipLines = buildTip(var7, var8);
      }

      SccGui.tooltip(var1, var2, this.tipLines, var3, var4);
      return true;
   }

   private static long signature(PinRow.Pin var0, long var1) {
      long var3 = var1;
      var3 = var3 * 31L + var0.step;
      var3 = var3 * 31L + var0.steps;
      var3 = var3 * 31L + var0.done;
      var3 = var3 * 31L + var0.crafts;
      var3 = var3 * 31L + var0.want;
      var3 = var3 * 31L + var0.state.hashCode();
      var3 = var3 * 31L + (var0.manual ? 1 : 0);
      return var3 * 31L + (var0.running ? 2 : 0) + (var0.queued ? 4 : 0) + (var0.finished ? 8 : 0);
   }

   private static List<Component> buildTip(PinRow.Pin var0, long var1) {
      ArrayList<Component> var3 = new ArrayList<>(8);
      var3.add(var0.item.display().getHoverName());
      if (var0.running) {
         String var4 = Component.translatable("scc.msg.job.reason." + (var0.state.isBlank() ? "start" : var0.state)).getString();
         var3.add(Component.translatable("scc.gui.pin.job", new Object[]{var0.step, var0.steps, var4}).withStyle(ChatFormatting.GRAY));
         if (var0.crafts > 0L) {
            var3.add(Component.translatable("scc.gui.pin.runs", new Object[]{var0.done, var0.crafts}).withStyle(ChatFormatting.AQUA));
         }

         var3.add(Component.translatable("scc.gui.pin.percent", new Object[]{(int)(progress(var0) * 100.0F)}).withStyle(ChatFormatting.DARK_GRAY));
      } else if (var0.queued) {
         var3.add(Component.translatable("scc.gui.pin.queued").withStyle(ChatFormatting.GRAY));
      } else if (var0.finished) {
         var3.add(Component.translatable("scc.gui.pin.finished").withStyle(ChatFormatting.GREEN));
      }

      var3.add(Component.translatable("scc.gui.pin.stock", new Object[]{SccGui.num(var1)}).withStyle(ChatFormatting.GRAY));
      if (var0.running || var0.queued || var0.finished) {
         var3.add(Component.translatable("scc.gui.pin.ordered", new Object[]{SccGui.num(var0.want)}).withStyle(ChatFormatting.DARK_GRAY));
      }

      var3.add(Component.empty());
      var3.add(Component.translatable(var1 > 0L ? "scc.gui.pin.take" : "scc.gui.pin.order").withStyle(ChatFormatting.AQUA));
      if (var0.manual) {
         var3.add(Component.translatable("scc.gui.pin.unpin").withStyle(ChatFormatting.DARK_GRAY));
      } else {
         var3.add(Component.translatable("scc.gui.pin.dismiss").withStyle(ChatFormatting.DARK_GRAY));
         var3.add(Component.translatable("scc.gui.pin.keep").withStyle(ChatFormatting.DARK_GRAY));
      }

      return List.copyOf(var3);
   }

   public int at(double var1, double var3) {
      for (int var5 = 0; var5 < this.view.size(); var5++) {
         if (this.over((int)var1, (int)var3, var5)) {
            return var5;
         }
      }

      return -1;
   }

   @Nullable
   public StackKey itemAt(int var1) {
      return var1 >= 0 && var1 < this.view.size() ? this.view.get(var1).item : null;
   }

   public void release(int var1) {
      StackKey var2 = this.itemAt(var1);
      if (var2 != null) {
         PinRow.Pin var3 = this.view.get(var1);
         if (var3.manual) {
            PinStore.get().remove(var2.encode());
            var3.manual = false;
         }

         if (var3.running || var3.queued || var3.finished) {
            this.dismissed.add(var2);
            this.auto.removeIf(var1x -> var1x.item == var2);
         }

         this.rebuildView();
      }
   }

   public boolean toggle(StackKey var1) {
      if (var1 == null) {
         return false;
      }

      boolean var2 = PinStore.get().toggle(var1.encode());
      if (var2) {
         this.dismissed.remove(var1);
      }

      return var2;
   }

   public boolean isPinned(StackKey var1) {
      return var1 != null && PinStore.get().contains(var1.encode());
   }

   private boolean over(int var1, int var2, int var3) {
      int var4 = this.x + var3 * 18;
      return var1 >= var4 && var1 < var4 + 18 && var2 >= this.y && var2 < this.y + 18;
   }

   private static int colorOf(String var0) {
      return switch (var0 == null ? "" : var0) {
         case "missing", "nomachine", "nocrafter", "locked", "machinefull", "noaccess", "nofuel", "nocpu" -> SccGui.BAD;
         case "waiting", "queued", "redstonewait", "flowwait" -> SccGui.MUTED;
         case "done" -> SccGui.GOOD;
         default -> SccGui.WARN;
      };
   }

   private static long parse(String var0) {
      try {
         return Long.parseLong(var0.trim());
      } catch (Exception var2) {
         return 0L;
      }
   }

   private static final class Pin {
      final StackKey item;
      boolean manual;
      boolean running;
      boolean queued;
      boolean finished;
      String state = "";
      int step;
      int steps;
      long want;
      long done;
      long crafts;
      long finishedAt;
      long countValue = Long.MIN_VALUE;
      String countText = "";

      Pin(StackKey var1) {
         this.item = var1;
      }
   }
}
