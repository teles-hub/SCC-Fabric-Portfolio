package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AutocraftNotices;
import de.scc.calculator.network.CraftStep;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of the compact 6-slot craft-job strip.
 *
 * <p>Only divergence: {@code update(TerminalBlockEntity)} became
 * {@code update(String report)}, because the port's {@code SccTerminalBlockEntity}
 * does not expose the original {@code jobReport()} text; the report is fed here
 * by the job-detail protocol.</p>
 */
public final class JobStrip {
   private static final int COLS = 3;
   private static final int ROWS = 2;
   private static final int CELL = 18;
   private static final int PAD = 2;
   private static final int CAP = 11;
   public static final int W = 58;
   public static final int H = 49;
   private static final int MAX = 6;
   private final List<JobStrip.Job> jobs = new ArrayList<>();
   private final Map<StackKey, Long> tracked = new LinkedHashMap<>();
   private final Set<StackKey> seen = new LinkedHashSet<>();
   private final Map<StackKey, Boolean> ended = new LinkedHashMap<>();
   private final Map<StackKey, String> endReason = new LinkedHashMap<>();
   private final Map<StackKey, Long> endCount = new LinkedHashMap<>();
   private final Set<StackKey> announced = new LinkedHashSet<>();
   private String lastReport = " ";
   private final Map<StackKey, String> etas = new LinkedHashMap<>();
   private int x;
   private int y;
   private static final JobStrip SHARED = new JobStrip();

   public static JobStrip shared() {
      return SHARED;
   }

   public void closed() {
      this.jobs.removeIf(var1 -> var1.finished() && this.seen.contains(var1.item()));
      this.seen.clear();
   }

   public void clear() {
      this.jobs.clear();
      this.tracked.clear();
      this.ended.clear();
      this.endReason.clear();
      this.endCount.clear();
      this.announced.clear();
      this.seen.clear();
      this.lastReport = " ";
   }

   public int size() {
      return this.jobs.size();
   }

   public boolean isEmpty() {
      return this.jobs.isEmpty() || this.hidden();
   }

   private boolean hidden() {
      boolean errors = false;

      for (JobStrip.Job job : this.jobs) {
         if (!job.finished() && !job.queued() && colorOf(job.state()) == SccGui.BAD) {
            errors = true;
            break;
         }
      }

      return !AutocraftNotices.strip(errors);
   }

   /**
    * Consumes the terminal job report. The grammar is unchanged; only the
    * source moved from {@code TerminalBlockEntity.jobReport()} to the caller.
    */
   public void update(@Nullable String var0) {
      String var2 = var0 == null ? "" : var0;
      if (!var2.equals(this.lastReport)) {
         this.lastReport = var2;
         ArrayList<JobStrip.Job> var3 = new ArrayList<>();

         for (JobStrip.Job var5 : this.jobs) {
            if (var5.finished()) {
               var3.add(var5);
            }
         }

         this.jobs.clear();
         this.etas.clear();
         this.ended.clear();
         this.endReason.clear();
         this.endCount.clear();
         StackKey var29 = null;
         long var30 = 0L;
         int var7 = 0;
         int var8 = 0;
         String var9 = "start";
         StackKey var10 = null;
         long var11 = 0L;
         long var13 = 0L;
         String var15 = "";
         String var16 = "";
         String var17 = "";
         ArrayList var18 = new ArrayList();
         boolean var19 = false;
         boolean var20 = false;

         for (String var24 : var2.split("\n")) {
            String[] var25 = var24.split("\\|", -1);
            if (var25.length != 0) {
               switch (var25[0]) {
                  case "job":
                     if (var19) {
                        if (!var20) {
                           this.add(var29, var30, var9, var7, var8, var10, var11, var13, var15, var18, var16);
                        }

                        if (var29 != null && !var17.isEmpty()) {
                           this.etas.put(var29, var17);
                        }

                        var17 = "";
                        var10 = null;
                        var11 = 0L;
                        var13 = 0L;
                        var15 = "";
                        var16 = "";
                        var18 = new ArrayList();
                     }

                     var19 = true;
                     if (var25.length >= 6) {
                        var29 = StackKey.decode(var25[1]);
                        var30 = parse(var25[2]);
                        var7 = (int)parse(var25[3]);
                        var8 = (int)parse(var25[4]);
                        var9 = var25[5];
                        var20 = var25.length > 13 && "1".equals(var25[13]);
                     }
                     break;
                  case "step":
                     if (var25.length >= 6) {
                        var10 = StackKey.decode(var25[1]);
                        var13 = parse(var25[3]);
                        var11 = parse(var25[4]);
                        var15 = shortId(var25[5]);
                     }
                     break;
                  case "why":
                     if (var25.length >= 2) {
                        var16 = var25[1];
                     }
                     break;
                  case "eta":
                     var17 = var24.substring(4);
                     break;
                  case "share":
                     if (var25.length >= 3 && var16.isEmpty()) {
                        var16 = Component.translatable("scc.gui.jobs.shared", new Object[]{var25[2], var25[1]}).getString();
                     }
                     break;
                  case "miss":
                     if (var25.length >= 4) {
                        StackKey var32 = StackKey.decode(var25[1]);
                        if (var32 != null) {
                           var18.add(new JobStrip.Miss(var32, parse(var25[2]), parse(var25[3])));
                        }
                     }
                     break;
                  case "end":
                     if (var25.length >= 4) {
                        StackKey var31 = StackKey.decode(var25[1]);
                        if (var31 != null && (var25.length <= 5 || !"1".equals(var25[5]))) {
                           this.ended.put(var31, "1".equals(var25[3]));
                           this.endReason.put(var31, var25.length >= 5 ? var25[4] : ("1".equals(var25[3]) ? "done" : "failed"));
                           this.endCount.put(var31, parse(var25[2]));
                           if (!"1".equals(var25[3])) {
                              var3.removeIf(var1x -> var1x.item() == var31);
                           }
                        }
                     }
                     break;
                  case "q":
                     if (var25.length >= 3 && (var25.length <= 7 || !"1".equals(var25[7]))) {
                        StackKey var28 = StackKey.decode(var25[1]);
                        if (var28 != null && this.jobs.size() < 6) {
                           this.jobs.add(new JobStrip.Job(var28, parse(var25[2]), "queued", 0, 0, null, 0L, 0L, "", List.of(), true, false));
                        }
                     }
               }
            }
         }

         if (var19) {
            if (!var20) {
               this.add(var29, var30, var9, var7, var8, var10, var11, var13, var15, var18, var16);
            }

            if (var29 != null && !var17.isEmpty()) {
               this.etas.put(var29, var17);
            }
         }

         this.markFinished(var3);
         this.jobs.addAll(var3);
         this.trim();
      }
   }

   private void trim() {
      while (this.jobs.size() > 6) {
         int var1 = -1;

         for (int var2 = 0; var2 < this.jobs.size(); var2++) {
            if (this.jobs.get(var2).finished()) {
               var1 = var2;
               break;
            }
         }

         if (var1 < 0) {
            for (int var3 = this.jobs.size() - 1; var3 >= 0; var3--) {
               if (this.jobs.get(var3).queued()) {
                  var1 = var3;
                  break;
               }
            }
         }

         this.jobs.remove(var1 < 0 ? this.jobs.size() - 1 : var1);
      }
   }

   private void markFinished(List<JobStrip.Job> var1) {
      LinkedHashSet var2 = new LinkedHashSet();
      LinkedHashMap<StackKey, Long> var3 = new LinkedHashMap<>();

      for (JobStrip.Job var5 : this.jobs) {
         var2.add(var5.item());
         var3.merge(var5.item(), var5.count(), Math::max);
      }

      for (Entry var9 : this.ended.entrySet()) {
         StackKey var6 = (StackKey)var9.getKey();
         if (var2.contains(var6)) {
            this.announced.remove(var6);
         } else if (!(Boolean)var9.getValue()) {
            var1.removeIf(var1x -> var1x.item() == var6);
            if (this.announced.add(var6)) {
               JobSounds.ended(false, this.endReason.get(var6));
            }
         } else if (this.announced.add(var6)) {
            JobSounds.ended(true, this.endReason.get(var6));
            var1.removeIf(var1x -> var1x.item() == var6);
            Long var7 = this.tracked.get(var6);
            if (var7 == null || var7 <= 0L) {
               var7 = this.endCount.get(var6);
            }

            var1.add(new JobStrip.Job(var6, var7 != null && var7 > 0L ? var7 : 1L, "done", 0, 0, null, 0L, 0L, "", List.of(), false, true));
         }
      }

      while (var1.size() > 6) {
         var1.remove(0);
      }

      this.tracked.clear();
      this.tracked.putAll(var3);
   }

   private void add(
      @Nullable StackKey var1,
      long var2,
      String var4,
      int var5,
      int var6,
      @Nullable StackKey var7,
      long var8,
      long var10,
      String var12,
      List<JobStrip.Miss> var13,
      String var14
   ) {
      if (var1 != null && this.jobs.size() < 6) {
         JobStrip.Job var15 = new JobStrip.Job(var1, var2, var4, var5, var6, var7, var8, var10, var12, List.copyOf(var13), false, false, var14);
         int var16 = 0;

         while (var16 < this.jobs.size() && !this.jobs.get(var16).queued()) {
            var16++;
         }

         this.jobs.add(var16, var15);
      }
   }

   public void render(GuiGraphics var1, Font var2, int var3, int var4, int var5, int var6) {
      this.x = var3;
      this.y = var4;
      if (!this.isEmpty()) {
         SccGui.panel(var1, var3, var4, 58, 49, SccGui.PANEL);
         String var7 = Component.translatable("scc.gui.jobs.strip.title").getString();
         var1.drawString(var2, var2.plainSubstrByWidth(var7, 54), var3 + 3, var4 + 2, SccGui.ACCENT, false);

         for (int var8 = 0; var8 < 6; var8++) {
            if (var8 < this.jobs.size() && this.jobs.get(var8).finished()) {
               this.seen.add(this.jobs.get(var8).item());
            }

            int var9 = this.cellX(var8);
            int var10 = this.cellY(var8);
            SccGui.slot(var1, var9, var10);
            if (var8 < this.jobs.size()) {
               JobStrip.Job var11 = this.jobs.get(var8);
               int var12 = colorOf(var11.state());
               ItemStack var13 = var11.item().display();
               var1.renderItem(var13, var9 + 1, var10 + 1);
               SccGui.count(var1, var2, var9, var10, SccGui.shortNumber(var11.count()));
               var1.pose().pushPose();
               var1.pose().translate(0.0F, 0.0F, 260.0F);
               if (this.over(var5, var6, var8)) {
                  var1.fill(var9 + 1, var10 + 1, var9 + 17, var10 + 17, SccGui.ITEM_VEIL);
               }

               var1.fill(var9 + 1, var10 + 1, var9 + 17, var10 + 2, var12);
               if (!var11.queued() && !var11.finished() && var11.crafts() > 0L) {
                  byte var14 = 16;
                  int var15 = (int)Math.max(0L, Math.min(var14, var14 * var11.done() / var11.crafts()));
                  var1.fill(var9 + 1, var10 + 15, var9 + 17, var10 + 17, SccGui.PLATE_BG);
                  if (var15 > 0) {
                     var1.fill(var9 + 1, var10 + 15, var9 + 1 + var15, var10 + 17, var12);
                  }
               } else if (var11.finished()) {
                  var1.fill(var9 + 1, var10 + 15, var9 + 17, var10 + 17, SccGui.PLATE_GOOD);
                  var1.fill(var9 + 1, var10 + 15, var9 + 17, var10 + 16, var12);
               }

               var1.pose().popPose();
            }
         }
      }
   }

   public boolean tooltip(GuiGraphics var1, Font var2, int var3, int var4) {
      if (this.isEmpty()) {
         return false;
      }

      for (int var5 = 0; var5 < this.jobs.size(); var5++) {
         if (this.over(var3, var4, var5)) {
            JobStrip.Job var6 = this.jobs.get(var5);
            ArrayList var7 = new ArrayList();
            var7.add(Component.literal(var6.count() + "x ").append(var6.item().display().getHoverName()));
            if (var6.finished()) {
               var7.add(Component.translatable("scc.gui.jobs.strip.done").withStyle(ChatFormatting.GREEN));
               var7.add(Component.translatable("scc.gui.jobs.strip.take").withStyle(ChatFormatting.AQUA));
               var7.add(Component.translatable("scc.gui.jobs.strip.dismiss").withStyle(ChatFormatting.DARK_GRAY));
               SccGui.tooltip(var1, var2, var7, var3, var4);
               return true;
            }

            if (var6.queued()) {
               var7.add(Component.translatable("scc.gui.jobs.waiting").withStyle(ChatFormatting.GRAY));
               SccGui.tooltip(var1, var2, var7, var3, var4);
               return true;
            }

            String var8 = Component.translatable("scc.msg.job.reason." + var6.state()).getString();
            var7.add(Component.translatable("scc.gui.jobs.progress", new Object[]{var6.step(), var6.steps(), var8}).withStyle(ChatFormatting.GRAY));
            String var9 = etaText(this.etas.get(var6.item()), var6.state(), var6.hint());
            if (var9 != null) {
               var7.add(Component.literal(var9).withStyle(ChatFormatting.YELLOW));
            }

            if (var6.stepItem() != null) {
               var7.add(
                  Component.translatable(
                        "scc.gui.jobs.step", new Object[]{var6.stepItem().display().getHoverName().getString(), var6.done(), var6.crafts(), var6.machine()}
                     )
                     .withStyle(ChatFormatting.AQUA)
               );
            }

            if (!var6.hint().isEmpty()) {
               var7.add(Component.literal(var6.hint()).withStyle(ChatFormatting.GOLD));
            }

            for (JobStrip.Miss var11 : var6.missing()) {
               var7.add(missingLine(var11.need(), var11.item(), var11.have()).withStyle(ChatFormatting.RED));
            }

            var7.add(Component.translatable("scc.gui.jobs.strip.tip").withStyle(ChatFormatting.DARK_GRAY));
            SccGui.tooltip(var1, var2, var7, var3, var4);
            return true;
         }
      }

      return false;
   }

   @Nullable
   private JobStrip.Job running() {
      for (JobStrip.Job var2 : this.jobs) {
         if (!var2.queued() && !var2.finished()) {
            return var2;
         }
      }

      return null;
   }

   @Nullable
   public StackKey stepIcon() {
      JobStrip.Job var1 = this.running();
      if (var1 == null) {
         return null;
      } else {
         return var1.stepItem() != null ? var1.stepItem() : var1.item();
      }
   }

   public int stepColor() {
      JobStrip.Job var1 = this.running();
      return var1 == null ? SccGui.MUTED : colorOf(var1.state());
   }

   @Nullable
   public String stepLine() {
      JobStrip.Job var1 = this.running();
      if (var1 == null) {
         return null;
      }

      StringBuilder var2 = new StringBuilder(96);
      var2.append(var1.step()).append('/').append(var1.steps()).append("  ");
      String var3 = etaText(this.etas.get(var1.item()), var1.state(), var1.hint());
      if (var3 != null && !"w".equals(etaKind(this.etas.get(var1.item())))) {
         var2.append(var3).append("  ");
      }

      if (var1.stepItem() != null) {
         var2.append(
            Component.translatable(
                  "scc.gui.jobs.step", new Object[]{var1.stepItem().display().getHoverName().getString(), var1.done(), var1.crafts(), var1.machine()}
               )
               .getString()
         );
      } else {
         var2.append(var1.count()).append("x ").append(var1.item().display().getHoverName().getString());
      }

      if (!var1.missing().isEmpty()) {
         JobStrip.Miss var4 = var1.missing().get(0);
         var2.append("  -  ").append(missingLine(var4.need(), var4.item(), var4.have()).getString());
         if (var1.missing().size() > 1) {
            var2.append(" +").append(var1.missing().size() - 1);
         }
      } else {
         var2.append("  -  ").append(Component.translatable("scc.msg.job.reason." + var1.state()).getString());
      }

      return var2.toString();
   }

   @Nullable
   public StackKey finishedAt(double var1, double var3) {
      if (this.isEmpty()) {
         return null;
      }

      for (int var5 = 0; var5 < this.jobs.size(); var5++) {
         if (this.over((int)var1, (int)var3, var5)) {
            JobStrip.Job var6 = this.jobs.get(var5);
            return var6.finished() ? var6.item() : null;
         }
      }

      return null;
   }

   public void dismiss(StackKey var1) {
      this.jobs.removeIf(var1x -> var1x.finished() && var1x.item() == var1);
   }

   public boolean mouseClicked(double var1, double var3) {
      if (this.isEmpty()) {
         return false;
      }

      for (int var5 = 0; var5 < this.jobs.size(); var5++) {
         if (this.over((int)var1, (int)var3, var5)) {
            return true;
         }
      }

      return false;
   }

   private int cellX(int var1) {
      return this.x + 2 + var1 % 3 * 18;
   }

   private int cellY(int var1) {
      return this.y + 11 + var1 / 3 * 18;
   }

   public boolean over(double var1, double var3) {
      return this.isEmpty() ? false : var1 >= this.x && var1 < this.x + 58 && var3 >= this.y && var3 < this.y + 49;
   }

   private boolean over(int var1, int var2, int var3) {
      if (var3 >= 6) {
         return false;
      }

      int var4 = this.cellX(var3);
      int var5 = this.cellY(var3);
      return var1 >= var4 && var1 < var4 + 18 && var2 >= var5 && var2 < var5 + 18;
   }

   private static int colorOf(String var0) {
      return switch (var0 == null ? "" : var0) {
         case "missing", "nomachine", "nocrafter" -> SccGui.BAD;
         case "waiting", "queued", "paused" -> SccGui.MUTED;
         case "done" -> SccGui.GOOD;
         default -> SccGui.WARN;
      };
   }

   static MutableComponent missingLine(long var0, StackKey var2, long var3) {
      String var5 = var2.display().getHoverName().getString();
      if (var3 == -2L) {
         return Component.translatable("scc.gui.jobs.missing.rs", new Object[]{var0, var5});
      } else {
         return var3 < 0L
            ? Component.translatable("scc.gui.jobs.missing.ae2", new Object[]{var0, var5})
            : Component.translatable("scc.gui.jobs.missing", new Object[]{var0, var5, var3});
      }
   }

   public static boolean etaTimed(@Nullable String var0) {
      String var1 = etaKind(var0);
      return !var1.isEmpty() && Character.isDigit(var1.charAt(0));
   }

   private static String etaKind(@Nullable String var0) {
      if (var0 != null && !var0.isEmpty()) {
         int var1 = var0.indexOf(124);
         return var1 < 0 ? var0 : var0.substring(0, var1);
      } else {
         return "";
      }
   }

   @Nullable
   public static String etaText(@Nullable String var0, @Nullable String var1, @Nullable String var2) {
      if (var0 != null && !var0.isEmpty()) {
         String var3 = etaKind(var0);
         if ("?".equals(var3)) {
            return Component.translatable("scc.gui.jobs.eta.estimating").getString();
         }

         if ("w".equals(var3)) {
            String var8 = var0.length() > 2 ? var0.substring(2) : "";
            String var5;
            if ("nopower".equals(var8)) {
               var5 = Component.translatable("scc.gui.jobs.eta.nopower").getString();
            } else if (var2 != null && !var2.isEmpty()) {
               var5 = var2;
            } else {
               var5 = Component.translatable("scc.msg.job.reason." + (var1 != null && !var1.isEmpty() ? var1 : "start")).getString();
            }

            return Component.translatable("scc.gui.jobs.eta.wait", new Object[]{var5}).getString();
         } else {
            long var4;
            try {
               var4 = Long.parseLong(var3.trim());
            } catch (NumberFormatException var7) {
               return null;
            }

            return var4 <= 0L
               ? Component.translatable("scc.gui.jobs.eta.soon").getString()
               : Component.translatable("scc.gui.jobs.eta", new Object[]{clock(var4)}).getString();
         }
      } else {
         return null;
      }
   }

   static String clock(long var0) {
      long var2 = var0 / 3600L;
      long var4 = var0 / 60L % 60L;
      long var6 = var0 % 60L;
      return var2 > 0L ? String.format(Locale.ROOT, "%d:%02d:%02d", var2, var4, var6) : String.format(Locale.ROOT, "%d:%02d", var4, var6);
   }

   private static String shortId(String var0) {
      if (CraftStep.AE2.toString().equals(var0)) {
         return "AE2";
      }

      if (CraftStep.RS.toString().equals(var0)) {
         return "RS";
      }

      int var1 = var0.indexOf(58);
      return var1 > 0 ? var0.substring(var1 + 1) : var0;
   }

   private static long parse(String var0) {
      try {
         return Long.parseLong(var0.trim());
      } catch (Exception var2) {
         return 0L;
      }
   }

   private record Job(
      StackKey item,
      long count,
      String state,
      int step,
      int steps,
      @Nullable StackKey stepItem,
      long done,
      long crafts,
      String machine,
      List<JobStrip.Miss> missing,
      boolean queued,
      boolean finished,
      String hint
   ) {
      Job(
         StackKey var1,
         long var2,
         String var4,
         int var5,
         int var6,
         @Nullable StackKey var7,
         long var8,
         long var10,
         String var12,
         List<JobStrip.Miss> var13,
         boolean var14,
         boolean var15
      ) {
         this(var1, var2, var4, var5, var6, var7, var8, var10, var12, var13, var14, var15, "");
      }
   }

   private record Miss(StackKey item, long need, long have) {
   }
}
