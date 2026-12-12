package de.scc.calculator.client.screen;

import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.LogicLibrary;
import de.scc.calculator.client.RequesterPlanner;
import de.scc.calculator.client.SccBigClient;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.client.UiHooks;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.LogicPlan;
import de.scc.calculator.network.LogicTemplates;
import de.scc.calculator.network.ProcessingCalculatorRegistry;
import de.scc.calculator.network.SccLabels;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.payload.LogicEditPayload;
import de.scc.calculator.network.payload.LogicPayload;
import de.scc.calculator.registry.SccNetworkBlocks;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Map.Entry;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

public class LogicEditorScreen extends SccPanelScreen {
   private static final int PAL_W = 120;
   private static final int INS_W = 168;
   private static final int RAIL = 12;
   private static final int STATUS_H = 13;
   private static final int NODE_W = 112;
   private static final int HEAD = 14;
   private static final int ROW = 11;
   private static final int ITEM_H = 21;
   private static final int BIG_H = 18;
   private static final int GRID = 24;
   private static final double MIN_ZOOM = 0.3;
   private static final double MAX_ZOOM = 2.0;
   private static final long SAVE_DELAY_MS = 450L;
   private static final Set<String> TEXT_PARAMS = Set.of("text", "note", "channel", "name");
   private static final int[] NOTE_RGB = new int[]{13220234, 6281464, 11832575, 15909198, 8118415};
   private static final Map<String, ItemStack> ICONS = new HashMap<>();
   @Nullable
   private static LogicEditorScreen current;
   private final BlockPos pos;
   private LogicPlan plan;
   private final List<String> machines;
   private final List<LogicEditorScreen.Proc> procs;
   private final Map<Integer, Long> live = new HashMap<>();
   private final Map<Integer, String> liveErr = new HashMap<>();
   private final Set<Integer> liveBlink = new HashSet<>();
   private int liveActive;
   private boolean liveSeen;
   private double panX;
   private double panY;
   private double zoom = 1.0;
   private boolean viewSet;
   private boolean userView;
   private int cx;
   private int cy;
   private int cw;
   private int ch;
   private int palX;
   private int palY;
   private int palH;
   private int palW;
   private int insX;
   private int insY;
   private int insH;
   private int insW;
   private final LinkedHashSet<Integer> selected = new LinkedHashSet<>();
   private boolean insAutoOpened;
   private LogicEditorScreen.Drag drag = LogicEditorScreen.Drag.NONE;
   private double dragX;
   private double dragY;
   private double dragStartX;
   private double dragStartY;
   private int linkFrom = -1;
   private int linkOut = -1;
   @Nullable
   private String paletteType;
   private boolean movedSinceSnapshot;
   private final ArrayDeque<String> undo = new ArrayDeque<>();
   private final ArrayDeque<String> redo = new ArrayDeque<>();
   private static String nodeClipboard = "";
   private boolean dirty;
   private long dirtyAt;
   private String saveState = "";
   private int pingTicks;
   private boolean picking;
   private final Set<String> collapsed = new HashSet<>();
   private int paletteScroll;
   private EditBox search;
   private final List<SccButton> headButtons = new ArrayList<>();
   private LogicEditorScreen.Overlay overlay = LogicEditorScreen.Overlay.NONE;
   private final List<SccButton> overlayButtons = new ArrayList<>();
   private int templateSel;
   private int overlayScroll;
   private long lastListClick;
   private int lastListIndex = -1;
   private int pickFor = -1;
   private List<LogicLibrary.Entry> library = List.of();
   private int librarySel;
   private EditBox libName;
   private EditBox libDesc;
   private long deleteArmedUntil;
   private final List<SccButton> emptyButtons = new ArrayList<>();
   private final List<SccButton> railButtons = new ArrayList<>();
   private final List<EditBox> fields = new ArrayList<>();
   private final List<SccButton> insButtons = new ArrayList<>();
   private int insBuiltFor = Integer.MIN_VALUE;
   private String insBuiltPlan = "";
   private final List<int[]> itemSpots = new ArrayList<>();
   private final List<LogicEditorScreen.Tip> insTips = new ArrayList<>();
   @Nullable
   private LogicEditorScreen.RouteEditor route;
   private String noteText = "";
   private int noteColor = SccGui.ACCENT;
   private long noteAt;
   private long noteMillis = 2500L;
   private static final LogicPlan.Kind[] KINDS = LogicPlan.Kind.values();
   private static final int PAL_ROW = 15;
   private static final int PAL_TOP = 19;
   private int ox;
   private int oy;
   private int ow;
   private int oh;
   private static final int TPL_ROW = 30;
   private static final int LIB_ROW = 24;
   private static final String[] HELP_KEYS = new String[]{
      "scc.logic.help.c1",
      "scc.logic.help.c2",
      "scc.logic.help.c3",
      "scc.logic.help.c4",
      "scc.logic.help.c5",
      "scc.logic.help.c6",
      "scc.logic.help.c7",
      "scc.logic.help.c8",
      "scc.logic.help.c9",
      "scc.logic.help.c10"
   };
   private static final String[] STEP_KEYS = new String[]{
      "scc.logic.inspector.step1", "scc.logic.inspector.step2", "scc.logic.inspector.step3", "scc.logic.inspector.step4"
   };
   private static final int DESC_LINES = 5;
   private boolean typingSnapshot;
   private static Map<Item, List<SccRecipe>> usersIndex;
   private static RecipeBook usersIndexBook;
   private Set<String> netCategoriesCache;

   public static int kindRgb(LogicPlan.Kind var0) {
      return switch (var0) {
         case SOURCE -> 6281464;
         case LOGIC -> 11832575;
         case ACTION -> 15909198;
         case ROUTE -> 8118415;
         case NOTE -> 13220234;
      };
   }

   public static String text(String var0) {
      return Language.getInstance().getOrDefault(var0);
   }

   public static int noteRgb(LogicPlan.Node var0) {
      return NOTE_RGB[(int)Math.max(0L, Math.min(NOTE_RGB.length - 1, var0.num("color")))];
   }

   private static String glyphOf(String var0) {
      return switch (var0) {
         case "and" -> "&";
         case "or" -> "≥1";
         case "xor" -> "=1";
         case "not" -> "!";
         case "math" -> "±";
         case "edge" -> "↑";
         case "counter" -> "#";
         case "const" -> "42";
         default -> "";
      };
   }

   private static ItemStack iconOf(String var0) {
      return ICONS.computeIfAbsent(var0, var0x -> {
         return switch (var0x) {
            case "stock" -> new ItemStack(Items.CHEST);
            case "onorder" -> new ItemStack(Items.MINECART);
            case "power" -> new ItemStack(Items.LIGHTNING_ROD);
            case "redstone" -> new ItemStack(Items.REDSTONE);
            case "clock" -> new ItemStack(Items.CLOCK);
            case "daytime" -> new ItemStack(Items.DAYLIGHT_DETECTOR);
            case "jobs" -> new ItemStack(Items.CRAFTING_TABLE);
            case "machine" -> new ItemStack(Items.FURNACE);
            case "jobend" -> new ItemStack(Items.BELL);
            case "radio_rx" -> new ItemStack(Items.SCULK_SENSOR);
            case "radio_tx" -> new ItemStack(Items.CALIBRATED_SCULK_SENSOR);
            case "player" -> new ItemStack(Items.PLAYER_HEAD);
            case "compare" -> new ItemStack(Items.COMPARATOR);
            case "delay" -> new ItemStack(Items.REPEATER);
            case "latch" -> new ItemStack(Items.LEVER);
            case "blink" -> new ItemStack(Items.REDSTONE_LAMP);
            case "order" -> new ItemStack((ItemLike)SccNetworkBlocks.TERMINAL.get());
            case "redstone_out" -> new ItemStack(Items.REDSTONE_TORCH);
            case "message" -> new ItemStack(Items.WRITABLE_BOOK);
            case "display" -> new ItemStack(Items.ITEM_FRAME);
            case "calc" -> new ItemStack((ItemLike)ProcessingCalculatorRegistry.PROCESSING.get(SccTier.BLUE_GIANT).get());
            case "surplus" -> new ItemStack(Items.HOPPER);
            case "route" -> new ItemStack(Items.MAP);
            case "note" -> new ItemStack(Items.OAK_SIGN);
            default -> ItemStack.EMPTY;
         };
      });
   }

   public static void drawIcon(GuiGraphics var0, Font var1, String var2, int var3, int var4, int var5) {
      String var6 = glyphOf(var2);
      if (!var6.isEmpty()) {
         LogicPlan.Type var10 = LogicPlan.type(var2);
         int var8 = var10 == null ? 16777215 : kindRgb(var10.kind());
         var0.fill(var3, var4, var3 + var5, var4 + var5, StarFx.argb(var8, 0.28F));
         SccGui.outline(var0, var3, var4, var5, var5, StarFx.argb(var8, 0.9F));
         float var9 = Math.min(1.0F, (float)(var5 - 2) / Math.max(6, var1.width(var6)));
         var9 = Math.min(var9, var5 / 10.0F);
         var0.pose().pushPose();
         var0.pose().translate(var3 + var5 / 2.0F - var1.width(var6) * var9 / 2.0F, var4 + var5 / 2.0F - 4.0F * var9, 0.0F);
         var0.pose().scale(var9, var9, 1.0F);
         var0.drawString(var1, var6, 0, 0, -1, false);
         var0.pose().popPose();
      } else {
         ItemStack var7 = iconOf(var2);
         if (!var7.isEmpty()) {
            var0.pose().pushPose();
            var0.pose().translate(var3, var4, 0.0F);
            var0.pose().scale(var5 / 16.0F, var5 / 16.0F, 1.0F);
            var0.renderItem(var7, 0, 0);
            var0.pose().popPose();
            StarFx.flat(var0);
         }
      }
   }

   private LogicEditorScreen(BlockPos var1, LogicPlan var2, List<String> var3, List<LogicEditorScreen.Proc> var4, Component var5) {
      super(var5);
      this.pos = var1;
      this.plan = var2;
      this.machines = var3;
      this.procs = var4;
      LogicLibrary.loadPrefs();
   }

   public static void receive(LogicPayload var0) {
      Minecraft var1 = Minecraft.getInstance();
      switch (var0.mode()) {
         case 0:
            LogicPlan var13 = LogicPlan.decode(var0.text());
            if (var13 == null) {
               var13 = new LogicPlan();
            }

            String[] var3 = var0.extra().split("\n", 3);
            int var4 = var3[0].indexOf(3);
            if (var4 >= 0) {
               TradeBook.set(var3[0].substring(var4 + 1).replace('\u0004', '\n'));
               var3[0] = var3[0].substring(0, var4);
            }

            List var5 = RequesterPlanner.machinesOf(var3[0]);
            ArrayList var6 = new ArrayList();
            if (var3.length > 1 && !var3[1].isEmpty()) {
               for (String var10 : var3[1].split("\u0002")) {
                  String[] var11 = var10.split("\u0001", -1);
                  if (var11.length >= 3 && LogicPlan.parsePos(var11[0]) != null) {
                     var6.add(new LogicEditorScreen.Proc(var11[0], var11[1], var11[2]));
                  }
               }
            }

            Component var14 = SccLabels.title(var1.level, var0.pos(), "block.scc.logic_calculator");
            LogicEditorScreen var15 = new LogicEditorScreen(var0.pos(), var13, var5, var6, var14);
            if (var3.length > 2) {
               var15.applyLive(var3[2]);
            }

            current = var15;
            var1.setScreen(var15);
            break;
         case 1:
            LogicEditorScreen var12 = current;
            if (var12 != null && var12.pos.equals(var0.pos())) {
               var12.applyLive(var0.text());
            }
            break;
         case 2:
            LogicEditorScreen var2 = current;
            if (var2 != null && var2.pos.equals(var0.pos()) && !var2.dirty) {
               var2.saveState = var0.text().isEmpty() ? "" : var0.text();
            }
      }
   }

   @Nullable
   public static LogicEditorScreen current() {
      return current;
   }

   private void applyLive(String var1) {
      this.live.clear();
      this.liveErr.clear();
      this.liveBlink.clear();
      this.liveSeen = true;

      for (String var5 : var1.split("\n")) {
         String[] var6 = var5.split("\t", 3);

         try {
            if (var6[0].equals("S") && var6.length >= 2) {
               this.liveActive = Integer.parseInt(var6[1]);
            } else if (var6[0].equals("V") && var6.length >= 3) {
               this.live.put(Integer.parseInt(var6[1]), Long.parseLong(var6[2]));
            } else if (var6[0].equals("E") && var6.length >= 3) {
               this.liveErr.put(Integer.parseInt(var6[1]), var6[2]);
            } else if (var6[0].equals("B") && var6.length >= 2) {
               this.liveBlink.add(Integer.parseInt(var6[1]));
            }
         } catch (NumberFormatException var8) {
         }
      }
   }

   @Override
   protected int designW() {
      return 720;
   }

   @Override
   protected int designH() {
      return 400;
   }

   public boolean isPauseScreen() {
      return false;
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.max(320, this.width - 16);
      this.panelH = Math.max(200, this.height - 16);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.layoutPanels();
      if (!this.viewSet || !this.userView) {
         this.fit();
      }

      String var1 = this.search == null ? "" : this.search.getValue();
      this.search = new EditBox(this.font, this.palX + 3, this.palY + 3, 114, 12, Component.translatable("scc.logic.search"));
      this.search.setHint(Component.translatable("scc.logic.search").withStyle(ChatFormatting.DARK_GRAY));
      this.search.setBordered(true);
      this.search.setMaxLength(40);
      this.search.setValue(var1);
      this.addWidget(this.search);
      this.headButtons.clear();
      int var2 = this.left + this.panelW - 6;
      var2 = this.headButton(var2, "scc.logic.btn.help", () -> this.toggleOverlay(LogicEditorScreen.Overlay.HELP));
      var2 = this.headButton(var2, "scc.logic.btn.fit", this::fit);
      var2 = this.headButton(var2, "scc.logic.btn.redo", this::redoStep);
      var2 = this.headButton(var2, "scc.logic.btn.undo", this::undoStep);
      var2 -= 4;
      var2 = this.headButton(var2, "scc.logic.btn.import", this::importCode);
      var2 = this.headButton(var2, "scc.logic.btn.export", this::exportCode);
      var2 = this.headButton(var2, "scc.logic.btn.library", () -> this.toggleOverlay(LogicEditorScreen.Overlay.LIBRARY));
      this.headButton(var2, "scc.logic.btn.templates", () -> this.toggleOverlay(LogicEditorScreen.Overlay.TEMPLATES));
      this.insBuiltFor = Integer.MIN_VALUE;
      this.picking = false;
      current = this;
      this.send(1, "");
      if (this.route != null) {
         this.route.layout();
      }

      this.layoutOverlay();
   }

   private void layoutPanels() {
      this.palW = LogicLibrary.paletteOpen ? 120 : 12;
      this.insW = LogicLibrary.inspectorOpen ? 168 : 12;
      this.palX = this.left + 4;
      this.palY = this.top + 18;
      this.palH = this.panelH - 18 - 13 - 6;
      this.insX = this.left + this.panelW - 4 - this.insW;
      this.insY = this.palY;
      this.insH = this.palH;
      double var1 = this.cx + this.cw / 2.0;
      double var3 = this.cy + this.ch / 2.0;
      boolean var5 = this.cw > 0;
      this.cx = this.palX + this.palW + 4;
      this.cy = this.palY;
      this.cw = this.insX - 4 - this.cx;
      this.ch = this.palH;
      if (var5) {
         this.panX = this.panX + (var1 - (this.cx + this.cw / 2.0));
         this.panY = this.panY + (var3 - (this.cy + this.ch / 2.0));
      }

      if (this.search != null) {
         this.search.visible = LogicLibrary.paletteOpen;
      }

      this.insBuiltFor = Integer.MIN_VALUE;
      this.railButtons.clear();
      String var6 = Component.translatable(LogicLibrary.paletteOpen ? "scc.logic.rail.palette.hide" : "scc.logic.rail.palette.show").getString();
      String var7 = Component.translatable(LogicLibrary.inspectorOpen ? "scc.logic.rail.inspector.hide" : "scc.logic.rail.inspector.show").getString();
      if (LogicLibrary.paletteOpen) {
         this.railButtons
            .add(
               new SccButton("‹", () -> this.setPanels(false, LogicLibrary.inspectorOpen))
                  .bounds(this.palX + this.palW - 11, this.palY + this.palH - 12, 10, 10)
                  .tooltip(var6)
            );
      } else {
         this.railButtons
            .add(
               new SccButton("›", () -> this.setPanels(true, LogicLibrary.inspectorOpen)).bounds(this.palX + 1, this.palY + 2, 10, this.palH - 4).tooltip(var6)
            );
      }

      if (LogicLibrary.inspectorOpen) {
         this.railButtons
            .add(
               new SccButton("›", () -> this.setPanels(LogicLibrary.paletteOpen, false))
                  .bounds(this.insX + 1, this.insY + this.insH - 12, 10, 10)
                  .tooltip(var7)
            );
      } else {
         this.railButtons
            .add(new SccButton("‹", () -> this.setPanels(LogicLibrary.paletteOpen, true)).bounds(this.insX + 1, this.insY + 2, 10, this.insH - 4).tooltip(var7));
      }
   }

   private void setPanels(boolean var1, boolean var2) {
      if (var1 != LogicLibrary.paletteOpen || var2 != LogicLibrary.inspectorOpen) {
         LogicLibrary.paletteOpen = var1;
         LogicLibrary.inspectorOpen = var2;
         this.insAutoOpened = false;
         LogicLibrary.savePrefs();
         if (!var1 && this.getFocused() == this.search) {
            this.setFocused(null);
         }

         this.layoutPanels();
      }
   }

   private void togglePanels() {
      boolean var1 = LogicLibrary.paletteOpen || LogicLibrary.inspectorOpen;
      this.setPanels(!var1, !var1);
   }

   private int headButton(int var1, String var2, Runnable var3) {
      String var4 = Component.translatable(var2).getString();
      int var5 = this.font.width(var4) + 10;
      SccButton var6 = new SccButton(var4, var3::run).bounds(var1 - var5, this.top + 2, var5, 12);
      var6.tooltip(Component.translatable(var2 + ".tip").getString());
      this.headButtons.add(var6);
      return var1 - var5 - 3;
   }

   public void removed() {
      super.removed();
      if (!this.picking) {
         this.flushSave();
         this.send(2, "");
         if (current == this) {
            current = null;
         }
      }
   }

   public void tick() {
      super.tick();
      if (++this.pingTicks >= 40) {
         this.pingTicks = 0;
         this.send(1, "");
      }

      if (this.dirty && Util.getMillis() - this.dirtyAt >= 450L && this.drag != LogicEditorScreen.Drag.MOVE) {
         this.flushSave();
      }
   }

   private void send(int var1, String var2) {
      SccBigClient.toServer(new LogicEditPayload(this.pos, var1, var2));
   }

   private void flushSave() {
      if (this.dirty) {
         this.dirty = false;
         String var1 = this.plan.validate();
         if (var1 != null) {
            this.saveState = var1;
         } else {
            this.saveState = "pending";
            this.send(0, this.plan.encode());
         }
      }
   }

   private void snapshot() {
      this.undo.push(this.plan.encode());

      while (this.undo.size() > 60) {
         this.undo.removeLast();
      }

      this.redo.clear();
   }

   private void changed() {
      this.dirty = true;
      this.dirtyAt = Util.getMillis();
      this.saveState = "pending";
      this.insBuiltFor = Integer.MIN_VALUE;
   }

   private void undoStep() {
      if (!this.undo.isEmpty()) {
         this.redo.push(this.plan.encode());
         this.restore(this.undo.pop());
      }
   }

   private void redoStep() {
      if (!this.redo.isEmpty()) {
         this.undo.push(this.plan.encode());
         this.restore(this.redo.pop());
      }
   }

   private void restore(String var1) {
      LogicPlan var2 = LogicPlan.decode(var1);
      if (var2 != null) {
         this.plan = var2;
         this.selected.removeIf(var1x -> this.plan.node(var1x) == null);
         this.changed();
      }
   }

   private LogicPlan.Node addNode(String var1, double var2, double var4) {
      int var6 = this.plan.nextId();
      LogicPlan.Node var7 = new LogicPlan.Node(var6, var1, 0, 0);
      var7.x = snap(var2 - nodeW(var7) / 2.0);
      var7.y = snap(var4 - 7.0);
      this.plan.nodes.add(var7);
      return var7;
   }

   private static int snap(double var0) {
      return (int)Math.round(var0 / 4.0) * 4;
   }

   private void deleteSelected() {
      if (!this.selected.isEmpty()) {
         this.snapshot();
         this.plan.nodes.removeIf(var1 -> this.selected.contains(var1.id));
         this.plan.links.removeIf(var1 -> this.selected.contains(var1.from()) || this.selected.contains(var1.to()));
         this.selected.clear();
         this.changed();
      }
   }

   private LogicPlan selectionPart() {
      LogicPlan var1 = new LogicPlan();

      for (LogicPlan.Node var3 : this.plan.nodes) {
         if (this.selected.contains(var3.id)) {
            var1.nodes.add(var3.copy());
         }
      }

      for (LogicPlan.Link var5 : this.plan.links) {
         if (this.selected.contains(var5.from()) && this.selected.contains(var5.to())) {
            var1.links.add(var5);
         }
      }

      return var1;
   }

   private void copySelected() {
      if (!this.selected.isEmpty()) {
         LogicPlan var1 = this.selectionPart();
         nodeClipboard = var1.encode();
         this.minecraft.keyboardHandler.setClipboard(LogicPlan.shareCode(nodeClipboard));
         this.note(Component.translatable("scc.logic.copied.nodes", new Object[]{var1.nodes.size()}).getString(), SccGui.ACCENT);
      }
   }

   private boolean insertPart(LogicPlan var1, double var2, double var4) {
      if (var1.nodes.isEmpty()) {
         return false;
      }

      if (this.plan.nodes.size() + var1.nodes.size() > 96) {
         this.note(Component.translatable("scc.logic.import.full", new Object[]{var1.nodes.size(), 96 - this.plan.nodes.size()}).getString(), SccGui.BAD);
         return false;
      }

      this.snapshot();
      int var6 = Integer.MAX_VALUE;
      int var7 = Integer.MAX_VALUE;

      for (LogicPlan.Node var9 : var1.nodes) {
         var6 = Math.min(var6, var9.x);
         var7 = Math.min(var7, var9.y);
      }

      HashMap var14 = new HashMap();
      int var15 = this.plan.nextId();
      this.selected.clear();

      for (LogicPlan.Node var11 : var1.nodes) {
         LogicPlan.Node var12 = var11.copy();
         var12.id = var15++;
         var12.x = Math.max(-20000, Math.min(20000, snap(var2 + var11.x - var6)));
         var12.y = Math.max(-20000, Math.min(20000, snap(var4 + var11.y - var7)));
         var14.put(var11.id, var12.id);
         this.plan.nodes.add(var12);
         this.selected.add(var12.id);
      }

      for (LogicPlan.Link var17 : var1.links) {
         Integer var18 = (Integer)var14.get(var17.from());
         Integer var13 = (Integer)var14.get(var17.to());
         if (var18 != null && var13 != null) {
            this.plan.links.add(new LogicPlan.Link(var18, var17.out(), var13, var17.in()));
         }
      }

      this.changed();
      return true;
   }

   private boolean insertFree(LogicPlan var1) {
      if (this.plan.nodes.isEmpty()) {
         boolean var6 = this.insertPart(var1, 0.0, 0.0);
         if (var6) {
            this.fit();
         }

         return var6;
      } else {
         int var2 = Integer.MIN_VALUE;
         int var3 = Integer.MAX_VALUE;

         for (LogicPlan.Node var5 : this.plan.nodes) {
            var2 = Math.max(var2, var5.x + nodeW(var5));
            var3 = Math.min(var3, var5.y);
         }

         boolean var7 = this.insertPart(var1, var2 + 64, var3);
         if (var7) {
            this.fitSelected();
         }

         return var7;
      }
   }

   private void note(String var1, int var2) {
      this.noteText = var1;
      this.noteColor = var2;
      this.noteAt = Util.getMillis();
      this.noteMillis = var2 != SccGui.BAD && var2 != SccGui.WARN ? 3000L : 7000L;
   }

   private void exportCode() {
      LogicPlan var1 = this.selected.isEmpty() ? this.plan : this.selectionPart();
      if (var1.nodes.isEmpty()) {
         this.note(Component.translatable("scc.logic.export.empty").getString(), SccGui.WARN);
      } else {
         String var2 = LogicPlan.shareCode(var1.encode());
         this.minecraft.keyboardHandler.setClipboard(var2);
         this.note(
            Component.translatable(
                  this.selected.isEmpty() ? "scc.logic.export.plan" : "scc.logic.export.selection", new Object[]{var1.nodes.size(), var2.length()}
               )
               .getString(),
            SccGui.GOOD
         );
      }
   }

   private void importCode() {
      this.importText(this.minecraft.keyboardHandler.getClipboard(), null);
   }

   private boolean importText(@Nullable String var1, @Nullable double[] var2) {
      LogicPlan.Unpacked var3 = LogicPlan.unpack(var1);
      if (var3.error() != null) {
         this.note(Component.translatable("scc.logic.import." + var3.error()).getString(), SccGui.BAD);
         return false;
      }

      LogicPlan var4 = LogicPlan.decode(var3.text());
      if (var4 == null) {
         this.note(Component.translatable("scc.logic.import.format").getString(), SccGui.BAD);
         return false;
      }

      TreeSet var5 = new TreeSet();

      for (LogicPlan.Node var7 : var4.nodes) {
         if (var7.kind() == null) {
            var5.add(var7.type);
         }
      }

      if (!var5.isEmpty()) {
         this.note(Component.translatable("scc.logic.import.types", new Object[]{String.join(", ", var5)}).getString(), SccGui.BAD);
         return false;
      }

      String var12 = var4.validate();
      if (var12 != null) {
         this.note(Component.translatable("scc.logic.import.invalid", new Object[]{Component.translatable("scc.logic.err." + var12)}).getString(), SccGui.BAD);
         return false;
      }

      boolean var13 = var2 == null ? this.insertFree(var4) : this.insertPart(var4, var2[0], var2[1]);
      if (!var13) {
         return false;
      }

      Map<String, Integer> var8 = LogicPlan.missingMods(var4);
      if (!var8.isEmpty()) {
         int var9 = 0;

         for (int var11 : var8.values()) {
            var9 += var11;
         }

         this.note(
            Component.translatable("scc.logic.import.mods", new Object[]{var4.nodes.size(), var9, String.join(", ", var8.keySet())}).getString(), SccGui.WARN
         );
      } else {
         this.note(Component.translatable("scc.logic.import.ok", new Object[]{var4.nodes.size()}).getString(), SccGui.GOOD);
      }

      return true;
   }

   private void insertTemplate(String var1) {
      this.overlay = LogicEditorScreen.Overlay.NONE;
      LogicPlan var2 = LogicTemplates.build(var1, LogicEditorScreen::text);
      if (this.insertFree(var2)) {
         this.note(Component.translatable("scc.logic.tpl.inserted", new Object[]{Component.translatable("scc.logic.tpl." + var1)}).getString(), SccGui.GOOD);
      }
   }

   private void fit() {
      this.viewSet = true;
      this.userView = false;
      if (this.plan.nodes.isEmpty()) {
         this.zoom = 1.0;
         this.panX = 0.0;
         this.panY = 0.0;
      } else {
         this.fitTo(this.plan.nodes, 1.25);
      }
   }

   private void fitSelected() {
      ArrayList var1 = new ArrayList();

      for (LogicPlan.Node var3 : this.plan.nodes) {
         if (this.selected.contains(var3.id)) {
            var1.add(var3);
         }
      }

      if (!var1.isEmpty()) {
         this.fitTo(var1, 1.0);
         this.userView = true;
      }
   }

   private void fitTo(List<LogicPlan.Node> var1, double var2) {
      this.viewSet = true;
      int var4 = Integer.MAX_VALUE;
      int var5 = Integer.MAX_VALUE;
      int var6 = Integer.MIN_VALUE;
      int var7 = Integer.MIN_VALUE;

      for (LogicPlan.Node var9 : var1) {
         var4 = Math.min(var4, var9.x);
         var5 = Math.min(var5, var9.y);
         var6 = Math.max(var6, var9.x + nodeW(var9));
         var7 = Math.max(var7, var9.y + nodeH(var9));
      }

      double var12 = Math.max(1, var6 - var4 + 40);
      double var10 = Math.max(1, var7 - var5 + 40);
      this.zoom = Math.max(0.3, Math.min(var2, Math.min(this.cw / var12, this.ch / var10)));
      this.panX = -((var4 + var6) / 2.0) * this.zoom;
      this.panY = -((var5 + var7) / 2.0) * this.zoom;
   }

   private double sx(double var1) {
      return this.cx + this.cw / 2.0 + this.panX + var1 * this.zoom;
   }

   private double sy(double var1) {
      return this.cy + this.ch / 2.0 + this.panY + var1 * this.zoom;
   }

   private double[] toWorld(double var1, double var3) {
      return new double[]{(var1 - this.cx - this.cw / 2.0 - this.panX) / this.zoom, (var3 - this.cy - this.ch / 2.0 - this.panY) / this.zoom};
   }

   private boolean inCanvas(double var1, double var3) {
      return var1 >= this.cx && var1 < this.cx + this.cw && var3 >= this.cy && var3 < this.cy + this.ch;
   }

   private static boolean hasItem(LogicPlan.Node var0) {
      LogicPlan.Type var1 = var0.kind();
      return var1 != null && var1.paramDefault("item") != null;
   }

   private static boolean hasSummary(LogicPlan.Node var0) {
      return switch (var0.type) {
         case "clock", "daytime", "const", "compare", "math", "delay", "order", "redstone_out", "message", "machine", "jobend", "radio_rx", "radio_tx", "player", "blink", "calc", "surplus" -> true;
         default -> false;
      };
   }

   private static int routeLines(LogicPlan.Node var0) {
      if (!"route".equals(var0.type)) {
         return 0;
      }

      int var1 = LogicPlan.routeEntries(var0).size();
      return Math.max(1, Math.min(5, var1));
   }

   private static int bodyTop(LogicPlan.Node var0) {
      byte var1 = 17;
      if (hasItem(var0)) {
         var1 += 21;
      }

      if (hasSummary(var0)) {
         var1 += 11;
      }

      if ("display".equals(var0.type)) {
         var1 += 18;
      }

      return var1 + routeLines(var0) * 11;
   }

   public static int nodeW(LogicPlan.Node var0) {
      return "note".equals(var0.type) ? (int)Math.max(96L, Math.min(360L, var0.num("w"))) : 112;
   }

   private static List<FormattedCharSequence> noteLines(LogicPlan.Node var0) {
      Font var1 = Minecraft.getInstance().font;
      String var2 = var0.param("note");
      if (var2.isBlank()) {
         var2 = Component.translatable("scc.logic.note.empty").getString();
      }

      return var1.split(Component.literal(var2), nodeW(var0) - 14);
   }

   public static int nodeH(LogicPlan.Node var0) {
      if ("note".equals(var0.type)) {
         return Math.max(24, noteLines(var0).size() * 10 + 10);
      }

      LogicPlan.Type var1 = var0.kind();
      int var2 = var1 == null ? 1 : Math.max(1, Math.max(var1.ins().length, var1.outs().length));
      return bodyTop(var0) + var2 * 11 + 3;
   }

   public static int portY(LogicPlan.Node var0, int var1) {
      return var0.y + bodyTop(var0) + var1 * 11 + 5;
   }

   @Nullable
   private LogicPlan.Node nodeAt(double var1, double var3) {
      double[] var5 = this.toWorld(var1, var3);

      for (int var6 = this.plan.nodes.size() - 1; var6 >= 0; var6--) {
         LogicPlan.Node var7 = this.plan.nodes.get(var6);
         if (var5[0] >= var7.x && var5[0] < var7.x + nodeW(var7) && var5[1] >= var7.y && var5[1] < var7.y + nodeH(var7)) {
            return var7;
         }
      }

      return null;
   }

   @Nullable
   private int[] portAt(double var1, double var3) {
      double[] var5 = this.toWorld(var1, var3);
      double var6 = Math.max(5.0, 6.0 / this.zoom);

      for (int var8 = this.plan.nodes.size() - 1; var8 >= 0; var8--) {
         LogicPlan.Node var9 = this.plan.nodes.get(var8);
         LogicPlan.Type var10 = var9.kind();
         if (var10 != null) {
            for (int var11 = 0; var11 < var10.outs().length; var11++) {
               if (Math.abs(var5[0] - (var9.x + nodeW(var9))) <= var6 && Math.abs(var5[1] - portY(var9, var11)) <= var6) {
                  return new int[]{var9.id, var11, 1};
               }
            }

            for (int var12 = 0; var12 < var10.ins().length; var12++) {
               if (Math.abs(var5[0] - var9.x) <= var6 && Math.abs(var5[1] - portY(var9, var12)) <= var6) {
                  return new int[]{var9.id, var12, 0};
               }
            }
         }
      }

      return null;
   }

   private boolean linkFits(LogicPlan.Node var1, int var2) {
      LogicPlan.Node var3 = this.plan.node(this.linkFrom);
      if (var3 != null && var3.kind() != null && var1.kind() != null && var1.id != this.linkFrom) {
         boolean var4 = var3.kind().kind() == LogicPlan.Kind.ROUTE;
         boolean var5 = "route".equals(var1.kind().ins()[var2]);
         return var4 == var5;
      } else {
         return false;
      }
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(var1, this.left + 1, this.top + 1, this.panelW - 2, 14);
      StarFx.frame(var1, this.left, this.top, this.panelW, this.panelH, 15909198);
      int var5 = this.headButtons.isEmpty() ? this.panelW / 2 : this.headButtons.get(this.headButtons.size() - 1).x - this.left - 16;
      SccGui.clipped(var1, this.font, this.title.getString(), this.left + 8, this.top + 4, var5, SccGui.ACCENT);
      boolean var6 = this.route != null || this.overlay != LogicEditorScreen.Overlay.NONE;
      int var7 = var6 ? -10000 : var2;
      int var8 = var6 ? -10000 : var3;
      this.drawCanvas(var1, var7, var8);
      this.drawPalette(var1, var7, var8);
      this.drawInspector(var1, var7, var8);
      this.drawStatus(var1);

      for (SccButton var10 : this.headButtons) {
         var10.render(
            var1,
            this.font,
            this.overlay != LogicEditorScreen.Overlay.NONE && this.route == null ? var2 : var7,
            this.overlay != LogicEditorScreen.Overlay.NONE && this.route == null ? var3 : var8
         );
      }

      for (SccButton var15 : this.railButtons) {
         var15.render(var1, this.font, var7, var8);
      }

      if (!LogicLibrary.paletteOpen) {
         for (int var13 = 0; var13 < KINDS.length; var13++) {
            StarFx.disc(var1, this.palX + 6, this.palY + this.palH / 2 + 14 + var13 * 9, 2, StarFx.argb(kindRgb(KINDS[var13]), 1.0F));
         }
      }

      if (this.route != null) {
         this.route.render(var1, var2, var3);
      } else if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         this.drawOverlay(var1, var2, var3);
         if (!SccButton.renderTooltips(this.headButtons, var1, this.font, var2, var3)) {
            ;
         }
      } else if (this.drag == LogicEditorScreen.Drag.PALETTE && this.paletteType != null) {
         LogicPlan.Type var14 = LogicPlan.type(this.paletteType);
         if (var14 != null) {
            String var16 = Component.translatable("scc.logic.node." + var14.id()).getString();
            int var11 = this.font.width(var16) + 26;
            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 400.0F);
            var1.fill(var2 + 6, var3 + 2, var2 + 6 + var11, var3 + 17, -535816672);
            var1.fill(var2 + 6, var3 + 2, var2 + 8, var3 + 17, StarFx.argb(kindRgb(var14.kind()), 1.0F));
            drawIcon(var1, this.font, var14.id(), var2 + 10, var3 + 3, 12);
            var1.drawString(this.font, var16, var2 + 26, var3 + 6, -1, false);
            var1.pose().popPose();
         }
      } else if (!SccButton.renderTooltips(this.headButtons, var1, this.font, var2, var3)) {
         if (!SccButton.renderTooltips(this.railButtons, var1, this.font, var2, var3)) {
            if (!SccButton.renderTooltips(this.insButtons, var1, this.font, var2, var3)) {
               if (!SccButton.renderTooltips(this.emptyButtons, var1, this.font, var2, var3)) {
                  this.tooltips(var1, var2, var3);
               }
            }
         }
      }
   }

   private void drawCanvas(GuiGraphics var1, int var2, int var3) {
      StarFx.stage(var1, this.cx, this.cy, this.cw, this.ch, 11832575, this.pos.asLong());
      var1.enableScissor(this.cx + 1, this.cy + 1, this.cx + this.cw - 1, this.cy + this.ch - 1);
      double var4 = 24.0 * this.zoom;
      if (var4 >= 8.0) {
         double[] var6 = this.toWorld(this.cx, this.cy);
         int var7 = (int)Math.floor(var6[0] / 24.0);
         int var8 = (int)Math.floor(var6[1] / 24.0);
         int var9 = (int)(this.cw / var4) + 2;
         int var10 = (int)(this.ch / var4) + 2;

         for (int var11 = 0; var11 <= var9; var11++) {
            for (int var12 = 0; var12 <= var10; var12++) {
               int var13 = var7 + var11;
               int var14 = var8 + var12;
               int var15 = (int)Math.round(this.sx(var13 * 24));
               int var16 = (int)Math.round(this.sy(var14 * 24));
               boolean var17 = Math.floorMod(var13, 4) == 0 && Math.floorMod(var14, 4) == 0;
               var1.fill(var15, var16, var15 + 1, var16 + 1, var17 ? 1353300192 : 581548256);
            }
         }
      }

      this.drawLinks(var1);
      if (this.drag == LogicEditorScreen.Drag.LINK) {
         LogicPlan.Node var18 = this.plan.node(this.linkFrom);
         if (var18 != null) {
            float var20 = (float)this.sx(var18.x + nodeW(var18));
            float var22 = (float)this.sy(portY(var18, this.linkOut));
            int var25 = kindRgb(var18.kind().kind());
            this.bezier(var1, var20, var22, (float)this.dragX, (float)this.dragY, var25, true, 0.0F);
         }
      }

      LogicPlan.Node var19 = this.nodeAt(var2, var3);
      int[] var21 = this.portAt(var2, var3);
      var1.pose().pushPose();
      var1.pose().translate((float)(this.cx + this.cw / 2.0 + this.panX), (float)(this.cy + this.ch / 2.0 + this.panY), 0.0F);
      var1.pose().scale((float)this.zoom, (float)this.zoom, (float)this.zoom);

      for (LogicPlan.Node var26 : this.plan.nodes) {
         this.drawNode(var1, var26, var19 == var26, var21);
      }

      var1.pose().popPose();
      if (this.drag == LogicEditorScreen.Drag.BAND) {
         int var24 = (int)Math.min(this.dragStartX, this.dragX);
         int var27 = (int)Math.min(this.dragStartY, this.dragY);
         int var28 = (int)Math.max(this.dragStartX, this.dragX);
         int var29 = (int)Math.max(this.dragStartY, this.dragY);
         var1.fill(var24, var27, var28, var29, 576702968);
         SccGui.outline(var1, var24, var27, var28 - var24, var29 - var27, -1067464200);
      }

      var1.disableScissor();
      this.drawEmpty(var1, var2, var3);
   }

   private void drawEmpty(GuiGraphics var1, int var2, int var3) {
      this.emptyButtons.clear();
      if (this.plan.nodes.isEmpty()) {
         int var4 = Math.min(this.cw - 24, 300);
         if (var4 >= 140) {
            MutableComponent var5 = Component.translatable("scc.logic.empty.body");
            int var6 = this.font.split(var5, var4 - 20).size();
            int var7 = 58 + var6 * 10 + 8 + 22;
            int var8 = this.cx + (this.cw - var4) / 2;
            int var9 = this.cy + Math.max(8, (this.ch - var7) / 2);
            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 50.0F);
            var1.fill(var8, var9, var8 + var4, var9 + var7, -536014308);
            StarFx.frame(var1, var8, var9, var4, var7, 15909198);
            String var10 = Component.translatable("scc.logic.empty.title").getString();
            var1.drawString(this.font, var10, var8 + (var4 - this.font.width(var10)) / 2, var9 + 9, -868018, false);
            String[] var11 = new String[]{"stock", "compare", "order"};
            LogicPlan.Kind[] var12 = new LogicPlan.Kind[]{LogicPlan.Kind.SOURCE, LogicPlan.Kind.LOGIC, LogicPlan.Kind.ACTION};
            int var13 = Math.min(78, (var4 - 40) / 3);
            int var14 = (var4 - 20 - var13 * 3) / 2;
            int var15 = var9 + 24;

            for (int var16 = 0; var16 < 3; var16++) {
               int var17 = var8 + 10 + var16 * (var13 + var14);
               int var18 = kindRgb(var12[var16]);
               var1.fill(var17, var15, var17 + var13, var15 + 26, StarFx.argb(var18, 0.7F));
               var1.fill(var17 + 1, var15 + 1, var17 + var13 - 1, var15 + 25, -267118042);
               var1.fill(var17 + 1, var15 + 1, var17 + var13 - 1, var15 + 10, StarFx.blend(0xFF000000 | var18, -16777216, 0.4F));
               drawIcon(var1, this.font, var11[var16], var17 + 3, var15 + 11, 12);
               SccGui.clipped(
                  var1,
                  this.font,
                  Component.translatable("scc.logic.cat." + var12[var16].name().toLowerCase(Locale.ROOT)).getString(),
                  var17 + 3,
                  var15 + 2,
                  var13 - 6,
                  -1
               );
               SccGui.clipped(
                  var1, this.font, Component.translatable("scc.logic.node." + var11[var16]).getString(), var17 + 18, var15 + 14, var13 - 20, -1511947
               );
               if (var16 < 2) {
                  int var19 = var17 + var13 + 2;
                  int var20 = var15 + 13;
                  SccGui.arrow(var1, var19, var20, Math.max(4, var14 - 4), StarFx.argb(var18, 1.0F));
               }
            }

            SccGui.wrapped(var1, this.font, var5, var8 + 10, var15 + 34, var4 - 20, var6, -3550752);
            int var22 = var9 + var7 - 22;
            int var23 = (var4 - 26) / 2;
            SccButton var24 = new SccButton(
                  Component.translatable("scc.logic.empty.templates").getString(), () -> this.toggleOverlay(LogicEditorScreen.Overlay.TEMPLATES)
               )
               .bounds(var8 + 10, var22, var23, 14);
            var24.tooltip(Component.translatable("scc.logic.btn.templates.tip").getString());
            var24.selected = true;
            SccButton var25 = new SccButton(
                  Component.translatable("scc.logic.empty.library").getString(), () -> this.toggleOverlay(LogicEditorScreen.Overlay.LIBRARY)
               )
               .bounds(var8 + 16 + var23, var22, var23, 14);
            var25.tooltip(Component.translatable("scc.logic.btn.library.tip").getString());
            this.emptyButtons.add(var24);
            this.emptyButtons.add(var25);

            for (SccButton var21 : this.emptyButtons) {
               var21.render(var1, this.font, var2, var3);
            }

            String var27 = Component.translatable("scc.logic.empty.help").getString();
            SccGui.clipped(var1, this.font, var27, var8 + (var4 - Math.min(var4 - 8, this.font.width(var27))) / 2, var9 + var7 + 4, var4 - 8, -5984574);
            var1.pose().popPose();
         }
      }
   }

   private void drawLinks(GuiGraphics var1) {
      float var2 = StarFx.time();

      for (LogicPlan.Link var4 : this.plan.links) {
         LogicPlan.Node var5 = this.plan.node(var4.from());
         LogicPlan.Node var6 = this.plan.node(var4.to());
         if (var5 != null && var6 != null && var5.kind() != null) {
            float var7 = (float)this.sx(var5.x + nodeW(var5));
            float var8 = (float)this.sy(portY(var5, var4.out()));
            float var9 = (float)this.sx(var6.x);
            float var10 = (float)this.sy(portY(var6, var4.in()));
            boolean var11 = var5.kind().kind() == LogicPlan.Kind.ROUTE;
            boolean var12 = var11 || this.liveOn(var5);
            this.bezier(var1, var7, var8, var9, var10, kindRgb(var5.kind().kind()), var12, var2 + var4.from() * 7 + var4.to() * 3);
         }
      }
   }

   private boolean liveOn(LogicPlan.Node var1) {
      if ("blink".equals(var1.type) && this.liveBlink.contains(var1.id)) {
         return blinkPhase(var1);
      }

      Long var2 = this.live.get(var1.id);
      return var2 != null && var2 != 0L;
   }

   private static boolean blinkPhase(LogicPlan.Node var0) {
      long var1 = Math.max(0L, Math.min(1200L, var0.num("high")));
      long var3 = Math.max(0L, Math.min(1200L, var0.num("low")));
      if (var1 == 0L) {
         return false;
      }

      if (var3 == 0L) {
         return true;
      }

      Minecraft var5 = Minecraft.getInstance();
      long var6 = var5.level == null ? 0L : var5.level.getGameTime();
      return Math.floorMod(var6, var1 + var3) < var1;
   }

   private void bezier(GuiGraphics var1, float var2, float var3, float var4, float var5, int var6, boolean var7, float var8) {
      float var9 = Math.max(30.0F * (float)this.zoom, Math.abs(var4 - var2) * 0.5F);
      float var10 = var2 + var9;
      float var11 = var4 - var9;
      byte var12 = 28;
      float[] var13 = new float[var12 + 1];
      float[] var14 = new float[var12 + 1];

      for (int var15 = 0; var15 <= var12; var15++) {
         float var16 = (float)var15 / var12;
         float var17 = 1.0F - var16;
         var13[var15] = var17 * var17 * var17 * var2
            + 3.0F * var17 * var17 * var16 * var10
            + 3.0F * var17 * var16 * var16 * var11
            + var16 * var16 * var16 * var4;
         var14[var15] = var17 * var17 * var17 * var3 + 3.0F * var17 * var17 * var16 * var3 + 3.0F * var17 * var16 * var16 * var5 + var16 * var16 * var16 * var5;
      }

      Matrix4f var28 = var1.pose().last().pose();
      VertexConsumer var29 = var1.bufferSource().getBuffer(RenderType.gui());
      float var30 = (float)Math.max(1.0, 1.4 * this.zoom);
      int var18 = StarFx.argb(var6, var7 ? 0.22F : 0.08F);
      int var19 = var7 ? StarFx.argb(StarFx.blend(0xFF000000 | var6, -1, 0.25F), 0.95F) : StarFx.argb(var6, 0.45F);

      for (int var20 = 0; var20 < var12; var20++) {
         quad(var29, var28, var13[var20], var14[var20], var13[var20 + 1], var14[var20 + 1], var30 * 3.2F, var18);
      }

      for (int var31 = 0; var31 < var12; var31++) {
         quad(var29, var28, var13[var31], var14[var31], var13[var31 + 1], var14[var31 + 1], var30, var19);
      }

      if (var7) {
         float var32 = (StarFx.time() * 0.025F + var8 * 0.01F) % 1.0F;

         for (int var21 = 0; var21 < 3; var21++) {
            float var22 = (var32 + var21 / 3.0F) % 1.0F;
            int var23 = Math.min(var12 - 1, (int)(var22 * var12));
            float var24 = var22 * var12 - var23;
            float var25 = var13[var23] + (var13[var23 + 1] - var13[var23]) * var24;
            float var26 = var14[var23] + (var14[var23 + 1] - var14[var23]) * var24;
            float var27 = (float)Math.max(0.8, 1.1 * this.zoom);
            quad(var29, var28, var25 - var27 * 2.2F, var26, var25 + var27 * 2.2F, var26, var27 * 3.4F, StarFx.argb(var6, 0.3F));
            quad(var29, var28, var25 - var27, var26, var25 + var27, var26, var27 * 2.0F, -251658241);
         }
      }

      var1.flush();
   }

   private static void quad(VertexConsumer var0, Matrix4f var1, float var2, float var3, float var4, float var5, float var6, int var7) {
      float var8 = var4 - var2;
      float var9 = var5 - var3;
      float var10 = (float)Math.sqrt(var8 * var8 + var9 * var9);
      if (!(var10 < 0.01F)) {
         float var11 = -var9 / var10 * var6 / 2.0F;
         float var12 = var8 / var10 * var6 / 2.0F;
         var0.addVertex(var1, var2 + var11, var3 + var12, 0.0F).setColor(var7);
         var0.addVertex(var1, var4 + var11, var5 + var12, 0.0F).setColor(var7);
         var0.addVertex(var1, var4 - var11, var5 - var12, 0.0F).setColor(var7);
         var0.addVertex(var1, var2 - var11, var3 - var12, 0.0F).setColor(var7);
      }
   }

   private void drawNote(GuiGraphics var1, LogicPlan.Node var2, boolean var3) {
      int var4 = var2.x;
      int var5 = var2.y;
      int var6 = nodeW(var2);
      int var7 = nodeH(var2);
      int var8 = noteRgb(var2);
      boolean var9 = this.selected.contains(var2.id);
      var1.fill(var4 + 2, var5 + 3, var4 + var6 + 2, var5 + var7 + 3, 1140850688);
      if (var9) {
         var1.fill(var4 - 2, var5 - 2, var4 + var6 + 2, var5 + var7 + 2, StarFx.argb(var8, 0.35F));
      }

      var1.fill(var4, var5, var4 + var6, var5 + var7, StarFx.argb(var8, !var3 && !var9 ? 0.55F : 0.9F));
      StarFx.vGradient(var1, var4 + 1, var5 + 1, var4 + var6 - 1, var5 + var7 - 1, -265670854, -266460629);
      var1.fill(var4 + 1, var5 + 1, var4 + 4, var5 + var7 - 1, StarFx.argb(var8, 1.0F));
      List var10 = noteLines(var2);
      boolean var11 = var2.param("note").isBlank();

      for (int var12 = 0; var12 < var10.size(); var12++) {
         var1.drawString(this.font, (FormattedCharSequence)var10.get(var12), var4 + 9, var5 + 6 + var12 * 10, var11 ? -7497813 : -1186094, false);
      }
   }

   private void drawNode(GuiGraphics var1, LogicPlan.Node var2, boolean var3, @Nullable int[] var4) {
      LogicPlan.Type var5 = var2.kind();
      if (var5 != null) {
         if (var5.kind() == LogicPlan.Kind.NOTE) {
            this.drawNote(var1, var2, var3);
         } else {
            int var6 = var2.x;
            int var7 = var2.y;
            int var8 = nodeW(var2);
            int var9 = nodeH(var2);
            int var10 = kindRgb(var5.kind());
            boolean var11 = this.selected.contains(var2.id);
            String var12 = this.liveErr.get(var2.id);
            var1.fill(var6 + 2, var7 + 3, var6 + var8 + 2, var7 + var9 + 3, 1426063360);
            if (var11) {
               var1.fill(var6 - 2, var7 - 1, var6 + var8 + 2, var7 + var9 + 1, StarFx.argb(var10, 0.3F));
               var1.fill(var6 - 1, var7 - 2, var6 + var8 + 1, var7 + var9 + 2, StarFx.argb(var10, 0.3F));
            }

            int var13 = var12 != null
               ? -1019528
               : (var11 ? StarFx.argb(StarFx.blend(0xFF000000 | var10, -1, 0.5F), 1.0F) : StarFx.argb(var10, var3 ? 0.85F : 0.55F));
            var1.fill(var6 + 1, var7, var6 + var8 - 1, var7 + var9, var13);
            var1.fill(var6, var7 + 1, var6 + var8, var7 + var9 - 1, var13);
            StarFx.vGradient(var1, var6 + 1, var7 + 1, var6 + var8 - 1, var7 + var9 - 1, -233168333, -234090214);
            int var14 = StarFx.blend(0xFF000000 | var10, -16777216, 0.3F);
            int var15 = StarFx.blend(0xFF000000 | var10, -16777216, 0.62F);
            StarFx.vGradient(var1, var6 + 1, var7 + 1, var6 + var8 - 1, var7 + 14, var14, var15);
            var1.fill(var6 + 1, var7 + 1, var6 + var8 - 1, var7 + 2, StarFx.argb(16777215, 0.25F));
            var1.fill(var6 + 1, var7 + 14, var6 + var8 - 1, var7 + 14 + 1, StarFx.argb(var10, 0.7F));
            drawIcon(var1, this.font, var2.type, var6 + 3, var7 + 2, 11);
            String var16 = Component.translatable("scc.logic.node." + var2.type).getString();
            String var17 = this.valueText(var2);
            int var18 = var17.isEmpty() ? 0 : this.font.width(var17) + 6;
            SccGui.clipped(var1, this.font, var16, var6 + 16, var7 + 4, var8 - 21 - var18 - (var12 != null ? 8 : 0), -1);
            if (!var17.isEmpty()) {
               int var19 = this.liveOn(var2) ? -4589882 : -4668714;
               var1.drawString(this.font, var17, var6 + var8 - 5 - this.font.width(var17) - (var12 != null ? 8 : 0), var7 + 4, var19, false);
            }

            if (var12 != null) {
               var1.fill(var6 + var8 - 10, var7 + 3, var6 + var8 - 3, var7 + 11, -1019528);
               var1.drawString(this.font, "!", var6 + var8 - 8, var7 + 3, -1, false);
            }

            int var30 = var7 + 14 + 3;
            if (hasItem(var2)) {
               StackKey var20 = itemOf(var2);
               SccGui.inset(var1, var6 + 5, var30, 18, 18);
               int var22 = -1511947;
               String var21;
               if (var20 != null) {
                  var1.renderItem(var20.display(), var6 + 6, var30 + 1);
                  StarFx.flat(var1);
                  var21 = var20.display().getHoverName().getString();
               } else if (!var2.param("item").isEmpty()) {
                  var21 = Component.translatable("scc.logic.item.missing", new Object[]{var2.param("item").split("[^a-z0-9_:./-]", 2)[0]}).getString();
                  var22 = -1019528;
               } else if ("jobend".equals(var2.type)) {
                  var21 = Component.translatable("scc.logic.item.any").getString();
                  var22 = -5984574;
               } else {
                  var21 = Component.translatable("scc.logic.pick").getString();
                  var22 = -7497813;
               }

               SccGui.clipped(var1, this.font, var21, var6 + 27, var30 + 5, var8 - 32, var22);
               var30 += 21;
            }

            if ("display".equals(var2.type)) {
               Long var31 = this.live.get(var2.id);
               String var35 = var31 == null ? "-" : SccGui.shortNumber(var31);
               var1.pose().pushPose();
               var1.pose().translate(var6 + var8 / 2.0F - this.font.width(var35), var30, 0.0F);
               var1.pose().scale(2.0F, 2.0F, 1.0F);
               var1.drawString(this.font, var35, 0, 0, -868018, false);
               var1.pose().popPose();
               var30 += 18;
            }

            if (hasSummary(var2)) {
               int var32 = var6 + 6;
               if ("blink".equals(var2.type)) {
                  boolean var36 = this.liveBlink.contains(var2.id) && blinkPhase(var2);
                  StarFx.disc(var1, var6 + 9, var30 + 4, 3, var36 ? -11654 : -12959926);
                  if (var36) {
                     StarFx.disc(var1, var6 + 9, var30 + 4, 5, 1090507386);
                  }

                  var32 = var6 + 16;
               }

               boolean var37 = "surplus".equals(var2.type) && var2.num("destroy") == 1L;
               SccGui.clipped(var1, this.font, this.summary(var2), var32, var30 + 1, var6 + var8 - 6 - var32, var37 ? -1019528 : -5984574);
               var30 += 11;
            }

            if ("route".equals(var2.type)) {
               List var33 = LogicPlan.routeEntries(var2);
               if (var33.isEmpty()) {
                  SccGui.clipped(var1, this.font, Component.translatable("scc.logic.route.none").getString(), var6 + 6, var30 + 1, var8 - 12, -7497813);
               }

               for (int var38 = 0; var38 < Math.min(5, var33.size()); var38++) {
                  if (var38 == 4 && var33.size() > 5) {
                     SccGui.clipped(var1, this.font, "+" + (var33.size() - 4), var6 + 6, var30 + 1 + var38 * 11, var8 - 12, -7497813);
                     break;
                  }

                  LogicPlan.RouteEntry var41 = (LogicPlan.RouteEntry)var33.get(var38);
                  String var23 = var38 + 1 + ". " + var41.item().display().getHoverName().getString() + " · " + entryShort(var41);
                  SccGui.clipped(var1, this.font, var23, var6 + 6, var30 + 1 + var38 * 11, var8 - 12, -3148330);
               }
            }

            float var34 = 0.55F + 0.45F * (float)Math.sin(StarFx.time() * 0.25F);

            for (int var39 = 0; var39 < var5.ins().length; var39++) {
               int var42 = portY(var2, var39);
               boolean var44 = this.plan.into(var2.id, var39) != null;
               String var24 = var5.ins()[var39];
               boolean var25 = "route".equals(var24);
               int var26 = var25 ? kindRgb(LogicPlan.Kind.ROUTE) : 11122912;
               boolean var27 = this.drag == LogicEditorScreen.Drag.LINK && this.linkFits(var2, var39);
               if (var27) {
                  StarFx.disc(var1, var6, var42, 7, StarFx.argb(8118415, 0.3F * var34));
                  var26 = 8118415;
               }

               boolean var28 = var4 != null && var4[0] == var2.id && var4[1] == var39 && var4[2] == 0;
               port(
                  var1,
                  var6,
                  var42,
                  var26,
                  var44 || var28,
                  "bool".equals(LogicPlan.portKind(var2.type, var24, false)),
                  this.drag == LogicEditorScreen.Drag.LINK && !var27
               );
               String var29 = Component.translatable("scc.logic.port." + var24).getString();
               if (!var44 && !var25) {
                  var29 = var29 + " " + var2.param(var24);
               }

               SccGui.clipped(var1, this.font, var29, var6 + 6, var42 - 4, var8 / 2 + 14, var44 ? -1511947 : -7497813);
            }

            for (int var40 = 0; var40 < var5.outs().length; var40++) {
               int var43 = portY(var2, var40);
               boolean var45 = false;

               for (LogicPlan.Link var48 : this.plan.links) {
                  if (var48.from() == var2.id && var48.out() == var40) {
                     var45 = true;
                     break;
                  }
               }

               boolean var47 = var4 != null && var4[0] == var2.id && var4[1] == var40 && var4[2] == 1;
               port(var1, var6 + var8, var43, var10, var45 || var47, var5.kind() != LogicPlan.Kind.ROUTE && LogicPlan.boolOut(var2), false);
               String var49 = Component.translatable("scc.logic.port." + var5.outs()[var40]).getString();
               var1.drawString(this.font, var49, var6 + var8 - 6 - this.font.width(var49), var43 - 4, -1511947, false);
            }
         }
      }
   }

   private static void port(GuiGraphics var0, int var1, int var2, int var3, boolean var4, boolean var5, boolean var6) {
      float var7 = var6 ? 0.35F : 1.0F;
      if (var5) {
         var0.fill(var1 - 4, var2 - 4, var1 + 4, var2 + 4, StarFx.argb(var3, 0.22F * var7));
         var0.fill(var1 - 2, var2 - 2, var1 + 3, var2 + 3, StarFx.argb(var3, var7));
         var0.fill(var1 - 1, var2 - 1, var1 + 2, var2 + 2, var4 ? StarFx.argb(StarFx.blend(0xFF000000 | var3, -1, 0.35F), var7) : -15986406);
         if (var4) {
            StarFx.px(var0, var1, var2, -1);
         }
      } else {
         StarFx.disc(var0, var1, var2, 4, StarFx.argb(var3, 0.25F * var7));
         StarFx.disc(var0, var1, var2, 2, var4 ? StarFx.argb(StarFx.blend(0xFF000000 | var3, -1, 0.35F), var7) : -15986406);
         StarFx.ring(var0, var1, var2, 2, StarFx.argb(var3, var7));
         if (var4) {
            StarFx.px(var0, var1, var2, -1);
         }
      }
   }

   @Nullable
   private static StackKey itemOf(LogicPlan.Node var0) {
      String var1 = var0.param("item");
      return var1.isEmpty() ? null : StackKey.decode(var1);
   }

   private String valueText(LogicPlan.Node var1) {
      LogicPlan.Type var2 = var1.kind();
      if (var2 == null || var2.kind() == LogicPlan.Kind.ROUTE || "display".equals(var1.type)) {
         return "";
      }

      if ("blink".equals(var1.type)) {
         return this.liveBlink.contains(var1.id) ? (blinkPhase(var1) ? "●" : "○") : "";
      }

      Long var3 = this.live.get(var1.id);
      if (var3 == null) {
         return this.liveSeen ? "" : "…";
      }

      if (!"power".equals(var1.type) && (!"machine".equals(var1.type) || !"fill".equals(var1.param("what")))) {
         if ("order".equals(var1.type)) {
            return var3 != 0L ? "▶" : "";
         } else if ("calc".equals(var1.type)) {
            return var3 != 0L ? "▶" : "||";
         } else if (LogicPlan.boolOut(var1) && var2.outs().length > 0) {
            return var3 != 0L ? "1" : "0";
         } else {
            return SccGui.shortNumber(var3);
         }
      } else {
         return var3 + "%";
      }
   }

   @Nullable
   private LogicEditorScreen.Proc procOf(LogicPlan.Node var1) {
      String var2 = var1.param("pos");

      for (LogicEditorScreen.Proc var4 : this.procs) {
         if (var4.pos().equals(var2)) {
            return var4;
         }
      }

      return null;
   }

   private String procName(LogicPlan.Node var1) {
      String var2 = var1.param("pos");
      if (var2.isEmpty()) {
         return Component.translatable("scc.logic.calc.none").getString();
      }

      LogicEditorScreen.Proc var3 = this.procOf(var1);
      return var3 == null ? var2 : var3.name();
   }

   private String summary(LogicPlan.Node var1) {
      return switch (var1.type) {
         case "clock" -> Component.translatable("scc.logic.sum.clock", new Object[]{var1.param("secs")}).getString();
         case "daytime" -> Component.translatable(var1.num("night") != 0L ? "scc.logic.night.1" : "scc.logic.night.0").getString();
         case "const" -> var1.param("value");
         case "compare" -> "A " + var1.param("op") + " B";
         case "math" -> {
            switch (var1.param("op")) {
               case "min":
               case "max":
                  yield var1.param("op") + "(A, B)";
               default:
                  yield "A " + var1.param("op") + " B";
            }
         }
         case "delay" -> Component.translatable("scc.logic.sum.delay", new Object[]{var1.param("secs")}).getString();
         case "order" -> "edge".equals(var1.param("mode"))
            ? Component.translatable("scc.logic.sum.order.edge", new Object[]{var1.param("amount")}).getString()
            : Component.translatable("scc.logic.sum.order.fill", new Object[]{this.plan.into(var1.id, 1) != null ? "→" : var1.param("target")}).getString();
         case "redstone_out" -> Component.translatable("scc.logic.side." + var1.param("side")).getString()
            + " · "
            + Component.translatable("scc.logic.rsmode." + var1.param("mode")).getString();
         case "message" -> var1.param("text").isEmpty() ? "-" : "“" + var1.param("text") + "”";
         case "machine" -> Component.translatable("scc.logic.what." + var1.param("what")).getString() + ": " + this.procName(var1);
         case "calc" -> this.procName(var1);
         case "jobend" -> Component.translatable("scc.logic.jobend." + var1.param("what")).getString();
         case "radio_rx", "radio_tx" -> var1.param("channel").isBlank()
            ? Component.translatable("scc.logic.channel.none").getString()
            : Component.translatable("scc.logic.sum.channel", new Object[]{var1.param("channel")}).getString();
         case "player" -> "near".equals(var1.param("what"))
            ? Component.translatable(
                  "scc.logic.sum.player.near",
                  new Object[]{var1.param("range"), var1.param("name").isBlank() ? Component.translatable("scc.logic.player.anyone") : var1.param("name")}
               )
               .getString()
            : (
               var1.param("name").isBlank()
                  ? Component.translatable("scc.logic.sum.player.count").getString()
                  : Component.translatable("scc.logic.sum.player.online", new Object[]{var1.param("name")}).getString()
            );
         case "blink" -> Component.translatable("scc.logic.sum.blink", new Object[]{var1.param("high"), var1.param("low")}).getString();
         case "surplus" -> var1.num("destroy") == 1L
            ? Component.translatable("scc.logic.sum.surplus.destroy", new Object[]{var1.param("keep")}).getString()
            : Component.translatable("scc.logic.sum.surplus", new Object[]{var1.param("keep"), Component.translatable("scc.logic.side." + var1.param("side"))})
               .getString();
         default -> "";
      };
   }

   static String entryShort(LogicPlan.RouteEntry var0) {
      if (!var0.own()) {
         RecipeBook var1 = AnalysisManager.get().book();
         SccRecipe var2 = var1 == null ? null : CraftSim.recipeById(var0.recipeId(), var0.item(), var1);
         return var2 == null ? var0.recipeId() : categoryName(var2.typeId().toString());
      } else {
         return categoryName(var0.category());
      }
   }

   static String categoryName(@Nullable String var0) {
      if (var0 == null) {
         return "?";
      }

      if (isTradeCategory(var0)) {
         return Component.translatable("scc.gui.tree.trade").getString();
      }

      ItemStack var1 = categoryIcon(var0);
      return !var1.isEmpty() ? var1.getHoverName().getString() : var0;
   }

   private static boolean isTradeCategory(String var0) {
      return VillagerTrades.TYPE.toString().equals(var0);
   }

   static ItemStack categoryIcon(String var0) {
      if (isTradeCategory(var0)) {
         return new ItemStack(Items.EMERALD);
      }

      RecipeBook var1 = AnalysisManager.get().book();
      if (var1 == null) {
         return ItemStack.EMPTY;
      }

      for (String var3 : var1.catalystsOf(var0)) {
         ResourceLocation var4 = ResourceLocation.tryParse(var3);
         if (var4 != null) {
            Item var5 = (Item)BuiltInRegistries.ITEM.get(var4);
            if (var5 != Items.AIR) {
               return new ItemStack(var5);
            }
         }
      }

      return var0.equals("minecraft:crafting") ? new ItemStack(Items.CRAFTING_TABLE) : ItemStack.EMPTY;
   }

   private List<LogicEditorScreen.PalRow> paletteRows() {
      String var1 = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);
      ArrayList var2 = new ArrayList();

      for (LogicPlan.Kind var6 : KINDS) {
         ArrayList var7 = new ArrayList();

         for (LogicPlan.Type var9 : LogicPlan.types()) {
            if (var9.kind() == var6) {
               String var10 = Component.translatable("scc.logic.node." + var9.id()).getString().toLowerCase(Locale.ROOT);
               String var11 = Component.translatable("scc.logic.desc." + var9.id()).getString().toLowerCase(Locale.ROOT);
               if (var1.isEmpty() || var10.contains(var1) || var9.id().contains(var1) || var11.contains(var1)) {
                  var7.add(new LogicEditorScreen.PalRow(var6, var9.id()));
               }
            }
         }

         if (!var7.isEmpty() || var1.isEmpty()) {
            var2.add(new LogicEditorScreen.PalRow(var6, null));
            if (!var1.isEmpty() || !this.collapsed.contains(var6.name())) {
               var2.addAll(var7);
            }
         }
      }

      return var2;
   }

   private void drawPalette(GuiGraphics var1, int var2, int var3) {
      SccGui.panel(var1, this.palX, this.palY, this.palW, this.palH, SccGui.PANEL);
      if (LogicLibrary.paletteOpen) {
         this.search.render(var1, var2, var3, 0.0F);
         List var4 = this.paletteRows();
         int var5 = this.palY + 19 + 2;
         int var6 = this.palY + this.palH - 14;
         int var7 = (var6 - var5) / 15;
         this.paletteScroll = Math.max(0, Math.min(this.paletteScroll, Math.max(0, var4.size() - var7)));
         var1.enableScissor(this.palX + 1, var5, this.palX + this.palW - 1, var6);

         for (int var8 = this.paletteScroll; var8 < var4.size(); var8++) {
            int var9 = var5 + (var8 - this.paletteScroll) * 15;
            if (var9 > var6) {
               break;
            }

            LogicEditorScreen.PalRow var10 = (LogicEditorScreen.PalRow)var4.get(var8);
            int var11 = kindRgb(var10.kind());
            boolean var12 = var2 >= this.palX + 2 && var2 < this.palX + this.palW - 2 && var3 >= var9 && var3 < var9 + 15 && var3 < var6;
            if (var10.type() == null) {
               var1.fill(this.palX + 2, var9, this.palX + this.palW - 2, var9 + 15 - 1, StarFx.argb(var11, var12 ? 0.24F : 0.13F));
               var1.fill(this.palX + 2, var9, this.palX + 4, var9 + 15 - 1, StarFx.argb(var11, 1.0F));
               boolean var13 = !this.collapsed.contains(var10.kind().name()) || !this.search.getValue().isEmpty();
               var1.drawString(this.font, var13 ? "▾" : "▸", this.palX + 7, var9 + 4, StarFx.argb(var11, 1.0F), false);
               SccGui.clipped(
                  var1,
                  this.font,
                  Component.translatable("scc.logic.cat." + var10.kind().name().toLowerCase(Locale.ROOT)).getString(),
                  this.palX + 16,
                  var9 + 4,
                  this.palW - 20,
                  StarFx.argb(var11, 1.0F)
               );
            } else {
               if (var12) {
                  var1.fill(this.palX + 2, var9, this.palX + this.palW - 2, var9 + 15 - 1, SccGui.ROW_HOVER);
               }

               var1.fill(this.palX + 4, var9 + 1, this.palX + 5, var9 + 15 - 2, StarFx.argb(var11, 0.6F));
               drawIcon(var1, this.font, var10.type(), this.palX + 8, var9 + 1, 12);
               SccGui.clipped(
                  var1, this.font, Component.translatable("scc.logic.node." + var10.type()).getString(), this.palX + 24, var9 + 4, this.palW - 28, SccGui.TEXT
               );
            }
         }

         var1.disableScissor();
         if (var4.size() > var7 && var7 > 0) {
            int var14 = var6 - var5;
            int var15 = Math.max(10, var14 * var7 / var4.size());
            int var16 = var5 + (var14 - var15) * this.paletteScroll / Math.max(1, var4.size() - var7);
            var1.fill(this.palX + this.palW - 3, var16, this.palX + this.palW - 2, var16 + var15, -2136360736);
         }

         SccGui.fitted(
            var1,
            this.font,
            Component.translatable("scc.logic.inspector.stats", new Object[]{this.plan.nodes.size(), 96, this.plan.links.size()}).getString(),
            this.palX + 4,
            this.palY + this.palH - 11,
            this.palW - 18,
            SccGui.MUTED
         );
      }
   }

   @Nullable
   private LogicEditorScreen.PalRow paletteRowAt(double var1, double var3) {
      if (!LogicLibrary.paletteOpen) {
         return null;
      }

      if (!(var1 < this.palX + 2) && !(var1 >= this.palX + this.palW - 2)) {
         int var5 = this.palY + 19 + 2;
         if (!(var3 < var5) && !(var3 >= this.palY + this.palH - 14)) {
            int var6 = (int)((var3 - var5) / 15.0) + this.paletteScroll;
            List var7 = this.paletteRows();
            return var6 >= 0 && var6 < var7.size() ? (LogicEditorScreen.PalRow)var7.get(var6) : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private void toggleOverlay(LogicEditorScreen.Overlay var1) {
      this.overlay = this.overlay == var1 ? LogicEditorScreen.Overlay.NONE : var1;
      this.overlayScroll = 0;
      this.deleteArmedUntil = 0L;
      if (this.overlay == LogicEditorScreen.Overlay.LIBRARY) {
         this.library = LogicLibrary.list();
         this.librarySel = Math.max(0, Math.min(this.librarySel, this.library.size() - 1));
      }

      this.layoutOverlay();
   }

   private void layoutOverlay() {
      this.overlayButtons.clear();
      if (this.libName != null) {
         this.removeWidget(this.libName);
      }

      if (this.libDesc != null) {
         this.removeWidget(this.libDesc);
      }

      if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         this.ow = Math.min(this.panelW - 40, this.overlay == LogicEditorScreen.Overlay.HELP ? 470 : 540);
         this.oh = Math.min(this.panelH - 44, this.overlay == LogicEditorScreen.Overlay.HELP ? 300 : 310);
         if (this.overlay == LogicEditorScreen.Overlay.PICK_CALC) {
            this.ow = Math.min(this.panelW - 40, 300);
            this.oh = Math.min(this.panelH - 44, 40 + Math.max(1, this.procs.size()) * 22 + 10);
         }

         this.ox = this.left + (this.panelW - this.ow) / 2;
         this.oy = this.top + 18 + Math.max(0, (this.panelH - 18 - this.oh) / 2);
         this.overlayButtons
            .add(
               new SccButton(Component.translatable("scc.logic.overlay.close").getString(), () -> this.toggleOverlay(this.overlay))
                  .bounds(this.ox + this.ow - 56, this.oy + 3, 52, 12)
            );
         int var1 = Math.min(196, this.ow / 2 - 20);
         int var2 = this.ox + 8 + var1 + 8;
         int var3 = this.ow - var1 - 24;
         switch (this.overlay) {
            case TEMPLATES:
               SccButton var13 = new SccButton(
                     Component.translatable("scc.logic.tpl.insert").getString(),
                     () -> this.insertTemplate(LogicTemplates.IDS[Math.max(0, Math.min(this.templateSel, LogicTemplates.IDS.length - 1))])
                  )
                  .bounds(this.ox + this.ow - 8 - 110, this.oy + this.oh - 20, 110, 14);
               var13.selected = true;
               var13.tooltip(Component.translatable("scc.logic.tpl.insert.tip").getString());
               this.overlayButtons.add(var13);
               break;
            case LIBRARY:
               String var12 = this.libName == null ? "" : this.libName.getValue();
               String var5 = this.libDesc == null ? "" : this.libDesc.getValue();
               this.libName = new EditBox(this.font, this.ox + 9, this.oy + 32, var1 - 2, 12, Component.translatable("scc.logic.lib.name"));
               this.libName.setHint(Component.translatable("scc.logic.lib.name").withStyle(ChatFormatting.DARK_GRAY));
               this.libName.setMaxLength(48);
               this.libName.setValue(var12);
               this.libDesc = new EditBox(this.font, this.ox + 9, this.oy + 47, var1 - 2, 12, Component.translatable("scc.logic.lib.desc"));
               this.libDesc.setHint(Component.translatable("scc.logic.lib.desc").withStyle(ChatFormatting.DARK_GRAY));
               this.libDesc.setMaxLength(160);
               this.libDesc.setValue(var5);
               this.addWidget(this.libName);
               this.addWidget(this.libDesc);
               SccButton var6 = new SccButton(
                     Component.translatable(this.selected.isEmpty() ? "scc.logic.lib.save" : "scc.logic.lib.save.sel").getString(), this::librarySave
                  )
                  .bounds(this.ox + 8, this.oy + 62, var1, 14);
               var6.selected = true;
               var6.tooltip(Component.translatable("scc.logic.lib.save.tip").getString());
               this.overlayButtons.add(var6);
               int var7 = (var3 - 8) / 3;
               SccButton var8 = new SccButton(Component.translatable("scc.logic.lib.load").getString(), () -> this.libraryUse(false))
                  .bounds(var2, this.oy + this.oh - 38, var7, 14);
               var8.tooltip(Component.translatable("scc.logic.lib.load.tip").getString());
               SccButton var9 = new SccButton(Component.translatable("scc.logic.lib.insert").getString(), () -> this.libraryUse(true))
                  .bounds(var2 + var7 + 4, this.oy + this.oh - 38, var7, 14);
               var9.tooltip(Component.translatable("scc.logic.lib.insert.tip").getString());
               var9.selected = true;
               SccButton var10 = new SccButton(Component.translatable("scc.logic.lib.delete").getString(), this::libraryDelete)
                  .bounds(var2 + 2 * (var7 + 4), this.oy + this.oh - 38, var3 - 2 * (var7 + 4), 14);
               var10.tooltip(Component.translatable("scc.logic.lib.delete.tip").getString());
               this.overlayButtons.add(var8);
               this.overlayButtons.add(var9);
               this.overlayButtons.add(var10);
               SccButton var11 = new SccButton(
                     Component.translatable("scc.logic.lib.folder").getString(), () -> Util.getPlatform().openFile(LogicLibrary.dir().toFile())
                  )
                  .bounds(this.ox + 8, this.oy + this.oh - 20, var1, 14);
               var11.tooltip(Component.translatable("scc.logic.lib.folder.tip", new Object[]{LogicLibrary.dir().toString()}).getString());
               this.overlayButtons.add(var11);
               break;
            case HELP:
               SccButton var4 = new SccButton(
                     Component.translatable(LogicLibrary.inspectorAuto ? "scc.logic.help.auto.on" : "scc.logic.help.auto.off").getString(), () -> {
                        LogicLibrary.inspectorAuto = !LogicLibrary.inspectorAuto;
                        LogicLibrary.savePrefs();
                        this.layoutOverlay();
                     }
                  )
                  .bounds(this.ox + 8, this.oy + this.oh - 20, this.ow - 16, 14);
               var4.selected = LogicLibrary.inspectorAuto;
               var4.tooltip(Component.translatable("scc.logic.help.auto.tip").getString());
               this.overlayButtons.add(var4);
         }
      }
   }

   private void drawOverlay(GuiGraphics var1, int var2, int var3) {
      var1.pose().pushPose();
      var1.pose().translate(0.0F, 0.0F, 300.0F);
      var1.fill(this.left, this.top + 16, this.left + this.panelW, this.top + this.panelH, -1879048192);

      int var4 = switch (this.overlay) {
         case TEMPLATES -> 15909198;
         case LIBRARY -> 6281464;
         default -> 11832575;
         case PICK_CALC -> 15909198;
      };
      SccGui.panel(var1, this.ox, this.oy, this.ow, this.oh, SccGui.BG);
      SccGui.header(var1, this.ox + 1, this.oy + 1, this.ow - 2, 14);
      StarFx.frame(var1, this.ox, this.oy, this.ow, this.oh, var4);

      String var5 = switch (this.overlay) {
         case TEMPLATES -> "scc.logic.tpl.title";
         case LIBRARY -> "scc.logic.lib.title";
         default -> "scc.logic.help.title";
         case PICK_CALC -> "scc.logic.calc.pick";
      };
      SccGui.clipped(var1, this.font, Component.translatable(var5).getString(), this.ox + 8, this.oy + 4, this.ow - 72, 0xFF000000 | var4);
      List var6 = null;
      switch (this.overlay) {
         case TEMPLATES:
            var6 = this.drawTemplates(var1, var2, var3);
            break;
         case LIBRARY:
            var6 = this.drawLibrary(var1, var2, var3);
            break;
         case HELP:
            this.drawHelp(var1);
            break;
         case PICK_CALC:
            this.drawPickCalc(var1, var2, var3);
      }

      for (SccButton var8 : this.overlayButtons) {
         var8.render(var1, this.font, var2, var3);
      }

      if (this.overlay == LogicEditorScreen.Overlay.LIBRARY) {
         this.libName.render(var1, var2, var3, 0.0F);
         this.libDesc.render(var1, var2, var3, 0.0F);
      }

      if (!SccButton.renderTooltips(this.overlayButtons, var1, this.font, var2, var3) && var6 != null) {
         SccGui.tooltip(var1, this.font, var6, var2, var3);
      }

      var1.pose().popPose();
   }

   private int listW() {
      return Math.min(196, this.ow / 2 - 20);
   }

   @Nullable
   private List<Component> drawTemplates(GuiGraphics var1, int var2, int var3) {
      int var4 = this.listW();
      int var5 = this.ox + 8;
      int var6 = this.oy + 20;
      int var7 = this.oh - 28;
      SccGui.inset(var1, var5, var6, var4, var7);
      String[] var8 = LogicTemplates.IDS;
      this.templateSel = Math.max(0, Math.min(this.templateSel, var8.length - 1));

      for (int var9 = 0; var9 < var8.length; var9++) {
         int var10 = var6 + 1 + var9 * 30;
         if (var10 + 30 > var6 + var7) {
            break;
         }

         boolean var11 = var2 >= var5 && var2 < var5 + var4 && var3 >= var10 && var3 < var10 + 30;
         if (var9 == this.templateSel) {
            var1.fill(var5 + 1, var10, var5 + var4 - 1, var10 + 30, StarFx.argb(15909198, 0.22F));
         } else if (var11) {
            var1.fill(var5 + 1, var10, var5 + var4 - 1, var10 + 30, SccGui.ROW_HOVER);
         }

         var1.renderItem(templateIcon(var8[var9]), var5 + 4, var10 + 7);
         StarFx.flat(var1);
         SccGui.fitted(
            var1,
            this.font,
            Component.translatable("scc.logic.tpl." + var8[var9]).getString(),
            var5 + 24,
            var10 + 5,
            var4 - 28,
            var9 == this.templateSel ? -868018 : SccGui.TEXT
         );
         SccGui.fitted(
            var1, this.font, Component.translatable("scc.logic.tpl." + var8[var9] + ".short").getString(), var5 + 24, var10 + 16, var4 - 28, SccGui.MUTED
         );
      }

      int var16 = var5 + var4 + 8;
      int var17 = this.ow - var4 - 24;
      String var18 = var8[this.templateSel];
      LogicPlan var12 = LogicTemplates.build(var18, LogicEditorScreen::text);
      int var13 = Math.min(150, this.oh - 110);
      LogicPreview.draw(var1, this.font, var12, var16, var6, var17, var13, var18.hashCode());
      int var14 = var6 + var13 + 6;
      var1.drawString(this.font, Component.translatable("scc.logic.tpl." + var18).getString(), var16, var14, -868018, false);
      var14 += 12;
      int var15 = Math.max(1, (this.oy + this.oh - 26 - var14) / 10);
      SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.tpl." + var18 + ".desc"), var16, var14, var17, var15, -3550752);
      SccGui.clipped(
         var1,
         this.font,
         Component.translatable("scc.logic.tpl.hint", new Object[]{var12.nodes.size()}).getString(),
         var16,
         this.oy + this.oh - 17,
         var17 - 120,
         SccGui.MUTED
      );
      return null;
   }

   private static ItemStack templateIcon(String var0) {
      return switch (var0) {
         case "iron_alarm" -> new ItemStack(Items.IRON_INGOT);
         case "keep_stock" -> new ItemStack(Items.CHEST);
         case "overflow" -> new ItemStack(Items.COBBLESTONE);
         case "power_saver" -> new ItemStack(Items.LIGHTNING_ROD);
         case "night_shift" -> new ItemStack(Items.STONE_BRICKS);
         default -> new ItemStack(Items.REDSTONE_LAMP);
      };
   }

   @Nullable
   private List<Component> drawLibrary(GuiGraphics var1, int var2, int var3) {
      int var4 = this.listW();
      int var5 = this.ox + 8;
      var1.drawString(this.font, Component.translatable("scc.logic.lib.savehead").getString(), var5, this.oy + 21, -5984574, false);
      int var6 = this.oy + 82;
      int var7 = this.oh - 82 - 24;
      SccGui.inset(var1, var5, var6, var4, var7);
      if (this.library.isEmpty()) {
         SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.lib.empty"), var5 + 4, var6 + 4, var4 - 8, 8, SccGui.MUTED);
      }

      int var8 = Math.max(1, (var7 - 2) / 24);
      this.overlayScroll = Math.max(0, Math.min(this.overlayScroll, Math.max(0, this.library.size() - var8)));
      List var9 = null;

      for (int var10 = this.overlayScroll; var10 < this.library.size() && var10 < this.overlayScroll + var8; var10++) {
         LogicLibrary.Entry var11 = this.library.get(var10);
         int var12 = var6 + 1 + (var10 - this.overlayScroll) * 24;
         boolean var13 = var2 >= var5 && var2 < var5 + var4 && var3 >= var12 && var3 < var12 + 24;
         if (var10 == this.librarySel) {
            var1.fill(var5 + 1, var12, var5 + var4 - 1, var12 + 24, StarFx.argb(6281464, 0.22F));
         } else if (var13) {
            var1.fill(var5 + 1, var12, var5 + var4 - 1, var12 + 24, SccGui.ROW_HOVER);
         }

         SccGui.clipped(var1, this.font, var11.name(), var5 + 4, var12 + 3, var4 - 8, var11.error() != null ? -1019528 : SccGui.TEXT);
         String var14 = var11.error() != null
            ? Component.translatable("scc.logic.import." + var11.error()).getString()
            : Component.translatable(
                  "scc.logic.lib.entry", new Object[]{var11.nodes(), new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(var11.modified()))}
               )
               .getString();
         SccGui.clipped(var1, this.font, var14, var5 + 4, var12 + 13, var4 - 8, SccGui.MUTED);
         if (var13) {
            var9 = List.of(Component.literal(var11.file().getFileName().toString()).withStyle(ChatFormatting.GRAY));
         }
      }

      int var19 = var5 + var4 + 8;
      int var20 = this.ow - var4 - 24;
      int var21 = this.oy + 20;
      LogicLibrary.Entry var22 = this.library.isEmpty() ? null : this.library.get(Math.max(0, Math.min(this.librarySel, this.library.size() - 1)));
      int var23 = Math.min(150, this.oh - 100);
      if (var22 == null) {
         SccGui.inset(var1, var19, var21, var20, var23);
         SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.lib.intro"), var19 + 6, var21 + 6, var20 - 12, 12, SccGui.MUTED);
      } else if (var22.text() == null) {
         SccGui.inset(var1, var19, var21, var20, var23);
         SccGui.wrapped(
            var1,
            this.font,
            Component.translatable("scc.logic.lib.broken", new Object[]{Component.translatable("scc.logic.import." + var22.error())}),
            var19 + 6,
            var21 + 6,
            var20 - 12,
            8,
            -1019528
         );
      } else {
         LogicPlan var15 = LogicPlan.decode(var22.text());
         if (var15 != null) {
            LogicPreview.draw(var1, this.font, var15, var19, var21, var20, var23, var22.name().hashCode());
         }

         int var16 = var21 + var23 + 6;
         SccGui.clipped(var1, this.font, var22.name(), var19, var16, var20, -10495752);
         var16 += 12;
         String var17 = var22.description().isEmpty() ? Component.translatable("scc.logic.lib.nodesc").getString() : var22.description();
         int var18 = Math.max(1, (this.oy + this.oh - 42 - var16) / 10);
         SccGui.wrapped(var1, this.font, Component.literal(var17), var19, var16, var20, var18, var22.description().isEmpty() ? SccGui.MUTED : -3550752);
      }

      for (SccButton var27 : this.overlayButtons) {
         if (var27.label.equals(Component.translatable("scc.logic.lib.delete").getString())
            || var27.label.equals(Component.translatable("scc.logic.lib.delete.confirm").getString())) {
            boolean var28 = Util.getMillis() < this.deleteArmedUntil;
            var27.label = Component.translatable(var28 ? "scc.logic.lib.delete.confirm" : "scc.logic.lib.delete").getString();
            var27.alert = var28;
            var27.active = var22 != null;
         } else if (var27.label.equals(Component.translatable("scc.logic.lib.load").getString())
            || var27.label.equals(Component.translatable("scc.logic.lib.insert").getString())) {
            var27.active = var22 != null && var22.text() != null;
         }
      }

      String var25 = LogicLibrary.dir().toString();
      SccGui.clipped(var1, this.font, var25, var19, this.oy + this.oh - 17, var20, -9735032);
      return var9;
   }

   private void librarySave() {
      String var1 = this.libName.getValue().trim();
      if (var1.isEmpty()) {
         this.note(Component.translatable("scc.logic.lib.noname").getString(), SccGui.WARN);
         this.setFocused(this.libName);
         this.libName.setFocused(true);
      } else {
         LogicPlan var2 = this.selected.isEmpty() ? this.plan : this.selectionPart();
         if (var2.nodes.isEmpty()) {
            this.note(Component.translatable("scc.logic.export.empty").getString(), SccGui.WARN);
         } else {
            boolean var3 = LogicLibrary.exists(var1);
            String var4 = LogicLibrary.save(var1, this.libDesc.getValue(), var2);
            if (var4 != null) {
               this.note(Component.translatable("scc.logic.lib.err." + var4).getString(), SccGui.BAD);
            } else {
               this.library = LogicLibrary.list();
               this.librarySel = 0;

               for (int var5 = 0; var5 < this.library.size(); var5++) {
                  if (this.library.get(var5).file().getFileName().toString().equals(LogicLibrary.fileName(var1) + ".txt")) {
                     this.librarySel = var5;
                  }
               }

               this.note(
                  Component.translatable(var3 ? "scc.logic.lib.replaced" : "scc.logic.lib.saved", new Object[]{var1, var2.nodes.size()}).getString(),
                  SccGui.GOOD
               );
            }
         }
      }
   }

   private void libraryUse(boolean var1) {
      if (!this.library.isEmpty()) {
         LogicLibrary.Entry var2 = this.library.get(Math.max(0, Math.min(this.librarySel, this.library.size() - 1)));
         if (var2.text() != null) {
            if (var1) {
               if (this.importText(var2.text(), null)) {
                  this.overlay = LogicEditorScreen.Overlay.NONE;
               }
            } else {
               LogicPlan var3 = LogicPlan.decode(var2.text());
               if (var3 != null && var3.validate() == null) {
                  this.snapshot();
                  this.plan = var3;
                  this.selected.clear();
                  this.changed();
                  this.fit();
                  this.overlay = LogicEditorScreen.Overlay.NONE;
                  Map<String, Integer> var4 = LogicPlan.missingMods(var3);
                  if (!var4.isEmpty()) {
                     int var5 = 0;

                     for (int var7 : var4.values()) {
                        var5 += var7;
                     }

                     this.note(
                        Component.translatable("scc.logic.import.mods", new Object[]{var3.nodes.size(), var5, String.join(", ", var4.keySet())}).getString(),
                        SccGui.WARN
                     );
                  } else {
                     this.note(Component.translatable("scc.logic.lib.loaded", new Object[]{var2.name()}).getString(), SccGui.GOOD);
                  }
               } else {
                  this.note(Component.translatable("scc.logic.import.format").getString(), SccGui.BAD);
               }
            }
         }
      }
   }

   private void libraryDelete() {
      if (!this.library.isEmpty()) {
         long var1 = Util.getMillis();
         if (var1 >= this.deleteArmedUntil) {
            this.deleteArmedUntil = var1 + 3000L;
         } else {
            this.deleteArmedUntil = 0L;
            LogicLibrary.Entry var3 = this.library.get(Math.max(0, Math.min(this.librarySel, this.library.size() - 1)));
            if (LogicLibrary.delete(var3)) {
               this.note(Component.translatable("scc.logic.lib.deleted", new Object[]{var3.name()}).getString(), SccGui.ACCENT);
            }

            this.library = LogicLibrary.list();
            this.librarySel = Math.max(0, Math.min(this.librarySel, this.library.size() - 1));
         }
      }
   }

   private void drawHelp(GuiGraphics var1) {
      int var2 = (this.ow - 24) / 2;
      int var3 = this.ox + 8;
      int var4 = this.oy + 21;
      StarFx.section(var1, this.font, Component.translatable("scc.logic.help.controls").getString(), var3, var4, var3 + var2, 11832575);
      var4 += 13;

      for (String var8 : HELP_KEYS) {
         var4 += SccGui.wrapped(var1, this.font, Component.translatable(var8), var3, var4, var2, 3, -3550752) + 2;
      }

      int var21 = this.ox + 16 + var2;
      var4 = this.oy + 21;
      StarFx.section(var1, this.font, Component.translatable("scc.logic.help.legend").getString(), var21, var4, var21 + var2, 11832575);
      var4 += 14;

      for (LogicPlan.Kind var9 : KINDS) {
         int var10 = kindRgb(var9);
         var1.fill(var21, var4, var21 + 18, var4 + 9, StarFx.argb(var10, 0.8F));
         var1.fill(var21 + 1, var4 + 1, var21 + 17, var4 + 4, StarFx.blend(0xFF000000 | var10, -16777216, 0.3F));
         String var11 = Component.translatable("scc.logic.cat." + var9.name().toLowerCase(Locale.ROOT)).getString();
         String var12 = Component.translatable("scc.logic.help.kind." + var9.name().toLowerCase(Locale.ROOT)).getString();
         var1.drawString(this.font, var11, var21 + 22, var4 + 1, 0xFF000000 | var10, false);
         SccGui.clipped(var1, this.font, var12, var21 + 26 + this.font.width(var11), var4 + 1, var2 - 30 - this.font.width(var11), -5984574);
         var4 += 13;
      }

      var4 += 4;
      port(var1, var21 + 5, var4 + 4, 11122912, true, false, false);
      SccGui.clipped(var1, this.font, Component.translatable("scc.logic.help.port.num").getString(), var21 + 14, var4, var2 - 14, -3550752);
      var4 += 13;
      port(var1, var21 + 5, var4 + 4, 11122912, true, true, false);
      SccGui.clipped(var1, this.font, Component.translatable("scc.logic.help.port.bool").getString(), var21 + 14, var4, var2 - 14, -3550752);
      var4 += 13;
      port(var1, var21 + 5, var4 + 4, kindRgb(LogicPlan.Kind.ROUTE), true, false, false);
      SccGui.clipped(var1, this.font, Component.translatable("scc.logic.help.port.route").getString(), var21 + 14, var4, var2 - 14, -3550752);
      var4 += 15;
      var4 += SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.help.lit"), var21, var4, var2, 3, -5984574) + 4;
      SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.help.values"), var21, var4, var2, 4, -5984574);
   }

   private void drawPickCalc(GuiGraphics var1, int var2, int var3) {
      int var4 = this.ox + 8;
      int var5 = this.oy + 20;
      int var6 = this.ow - 16;
      if (this.procs.isEmpty()) {
         SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.calc.noprocs"), var4, var5 + 4, var6, 4, SccGui.MUTED);
      } else {
         LogicPlan.Node var7 = this.plan.node(this.pickFor);
         String var8 = var7 == null ? "" : var7.param("pos");
         int var9 = Math.max(1, (this.oh - 28) / 22);
         this.overlayScroll = Math.max(0, Math.min(this.overlayScroll, Math.max(0, this.procs.size() - var9)));

         for (int var10 = this.overlayScroll; var10 < this.procs.size() && var10 < this.overlayScroll + var9; var10++) {
            LogicEditorScreen.Proc var11 = this.procs.get(var10);
            int var12 = var5 + (var10 - this.overlayScroll) * 22;
            boolean var13 = var2 >= var4 && var2 < var4 + var6 && var3 >= var12 && var3 < var12 + 22;
            if (var11.pos().equals(var8)) {
               var1.fill(var4, var12, var4 + var6, var12 + 22, StarFx.argb(15909198, 0.22F));
            } else if (var13) {
               var1.fill(var4, var12, var4 + var6, var12 + 22, SccGui.ROW_HOVER);
            }

            var1.renderItem(var11.icon(), var4 + 3, var12 + 3);
            StarFx.flat(var1);
            SccGui.clipped(var1, this.font, var11.name(), var4 + 24, var12 + 3, var6 - 28, SccGui.TEXT);
            SccGui.clipped(var1, this.font, var11.pos().replace(",", ", "), var4 + 24, var12 + 12, var6 - 28, SccGui.MUTED);
         }
      }
   }

   private boolean overlayClick(double var1, double var3, int var5) {
      for (SccButton var7 : List.copyOf(this.overlayButtons)) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      for (SccButton var15 : this.headButtons) {
         if (var15.click(var1, var3)) {
            return true;
         }
      }

      if (!(var1 < this.ox) && !(var1 >= this.ox + this.ow) && !(var3 < this.oy) && !(var3 >= this.oy + this.oh)) {
         int var14 = this.listW();
         int var16 = this.ox + 8;
         long var8 = Util.getMillis();
         switch (this.overlay) {
            case TEMPLATES:
               int var18 = this.oy + 20;
               if (var1 >= var16 && var1 < var16 + var14 && var3 >= var18) {
                  int var20 = (int)((var3 - var18 - 1.0) / 30.0);
                  if (var20 >= 0 && var20 < LogicTemplates.IDS.length) {
                     if (var20 == this.lastListIndex && var8 - this.lastListClick < 400L) {
                        this.insertTemplate(LogicTemplates.IDS[var20]);
                        return true;
                     }

                     this.templateSel = var20;
                     this.lastListIndex = var20;
                     this.lastListClick = var8;
                  }
               }
               break;
            case LIBRARY:
               if (this.libName.isMouseOver(var1, var3)) {
                  this.setFocused(this.libName);
                  this.libName.setFocused(true);
                  this.libDesc.setFocused(false);
                  return true;
               }

               if (this.libDesc.isMouseOver(var1, var3)) {
                  this.setFocused(this.libDesc);
                  this.libDesc.setFocused(true);
                  this.libName.setFocused(false);
                  return true;
               }

               this.libName.setFocused(false);
               this.libDesc.setFocused(false);
               this.setFocused(null);
               int var17 = this.oy + 82;
               int var19 = this.oh - 82 - 24;
               if (var1 >= var16 && var1 < var16 + var14 && var3 >= var17 && var3 < var17 + var19) {
                  int var21 = (int)((var3 - var17 - 1.0) / 24.0) + this.overlayScroll;
                  if (var21 >= 0 && var21 < this.library.size()) {
                     if (var21 == this.lastListIndex && var8 - this.lastListClick < 400L) {
                        this.librarySel = var21;
                        this.libraryUse(true);
                        return true;
                     }

                     this.librarySel = var21;
                     this.deleteArmedUntil = 0L;
                     this.lastListIndex = var21;
                     this.lastListClick = var8;
                     this.libName.setValue(this.library.get(var21).name());
                     this.libDesc.setValue(this.library.get(var21).description());
                  }
               }
            case HELP:
            default:
               break;
            case PICK_CALC:
               int var10 = this.oy + 20;
               int var11 = (int)((var3 - var10) / 22.0) + this.overlayScroll;
               LogicPlan.Node var12 = this.plan.node(this.pickFor);
               if (var12 != null && var3 >= var10 && var11 >= 0 && var11 < this.procs.size() && var1 >= this.ox + 8 && var1 < this.ox + this.ow - 8) {
                  this.setParam(var12, "pos", this.procs.get(var11).pos());
                  this.overlay = LogicEditorScreen.Overlay.NONE;
                  this.layoutOverlay();
               }
         }

         return true;
      } else {
         this.overlay = LogicEditorScreen.Overlay.NONE;
         this.layoutOverlay();
         return true;
      }
   }

   @Nullable
   private LogicPlan.Node inspected() {
      return this.selected.size() != 1 ? null : this.plan.node(this.selected.iterator().next());
   }

   private boolean shows(LogicPlan.Node var1, String var2) {
      if (var2.equals("n")) {
         return false;
      }

      LogicPlan.Type var3 = var1.kind();
      int var4 = var3.in(var2);
      if (var4 >= 0 && this.plan.into(var1.id, var4) != null) {
         return false;
      }

      if ("order".equals(var1.type)) {
         boolean var5 = "edge".equals(var1.param("mode"));
         if (var2.equals("target") && var5) {
            return false;
         }

         if (var2.equals("amount") && !var5) {
            return false;
         }

         if (var2.equals("batch") && var5) {
            return false;
         }
      }

      if ("player".equals(var1.type) && var2.equals("range")) {
         return "near".equals(var1.param("what"));
      } else {
         return "surplus".equals(var1.type) && var2.equals("side") ? var1.num("destroy") != 1L : true;
      }
   }

   private String inspectorKey(LogicPlan.Node var1) {
      return var1.type + var1.params + this.plan.links.size() + "|" + this.errorH(var1);
   }

   private int paramsTop(LogicPlan.Node var1) {
      int var2 = Math.min(5, this.font.split(Component.translatable("scc.logic.desc." + var1.type), 156).size());
      return this.insY + 20 + var2 * 10 + 4 + this.errorH(var1);
   }

   private int errorH(LogicPlan.Node var1) {
      String var2 = this.liveErr.get(var1.id);
      if (var2 == null) {
         return 0;
      }

      int var3 = Math.min(3, this.font.split(errorText(var2), 152).size());
      Component var4 = fixText(var2);
      if (var4 != null) {
         var3 += Math.min(3, this.font.split(var4, 152).size());
      }

      return var3 * 10 + 8;
   }

   private int paramH(LogicPlan.Node var1, String var2) {
      return switch (var2) {
         case "item", "pos" -> 20;
         case "destroy" -> var1.num("destroy") == 1L ? 16 + this.warnH() + 2 : 16;
         default -> 16;
      };
   }

   private int warnH() {
      return Math.min(5, this.font.split(Component.translatable("scc.logic.destroy.warn"), 152).size()) * 10 + 4;
   }

   private void buildInspector() {
      LogicPlan.Node var1 = LogicLibrary.inspectorOpen ? this.inspected() : null;
      int var2 = var1 == null ? -1 : var1.id;
      String var3 = var1 == null ? "" : this.inspectorKey(var1);
      if (var2 != this.insBuiltFor || !var3.equals(this.insBuiltPlan)) {
         for (EditBox var5 : this.fields) {
            this.removeWidget(var5);
         }

         this.fields.clear();
         this.insButtons.clear();
         this.itemSpots.clear();
         this.insBuiltFor = var2;
         this.insBuiltPlan = var3;
         if (var1 != null) {
            LogicPlan.Type var18 = var1.kind();
            int var19 = this.insX + 6;
            short var6 = 156;
            int var7 = this.paramsTop(var1);
            int var8 = this.insY + this.insH - 24;

            for (byte var9 = 0; var9 + 1 < var18.params().length; var9 += 2) {
               String var10 = var18.params()[var9];
               if (this.shows(var1, var10)) {
                  var7 += 10;
                  if (var7 + this.paramH(var1, var10) > var8) {
                     break;
                  }

                  switch (var10) {
                     case "item":
                     case "pos":
                        this.itemSpots.add(new int[]{var19, var7, var6, 18});
                        var7 += 20;
                        break;
                     case "op":
                        String[] var24 = "compare".equals(var1.type) ? LogicPlan.COMPARE_OPS : LogicPlan.MATH_OPS;
                        int var28 = var6 / var24.length;

                        for (int var31 = 0; var31 < var24.length; var31++) {
                           String var34 = var24[var31];
                           SccButton var17 = new SccButton(var34, () -> this.setParam(var1, "op", var34)).bounds(var19 + var31 * var28, var7, var28 - 1, 13);
                           var17.selected = var34.equals(var1.param("op"));
                           var17.tooltip(Component.translatable("scc.logic.op." + opKey(var34)).getString());
                           this.insButtons.add(var17);
                        }

                        var7 += 16;
                        break;
                     case "mode":
                        var7 = "redstone_out".equals(var1.type)
                           ? this.choice(var1, var10, new String[]{"switch", "level"}, "scc.logic.rsmode.", var19, var7, var6)
                           : this.choice(var1, var10, new String[]{"fill", "edge"}, "scc.logic.mode.", var19, var7, var6);
                        break;
                     case "what":
                        var7 = switch (var1.type) {
                           case "machine" -> this.choice(var1, var10, new String[]{"idle", "full", "fill"}, "scc.logic.what.", var19, var7, var6);
                           case "jobend" -> this.choice(var1, var10, new String[]{"done", "failed", "any"}, "scc.logic.jobend.", var19, var7, var6);
                           default -> this.choice(var1, var10, new String[]{"online", "near"}, "scc.logic.player.", var19, var7, var6);
                        };
                        break;
                     case "to":
                        var7 = this.choice(var1, var10, new String[]{"owner", "all"}, "scc.logic.to.", var19, var7, var6);
                        break;
                     case "style":
                        var7 = this.choice(var1, var10, new String[]{"chat", "bar"}, "scc.logic.style.", var19, var7, var6);
                        break;
                     case "night":
                        var7 = this.choice(var1, var10, new String[]{"0", "1"}, "scc.logic.night.", var19, var7, var6);
                        break;
                     case "destroy":
                        var7 = this.choice(var1, var10, new String[]{"0", "1"}, "scc.logic.destroy.", var19, var7, var6);
                        if (var1.num("destroy") == 1L) {
                           var7 += this.warnH() + 2;
                        }
                        break;
                     case "color":
                        int var22 = var6 / NOTE_RGB.length;

                        for (int var26 = 0; var26 < NOTE_RGB.length; var26++) {
                           String var30 = Integer.toString(var26);
                           SccButton var33 = new SccButton(" ", () -> this.setParam(var1, "color", var30)).bounds(var19 + var26 * var22, var7, var22 - 1, 13);
                           var33.selected = var30.equals(var1.param("color"));
                           this.insButtons.add(var33);
                        }

                        var7 += 16;
                        break;
                     case "side":
                        String[] var21 = "surplus".equals(var1.type) ? LogicPlan.TARGET_SIDES : LogicPlan.SIDES;
                        String var25 = var1.param("side");
                        String var29 = Component.translatable("scc.logic.side." + var25).getString() + "  ↻";
                        SccButton var32 = new SccButton(var29, () -> {
                           int var3x = Arrays.asList(var21).indexOf(var1.param("side"));
                           this.setParam(var1, "side", var21[(var3x + 1) % var21.length]);
                        }).bounds(var19, var7, var6, 13);
                        this.insButtons.add(var32);
                        var7 += 16;
                        break;
                     default:
                        boolean var13 = TEXT_PARAMS.contains(var10);
                        EditBox var14 = new EditBox(this.font, var19 + 1, var7, var6 - 2, 13, Component.literal(var10));

                        var14.setMaxLength(switch (var10) {
                           case "text" -> 120;
                           case "note" -> 300;
                           case "channel", "name" -> 32;
                           default -> 12;
                        });
                        var14.setValue(var1.param(var10));
                        if (!var13) {
                           var14.setFilter(var0 -> var0.isEmpty() || var0.matches("-?\\d{0,11}"));
                        }

                        if (var10.equals("channel")) {
                           var14.setHint(Component.translatable("scc.logic.channel.hint").withStyle(ChatFormatting.DARK_GRAY));
                        }

                        if (var10.equals("name")) {
                           var14.setHint(Component.translatable("scc.logic.player.anyone").withStyle(ChatFormatting.DARK_GRAY));
                        }

                        var14.setResponder(var4 -> {
                           if (!var4.equals(var1.param(var10)) && (var13 || !var4.isEmpty())) {
                              this.setParamQuiet(var1, var10, var4);
                           }
                        });
                        this.fields.add(var14);
                        this.addWidget(var14);
                        var7 += 16;
                  }
               }
            }

            if ("route".equals(var1.type)) {
               var7 += 4;
               this.insButtons
                  .add(new SccButton(Component.translatable("scc.logic.route.edit").getString(), () -> this.openRoute(var1.id)).bounds(var19, var7, var6, 14));
            }

            this.insButtons
               .add(
                  new SccButton(Component.translatable("scc.logic.delete").getString(), this::deleteSelected)
                     .bounds(var19, this.insY + this.insH - 20, var6 - 16, 14)
               );
         }
      }
   }

   private static String opKey(String var0) {
      return switch (var0) {
         case "<" -> "lt";
         case "<=" -> "le";
         case "=" -> "eq";
         case ">=" -> "ge";
         case ">" -> "gt";
         case "!=" -> "ne";
         case "+" -> "add";
         case "-" -> "sub";
         case "*" -> "mul";
         case "/" -> "div";
         default -> var0;
      };
   }

   private int choice(LogicPlan.Node var1, String var2, String[] var3, String var4, int var5, int var6, int var7) {
      int var8 = var7 / var3.length;

      for (int var9 = 0; var9 < var3.length; var9++) {
         String var10 = var3[var9];
         SccButton var11 = new SccButton(Component.translatable(var4 + var10).getString(), () -> this.setParam(var1, var2, var10))
            .bounds(var5 + var9 * var8, var6, var8 - 1, 13);
         var11.selected = var10.equals(var1.param(var2));
         if (I18n.exists(var4 + var10 + ".tip")) {
            var11.tooltip(Component.translatable(var4 + var10 + ".tip").getString());
         }

         if (var2.equals("destroy") && var10.equals("1")) {
            var11.alert = true;
         }

         this.insButtons.add(var11);
      }

      return var6 + 16;
   }

   private void setParam(LogicPlan.Node var1, String var2, String var3) {
      this.snapshot();
      var1.params.put(var2, var3);
      this.changed();
   }

   private void setParamQuiet(LogicPlan.Node var1, String var2, String var3) {
      if (!this.typingSnapshot) {
         this.snapshot();
         this.typingSnapshot = true;
      }

      var1.params.put(var2, var3);
      this.dirty = true;
      this.dirtyAt = Util.getMillis();
      this.saveState = "pending";
      this.insBuiltPlan = this.inspectorKey(var1);
   }

   private List<Component> paramTip(LogicPlan.Node var1, String var2) {
      ArrayList var3 = new ArrayList();
      var3.add(Component.translatable("scc.logic.param." + var2).withStyle(ChatFormatting.WHITE));
      String var4 = "scc.logic.ptip." + var1.type + "." + var2;
      String var5 = "scc.logic.ptip." + var2;
      if (I18n.exists(var4)) {
         var3.add(Component.translatable(var4).withStyle(ChatFormatting.GRAY));
      } else if (I18n.exists(var5)) {
         var3.add(Component.translatable(var5).withStyle(ChatFormatting.GRAY));
      }

      return var3;
   }

   private void drawInspector(GuiGraphics var1, int var2, int var3) {
      SccGui.panel(var1, this.insX, this.insY, this.insW, this.insH, SccGui.PANEL);
      this.insTips.clear();
      this.buildInspector();
      if (LogicLibrary.inspectorOpen) {
         LogicPlan.Node var4 = this.inspected();
         int var5 = this.insX + 6;
         short var6 = 156;
         if (var4 == null) {
            StarFx.section(var1, this.font, Component.translatable("scc.logic.inspector").getString(), var5, this.insY + 5, this.insX + 168 - 6, 15909198);
            int var25 = this.insY + 20;
            MutableComponent var28 = Component.translatable(
               this.selected.size() > 1 ? "scc.logic.inspector.many" : "scc.logic.inspector.none", new Object[]{this.selected.size()}
            );
            var25 += SccGui.wrapped(var1, this.font, var28, var5, var25, var6, 6, SccGui.MUTED) + 8;
            StarFx.section(var1, this.font, Component.translatable("scc.logic.inspector.how").getString(), var5, var25, this.insX + 168 - 6, 11832575);
            var25 += 13;

            for (int var29 = 0; var29 < STEP_KEYS.length && var25 + 20 <= this.insY + this.insH - 22; var29++) {
               var1.drawString(this.font, var29 + 1 + ".", var5, var25, -4944641, false);
               var25 += SccGui.wrapped(var1, this.font, Component.translatable(STEP_KEYS[var29]), var5 + 10, var25, var6 - 10, 4, -3550752) + 4;
            }

            for (SccButton var31 : this.insButtons) {
               var31.render(var1, this.font, var2, var3);
            }
         } else {
            LogicPlan.Type var7 = var4.kind();
            int var8 = var7.kind() == LogicPlan.Kind.NOTE ? noteRgb(var4) : kindRgb(var7.kind());
            StarFx.vGradient(
               var1,
               this.insX + 1,
               this.insY + 1,
               this.insX + 168 - 1,
               this.insY + 16,
               StarFx.blend(0xFF000000 | var8, -16777216, 0.35F),
               StarFx.blend(0xFF000000 | var8, -16777216, 0.7F)
            );
            drawIcon(var1, this.font, var4.type, var5 - 2, this.insY + 3, 11);
            SccGui.clipped(var1, this.font, Component.translatable("scc.logic.node." + var4.type).getString(), var5 + 12, this.insY + 5, var6 - 36, -1);
            String var9 = "#" + var4.id;
            var1.drawString(this.font, var9, this.insX + 168 - 6 - this.font.width(var9), this.insY + 5, -1056964609, false);
            int var10 = SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.desc." + var4.type), var5, this.insY + 20, var6, 5, SccGui.MUTED)
               / 10;
            if (this.font.split(Component.translatable("scc.logic.desc." + var4.type), var6).size() > 5) {
               this.insTips
                  .add(
                     new LogicEditorScreen.Tip(
                        var5 - 2,
                        this.insY + 20,
                        var6 + 4,
                        var10 * 10,
                        List.of(Component.translatable("scc.logic.desc." + var4.type).withStyle(ChatFormatting.GRAY))
                     )
                  );
            }

            String var11 = this.liveErr.get(var4.id);
            if (var11 != null) {
               int var12 = this.insY + 20 + var10 * 10 + 2;
               int var13 = this.errorH(var4) - 4;
               var1.fill(var5 - 2, var12, var5 + var6 + 2, var12 + var13, 1089499512);
               var1.fill(var5 - 2, var12, var5 - 1, var12 + var13, -1019528);
               int var14 = SccGui.wrapped(var1, this.font, errorText(var11), var5 + 2, var12 + 2, var6 - 4, 3, -19528);
               Component var15 = fixText(var11);
               if (var15 != null) {
                  SccGui.wrapped(var1, this.font, var15, var5 + 2, var12 + 2 + var14, var6 - 4, 3, -2504759);
               }
            }

            int var32 = this.paramsTop(var4);
            int var38 = this.insY + this.insH - 24;
            int var39 = 0;
            int var40 = 0;

            for (byte var16 = 0; var16 + 1 < var7.params().length; var16 += 2) {
               String var17 = var7.params()[var16];
               if (this.shows(var4, var17)) {
                  if (var32 + 10 + this.paramH(var4, var17) > var38) {
                     break;
                  }

                  int var18 = var32;
                  SccGui.fitted(var1, this.font, Component.translatable("scc.logic.param." + var17).getString(), var5, var32 + 1, var6 - 8, -5984574);
                  var1.drawString(this.font, "?", var5 + var6 - 4, var32 + 1, -10656134, false);
                  var32 += 10;

                  var32 = switch (var17) {
                     case "item", "pos" -> {
                        int[] var57 = this.itemSpots.get(var40++);
                        boolean var22 = var2 >= var57[0] && var2 < var57[0] + var57[2] && var3 >= var57[1] && var3 < var57[1] + var57[3];
                        SccGui.inset(var1, var57[0], var57[1], 18, 18);
                        if (var22) {
                           var1.fill(var57[0] + 19, var57[1], var57[0] + var57[2], var57[1] + 18, SccGui.ROW_HOVER);
                        }

                        if (var17.equals("pos")) {
                           LogicEditorScreen.Proc var23 = this.procOf(var4);
                           if (var23 != null) {
                              var1.renderItem(var23.icon(), var57[0] + 1, var57[1] + 1);
                              StarFx.flat(var1);
                           }

                           String var24 = var4.param("pos").isEmpty() ? Component.translatable("scc.logic.calc.choose").getString() : this.procName(var4);
                           SccGui.clipped(
                              var1, this.font, var24, var57[0] + 22, var57[1] + 1, var57[2] - 24, var4.param("pos").isEmpty() ? SccGui.ACCENT : SccGui.TEXT
                           );
                           if (!var4.param("pos").isEmpty()) {
                              SccGui.clipped(var1, this.font, var4.param("pos").replace(",", ", "), var57[0] + 22, var57[1] + 10, var57[2] - 24, SccGui.MUTED);
                           }
                        } else {
                           StackKey var58 = itemOf(var4);
                           if (var58 != null) {
                              var1.renderItem(var58.display(), var57[0] + 1, var57[1] + 1);
                              StarFx.flat(var1);
                              SccGui.clipped(
                                 var1, this.font, var58.display().getHoverName().getString(), var57[0] + 22, var57[1] + 5, var57[2] - 24, SccGui.TEXT
                              );
                           } else if (!var4.param("item").isEmpty()) {
                              SccGui.clipped(
                                 var1,
                                 this.font,
                                 Component.translatable("scc.logic.item.missing", new Object[]{var4.param("item").split("[^a-z0-9_:./-]", 2)[0]}).getString(),
                                 var57[0] + 22,
                                 var57[1] + 5,
                                 var57[2] - 24,
                                 -1019528
                              );
                           } else {
                              SccGui.clipped(
                                 var1,
                                 this.font,
                                 Component.translatable("jobend".equals(var4.type) ? "scc.logic.item.any.pick" : "scc.logic.pick").getString(),
                                 var57[0] + 22,
                                 var57[1] + 5,
                                 var57[2] - 24,
                                 SccGui.ACCENT
                              );
                           }
                        }

                        yield var32 + 20;
                     }
                     case "op", "mode", "to", "style", "night", "side", "what", "color" -> var32 + 16;
                     case "destroy" -> {
                        if (var4.num("destroy") == 1L) {
                           int var21 = this.warnH();
                           var1.fill(var5 - 2, var32 - 1, var5 + var6 + 2, var32 + var21 - 1, 1357934968);
                           var1.fill(var5 - 2, var32 - 1, var5 - 1, var32 + var21 - 1, -1019528);
                           SccGui.wrapped(var1, this.font, Component.translatable("scc.logic.destroy.warn"), var5 + 2, var32 + 1, var6 - 4, 5, -19528);
                           yield var32 + 16 + var21 + 2;
                        }

                        yield var32 + 16;
                     }
                     default -> {
                        if (var39 < this.fields.size()) {
                           this.fields.get(var39++).render(var1, var2, var3, 0.0F);
                        }

                        yield var32 + 16;
                     }
                  };
                  this.insTips.add(new LogicEditorScreen.Tip(var5 - 2, var18, var6 + 4, Math.max(10, var32 - var18 - 2), this.paramTip(var4, var17)));
               }
            }

            if ("route".equals(var4.type)) {
               var32 += 22;
            }

            for (SccButton var45 : this.insButtons) {
               var45.render(var1, this.font, var2, var3);
            }

            if ("note".equals(var4.type)) {
               int var42 = this.paramsTop(var4);

               for (byte var46 = 0; var46 + 1 < var7.params().length; var46 += 2) {
                  String var49 = var7.params()[var46];
                  if (this.shows(var4, var49)) {
                     var42 += 10;
                     if (var49.equals("color")) {
                        int var53 = var6 / NOTE_RGB.length;

                        for (int var56 = 0; var56 < NOTE_RGB.length; var56++) {
                           var1.fill(var5 + var56 * var53 + 3, var42 + 3, var5 + var56 * var53 + var53 - 4, var42 + 10, StarFx.argb(NOTE_RGB[var56], 1.0F));
                        }
                     }

                     var42 += this.paramH(var4, var49);
                  }
               }
            }

            var32 += 6;
            if (var7.kind() != LogicPlan.Kind.NOTE) {
               if (var32 + 26 <= this.insY + this.insH - 22) {
                  Long var44 = this.live.get(var4.id);
                  if (var7.kind() != LogicPlan.Kind.ROUTE) {
                     if (var7.outs().length == 0
                        && !"display".equals(var4.type)
                        && !"redstone_out".equals(var4.type)
                        && !"message".equals(var4.type)
                        && !"radio_tx".equals(var4.type)) {
                        return;
                     }

                     StarFx.section(var1, this.font, Component.translatable("scc.logic.live").getString(), var5, var32, this.insX + 168 - 6, var8);
                     var32 += 12;
                     String var47 = var44 == null ? "-" : (this.valueText(var4).isEmpty() ? Long.toString(var44) : this.valueText(var4));
                     if ("blink".equals(var4.type)) {
                        var47 = Component.translatable(this.liveBlink.contains(var4.id) ? "scc.logic.blink.running" : "scc.logic.blink.stopped").getString();
                     }

                     boolean var50 = this.liveOn(var4);
                     StarFx.statusDot(var1, var5, var32 + 1, var50 ? 8116367 : 9279403, var50);
                     SccGui.clipped(var1, this.font, var47, var5 + 9, var32, var6 - 9, SccGui.TEXT);
                  } else {
                     StarFx.section(var1, this.font, Component.translatable("scc.logic.route.used").getString(), var5, var32, this.insX + 168 - 6, var8);
                     var32 += 12;
                     int var48 = 0;

                     for (LogicPlan.Link var54 : this.plan.links) {
                        if (var54.from() == var4.id) {
                           var48++;
                        }
                     }

                     var1.drawString(
                        this.font, Component.translatable("scc.logic.route.users", new Object[]{var48}).getString(), var5, var32, SccGui.TEXT, false
                     );
                     var32 += 14;

                     for (LogicPlan.RouteEntry var55 : LogicPlan.routeEntries(var4)) {
                        if (var32 + 20 > this.insY + this.insH - 24) {
                           break;
                        }

                        var1.renderItem(var55.item().display(), var5, var32);
                        StarFx.flat(var1);
                        SccGui.clipped(var1, this.font, var55.item().display().getHoverName().getString(), var5 + 20, var32, var6 - 20, SccGui.TEXT);
                        SccGui.clipped(
                           var1,
                           this.font,
                           (var55.own() ? "✎ " : "") + entryShort(var55),
                           var5 + 20,
                           var32 + 9,
                           var6 - 20,
                           var55.own() ? -868018 : SccGui.MUTED
                        );
                        var32 += 20;
                     }
                  }
               }
            }
         }
      }
   }

   static Component errorText(String var0) {
      String[] var1 = var0.split("\u0001");
      Object[] var2 = new Object[var1.length - 1];

      for (int var3 = 1; var3 < var1.length; var3++) {
         var2[var3 - 1] = argText(var1[var3]);
      }

      return Component.translatable("scc.logic.err." + var1[0], var2);
   }

   @Nullable
   static Component fixText(String var0) {
      String var1 = var0.split("\u0001", 2)[0];
      String var2 = "scc.logic.fix." + var1;
      return I18n.exists(var2) ? Component.translatable(var2).withStyle(ChatFormatting.ITALIC) : null;
   }

   private static String argText(String var0) {
      StringBuilder var1 = new StringBuilder();

      for (String var5 : var0.split("\u0002")) {
         if (var1.length() > 0) {
            var1.append(", ");
         }

         int var6 = var5.indexOf("i:");
         if (var6 >= 0) {
            StackKey var12 = StackKey.decode(var5.substring(var6 + 2));
            var1.append(var5, 0, var6).append(var12 == null ? var5.substring(var6 + 2) : var12.display().getHoverName().getString());
         } else if (!var5.startsWith("c:")) {
            var1.append(var5);
         } else {
            ArrayList var7 = new ArrayList();

            for (String var11 : var5.substring(2).split(", ")) {
               var7.add(categoryName(var11.trim()) + " (" + var11.trim() + ")");
            }

            var1.append(String.join(", ", var7));
         }
      }

      return var1.toString();
   }

   private void drawStatus(GuiGraphics var1) {
      int var2 = this.top + this.panelH - 13 - 3;
      var1.fill(this.left + 4, var2, this.left + this.panelW - 4, var2 + 13, SccGui.INSET_BG);
      int var3 = 0;

      for (LogicPlan.Node var5 : this.plan.nodes) {
         if (this.liveErr.containsKey(var5.id)) {
            var3++;
         }
      }

      String var12;
      int var13;
      if (this.plan.nodes.isEmpty()) {
         var12 = Component.translatable("scc.logic.status.empty").getString();
         var13 = 9279403;
      } else if (var3 > 0) {
         var12 = Component.translatable("scc.logic.status.errors", new Object[]{this.liveActive, var3}).getString();
         var13 = 15757688;
      } else if (this.liveActive > 0) {
         var12 = Component.translatable("scc.logic.status.running", new Object[]{this.liveActive}).getString();
         var13 = 8116367;
      } else {
         var12 = Component.translatable("scc.logic.status.idle").getString();
         var13 = 6277624;
      }

      if (this.plan.needsTicks() && !this.plan.nodes.isEmpty()) {
         var12 = var12 + " · " + Component.translatable("scc.logic.status.ticks").getString();
      }

      StarFx.statusDot(var1, this.left + 8, var2 + 4, var13, this.liveActive > 0);
      int var6 = this.left + 16;
      var1.drawString(this.font, var12, var6, var2 + 3, 0xFF000000 | var13, false);
      var6 += this.font.width(var12) + 12;
      String var7;
      int var8;
      if (Util.getMillis() - this.noteAt < this.noteMillis && !this.noteText.isEmpty()) {
         var7 = this.noteText;
         var8 = this.noteColor;
      } else if (this.saveState.isEmpty()) {
         var7 = Component.translatable("scc.logic.save.ok").getString();
         var8 = SccGui.GOOD;
      } else if (this.saveState.equals("pending")) {
         var7 = Component.translatable("scc.logic.save.pending").getString();
         var8 = SccGui.WARN;
      } else {
         var7 = Component.translatable("scc.logic.save.error", new Object[]{Component.translatable("scc.logic.err." + this.saveState)}).getString();
         var8 = SccGui.BAD;
      }

      int var9 = this.left + this.panelW - 10 - var6;
      SccGui.fitted(var1, this.font, var7, var6, var2 + 3, var9, var8);
      var6 += Math.min(var9, this.font.width(var7)) + 12;
      String var10 = Component.translatable("scc.logic.hint").getString();
      int var11 = this.left + this.panelW - 10 - var6;
      if (this.font.width(var10) > var11) {
         var10 = Component.translatable("scc.logic.hint.short").getString();
      }

      if (this.font.width(var10) <= var11) {
         var1.drawString(this.font, var10, this.left + this.panelW - 10 - this.font.width(var10), var2 + 3, SccGui.MUTED, false);
      }
   }

   private List<Component> portTip(LogicPlan.Node var1, int var2, boolean var3) {
      LogicPlan.Type var4 = var1.kind();
      String var5 = var3 ? var4.outs()[var2] : var4.ins()[var2];
      String var6 = var3 && var4.kind() != LogicPlan.Kind.ROUTE ? (LogicPlan.boolOut(var1) ? "bool" : "num") : LogicPlan.portKind(var1.type, var5, var3);
      ArrayList var7 = new ArrayList();
      var7.add(
         Component.translatable(var3 ? "scc.logic.porttip.out" : "scc.logic.porttip.in", new Object[]{Component.translatable("scc.logic.port." + var5)})
            .withStyle(ChatFormatting.WHITE)
      );
      String var8 = "scc.logic.portdesc." + var1.type + "." + var5;
      if (I18n.exists(var8)) {
         var7.add(Component.translatable(var8).withStyle(ChatFormatting.GRAY));
      }

      var7.add(Component.translatable("scc.logic.portkind." + var6).withStyle(ChatFormatting.DARK_AQUA));
      if (!"route".equals(var6)) {
         Long var9 = null;
         String var10;
         if (var3) {
            var9 = this.live.get(var1.id);
            var10 = "";
         } else {
            LogicPlan.Link var11 = this.plan.into(var1.id, var2);
            if (var11 != null) {
               var9 = this.live.get(var11.from());
               LogicPlan.Node var12 = this.plan.node(var11.from());
               var10 = var12 == null
                  ? ""
                  : Component.translatable("scc.logic.porttip.from", new Object[]{Component.translatable("scc.logic.node." + var12.type), var12.id})
                     .getString();
            } else {
               var9 = LogicPlan.parseNum(var1.param(var5));
               var10 = Component.translatable("scc.logic.porttip.fixed").getString();
            }
         }

         String var14 = var9 == null
            ? "-"
            : (
               "bool".equals(var6)
                  ? Component.translatable(var9 != 0L ? "scc.logic.value.on" : "scc.logic.value.off").getString() + " (" + var9 + ")"
                  : Long.toString(var9)
            );
         var7.add(Component.translatable("scc.logic.porttip.value", new Object[]{var14}).withStyle(ChatFormatting.YELLOW));
         if (!var10.isEmpty()) {
            var7.add(Component.literal(var10).withStyle(ChatFormatting.DARK_GRAY));
         }
      }

      var7.add(Component.translatable(var3 ? "scc.logic.porttip.drag.out" : "scc.logic.porttip.drag.in").withStyle(ChatFormatting.DARK_GRAY));
      return var7;
   }

   private void tooltips(GuiGraphics var1, int var2, int var3) {
      LogicEditorScreen.PalRow var4 = this.paletteRowAt(var2, var3);
      if (var4 != null && var4.type() != null) {
         ArrayList var10 = new ArrayList();
         var10.add(Component.translatable("scc.logic.node." + var4.type()).withStyle(var1x -> var1x.withColor(kindRgb(var4.kind()))));
         var10.add(Component.translatable("scc.logic.desc." + var4.type()).withStyle(ChatFormatting.GRAY));
         if (I18n.exists("scc.logic.io." + var4.type())) {
            var10.add(Component.translatable("scc.logic.io." + var4.type()).withStyle(ChatFormatting.DARK_AQUA));
         }

         if (I18n.exists("scc.logic.eg." + var4.type())) {
            var10.add(Component.translatable("scc.logic.eg." + var4.type()).withStyle(new ChatFormatting[]{ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC}));
         }

         SccGui.tooltip(var1, this.font, var10, var2, var3);
      } else if (var4 != null) {
         SccGui.tooltip(var1, this.font, List.of(Component.translatable("scc.logic.help.kind." + var4.kind().name().toLowerCase(Locale.ROOT))), var2, var3);
      } else {
         for (LogicEditorScreen.Tip var6 : this.insTips) {
            if (var6.over(var2, var3)) {
               SccGui.tooltip(var1, this.font, var6.lines(), var2, var3);
               return;
            }
         }

         if (this.inCanvas(var2, var3) && this.drag == LogicEditorScreen.Drag.NONE) {
            int[] var9 = this.portAt(var2, var3);
            if (var9 != null) {
               LogicPlan.Node var11 = this.plan.node(var9[0]);
               if (var11 != null) {
                  SccGui.tooltip(var1, this.font, this.portTip(var11, var9[1], var9[2] == 1), var2, var3);
                  return;
               }
            }

            LogicPlan.Node var12 = this.nodeAt(var2, var3);
            if (var12 != null && this.liveErr.containsKey(var12.id)) {
               ArrayList var13 = new ArrayList();
               var13.add(errorText(this.liveErr.get(var12.id)).copy().withStyle(ChatFormatting.RED));
               Component var14 = fixText(this.liveErr.get(var12.id));
               if (var14 != null) {
                  var13.add(var14.copy().withStyle(new ChatFormatting[]{ChatFormatting.GRAY, ChatFormatting.ITALIC}));
               }

               SccGui.tooltip(var1, this.font, var13, var2, var3);
               return;
            }

            if (var12 != null && hasItem(var12)) {
               double[] var7 = this.toWorld(var2, var3);
               StackKey var8 = itemOf(var12);
               if (var8 != null && var7[0] >= var12.x + 5 && var7[0] < var12.x + 23 && var7[1] >= var12.y + 14 + 3 && var7[1] < var12.y + 14 + 21) {
                  SccGui.renderItemTooltip(var1, this.font, var8.display(), var2, var3);
               }
            }
         }
      }
   }

   private void selectionChanged() {
      if (LogicLibrary.inspectorAuto) {
         if (this.selected.size() == 1 && !LogicLibrary.inspectorOpen) {
            LogicLibrary.inspectorOpen = true;
            this.insAutoOpened = true;
            this.layoutPanels();
         } else if (this.selected.isEmpty() && this.insAutoOpened && LogicLibrary.inspectorOpen) {
            LogicLibrary.inspectorOpen = false;
            this.insAutoOpened = false;
            this.layoutPanels();
         }
      }
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      if (this.route != null) {
         if (!this.route.click(var1, var3, var5)) {
         }

         return true;
      } else {
         if (this.overlay != LogicEditorScreen.Overlay.NONE) {
            return this.overlayClick(var1, var3, var5);
         }

         for (SccButton var7 : this.headButtons) {
            if (var7.click(var1, var3)) {
               return true;
            }
         }

         for (SccButton var17 : List.copyOf(this.railButtons)) {
            if (var17.click(var1, var3)) {
               return true;
            }
         }

         for (SccButton var18 : List.copyOf(this.emptyButtons)) {
            if (var18.click(var1, var3)) {
               return true;
            }
         }

         for (SccButton var19 : List.copyOf(this.insButtons)) {
            if (var19.click(var1, var3)) {
               return true;
            }
         }

         this.typingSnapshot = false;
         if (LogicLibrary.paletteOpen && this.search.isMouseOver(var1, var3)) {
            this.setFocused(this.search);
            this.search.mouseClicked(var1, var3, var5);
            return true;
         }

         for (EditBox var20 : this.fields) {
            if (var20.isMouseOver(var1, var3)) {
               this.setFocused(var20);
               var20.mouseClicked(var1, var3, var5);
               return true;
            }
         }

         this.setFocused(null);
         LogicPlan.Node var16 = this.inspected();
         int var21 = 0;

         for (int[] var9 : this.itemSpots) {
            if (var16 != null && var1 >= var9[0] && var1 < var9[0] + var9[2] && var3 >= var9[1] && var3 < var9[1] + var9[3]) {
               boolean var10 = var16.kind().paramDefault("pos") != null;
               String var11 = var10 ? "pos" : "item";
               if (var5 == 1) {
                  this.setParam(var16, var11, "");
               } else if (var10) {
                  this.pickFor = var16.id;
                  this.overlay = LogicEditorScreen.Overlay.PICK_CALC;
                  this.overlayScroll = 0;
                  this.layoutOverlay();
               } else {
                  this.pickItem(var2 -> this.setParam(var16, "item", var2.encode()));
               }

               return true;
            }

            var21++;
         }

         LogicEditorScreen.PalRow var22 = this.paletteRowAt(var1, var3);
         if (var22 != null && var5 == 0) {
            if (var22.type() == null) {
               String var24 = var22.kind().name();
               if (!this.collapsed.remove(var24)) {
                  this.collapsed.add(var24);
               }
            } else {
               this.drag = LogicEditorScreen.Drag.PALETTE;
               this.paletteType = var22.type();
               this.dragStartX = var1;
               this.dragStartY = var3;
            }

            return true;
         } else if (this.inCanvas(var1, var3)) {
            this.dragX = var1;
            this.dragY = var3;
            this.dragStartX = var1;
            this.dragStartY = var3;
            if (var5 == 0) {
               int[] var23 = this.portAt(var1, var3);
               if (var23 != null && var23[2] == 1) {
                  this.drag = LogicEditorScreen.Drag.LINK;
                  this.linkFrom = var23[0];
                  this.linkOut = var23[1];
                  return true;
               }

               if (var23 != null) {
                  LogicPlan.Link var25 = this.plan.into(var23[0], var23[1]);
                  if (var25 != null) {
                     this.snapshot();
                     this.plan.links.remove(var25);
                     this.changed();
                     this.drag = LogicEditorScreen.Drag.LINK;
                     this.linkFrom = var25.from();
                     this.linkOut = var25.out();
                     return true;
                  }
               }

               LogicPlan.Node var26 = this.nodeAt(var1, var3);
               if (var26 != null) {
                  if (hasShiftDown()) {
                     if (!this.selected.remove(var26.id)) {
                        this.selected.add(var26.id);
                     }
                  } else if (!this.selected.contains(var26.id)) {
                     this.selected.clear();
                     this.selected.add(var26.id);
                  }

                  this.selectionChanged();
                  this.plan.nodes.remove(var26);
                  this.plan.nodes.add(var26);
                  this.drag = LogicEditorScreen.Drag.MOVE;
                  this.movedSinceSnapshot = false;
                  return true;
               } else if (hasShiftDown()) {
                  this.drag = LogicEditorScreen.Drag.BAND;
                  return true;
               } else {
                  this.selected.clear();
                  this.selectionChanged();
                  this.drag = LogicEditorScreen.Drag.PAN;
                  return true;
               }
            } else {
               this.drag = LogicEditorScreen.Drag.PAN;
               return true;
            }
         } else {
            return super.sccMouseClicked(var1, var3, var5);
         }
      }
   }

   @Override
   protected boolean sccMouseDragged(double var1, double var3, int var5, double var6, double var8) {
      if (this.route != null) {
         return this.route.drag(var1, var3, var6, var8);
      }

      if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         return true;
      }

      switch (this.drag) {
         case PAN:
            this.panX += var6;
            this.panY += var8;
            this.userView = true;
            break;
         case MOVE:
            if (!this.movedSinceSnapshot && (Math.abs(var1 - this.dragStartX) > 2.0 || Math.abs(var3 - this.dragStartY) > 2.0)) {
               this.snapshot();
               this.movedSinceSnapshot = true;
            }

            if (this.movedSinceSnapshot) {
               double[] var10 = this.toWorld(this.dragStartX, this.dragStartY);
               double[] var11 = this.toWorld(var1, var3);
               int var12 = snap(var11[0] - var10[0]);
               int var13 = snap(var11[1] - var10[1]);
               if (var12 != 0 || var13 != 0) {
                  for (LogicPlan.Node var15 : this.plan.nodes) {
                     if (this.selected.contains(var15.id)) {
                        var15.x = Math.max(-20000, Math.min(20000, var15.x + var12));
                        var15.y = Math.max(-20000, Math.min(20000, var15.y + var13));
                     }
                  }

                  this.dragStartX = this.dragStartX + var12 * this.zoom;
                  this.dragStartY = this.dragStartY + var13 * this.zoom;
                  this.changed();
               }
            }
      }

      this.dragX = var1;
      this.dragY = var3;
      return true;
   }

   @Override
   protected boolean sccMouseReleased(double var1, double var3, int var5) {
      if (this.route != null) {
         return this.route.release(var1, var3);
      }

      if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         return true;
      }

      LogicEditorScreen.Drag var6 = this.drag;
      this.drag = LogicEditorScreen.Drag.NONE;
      switch (var6) {
         case MOVE:
            if (this.movedSinceSnapshot) {
               this.flushSave();
            }
            break;
         case LINK:
            int[] var15 = this.portAt(var1, var3);
            LogicPlan.Node var17 = this.plan.node(this.linkFrom);
            if (var15 != null && var15[2] == 0 && var17 != null && var15[0] != this.linkFrom) {
               LogicPlan.Node var18 = this.plan.node(var15[0]);
               if (var18 != null && this.linkFits(var18, var15[1])) {
                  LogicPlan var20 = this.plan.copy();
                  this.snapshot();
                  LogicPlan.Link var11 = this.plan.into(var15[0], var15[1]);
                  if (var11 != null) {
                     this.plan.links.remove(var11);
                  }

                  this.plan.links.add(new LogicPlan.Link(this.linkFrom, this.linkOut, var15[0], var15[1]));
                  if (this.plan.order() == null) {
                     this.plan = var20;
                     this.undo.pop();
                     this.note(Component.translatable("scc.logic.err.cycle").getString(), SccGui.BAD);
                  } else {
                     this.changed();
                  }
               } else if (var18 != null) {
                  this.note(Component.translatable("scc.logic.err.routelink").getString(), SccGui.WARN);
               }
            }

            this.linkFrom = -1;
            break;
         case BAND:
            double[] var14 = this.toWorld(Math.min(this.dragStartX, var1), Math.min(this.dragStartY, var3));
            double[] var16 = this.toWorld(Math.max(this.dragStartX, var1), Math.max(this.dragStartY, var3));

            for (LogicPlan.Node var19 : this.plan.nodes) {
               if (var19.x + nodeW(var19) >= var14[0] && var19.x <= var16[0] && var19.y + nodeH(var19) >= var14[1] && var19.y <= var16[1]) {
                  this.selected.add(var19.id);
               }
            }

            this.selectionChanged();
            break;
         case PALETTE:
            String var7 = this.paletteType;
            this.paletteType = null;
            if (var7 != null) {
               double var8 = var1;
               double var10 = var3;
               if (!this.inCanvas(var1, var3)) {
                  if (Math.abs(var1 - this.dragStartX) > 4.0 || Math.abs(var3 - this.dragStartY) > 4.0) {
                     return true;
                  }

                  var8 = this.cx + this.cw / 2.0 + this.plan.nodes.size() % 5 * 12;
                  var10 = this.cy + this.ch / 2.0 + this.plan.nodes.size() % 5 * 12;
               }

               if (this.plan.nodes.size() >= 96) {
                  this.note(Component.translatable("scc.logic.err.nodes").getString(), SccGui.BAD);
               } else {
                  this.snapshot();
                  double[] var12 = this.toWorld(var8, var10);
                  LogicPlan.Node var13 = this.addNode(var7, var12[0], var12[1]);
                  this.selected.clear();
                  this.selected.add(var13.id);
                  this.selectionChanged();
                  this.changed();
               }
            }
      }

      return true;
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      if (this.route != null) {
         return this.route.scroll(var1, var3, var7);
      } else if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         this.overlayScroll = this.overlayScroll - (int)Math.signum(var7);
         return true;
      } else if (var1 >= this.palX && var1 < this.palX + this.palW && var3 >= this.palY && var3 < this.palY + this.palH) {
         this.paletteScroll = this.paletteScroll - (int)Math.signum(var7) * 2;
         return true;
      } else if (this.inCanvas(var1, var3) && var7 != 0.0) {
         double var9 = Math.max(0.3, Math.min(2.0, this.zoom * (var7 > 0.0 ? 1.15 : 0.8695652173913044)));
         double var11 = var1 - this.cx - this.cw / 2.0;
         double var13 = var3 - this.cy - this.ch / 2.0;
         this.panX = var11 - (var11 - this.panX) * (var9 / this.zoom);
         this.panY = var13 - (var13 - this.panY) * (var9 / this.zoom);
         this.zoom = var9;
         this.userView = true;
         return true;
      } else {
         return super.sccMouseScrolled(var1, var3, var5, var7);
      }
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      if (this.route != null) {
         if (var1 == 256) {
            this.route = null;
            return true;
         }

         if (!this.route.key(var1, var2, var3)) {
         }

         return true;
      } else if (this.getFocused() instanceof EditBox var4 && var4.isFocused()) {
         if (var1 != 256 && var1 != 257 && var1 != 335) {
            return var4.keyPressed(var1, var2, var3) || var4.canConsumeInput();
         }

         if (this.overlay == LogicEditorScreen.Overlay.LIBRARY && (var1 == 257 || var1 == 335)) {
            this.librarySave();
         }

         this.setFocused(null);
         var4.setFocused(false);
         return true;
      } else if (this.overlay != LogicEditorScreen.Overlay.NONE) {
         if (var1 == 256) {
            this.overlay = LogicEditorScreen.Overlay.NONE;
            this.layoutOverlay();
            return true;
         }

         if (this.overlay == LogicEditorScreen.Overlay.TEMPLATES) {
            if (var1 == 264) {
               this.templateSel = Math.min(LogicTemplates.IDS.length - 1, this.templateSel + 1);
            }

            if (var1 == 265) {
               this.templateSel = Math.max(0, this.templateSel - 1);
            }

            if (var1 == 257 || var1 == 335) {
               this.insertTemplate(LogicTemplates.IDS[this.templateSel]);
            }
         }

         return true;
      } else {
         boolean var8 = hasControlDown();
         if (var1 == 258) {
            this.togglePanels();
            return true;
         }

         if (var1 != 290 && (var1 != 47 || !hasShiftDown())) {
            if (var1 == 261 || var1 == 259) {
               this.deleteSelected();
               return true;
            }

            if (var8 && var1 == 90) {
               if (hasShiftDown()) {
                  this.redoStep();
               } else {
                  this.undoStep();
               }

               return true;
            } else {
               if (var8 && var1 == 89) {
                  this.redoStep();
                  return true;
               }

               if (var8 && var1 == 67) {
                  this.copySelected();
                  return true;
               }

               if (var8 && var1 == 86) {
                  double[] var10 = this.toWorld(
                     Math.max(this.cx + 20, Math.min(this.cx + this.cw - 60, this.dragX == 0.0 ? this.cx + this.cw / 2.0 : this.dragX)),
                     Math.max(this.cy + 20, Math.min(this.cy + this.ch - 40, this.dragY == 0.0 ? this.cy + this.ch / 2.0 : this.dragY))
                  );
                  String var11 = this.minecraft.keyboardHandler.getClipboard();
                  if (var11 != null && var11.contains("SCC-LOGIC:")) {
                     this.importText(var11, new double[]{var10[0] + 16.0, var10[1] + 16.0});
                  } else {
                     LogicPlan var7 = LogicPlan.decode(nodeClipboard);
                     if (var7 != null) {
                        this.insertPart(var7, var10[0] + 16.0, var10[1] + 16.0);
                     }
                  }

                  return true;
               } else if (var8 && var1 == 65) {
                  for (LogicPlan.Node var6 : this.plan.nodes) {
                     this.selected.add(var6.id);
                  }

                  return true;
               } else if (var8 && var1 == 69) {
                  this.exportCode();
                  return true;
               } else if (var8 && var1 == 73) {
                  this.importCode();
                  return true;
               } else if (var8 && var1 == 76) {
                  this.toggleOverlay(LogicEditorScreen.Overlay.LIBRARY);
                  return true;
               } else if (var1 == 84 && !var8) {
                  this.toggleOverlay(LogicEditorScreen.Overlay.TEMPLATES);
                  return true;
               } else if (var1 == 70) {
                  this.fit();
                  return true;
               } else {
                  return super.keyPressed(var1, var2, var3);
               }
            }
         } else {
            this.toggleOverlay(LogicEditorScreen.Overlay.HELP);
            return true;
         }
      }
   }

   public boolean charTyped(char var1, int var2) {
      if (this.route != null) {
         if (!this.route.typed(var1, var2)) {
         }

         return true;
      } else {
         return this.getFocused() instanceof EditBox var3 && var3.isFocused() ? var3.charTyped(var1, var2) : super.charTyped(var1, var2);
      }
   }

   public void mouseMoved(double var1, double var3) {
      if (this.drag == LogicEditorScreen.Drag.NONE && this.inCanvas(var1, var3)) {
         this.dragX = var1;
         this.dragY = var3;
      }

      super.mouseMoved(var1, var3);
   }

   private void pickItem(Consumer<StackKey> var1) {
      this.picking = true;
      this.minecraft.setScreen(new ItemPickerScreen(this, var2 -> {
         var1.accept(var2);
         this.insBuiltFor = Integer.MIN_VALUE;
      }).withSubstances());
   }

   public boolean devLoad(String var1) {
      LogicPlan var2 = LogicPlan.decode(var1);
      if (var2 != null && var2.validate() == null) {
         this.snapshot();
         this.plan = var2;
         this.selected.clear();
         this.changed();
         this.fit();
         return true;
      } else {
         return false;
      }
   }

   public void devClear() {
      this.snapshot();
      this.plan = new LogicPlan();
      this.selected.clear();
      this.changed();
      this.fit();
   }

   public void devSelect(int var1) {
      this.selected.clear();
      if (this.plan.node(var1) != null) {
         this.selected.add(var1);
      }

      this.selectionChanged();
      this.insBuiltFor = Integer.MIN_VALUE;
   }

   public int devSelectType(String var1, int var2) {
      int var3 = 0;

      for (LogicPlan.Node var5 : this.plan.nodes) {
         if (var5.type.equals(var1) && var3++ == var2) {
            this.devSelect(var5.id);
            return var5.id;
         }
      }

      return -1;
   }

   public String devRouteBuild(int var1, String var2, List<String> var3) {
      this.openRoute(var1);
      return this.route == null ? "no route" : this.route.devBuild(var2, var3);
   }

   public void devRoute(int var1, int var2, boolean var3) {
      this.openRoute(var1);
      if (this.route != null) {
         this.route.devPick(var2, var3);
      }
   }

   public void devInsertTemplate(String var1) {
      this.insertTemplate(var1);
   }

   public void devTemplates(boolean var1) {
      this.overlay = var1 ? LogicEditorScreen.Overlay.TEMPLATES : LogicEditorScreen.Overlay.NONE;
      this.layoutOverlay();
   }

   public void devOverlay(String var1, int var2) {
      switch (var1) {
         case "templates":
            this.overlay = LogicEditorScreen.Overlay.TEMPLATES;
            this.templateSel = var2;
            break;
         case "library":
            this.overlay = LogicEditorScreen.Overlay.LIBRARY;
            this.library = LogicLibrary.list();
            this.librarySel = Math.max(0, Math.min(var2, this.library.size() - 1));
            break;
         case "help":
            this.overlay = LogicEditorScreen.Overlay.HELP;
            break;
         case "pick":
            LogicPlan.Node var5 = this.inspected();
            this.pickFor = var2 >= 0 ? var2 : (var5 == null ? -1 : var5.id);
            this.overlay = LogicEditorScreen.Overlay.PICK_CALC;
            break;
         default:
            this.overlay = LogicEditorScreen.Overlay.NONE;
      }

      this.layoutOverlay();
   }

   public void devPanels(boolean var1, boolean var2) {
      this.setPanels(var1, var2);
   }

   public void devView(double var1, double var3, double var5) {
      this.zoom = var1;
      this.panX = var3;
      this.panY = var5;
      this.viewSet = true;
      this.userView = true;
   }

   public String devRoundTrip() {
      this.selected.clear();
      String var1 = this.plan.encode();
      this.exportCode();
      String var2 = this.minecraft.keyboardHandler.getClipboard();
      LogicPlan.Unpacked var3 = LogicPlan.unpack(var2);
      boolean var4 = var1.equals(var3.text());
      LogicPlan var5 = this.plan.copy();
      this.plan = new LogicPlan();
      this.importCode();
      boolean var6 = normal(var5).equals(normal(this.plan));
      return "code="
         + var2.length()
         + " chars, text identical="
         + var4
         + ", reimported identical="
         + var6
         + " nodes="
         + this.plan.nodes.size()
         + " links="
         + this.plan.links.size();
   }

   private static String normal(LogicPlan var0) {
      HashMap var1 = new HashMap();
      StringBuilder var2 = new StringBuilder();
      int var3 = Integer.MAX_VALUE;
      int var4 = Integer.MAX_VALUE;

      for (LogicPlan.Node var6 : var0.nodes) {
         var3 = Math.min(var3, var6.x);
         var4 = Math.min(var4, var6.y);
      }

      for (int var7 = 0; var7 < var0.nodes.size(); var7++) {
         LogicPlan.Node var9 = var0.nodes.get(var7);
         var1.put(var9.id, var7);
         var2.append(var9.type).append(var9.params).append('@').append(var9.x - var3).append(',').append(var9.y - var4).append('\n');
      }

      for (LogicPlan.Link var10 : var0.links) {
         var2.append(var1.get(var10.from()))
            .append(':')
            .append(var10.out())
            .append('>')
            .append(var1.get(var10.to()))
            .append(':')
            .append(var10.in())
            .append('\n');
      }

      return var2.toString();
   }

   public String devLibrary(String var1, String var2) {
      switch (var1) {
         case "save":
            this.overlay = LogicEditorScreen.Overlay.LIBRARY;
            this.layoutOverlay();
            this.libName.setValue(var2);
            this.libDesc.setValue("Saved by the test run");
            this.selected.clear();
            this.librarySave();
            return "saved " + var2 + " -> " + this.noteText;
         case "load":
         case "insert":
            this.library = LogicLibrary.list();

            for (int var8 = 0; var8 < this.library.size(); var8++) {
               if (this.library.get(var8).name().equals(var2)) {
                  this.librarySel = var8;
                  LogicPlan var9 = LogicPlan.decode(this.library.get(var8).text());
                  int var10 = this.plan.nodes.size();
                  this.libraryUse(var1.equals("insert"));
                  return var1
                     + " "
                     + var2
                     + " -> nodes "
                     + var10
                     + " -> "
                     + this.plan.nodes.size()
                     + ", identical to the file="
                     + (var9 != null && normal(var9).equals(normal(this.plan)))
                     + " note="
                     + this.noteText;
               }
            }

            return "not found " + var2;
         default:
            StringBuilder var5 = new StringBuilder();

            for (LogicLibrary.Entry var7 : LogicLibrary.list()) {
               var5.append(var7.name()).append('[').append(var7.nodes()).append(var7.error() == null ? "" : " " + var7.error()).append("] ");
            }

            return var5.toString();
      }
   }

   public String devImport(String var1) {
      this.importText(var1, null);
      return this.noteText;
   }

   public String devHover(String var1) {
      String[] var2 = var1.split(":");
      int var3 = -1;
      int var4 = -1;
      switch (var2[0]) {
         case "pal":
            List var14 = this.paletteRows();

            for (int var17 = 0; var17 < var14.size(); var17++) {
               if (var2[1].equals(((LogicEditorScreen.PalRow)var14.get(var17)).type())) {
                  int var19 = (this.palY + this.palH - 14 - (this.palY + 19 + 2)) / 15;
                  this.paletteScroll = Math.max(0, Math.min(var17 - 4, var14.size() - var19));
                  var3 = this.palX + 40;
                  var4 = this.palY + 19 + 2 + (var17 - this.paletteScroll) * 15 + 6;
               }
            }
            break;
         case "port":
            LogicPlan.Node var13 = this.plan.node(Integer.parseInt(var2[1]));
            if (var13 != null) {
               int var16 = Integer.parseInt(var2[2]);
               boolean var18 = var2.length > 3 && var2[3].equals("1");
               var3 = (int)Math.round(this.sx(var18 ? var13.x + nodeW(var13) : var13.x));
               var4 = (int)Math.round(this.sy(portY(var13, var16)));
            }
            break;
         case "field":
            for (LogicEditorScreen.Tip var15 : this.insTips) {
               if (!var15.lines().isEmpty() && var15.lines().get(0).getString().equals(Component.translatable("scc.logic.param." + var2[1]).getString())) {
                  var3 = var15.x() + 20;
                  var4 = var15.y() + 4;
               }
            }
            break;
         case "tport":
            for (LogicPlan.Node var8 : this.plan.nodes) {
               if (var8.type.equals(var2[1])) {
                  int var9 = Integer.parseInt(var2[2]);
                  boolean var10 = var2.length > 3 && var2[3].equals("1");
                  var3 = (int)Math.round(this.sx(var10 ? var8.x + nodeW(var8) : var8.x));
                  var4 = (int)Math.round(this.sy(portY(var8, var9)));
                  break;
               }
            }
            break;
         case "node":
            LogicPlan.Node var7 = this.plan.node(Integer.parseInt(var2[1]));
            if (var7 != null) {
               var3 = (int)Math.round(this.sx(var7.x + nodeW(var7) / 2.0));
               var4 = (int)Math.round(this.sy(var7.y + 6));
            }
      }

      UiHooks.hoverX = var3;
      UiHooks.hoverY = var4;
      return var3 + "," + var4;
   }

   public String devState() {
      return "nodes="
         + this.plan.nodes.size()
         + " links="
         + this.plan.links.size()
         + " save="
         + (this.saveState.isEmpty() ? "ok" : this.saveState)
         + " live="
         + this.live
         + " errors="
         + this.liveErr
         + " active="
         + this.liveActive
         + " blink="
         + this.liveBlink
         + " palette="
         + LogicLibrary.paletteOpen
         + " inspector="
         + LogicLibrary.inspectorOpen
         + " canvasW="
         + this.cw
         + " overlay="
         + this.overlay
         + " note="
         + this.noteText;
   }

   public void devSetParam(String var1, String var2) {
      LogicPlan.Node var3 = this.inspected();
      if (var3 != null) {
         this.setParam(var3, var1, var2);
      }
   }

   public String devPlanText() {
      return this.plan.encode();
   }

   private void openRoute(int var1) {
      LogicPlan.Node var2 = this.plan.node(var1);
      if (var2 != null && "route".equals(var2.type)) {
         this.route = new LogicEditorScreen.RouteEditor(var1);
         this.route.layout();
      }
   }

   static Map<Item, List<SccRecipe>> usersIndex() {
      RecipeBook var0 = AnalysisManager.get().book();
      if (var0 == null) {
         return Map.of();
      }

      if (usersIndex != null && usersIndexBook == var0) {
         return usersIndex;
      }

      HashMap<Item, List<SccRecipe>> var1 = new HashMap<>();

      for (SccRecipe var3 : var0.all().values()) {
         HashSet var4 = new HashSet();

         for (SccRecipe.Input var6 : var3.inputs()) {
            if (var6.consumed()) {
               for (StackKey var8 : var6.options()) {
                  if (var4.add(var8.item())) {
                     var1.computeIfAbsent(var8.item(), var0x -> new ArrayList<>()).add(var3);
                  }
               }
            }
         }
      }

      usersIndex = var1;
      usersIndexBook = var0;
      return var1;
   }

   Set<String> netCategories() {
      if (this.netCategoriesCache != null) {
         return this.netCategoriesCache;
      }

      HashSet var1 = new HashSet();
      var1.add(VillagerTrades.TYPE.toString());
      RecipeBook var2 = AnalysisManager.get().book();

      for (String var4 : this.machines) {
         if (var2 != null) {
            var1.addAll(var2.categoriesForMachine(var4));
         }

         var1.add(var4);
      }

      this.netCategoriesCache = var1;
      return var1;
   }

   private enum Drag {
      NONE,
      PAN,
      MOVE,
      LINK,
      BAND,
      PALETTE;
   }

   private enum Overlay {
      NONE,
      TEMPLATES,
      LIBRARY,
      HELP,
      PICK_CALC;
   }

   private record PalRow(LogicPlan.Kind kind, @Nullable String type) {
   }

   private record Proc(String pos, String label, String machine) {
      ItemStack icon() {
         ResourceLocation var1 = this.machine.isEmpty() ? null : ResourceLocation.tryParse(this.machine);
         Item var2 = var1 == null ? Items.AIR : (Item)BuiltInRegistries.ITEM.get(var1);
         return var2 == Items.AIR ? new ItemStack(Items.FURNACE) : new ItemStack(var2);
      }

      String name() {
         if (!this.label.isEmpty()) {
            return this.label;
         }

         ItemStack var1 = this.icon();
         return this.machine.isEmpty() ? Component.translatable("scc.logic.calc.nomachine").getString() : var1.getHoverName().getString();
      }
   }

   private final class RouteEditor {
      private static final int CELL = 84;
      private final int nodeId;
      private int x;
      private int y;
      private int w;
      private int h;
      private int sel;
      private boolean ownView;
      private int chainScroll;
      private int listScroll;
      private int catScroll;
      private final List<SccButton> buttons = new ArrayList<>();
      private EditBox search;
      private EditBox catSearch;
      private static final int CHAIN_H = 52;

      RouteEditor(int nullx) {
         this.nodeId = nullx;
         List var3 = this.entries();
         this.sel = this.start() == null ? -1 : var3.size();
      }

      @Nullable
      LogicPlan.Node node() {
         return LogicEditorScreen.this.plan.node(this.nodeId);
      }

      List<LogicPlan.RouteEntry> entries() {
         LogicPlan.Node var1 = this.node();
         return var1 == null ? List.of() : LogicPlan.routeEntries(var1);
      }

      void setEntries(List<LogicPlan.RouteEntry> var1) {
         LogicPlan.Node var2 = this.node();
         if (var2 != null) {
            LogicEditorScreen.this.snapshot();
            LogicPlan.setRouteEntries(var2, var1);
            LogicEditorScreen.this.changed();
         }
      }

      @Nullable
      StackKey start() {
         LogicPlan.Node var1 = this.node();
         if (var1 == null) {
            return null;
         }

         StackKey var2 = var1.param("start").isEmpty() ? null : StackKey.decode(var1.param("start"));
         if (var2 != null) {
            return var2;
         }

         List var3 = this.entries();
         if (var3.isEmpty()) {
            return null;
         }

         List var4 = this.inputsOf((LogicPlan.RouteEntry)var3.get(0));
         return var4.isEmpty() ? null : (StackKey)var4.get(0);
      }

      void setStart(StackKey var1) {
         LogicPlan.Node var2 = this.node();
         if (var2 != null) {
            LogicEditorScreen.this.snapshot();
            var2.params.put("start", var1.encode());
            LogicEditorScreen.this.changed();
         }
      }

      @Nullable
      StackKey before(int var1) {
         List var2 = this.entries();
         if (var1 <= 0) {
            return this.start();
         } else {
            return var1 - 1 < var2.size() ? ((LogicPlan.RouteEntry)var2.get(var1 - 1)).item() : null;
         }
      }

      List<StackKey> inputsOf(LogicPlan.RouteEntry var1) {
         if (var1.own()) {
            return var1.inputs();
         }

         SccRecipe var2 = this.recipeOf(var1);
         ArrayList var3 = new ArrayList();
         if (var2 == null) {
            return var3;
         }

         for (SccRecipe.Input var5 : var2.inputs()) {
            if (var5.consumed() && !var5.options().isEmpty()) {
               var3.add(var5.options().get(0));
            }
         }

         return var3;
      }

      @Nullable
      SccRecipe recipeOf(LogicPlan.RouteEntry var1) {
         if (var1.own()) {
            return null;
         }

         RecipeBook var2 = AnalysisManager.get().book();
         return var2 == null ? null : CraftSim.recipeById(var1.recipeId(), var1.item(), var2);
      }

      boolean takes(LogicPlan.RouteEntry var1, @Nullable StackKey var2) {
         if (var2 == null) {
            return true;
         }

         if (var1.own()) {
            for (StackKey var9 : var1.inputs()) {
               if (same(var9, var2)) {
                  return true;
               }
            }

            return false;
         } else {
            SccRecipe var3 = this.recipeOf(var1);
            if (var3 == null) {
               return true;
            }

            for (SccRecipe.Input var5 : var3.inputs()) {
               for (StackKey var7 : var5.options()) {
                  if (same(var7, var2)) {
                     return true;
                  }
               }
            }

            return false;
         }
      }

      static boolean same(StackKey var0, StackKey var1) {
         return var0.equals(var1) || var0.item() == var1.item();
      }

      void layout() {
         this.w = Math.min(LogicEditorScreen.this.panelW - 40, 560);
         this.h = Math.min(LogicEditorScreen.this.panelH - 40, 310);
         this.x = LogicEditorScreen.this.left + (LogicEditorScreen.this.panelW - this.w) / 2;
         this.y = LogicEditorScreen.this.top + (LogicEditorScreen.this.panelH - this.h) / 2;
         String var1 = this.search == null ? "" : this.search.getValue();
         this.search = new EditBox(LogicEditorScreen.this.font, this.x + this.w - 170, this.detailY() + 1, 162, 12, Component.translatable("scc.logic.search"));
         this.search.setHint(Component.translatable("scc.logic.route.search").withStyle(ChatFormatting.DARK_GRAY));
         this.search.setValue(var1);
         String var2 = this.catSearch == null ? "" : this.catSearch.getValue();
         this.catSearch = new EditBox(LogicEditorScreen.this.font, this.x + 8, this.detailY() + 30, 150, 12, Component.translatable("scc.logic.search"));
         this.catSearch.setHint(Component.translatable("scc.logic.route.catsearch").withStyle(ChatFormatting.DARK_GRAY));
         this.catSearch.setValue(var2);
         this.rebuild();
      }

      private int chainY() {
         return this.y + 42;
      }

      private int detailY() {
         return this.y + 42 + 52 + 6;
      }

      void rebuild() {
         this.buttons.clear();
         this.buttons
            .add(
               new SccButton(Component.translatable("scc.logic.route.done").getString(), () -> LogicEditorScreen.this.route = null)
                  .bounds(this.x + this.w - 54, this.y + 3, 50, 12)
            );
         List var1 = this.entries();
         this.sel = Math.max(-1, Math.min(this.sel, var1.size()));
         int var2 = this.detailY();
         if (this.sel == -1) {
            String var3 = Component.translatable("scc.logic.route.start.pick").getString();
            this.buttons.add(new SccButton(var3, this::pickStart).bounds(this.x + 8, var2 + 34, LogicEditorScreen.this.font.width(var3) + 16, 14));
         } else if (this.sel == var1.size()) {
            if (this.start() != null && var1.size() < 16) {
               String var9 = Component.translatable("scc.logic.route.add.own").getString();
               this.buttons
                  .add(
                     new SccButton(var9, this::addOwnStep)
                        .bounds(
                           this.x + this.w - 8 - LogicEditorScreen.this.font.width(var9) - 12,
                           this.y + this.h - 20,
                           LogicEditorScreen.this.font.width(var9) + 12,
                           14
                        )
                  );
            }
         } else {
            int var10 = LogicEditorScreen.this.font.width(Component.translatable("scc.logic.route.remove").getString()) + 10;
            int var4 = LogicEditorScreen.this.font.width(Component.translatable("scc.logic.route.own").getString()) + 10;
            int var5 = LogicEditorScreen.this.font.width(Component.translatable("scc.logic.route.choose").getString()) + 10;
            int var6 = this.x + this.w - 8 - var10 - 4 - var4 - 2 - var5;
            SccButton var7 = new SccButton(Component.translatable("scc.logic.route.choose").getString(), () -> {
               this.ownView = false;
               this.rebuild();
            }).bounds(var6, var2, var5, 13);
            var7.selected = !this.ownView;
            SccButton var8 = new SccButton(Component.translatable("scc.logic.route.own").getString(), () -> {
               this.ownView = true;
               this.ensureOwn();
               this.rebuild();
            }).bounds(var6 + var5 + 2, var2, var4, 13);
            var8.selected = this.ownView;
            this.buttons.add(var7);
            this.buttons.add(var8);
            this.buttons.add(new SccButton(Component.translatable("scc.logic.route.remove").getString(), () -> {
               ArrayList var1x = new ArrayList<>(this.entries());
               if (this.sel >= 0 && this.sel < var1x.size()) {
                  var1x.remove(this.sel);
               }

               this.setEntries(var1x);
               this.sel = var1x.size();
               this.ownView = false;
               this.rebuild();
            }).bounds(this.x + this.w - 8 - var10, var2, var10, 13));
         }
      }

      private void select(int var1) {
         List var2 = this.entries();
         this.sel = var1;
         this.ownView = var1 >= 0 && var1 < var2.size() && ((LogicPlan.RouteEntry)var2.get(var1)).own();
         this.listScroll = 0;
         this.catScroll = 0;
         this.rebuild();
      }

      private void pickStart() {
         LogicEditorScreen.this.picking = true;
         LogicEditorScreen.this.minecraft.setScreen(new ItemPickerScreen(LogicEditorScreen.this, var1 -> {
            this.setStart(var1);
            this.select(this.entries().size());
            this.chainScroll = Integer.MAX_VALUE;
         }));
      }

      private void addOwnStep() {
         StackKey var1 = this.before(this.entries().size());
         if (var1 != null) {
            LogicEditorScreen.this.picking = true;
            LogicEditorScreen.this.minecraft.setScreen(new ItemPickerScreen(LogicEditorScreen.this, var2 -> {
               ArrayList var3 = new ArrayList<>(this.entries());
               if (var3.size() < 16) {
                  var3.add(new LogicPlan.RouteEntry(var2, null, this.firstCategory(), 1, List.of(var1), List.of(1)));
                  this.setEntries(var3);
                  this.select(var3.size() - 1);
                  this.ownView = true;
                  this.rebuild();
                  this.chainScroll = Integer.MAX_VALUE;
               }
            }));
         }
      }

      List<SccRecipe> usersOf(@Nullable StackKey var1) {
         if (var1 == null) {
            return List.of();
         }

         Map<Item, List<SccRecipe>> var2 = LogicEditorScreen.usersIndex();
         List<SccRecipe> var3 = var2.getOrDefault(var1.item(), List.of());
         Set var4 = LogicEditorScreen.this.netCategories();
         String var5 = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);
         ArrayList var6 = new ArrayList();

         for (SccRecipe var8 : var3) {
            if (var5.isEmpty()
               || LogicEditorScreen.categoryName(var8.typeId().toString()).toLowerCase(Locale.ROOT).contains(var5)
               || var8.output().display().getHoverName().getString().toLowerCase(Locale.ROOT).contains(var5)) {
               var6.add(var8);
            }
         }

         var6.sort(
            Comparator.<SccRecipe>comparingInt(var1x -> var4.contains(var1x.typeId().toString()) ? 0 : 1)
               .thenComparingInt(var0 -> var0.typeId().toString().equals("minecraft:crafting") ? 1 : 0)
               .thenComparing(var0 -> LogicEditorScreen.categoryName(var0.typeId().toString()))
               .thenComparing(var0 -> var0.output().display().getHoverName().getString())
         );
         return var6;
      }

      List<SccRecipe> addChoices(@Nullable StackKey var1) {
         ArrayList var2 = new ArrayList();
         String var3 = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);

         for (SccRecipe var5 : TradeBook.recipesUsing(var1)) {
            if (var3.isEmpty()
               || var5.typeName().toLowerCase(Locale.ROOT).contains(var3)
               || var5.typeId().toString().contains(var3)
               || var5.output().display().getHoverName().getString().toLowerCase(Locale.ROOT).contains(var3)) {
               var2.add(var5);
            }
         }

         for (SccRecipe var7 : this.usersOf(var1)) {
            if (!var2.contains(var7)) {
               var2.add(var7);
            }
         }

         return var2;
      }

      List<SccRecipe> choicesFor(int var1) {
         List var2 = this.entries();
         ArrayList var3 = new ArrayList<>(this.usersOf(this.before(var1)));

         for (SccRecipe var5 : TradeBook.recipesUsing(this.before(var1))) {
            if (!var3.contains(var5)) {
               var3.add(var5);
            }
         }

         if (var1 < var2.size()) {
            for (SccRecipe var9 : TradeBook.recipesFor(((LogicPlan.RouteEntry)var2.get(var1)).item())) {
               if (!var3.contains(var9)) {
                  var3.add(var9);
               }
            }

            RecipeBook var8 = AnalysisManager.get().book();
            if (var8 != null) {
               for (SccRecipe var6 : var8.recipesFor(((LogicPlan.RouteEntry)var2.get(var1)).item())) {
                  if (!var3.contains(var6)) {
                     var3.add(var6);
                  }
               }
            }
         }

         return var3;
      }

      private void ensureOwn() {
         ArrayList var1 = new ArrayList<>(this.entries());
         if (this.sel >= 0 && this.sel < var1.size() && !((LogicPlan.RouteEntry)var1.get(this.sel)).own()) {
            LogicPlan.RouteEntry var2 = (LogicPlan.RouteEntry)var1.get(this.sel);
            SccRecipe var3 = this.recipeOf(var2);
            ArrayList var4 = new ArrayList();
            ArrayList var5 = new ArrayList();
            String var6 = this.firstCategory();
            int var7 = 1;
            if (var3 != null) {
               for (SccRecipe.Input var9 : var3.inputs()) {
                  if (var9.consumed() && !var9.options().isEmpty() && var4.size() < 9) {
                     var4.add(var9.options().get(0));
                     var5.add(Math.max(1, var9.count()));
                  }
               }

               var7 = Math.max(1, var3.outputCount());
               if (LogicPlan.ownCategoryAllowed(var3.typeId())) {
                  var6 = var3.typeId().toString();
               }
            } else if (this.before(this.sel) != null) {
               var4.add(this.before(this.sel));
               var5.add(1);
            }

            var1.set(this.sel, new LogicPlan.RouteEntry(var2.item(), null, var6, var7, var4, var5));
            this.setEntries(var1);
         }
      }

      private String firstCategory() {
         List var1 = this.categories();
         return var1.isEmpty() ? "minecraft:smelting" : (String)var1.get(0);
      }

      List<String> categories() {
         RecipeBook var1 = AnalysisManager.get().book();
         TreeMap<String, String> var2 = new TreeMap<>();

         for (String var4 : LogicEditorScreen.this.netCategories()) {
            ResourceLocation var5 = ResourceLocation.tryParse(var4);
            if (var5 != null && LogicPlan.ownCategoryAllowed(var5) && var1 != null && !var1.catalystsOf(var4).isEmpty()) {
               var2.put(LogicEditorScreen.categoryName(var4).toLowerCase(Locale.ROOT) + "|" + var4, var4);
            }
         }

         String var7 = this.catSearch == null ? "" : this.catSearch.getValue().trim().toLowerCase(Locale.ROOT);
         ArrayList var8 = new ArrayList();

         for (Entry<String, String> var6 : var2.entrySet()) {
            if (var7.isEmpty() || ((String)var6.getKey()).contains(var7)) {
               var8.add((String)var6.getValue());
            }
         }

         return var8;
      }

      String devBuild(String var1, List<String> var2) {
         StackKey var3 = StackKey.decode(var1);
         if (var3 == null) {
            return "no start";
         }

         this.setEntries(List.of());
         this.setStart(var3);
         StringBuilder var4 = new StringBuilder();

         for (String var6 : var2) {
            StackKey var7 = this.before(this.entries().size());
            List<SccRecipe> var8 = this.addChoices(var7);
            SccRecipe var9 = null;

            for (SccRecipe var11 : var8) {
               if (BuiltInRegistries.ITEM.getKey(var11.output().item()).toString().equals(var6)) {
                  var9 = var11;
                  break;
               }
            }

            var4.append(var7 == null ? "?" : BuiltInRegistries.ITEM.getKey(var7.item()))
               .append(" users=")
               .append(var8.size())
               .append(" -> ")
               .append(var9 == null ? "MISSING " + var6 : var9.id())
               .append("; ");
            if (var9 == null) {
               break;
            }

            ArrayList var12 = new ArrayList<>(this.entries());
            var12.add(new LogicPlan.RouteEntry(var9.output(), var9.id(), null, 0, List.of(), List.of()));
            this.setEntries(var12);
         }

         this.select(this.entries().size());
         return var4.toString();
      }

      void devPick(int var1, boolean var2) {
         this.select(Math.max(-1, var1));
         this.ownView = var2;
         if (var2) {
            this.ensureOwn();
         }

         this.rebuild();
      }

      private int chainWidth() {
         return 84 * (2 + 2 * this.entries().size());
      }

      private int chainX() {
         int var1 = this.w - 16;
         this.chainScroll = Math.max(0, Math.min(this.chainScroll, Math.max(0, this.chainWidth() - var1)));
         return this.x + 8 - this.chainScroll;
      }

      void render(GuiGraphics var1, int var2, int var3) {
         var1.pose().pushPose();
         var1.pose().translate(0.0F, 0.0F, 400.0F);
         var1.fill(
            LogicEditorScreen.this.left,
            LogicEditorScreen.this.top,
            LogicEditorScreen.this.left + LogicEditorScreen.this.panelW,
            LogicEditorScreen.this.top + LogicEditorScreen.this.panelH,
            -1610612736
         );
         int var4 = LogicEditorScreen.kindRgb(LogicPlan.Kind.ROUTE);
         SccGui.panel(var1, this.x, this.y, this.w, this.h, SccGui.BG);
         SccGui.header(var1, this.x + 1, this.y + 1, this.w - 2, 14);
         StarFx.frame(var1, this.x, this.y, this.w, this.h, var4);
         SccGui.clipped(
            var1,
            LogicEditorScreen.this.font,
            Component.translatable("scc.logic.route.title").getString(),
            this.x + 8,
            this.y + 4,
            this.w - 70,
            0xFF000000 | var4
         );
         SccGui.wrapped(
            var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.intro"), this.x + 8, this.y + 19, this.w - 16, 2, SccGui.MUTED
         );
         List var5 = this.drawChain(var1, var2, var3);
         int var6 = this.detailY();
         List var7 = this.entries();
         if (this.sel == -1) {
            this.drawStart(var1, var6);
         } else if (this.sel == var7.size()) {
            var5 = orTip(var5, this.drawAdd(var1, var6, var2, var3));
         } else if (this.ownView) {
            var5 = orTip(var5, this.drawOwn(var1, (LogicPlan.RouteEntry)var7.get(this.sel), var6, var2, var3));
         } else {
            var5 = orTip(var5, this.drawStep(var1, var6, var2, var3));
         }

         for (SccButton var9 : this.buttons) {
            var9.render(var1, LogicEditorScreen.this.font, var2, var3);
         }

         SccButton.renderTooltips(this.buttons, var1, LogicEditorScreen.this.font, var2, var3);
         if (var5 != null) {
            SccGui.tooltip(var1, LogicEditorScreen.this.font, var5, var2, var3);
         }

         var1.pose().popPose();
      }

      @Nullable
      private static List<Component> orTip(@Nullable List<Component> var0, @Nullable List<Component> var1) {
         return var0 != null ? var0 : var1;
      }

      @Nullable
      private List<Component> drawChain(GuiGraphics var1, int var2, int var3) {
         int var4 = LogicEditorScreen.kindRgb(LogicPlan.Kind.ROUTE);
         int var5 = this.chainY();
         SccGui.inset(var1, this.x + 6, var5, this.w - 12, 52);
         List var6 = this.entries();
         int var7 = this.chainX();
         var1.enableScissor(this.x + 7, var5 + 1, this.x + this.w - 7, var5 + 52 - 1);
         List var8 = null;
         boolean var9 = var2 >= this.x + 7 && var2 < this.x + this.w - 7 && var3 >= var5 && var3 < var5 + 52;
         StackKey var10 = this.start();
         var8 = orTip(
            var8,
            this.itemCell(var1, var7, var5, var10, 0, this.sel == -1, var9, var2, var3, Component.translatable("scc.logic.route.start").getString(), false)
         );

         for (int var11 = 0; var11 < var6.size(); var11++) {
            LogicPlan.RouteEntry var12 = (LogicPlan.RouteEntry)var6.get(var11);
            int var13 = var7 + 84 * (1 + 2 * var11);
            boolean var14 = !this.takes(var12, this.before(var11));
            boolean var15 = this.sel == var11;
            boolean var16 = var9 && var2 >= var13 && var2 < var13 + 168 && var3 >= var5 && var3 < var5 + 52;
            if (var15) {
               var1.fill(var13 + 1, var5 + 2, var13 + 168 - 1, var5 + 52 - 2, StarFx.argb(var4, 0.18F));
            } else if (var16) {
               var1.fill(var13 + 1, var5 + 2, var13 + 168 - 1, var5 + 52 - 2, SccGui.ROW_HOVER);
            }

            int var17 = var14 ? -1019528 : 0xFF000000 | var4;
            var1.fill(var13 - 8, var5 + 19, var13 + 84 - 4, var5 + 20, var17);
            SccGui.arrow(var1, var13 + 84 - 12, var5 + 19, 8, var17);
            String var18 = var12.own() ? var12.category() : (this.recipeOf(var12) == null ? null : this.recipeOf(var12).typeId().toString());
            ItemStack var19 = var18 == null ? ItemStack.EMPTY : LogicEditorScreen.categoryIcon(var18);
            int var20 = var13 + 42 - 10;
            var1.fill(var20, var5 + 9, var20 + 20, var5 + 29, -15065040);
            StarFx.frame(var1, var20, var5 + 9, 20, 20, var14 ? 15757688 : var4);
            if (!var19.isEmpty()) {
               var1.renderItem(var19, var20 + 2, var5 + 11);
            } else {
               var1.drawString(LogicEditorScreen.this.font, "?", var20 + 7, var5 + 15, SccGui.MUTED, false);
            }

            StarFx.flat(var1);
            String var21 = (var12.own() ? "✎ " : "") + LogicEditorScreen.entryShort(var12);
            SccGui.clipped(var1, LogicEditorScreen.this.font, var21, var13 + 2, var5 + 33, 80, var14 ? -1019528 : (var12.own() ? -868018 : -5984574));
            var1.drawString(LogicEditorScreen.this.font, Integer.toString(var11 + 1), var20 + 23, var5 + 10, -7497813, false);
            if (var9 && var2 >= var13 && var2 < var13 + 84 && var3 >= var5 && var3 < var5 + 52) {
               ArrayList var22 = new ArrayList();
               var22.add(Component.translatable("scc.logic.route.step", new Object[]{var11 + 1, LogicEditorScreen.entryShort(var12)}));
               if (var14 && this.before(var11) != null) {
                  var22.add(
                     Component.translatable("scc.logic.route.broken", new Object[]{this.before(var11).display().getHoverName()}).withStyle(ChatFormatting.RED)
                  );
               }

               var22.add(Component.translatable("scc.logic.route.click").withStyle(ChatFormatting.DARK_GRAY));
               var8 = var22;
            }

            var8 = orTip(
               var8,
               this.itemCell(
                  var1,
                  var13 + 84,
                  var5,
                  var12.item(),
                  var12.own() ? var12.count() : this.outCount(var12),
                  false,
                  var9,
                  var2,
                  var3,
                  null,
                  var11 == var6.size() - 1
               )
            );
         }

         int var24 = var7 + 84 * (1 + 2 * var6.size());
         boolean var25 = var10 != null && var6.size() < 16;
         if (var25) {
            var1.fill(var24 - 8, var5 + 19, var24 + 14, var5 + 20, StarFx.argb(var4, 0.5F));
            int var26 = var24 + 14;
            boolean var27 = var9 && var2 >= var24 && var2 < var24 + 84 && var3 >= var5 && var3 < var5 + 52;
            var1.fill(
               var26, var5 + 9, var26 + 20, var5 + 29, this.sel == var6.size() ? StarFx.argb(var4, 0.45F) : (var27 ? StarFx.argb(var4, 0.3F) : -15065040)
            );
            StarFx.frame(var1, var26, var5 + 9, 20, 20, var4);
            var1.drawString(LogicEditorScreen.this.font, "+", var26 + 7, var5 + 15, 0xFF000000 | var4, false);
            SccGui.clipped(
               var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.next").getString(), var24 + 2, var5 + 33, 80, 0xFF000000 | var4
            );
            if (var27) {
               var8 = List.of(Component.translatable("scc.logic.route.next.tip"));
            }
         }

         var1.disableScissor();
         if (this.chainScroll > 0) {
            var1.drawString(LogicEditorScreen.this.font, "◀", this.x + 9, var5 + 52 - 11, 0xFF000000 | var4, false);
         }

         if (this.chainWidth() - this.chainScroll > this.w - 16) {
            var1.drawString(LogicEditorScreen.this.font, "▶", this.x + this.w - 15, var5 + 52 - 11, 0xFF000000 | var4, false);
         }

         return var8;
      }

      private int outCount(LogicPlan.RouteEntry var1) {
         SccRecipe var2 = this.recipeOf(var1);
         return var2 == null ? 1 : Math.max(1, var2.outputCount());
      }

      @Nullable
      private List<Component> itemCell(
         GuiGraphics var1,
         int var2,
         int var3,
         @Nullable StackKey var4,
         int var5,
         boolean var6,
         boolean var7,
         int var8,
         int var9,
         @Nullable String var10,
         boolean var11
      ) {
         int var12 = LogicEditorScreen.kindRgb(LogicPlan.Kind.ROUTE);
         int var13 = var2 + 42 - 10;
         boolean var14 = var7 && var8 >= var2 && var8 < var2 + 84 && var9 >= var3 && var9 < var3 + 52;
         if (var10 != null && (var6 || var14)) {
            var1.fill(var2 + 1, var3 + 2, var2 + 84 - 1, var3 + 52 - 2, var6 ? StarFx.argb(var12, 0.18F) : SccGui.ROW_HOVER);
         }

         SccGui.inset(var1, var13, var3 + 9, 20, 20);
         if (var11) {
            StarFx.frame(var1, var13, var3 + 9, 20, 20, 15909198);
         }

         if (var4 != null) {
            ItemStack var15 = var4.display().copy();
            var15.setCount(Math.max(1, var5));
            var1.renderItem(var15, var13 + 2, var3 + 11);
            if (var5 > 1) {
               var1.renderItemDecorations(LogicEditorScreen.this.font, var15, var13 + 2, var3 + 11);
            }

            StarFx.flat(var1);
            SccGui.clipped(var1, LogicEditorScreen.this.font, var4.display().getHoverName().getString(), var2 + 2, var3 + 33, 80, SccGui.TEXT);
         } else {
            var1.drawString(LogicEditorScreen.this.font, "?", var13 + 7, var3 + 15, SccGui.ACCENT, false);
            SccGui.clipped(
               var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.start.pick").getString(), var2 + 2, var3 + 33, 80, SccGui.ACCENT
            );
         }

         if (var10 != null) {
            var1.drawString(LogicEditorScreen.this.font, var10, var2 + 3, var3 + 2, -7497813, false);
         }

         if (var14 && var4 != null) {
            ArrayList var16 = new ArrayList();
            var16.add(var4.display().getHoverName());
            if (var10 != null) {
               var16.add(Component.translatable("scc.logic.route.start.tip").withStyle(ChatFormatting.DARK_GRAY));
            } else if (var11) {
               var16.add(Component.translatable("scc.logic.route.end.tip").withStyle(ChatFormatting.DARK_GRAY));
            }

            return var16;
         } else {
            return null;
         }
      }

      private void drawStart(GuiGraphics var1, int var2) {
         StackKey var3 = this.start();
         var1.drawString(LogicEditorScreen.this.font, Component.translatable("scc.logic.route.start").getString(), this.x + 8, var2 + 2, -5984574, false);
         if (var3 != null) {
            var1.renderItem(var3.display(), this.x + 8, var2 + 13);
            StarFx.flat(var1);
            SccGui.clipped(var1, LogicEditorScreen.this.font, var3.display().getHoverName().getString(), this.x + 28, var2 + 17, this.w - 40, SccGui.TEXT);
         }

         SccGui.wrapped(
            var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.start.hint"), this.x + 8, var2 + 56, this.w - 16, 4, SccGui.MUTED
         );
      }

      @Nullable
      private List<Component> drawAdd(GuiGraphics var1, int var2, int var3, int var4) {
         StackKey var5 = this.before(this.entries().size());
         if (var5 == null) {
            SccGui.wrapped(
               var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.nostart"), this.x + 8, var2 + 4, this.w - 16, 3, SccGui.MUTED
            );
            return null;
         } else if (this.entries().size() >= 16) {
            SccGui.wrapped(
               var1,
               LogicEditorScreen.this.font,
               Component.translatable("scc.logic.route.full", new Object[]{16}),
               this.x + 8,
               var2 + 4,
               this.w - 16,
               3,
               SccGui.MUTED
            );
            return null;
         } else {
            SccGui.clipped(
               var1,
               LogicEditorScreen.this.font,
               Component.translatable("scc.logic.route.add.title", new Object[]{var5.display().getHoverName()}).getString(),
               this.x + 8,
               var2 + 3,
               this.w - 190,
               SccGui.TEXT
            );
            this.search.setX(this.x + this.w - 170);
            this.search.setY(var2 + 1);
            this.search.render(var1, var3, var4, 0.0F);
            int var6 = var2 + 16;
            int var7 = this.y + this.h - 24 - var6;
            return this.drawRecipeList(
               var1,
               this.addChoices(var5),
               null,
               var6,
               var7,
               var3,
               var4,
               Component.translatable("scc.logic.route.add.none", new Object[]{var5.display().getHoverName()})
            );
         }
      }

      @Nullable
      private List<Component> drawStep(GuiGraphics var1, int var2, int var3, int var4) {
         LogicPlan.RouteEntry var5 = this.entries().get(this.sel);
         SccGui.clipped(
            var1,
            LogicEditorScreen.this.font,
            Component.translatable("scc.logic.route.step", new Object[]{this.sel + 1, LogicEditorScreen.entryShort(var5)}).getString(),
            this.x + 8,
            var2 + 3,
            this.buttons.size() > 1 ? this.buttons.get(1).x - this.x - 14 : this.w - 16,
            SccGui.TEXT
         );
         int var6 = var2 + 16;
         int var7 = this.y + this.h - 6 - var6;
         return this.drawRecipeList(
            var1, this.choicesFor(this.sel), var5.own() ? null : var5.recipeId(), var6, var7, var3, var4, Component.translatable("scc.logic.route.recipe.none")
         );
      }

      @Nullable
      private List<Component> drawRecipeList(
         GuiGraphics var1, List<SccRecipe> var2, @Nullable String var3, int var4, int var5, int var6, int var7, Component var8
      ) {
         int var9 = this.x + 6;
         int var10 = this.w - 12;
         SccGui.inset(var1, var9, var4, var10, var5);
         if (var2.isEmpty()) {
            SccGui.wrapped(var1, LogicEditorScreen.this.font, var8, var9 + 4, var4 + 4, var10 - 8, 4, SccGui.MUTED);
            return null;
         }

         Set var11 = LogicEditorScreen.this.netCategories();
         int var12 = Math.max(1, (var5 - 2) / 24);
         this.listScroll = Math.max(0, Math.min(this.listScroll, Math.max(0, var2.size() - var12)));
         List var13 = null;

         for (int var14 = this.listScroll; var14 < var2.size() && var14 < this.listScroll + var12; var14++) {
            SccRecipe var15 = (SccRecipe)var2.get(var14);
            int var16 = var4 + 1 + (var14 - this.listScroll) * 24;
            boolean var17 = var15.id().equals(var3);
            boolean var18 = var6 >= var9 && var6 < var9 + var10 && var7 >= var16 && var7 < var16 + 24;
            if (var17) {
               var1.fill(var9 + 1, var16, var9 + var10 - 1, var16 + 24, StarFx.argb(LogicEditorScreen.kindRgb(LogicPlan.Kind.ROUTE), 0.25F));
            } else if (var18) {
               var1.fill(var9 + 1, var16, var9 + var10 - 1, var16 + 24, SccGui.ROW_HOVER);
            }

            this.drawRecipeCard(
               var1, var15, var9 + 3, var16 + 3, var10 - 6, var11.contains(var15.typeId().toString()) || var15.typeId().toString().equals("minecraft:crafting")
            );
            if (var18) {
               var13 = List.of(Component.translatable(var17 ? "scc.logic.route.chosen" : "scc.logic.route.pick.tip"));
            }
         }

         if (var2.size() > var12) {
            SccGui.clipped(
               var1,
               LogicEditorScreen.this.font,
               this.listScroll + 1 + "-" + Math.min(var2.size(), this.listScroll + var12) + " / " + var2.size(),
               var9 + var10 - 60,
               var4 + var5 + 2,
               58,
               -7497813
            );
         }

         return var13;
      }

      private void drawRecipeCard(GuiGraphics var1, SccRecipe var2, int var3, int var4, int var5, boolean var6) {
         int var7 = var3;
         int var8 = 0;

         for (SccRecipe.Input var10 : var2.inputs()) {
            if (!var10.options().isEmpty() && var8 < 6) {
               ItemStack var11 = var10.options().get(0).display().copy();
               var11.setCount(Math.max(1, var10.count()));
               var1.renderItem(var11, var7, var4);
               var1.renderItemDecorations(LogicEditorScreen.this.font, var11, var7, var4);
               var7 += 17;
               var8++;
            }
         }

         StarFx.flat(var1);
         SccGui.arrow(var1, var7 + 2, var4 + 7, 10, -5984574);
         ItemStack var13 = var2.output().display().copy();
         var13.setCount(Math.max(1, var2.outputCount()));
         var1.renderItem(var13, var7 + 16, var4);
         var1.renderItemDecorations(LogicEditorScreen.this.font, var13, var7 + 16, var4);
         ItemStack var14 = LogicEditorScreen.categoryIcon(var2.typeId().toString());
         int var15 = var7 + 38;
         if (!var14.isEmpty()) {
            var1.renderItem(var14, var15, var4);
         }

         StarFx.flat(var1);
         var15 += 20;
         int var12 = var3 + var5 - var15;
         if (var12 > 20) {
            SccGui.clipped(
               var1,
               LogicEditorScreen.this.font,
               LogicEditorScreen.categoryName(var2.typeId().toString()) + "  ·  " + var13.getHoverName().getString(),
               var15,
               var4 + 1,
               var12,
               SccGui.TEXT
            );
            SccGui.clipped(
               var1,
               LogicEditorScreen.this.font,
               Component.translatable(var6 ? "scc.logic.route.runs" : "scc.logic.route.noruns").getString(),
               var15,
               var4 + 10,
               var12,
               var6 ? -8660849 : -1019528
            );
         }
      }

      private int[] inputSlot(int var1, int var2) {
         return new int[]{this.x + this.w / 2 + 8 + var1 * 20, var2 + 40};
      }

      private int[] outputSlot(int var1) {
         return new int[]{this.x + this.w - 30, var1 + 40};
      }

      @Nullable
      private List<Component> drawOwn(GuiGraphics var1, LogicPlan.RouteEntry var2, int var3, int var4, int var5) {
         int var6 = LogicEditorScreen.kindRgb(LogicPlan.Kind.ROUTE);
         SccGui.clipped(
            var1,
            LogicEditorScreen.this.font,
            Component.translatable("scc.logic.route.step", new Object[]{this.sel + 1, LogicEditorScreen.entryShort(var2)}).getString(),
            this.x + 8,
            var3 + 3,
            this.buttons.size() > 1 ? this.buttons.get(1).x - this.x - 14 : this.w - 16,
            SccGui.TEXT
         );
         int var7 = this.x + 8;
         int var8 = this.w / 2 - 16;
         var1.drawString(LogicEditorScreen.this.font, Component.translatable("scc.logic.route.category").getString(), var7, var3 + 18, -5984574, false);
         String var9 = var2.category() == null ? "" : var2.category();
         this.catSearch.setX(var7);
         this.catSearch.setY(var3 + 30);
         this.catSearch.setWidth(var8);
         this.catSearch.render(var1, var4, var5, 0.0F);
         int var10 = var3 + 46;
         int var11 = this.y + this.h - 6 - var10;
         SccGui.inset(var1, var7, var10, var8, var11);
         List var12 = this.categories();
         if (var12.isEmpty()) {
            SccGui.wrapped(var1, LogicEditorScreen.this.font, Component.translatable("scc.logic.route.nocats"), var7 + 4, var10 + 4, var8 - 8, 4, SccGui.MUTED);
         }

         int var13 = Math.max(1, (var8 - 2) / 18);
         int var14 = Math.max(1, (var11 - 2) / 18);
         int var15 = (var12.size() + var13 - 1) / var13;
         this.catScroll = Math.max(0, Math.min(this.catScroll, Math.max(0, var15 - var14)));
         List var16 = null;

         for (int var17 = this.catScroll * var13; var17 < var12.size() && var17 < (this.catScroll + var14) * var13; var17++) {
            int var18 = var17 % var13;
            int var19 = var17 / var13 - this.catScroll;
            int var20 = var7 + 1 + var18 * 18;
            int var21 = var10 + 1 + var19 * 18;
            String var22 = (String)var12.get(var17);
            boolean var23 = var4 >= var20 && var4 < var20 + 18 && var5 >= var21 && var5 < var21 + 18;
            if (var22.equals(var9)) {
               var1.fill(var20, var21, var20 + 18, var21 + 18, StarFx.argb(var6, 0.45F));
            } else if (var23) {
               var1.fill(var20, var21, var20 + 18, var21 + 18, SccGui.ROW_HOVER);
            }

            if (var23) {
               var16 = List.of(Component.literal(LogicEditorScreen.categoryName(var22)), Component.literal(var22).withStyle(ChatFormatting.DARK_GRAY));
            }

            ItemStack var24 = LogicEditorScreen.categoryIcon(var22);
            if (!var24.isEmpty()) {
               var1.renderItem(var24, var20 + 1, var21 + 1);
            } else {
               var1.drawString(LogicEditorScreen.this.font, "?", var20 + 6, var21 + 5, SccGui.MUTED, false);
            }
         }

         StarFx.flat(var1);
         int var25 = this.x + this.w / 2 + 8;
         ItemStack var26 = LogicEditorScreen.categoryIcon(var9);
         if (!var26.isEmpty()) {
            var1.renderItem(var26, var25, var3 + 15);
         }

         StarFx.flat(var1);
         SccGui.clipped(
            var1, LogicEditorScreen.this.font, LogicEditorScreen.categoryName(var9), var25 + 20, var3 + 19, this.x + this.w - 8 - var25 - 20, SccGui.TEXT
         );
         var1.drawString(LogicEditorScreen.this.font, Component.translatable("scc.logic.route.inputs").getString(), var25, var3 + 32 - 2, -5984574, false);
         int[] var27 = this.outputSlot(var3);

         for (int var28 = 0; var28 < 9; var28++) {
            int[] var30 = this.inputSlot(var28, var3);
            if (var30[0] + 18 > var27[0] - 22) {
               break;
            }

            SccGui.inset(var1, var30[0], var30[1], 18, 18);
            if (var28 < var2.inputs().size()) {
               ItemStack var32 = var2.inputs().get(var28).display().copy();
               var32.setCount(var2.counts().get(var28));
               var1.renderItem(var32, var30[0] + 1, var30[1] + 1);
               var1.renderItemDecorations(LogicEditorScreen.this.font, var32, var30[0] + 1, var30[1] + 1);
               if (var4 >= var30[0] && var4 < var30[0] + 18 && var5 >= var30[1] && var5 < var30[1] + 18) {
                  var16 = List.of(
                     var2.inputs().get(var28).display().getHoverName(), Component.translatable("scc.logic.route.slot.tip").withStyle(ChatFormatting.DARK_GRAY)
                  );
               }
            } else if (var28 == var2.inputs().size()) {
               var1.drawString(LogicEditorScreen.this.font, "+", var30[0] + 7, var30[1] + 5, SccGui.ACCENT, false);
            }
         }

         StarFx.flat(var1);
         SccGui.arrow(var1, var27[0] - 18, var27[1] + 8, 12, -5984574);
         String var29 = Component.translatable("scc.logic.route.output").getString();
         var1.drawString(LogicEditorScreen.this.font, var29, var27[0] + 18 - LogicEditorScreen.this.font.width(var29), var3 + 30, -5984574, false);
         SccGui.inset(var1, var27[0], var27[1], 18, 18);
         StarFx.frame(var1, var27[0], var27[1], 18, 18, 15909198);
         ItemStack var31 = var2.item().display().copy();
         var31.setCount(var2.count());
         var1.renderItem(var31, var27[0] + 1, var27[1] + 1);
         var1.renderItemDecorations(LogicEditorScreen.this.font, var31, var27[0] + 1, var27[1] + 1);
         StarFx.flat(var1);
         if (var4 >= var27[0] && var4 < var27[0] + 18 && var5 >= var27[1] && var5 < var27[1] + 18) {
            var16 = List.of(var2.item().display().getHoverName(), Component.translatable("scc.logic.route.slot.tip").withStyle(ChatFormatting.DARK_GRAY));
         }

         int var33 = var3 + 64;
         var33 += SccGui.wrapped(
            var1,
            LogicEditorScreen.this.font,
            Component.translatable("scc.logic.route.own.hint"),
            var25,
            var33,
            this.x + this.w - 8 - var25,
            Math.max(1, (this.y + this.h - 20 - var33) / 10),
            SccGui.MUTED
         );
         boolean var35 = LogicEditorScreen.this.netCategories().contains(var9);
         SccGui.clipped(
            var1,
            LogicEditorScreen.this.font,
            Component.translatable(var35 ? "scc.logic.route.runs" : "scc.logic.route.noruns").getString(),
            var25,
            this.y + this.h - 16,
            this.x + this.w - 8 - var25,
            var35 ? -8660849 : -1019528
         );
         return var16;
      }

      boolean click(double var1, double var3, int var5) {
         for (SccButton var7 : List.copyOf(this.buttons)) {
            if (var7.click(var1, var3)) {
               return true;
            }
         }

         if (!(var1 < this.x) && !(var1 >= this.x + this.w) && !(var3 < this.y) && !(var3 >= this.y + this.h)) {
            List var20 = this.entries();
            int var21 = this.chainY();
            if (var1 >= this.x + 7 && var1 < this.x + this.w - 7 && var3 >= var21 && var3 < var21 + 52) {
               int var22 = (int)Math.floor((var1 - this.chainX()) / 84.0);
               if (var22 <= 0) {
                  if (this.sel != -1 && this.start() != null) {
                     this.select(-1);
                  } else {
                     this.pickStart();
                  }
               } else if (var22 >= 1 + 2 * var20.size()) {
                  if (this.start() != null) {
                     this.select(var20.size());
                  }
               } else {
                  this.select((var22 - 1) / 2);
               }

               return true;
            } else {
               int var8 = this.detailY();
               if (this.sel == -1) {
                  return true;
               }

               if (this.sel != var20.size()) {
                  LogicPlan.RouteEntry var23 = (LogicPlan.RouteEntry)var20.get(this.sel);
                  if (!this.ownView) {
                     SccRecipe var25 = this.recipeAt(this.choicesFor(this.sel), var8 + 16, var1, var3);
                     if (var25 != null) {
                        ArrayList var27 = new ArrayList(var20);
                        var27.set(this.sel, new LogicPlan.RouteEntry(var25.output(), var25.id(), null, 0, List.of(), List.of()));
                        this.setEntries(var27);
                     }

                     return true;
                  } else {
                     if (this.catSearch.isMouseOver(var1, var3)) {
                        this.focusBox(this.catSearch, var1, var3, var5);
                        return true;
                     }

                     this.catSearch.setFocused(false);
                     int var24 = this.x + 8;
                     int var26 = this.w / 2 - 16;
                     int var12 = var8 + 46;
                     int var13 = this.y + this.h - 6 - var12;
                     if (var1 >= var24 && var1 < var24 + var26 && var3 >= var12 && var3 < var12 + var13) {
                        List var28 = this.categories();
                        int var29 = Math.max(1, (var26 - 2) / 18);
                        int var30 = (int)((var1 - var24 - 1.0) / 18.0);
                        int var31 = (int)((var3 - var12 - 1.0) / 18.0) + this.catScroll;
                        int var32 = var31 * var29 + var30;
                        if (var30 < var29 && var32 >= 0 && var32 < var28.size()) {
                           this.replaceOwn(var23, var23.item(), (String)var28.get(var32), var23.count(), var23.inputs(), var23.counts());
                        }

                        return true;
                     } else {
                        int[] var14 = this.outputSlot(var8);
                        if (var1 >= var14[0] && var1 < var14[0] + 18 && var3 >= var14[1] && var3 < var14[1] + 18) {
                           LogicEditorScreen.this.picking = true;
                           LogicEditorScreen.this.minecraft.setScreen(new ItemPickerScreen(LogicEditorScreen.this, var1x -> {
                              LogicPlan.RouteEntry var2 = this.entries().size() > this.sel && this.sel >= 0 ? this.entries().get(this.sel) : null;
                              if (var2 != null && var2.own()) {
                                 this.replaceOwn(var2, var1x, var2.category(), var2.count(), var2.inputs(), var2.counts());
                              }
                           }));
                           return true;
                        }

                        for (int var15 = 0; var15 < 9; var15++) {
                           int[] var16 = this.inputSlot(var15, var8);
                           if (var16[0] + 18 > var14[0] - 22) {
                              break;
                           }

                           if (var1 >= var16[0] && var1 < var16[0] + 18 && var3 >= var16[1] && var3 < var16[1] + 18) {
                              ArrayList var17 = new ArrayList<>(var23.inputs());
                              ArrayList var18 = new ArrayList<>(var23.counts());
                              if (var5 == 1) {
                                 if (var15 < var17.size()) {
                                    var17.remove(var15);
                                    var18.remove(var15);
                                    this.replaceOwn(var23, var23.item(), var23.category(), var23.count(), var17, var18);
                                 }

                                 return true;
                              }

                              if (var15 > var17.size()) {
                                 return true;
                              }

                              int var19 = var15;
                              LogicEditorScreen.this.picking = true;
                              LogicEditorScreen.this.minecraft.setScreen(new ItemPickerScreen(LogicEditorScreen.this, var2 -> {
                                 LogicPlan.RouteEntry var3x = this.entries().size() > this.sel && this.sel >= 0 ? this.entries().get(this.sel) : null;
                                 if (var3x != null && var3x.own()) {
                                    ArrayList var4 = new ArrayList<>(var3x.inputs());
                                    ArrayList var5x = new ArrayList<>(var3x.counts());
                                    if (var19 < var4.size()) {
                                       var4.set(var19, var2);
                                    } else {
                                       var4.add(var2);
                                       var5x.add(1);
                                    }

                                    this.replaceOwn(var3x, var3x.item(), var3x.category(), var3x.count(), var4, var5x);
                                 }
                              }));
                              return true;
                           }
                        }

                        return true;
                     }
                  }
               } else {
                  if (this.search.isMouseOver(var1, var3)) {
                     this.focusBox(this.search, var1, var3, var5);
                     return true;
                  }

                  this.search.setFocused(false);
                  StackKey var9 = this.before(var20.size());
                  if (var9 != null && var20.size() < 16) {
                     SccRecipe var10 = this.recipeAt(this.addChoices(var9), var8 + 16, var1, var3);
                     if (var10 != null) {
                        ArrayList var11 = new ArrayList(var20);
                        var11.add(new LogicPlan.RouteEntry(var10.output(), var10.id(), null, 0, List.of(), List.of()));
                        this.setEntries(var11);
                        this.search.setValue("");
                        this.select(var11.size());
                        this.chainScroll = Integer.MAX_VALUE;
                     }

                     return true;
                  } else {
                     return true;
                  }
               }
            }
         } else {
            LogicEditorScreen.this.route = null;
            return true;
         }
      }

      private void focusBox(EditBox var1, double var2, double var4, int var6) {
         LogicEditorScreen.this.setFocused(var1);
         var1.setFocused(true);
         var1.mouseClicked(var2, var4, var6);
      }

      @Nullable
      private SccRecipe recipeAt(List<SccRecipe> var1, int var2, double var3, double var5) {
         if (!(var3 < this.x + 6) && !(var3 >= this.x + this.w - 6) && !(var5 < var2 + 1)) {
            int var7 = (int)((var5 - var2 - 1.0) / 24.0) + this.listScroll;
            int var8 = Math.max(1, (this.y + this.h - 6 - var2 - 2) / 24);
            if (var7 - this.listScroll >= var8) {
               return null;
            } else {
               return var7 >= 0 && var7 < var1.size() ? (SccRecipe)var1.get(var7) : null;
            }
         } else {
            return null;
         }
      }

      private void replaceOwn(LogicPlan.RouteEntry var1, StackKey var2, String var3, int var4, List<StackKey> var5, List<Integer> var6) {
         ArrayList var7 = new ArrayList<>(this.entries());
         if (this.sel >= 0 && this.sel < var7.size()) {
            var7.set(this.sel, new LogicPlan.RouteEntry(var2, null, var3, Math.max(1, Math.min(4096, var4)), List.copyOf(var5), List.copyOf(var6)));
            this.setEntries(var7);
         }
      }

      boolean scroll(double var1, double var3, double var5) {
         int var7 = (int)Math.signum(var5);
         int var8 = this.chainY();
         if (var3 >= var8 && var3 < var8 + 52) {
            this.chainScroll -= var7 * 84;
            return true;
         }

         List var9 = this.entries();
         if (this.sel < 0) {
            return true;
         }

         if (this.sel < var9.size() && this.ownView) {
            LogicPlan.RouteEntry var10 = (LogicPlan.RouteEntry)var9.get(this.sel);
            int var11 = this.detailY();
            int var12 = Screen.hasShiftDown() ? 8 : 1;

            for (int var13 = 0; var13 < var10.inputs().size(); var13++) {
               int[] var14 = this.inputSlot(var13, var11);
               if (var1 >= var14[0] && var1 < var14[0] + 18 && var3 >= var14[1] && var3 < var14[1] + 18) {
                  ArrayList var15 = new ArrayList<>(var10.counts());
                  var15.set(var13, Math.max(1, Math.min(4096, (Integer)var15.get(var13) + var7 * var12)));
                  this.replaceOwn(var10, var10.item(), var10.category(), var10.count(), var10.inputs(), var15);
                  return true;
               }
            }

            int[] var16 = this.outputSlot(var11);
            if (var1 >= var16[0] && var1 < var16[0] + 18 && var3 >= var16[1] && var3 < var16[1] + 18) {
               this.replaceOwn(var10, var10.item(), var10.category(), var10.count() + var7 * var12, var10.inputs(), var10.counts());
               return true;
            }

            if (var1 < this.x + this.w / 2) {
               this.catScroll -= var7;
            }

            return true;
         } else {
            this.listScroll -= var7;
            return true;
         }
      }

      boolean drag(double var1, double var3, double var5, double var7) {
         return true;
      }

      boolean release(double var1, double var3) {
         return true;
      }

      @Nullable
      private EditBox focused() {
         if (this.search.isFocused()) {
            return this.search;
         } else {
            return this.catSearch.isFocused() ? this.catSearch : null;
         }
      }

      boolean key(int var1, int var2, int var3) {
         EditBox var4 = this.focused();
         return var4 == null ? false : var4.keyPressed(var1, var2, var3) || var4.canConsumeInput();
      }

      boolean typed(char var1, int var2) {
         EditBox var3 = this.focused();
         if (var3 != null) {
            boolean var4 = var3.charTyped(var1, var2);
            this.listScroll = 0;
            this.catScroll = 0;
            return var4;
         } else {
            return false;
         }
      }
   }

   private record Tip(int x, int y, int w, int h, List<Component> lines) {
      boolean over(double var1, double var3) {
         return var1 >= this.x && var1 < this.x + this.w && var3 >= this.y && var3 < this.y + this.h;
      }
   }
}
