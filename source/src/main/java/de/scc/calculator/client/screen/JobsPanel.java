package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.LocateOverlay;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.network.ChiselCalculatorBlockEntity;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.SccCalculationCrafterBlockEntity;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccNetworkScanner;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.payload.JobDetailPayload;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of the SCC job panel (list + detail views).
 *
 * <p>The panel exchanges the original {@code JobDetailPayload} through
 * {@link #setSender(Consumer)} and {@link #receive(JobDetailPayload)}. The
 * serverbound answer lives in {@code JobDetails}; the clientbound receiver is
 * registered in {@code PlatformNetworkClient}.</p>
 *
 * <p>Further divergences forced by the current port infrastructure:</p>
 * <ul>
 *   <li>Marking a machine restores the world marker through
 *       {@link LocateOverlay#mark} and closes the panel through
 *       {@link LocateOverlay#closeAll}, like the original.</li>
 *   <li>{@code JobBoardScreen} is ported, so the {@code op == 9} branch opens it
 *       exactly like the original.</li>
 *   <li>{@code TerminalBlockEntity}'s synced {@code jobReport()} does not
 *       exist on {@code SccTerminalBlockEntity}, so {@code refresh} only keeps
 *       the polling and local-network parts.</li>
 *   <li>The network notes read {@link SccNetworkView} instead of the original
 *       {@code NetworkView}; the calculation-crafter note uses the fields the
 *       Fabric block entity actually exposes and the terminal-fill note reads
 *       the open terminal screen's bounded snapshot, which carries the same
 *       occupancy values as the original block entity getters.</li>
 *   <li>The sound button keeps a session-local toggle: the minimal port
 *       {@code SccConfig} has no {@code jobSound} entries to persist.</li>
 * </ul>
 */
public final class JobsPanel {
   private static final int MIN_W = 300;
   private static final int MAX_W = 430;
   private static final int MIN_H = 210;
   private static final int MAX_H = 320;
   private static final int TOP = 40;
   private static final int BOTTOM = 26;
   private static final int ROW_H = 38;
   private static final int NOTE_H = 24;
   private static final int ROW_BTN = 12;
   private static final long POLL_MS = 1000L;
   private static final long LOCAL_MS = 500L;
   private static final int PAUSED = -7362328;
   @Nullable
   private static JobsPanel active;
   private final List<JobsPanel.Job> jobs = new ArrayList<>();
   private final Map<Long, Integer> turnWait = new HashMap<>();
   private final List<JobsPanel.Job> shown = new ArrayList<>();
   private final List<JobsPanel.Note> notes = new ArrayList<>();
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<SccButton> detailButtons = new ArrayList<>();
   private final List<JobsPanel.Hit> hits = new ArrayList<>();
   private final List<JobsPanel.Hit> links = new ArrayList<>();
   private static final int BRANCH_INDENT = 12;
   @Nullable
   private JobsPanel.Detail detail;
   private boolean open;
   private int x;
   private int y;
   private int w = 300;
   private int h = 210;
   private int scroll;
   private int detailScroll;
   private int detailHeight;
   private static int sort;
   private static boolean onlyWaiting;
   private long detailId;
   private int via = 0;
   private BlockPos pos = BlockPos.ZERO;
   private int hash;
   private long askedAt;
   private long localAt;
   private static boolean soundOn = true;
   @Nullable
   private static Consumer<JobDetailPayload> sender;
   private String titleText = "";
   private int speedPercent;
   @Nullable
   private Runnable onStop;
   @Nullable
   private Runnable onClose;
   @Nullable
   private IntConsumer onAction;
   private boolean archived;

   public void setActionSink(IntConsumer var1) {
      this.onAction = var1;
   }

   /** Host hook for the job-detail payload; null keeps the panel read-only. */
   public static void setSender(@Nullable Consumer<JobDetailPayload> var0) {
      sender = var0;
   }

   public void setSpeedPercent(int var1) {
      this.speedPercent = Math.max(0, var1);
   }

   public void setSource(int var1, BlockPos var2) {
      this.via = var1;
      this.pos = var2.immutable();
   }

   public void setOnClose(@Nullable Runnable var1) {
      this.onClose = var1;
   }

   public boolean isOpen() {
      return this.open;
   }

   public void open(int var1, int var2, @Nullable Runnable var3) {
      Minecraft var4 = Minecraft.getInstance();
      int var5 = var4.getWindow().getGuiScaledWidth();
      int var6 = var4.getWindow().getGuiScaledHeight();
      this.w = Math.max(Math.min(300, var5 - 8), Math.min(430, var5 - 40));
      this.h = Math.max(Math.min(210, var6 - 8), Math.min(320, var6 - 30));
      this.open = true;
      this.scroll = 0;
      this.detail = null;
      this.detailId = 0L;
      this.onStop = var3;
      this.x = var1 - this.w / 2;
      this.y = var2 - this.h / 2;
      this.hash = 0;
      this.askedAt = 0L;
      this.localAt = 0L;
      this.archived = false;
      this.titleText = Component.translatable("scc.gui.jobs.title").getString();
      active = this;
      this.buildButtons();
   }

   public void close() {
      this.open = false;
      this.jobs.clear();
      this.shown.clear();
      this.notes.clear();
      this.detail = null;
      this.detailId = 0L;
      if (active == this) {
         active = null;
      }

      if (this.onClose != null) {
         this.onClose.run();
      }
   }

   /** Drops the retained panel on disconnect without running its close callback. */
   public static void reset() {
      if (active != null) {
         active.open = false;
         active = null;
      }
   }

   private static String tr(String var0, Object... var1) {
      return Component.translatable(var0, var1).getString();
   }

   private void buildButtons() {
      this.buttons.clear();
      int var1 = this.y + this.h - 22;
      if (this.onStop != null) {
         this.buttons.add(new SccButton(tr("scc.gui.jobs.stop"), () -> {
            this.onStop.run();
            this.jobs.clear();
            this.rebuildShown();
            this.scroll = 0;
            this.askedAt = 0L;
         }).bounds(this.x + 8, var1, 110, 16).icon("stop").tooltip(tr("scc.gui.crafting_terminal.stop.tip")));
      }

      SccButton var2 = new SccButton(tr("scc.gui.jobs.sound"), () -> {
         soundOn = !soundOn;
         if (soundOn) {
            SccSoundGate.ui(SccSounds.JOB_DONE, 1.0F, 1.0F);
         }

         this.buildButtons();
      }).bounds(this.x + (this.onStop != null ? 124 : 8), var1, 60, 16).icon("sound").tooltip(tr("scc.gui.jobs.sound.tip"));
      var2.toggled(soundOn);
      this.buttons.add(var2);
      this.buttons.add(new SccButton(tr("scc.analysis.close"), this::close).bounds(this.x + this.w - 78, var1, 70, 16).icon("close"));
      String[] var3 = new String[]{"scc.gui.jobs.sort.new", "scc.gui.jobs.sort.old", "scc.gui.jobs.sort.state"};
      this.buttons.add(new SccButton(tr(var3[sort]), () -> {
         sort = (sort + 1) % 3;
         this.rebuildShown();
         this.buildButtons();
      }).bounds(this.x + 8, this.y + 19, 92, 14).icon("sort_name").tooltip(tr("scc.gui.jobs.sort.tip")));
      SccButton var4 = new SccButton(tr("scc.gui.jobs.filter"), () -> {
         onlyWaiting = !onlyWaiting;
         this.scroll = 0;
         this.rebuildShown();
         this.buildButtons();
      }).bounds(this.x + 104, this.y + 19, 98, 14).icon("clock").tooltip(tr("scc.gui.jobs.filter.tip"));
      var4.toggled(onlyWaiting);
      this.buttons.add(var4);
      this.buildDetailButtons();
   }

   private void buildDetailButtons() {
      this.detailButtons.clear();
      this.detailButtons
         .add(
            new SccButton(tr("scc.gui.jobs.back"), this::back).bounds(this.x + 8, this.y + 19, 60, 14).icon("arrow_left").tooltip(tr("scc.gui.jobs.back.tip"))
         );
      JobsPanel.Job var1 = this.jobById(this.detailId);
      boolean var2 = var1 != null && var1.paused();
      if (var1 != null) {
         this.detailButtons
            .add(
               new SccButton(tr(var2 ? "scc.gui.jobs.resume" : "scc.gui.jobs.pause"), () -> this.act(this.detailId, 2))
                  .bounds(this.x + this.w - 168, this.y + 19, 80, 14)
                  .icon(var2 ? "play" : "clock")
                  .tooltip(tr(var2 ? "scc.gui.jobs.resume.tip" : "scc.gui.jobs.pause.tip"))
            );
         this.detailButtons.add(new SccButton(tr("scc.gui.jobs.cancel"), () -> {
            this.act(this.detailId, 1);
            this.back();
         }).bounds(this.x + this.w - 84, this.y + 19, 76, 14).icon("close").tooltip(tr("scc.gui.jobs.cancel.tip")));
      }
   }

   public void showFinished(long var1) {
      this.archived = true;
      this.openDetail(var1);
   }

   private static float finishedShare(JobsPanel.Detail var0) {
      if ("done".equals(var0.state)) {
         return 1.0F;
      }

      if (var0.rows.isEmpty()) {
         return 0.0F;
      }

      int var1 = 0;

      for (JobsPanel.DStep var3 : var0.rows) {
         if (var3.st() == 'd') {
            var1++;
         }
      }

      return (float)var1 / var0.rows.size();
   }

   private void back() {
      if (this.archived) {
         this.close();
      } else {
         this.detail = null;
         this.detailId = 0L;
         this.detailScroll = 0;
         this.hash = 0;
         this.askedAt = 0L;
         this.buildDetailButtons();
      }
   }

   public void showJob(long var1) {
      if (this.open && var1 != 0L) {
         this.openDetail(var1);
      }
   }

   private void openDetail(long var1) {
      this.detailId = var1;
      this.detail = null;
      this.detailScroll = 0;
      this.hash = 0;
      this.askedAt = 0L;
      this.buildDetailButtons();
      this.ask(0, 0L);
   }

   private void ask(int var1, long var2) {
      this.askedAt = Util.getMillis();
      if (sender != null) {
         sender.accept(JobDetailPayload.ask(this.pos, this.via, var1 == 0 ? this.detailId : var2, var1, var1 == 0 ? this.hash : 0));
      }
   }

   private void act(long var1, int var3) {
      if (var1 != 0L) {
         this.ask(var3, var1);
      }
   }

   public static void receive(JobDetailPayload message) {
      if (message.op() == JobDetailPayload.OP_OPEN) {
         JobBoardScreen.open(message);
         return;
      }
      JobsPanel panel = active;
      if (panel != null && panel.open && panel.via == message.via() && panel.pos.equals(message.pos())) {
         panel.accept(message);
      }
   }

   void accept(JobDetailPayload var1) {
      this.hash = var1.hash();
      this.readOverview(var1.overview());
      if (this.detailId != 0L && var1.job() == this.detailId && !var1.detail().isEmpty()) {
         this.readDetail(var1.detail());
      }

      this.buildDetailButtons();
   }

   public void refresh(@Nullable Level var1, @Nullable BlockPos var2) {
      if (this.open) {
         long var4 = Util.getMillis();
         if (var2 != null && this.via == 0) {
            this.pos = var2.immutable();
         }

         if (var4 - this.askedAt >= 1000L) {
            this.ask(0, 0L);
         }

         if (var1 != null && var2 != null && var4 - this.localAt >= 500L) {
            this.localAt = var4;
            this.readLocal(var1, var2);
         }
      }
   }

   private void readLocal(Level var1, BlockPos var2) {
      this.notes.clear();
      if (var1.getBlockEntity(var2) instanceof SccNetworkBlockEntity) {
         // Reuse the terminal screen's single client view instead of scanning
         // the whole network again on the render thread.
         if (!(Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen)
               || !var2.equals(screen.terminalPos())) {
            return;
         }
         SccNetworkView var3 = screen.clientNetwork();
         if (var3 == null) {
            return;
         }

         for (SccNetworkView.MachineEndpoint var5 : var3.machines()) {
            if (var1.getBlockEntity(var5.position()) instanceof SccCalculationCrafterBlockEntity var6
               && var6.remainingTicks() > 0L
               && this.jobs.isEmpty()) {
               this.notes
                  .add(
                     new JobsPanel.Note(
                        null,
                        tr("scc.gui.jobs.crafter", tr("block.scc.calculation_crafter"), var6.remainingTicks()),
                        posText(var5.position()),
                        SccGui.WARN
                     )
                  );
            }
         }

         for (SccNetworkView.MachineEndpoint var12 : var3.machines()) {
            if (var1.getBlockEntity(var12.position()) instanceof ProcessingCalculatorBlockEntity var13
               && !(var13 instanceof ChiselCalculatorBlockEntity)
               && var13.hasMachine()
               && !var13.hasInventory()) {
               this.notes
                  .add(new JobsPanel.Note(null, tr("scc.gui.jobs.badmachine", blockName(var13.machineName())), posText(var13.getBlockPos()), SccGui.WARN));
            }
         }
         // The original read TerminalBlockEntity.storageFill(); the Fabric terminal
         // entity does not sync occupancy, so use the open screen's bounded snapshot.
         if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> var14
               && var14.snapshot != null && var3.terminals().contains(var14.terminalPos())) {
            float var15 = var14.snapshot.storageFill();
            if (var15 >= 0.9F) {
               this.notes
                  .add(
                     new JobsPanel.Note(
                        null,
                        tr("scc.gui.terminal.full", (int)Math.floor(var15 * 100.0F)),
                        tr("scc.gui.jobs.full.hint"),
                        var15 >= 0.99F ? SccGui.BAD : SccGui.WARN
                     )
                  );
            }
         }
      }
   }

   private void readOverview(String var1) {
      this.jobs.clear();
      this.turnWait.clear();
      int var2 = -1;
      String[] var3 = null;
      String var4 = "";
      String var5 = "";
      StackKey var6 = null;
      long var7 = 0L;
      long var9 = 0L;
      String var11 = "";
      ArrayList var12 = new ArrayList();
      int var13 = 0;

      for (String var17 : var1.split("\n")) {
         String[] var18 = var17.split("\\|", -1);
         if (var18.length != 0) {
            switch (var18[0]) {
               case "job":
                  if (var3 != null) {
                     this.addRunning(var3, var4, var5, var6, var7, var9, var11, var12, var13++, var2);
                  }

                  var3 = var18;
                  var2 = -1;
                  var4 = "";
                  var5 = "";
                  var6 = null;
                  var7 = 0L;
                  var9 = 0L;
                  var11 = "";
                  var12 = new ArrayList();
                  break;
               case "eta":
                  var4 = var17.substring(4);
                  break;
               case "why":
                  var5 = var18.length >= 2 ? var18[1] : "";
                  break;
               case "share":
                  if (var18.length >= 3 && var5.isEmpty()) {
                     var5 = tr("scc.gui.jobs.shared", var18[2], var18[1]);
                  }

                  if (var18.length >= 3 && parse(var18[2]) == 0L) {
                     var2 = (int)parse(var18[1]);
                  }
                  break;
               case "step":
                  if (var18.length >= 6) {
                     var6 = StackKey.decode(var18[1]);
                     var9 = parse(var18[3]);
                     var7 = parse(var18[4]);
                     var11 = var18[5];
                  }
                  break;
               case "miss":
                  if (var18.length >= 4) {
                     StackKey var23 = StackKey.decode(var18[1]);
                     if (var23 != null) {
                        var12.add(new JobsPanel.Miss(var23, parse(var18[2]), parse(var18[3])));
                     }
                  }
                  break;
               case "q":
                  if (var18.length >= 3) {
                     StackKey var21 = StackKey.decode(var18[1]);
                     if (var21 != null) {
                        boolean var22 = var18.length > 6 && "1".equals(var18[6]);
                        this.jobs
                           .add(
                              new JobsPanel.Job(
                                 var18.length > 3 ? parse(var18[3]) : 0L,
                                 var21,
                                 parse(var18[2]),
                                 var22 ? "paused" : "queued",
                                 0,
                                 0,
                                 var18.length > 4 ? var18[4] : "",
                                 var18.length > 5 ? parse(var18[5]) : 0L,
                                 var22,
                                 true,
                                 var13++,
                                 0.0F,
                                 "",
                                 "",
                                 List.of(),
                                 null,
                                 0L,
                                 0L,
                                 "",
                                 0L,
                                 ""
                              )
                           );
                     }
                  }
            }
         }
      }

      if (var3 != null) {
         this.addRunning(var3, var4, var5, var6, var7, var9, var11, var12, var13, var2);
      }

      this.rebuildShown();
      if (this.detail != null && this.jobById(this.detailId) == null && !this.jobs.isEmpty()) {
         this.detail.gone = true;
      }
   }

   private void addRunning(
      String[] var1, String var2, String var3, @Nullable StackKey var4, long var5, long var7, String var9, List<JobsPanel.Miss> var10, int var11, int var12
   ) {
      if (var1.length >= 6) {
         StackKey var13 = StackKey.decode(var1[1]);
         if (var13 != null) {
            int var14 = (int)parse(var1[3]);
            int var15 = (int)parse(var1[4]);
            boolean var16 = var1.length > 9 && "1".equals(var1[9]);
            String var17 = var16 ? "paused" : var1[5];
            float var18 = var7 > 0L ? Math.min(1.0F, (float)var5 / (float)var7) : 0.0F;
            float var19 = var15 > 0 ? Math.min(1.0F, Math.max(0.0F, (Math.max(0, var14 - 1) + var18) / var15)) : 0.0F;
            this.jobs
               .add(
                  new JobsPanel.Job(
                     var1.length > 6 ? parse(var1[6]) : 0L,
                     var13,
                     parse(var1[2]),
                     var17,
                     var14,
                     var15,
                     var1.length > 7 ? var1[7] : "",
                     var1.length > 8 ? parse(var1[8]) : 0L,
                     var16,
                     false,
                     var11,
                     var19,
                     var2,
                     var3,
                     var10,
                     var4,
                     var5,
                     var7,
                     var9,
                     var1.length > 10 ? parse(var1[10]) : 0L,
                     parentName(var1)
                  )
               );
            if (var12 > 0 && var1.length > 6) {
               this.turnWait.put(parse(var1[6]), var12);
            }
         }
      }
   }

   @Nullable
   private JobsPanel.Job jobById(long var1) {
      if (var1 == 0L) {
         return null;
      }

      for (JobsPanel.Job var4 : this.jobs) {
         if (var4.id() == var1) {
            return var4;
         }
      }

      return null;
   }

   private void rebuildShown() {
      this.shown.clear();

      for (JobsPanel.Job var2 : this.jobs) {
         if (!onlyWaiting || this.waiting(var2)) {
            this.shown.add(var2);
         }
      }

      Comparator var3 = Comparator.comparingLong(JobsPanel.Job::born).thenComparingInt(JobsPanel.Job::order);
      switch (sort) {
         case 0:
            this.shown.sort(var3.reversed());
            break;
         case 1:
            this.shown.sort(var3);
            break;
         default:
            this.shown.sort(Comparator.comparingInt(this::rank).thenComparing(var3));
      }

      this.groupBranches();
      int var4 = Math.max(0, this.listHeight() - (this.h - 40 - 26));
      this.scroll = Math.max(0, Math.min(this.scroll, var4));
   }

   private void groupBranches() {
      HashSet var1 = new HashSet();

      for (JobsPanel.Job var3 : this.shown) {
         if (var3.id() != 0L) {
            var1.add(var3.id());
         }
      }

      HashMap<Long, List<JobsPanel.Job>> var7 = new HashMap<>();
      ArrayList<JobsPanel.Job> var8 = new ArrayList<>(this.shown.size());

      for (JobsPanel.Job var5 : this.shown) {
         if (var5.parent() != 0L && var5.parent() != var5.id() && var1.contains(var5.parent())) {
            var7.computeIfAbsent(var5.parent(), var0 -> new ArrayList<>(2)).add(var5);
         } else {
            var8.add(var5);
         }
      }

      if (!var7.isEmpty()) {
         this.shown.clear();

         for (JobsPanel.Job var10 : var8) {
            this.shown.add(var10);
            List<JobsPanel.Job> var6 = var7.get(var10.id());
            if (var6 != null) {
               this.shown.addAll(var6);
            }
         }
      }
   }

   private boolean nested(JobsPanel.Job var1) {
      if (var1.parent() == 0L) {
         return false;
      }

      for (JobsPanel.Job var3 : this.shown) {
         if (var3.id() == var1.parent()) {
            return true;
         }
      }

      return false;
   }

   private String mainName(JobsPanel.Job var1) {
      JobsPanel.Job var2 = this.jobById(var1.parent());
      return var2 != null ? var2.count() + "x " + var2.item().display().getHoverName().getString() : var1.parentName();
   }

   private static String parentName(String[] var0) {
      if (var0.length >= 13 && !var0[11].isEmpty()) {
         StackKey var1 = StackKey.decode(var0[11]);
         return var1 == null ? "" : parse(var0[12]) + "x " + var1.display().getHoverName().getString();
      } else {
         return "";
      }
   }

   private boolean blockedNow(JobsPanel.Job var1) {
      if (var1.queued()) {
         return false;
      }

      if (var1.paused()) {
         return true;
      }

      int var2 = this.colorOf(var1);
      return var2 == SccGui.BAD ? true : var2 == SccGui.WARN && !"machinefull".equals(var1.state());
   }

   private String blockReason(JobsPanel.Job var1) {
      if (var1.paused()) {
         return tr("scc.gui.jobs.st.paused");
      } else if (var1.eta().startsWith("w|nopower")) {
         return tr("scc.gui.jobs.eta.nopower");
      } else {
         return !this.turnWait.containsKey(var1.id()) || !"nomachine".equals(var1.state()) && !"locked".equals(var1.state())
            ? tr("scc.msg.job.reason." + var1.state())
            : tr("scc.gui.jobs.st.turn", this.turnWait.get(var1.id()));
      }
   }

   private boolean waiting(JobsPanel.Job var1) {
      return var1.queued() || var1.paused() || this.colorOf(var1) != SccGui.GOOD;
   }

   private int rank(JobsPanel.Job var1) {
      if (var1.queued()) {
         return 4;
      }

      if (var1.paused()) {
         return 3;
      }

      int var2 = this.colorOf(var1);
      return var2 == SccGui.BAD ? 0 : (var2 == SccGui.WARN ? 1 : 2);
   }

   private void readDetail(String var1) {
      JobsPanel.Detail var2 = new JobsPanel.Detail();
      JobsPanel.DStep var3 = null;

      for (String var7 : var1.split("\n")) {
         String[] var8 = var7.split("\\|", -1);
         if (var8.length != 0) {
            switch (var8[0]) {
               case "gone":
                  var2.gone = true;
                  break;
               case "d":
                  if (var8.length >= 9) {
                     var2.id = parse(var8[1]);
                     var2.item = StackKey.decode(var8[2]);
                     var2.count = parse(var8[3]);
                     var2.state = var8[4];
                     var2.step = (int)parse(var8[5]);
                     var2.steps = (int)parse(var8[6]);
                     var2.online = "1".equals(var8[7]);
                     var2.speed = (int)parse(var8[8]);
                  }
                  break;
               case "why":
                  var2.why = var8.length > 1 ? var8[1] : "";
                  break;
               case "s":
                  if (var8.length >= 8) {
                     StackKey var15 = StackKey.decode(var8[2]);
                     if (var15 != null) {
                        var3 = new JobsPanel.DStep(
                           (int)parse(var8[1]),
                           var15,
                           (int)parse(var8[3]),
                           parse(var8[4]),
                           parse(var8[5]),
                           var8[6],
                           var8[7].isEmpty() ? 'p' : var8[7].charAt(0),
                           new ArrayList<>(),
                           new ArrayList<>()
                        );
                        var2.rows.add(var3);
                     }
                  }
                  break;
               case "sm":
                  if (var8.length >= 9 && var3 != null && !var8[2].isEmpty()) {
                     BlockPos var14 = var8[5].isEmpty() ? null : new BlockPos((int)parse(var8[5]), (int)parse(var8[6]), (int)parse(var8[7]));
                     var3.machines().add(new JobsPanel.DMachine(var8[2].charAt(0), var8[3], var8[4], var14, (int)parse(var8[8])));
                  }
                  break;
               case "sn":
                  if (var8.length >= 5 && var3 != null) {
                     StackKey var13 = StackKey.decode(var8[2]);
                     if (var13 != null) {
                        var3.missing().add(new JobsPanel.Miss(var13, parse(var8[3]), parse(var8[4])));
                     }
                  }
                  break;
               case "sf":
                  if (var8.length >= 3) {
                     StackKey var12 = StackKey.decode(var8[1]);
                     if (var12 != null) {
                        var2.inMachine.add(new JobsPanel.Amount(var12, parse(var8[2]), 0L));
                     }
                  }
                  break;
               case "r":
                  if (var8.length >= 4) {
                     StackKey var11 = StackKey.decode(var8[1]);
                     if (var11 != null) {
                        var2.stock.add(new JobsPanel.Amount(var11, parse(var8[2]), parse(var8[3])));
                     }
                  }
                  break;
               case "fr":
                  if (var8.length >= 4) {
                     var2.made = parse(var8[1]);
                     var2.madeOf = parse(var8[2]);
                     var2.released = "1".equals(var8[3]);
                  }
            }
         }
      }

      if (var2.item != null || var2.gone) {
         if (var2.gone && this.detail != null) {
            this.detail.gone = true;
         } else {
            this.detail = var2;
         }
      }
   }

   private static int colorOf(String var0) {
      return switch (var0) {
         case "missing", "nomachine", "nocrafter", "recipe", "nomatch", "empty", "nofuel", "nocpu", "storagefull", "stalled", "locked", "noaccess" -> SccGui.BAD;
         case "machinefull", "redstonewait", "flowwait" -> SccGui.WARN;
         case "paused" -> -7362328;
         case "queued" -> SccGui.MUTED;
         default -> SccGui.GOOD;
      };
   }

   private int colorOf(JobsPanel.Job var1) {
      if (var1.paused()) {
         return -7362328;
      } else if (var1.queued()) {
         return SccGui.MUTED;
      } else if (var1.eta().startsWith("w|nopower")) {
         return SccGui.BAD;
      } else {
         return !this.turnWait.containsKey(var1.id()) || !"nomachine".equals(var1.state()) && !"locked".equals(var1.state())
            ? colorOf(var1.state())
            : SccGui.WARN;
      }
   }

   private String iconOf(JobsPanel.Job var1) {
      if (var1.paused()) {
         return "";
      } else if (var1.queued()) {
         return "clock";
      } else if (var1.eta().startsWith("w|nopower")) {
         return "energy";
      } else {
         int var2 = this.colorOf(var1);
         if (var2 == SccGui.BAD) {
            return "warning";
         } else {
            return var2 == SccGui.WARN ? "clock" : "play";
         }
      }
   }

   private String statusText(JobsPanel.Job var1, int var2) {
      if (var1.paused()) {
         return tr("scc.gui.jobs.st.paused");
      }

      if (var1.queued()) {
         return tr("scc.gui.jobs.st.queued", var2);
      }

      if (var1.eta().startsWith("w|nopower")) {
         return tr("scc.gui.jobs.eta.nopower");
      }

      if ("missing".equals(var1.state()) && !var1.missing().isEmpty()) {
         JobsPanel.Miss var5 = var1.missing().get(0);
         String var4 = var5.item().display().getHoverName().getString();
         return var1.missing().size() > 1 ? tr("scc.gui.jobs.st.missing.more", var4, var1.missing().size() - 1) : tr("scc.gui.jobs.st.missing", var4);
      }

      if (colorOf(var1.state()) == SccGui.GOOD && var1.stepItem() != null) {
         return tr("scc.gui.jobs.st.run", var1.stepItem().display().getHoverName().getString(), var1.stepDone(), var1.stepCrafts());
      }

      Integer var3 = this.turnWait.get(var1.id());
      return var3 == null || !"nomachine".equals(var1.state()) && !"locked".equals(var1.state()) && !var1.state().isEmpty() && !"start".equals(var1.state())
         ? tr("scc.msg.job.reason." + var1.state())
         : tr("scc.gui.jobs.st.turn", var3);
   }

   private int listHeight() {
      return this.shown.size() * 38 + this.notes.size() * 24;
   }

   public void render(GuiGraphics var1, Font var2, int var3, int var4) {
      if (this.open) {
         var1.pose().pushPose();
         var1.pose().translate(0.0F, 0.0F, 400.0F);

         try {
            var1.fill(0, 0, var1.guiWidth(), var1.guiHeight(), SccGui.MODAL_VEIL);
            SccGui.panel(var1, this.x, this.y, this.w, this.h, SccGui.BG);
            SccGui.header(var1, this.x + 1, this.y + 1, this.w - 2, 14);
            StarFx.frame(var1, this.x, this.y, this.w, this.h, SccGui.ACCENT & 16777215);
            this.hits.clear();
            this.links.clear();
            if (this.detailId != 0L) {
               this.renderDetail(var1, var2, var3, var4);
            } else {
               this.renderList(var1, var2, var3, var4);
            }

            SccButton.renderAll(this.buttons(), var1, var2, var3, var4);
            this.renderTips(var1, var2, var3, var4);
         } finally {
            var1.pose().popPose();
         }
      }
   }

   private List<SccButton> buttons() {
      ArrayList var1 = new ArrayList();

      for (SccButton var3 : this.buttons) {
         boolean var4 = var3.y < this.y + 40;
         if (!var4 || this.detailId == 0L) {
            var1.add(var3);
         }
      }

      if (this.detailId != 0L) {
         var1.addAll(this.detailButtons);
      }

      return var1;
   }

   private void renderTips(GuiGraphics var1, Font var2, int var3, int var4) {
      if (!SccButton.renderTooltips(this.buttons(), var1, var2, var3, var4)) {
         for (JobsPanel.Hit var6 : this.hits) {
            if (var6.over(var3, var4) && !var6.tip().isEmpty()) {
               SccGui.tooltip(var1, var2, var6.tip(), var3, var4);
               return;
            }
         }
      }
   }

   private void renderList(GuiGraphics var1, Font var2, int var3, int var4) {
      var1.drawString(var2, this.titleText, this.x + 6, this.y + 4, SccGui.ACCENT, false);
      int var5 = 0;
      int var6 = 0;
      int var7 = 0;
      LinkedHashMap<String, Integer> var8 = new LinkedHashMap<>();

      for (JobsPanel.Job var10 : this.jobs) {
         if (var10.queued()) {
            var7++;
         } else if (this.blockedNow(var10)) {
            var6++;
            var8.merge(this.blockReason(var10), 1, Integer::sum);
         } else {
            var5++;
         }
      }

      String var19 = tr("scc.gui.jobs.summary3", var5, var6, var7);
      if (var6 > 0 || var7 > 0) {
         ArrayList var20 = new ArrayList();
         if (var6 > 0) {
            var20.add(tr("scc.gui.jobs.summary.tip"));
            var8.forEach((var1x, var2x) -> var20.add("  " + var2x + "x " + var1x));
         }

         if (var7 > 0) {
            var20.add(tr("scc.gui.jobs.summary.tip.queued", 12));
         }

         int var11 = this.x + this.w - 8 - var2.width(var19);
         this.hits.add(new JobsPanel.Hit(var11, this.y + 2, var11 + var2.width(var19), this.y + 14, () -> {}, String.join("\n", var20)));
      }

      if (this.speedPercent > 0) {
         var19 = var19 + "   " + tr("scc.gui.jobs.speed", this.speedPercent);
      }

      var1.drawString(var2, var19, this.x + this.w - 8 - var2.width(var19), this.y + 4, SccGui.MUTED, false);
      int var21 = this.y + 40;
      int var22 = this.y + this.h - 26;
      var1.enableScissor(this.x + 2, var21, this.x + this.w - 2, var22);
      int var12 = var21 - this.scroll;
      long var13 = Util.getMillis();
      int var15 = 0;
      boolean var16 = var3 >= this.x && var3 < this.x + this.w && var4 >= var21 && var4 < var22;

      for (JobsPanel.Job var18 : this.shown) {
         if (var18.queued()) {
            var15++;
         }

         if (var12 + 38 >= var21 && var12 <= var22) {
            this.renderRow(var1, var2, var18, var12, var15, var13, var3, var4, var16);
         }

         var12 += 38;
      }

      for (JobsPanel.Note var25 : this.notes) {
         if (var12 + 24 >= var21 && var12 <= var22) {
            this.renderNote(var1, var2, var25, var12);
         }

         var12 += 24;
      }

      if (this.shown.isEmpty() && this.notes.isEmpty()) {
         String var24 = tr(onlyWaiting && !this.jobs.isEmpty() ? "scc.gui.jobs.none.waiting" : "scc.gui.jobs.none");
         var1.drawString(var2, var24, this.x + (this.w - var2.width(var24)) / 2, var21 + 20, SccGui.MUTED, false);
      }

      var1.disableScissor();
      this.scrollbar(var1, var21, var22, this.listHeight(), this.scroll);
   }

   private void scrollbar(GuiGraphics var1, int var2, int var3, int var4, int var5) {
      int var6 = var3 - var2;
      if (var4 > var6) {
         int var7 = Math.max(12, var6 * var6 / var4);
         int var8 = var2 + (var6 - var7) * var5 / Math.max(1, var4 - var6);
         var1.fill(this.x + this.w - 6, var2, this.x + this.w - 3, var3, SccGui.SCROLL_TRACK);
         var1.fill(this.x + this.w - 6, var8, this.x + this.w - 3, var8 + var7, SccGui.SCROLL_THUMB);
      }
   }

   private void renderRow(GuiGraphics var1, Font var2, JobsPanel.Job var3, int var4, int var5, long var6, int var8, int var9, boolean var10) {
      boolean var11 = this.nested(var3);
      int var12 = this.x + 6 + (var11 ? 12 : 0);
      int var13 = this.x + this.w - 9;
      int var14 = var4 + 38 - 3;
      if (var11) {
         int var15 = this.x + 6 + 6;
         var1.fill(var15, var4 - 3, var15 + 1, var4 + 19 - 1, SccGui.BORDER);
         var1.fill(var15, var4 + 19 - 2, var12, var4 + 19 - 1, SccGui.BORDER);
      }

      boolean var31 = var10 && var8 >= var12 && var8 < var13 && var9 >= var4 && var9 < var14;
      var1.fill(var12, var4, var13, var14, SccGui.PANEL);
      if (var31) {
         var1.fill(var12, var4, var13, var14, SccGui.ROW_HOVER);
      }

      SccGui.outline(var1, var12, var4, var13 - var12, var14 - var4, var31 ? SccGui.ACCENT : SccGui.BORDER);
      int var16 = this.colorOf(var3);
      int var17 = var16;
      if (var16 == SccGui.BAD) {
         float var18 = 0.55F + 0.45F * (float)Math.sin(var6 / 180.0);
         var17 = Math.round(var18 * 255.0F) << 24 | var16 & 16777215;
      }

      var1.fill(var12, var4, var12 + 2, var14, var17);
      SccGui.slot(var1, var12 + 5, var4 + 4);
      var1.renderItem(var3.item().display(), var12 + 6, var4 + 5);
      int var32 = var12 + 28;
      int var19 = this.rowButtonsX(var3);
      int var20 = var19 - 6 - var32;
      String var21 = var3.queued() ? "" : etaShort(var3);
      int var22 = var21.isEmpty() ? 0 : var2.width(var21);
      var1.drawString(
         var2,
         var2.plainSubstrByWidth(var3.count() + "x " + var3.item().display().getHoverName().getString(), var20 - var22 - 6),
         var32,
         var4 + 4,
         SccGui.TEXT,
         false
      );
      if (var22 > 0) {
         var1.drawString(var2, var21, var32 + var20 - var22, var4 + 4, JobStrip.etaTimed(var3.eta()) ? SccGui.ACCENT : SccGui.MUTED, false);
      }

      this.drawState(var1, var3, var32, var4 + 14);
      boolean var23 = var3.parent() != 0L;
      String var24 = var23 ? this.mainName(var3) : "";
      String var25 = var23 ? (var24.isEmpty() ? "" : tr("scc.gui.jobs.branch.of", var24)) : (var3.owner().isEmpty() ? "" : var3.owner());
      int var26 = var25.isEmpty() ? 0 : Math.min(var2.width(var25), var23 ? var20 / 2 : var20 / 3);
      var1.drawString(var2, var2.plainSubstrByWidth(this.statusText(var3, var5), var20 - 14 - var26 - 6), var32 + 14, var4 + 16, var16, false);
      if (var26 > 0) {
         int var27 = var32 + var20 - var26;
         boolean var28 = var23 && var10 && var8 >= var27 && var8 < var27 + var26 && var9 >= var4 + 13 && var9 < var4 + 26;
         var1.drawString(var2, var2.plainSubstrByWidth(var25, var26), var27, var4 + 16, var23 ? (var28 ? SccGui.TEXT : SccGui.ACCENT) : SccGui.MUTED, false);
         if (var23) {
            long var29 = var3.parent();
            this.links.add(new JobsPanel.Hit(var27, var4 + 13, var27 + var26, var4 + 26, () -> this.openDetail(var29), tr("scc.gui.jobs.branch.tip", var24)));
         }
      }

      if (!var3.queued()) {
         int var33 = var32;
         int var35 = var19 - 34;
         StarFx.glassBar(var1, var33, var4 + 27, var35 - var33, 5, var3.progress(), var16 & 16777215);
         String var39 = Math.round(var3.progress() * 100.0F) + "%";
         var1.drawString(var2, var39, var19 - 30, var4 + 26, SccGui.MUTED, false);
      }

      this.renderRowButtons(var1, var2, var3, var4, var8, var9);
      boolean var34 = false;

      for (JobsPanel.Hit var40 : this.links) {
         if (var40.y0() >= var4 && var40.y1() <= var14 && var40.over(var8, var9)) {
            var34 = true;
         }
      }

      if (var34) {
         for (JobsPanel.Hit var41 : this.links) {
            if (var41.over(var8, var9)) {
               this.hits.add(0, var41);
            }
         }
      } else if (var31 && var8 < var19) {
         ArrayList<Component> var38 = new ArrayList<>();
         var38.add(Component.literal(var3.count() + "x " + var3.item().display().getHoverName().getString()).withStyle(ChatFormatting.AQUA));
         if (!var3.queued() && var3.steps() > 0) {
            var38.add(
               Component.translatable(
                     "scc.gui.jobs.progress", new Object[]{var3.step(), var3.steps(), Component.translatable("scc.msg.job.reason." + var3.state())}
                  )
                  .withStyle(ChatFormatting.GRAY)
            );
         }

         if (!var3.hint().isEmpty()) {
            var38.add(Component.literal(var3.hint()).withStyle(ChatFormatting.YELLOW));
         }

         if (var3.parent() != 0L && !this.mainName(var3).isEmpty()) {
            var38.add(Component.translatable("scc.gui.jobs.branch.tip", new Object[]{this.mainName(var3)}).withStyle(ChatFormatting.AQUA));
         }

         for (JobsPanel.Miss var30 : var3.missing()) {
            var38.add(Component.literal(var30.text()).withStyle(ChatFormatting.RED));
         }

         var38.add(Component.translatable("scc.gui.jobs.row.tip").withStyle(ChatFormatting.DARK_GRAY));
         this.hits.add(new JobsPanel.Hit(var12, var4, var19, var14, () -> {}, String.join("\n", var38.stream().map(Component::getString).toList())));
      }
   }

   private static String etaShort(JobsPanel.Job var0) {
      if (!var0.eta().isEmpty() && !var0.eta().startsWith("w")) {
         String var1 = JobStrip.etaText(var0.eta(), var0.state(), var0.hint());
         return var1 == null ? "" : var1;
      } else {
         return "";
      }
   }

   private void drawState(GuiGraphics var1, JobsPanel.Job var2, int var3, int var4) {
      String var5 = this.iconOf(var2);
      if (var5.isEmpty()) {
         pauseGlyph(var1, var3 + 2, var4 + 2, -7362328);
      } else {
         SccIcons.draw(var1, var5, var3, var4, 12, 12, SccIcons.Look.NORMAL);
      }
   }

   private static void pauseGlyph(GuiGraphics var0, int var1, int var2, int var3) {
      var0.fill(var1 + 1, var2, var1 + 4, var2 + 8, var3);
      var0.fill(var1 + 5, var2, var1 + 8, var2 + 8, var3);
   }

   private void renderNote(GuiGraphics var1, Font var2, JobsPanel.Note var3, int var4) {
      int var5 = this.x + 6;
      int var6 = this.x + this.w - 9;
      var1.fill(var5, var4, var6, var4 + 24 - 3, SccGui.PANEL);
      var1.fill(var5, var4, var5 + 2, var4 + 24 - 3, var3.color());
      int var7 = var5 + 8;
      if (var3.icon() != null) {
         var1.renderItem(var3.icon().display(), var5 + 5, var4 + 2);
         var7 = var5 + 26;
      }

      var1.drawString(var2, var2.plainSubstrByWidth(var3.title(), var6 - var7 - 4), var7, var4 + 2, SccGui.TEXT, false);
      var1.drawString(var2, var2.plainSubstrByWidth(var3.subtitle(), var6 - var7 - 4), var7, var4 + 11, var3.color(), false);
   }

   private static int[] rowOps(JobsPanel.Job var0) {
      return var0.queued() ? new int[]{3, 4, 2, 1} : new int[]{2, 1};
   }

   private int rowButtonsX(JobsPanel.Job var1) {
      return this.x + this.w - 14 - (var1.id() == 0L ? 0 : rowOps(var1).length * 14);
   }

   private void renderRowButtons(GuiGraphics var1, Font var2, JobsPanel.Job var3, int var4, int var5, int var6) {
      if (var3.id() != 0L) {
         int[] var7 = rowOps(var3);
         int var8 = this.rowButtonsX(var3);
         int var9 = var4 + 12;

         for (int var10 = 0; var10 < var7.length; var10++) {
            int var11 = var8 + var10 * 14;
            boolean var12 = var5 >= var11 && var5 < var11 + 12 && var6 >= var9 && var6 < var9 + 12;
            var1.fill(var11, var9, var11 + 12, var9 + 12, var12 ? SccGui.ROW_BTN_HOVER : SccGui.ROW_BTN);
            var1.fill(var11, var9, var11 + 12, var9 + 1, SccGui.BORDER);
            int var13 = var7[var10];

            String var14 = switch (var13) {
               case 1 -> {
                  var1.drawString(var2, "✖", var11 + 3, var9 + 2, var12 ? SccGui.BAD_HOVER : SccGui.BAD, false);
                  yield tr(var3.queued() ? "scc.gui.jobs.unqueue.tip" : "scc.gui.jobs.cancel.tip");
               }
               case 2 -> {
                  if (var3.paused()) {
                     var1.drawString(var2, "▶", var11 + 3, var9 + 2, var12 ? SccGui.BTN_SEL_TEXT : SccGui.GOOD, false);
                     yield tr("scc.gui.jobs.resume.tip");
                  } else {
                     pauseGlyph(var1, var11 + 2, var9 + 2, var12 ? SccGui.BTN_SEL_TEXT : -7362328);
                     yield tr("scc.gui.jobs.pause.tip");
                  }
               }
               default -> {
                  String var15 = var13 == 3 ? "▲" : "▼";
                  var1.drawString(var2, var15, var11 + 3, var9 + 2, var12 ? SccGui.BTN_SEL_TEXT : SccGui.TEXT, false);
                  yield tr(var13 == 3 ? "scc.gui.jobs.up.tip" : "scc.gui.jobs.down.tip");
               }
            };
            if (var12) {
               this.hits.add(0, new JobsPanel.Hit(var11, var9, var11 + 12, var9 + 12, () -> {}, var14));
            }
         }
      }
   }

   private void renderDetail(GuiGraphics var1, Font var2, int var3, int var4) {
      JobsPanel.Job var5 = this.jobById(this.detailId);
      JobsPanel.Detail var6 = this.detail;
      StackKey var7 = var6 != null && var6.item != null ? var6.item : (var5 != null ? var5.item() : null);
      long var8 = var6 != null && var6.item != null ? var6.count : (var5 != null ? var5.count() : 0L);
      String var10 = var7 == null ? this.titleText : var8 + "x " + var7.display().getHoverName().getString();
      var1.drawString(var2, var2.plainSubstrByWidth(var10, this.w - 16), this.x + 6, this.y + 4, SccGui.ACCENT, false);
      int var11 = this.y + 40;
      int var12 = this.y + this.h - 26;
      if (var6 == null) {
         String var40 = tr(var5 == null ? "scc.gui.jobs.detail.gone" : "scc.gui.jobs.detail.loading");
         var1.drawString(var2, var40, this.x + (this.w - var2.width(var40)) / 2, var11 + 20, SccGui.MUTED, false);
      } else {
         var1.enableScissor(this.x + 2, var11, this.x + this.w - 2, var12);
         int var13 = var11 + 2 - this.detailScroll;
         int var14 = this.x + 8;
         int var15 = this.x + this.w - 10;
         String var16 = var5 != null && var5.paused() ? "paused" : var6.state;
         int var17 = var5 != null ? this.colorOf(var5) : colorOf(var16);
         var1.fill(var14 - 2, var13, var15, var13 + 44, SccGui.PANEL);
         var1.fill(var14 - 2, var13, var14, var13 + 44, var17);
         SccGui.slot(var1, var14 + 3, var13 + 4);
         if (var7 != null) {
            var1.renderItem(var7.display(), var14 + 4, var13 + 5);
         }

         int var18 = var14 + 26;
         if (var5 != null) {
            this.drawState(var1, var5, var18, var13 + 3);
         }

         String var19 = var5 != null ? this.statusText(var5, 0) : tr("scc.msg.job.reason." + var16);
         if (var6.gone) {
            var19 = tr("scc.gui.jobs.detail.gone");
         }

         var1.drawString(var2, var2.plainSubstrByWidth(var19, var15 - var18 - 20), var18 + 14, var13 + 5, var17, false);
         String var20 = tr("scc.gui.jobs.detail.step", var6.step, var6.steps);
         float var21 = var5 != null ? var5.progress() : (this.archived ? finishedShare(var6) : 0.0F);
         int var22 = var15 - 40;
         StarFx.glassBar(var1, var18, var13 + 17, var22 - var18, 6, var21, var17 & 16777215);
         var1.drawString(var2, Math.round(var21 * 100.0F) + "%", var22 + 4, var13 + 16, SccGui.MUTED, false);
         StringBuilder var23 = new StringBuilder(var20);
         String var24 = var5 == null ? null : JobStrip.etaText(var5.eta(), var5.state(), var5.hint());
         if (var24 != null && !var5.eta().startsWith("w")) {
            var23.append("   ").append(var24);
         }

         var23.append("   ").append(tr(var6.online ? "scc.gui.jobs.detail.power.on" : "scc.gui.jobs.detail.power.off"));
         if (var6.speed > 0) {
            var23.append("   ").append(tr("scc.gui.jobs.speed", var6.speed));
         }

         if (var5 != null && !var5.owner().isEmpty()) {
            var23.append("   ").append(tr("scc.gui.jobs.detail.owner", var5.owner()));
         }

         var1.drawString(var2, var2.plainSubstrByWidth(var23.toString(), var15 - var18), var18, var13 + 28, SccGui.TEXT, false);
         var13 += 48;
         if (!var6.why.isEmpty()) {
            var13 = wrapped(var1, var2, var6.why, var14, var13, var15 - var14, SccGui.WARN);
            var13 += 2;
         }

         if (var6.made > 0L && !var6.gone) {
            String var25 = tr(var6.released ? "scc.gui.jobs.detail.ready" : "scc.gui.jobs.detail.ready.held", SccGui.num(var6.made), SccGui.num(var6.madeOf));
            var13 = wrapped(var1, var2, var25, var14, var13, var15 - var14, var6.released ? SccGui.GOOD : SccGui.MUTED);
            var13 += 2;
         }

         if (var5 != null && var5.parent() != 0L && !this.mainName(var5).isEmpty()) {
            long var41 = var5.parent();
            String var27 = tr("scc.gui.jobs.detail.partof", this.mainName(var5));
            boolean var28 = var3 >= var14 && var3 < var15 && var4 >= var13 && var4 < var13 + 11;
            var1.drawString(var2, var2.plainSubstrByWidth(var27, var15 - var14), var14, var13 + 1, var28 ? SccGui.TEXT : SccGui.ACCENT, false);
            this.hits.add(new JobsPanel.Hit(var14, var13, var15, var13 + 11, () -> this.openDetail(var41), ""));
            var13 += 13;
         }

         ArrayList<JobsPanel.Job> var42 = new ArrayList<>();

         for (JobsPanel.Job var47 : this.jobs) {
            if (var47.parent() == this.detailId && var47.id() != this.detailId) {
               var42.add(var47);
            }
         }

         if (!var42.isEmpty()) {
            var13 = this.section(var1, var2, tr("scc.gui.jobs.detail.branches", var42.size()), var14, var15, var13);

            for (JobsPanel.Job var48 : var42) {
               boolean var52 = var3 >= var14 && var3 < var15 && var4 >= var13 && var4 < var13 + 11;
               smallItem(var1, var48.item(), var14 + 2, var13);
               String var29 = etaShort(var48);
               String var30 = var48.count() + "x " + var48.item().display().getHoverName().getString() + "  -  " + this.statusText(var48, 0);
               int var31 = var29.isEmpty() ? 0 : var2.width(var29);
               var1.drawString(
                  var2, var2.plainSubstrByWidth(var30, var15 - var14 - 22 - var31), var14 + 14, var13 + 1, var52 ? SccGui.TEXT : this.colorOf(var48), false
               );
               if (var31 > 0) {
                  var1.drawString(var2, var29, var15 - var31 - 4, var13 + 1, SccGui.ACCENT, false);
               }

               long var32 = var48.id();
               this.hits.add(new JobsPanel.Hit(var14, var13, var15, var13 + 11, () -> this.openDetail(var32), tr("scc.gui.jobs.detail.branch.tip")));
               var13 += 11;
            }

            var13 += 2;
         }

         var13 = this.section(var1, var2, tr("scc.gui.jobs.detail.steps", var6.rows.size()), var14, var15, var13);

         for (JobsPanel.DStep var49 : var6.rows) {
            var13 = this.renderStep(var1, var2, var49, var14, var15, var13, var3, var4);
         }

         if (!var6.inMachine.isEmpty()) {
            var13 = this.section(var1, var2, tr("scc.gui.jobs.detail.inmachine"), var14, var15, var13);

            for (JobsPanel.Amount var50 : var6.inMachine) {
               smallItem(var1, var50.item(), var14 + 2, var13);
               var1.drawString(var2, var50.need() + "x " + var50.item().display().getHoverName().getString(), var14 + 14, var13 + 1, SccGui.TEXT, false);
               var13 += 11;
            }

            var13 += 2;
         }

         if (!var6.stock.isEmpty()) {
            var13 = this.section(var1, var2, tr("scc.gui.jobs.detail.stock"), var14, var15, var13);

            for (JobsPanel.Amount var51 : var6.stock) {
               boolean var53 = var51.have() >= var51.need();
               smallItem(var1, var51.item(), var14 + 2, var13);
               String var54 = var51.item().display().getHoverName().getString();
               String var55 = SccGui.num(Math.min(var51.have(), var51.need())) + " / " + SccGui.num(var51.need());
               int var56 = var2.width(var55);
               var1.drawString(var2, var53 ? "✔" : "✖", var14 + 14, var13 + 1, var53 ? SccGui.GOOD : SccGui.BAD, false);
               var1.drawString(var2, var2.plainSubstrByWidth(var54, var15 - var14 - 40 - var56), var14 + 26, var13 + 1, SccGui.TEXT, false);
               var1.drawString(var2, var55, var15 - var56 - 4, var13 + 1, var53 ? SccGui.MUTED : SccGui.BAD, false);
               var13 += 11;
            }
         }

         this.detailHeight = var13 + this.detailScroll - var11 + 4;
         var1.disableScissor();
         this.hits.removeIf(var2x -> var2x.y1() <= var11 || var2x.y0() >= var12);
         this.scrollbar(var1, var11, var12, this.detailHeight, this.detailScroll);
      }
   }

   private int section(GuiGraphics var1, Font var2, String var3, int var4, int var5, int var6) {
      var1.drawString(var2, var3, var4, var6 + 2, SccGui.ACCENT, false);
      var1.fill(var4 + var2.width(var3) + 4, var6 + 6, var5, var6 + 7, SccGui.HEADER_LINE);
      return var6 + 13;
   }

   private static int wrapped(GuiGraphics var0, Font var1, String var2, int var3, int var4, int var5, int var6) {
      int var7 = var4;

      for (FormattedCharSequence var9 : var1.split(Component.literal(var2), var5)) {
         var0.drawString(var1, var9, var3, var7, var6, false);
         var7 += 10;
      }

      return var7;
   }

   private static void smallItem(GuiGraphics var0, StackKey var1, int var2, int var3) {
      var0.pose().pushPose();
      var0.pose().translate(var2, var3, 0.0F);
      var0.pose().scale(0.5F, 0.5F, 1.0F);
      var0.renderItem(var1.display(), 0, 0);
      var0.pose().popPose();
   }

   private int renderStep(GuiGraphics var1, Font var2, JobsPanel.DStep var3, int var4, int var5, int var6, int var7, int var8) {
      int var9 = switch (var3.st()) {
         case 'd' -> SccGui.GOOD;
         case 'r' -> SccGui.ACCENT;
         case 'w' -> SccGui.WARN;
         case 'x' -> SccGui.BAD;
         default -> SccGui.MUTED;
      };
      int var10 = var6;
      boolean var11 = var3.st() == 'r' || var3.st() == 'w' || var3.st() == 'x' && this.detail != null && var3.index() == this.detail.step - 1;
      if (var11) {
         var1.fill(var4 - 2, var6 - 1, var5, var6 + 19, SccGui.ROW_SELECTED);
      }

      switch (var3.st()) {
         case 'd':
            SccIcons.draw(var1, "check", var4, var6 + 2, 12, 12, SccIcons.Look.NORMAL);
            break;
         case 'r':
            SccIcons.draw(var1, "play", var4, var6 + 2, 12, 12, SccIcons.Look.NORMAL);
            break;
         case 'w':
            SccIcons.draw(var1, "clock", var4, var6 + 2, 12, 12, SccIcons.Look.NORMAL);
            break;
         case 'x':
            var1.drawString(Minecraft.getInstance().font, "✖", var4 + 2, var6 + 4, SccGui.BAD, false);
            break;
         default:
            var1.fill(var4 + 5, var6 + 7, var4 + 8, var6 + 10, SccGui.MUTED);
      }

      var1.renderItem(var3.out().display(), var4 + 14, var6);
      int var12 = var4 + 34;
      long var13 = var3.perRun() * var3.crafts();
      String var15 = (var13 > 0L ? SccGui.num(var13) + "x " : "") + var3.out().display().getHoverName().getString();
      String var16 = SccGui.num(Math.min(var3.done(), var3.crafts())) + "/" + SccGui.num(var3.crafts());
      int var17 = var2.width(var16);
      byte var18 = 44;
      var1.drawString(
         var2, var2.plainSubstrByWidth(var15, var5 - var12 - var17 - var18 - 12), var12, var6 + 1, var3.st() == 'd' ? SccGui.MUTED : SccGui.TEXT, false
      );
      int var19 = var5 - var18 - 2;
      float var20 = var3.crafts() > 0L ? Math.min(1.0F, (float)var3.done() / (float)var3.crafts()) : 0.0F;
      StarFx.glassBar(var1, var19, var6 + 3, var5 - 2 - var19, 5, var20, var9 & 16777215);
      var1.drawString(var2, var16, var19 - var17 - 4, var6 + 1, var9, false);
      var6 += 10;
      if (var3.machines().isEmpty() && var3.st() != 'd') {
         var1.drawString(var2, var2.plainSubstrByWidth(categoryText(var3.type()), var5 - var12), var12, var6 + 1, SccGui.MUTED, false);
         var6 += 10;
      }

      for (JobsPanel.DMachine var22 : var3.machines()) {
         String var23 = machineText(var22);
         int var24 = Math.min(var2.width(var23), var5 - var12 - 10);
         boolean var25 = var22.pos() != null;
         boolean var26 = var25 && var7 >= var12 && var7 < var12 + var24 + 10 && var8 >= var6 && var8 < var6 + 10;
         ItemStack var27 = blockIcon(var22);
         if (!var27.isEmpty()) {
            var1.pose().pushPose();
            var1.pose().translate(var12, var6 + 1, 0.0F);
            var1.pose().scale(0.5F, 0.5F, 1.0F);
            var1.renderItem(var27, 0, 0);
            var1.pose().popPose();
         }

         int var28 = var22.kind() == 'n'
            ? SccGui.BAD
            : (var26 ? SccGui.ACCENT : (var22.lage() != 2 && var22.lage() != 4 && var22.lage() != 5 && var22.lage() != 7 ? SccGui.MUTED : SccGui.WARN));
         var1.drawString(var2, var2.plainSubstrByWidth(var23, var24), var12 + 10, var6 + 1, var28, false);
         if (var26) {
            var1.fill(var12 + 10, var6 + 10, var12 + 10 + var24, var6 + 11, SccGui.ACCENT);
         }

         if (var25) {
            JobsPanel.DMachine var29 = var22;
            this.hits.add(new JobsPanel.Hit(var12, var6, var12 + var24 + 10, var6 + 10, () -> this.mark(var29), tr("scc.gui.jobs.detail.mark.tip")));
         }

         var6 += 10;
      }

      for (JobsPanel.Miss var32 : var3.missing()) {
         var1.drawString(var2, var2.plainSubstrByWidth("✖ " + var32.text(), var5 - var12), var12, var6 + 1, SccGui.BAD, false);
         var6 += 10;
      }

      var1.fill(var4, var6 + 2, var5, var6 + 3, SccGui.HEADER_LINE);
      return Math.max(var6 + 5, var10 + 22);
   }

   private static String categoryText(String var0) {
      if (CraftStep.AE2.toString().equals(var0)) {
         return "AE2";
      } else {
         return CraftStep.RS.toString().equals(var0) ? "RS" : var0;
      }
   }

   private static String machineText(JobsPanel.DMachine var0) {
      String var1 = switch (var0.kind()) {
         case 'a' -> "AE2";
         case 'n' -> tr("scc.gui.jobs.detail.nomachine", var0.block().isEmpty() ? "?" : blockName(var0.block()));
         case 'r' -> "RS";
         default -> blockName(var0.block());
      };
      if (var0.pos() == null) {
         return var1;
      }

      Minecraft var2 = Minecraft.getInstance();
      boolean var3 = var2.level != null && !var0.dim().isEmpty() && !var2.level.dimension().location().toString().equals(var0.dim());
      String var4 = var1 + "   " + posText(var0.pos()) + (var3 ? " (" + var0.dim() + ")" : "");
      if (var0.lage() == 3) {
         return var4;
      }

      String var5 = tr(switch (var0.lage()) {
         case 1 -> "scc.gui.jobs.detail.m.busy";
         case 2 -> "scc.gui.jobs.detail.m.other";
         default -> "scc.gui.jobs.detail.m.free";
         case 4 -> "scc.gui.jobs.detail.m.turn";
         case 5 -> "scc.gui.jobs.detail.m.ingredients";
         case 6 -> "scc.gui.jobs.detail.m.result";
         case 7 -> "scc.gui.jobs.detail.m.full";
         case 8 -> "scc.gui.jobs.detail.m.paused";
         case 9 -> "scc.gui.jobs.detail.m.starting";
      });
      return var4 + "   " + var5;
   }

   private static ItemStack blockIcon(JobsPanel.DMachine var0) {
      if (var0.kind() != 'm' && var0.kind() != 'c') {
         return ItemStack.EMPTY;
      }

      ResourceLocation var1 = ResourceLocation.tryParse(var0.block());
      return var1 != null && BuiltInRegistries.BLOCK.containsKey(var1) ? new ItemStack(((Block)BuiltInRegistries.BLOCK.get(var1)).asItem()) : ItemStack.EMPTY;
   }

   private void mark(JobsPanel.DMachine var1) {
      if (var1.pos() != null) {
         LocateOverlay.mark(var1.dim(), var1.pos());
         Minecraft var2 = Minecraft.getInstance();
         if (var2.player != null) {
            var2.player
               .displayClientMessage(
                  Component.translatable("scc.gui.jobs.detail.marked", new Object[]{machineText(var1)}).withStyle(ChatFormatting.AQUA), false
               );
         }

         this.close();
         if (var2.screen != null) {
            LocateOverlay.closeAll();
         }
      }
   }

   private static String blockName(String var0) {
      ResourceLocation var1 = var0.indexOf(58) > 0 ? ResourceLocation.tryParse(var0) : null;
      return var1 != null && BuiltInRegistries.BLOCK.containsKey(var1) ? ((Block)BuiltInRegistries.BLOCK.get(var1)).getName().getString() : var0;
   }

   private static String posText(BlockPos var0) {
      return var0.getX() + " " + var0.getY() + " " + var0.getZ();
   }

   private static long parse(String var0) {
      try {
         return Long.parseLong(var0.trim());
      } catch (Exception var2) {
         return 0L;
      }
   }

   public boolean mouseClicked(double var1, double var3, int var5) {
      if (!this.open) {
         return false;
      }

      for (SccButton var7 : this.buttons()) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      if (var1 < this.x || var1 >= this.x + this.w || var3 < this.y || var3 >= this.y + this.h) {
         this.close();
         return true;
      }

      if (this.detailId != 0L) {
         for (JobsPanel.Hit var17 : new ArrayList<>(this.hits)) {
            if (var17.over(var1, var3)) {
               SccButton.clickSound();
               var17.action().run();
               return true;
            }
         }

         return true;
      } else {
         int var14 = this.y + 40;
         int var16 = this.y + this.h - 26;
         if (!(var3 < var14) && !(var3 >= var16)) {
            for (JobsPanel.Hit var9 : new ArrayList<>(this.links)) {
               if (var9.over(var1, var3)) {
                  SccButton.clickSound();
                  var9.action().run();
                  return true;
               }
            }

            int var18 = var14 - this.scroll;

            for (JobsPanel.Job var10 : this.shown) {
               if (var3 >= var18 && var3 < var18 + 38 - 3) {
                  int var11 = this.rowButtonsX(var10);
                  if (var10.id() != 0L && var1 >= var11) {
                     int var12 = (int)((var1 - var11) / 14.0);
                     int[] var13 = rowOps(var10);
                     if (var12 >= 0 && var12 < var13.length && var3 >= var18 + 12 && var3 < var18 + 12 + 12) {
                        SccButton.clickSound();
                        this.act(var10.id(), var13[var12]);
                     }

                     return true;
                  }

                  if (var10.id() != 0L) {
                     SccButton.clickSound();
                     this.openDetail(var10.id());
                  } else if (!var10.queued() && this.onAction != null) {
                     this.onAction.accept(2000010);
                  }

                  return true;
               }

               var18 += 38;
            }

            return true;
         } else {
            return true;
         }
      }
   }

   public boolean mouseScrolled(double var1) {
      if (!this.open) {
         return false;
      } else {
         int var3 = this.h - 40 - 26;
         if (this.detailId != 0L) {
            int var5 = Math.max(0, this.detailHeight - var3);
            this.detailScroll = Math.max(0, Math.min(var5, this.detailScroll - (int)(var1 * 14.0)));
            return true;
         } else {
            int var4 = Math.max(0, this.listHeight() - var3);
            this.scroll = Math.max(0, Math.min(this.scroll - (int)(var1 * 14.0), var4));
            return true;
         }
      }
   }

   public boolean keyPressed(int var1) {
      if (!this.open) {
         return false;
      }

      if (var1 == 256 || var1 == 259) {
         if (this.detailId != 0L) {
            this.back();
         } else {
            this.close();
         }
      }

      return true;
   }

   public String dev(String var1) {
      String[] var2 = var1.split(":");
      int var3 = var2.length > 1 ? (int)parse(var2[1]) : 0;
      switch (var2[0]) {
         case "detail":
            if (var3 < this.shown.size()) {
               this.openDetail(this.shown.get(var3).id());
            }
            break;
         case "back":
            this.back();
            break;
         case "sort":
            sort = (sort + 1) % 3;
            this.rebuildShown();
            this.buildButtons();
            break;
         case "filter":
            onlyWaiting = !onlyWaiting;
            this.rebuildShown();
            this.buildButtons();
            break;
         case "pause":
            if (var3 < this.shown.size()) {
               this.act(this.shown.get(var3).id(), 2);
            }
            break;
         case "cancel":
            if (var3 < this.shown.size()) {
               this.act(this.shown.get(var3).id(), 1);
            }
            break;
         case "mark":
            if (this.detail != null) {
               int var6 = 0;

               for (JobsPanel.DStep var8 : this.detail.rows) {
                  for (JobsPanel.DMachine var10 : var8.machines()) {
                     if (var10.pos() != null && var6++ == var3) {
                        this.mark(var10);
                        return "marked " + machineText(var10);
                     }
                  }
               }
            }
      }

      StringBuilder var11 = new StringBuilder();
      var11.append("jobs=")
         .append(this.jobs.size())
         .append(" shown=")
         .append(this.shown.size())
         .append(" sort=")
         .append(sort)
         .append(" filter=")
         .append(onlyWaiting)
         .append(" detail=")
         .append(this.detailId);

      for (JobsPanel.Job var14 : this.shown) {
         var11.append(" | ")
            .append(this.nested(var14) ? "  -> " : "")
            .append(var14.count())
            .append("x ")
            .append(var14.item().display().getHoverName().getString())
            .append(" [")
            .append(var14.state())
            .append(var14.paused() ? ",paused" : "")
            .append("] ")
            .append(this.statusText(var14, 0));
         if (!etaShort(var14).isEmpty()) {
            var11.append(" eta=").append(etaShort(var14));
         }

         if (var14.parent() != 0L) {
            var11.append(" {").append(tr("scc.gui.jobs.branch.of", this.mainName(var14))).append('}');
         }
      }

      if (this.detail != null) {
         var11.append(" || steps=").append(this.detail.rows.size());

         for (JobsPanel.DStep var15 : this.detail.rows) {
            var11.append(" ; ")
               .append(var15.st())
               .append(' ')
               .append(var15.out().display().getHoverName().getString())
               .append(' ')
               .append(var15.done())
               .append('/')
               .append(var15.crafts());

            for (JobsPanel.DMachine var18 : var15.machines()) {
               var11.append(" @").append(machineText(var18));
            }

            for (JobsPanel.Miss var19 : var15.missing()) {
               var11.append(" !").append(var19.text());
            }
         }

         var11.append(" stock=").append(this.detail.stock.size()).append(" inMachine=").append(this.detail.inMachine.size());
      }

      return var11.toString();
   }

   private record Amount(StackKey item, long need, long have) {
   }

   private record DMachine(char kind, String block, String dim, @Nullable BlockPos pos, int lage) {
   }

   private record DStep(
      int index, StackKey out, int perRun, long crafts, long done, String type, char st, List<JobsPanel.DMachine> machines, List<JobsPanel.Miss> missing
   ) {
   }

   private static final class Detail {
      long id;
      StackKey item;
      long count;
      String state = "start";
      int step;
      int steps;
      boolean online = true;
      int speed;
      String why = "";
      boolean gone;
      final List<JobsPanel.DStep> rows = new ArrayList<>();
      final List<JobsPanel.Amount> inMachine = new ArrayList<>();
      final List<JobsPanel.Amount> stock = new ArrayList<>();
      long made;
      long madeOf;
      boolean released;
   }

   private record Hit(int x0, int y0, int x1, int y1, Runnable action, String tip) {
      boolean over(double var1, double var3) {
         return var1 >= this.x0 && var1 < this.x1 && var3 >= this.y0 && var3 < this.y1;
      }
   }

   private record Job(
      long id,
      StackKey item,
      long count,
      String state,
      int step,
      int steps,
      String owner,
      long born,
      boolean paused,
      boolean queued,
      int order,
      float progress,
      String eta,
      String hint,
      List<JobsPanel.Miss> missing,
      @Nullable StackKey stepItem,
      long stepDone,
      long stepCrafts,
      String machine,
      long parent,
      String parentName
   ) {
   }

   private record Miss(StackKey item, long need, long have, String text) {
      Miss(StackKey var1, long var2, long var4) {
         this(var1, var2, var4, JobStrip.missingLine(var2, var1, var4).getString());
      }
   }

   private record Note(@Nullable StackKey icon, String title, String subtitle, int color) {
   }
}
