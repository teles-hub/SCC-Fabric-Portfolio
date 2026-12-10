package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.AdvancedProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Visual editor for the custom recipe flow (sequence, targets, timing, energy,
 * look), ported from SCC 1.6.5
 * {@code de.scc.calculator.client.screen.CustomFlowScreen}.
 *
 * <p>Preserved: the sequence of waves with their nodes, the target map with its
 * legend, beams, rotation, link-mode display and tooltips, the inspector and
 * chip tabs, templates with undo, name editing, drag of inputs between waves,
 * and every mouse / keyboard gesture.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code SccParts.at(level, pos, side)} became
 *       {@link de.scc.calculator.network.ProcessingCalculatorBlockEntity#findAt(net.minecraft.world.level.Level, net.minecraft.core.BlockPos)}
 *       through {@link CustomRecipeScreen#blockEntity()}.</li>
 *   <li>{@code CustomFlowDraft} was not part of the port yet; it is ported
 *       unchanged as {@link CustomFlowDraft} because both custom recipe
 *       screens depend on it.</li>
 *   <li>Port linking ({@code CustomRecipeMenu.linkButton} plus the menu's
 *       inventory button) has no equivalent in the Fabric menu, so a map
 *       click in link mode does nothing; the map still lists nearby
 *       candidates while link mode is on.</li>
 *   <li>NeoForge {@code FluidStack} hover names use the bucket item's name
 *       with the registry id as fallback (the port has no fluid stack item
 *       type for display).</li>
 * </ul>
 */
public class CustomFlowScreen extends SccPanelScreen {
   private final CustomRecipeScreen parent;
   private final CustomFlowDraft d;
   private int selected = -1;
   private boolean linkMode;
   private int rotation;
   private boolean templatesOpen;
   private boolean editingName;
   private String typed = "";
   private int dragField = -1;
   private double dragFromX;
   private double dragFromY;
   private boolean dragging;
   private int seqX;
   private int seqY;
   private int seqW;
   private int seqH;
   private int mapX;
   private int mapY;
   private int mapW;
   private int mapH;
   private int insY;
   private int chipsY;
   private int tabsY;
   private static int tab;
   private static final String[] TABS = new String[]{"flow", "targets", "time", "energy", "look"};
   private final List<CustomFlowScreen.Chip> allChips = new ArrayList<>();
   private final List<CustomFlowScreen.Hit> tabHits = new ArrayList<>();
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<CustomFlowScreen.Chip> chips = new ArrayList<>();
   private final List<CustomFlowScreen.Chip> inspector = new ArrayList<>();
   private final List<CustomFlowScreen.Hit> nodeHits = new ArrayList<>();
   private final List<CustomFlowScreen.Hit> waveHits = new ArrayList<>();
   private final List<CustomFlowScreen.MapHit> mapHits = new ArrayList<>();
   private final List<CustomFlowScreen.Hit> templateHits = new ArrayList<>();
   private static final int[] PORT_COLORS = new int[]{
      -10499592,
      -868018,
      -8660849,
      -1015884,
      -4944654,
      -681394,
      -4661156,
      -8408321,
      -1019528,
      -11610430,
      -1515414,
      -2065424,
      -6623032,
      -25462,
      -3557121,
      -2572150
   };
   private final List<BlockPos> candidates = new ArrayList<>();
   private int scanned;
   private int lastMouseX;
   private int lastMouseY;
   @Nullable
   private CustomFlowDraft undo;
   private String notice = "";
   private long noticeAt;

   public CustomFlowScreen(CustomRecipeScreen var1) {
      super(Component.translatable("scc.gui.flow.title"));
      this.parent = var1;
      this.d = var1.flowDraft();
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.max(280, Math.min(this.width - 12, 440));
      this.panelH = Math.max(196, Math.min(this.height - 12, 262));
      this.panelW = Math.min(this.panelW, this.width);
      this.panelH = Math.min(this.panelH, this.height);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      int var1 = this.top + 20;
      this.tabsY = this.top + this.panelH - 46;
      this.chipsY = this.tabsY + 19;
      this.insY = this.tabsY - 27;
      int var2 = this.left + 6 + (int)((this.panelW - 12) * 0.56);
      this.seqX = this.left + 6;
      this.seqY = var1;
      this.seqW = var2 - this.seqX - 2;
      this.seqH = this.insY - 4 - var1;
      this.mapX = var2 + 2;
      this.mapY = var1;
      this.mapW = this.left + this.panelW - 6 - this.mapX;
      this.mapH = this.seqH;
      this.buildButtons();
      this.buildChips();
   }

   private void buildButtons() {
      this.buttons.clear();
      SccButton var1 = SccSettings.action(
         new SccButton(Component.translatable("scc.gui.flow.done").getString(), this::onClose),
         "check",
         Component.translatable("scc.gui.flow.done"),
         Component.translatable("scc.gui.flow.done.tip")
      );
      var1.bounds(this.left + this.panelW - 20, this.top + 3, 16, 14);
      this.buttons.add(var1);
      SccButton var2 = SccSettings.action(
         new SccButton(Component.translatable("scc.gui.flow.templates").getString(), () -> this.templatesOpen = !this.templatesOpen),
         "pattern",
         Component.translatable("scc.gui.flow.templates"),
         Component.translatable("scc.gui.flow.templates.tip")
      );
      var2.bounds(this.left + this.panelW - 38, this.top + 3, 16, 14);
      this.buttons.add(var2);
      int var3 = this.mapY + this.mapH - 19;
      SccButton var4 = new SccButton(Component.translatable("scc.gui.flow.linkmode").getString(), () -> {
         this.linkMode = !this.linkMode;
         this.scanned = 0;
      }).bounds(this.mapX + 3, var3, 18, 16);
      this.buttons.add(var4);
      SccButton var5 = SccSettings.action(
         new SccButton(Component.translatable("scc.gui.flow.rotate").getString(), () -> this.rotation = this.rotation + 1 & 3),
         "cycle",
         Component.translatable("scc.gui.flow.rotate"),
         Component.translatable("scc.gui.flow.rotate.tip")
      );
      var5.bounds(this.mapX + 23, var3, 18, 16);
      this.buttons.add(var5);
      SccButton var6 = SccSettings.action(
         new SccButton(Component.translatable("scc.gui.flow.spread").getString(), () -> this.setTarget(-1)),
         "area",
         Component.translatable("scc.gui.flow.spread"),
         Component.translatable("scc.gui.flow.spread.tip")
      );
      var6.bounds(this.mapX + 43, var3, 18, 16);
      this.buttons.add(var6);
      SccButton var7 = SccSettings.action(
         new SccButton(Component.translatable("scc.gui.flow.tomachine").getString(), () -> this.setTarget(0)),
         "place",
         Component.translatable("scc.gui.flow.tomachine"),
         Component.translatable("scc.gui.flow.tomachine.tip")
      );
      var7.bounds(this.mapX + 63, var3, 18, 16);
      this.buttons.add(var7);
      this.labelLink();
   }

   private void labelLink() {
      SccButton var1 = this.buttons.size() > 2 ? this.buttons.get(2) : null;
      if (var1 != null) {
         SccSettings.toggle(
            var1,
            this.linkMode ? "link" : "unlink",
            this.linkMode,
            "scc.gui.flow.linkmode",
            "scc.gui.flow.linkmode.tip",
            Component.translatable("scc.gui.flow.linkmode").getString()
         );
      }
   }

   private void buildChips() {
      this.chips.clear();
      this.allChips.clear();
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "clock",
               "scc.gui.flow.opt.delay",
               () -> seconds(this.d.waveDelay),
               (var1x, var2x) -> this.d.waveDelay = clamp(this.d.waveDelay + var1x * (var2x ? 100 : 10), 0, 12000),
               () -> this.d.waveDelay > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "lock_empty",
               "scc.gui.flow.opt.empty",
               () -> onOff(this.d.waitEmpty),
               (var1x, var2x) -> this.d.waitEmpty = !this.d.waitEmpty,
               () -> this.d.waitEmpty
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "lock_result",
               "scc.gui.flow.opt.maxwait",
               () -> this.d.maxWait == 0 ? tr("scc.gui.flow.unlimited") : this.d.maxWait + " s",
               (var1x, var2x) -> this.d.maxWait = clamp(this.d.maxWait + var1x * (var2x ? 60 : 5), 0, 3600),
               () -> this.d.maxWait > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "dir_out",
               "scc.gui.flow.opt.from",
               () -> this.d.resultFrom == 0 ? tr("scc.gui.flow.target.machine") : "#" + this.d.resultFrom,
               (var1x, var2x) -> this.d.resultFrom = wrap(this.d.resultFrom + var1x, 0, Math.max(0, this.portCount())),
               () -> this.d.resultFrom > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "rs_high",
               "scc.gui.flow.opt.rsout",
               () -> tr("scc.gui.flow.rsout." + this.d.redstoneOut),
               (var1x, var2x) -> this.d.redstoneOut = wrap(this.d.redstoneOut + var1x, 0, 2),
               () -> this.d.redstoneOut > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "rs_ignore",
               "scc.gui.flow.opt.rsin",
               () -> tr("scc.gui.flow.rsin." + this.d.redstoneIn),
               (var1x, var2x) -> this.d.redstoneIn = wrap(this.d.redstoneIn + var1x, 0, 2),
               () -> this.d.redstoneIn > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "energy",
               "scc.gui.flow.opt.energy",
               () -> this.d.energy == 0 ? tr("scc.gui.flow.off") : SccGui.shortNumber(this.d.energy) + " FE",
               (var1x, var2x) -> this.d.energy = energyStep(this.d.energy, var1x),
               () -> this.d.energy > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "cycle",
               "scc.gui.flow.opt.batch",
               () -> this.d.batch == 0 ? tr("scc.gui.flow.auto") : "x" + this.d.batch,
               (var1x, var2x) -> this.d.batch = clamp(this.d.batch + var1x * (var2x ? 8 : 1), 0, 64),
               () -> this.d.batch > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "clock",
               "scc.gui.flow.opt.cycle",
               () -> this.d.cycle == 0 ? tr("scc.gui.flow.off") : seconds(this.d.cycle),
               (var1x, var2x) -> this.d.cycle = clamp(this.d.cycle + var1x * (var2x ? 100 : 10), 0, 12000),
               () -> this.d.cycle > 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "flag",
               "scc.gui.flow.opt.priority",
               () -> (this.d.priority > 0 ? "+" : "") + this.d.priority,
               (var1x, var2x) -> this.d.priority = clamp(this.d.priority + var1x * (var2x ? 3 : 1), -9, 9),
               () -> this.d.priority != 0
            )
         );
      this.chips
         .add(
            new CustomFlowScreen.Chip(
               "rename",
               "scc.gui.flow.opt.name",
               () -> this.editingName ? this.typed + "_" : (this.d.name.isEmpty() ? tr("scc.gui.flow.none") : this.d.name),
               (var1x, var2x) -> {
                  if (var1x < 0) {
                     this.d.name = "";
                     this.editingName = false;
                  } else {
                     this.editingName = true;
                     this.typed = this.d.name;
                  }
               },
               () -> !this.d.name.isEmpty() || this.editingName
            )
         );
      this.chips.add(new CustomFlowScreen.Chip("eye", "scc.gui.flow.opt.icon", () -> this.d.icon == null ? tr("scc.gui.flow.auto") : "", (var1x, var2x) -> {
         if (var1x < 0) {
            this.d.icon = null;
         } else {
            if (this.minecraft != null) {
               this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
                  if (key != null) {
                     this.d.icon = key;
                     this.parent.markDirty();
                  }
               }));
            }
         }
      }, () -> this.d.icon != null));
      this.chips.add(new CustomFlowScreen.Chip("link", "scc.gui.flow.linkmode", () -> onOff(this.linkMode), (var1x, var2x) -> {
         this.linkMode = !this.linkMode;
         this.scanned = 0;
      }, () -> this.linkMode));
      this.chips.add(new CustomFlowScreen.Chip("trash", "scc.gui.flow.opt.cleartargets", () -> "", (var1x, var2x) -> {
         for (int var3 = 0; var3 < 18; var3++) {
            this.d.target[var3] = 0;
         }

         Arrays.fill(this.d.fluidTarget, 0);
      }, () -> false));
      int[] var1 = new int[]{0, 0, 0, 1, 2, 2, 3, 3, 2, 3, 4, 4, 1, 1};

      for (int var2 = 0; var2 < this.chips.size(); var2++) {
         this.chips.get(var2).group = var1[var2];
      }

      this.allChips.addAll(this.chips);
      this.layoutChips();
   }

   private void layoutChips() {
      this.chips.clear();

      for (CustomFlowScreen.Chip var2 : this.allChips) {
         if (var2.group == tab) {
            this.chips.add(var2);
         }
      }

      int var6 = Math.max(1, this.chips.size());
      int var7 = Math.min(170, (this.panelW - 12 - (var6 - 1) * 4) / var6);
      int var3 = this.left + 6 + (this.panelW - 12 - (var6 * var7 + (var6 - 1) * 4)) / 2;

      for (int var4 = 0; var4 < this.chips.size(); var4++) {
         CustomFlowScreen.Chip var5 = this.chips.get(var4);
         var5.x = var3 + var4 * (var7 + 4);
         var5.y = this.chipsY;
         var5.w = var7;
         var5.h = 22;
      }
   }

   public void showTab(int var1) {
      tab = Math.floorMod(var1, TABS.length);
      this.layoutChips();
   }

   private static int energyStep(int var0, int var1) {
      int[] var2 = new int[]{0, 1000, 5000, 10000, 50000, 100000, 250000, 500000, 1000000, 5000000, 10000000, 50000000, 100000000, 500000000, 1000000000};
      int var3 = 0;

      for (int var4 = 0; var4 < var2.length; var4++) {
         if (var2[var4] <= var0) {
            var3 = var4;
         }
      }

      return var2[clamp(var3 + var1, 0, var2.length - 1)];
   }

   private void buildInspector() {
      this.inspector.clear();
      if (this.selected >= 0) {
         boolean var1 = this.selected >= 100;
         int var2 = var1 ? this.selected - 100 : this.selected;
         this.inspector
            .add(
               new CustomFlowScreen.Chip(
                  "place", "scc.gui.flow.ins.target", () -> this.targetName(var1 ? this.d.fluidTarget[var2] : this.d.target[var2]), (var3x, var4x) -> {
                     if (var1) {
                        this.d.fluidTarget[var2] = wrap(this.d.fluidTarget[var2] + var3x, 0, Math.max(0, this.portCount()));
                     } else {
                        this.d.target[var2] = wrap(this.d.target[var2] + var3x, -1, Math.max(0, this.portCount()));
                     }
                  }, () -> (var1 ? this.d.fluidTarget[var2] : this.d.target[var2]) != 0
               )
            );
         if (!var1) {
            this.inspector
               .add(
                  new CustomFlowScreen.Chip(
                     "chest",
                     "scc.gui.flow.ins.slot",
                     () -> this.d.slot[var2] < 0 ? tr("scc.gui.flow.slot.any") : String.valueOf(this.d.slot[var2] + 1),
                     (var2x, var3x) -> this.d.slot[var2] = clamp(this.d.slot[var2] + var2x * (var3x ? 9 : 1), -1, 255),
                     () -> this.d.slot[var2] >= 0
                  )
               );
            this.inspector
               .add(
                  new CustomFlowScreen.Chip(
                     "order_first",
                     "scc.gui.flow.ins.wave",
                     () -> String.valueOf(this.d.wave[var2] + 1),
                     (var2x, var3x) -> this.d.wave[var2] = clamp(this.d.wave[var2] + var2x, 0, 3),
                     () -> this.d.wave[var2] > 0
                  )
               );
         }

         int var3 = this.left + 6 + this.nameWidth();
         int var4 = (this.left + this.panelW - 8 - var3 - (this.inspector.size() - 1) * 2) / Math.max(1, this.inspector.size());

         for (int var5 = 0; var5 < this.inspector.size(); var5++) {
            CustomFlowScreen.Chip var6 = this.inspector.get(var5);
            var6.x = var3 + var5 * (var4 + 2);
            var6.y = this.insY + 2;
            var6.w = var4;
            var6.h = 20;
         }
      }
   }

   @Nullable
   private CustomProcessingCalculatorBlockEntity be() {
      return this.parent.blockEntity();
   }

   private List<AdvancedProcessingCalculatorBlockEntity.Port> ports() {
      CustomProcessingCalculatorBlockEntity var1 = this.be();
      return var1 == null ? List.of() : var1.ports();
   }

   private int portCount() {
      return this.ports().size();
   }

   private static String tr(String var0, Object... var1) {
      return Component.translatable(var0, var1).getString();
   }

   private static String onOff(boolean var0) {
      return SccSettings.state(var0).getString();
   }

   private static String seconds(int var0) {
      return var0 == 0 ? "0 s" : String.format(Locale.ROOT, "%.1f s", var0 / 20.0);
   }

   private String targetName(int var1) {
      if (var1 == 0) {
         return tr("scc.gui.flow.target.machine");
      } else {
         return var1 == -1 ? tr("scc.gui.flow.target.spread.short") : "#" + var1 + (var1 > this.portCount() ? " ?" : "");
      }
   }

   private static int portColor(int var0) {
      return SccGui.GOOD;
   }

   private static int targetColor(int var0) {
      if (var0 == 0) {
         return SccGui.ACCENT;
      } else {
         return var0 == -1 ? SccGui.BASE_COLOR : portColor(var0 - 1);
      }
   }

   private void setTarget(int var1) {
      if (this.selected >= 0) {
         if (this.selected >= 100) {
            this.d.fluidTarget[this.selected - 100] = Math.max(0, var1);
         } else {
            this.d.target[this.selected] = var1;
         }

         this.parent.markDirty();
      }
   }

   private boolean[] used() {
      boolean[] var1 = new boolean[18];

      for (int var2 = 0; var2 < var1.length; var2++) {
         var1[var2] = this.parent.inputKey(var2) != null;
      }

      return var1;
   }

   private int lastWave() {
      int var1 = 0;

      for (int var2 = 0; var2 < 18; var2++) {
         if (this.parent.inputKey(var2) != null) {
            var1 = Math.max(var1, this.d.wave[var2]);
         }
      }

      return var1;
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      super.sccRender(var1, var2, var3, var4);
      if (this.selected >= 0 && this.selected < 100 && this.parent.inputKey(this.selected) == null) {
         this.selected = -1;
      }

      if (this.selected >= 100 && this.parent.fluidFieldId(this.selected - 100) == null) {
         this.selected = -1;
      }

      this.buildInspector();
      this.labelLink();
      long var5 = Util.getMillis();
      this.lastMouseX = var2;
      this.lastMouseY = var3;
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(var1, this.left + 1, this.top + 1, this.panelW - 2, 18);
      String var7 = tr("scc.gui.flow.title")
         + "  ·  "
         + tr("scc.gui.flow.recipe", this.parent.selectedSlot() + 1)
         + (this.d.name.isEmpty() ? "" : "  „" + this.d.name + "“");
      SccGui.clipped(var1, this.font, var7, this.left + 8, this.top + 6, this.panelW - 56, SccGui.ACCENT);
      this.renderSequence(var1, var2, var3, var5);
      this.renderMap(var1, var2, var3, var5);
      this.renderSelectionBeam(var1, var5);
      this.renderInspector(var1, var2, var3);
      this.renderTabs(var1, var2, var3);
      this.renderChips(var1, this.chips, var2, var3);
      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);
      if (this.dragging && this.dragField >= 0) {
         StackKey var8 = this.parent.inputKey(this.dragField);
         if (var8 != null) {
            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 400.0F);
            var1.renderItem(var8.display(), var2 - 8, var3 - 8);
            var1.pose().popPose();
         }
      }

      if (this.templatesOpen) {
         this.renderTemplates(var1, var2, var3);
      } else {
         this.renderTooltips(var1, var2, var3);
      }
   }

   private void renderSequence(GuiGraphics var1, int var2, int var3, long var4) {
      SccGui.inset(var1, this.seqX, this.seqY, this.seqW, this.seqH);
      var1.drawString(this.font, tr("scc.gui.flow.sequence").toUpperCase(Locale.ROOT), this.seqX + 4, this.seqY + 3, SccGui.MUTED, false);
      this.nodeHits.clear();
      this.waveHits.clear();
      int var6 = this.lastWave();
      int var7 = var6 + 1 + (var6 < 3 ? 1 : 0);
      byte var8 = 54;
      byte var9 = 16;
      int var10 = Math.max(24, (this.seqW - 8 - var8 - var7 * var9) / var7);
      int var11 = this.seqY + 14;
      int var12 = this.seqY + this.seqH - 4;
      int var13 = this.seqX + 4;
      int var14 = (var11 + var12) / 2;

      for (int var15 = 0; var15 < var7; var15++) {
         boolean var16 = var15 > var6;
         boolean var17 = this.dragging && var2 >= var13 && var2 < var13 + var10 && var3 >= var11 && var3 < var12;
         int var18 = var17 ? SccGui.ACCENT & 16777215 | 805306368 : (var16 ? 0 : SccGui.ROW_ALT);
         if (var18 >>> 24 != 0) {
            var1.fill(var13, var11, var13 + var10, var12, var18);
         }

         if (var16) {
            dashedRect(var1, var13, var11, var10, var12 - var11, SccGui.BORDER, var4);
         }

         String var19 = var16 ? tr("scc.gui.flow.newwave") : tr("scc.gui.flow.wave", var15 + 1);
         int var20 = Math.min(this.font.width(var19), var10 - 2);
         SccGui.fitted(var1, this.font, var19, var13 + Math.max(1, (var10 - var20) / 2), var11 + 2, var10 - 2, var16 ? SccGui.MUTED : SccGui.TEXT);
         this.waveHits.add(new CustomFlowScreen.Hit(var15, var13, var11, var10, var12 - var11));
         if (var16) {
            int var38 = (int)(90.0 + 60.0 * Math.sin(var4 / 300.0));
            var1.drawString(this.font, "+", var13 + var10 / 2 - 2, var14 - 4, var38 << 24 | SccGui.ACCENT & 16777215, false);
         } else {
            ArrayList<Integer> var21 = new ArrayList<>();

            for (int var22 = 0; var22 < 18; var22++) {
               if (this.parent.inputKey(var22) != null && this.d.wave[var22] == var15) {
                  var21.add(var22);
               }
            }

            if (var15 == 0) {
               for (int var40 = 0; var40 < 2; var40++) {
                  if (this.parent.fluidFieldId(var40) != null) {
                     var21.add(100 + var40);
                  }
               }
            }

            int var41 = Math.max(1, (var10 - 2) / 21);
            int var23 = (var21.size() + var41 - 1) / var41;
            int var24 = var23 * 27 <= var12 - var11 - 22 ? 27 : 23;
            int var25 = var23 * var24;
            int var26 = Math.max(var11 + 19, var14 - var25 / 2 + 6);
            int var27 = Math.min(var41, var21.size()) * 21;
            int var28 = var13 + (var10 - var27) / 2 + 2;

            for (int var29 = 0; var29 < var21.size(); var29++) {
               int var30 = var28 + var29 % var41 * 21;
               int var31 = var26 + var29 / var41 * var24;
               if (var31 + 18 > var12) {
                  break;
               }

               this.renderNode(var1, var21.get(var29), var30, var31, var2, var3, var4);
            }
         }

         var13 += var10;
         boolean var39 = var15 + 1 > var6 && var15 + 1 < var7;
         this.flowArrow(var1, var13 + 2, var14, var9 - 4, var39 ? SccGui.BORDER : SccGui.ACCENT, var4, !var39);
         if (var15 < var6) {
            String var42 = this.d.waveDelay > 0 ? "+" + seconds(this.d.waveDelay).replace(" ", "") : "";
            if (!var42.isEmpty()) {
               var1.pose().pushPose();
               var1.pose().translate(var13 + var9 / 2.0F, var14 - 12, 0.0F);
               var1.pose().scale(0.75F, 0.75F, 1.0F);
               var1.drawString(this.font, var42, -this.font.width(var42) / 2, 0, SccGui.WARN, false);
               var1.pose().popPose();
            }

            if (this.d.waitEmpty) {
               SccIcons.draw(var1, "lock_empty", var13 + var9 / 2 - 4, var14 + 5, 8, 8, SccIcons.Look.NORMAL);
            }
         }

         var13 += var9;
      }

      int var33 = var13 + (var8 - 22) / 2;
      int var34 = var14 - 22;
      var1.drawString(
         this.font, tr("scc.gui.flow.machine"), var13 + Math.max(0, (var8 - this.font.width(tr("scc.gui.flow.machine"))) / 2), var11 + 2, SccGui.TEXT, false
      );
      SccGui.raised(var1, var33, var34, 22, 22, SccGui.BTN_TOP, SccGui.BTN_BOT, SccGui.ACCENT);
      var1.renderItem(this.machineStack(), var33 + 3, var34 + 3);
      if (this.d.redstoneOut > 0) {
         float var35 = (float)(0.5 + 0.5 * Math.sin(var4 / (this.d.redstoneOut == 1 ? 120.0 : 400.0)));
         SccIcons.draw(var1, "rs_high", var33 + 15, var34 - 7, 12, 12, var35 > 0.3F ? SccIcons.Look.NORMAL : SccIcons.Look.DIM);
      }

      if (this.d.redstoneIn > 0) {
         SccIcons.draw(var1, this.d.redstoneIn == 1 ? "rs_high" : "rs_low", var33 - 6, var34 - 7, 12, 12, SccIcons.Look.DIM);
      }

      int var36 = var34 + 30;
      this.flowArrowDown(var1, var33 + 11, var34 + 23, 6, SccGui.GOOD, var4);
      SccGui.slot(var1, var33 + 2, var36);
      StackKey var37 = this.parent.mainOutput();
      if (var37 != null) {
         var1.renderItem(var37.display(), var33 + 3, var36 + 1);
      }

      if (this.d.resultFrom > 0) {
         this.badge(var1, var33 + 14, var36 - 3, "#" + this.d.resultFrom, portColor(this.d.resultFrom - 1));
      }

      this.nodeHits.add(new CustomFlowScreen.Hit(-10, var33, var34, 22, 22));
      this.nodeHits.add(new CustomFlowScreen.Hit(-11, var33 + 2, var36, 18, 18));
   }

   private ItemStack machineStack() {
      CustomProcessingCalculatorBlockEntity var1 = this.be();
      if (var1 != null && this.minecraft != null && this.minecraft.level != null) {
         BlockState var2 = this.minecraft.level.getBlockState(var1.machinePos());
         ItemStack var3 = new ItemStack(var2.getBlock().asItem());
         return var3.isEmpty() ? new ItemStack(Items.FURNACE) : var3;
      } else {
         return new ItemStack(Items.FURNACE);
      }
   }

   private void renderNode(GuiGraphics var1, int var2, int var3, int var4, int var5, int var6, long var7) {
      boolean var9 = var2 >= 100;
      int var10 = var9 ? this.d.fluidTarget[var2 - 100] : this.d.target[var2];
      int var11 = targetColor(var10);
      boolean var12 = var2 == this.selected;
      boolean var13 = var5 >= var3 && var5 < var3 + 18 && var6 >= var4 && var6 < var4 + 18;
      SccGui.slot(var1, var3, var4);
      var1.fill(var3 + 1, var4 + 16, var3 + 17, var4 + 18, var11);
      if (var12) {
         int var14 = (int)(160.0 + 90.0 * Math.sin(var7 / 180.0));
         int var15 = Math.max(0, Math.min(255, var14)) << 24 | var11 & 16777215;
         var1.fill(var3 + 1, var4 + 1, var3 + 17, var4 + 16, var11 & 16777215 | 939524096);
         SccGui.outline(var1, var3 - 1, var4 - 1, 20, 20, var15);
         SccGui.outline(var1, var3 - 2, var4 - 2, 22, 22, var15);
      } else if (var13) {
         SccGui.outline(var1, var3 - 1, var4 - 1, 20, 20, SccGui.BORDER);
      }

      if (!this.dragging || var2 != this.dragField) {
         if (var9) {
            Fluid var16 = this.parent.fluidOfField(var2 - 100);
            if (var16 != null) {
               SccGui.fluidIcon(var1, this.font, var16, var3 + 1, var4 + 1, 0L);
            }
         } else {
            StackKey var17 = this.parent.inputKey(var2);
            if (var17 != null) {
               var1.renderItem(var17.display(), var3 + 1, var4 + 1);
               int var18 = this.parent.inputCount(var2);
               if (var18 > 1) {
                  SccGui.count(var1, this.font, var3, var4, SccGui.shortNumber(var18));
               }

               if (this.parent.inputKeep(var2)) {
                  var1.fill(var3 + 1, var4 + 1, var3 + 5, var4 + 2, SccGui.WARN);
                  var1.fill(var3 + 1, var4 + 1, var3 + 2, var4 + 5, SccGui.WARN);
               }
            }
         }
      }

      this.smallBadge(var1, var3 + 1, var4 - 7, var10 == 0 ? "→M" : (var10 == -1 ? "→*" : "→#" + var10), var11);
      if (!var9 && this.d.slot[var2] >= 0) {
         var1.pose().pushPose();
         var1.pose().translate(var3 + 1, var4 + 11, 200.0F);
         var1.pose().scale(0.5F, 0.5F, 1.0F);
         var1.drawString(this.font, "s" + (this.d.slot[var2] + 1), 0, 0, SccGui.TEXT, true);
         var1.pose().popPose();
      }

      this.nodeHits.add(new CustomFlowScreen.Hit(var2, var3, var4, 18, 18));
   }

   private void badge(GuiGraphics var1, int var2, int var3, String var4, int var5) {
      int var6 = this.font.width(var4) + 3;
      var1.pose().pushPose();
      var1.pose().translate(0.0F, 0.0F, 250.0F);
      var1.fill(var2, var3, var2 + var6, var3 + 9, SccGui.BADGE_BG);
      var1.fill(var2, var3 + 8, var2 + var6, var3 + 9, var5);
      var1.drawString(this.font, var4, var2 + 2, var3, var5, false);
      var1.pose().popPose();
   }

   private void smallBadge(GuiGraphics var1, int var2, int var3, String var4, int var5) {
      var1.pose().pushPose();
      var1.pose().translate(var2, var3, 0.0F);
      var1.pose().scale(0.75F, 0.75F, 1.0F);
      this.badge(var1, 0, 0, var4, var5);
      var1.pose().popPose();
   }

   private void flowArrow(GuiGraphics var1, int var2, int var3, int var4, int var5, long var6, boolean var8) {
      if (var4 >= 4) {
         int var9 = var5 & 16777215 | 1610612736;
         var1.fill(var2, var3, var2 + var4 - 3, var3 + 1, var9);
         var1.fill(var2 + var4 - 3, var3 - 2, var2 + var4 - 2, var3 + 3, var5);
         var1.fill(var2 + var4 - 2, var3 - 1, var2 + var4 - 1, var3 + 2, var5);
         var1.fill(var2 + var4 - 1, var3, var2 + var4, var3 + 1, var5);
         if (var8) {
            int var10 = (int)(var6 / 60L % 6L);

            for (int var11 = var2 + var10; var11 < var2 + var4 - 4; var11 += 6) {
               var1.fill(var11, var3, var11 + 2, var3 + 1, var5);
            }
         }
      }
   }

   private void flowArrowDown(GuiGraphics var1, int var2, int var3, int var4, int var5, long var6) {
      int var8 = var5 & 16777215 | 1610612736;
      var1.fill(var2, var3, var2 + 1, var3 + var4, var8);
      int var9 = (int)(var6 / 80L % 4L);
      var1.fill(var2, var3 + var9, var2 + 1, var3 + var9 + 2, var5);
      var1.fill(var2 - 1, var3 + var4 - 1, var2 + 2, var3 + var4, var5);
   }

   private static void dashedRect(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, long var6) {
      int var8 = (int)(var6 / 120L % 6L);

      for (int var9 = -var8; var9 < var3; var9 += 6) {
         int var10 = Math.max(0, var9);
         int var11 = Math.min(var3, var9 + 3);
         if (var11 > var10) {
            var0.fill(var1 + var10, var2, var1 + var11, var2 + 1, var5);
            var0.fill(var1 + var3 - var11, var2 + var4 - 1, var1 + var3 - var10, var2 + var4, var5);
         }
      }

      for (int var12 = -var8; var12 < var4; var12 += 6) {
         int var13 = Math.max(0, var12);
         int var14 = Math.min(var4, var12 + 3);
         if (var14 > var13) {
            var0.fill(var1 + var3 - 1, var2 + var13, var1 + var3, var2 + var14, var5);
            var0.fill(var1, var2 + var4 - var14, var1 + 1, var2 + var4 - var13, var5);
         }
      }
   }

   private void scan() {
      this.candidates.clear();
      CustomProcessingCalculatorBlockEntity var1 = this.be();
      if (var1 != null && this.minecraft != null && this.minecraft.level != null) {
         ClientLevel var2 = this.minecraft.level;
         BlockPos var3 = var1.getBlockPos();
         BlockPos var4 = var1.machinePos();
         byte var5 = 6;

         for (BlockPos var7 : BlockPos.betweenClosed(var3.offset(-var5, -var5, -var5), var3.offset(var5, var5, var5))) {
            if (!var7.equals(var3) && !var7.equals(var4) && var2.isLoaded(var7)) {
               BlockEntity var8 = var2.getBlockEntity(var7);
               if (var8 != null) {
                  ResourceLocation var9 = BuiltInRegistries.BLOCK.getKey(var2.getBlockState(var7).getBlock());
                  if (!"scc".equals(var9.getNamespace())) {
                     this.candidates.add(var7.immutable());
                  }
               }
            }
         }

         this.candidates.sort(Comparator.comparingDouble(var1x -> var1x.distSqr(var3)));
         if (this.candidates.size() > 48) {
            this.candidates.subList(48, this.candidates.size()).clear();
         }
      }
   }

   private void renderMap(GuiGraphics var1, int var2, int var3, long var4) {
      SccGui.inset(var1, this.mapX, this.mapY, this.mapW, this.mapH);
      int var6 = this.mapX + 4;
      int var7 = this.mapW - 8;
      String var8 = "→M " + tr("scc.gui.flow.legend.machine") + "  →#n " + tr("scc.gui.flow.legend.port") + "  →* " + tr("scc.gui.flow.legend.spread");
      if (this.font.width(var8) * 0.75F > var7) {
         var1.drawString(this.font, tr("scc.gui.flow.targets").toUpperCase(Locale.ROOT), this.mapX + 4, this.mapY + 3, SccGui.MUTED, false);
      } else {
         var1.pose().pushPose();
         var1.pose().translate(var6, this.mapY + 4, 0.0F);
         var1.pose().scale(0.75F, 0.75F, 1.0F);
         String var9 = "→M " + tr("scc.gui.flow.legend.machine");
         String var10 = "  →#n " + tr("scc.gui.flow.legend.port");
         String var11 = "  →* " + tr("scc.gui.flow.legend.spread");
         int var12 = this.font.width(var9 + var10 + var11);
         if (var12 * 0.75F <= var7) {
            var1.drawString(this.font, var9, 0, 0, SccGui.ACCENT, false);
            var1.drawString(this.font, var10, this.font.width(var9), 0, SccGui.GOOD, false);
            var1.drawString(this.font, var11, this.font.width(var9 + var10), 0, SccGui.BASE_COLOR, false);
         }

         var1.pose().popPose();
      }

      this.mapHits.clear();
      CustomProcessingCalculatorBlockEntity var35 = this.be();
      if (var35 != null && this.minecraft != null && this.minecraft.level != null) {
         if (this.linkMode && this.scanned-- <= 0) {
            this.scan();
            this.scanned = 20;
         }

         BlockPos var36 = var35.getBlockPos();
         ArrayList<CustomFlowScreen.Placed> var37 = new ArrayList<>();
         var37.add(new CustomFlowScreen.Placed(-2, var36, 0, 0, 0));
         BlockPos var38 = var35.machinePos();
         var37.add(this.placed(-1, var38, var36));
         List<AdvancedProcessingCalculatorBlockEntity.Port> var13 = var35.ports();
         HashSet<BlockPos> var14 = new HashSet<>();

         for (int var15 = 0; var15 < var13.size(); var15++) {
            BlockPos var16 = var35.portPos(var13.get(var15));
            if (var14.add(var16)) {
               var37.add(this.placed(var15, var16, var36));
            }
         }

         if (this.linkMode) {
            for (int var39 = 0; var39 < this.candidates.size(); var39++) {
               BlockPos var41 = this.candidates.get(var39);
               if (!var14.contains(var41)) {
                  var37.add(this.placed(100 + var39, var41, var36));
               }
            }
         }

         int var40 = Integer.MAX_VALUE;
         int var42 = Integer.MIN_VALUE;
         int var17 = Integer.MAX_VALUE;
         int var18 = Integer.MIN_VALUE;

         for (CustomFlowScreen.Placed var20 : var37) {
            int var21 = var20.rx() - var20.rz();
            int var22 = var20.rx() + var20.rz() - 2 * var20.ry();
            var40 = Math.min(var40, var21);
            var42 = Math.max(var42, var21);
            var17 = Math.min(var17, var22);
            var18 = Math.max(var18, var22);
         }

         int var43 = this.mapW - 28;
         int var44 = this.mapH - 46;
         float var45 = Math.min((float)var43 / Math.max(1, var42 - var40), 2.0F * var44 / Math.max(1, var18 - var17));
         var45 = Math.max(4.0F, Math.min(16.0F, var45));
         float var47 = this.mapX + this.mapW / 2.0F - (var40 + var42) / 2.0F * var45;
         float var23 = this.mapY + 16 + (this.mapH - 34) / 2.0F - (var17 + var18) / 2.0F * var45 / 2.0F;
         var37.sort(Comparator.<CustomFlowScreen.Placed>comparingInt(var0 -> var0.rx() + var0.rz()).thenComparingInt(CustomFlowScreen.Placed::ry));
         var1.enableScissor(this.mapX + 1, this.mapY + 12, this.mapX + this.mapW - 1, this.mapY + this.mapH - 18);

         for (CustomFlowScreen.Placed var25 : var37) {
            int var26 = Math.round(var47 + (var25.rx() - var25.rz()) * var45);
            int var27 = Math.round(var23 + (var25.rx() + var25.rz()) * var45 / 2.0F - var25.ry() * var45);
            diamond(
               var1,
               var26,
               var27 + 7,
               Math.max(5, Math.round(var45)),
               var25.id() >= 100 ? 587202559 : (var25.id() >= 0 ? portColor(var25.id()) & 16777215 | 1073741824 : 822083583)
            );
         }

         int var48 = Math.round(var47);
         int var49 = Math.round(var23);

         for (CustomFlowScreen.Placed var52 : var37) {
            if (var52.id() >= 0 && var52.id() < 100) {
               int var28 = Math.round(var47 + (var52.rx() - var52.rz()) * var45);
               int var29 = Math.round(var23 + (var52.rx() + var52.rz()) * var45 / 2.0F - var52.ry() * var45);
               boolean var30 = this.selectedTargets(var52.id());
               if (var30) {
                  beam(var1, var48, var49, var28, var29, portColor(var52.id()), var4, true);
               }
            }
         }

         CustomFlowScreen.Placed var51 = var37.stream().filter(var0 -> var0.id() == -1).findFirst().orElse(null);
         if (var51 != null) {
            int var53 = Math.round(var47 + (var51.rx() - var51.rz()) * var45);
            int var55 = Math.round(var23 + (var51.rx() + var51.rz()) * var45 / 2.0F - var51.ry() * var45);
            if (this.selected >= 0 && this.currentTarget() == 0) {
               beam(var1, var48, var49, var53, var55, SccGui.ACCENT, var4, true);
            }
         }

         ClientLevel var54 = this.minecraft.level;

         for (CustomFlowScreen.Placed var57 : var37) {
            int var58 = Math.round(var47 + (var57.rx() - var57.rz()) * var45);
            int var31 = Math.round(var23 + (var57.rx() + var57.rz()) * var45 / 2.0F - var57.ry() * var45);
            ItemStack var32 = var57.id() == -2
               ? new ItemStack(var54.getBlockState(var36).getBlock().asItem())
               : new ItemStack(var54.getBlockState(var57.pos()).getBlock().asItem());
            boolean var33 = var2 >= var58 - 9 && var2 < var58 + 9 && var3 >= var31 - 9 && var3 < var31 + 9;
            if (var57.id() >= 100) {
               if (!var32.isEmpty()) {
                  var1.renderItem(var32, var58 - 8, var31 - 8);
               }

               var1.pose().pushPose();
               var1.pose().translate(0.0F, 0.0F, 220.0F);
               var1.fill(var58 - 8, var31 - 8, var58 + 8, var31 + 8, var33 ? 822083583 : -1879048192 | SccGui.BG & 16777215);
               if (var33) {
                  SccGui.outline(var1, var58 - 9, var31 - 9, 18, 18, SccGui.GOOD);
               }

               var1.pose().popPose();
            } else {
               if (!var32.isEmpty()) {
                  var1.renderItem(var32, var58 - 8, var31 - 8);
               } else {
                  var1.fill(var58 - 6, var31 - 6, var58 + 6, var31 + 6, SccGui.BORDER);
               }

               if (var33 || var57.id() >= 0 && this.selectedTargets(var57.id()) || var57.id() == -1 && this.selected >= 0 && this.currentTarget() == 0) {
                  int var34 = var57.id() >= 0 ? portColor(var57.id()) : SccGui.ACCENT;
                  var1.pose().pushPose();
                  var1.pose().translate(0.0F, 0.0F, 220.0F);
                  SccGui.outline(var1, var58 - 9, var31 - 9, 18, 18, var34);
                  var1.pose().popPose();
               }

               if (var57.id() >= 0) {
                  this.smallBadge(var1, var58 + 5, var31 - 10, "#" + (var57.id() + 1), portColor(var57.id()));
               }

               if (var57.id() == -1) {
                  this.smallBadge(var1, var58 + 5, var31 - 10, "M", SccGui.ACCENT);
               }

               if (var57.id() >= 0 && this.d.resultFrom == var57.id() + 1) {
                  var1.pose().pushPose();
                  var1.pose().translate(0.0F, 0.0F, 230.0F);
                  this.flowArrowDown(var1, var58 - 6, var31 + 6, 5, SccGui.GOOD, var4);
                  var1.pose().popPose();
               }
            }

            this.mapHits.add(new CustomFlowScreen.MapHit(var57.id(), var57.pos(), var58, var31));
         }

         var1.disableScissor();
         if (var13.isEmpty() && !this.linkMode) {
            SccGui.wrapped(
               var1, this.font, Component.translatable("scc.gui.flow.map.empty"), this.mapX + 6, this.mapY + this.mapH - 52, this.mapW - 12, 3, SccGui.MUTED
            );
         } else if (this.linkMode) {
            SccGui.clipped(
               var1, this.font, tr("scc.gui.flow.map.linking", var13.size(), 16), this.mapX + 86, this.mapY + this.mapH - 14, this.mapW - 90, SccGui.GOOD
            );
         } else {
            SccGui.clipped(
               var1, this.font, tr("scc.gui.flow.map.count", var13.size()), this.mapX + 86, this.mapY + this.mapH - 14, this.mapW - 90, SccGui.MUTED
            );
         }
      }
   }

   private CustomFlowScreen.Placed placed(int var1, BlockPos var2, BlockPos var3) {
      int var4 = var2.getX() - var3.getX();
      int var5 = var2.getY() - var3.getY();
      int var6 = var2.getZ() - var3.getZ();

      for (int var7 = 0; var7 < this.rotation; var7++) {
         int var8 = -var6;
         var6 = var4;
         var4 = var8;
      }

      return new CustomFlowScreen.Placed(var1, var2, var4, var5, var6);
   }

   private int currentTarget() {
      if (this.selected < 0) {
         return Integer.MIN_VALUE;
      } else {
         return this.selected >= 100 ? this.d.fluidTarget[this.selected - 100] : this.d.target[this.selected];
      }
   }

   private boolean selectedTargets(int var1) {
      int var2 = this.currentTarget();
      return var2 == var1 + 1 || var2 == -1;
   }

   private static void diamond(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      int var5 = Math.max(2, var3 / 2);

      for (int var6 = 0; var6 < var5; var6++) {
         int var7 = (var6 + 1) * 2;
         var0.fill(var1 - var7, var2 - var5 + var6, var1 + var7, var2 - var5 + var6 + 1, var4);
         var0.fill(var1 - var7, var2 + var5 - var6 - 1, var1 + var7, var2 + var5 - var6, var4);
      }
   }

   private static void beam(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, long var6, boolean var8) {
      double var9 = Math.hypot(var3 - var1, var4 - var2);
      if (!(var9 < 1.0)) {
         int var11 = (int)var9;
         int var12 = var5 & 16777215 | (var8 ? -1879048192 : 1073741824);
         double var13 = var8 ? 30.0 : 70.0;
         int var15 = (int)(var6 / var13 % 8.0);

         for (byte var16 = 0; var16 <= var11; var16 += 2) {
            int var17 = (int)Math.round(var1 + (var3 - var1) * (var16 / var9));
            int var18 = (int)Math.round(var2 + (var4 - var2) * (var16 / var9));
            boolean var19 = var16 / 2 % 4 == var15 % 4;
            var0.fill(var17, var18, var17 + 1, var18 + 1, var19 ? var5 : var12);
            if (var8 && var19) {
               var0.fill(var17 - 1, var18, var17 + 2, var18 + 1, var5);
            }
         }
      }
   }

   private void renderInspector(GuiGraphics var1, int var2, int var3) {
      SccGui.inset(var1, this.left + 6, this.insY, this.panelW - 12, 24);
      long var4 = Util.getMillis() - this.noticeAt;
      if (!this.notice.isEmpty() && var4 < 5000L) {
         int var9 = var4 < 4000L ? 255 : (int)(255L * (5000L - var4) / 1000L);
         SccIcons.draw(var1, "check", this.left + 10, this.insY + 6, 12, 12, SccIcons.Look.NORMAL);
         SccGui.fitted(var1, this.font, this.notice, this.left + 26, this.insY + 8, this.panelW - 36, Math.max(8, var9) << 24 | SccGui.GOOD & 16777215);
      } else if (this.selected < 0) {
         SccGui.clipped(var1, this.font, tr("scc.gui.flow.pick"), this.left + 11, this.insY + 8, this.panelW - 24, SccGui.MUTED);
      } else {
         boolean var6 = this.selected >= 100;
         String var7;
         if (var6) {
            Fluid var8 = this.parent.fluidOfField(this.selected - 100);
            if (var8 != null) {
               SccGui.fluidIcon(var1, this.font, var8, this.left + 9, this.insY + 4, 0L);
            }

            var7 = var8 == null ? "?" : fluidName(var8);
         } else {
            StackKey var10 = this.parent.inputKey(this.selected);
            if (var10 != null) {
               var1.renderItem(var10.display(), this.left + 9, this.insY + 4);
            }

            var7 = var10 == null ? "?" : this.parent.inputCount(this.selected) + "x " + RecipeUtil.nameOf(var10);
         }

         SccGui.clipped(var1, this.font, var7, this.left + 29, this.insY + 8, this.nameWidth() - 26, SccGui.TEXT);
         this.renderChips(var1, this.inspector, var2, var3);
      }
   }

   private int nameWidth() {
      return Math.max(60, Math.min(150, (this.panelW - 12) * 34 / 100));
   }

   private void renderChips(GuiGraphics var1, List<CustomFlowScreen.Chip> var2, int var3, int var4) {
      for (CustomFlowScreen.Chip var6 : var2) {
         boolean var7 = var6.over(var3, var4);
         boolean var8 = var6.on.get();
         SccGui.raised(
            var1,
            var6.x,
            var6.y,
            var6.w,
            var6.h,
            var7 ? SccGui.BTN_HOVER_TOP : (var8 ? SccGui.BTN_SEL_TOP : SccGui.BTN_TOP),
            var7 ? SccGui.BTN_HOVER_BOT : (var8 ? SccGui.BTN_SEL_BOT : SccGui.BTN_BOT),
            var8 ? SccGui.TAB_SEL_EDGE : SccGui.BORDER
         );
         String var9 = var6.icon;
         if (var6.titleKey.equals("scc.gui.flow.opt.rsin")) {
            var9 = this.d.redstoneIn == 1 ? "rs_high" : (this.d.redstoneIn == 2 ? "rs_low" : "rs_ignore");
         }

         int var10 = var6.y + (var6.h - 12) / 2;
         int var11 = var6.y + (var6.h - 8) / 2;
         SccIcons.draw(var1, var9, var6.x + 4, var10, 12, 12, var8 ? SccIcons.Look.NORMAL : SccIcons.Look.DIM);
         int var12 = var6.x + 19;
         String var13 = tr(var6.titleKey);
         String var14 = this.font.width(var13) + this.font.width(var6.value.get()) + 30 <= var6.w ? var13 : tr(var6.titleKey + ".short");
         if (var6.titleKey.equals("scc.gui.flow.opt.icon") && this.d.icon != null) {
            SccGui.clipped(var1, this.font, var14, var12, var11, var6.w - 40, var8 ? SccGui.BTN_SEL_TEXT & -1325400065 : SccGui.MUTED);
            var1.pose().pushPose();
            var1.pose().translate(var6.x + var6.w - 19, var6.y + (var6.h - 15) / 2, 0.0F);
            var1.pose().scale(0.9F, 0.9F, 1.0F);
            var1.renderItem(this.d.icon.display(), 0, 0);
            var1.pose().popPose();
         } else {
            String var15 = var6.value.get();
            int var16 = Math.min(this.font.width(var15), var6.w - 23);
            int var17 = var6.w - 23 - var16 - 6;
            if (var17 > 12) {
               SccGui.clipped(var1, this.font, var14, var12, var11, var17, var8 ? SccGui.BTN_SEL_TEXT & -1325400065 : SccGui.MUTED);
            }

            SccGui.clipped(var1, this.font, var15, var6.x + var6.w - 5 - var16, var11, var16 + 1, var8 ? SccGui.BTN_SEL_TEXT : SccGui.TEXT);
         }
      }
   }

   private void renderTabs(GuiGraphics var1, int var2, int var3) {
      this.tabHits.clear();
      int var4 = TABS.length;
      int var5 = (this.panelW - 12 - (var4 - 1) * 3) / var4;

      for (int var6 = 0; var6 < var4; var6++) {
         int var7 = this.left + 6 + var6 * (var5 + 3);
         boolean var8 = var2 >= var7 && var2 < var7 + var5 && var3 >= this.tabsY && var3 < this.tabsY + 17;
         SccGui.tab(var1, var7, this.tabsY, var5, 17, var6 == tab, var8);
         boolean var9 = false;

         for (CustomFlowScreen.Chip var11 : this.allChips) {
            if (var11.group == var6 && var11.on.get()) {
               var9 = true;
            }
         }

         String var13 = tr("scc.gui.flow.tab." + TABS[var6]);
         int var14 = Math.min(this.font.width(var13), var5 - (var9 ? 12 : 6));
         int var12 = var7 + (var5 - var14 - (var9 ? 6 : 0)) / 2;
         SccGui.clipped(var1, this.font, var13, var12, this.tabsY + 5, var14 + 1, var6 == tab ? SccGui.TEXT : SccGui.MUTED);
         if (var9) {
            var1.fill(var12 + var14 + 3, this.tabsY + 7, var12 + var14 + 6, this.tabsY + 10, SccGui.BASE_COLOR);
         }

         this.tabHits.add(new CustomFlowScreen.Hit(var6, var7, this.tabsY, var5, 17));
      }
   }

   private void renderSelectionBeam(GuiGraphics var1, long var2) {
      if (!this.dragging) {
         CustomFlowScreen.Hit var4 = null;

         for (CustomFlowScreen.Hit var6 : this.nodeHits) {
            if (var6.id() >= 0 && var6.over(this.lastMouseX, this.lastMouseY)) {
               var4 = var6;
            }
         }

         if (var4 == null) {
            for (CustomFlowScreen.Hit var17 : this.nodeHits) {
               if (var17.id() == this.selected) {
                  var4 = var17;
               }
            }
         }

         if (var4 != null) {
            int var16 = var4.id() >= 100 ? this.d.fluidTarget[var4.id() - 100] : this.d.target[var4.id()];
            int var18 = targetColor(var16);
            float var7 = (float)(0.5 + 0.5 * Math.sin(var2 / 160.0));
            int var8 = this.mapX + 2;
            int var9 = Math.max(this.mapY + 14, Math.min(this.mapY + this.mapH - 22, var4.y() + 9));
            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 260.0F);
            var1.fill(var8, var9 - 2, var8 + 1, var9 + 3, var18);
            var1.fill(var8 + 1, var9 - 1, var8 + 2, var9 + 2, var18);
            var1.enableScissor(this.mapX + 1, this.mapY + 12, this.mapX + this.mapW - 1, this.mapY + this.mapH - 20);

            for (CustomFlowScreen.MapHit var11 : this.mapHits) {
               boolean var12 = var16 == -1 ? var11.id() >= 0 && var11.id() < 100 : (var16 == 0 ? var11.id() == -1 : var11.id() == var16 - 1);
               if (var12) {
                  if (var16 != -1) {
                     beam(var1, var8 + 2, var9, var11.x() - 10, var11.y(), var18, var2, true);
                     beam(var1, var8 + 2, var9 + 1, var11.x() - 10, var11.y() + 1, var18, var2, true);
                  }

                  int var13 = 10 + Math.round(var7 * 2.0F);
                  int var14 = (int)(110.0F + 140.0F * var7);
                  SccGui.outline(var1, var11.x() - var13, var11.y() - var13, 2 * var13, 2 * var13, var14 << 24 | var18 & 16777215);
                  SccGui.outline(var1, var11.x() - var13 - 1, var11.y() - var13 - 1, 2 * var13 + 2, 2 * var13 + 2, var14 / 3 << 24 | var18 & 16777215);
               }
            }

            var1.disableScissor();
            var1.pose().popPose();
         }
      }
   }

   private void renderTemplates(GuiGraphics var1, int var2, int var3) {
      this.templateHits.clear();
      short var4 = 190;
      int var5 = CustomFlowDraft.TEMPLATES.length * 16 + 18;
      int var6 = this.left + this.panelW - var4 - 6;
      int var7 = this.top + 19;
      var1.pose().pushPose();
      var1.pose().translate(0.0F, 0.0F, 500.0F);
      SccGui.panel(var1, var6, var7, var4, var5, SccGui.PANEL);
      var1.drawString(this.font, tr("scc.gui.flow.templates"), var6 + 6, var7 + 5, SccGui.ACCENT, false);
      String var8 = null;

      for (int var9 = 0; var9 < CustomFlowDraft.TEMPLATES.length; var9++) {
         String var10 = CustomFlowDraft.TEMPLATES[var9];
         int var11 = var7 + 16 + var9 * 16;
         boolean var12 = var2 >= var6 + 2 && var2 < var6 + var4 - 2 && var3 >= var11 && var3 < var11 + 15;
         if (var12) {
            var1.fill(var6 + 2, var11, var6 + var4 - 2, var11 + 15, SccGui.ROW_HOVER);
         }

         SccIcons.draw(
            var1,
            var10.equals("reset")
               ? "trash"
               : (var10.equals("redstone") ? "rs_high" : (!var10.equals("two_waves") && !var10.equals("center_last") ? "area" : "order_first")),
            var6 + 5,
            var11 + 1,
            12,
            12,
            SccIcons.Look.NORMAL
         );
         SccGui.clipped(var1, this.font, tr("scc.gui.flow.tpl." + var10), var6 + 21, var11 + 4, var4 - 26, SccGui.TEXT);
         this.templateHits.add(new CustomFlowScreen.Hit(var9, var6 + 2, var11, var4 - 4, 15));
         if (var12) {
            var8 = "scc.gui.flow.tpl." + var10 + ".tip";
         }
      }

      var1.pose().popPose();
      if (var8 != null) {
         var1.pose().pushPose();
         var1.pose().translate(0.0F, 0.0F, 520.0F);
         SccGui.tooltip(var1, this.font, Component.translatable(var8), var2, var3);
         var1.pose().popPose();
      }
   }

   private void renderTooltips(GuiGraphics var1, int var2, int var3) {
      if (!this.dragging) {
         if (!SccButton.renderTooltips(this.buttons, var1, this.font, var2, var3)) {
            for (List<CustomFlowScreen.Chip> var5 : List.of(this.inspector, this.chips)) {
               for (CustomFlowScreen.Chip var7 : var5) {
                  if (var7.over(var2, var3)) {
                     ArrayList<Component> var8 = new ArrayList<>();
                     var8.add(Component.translatable(var7.titleKey).withStyle(ChatFormatting.AQUA));
                     if (!var7.titleKey.equals("scc.gui.flow.opt.icon")) {
                        var8.add(Component.literal(var7.value.get()).withStyle(ChatFormatting.WHITE));
                     }

                     var8.add(Component.translatable(var7.titleKey + ".tip").withStyle(ChatFormatting.GRAY));
                     var8.add(
                        Component.translatable(
                              var7.titleKey.equals("scc.gui.flow.opt.name")
                                 ? "scc.gui.flow.name.hint"
                                 : (var7.titleKey.equals("scc.gui.flow.opt.icon") ? "scc.gui.flow.icon.hint" : "scc.gui.flow.chip.hint")
                           )
                           .withStyle(ChatFormatting.DARK_GRAY)
                     );
                     SccGui.tooltip(var1, this.font, var8, var2, var3);
                     return;
                  }
               }
            }

            for (CustomFlowScreen.Hit var14 : this.nodeHits) {
               if (var14.over(var2, var3)) {
                  ArrayList<Component> var18 = new ArrayList<>();
                  if (var14.id() == -10) {
                     var18.add(this.machineStack().getHoverName().copy().withStyle(ChatFormatting.AQUA));
                     var18.add(Component.translatable("scc.gui.flow.machine.tip").withStyle(ChatFormatting.GRAY));
                     if (this.d.redstoneOut > 0) {
                        var18.add(Component.translatable("scc.gui.flow.rsout.tip." + this.d.redstoneOut).withStyle(ChatFormatting.RED));
                     }
                  } else if (var14.id() == -11) {
                     StackKey var20 = this.parent.mainOutput();
                     if (var20 != null) {
                        var18.add(Component.literal(RecipeUtil.nameOf(var20)).withStyle(ChatFormatting.AQUA));
                     }

                     var18.add(
                        Component.translatable(
                              "scc.gui.flow.result.from", this.d.resultFrom == 0 ? tr("scc.gui.flow.target.machine") : "#" + this.d.resultFrom
                           )
                           .withStyle(ChatFormatting.GRAY)
                     );
                  } else {
                     boolean var21 = var14.id() >= 100;
                     int var23 = var21 ? this.d.fluidTarget[var14.id() - 100] : this.d.target[var14.id()];
                     if (var21) {
                        Fluid var9 = this.parent.fluidOfField(var14.id() - 100);
                        if (var9 != null) {
                           var18.add(Component.literal(fluidName(var9)).withStyle(ChatFormatting.AQUA));
                        }
                     } else {
                        StackKey var25 = this.parent.inputKey(var14.id());
                        if (var25 != null) {
                           var18.add(Component.literal(this.parent.inputCount(var14.id()) + "x " + RecipeUtil.nameOf(var25)).withStyle(ChatFormatting.AQUA));
                        }
                     }

                     var18.add(Component.translatable("scc.gui.custom.route.target", this.longTarget(var23)).withStyle(ChatFormatting.WHITE));
                     if (!var21 && this.d.slot[var14.id()] >= 0) {
                        var18.add(Component.translatable("scc.gui.flow.slot", this.d.slot[var14.id()] + 1).withStyle(ChatFormatting.GRAY));
                     }

                     var18.add(Component.translatable("scc.gui.flow.node.tip").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  SccGui.tooltip(var1, this.font, var18, var2, var3);
                  return;
               }
            }

            for (CustomFlowScreen.Hit var15 : this.tabHits) {
               if (var15.over(var2, var3)) {
                  SccGui.tooltip(var1, this.font, Component.translatable("scc.gui.flow.tab." + TABS[var15.id()] + ".tip"), var2, var3);
                  return;
               }
            }

            for (CustomFlowScreen.Hit var16 : this.waveHits) {
               if (var16.over(var2, var3) && var16.id() > this.lastWave()) {
                  SccGui.tooltip(var1, this.font, Component.translatable("scc.gui.flow.newwave.tip"), var2, var3);
                  return;
               }
            }

            for (CustomFlowScreen.MapHit var17 : this.mapHits) {
               if (var17.over(var2, var3)) {
                  ArrayList<Component> var19 = new ArrayList<>();
                  ClientLevel var22 = this.minecraft == null ? null : this.minecraft.level;
                  MutableComponent var24 = var22 == null ? Component.empty() : var22.getBlockState(var17.pos()).getBlock().getName();
                  if (var17.id() == -2) {
                     var19.add(Component.translatable("scc.gui.flow.map.calc").withStyle(ChatFormatting.AQUA));
                  } else if (var17.id() == -1) {
                     var19.add(Component.translatable("scc.gui.flow.map.machine", var24).withStyle(ChatFormatting.AQUA));
                     if (this.selected >= 0) {
                        var19.add(Component.translatable("scc.gui.flow.map.click").withStyle(ChatFormatting.GRAY));
                     }
                  } else if (var17.id() >= 100) {
                     var19.add(var24.copy().withStyle(ChatFormatting.GREEN));
                     var19.add(Component.translatable("scc.gui.flow.map.link").withStyle(ChatFormatting.GRAY));
                  } else {
                     var19.add(Component.translatable("scc.gui.flow.map.port", var17.id() + 1, var24).withStyle(ChatFormatting.AQUA));
                     BlockPos var26 = var17.pos().subtract(this.be() == null ? var17.pos() : this.be().getBlockPos());
                     var19.add(
                        Component.translatable("scc.gui.flow.map.offset", var26.getX(), var26.getY(), var26.getZ())
                           .withStyle(ChatFormatting.DARK_GRAY)
                     );
                     var19.add(
                        Component.translatable(
                              this.linkMode ? "scc.gui.flow.map.unlink" : (this.selected >= 0 ? "scc.gui.flow.map.click" : "scc.gui.flow.map.select")
                           )
                           .withStyle(ChatFormatting.GRAY)
                     );
                  }

                  SccGui.tooltip(var1, this.font, var19, var2, var3);
                  return;
               }
            }
         }
      }
   }

   private String longTarget(int var1) {
      if (var1 == 0) {
         return tr("scc.gui.flow.target.machine");
      } else {
         return var1 == -1 ? tr("scc.gui.flow.target.spread") : tr("scc.gui.flow.target.port", var1);
      }
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      if (this.editingName) {
         this.commitName();
      }

      if (this.templatesOpen) {
         for (CustomFlowScreen.Hit var7 : this.templateHits) {
            if (var7.over(var1, var3)) {
               this.applyTemplate(CustomFlowDraft.TEMPLATES[var7.id()]);
               SccButton.clickSound();
               this.templatesOpen = false;
               return true;
            }
         }

         this.templatesOpen = false;

         for (SccButton var16 : this.buttons) {
            if (var16.isOver(var1, var3) && var16.label.equals(tr("scc.gui.flow.templates"))) {
               return true;
            }
         }
      }

      for (SccButton var17 : this.buttons) {
         if (var17.click(var1, var3)) {
            return true;
         }
      }

      for (CustomFlowScreen.Hit var18 : this.tabHits) {
         if (var18.over(var1, var3)) {
            this.showTab(var18.id());
            SccButton.clickSound();
            return true;
         }
      }

      for (List<CustomFlowScreen.Chip> var19 : List.of(this.inspector, this.chips)) {
         for (CustomFlowScreen.Chip var9 : var19) {
            if (var9.over(var1, var3)) {
               var9.step.step(var5 == 1 ? -1 : 1, hasShiftDown());
               this.parent.markDirty();
               SccButton.clickSound();
               return true;
            }
         }
      }

      for (CustomFlowScreen.Hit var20 : this.nodeHits) {
         if (var20.over(var1, var3) && var20.id() >= 0) {
            if (var5 == 1) {
               if (var20.id() >= 100) {
                  this.d.fluidTarget[var20.id() - 100] = 0;
               } else {
                  this.d.clearInput(var20.id());
               }

               this.parent.markDirty();
               return true;
            }

            this.selected = var20.id();
            if (var20.id() < 100) {
               this.dragField = var20.id();
               this.dragFromX = var1;
               this.dragFromY = var3;
               this.dragging = false;
            }

            SccButton.clickSound();
            return true;
         }
      }

      for (CustomFlowScreen.MapHit var21 : this.mapHits) {
         if (var21.over(var1, var3)) {
            if (var21.id() < 100 && (!this.linkMode || var21.id() < 0)) {
               if (var21.id() == -1) {
                  this.setTarget(0);
                  return true;
               }

               if (var21.id() < 0) {
                  return true;
               }

               if (this.selected >= 0) {
                  this.setTarget(var21.id() + 1);
               } else {
                  for (int var22 = 0; var22 < 18; var22++) {
                     if (this.parent.inputKey(var22) != null && this.d.target[var22] == var21.id() + 1) {
                        this.selected = var22;
                        break;
                     }
                  }
               }

               SccButton.clickSound();
               return true;
            }

            // Port linking needs CustomRecipeMenu's link button action, which the
            // Fabric menu does not have; consume the click in link mode.
            if (this.linkMode) {
               return true;
            }
         }
      }

      return super.sccMouseClicked(var1, var3, var5);
   }

   @Override
   protected boolean sccMouseDragged(double var1, double var3, int var5, double var6, double var8) {
      if (this.dragField >= 0 && var5 == 0) {
         if (!this.dragging && Math.abs(var1 - this.dragFromX) + Math.abs(var3 - this.dragFromY) > 4.0) {
            this.dragging = true;
         }

         return true;
      } else {
         return super.sccMouseDragged(var1, var3, var5, var6, var8);
      }
   }

   @Override
   protected boolean sccMouseReleased(double var1, double var3, int var5) {
      if (this.dragField >= 0 && var5 == 0) {
         if (this.dragging) {
            for (CustomFlowScreen.Hit var7 : this.waveHits) {
               if (var7.over(var1, var3)) {
                  this.d.wave[this.dragField] = Math.min(3, var7.id());
                  this.parent.markDirty();
                  SccButton.clickSound();
                  break;
               }
            }
         }

         this.dragField = -1;
         this.dragging = false;
         return true;
      } else {
         return super.sccMouseReleased(var1, var3, var5);
      }
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      if (var7 == 0.0) {
         return super.sccMouseScrolled(var1, var3, var5, var7);
      }

      int var9 = var7 > 0.0 ? 1 : -1;

      for (List<CustomFlowScreen.Chip> var11 : List.of(this.inspector, this.chips)) {
         for (CustomFlowScreen.Chip var13 : var11) {
            if (var13.over(var1, var3) && !var13.titleKey.equals("scc.gui.flow.opt.name") && !var13.titleKey.equals("scc.gui.flow.opt.icon")) {
               var13.step.step(var9, hasShiftDown());
               this.parent.markDirty();
               return true;
            }
         }
      }

      for (CustomFlowScreen.Hit var15 : this.nodeHits) {
         if (var15.over(var1, var3) && var15.id() >= 0) {
            if (var15.id() >= 100) {
               this.d.fluidTarget[var15.id() - 100] = wrap(this.d.fluidTarget[var15.id() - 100] + var9, 0, Math.max(0, this.portCount()));
            } else {
               this.d.target[var15.id()] = wrap(this.d.target[var15.id()] + var9, -1, Math.max(0, this.portCount()));
            }

            this.selected = var15.id();
            this.parent.markDirty();
            return true;
         }
      }

      return super.sccMouseScrolled(var1, var3, var5, var7);
   }

   public boolean charTyped(char var1, int var2) {
      if (this.editingName) {
         if (var1 >= ' ' && var1 != 127 && this.typed.length() < 32) {
            this.typed = this.typed + var1;
         }

         return true;
      } else {
         return super.charTyped(var1, var2);
      }
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      if (!this.editingName) {
         if (this.templatesOpen && var1 == 256) {
            this.templatesOpen = false;
            return true;
         }

         if (var1 == 90 && hasControlDown() && this.undoTemplate()) {
            SccButton.clickSound();
            return true;
         }

         if (var1 == 261 && this.selected >= 0) {
            if (this.selected >= 100) {
               this.d.fluidTarget[this.selected - 100] = 0;
            } else {
               this.d.clearInput(this.selected);
            }

            this.parent.markDirty();
            return true;
         } else {
            return super.keyPressed(var1, var2, var3);
         }
      } else {
         if (var1 == 259 && !this.typed.isEmpty()) {
            this.typed = this.typed.substring(0, this.typed.length() - 1);
         } else if (var1 == 257 || var1 == 335) {
            this.commitName();
         } else if (var1 == 256) {
            this.editingName = false;
         }

         return true;
      }
   }

   private void commitName() {
      if (this.editingName) {
         this.editingName = false;
         this.d.name = this.typed.trim();
         this.parent.markDirty();
      }
   }

   public void onClose() {
      this.commitName();
      if (this.minecraft != null) {
         this.minecraft.setScreen(this.parent);
      }
   }

   public boolean isPauseScreen() {
      return false;
   }

   public void choose(int var1) {
      this.selected = var1;
   }

   public void setLinkMode(boolean var1) {
      this.linkMode = var1;
      this.scanned = 0;
   }

   public void showTemplates(boolean var1) {
      this.templatesOpen = var1;
   }

   public void applyTemplate(String var1) {
      this.undo = this.d.copy();
      this.d.apply(var1, this.used(), this.portCount());
      this.parent.markDirty();
      this.notice = tr("scc.gui.flow.tpl.applied", tr("scc.gui.flow.tpl." + var1));
      this.noticeAt = Util.getMillis();
   }

   public boolean undoTemplate() {
      if (this.undo == null) {
         return false;
      }

      this.d.set(this.undo);
      this.undo = null;
      this.parent.markDirty();
      this.notice = tr("scc.gui.flow.tpl.undone");
      this.noticeAt = Util.getMillis();
      return true;
   }

   private static int clamp(int var0, int var1, int var2) {
      return Math.max(var1, Math.min(var2, var0));
   }

   private static int wrap(int var0, int var1, int var2) {
      if (var2 < var1) {
         return var1;
      }

      int var3 = var2 - var1 + 1;
      return var1 + Math.floorMod(var0 - var1, var3);
   }

   /** Replacement for {@code new FluidStack(fluid, 1).getHoverName()}. */
   private static String fluidName(Fluid var0) {
      Item var1 = var0.getBucket();
      return var1 != Items.AIR
         ? new ItemStack(var1).getHoverName().getString()
         : String.valueOf(BuiltInRegistries.FLUID.getKey(var0));
   }

   private static final class Chip {
      final String icon;
      final String titleKey;
      final Supplier<String> value;
      final CustomFlowScreen.IntStep step;
      final Supplier<Boolean> on;
      int x;
      int y;
      int w;
      int h;
      int group;

      Chip(String var1, String var2, Supplier<String> var3, CustomFlowScreen.IntStep var4, Supplier<Boolean> var5) {
         this.icon = var1;
         this.titleKey = var2;
         this.value = var3;
         this.step = var4;
         this.on = var5;
      }

      boolean over(double var1, double var3) {
         return var1 >= this.x && var1 < this.x + this.w && var3 >= this.y && var3 < this.y + this.h;
      }
   }

   private record Hit(int id, int x, int y, int w, int h) {
      boolean over(double var1, double var3) {
         return var1 >= this.x && var1 < this.x + this.w && var3 >= this.y && var3 < this.y + this.h;
      }
   }

   private interface IntStep {
      void step(int var1, boolean var2);
   }

   private record MapHit(int id, BlockPos pos, int x, int y) {
      boolean over(double var1, double var3) {
         return var1 >= this.x - 9 && var1 < this.x + 9 && var3 >= this.y - 9 && var3 < this.y + 9;
      }
   }

   private record Placed(int id, BlockPos pos, int rx, int ry, int rz) {
   }
}
