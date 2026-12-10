package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.Ae2Book;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.client.SccFonts;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.CraftOrders;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Amount/plan/confirm window of the storage terminal.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.OrderDialog}. Fabric
 * adaptations:</p>
 * <ul>
 *   <li>{@code AnalysisManager} lives in the port's {@code client} package and
 *       {@code SccFonts}/{@code RecipeViewers}/{@code Ae2Book}/{@code TradeBook}
 *       are the port's client classes.</li>
 *   <li>{@code SccConfig.reuseContainers} is not carried by the port's
 *       {@code SccConfig} yet, so the reuse preference is the session flag of
 *       {@link OrderClient} (the full config migration is a separate task).</li>
 *   <li>The AE2 "max" request ({@code Ae2MaxRequestPayload} and the
 *       {@code onAe2Max} answer) is omitted: neither payload nor handler is
 *       part of the port. "Max" falls back to the local simulation and the
 *       villager-trade path (original OrderDialog.java:134-137, 904-929).</li>
 * </ul>
 */
public final class OrderDialog {
   public static final int WIDTH = 230;
   public static final int HEIGHT = 156;
   private int height = 156;
   private int width = 230;
   private static final int[] PRESETS = new int[]{1, 8, 32, 64};
   private static final int COST_TOP = 128;
   private static final int TIER_ROW = 22;
   private int shift;
   private static final int COST_COLS = 11;
   private static final int COST_CELL = 18;
   private static final int COST_ROWS_MAX = 3;
   private int costScroll;
   private static final String POS_KEY = "order_dialog";
   private static final String SIZE_KEY = "order_dialog.size";
   private static final int HEADER_H = 15;
   private static final int GRIP = 9;
   private static final long DOUBLE_CLICK_MS = 300L;
   private int openCenterX;
   private int openCenterY;
   private int laidOutW = -1;
   private int laidOutH = -1;
   private boolean moving;
   private double grabX;
   private double grabY;
   private boolean sizing;
   private double sizeFromX;
   private double sizeFromY;
   private int sizeFromW;
   private int sizeFromH;
   private long lastHeaderClick;
   @Nullable
   private StackKey item;
   private String amount = "1";
   private boolean focused = true;
   private boolean pristine = true;
   private int x;
   private int y;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<OrderDialog.Line> missing = new ArrayList<>();
   @Nullable
   private IntConsumer onConfirm;
   @Nullable
   private Supplier<Map<StackKey, Long>> stock;
   private static final long PREVIEW_DELAY = 250L;
   @Nullable
   private OrderPreview.Info preview;
   private long previewFor = -1L;
   private long previewPending = -1L;
   private long previewSince;
   @Nullable
   private BlockPos terminalPos;
   private static final long SLICE_NANOS = 8_000_000L;
   @Nullable
   private SimTask<OrderDialog.Planned> planning;
   private long planningFor = -1L;
   @Nullable
   private StackKey planningItem;
   private long planningSince;
   @Nullable
   private OrderDialog.Planned planned;
   private boolean confirmWhenReady;
   private boolean pickPending;
   @Nullable
   private SimTask<OrderDialog.MaxAnswer> maxing;
   private final CraftTreePanel tree = new CraftTreePanel();
   private final List<StackKey> variants = new ArrayList<>();
   @Nullable
   private StackKey confirmed;
   private boolean allowVariants = true;
   private boolean reuseRow;
   private Map<StackKey, Long> reuseSaved = Map.of();
   private List<StackKey> reuseNames = List.of();
   private static final int REUSE_ROW = 18;
   private final StackKey[] tiers = new StackKey[SccTier.values().length];
   private final boolean[] tierExists = new boolean[SccTier.values().length];
   @Nullable
   private TierFamilies.Family family;
   private static final int PRESET_Y = 30;
   private static final int AMOUNT_Y = 72;
   private static final int MAX_AMOUNT = 1_000_000;
   private static final int MAX_SUBSTANCE = 1_000_000_000;
   private static final int[] SUBSTANCE_PRESETS = new int[]{250, 1000, 4000, 16000};
   private static final int MAX_EXPR = 24;
   @Nullable
   private OrderDialog.Planned confirmedPlan;
   private int missingTop;
   private final Map<OrderDialog.Line, IngredientChoices.Choice> choiceLines = new IdentityHashMap<>();
   private final IngredientChoiceMenu choiceMenu = new IngredientChoiceMenu();
   private double mouseX;
   private double mouseY;
   private static final int REASON_INDENT = 14;
   private static final int MISSING_MAX = 6;
   private CraftSim.Result previewGap;
   private List<OrderPreview.Cost> gapCosts = List.of();

   public boolean treeOpen() {
      return this.tree.isOpen();
   }

   public int treeLeft() {
      return this.tree.left();
   }

   public int treeTop() {
      return this.tree.top();
   }

   public int left() {
      return this.x;
   }

   public int top() {
      return this.y;
   }

   public int heightNow() {
      return this.height;
   }

   public int widthNow() {
      return this.width;
   }

   public boolean isOpen() {
      return this.item != null;
   }

   public void open(StackKey item, int centerX, int centerY, Supplier<Map<StackKey, Long>> stock, IntConsumer onConfirm) {
      this.open(item, centerX, centerY, stock, onConfirm, null);
   }

   public void open(StackKey item, int centerX, int centerY, Supplier<Map<StackKey, Long>> stock, IntConsumer onConfirm, @Nullable BlockPos terminal) {
      this.open(item, centerX, centerY, stock, onConfirm, terminal, true);
   }

   public void open(StackKey item, int centerX, int centerY, Supplier<Map<StackKey, Long>> stock, IntConsumer onConfirm, @Nullable BlockPos terminal, boolean allowVariants) {
      this.allowVariants = allowVariants;
      this.confirmed = null;
      this.terminalPos = terminal;
      this.preview = null;
      this.previewFor = -1L;
      this.previewPending = -1L;
      this.item = item;
      this.amount = SubstanceItem.is(item) ? "1000" : "1";
      this.focused = true;
      this.pristine = true;
      this.onConfirm = onConfirm;
      this.stock = stock;
      this.missing.clear();
      this.findTiers();
      this.height = 156 + this.shift;
      this.costScroll = 0;
      this.reuseRow = false;
      this.reuseSaved = Map.of();
      this.reuseNames = List.of();
      this.openCenterX = centerX;
      this.openCenterY = centerY;
      this.moving = false;
      this.sizing = false;
      this.updateWidth();
      this.height = Math.max(this.height, userHeight());
      this.cancelTasks();
      this.planned = null;
      this.confirmWhenReady = false;
      this.findVariants();
      this.pickPending = this.mayPickVariant();
      this.previewPending = 1L;
      this.previewSince = 0L;
      this.buildButtons();
   }

   @Nullable
   public StackKey confirmedItem() {
      return this.confirmed;
   }

   private static int amountX() {
      int label = Minecraft.getInstance().font.width(Component.translatable("scc.gui.order.amount").getString());
      return Math.max(52, 8 + label + 6);
   }

   private void findVariants() {
      this.variants.clear();
      if (this.allowVariants) {
         if (!SubstanceItem.is(this.item)) {
            RecipeBook book = AnalysisManager.get().book();
            if (book != null && this.item != null) {
               for (StackKey variant : book.craftableItems()) {
                  if (variant.item() == this.item.item()) {
                     this.variants.add(variant);
                  }
               }

               if (!this.variants.contains(this.item)) {
                  this.variants.add(this.item);
               }

               if (this.variants.size() < 2) {
                  this.variants.clear();
               } else {
                  this.variants.sort(Comparator.comparing(RecipeUtil::nameOf));
               }
            }
         }
      }
   }

   private boolean mayPickVariant() {
      if (this.variants.isEmpty() || this.stock == null || this.item == null) {
         return false;
      } else {
         return !this.item.plain() && !this.item.onlyModData() ? false : this.stock.get().getOrDefault(this.item, 0L) <= 0L;
      }
   }

   private static StackKey pickBuildable(StackKey item, List<StackKey> variants, Map<StackKey, Long> stock) {
      try {
         if (CraftSim.quickOk(item, stock, 20L)) {
            return item;
         }

         int tries = 0;

         for (StackKey variant : variants) {
            if (!variant.equals(item) && variant.onlyModData()) {
               if (tries++ >= 24) {
                  break;
               }

               if (CraftSim.quickOk(variant, stock, 12L)) {
                  return variant;
               }
            }
         }
      } catch (Throwable failure) {
         // The original ignored probe failures and kept the requested item.
      }

      return item;
   }

   private static OrderDialog.Planned computePlan(StackKey item, long amount, Map<StackKey, Long> stock, List<StackKey> variants, boolean pick, boolean reuse) {
      return CraftSim.withReuse(reuse, () -> computePlanWith(item, amount, stock, variants, pick, reuse));
   }

   private static OrderDialog.Planned computePlanWith(StackKey item, long amount, Map<StackKey, Long> stock, List<StackKey> variants, boolean pick, boolean reuse) {
      StackKey chosen = pick ? pickBuildable(item, variants, stock) : item;
      List<CraftStep> steps = null;
      CraftSim.Result checked = null;

      try {
         steps = Ae2Book.plan(chosen, amount);
         if (steps == null || steps.isEmpty()) {
            checked = CraftSim.check(chosen, amount, stock);
            steps = checked.isOk() && !checked.steps().isEmpty() && checked.steps().size() <= 512 ? checked.steps() : null;
         }

         if (steps == null || steps.isEmpty()) {
            steps = TradeBook.plan(chosen, (int)Math.max(1L, Math.min(CraftOrders.limit(chosen), amount)), stock);
         }
      } catch (Throwable failure) {
         steps = null;
      }

      if (steps != null && steps.isEmpty()) {
         steps = null;
      }

      List<OrderPreview.Cost> gapCosts = List.of();
      if (steps == null) {
         try {
            if (checked == null) {
               checked = CraftSim.check(chosen, amount, stock);
            }

            gapCosts = OrderPreview.gapOf(checked, stock);
         } catch (Throwable failure) {
            gapCosts = List.of();
         }
      }

      List<String> why = List.of();
      if (steps != null && SccLog.on()) {
         try {
            why = CraftSim.whyRecipe(chosen, stock);
         } catch (Throwable failure) {
            why = List.of();
         }
      }

      Map<StackKey, Long> containers;
      try {
         containers = CraftSim.returningContainers(steps != null ? steps : (checked != null ? checked.steps() : null));
      } catch (Throwable failure) {
         containers = Map.of();
      }

      return new OrderDialog.Planned(chosen, amount, stock, steps, checked, gapCosts, why, reuse, containers);
   }

   @Nullable
   private OrderDialog.Planned plannedFor(@Nullable StackKey item, long amount) {
      OrderDialog.Planned current = this.planned;
      if (current == null || item == null || current.item() != item || current.amount() != amount) {
         return null;
      } else {
         return current.reuse() != reuseWanted() ? null : current;
      }
   }

   private void startPlanning(long amount) {
      if (this.item != null && this.stock != null) {
         this.cancelTasks();
         Map<StackKey, Long> snapshot = this.stock.get();
         StackKey wanted = this.item;
         List<StackKey> options = List.copyOf(this.variants);
         boolean pick = this.pickPending;
         boolean reuse = reuseWanted();
         this.planningFor = amount;
         this.planningItem = wanted;
         this.planningSince = System.currentTimeMillis();
         this.planning = new SimTask<>(amount + "x " + RecipeUtil.nameOf(wanted), () -> computePlan(wanted, amount, snapshot, options, pick, reuse));
      }
   }

   private void cancelTasks() {
      if (this.planning != null) {
         this.planning.cancel();
      }

      this.planning = null;
      this.planningFor = -1L;
      this.planningItem = null;
      if (this.maxing != null) {
         this.maxing.cancel();
      }

      this.maxing = null;
   }

   private void pumpTasks() {
      if (this.maxing != null) {
         SimTask<OrderDialog.MaxAnswer> task = this.maxing;
         if (task.step(SLICE_NANOS)) {
            this.maxing = null;
            OrderDialog.MaxAnswer answer = task.result();
            SccLog.info(
                    "order",
                    task.label()
                            + ": "
                            + (answer == null ? "interrupted" : String.valueOf(answer.max()))
                            + " ("
                            + task.busyMillis()
                            + " ms computing, spread over "
                            + task.slices()
                            + " frames)"
            );
            if (answer != null) {
               this.applyMax(answer);
            }
         }
      } else if (this.planning != null) {
         SimTask<OrderDialog.Planned> task = this.planning;
         if (task.step(SLICE_NANOS)) {
            this.planning = null;
            this.planningFor = -1L;
            this.planningItem = null;
            OrderDialog.Planned result = task.result();
            if (task.busyMillis() >= 100L) {
               SccLog.info(
                       "order",
                       "plan for "
                               + task.label()
                               + ": "
                               + task.busyMillis()
                               + " ms computing, spread over "
                               + task.slices()
                               + " frames"
                               + (task.isCancelled() ? " - interrupted" : "")
               );
            }

            if (task.isCancelled()) {
               this.previewFor = -1L;
               this.previewSince = 0L;
            } else if (result == null) {
               if (task.error() != null) {
                  SccLog.caught("order", "plan in the order window", task.error());
               }

               this.confirmWhenReady = false;
               this.previewFor = this.parseAmount();
               this.preview = null;
               this.previewGap = null;
               this.gapCosts = List.of();
            } else {
               this.applyPlanned(result);
               if (this.confirmWhenReady) {
                  this.confirmWhenReady = false;
                  this.confirm(true);
               }
            }
         }
      }
   }

   private void applyPlanned(OrderDialog.Planned plan) {
      if (this.pickPending && plan.item() != this.item && this.variants.contains(plan.item())) {
         this.item = plan.item();
         this.buildButtons();
      }

      this.pickPending = false;
      if (plan.item() == this.item) {
         this.planned = plan;
         this.previewFor = plan.amount();
         this.preview = OrderPreview.fromSteps(plan.steps(), plan.stock(), this.terminalPos);
         this.previewGap = this.preview == null && plan.checked() != null ? CraftSim.reviewOf(plan.checked(), plan.stock()) : null;
         this.gapCosts = this.preview != null ? List.of() : plan.gapCosts();
         this.costScroll = 0;
         boolean hasReuse = !plan.containers().isEmpty();
         this.reuseSaved = plan.checked() == null ? Map.of() : plan.checked().reused();
         this.reuseNames = plan.containers().keySet().stream().toList();
         if (hasReuse != this.reuseRow) {
            this.reuseRow = hasReuse;
            this.height = -1;
         }

         this.fitHeight();
         if (this.reuseRow) {
            this.buildButtons();
         }
      }
   }

   private static boolean reuseWanted() {
      return OrderClient.reuseWanted();
   }

   private void toggleReuse() {
      OrderClient.reuseWanted(!reuseWanted());
      SccLog.info("order", "reuse returning containers: " + reuseWanted());
      this.planned = null;
      if (this.stock != null && this.parseAmount() > 0L) {
         this.previewFor = -1L;
         this.previewPending = this.parseAmount();
         this.previewSince = 0L;
         this.startPlanning(this.parseAmount());
      }

      this.buildButtons();
   }

   private int costTop() {
      return 128 + this.shift + (this.reuseRow ? 18 : 0);
   }

   private String reuseLabel() {
      String names;
      if (this.reuseNames.isEmpty()) {
         names = Component.translatable("scc.gui.order.reuse.containers").getString();
      } else {
         names = this.reuseNames.get(0).display().getHoverName().getString();
         if (this.reuseNames.size() > 1) {
            names = names + " +" + (this.reuseNames.size() - 1);
         }
      }

      String label = Component.translatable("scc.gui.order.reuse", names).getString();
      long saved = 0L;

      for (long value : this.reuseSaved.values()) {
         saved += value;
      }

      if (reuseWanted() && saved > 0L) {
         label = label + "  " + Component.translatable("scc.gui.order.reuse.saves", SccGui.num(saved)).getString();
      }

      return label;
   }

   private void findTiers() {
      Arrays.fill(this.tiers, null);
      Arrays.fill(this.tierExists, false);
      this.family = this.allowVariants ? TierFamilies.of(this.item) : null;
      this.shift = 0;
      if (this.family != null) {
         RecipeBook book = AnalysisManager.get().book();
         Set<StackKey> craftable = book == null ? Set.of() : book.craftableItems();

         for (int index = 0; index < this.tiers.length; index++) {
            StackKey key = this.family.keys()[index];
            if (key != null) {
               this.tierExists[index] = true;
               if (craftable.contains(key) || key.equals(this.item)) {
                  this.tiers[index] = key;
               }
            }
         }

         this.shift = 22;
      }
   }

   public void selectRememberedTier() {
      if (this.family != null) {
         int tier = TierFamilies.remembered(this.family);
         if (tier >= 0 && tier < this.tiers.length && this.tiers[tier] != null && !this.tiers[tier].equals(this.item)) {
            this.selectTier(tier);
         }
      }
   }

   private void selectTier(int tier) {
      if (this.family != null && tier >= 0 && tier < this.tiers.length && this.tiers[tier] != null) {
         TierFamilies.remember(this.family, tier);
         if (!this.tiers[tier].equals(this.item)) {
            this.item = this.tiers[tier];
            this.findVariants();
            this.cancelTasks();
            this.pickPending = false;
            this.confirmWhenReady = false;
            this.planned = null;
            this.preview = null;
            this.previewGap = null;
            this.gapCosts = List.of();
            this.previewFor = -1L;
            this.previewPending = 1L;
            this.previewSince = 0L;
            this.missing.clear();
            this.costScroll = 0;
            this.fitHeight();
            this.buildButtons();
         }
      }
   }

   private int tierX(int tier) {
      return this.x + 8 + font().width(Component.translatable("scc.gui.order.tier").getString()) + 6 + tier * 21;
   }

   private int tierY() {
      return this.y + 34;
   }

   private static Font font() {
      return SccFonts.font();
   }

   private int tierAt(double mouseX, double mouseY) {
      if (this.family != null && this.missing.isEmpty()) {
         for (int index = 0; index < this.tiers.length; index++) {
            if (this.tierExists[index]) {
               int left = this.tierX(index);
               if (mouseX >= left && mouseX < left + 18 && mouseY >= this.tierY() && mouseY < this.tierY() + 18) {
                  return index;
               }
            }
         }

         return -1;
      } else {
         return -1;
      }
   }

   private void renderTiers(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      if (this.family != null) {
         graphics.drawString(font, Component.translatable("scc.gui.order.tier").getString(), this.x + 8, this.tierY() + 5, SccGui.MUTED, false);
         int current = TierFamilies.tierOf(this.item);

         for (int index = 0; index < this.tiers.length; index++) {
            if (this.tierExists[index]) {
               int left = this.tierX(index);
               int top = this.tierY();
               SccGui.slot(graphics, left, top);
               boolean hovered = mouseX >= left && mouseX < left + 18 && mouseY >= top && mouseY < top + 18;
               if (this.tiers[index] == null) {
                  graphics.setColor(1.0F, 1.0F, 1.0F, 0.35F);
                  graphics.renderItem(this.family.keys()[index].display(), left + 1, top + 1);
                  graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
               } else {
                  if (hovered) {
                     graphics.fill(left + 1, top + 1, left + 17, top + 17, SccGui.ROW_HOVER);
                  }

                  graphics.renderItem(this.tiers[index].display(), left + 1, top + 1);
               }

               if (index == current) {
                  SccGui.outline(graphics, left - 1, top - 1, 20, 20, 0xFF000000 | SccTier.values()[index].color());
               }
            }
         }
      }
   }

   private void renderTierTooltip(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      int tier = this.tierAt(mouseX, mouseY);
      if (tier >= 0 && this.family != null) {
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(this.family.keys()[tier].display().getHoverName());
         lines.add(
                 Component.translatable(this.tiers[tier] == null ? "scc.gui.order.tier.none" : "scc.gui.order.tier.tip")
                         .withStyle(this.tiers[tier] == null ? ChatFormatting.RED : ChatFormatting.GRAY)
         );
         SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
      }
   }

   private void switchVariant(int direction) {
      if (this.variants.size() >= 2 && this.item != null) {
         int index = this.variants.indexOf(this.item);
         this.item = this.variants.get(Math.floorMod(index + direction, this.variants.size()));
         this.cancelTasks();
         this.pickPending = false;
         this.confirmWhenReady = false;
         this.preview = null;
         this.previewFor = -1L;
         this.previewPending = -1L;
         this.missing.clear();
         this.costScroll = 0;
         this.buildButtons();
      }
   }

   public void close() {
      this.cancelTasks();
      this.confirmWhenReady = false;
      this.planned = null;
      this.item = null;
      this.onConfirm = null;
      this.stock = null;
      this.missing.clear();
      this.buttons.clear();
      this.tree.close();
      this.choiceMenu.close();
      this.choiceLines.clear();
   }

   private void buildButtons() {
      this.placeOnScreen();
      this.buttons.clear();
      if (!this.missing.isEmpty()) {
         this.buttons
                 .add(
                         new SccButton(Component.translatable("scc.gui.order.back").getString(), this::backToAmount)
                                 .bounds(this.x + this.width - 66, this.y + this.height - 22, 58, 16)
                                 .icon("arrow_left")
                 );
      } else {
         int buttonWidth = 38;
         int gap = 3;
         int left = this.x + 8;

         for (int preset : this.presets()) {
            this.buttons
                    .add(
                            new SccButton(String.valueOf(preset), () -> this.setAmount(preset))
                                    .bounds(left, this.y + 30 + this.shift, buttonWidth, 12)
                                    .tooltip(Component.translatable("scc.gui.order.set.tip", preset).getString())
                    );
            int half = (buttonWidth - 1) / 2;
            this.buttons
                    .add(
                            new SccButton("+", () -> this.step(preset))
                                    .bounds(left, this.y + 30 + this.shift + 13, half, 12)
                                    .icon("plus")
                                    .tooltip(Component.translatable("scc.gui.order.add.tip", preset).getString())
                    );
            this.buttons
                    .add(
                            new SccButton("-", () -> this.step(-preset))
                                    .bounds(left + half + 1, this.y + 30 + this.shift + 13, buttonWidth - half - 1, 12)
                                    .icon("minus")
                                    .tooltip(Component.translatable("scc.gui.order.sub.tip", preset).getString())
                    );
            left += buttonWidth + gap;
         }

         this.buttons
                 .add(
                         new SccButton(Component.translatable("scc.gui.order.max").getString(), this::useMax)
                                 .bounds(left, this.y + 30 + this.shift, this.width - 8 - (left - this.x), 25)
                                 .tooltip(Component.translatable("scc.gui.order.max.tip").getString())
                 );
         this.buttons
                 .add(
                         new SccButton(Component.translatable("scc.gui.order.confirm").getString(), this::confirm)
                                 .bounds(this.x + 8, this.y + this.height - 22, 96, 16)
                                 .icon("check")
                 );
         this.buttons
                 .add(
                         new SccButton(Component.translatable("scc.gui.order.cancel").getString(), this::close)
                                 .bounds(this.x + 108, this.y + this.height - 22, 60, 16)
                                 .icon("close")
                 );
         if (this.variants.size() > 1) {
            String tip = Component.translatable("scc.gui.order.variant.tip", this.variants.indexOf(this.item) + 1, this.variants.size())
                    .getString();
            this.buttons
                    .add(new SccButton("<", () -> this.switchVariant(-1)).bounds(this.x + this.width - 38, this.y + 16, 14, 14).icon("arrow_left").tooltip(tip));
            this.buttons
                    .add(new SccButton(">", () -> this.switchVariant(1)).bounds(this.x + this.width - 22, this.y + 16, 14, 14).icon("arrow_right").tooltip(tip));
         }

         if (this.reuseRow) {
            SccButton reuse = new SccButton(this.reuseLabel(), this::toggleReuse)
                    .bounds(this.x + 8, this.y + 128 + this.shift - 1, this.width - 16, 14)
                    .icon(reuseWanted() ? "check" : "close")
                    .tooltip(Component.translatable(reuseWanted() ? "scc.gui.order.reuse.tip.on" : "scc.gui.order.reuse.tip.off").getString());
            reuse.toggled(reuseWanted());
            this.buttons.add(reuse);
         }

         SccButton tree = new SccButton("", this::showTree)
                 .bounds(this.x + this.width - 58, this.y + this.height - 22, 50, 16)
                 .tooltip(Component.translatable("scc.gui.order.tree.tip").getString());
         tree.glyph("list");
         this.buttons.add(tree);
      }
   }

   private void showTree() {
      if (this.item != null) {
         CraftTree.Node root = this.planTree();
         String note = null;
         if (root == null) {
            root = this.wishTree();
            if (root != null) {
               note = Component.translatable("scc.gui.tree.wish").getString();
            }
         }

         if (root == null) {
            this.missing.clear();
            this.missing.add(new OrderDialog.Line(this.item, Component.translatable("scc.gui.order.tree.none").withStyle(ChatFormatting.RED), false));
            this.buildButtons();
         } else {
            this.tree.onChanged(this::replan);
            this.tree.stock(this.stock);
            this.tree.open(root, this.x + this.width / 2, this.y + this.height / 2);
            this.tree.note(note);
         }
      }
   }

   @Nullable
   private CraftTree.Node planTree() {
      Map<StackKey, Long> snapshot = this.stock == null ? Map.of() : this.stock.get();
      OrderDialog.Planned current = this.plannedFor(this.item, this.parseAmount());
      if (current != null && current.usableWith(snapshot)) {
         return CraftTree.build(this.item, this.parseAmount(), current.steps(), snapshot);
      }

      List<CraftStep> steps;
      try {
         steps = Ae2Book.plan(this.item, this.parseAmount());
         if (steps == null || steps.isEmpty()) {
            steps = CraftSim.plan(this.item, this.parseAmount(), snapshot);
         }

         if (steps == null || steps.isEmpty()) {
            steps = TradeBook.plan(this.item, (int)Math.max(1L, Math.min(this.maxAmount(), this.parseAmount())), snapshot);
         }
      } catch (Throwable failure) {
         steps = null;
      }

      return CraftTree.build(this.item, this.parseAmount(), steps, snapshot);
   }

   @Nullable
   private CraftTree.Node wishTree() {
      try {
         HashSet<String> blocked = new HashSet<>();
         List<CraftStep> steps = CraftSim.wishPlan(this.item, this.parseAmount(), blocked, this.stock == null ? null : this.stock.get());
         return CraftTree.build(this.item, Math.max(1L, this.parseAmount()), steps, this.stock == null ? Map.of() : this.stock.get(), blocked);
      } catch (Throwable failure) {
         return null;
      }
   }

   private void replan() {
      if (this.item != null) {
         CraftSim.invalidate();
         CraftTree.Node root = this.planTree();
         if (root != null) {
            this.tree.note(null);
         } else {
            root = this.wishTree();
            this.tree.note(Component.translatable("scc.gui.tree.wish").getString());
         }

         if (root != null) {
            this.tree.replace(root);
         }

         this.planned = null;
         if (this.stock != null && this.parseAmount() > 0L) {
            this.previewFor = -1L;
            this.previewPending = this.parseAmount();
            this.previewSince = 0L;
            this.startPlanning(this.parseAmount());
         }
      }
   }

   public void presetAmount(long amount) {
      if (this.item != null && amount > 0L) {
         this.amount = String.valueOf(Math.max(1L, Math.min(this.maxAmount(), amount)));
         this.pristine = false;
         this.planned = null;
         this.previewFor = -1L;
         this.previewPending = this.parseAmount();
         this.previewSince = 0L;
      }
   }

   private void setAmount(int amount) {
      this.amount = String.valueOf(Math.max(1, Math.min(this.maxAmount(), amount)));
      this.pristine = false;
   }

   private void step(int delta) {
      long current = this.parseAmount();
      boolean fromOne = this.pristine && delta > 1 && current == 1L && !SubstanceItem.is(this.item);
      this.amount = String.valueOf(Math.max(1L, Math.min(this.maxAmount(), fromOne ? delta : current + delta)));
      this.pristine = false;
   }

   private long parseAmount() {
      long value = AmountMath.eval(this.amount);
      if (value == Long.MIN_VALUE) {
         return 0L;
      } else {
         return AmountMath.isExpression(this.amount) ? Math.max(1L, Math.min(this.maxAmount(), value)) : Math.max(0L, Math.min(this.maxAmount(), value));
      }
   }

   private int maxAmount() {
      return SubstanceItem.is(this.item) ? MAX_SUBSTANCE : MAX_AMOUNT;
   }

   private int[] presets() {
      return SubstanceItem.is(this.item) ? SUBSTANCE_PRESETS : PRESETS;
   }

   private void useMax() {
      if (this.item != null && this.stock != null) {
         /*
          * O original pedia o máximo ao AE2 (Ae2MaxRequestPayload) e recebia a
          * resposta em OrderDialog.onAe2Max. Nem o payload nem o handler fazem
          * parte do port (original OrderDialog.java:921-931), então resta o
          * caminho local/troca abaixo.
          */
         VillagerTrades.Offer offer = TradeBook.offerFor(this.item);
         if (offer == null) {
            this.cancelTasks();
            this.confirmWhenReady = false;
            StackKey wanted = this.item;
            Map<StackKey, Long> snapshot = this.stock.get();
            long cap = this.maxAmount();
            this.maxing = new SimTask<>("max of " + RecipeUtil.nameOf(wanted), () -> {
               long max = CraftSim.maxCraftable(wanted, snapshot, cap);
               return new OrderDialog.MaxAnswer(max, max > 0L ? null : CraftSim.review(wanted, 1L, snapshot));
            });
         } else {
            long affordable = TradeBook.affordable(
                    this.item,
                    payableFor(offer.costA(), 1, this.stock.get()),
                    offer.costB() != null && offer.countB() > 0 ? payableFor(offer.costB(), 1, this.stock.get()) : Long.MAX_VALUE
            );
            if (affordable <= 0L) {
               this.missing.clear();
               this.missing
                       .add(
                               new OrderDialog.Line(
                                       offer.costA(),
                                       Component.translatable("scc.gui.order.cantpay", RecipeUtil.nameOf(offer.costA())).withStyle(ChatFormatting.RED),
                                       false
                               )
                       );
               this.fitMissing();
            } else {
               this.amount = String.valueOf(Math.max(1L, Math.min(this.maxAmount(), affordable)));
               this.pristine = true;
            }
         }
      }
   }

   private void applyMax(OrderDialog.MaxAnswer answer) {
      if (answer.max() <= 0L) {
         if (answer.probe() != null) {
            this.showMissing(answer.probe());
         }
      } else {
         this.amount = String.valueOf(answer.max());
         this.pristine = true;
      }
   }

   private static long payableFor(@Nullable StackKey item, int per, Map<StackKey, Long> stock) {
      if (item != null && per > 0) {
         long available = stock == null ? 0L : stock.getOrDefault(item, 0L);

         try {
            available = Math.max(available, CraftSim.maxCraftable(item, stock));
         } catch (Throwable failure) {
            // Keep the snapshot count when the simulation cannot answer.
         }

         return available / per;
      } else {
         return 1_000_000L;
      }
   }

   private void confirm() {
      this.confirm(false);
   }

   private void confirm(boolean force) {
      if (this.item != null) {
         if (this.amount.isBlank() || AmountMath.eval(this.amount) != Long.MIN_VALUE) {
            int count = (int)AmountMath.clamped(this.amount, 1L, this.maxAmount(), 1L);
            boolean trade = TradeBook.has(this.item);
            if (trade) {
               VillagerTrades.Offer offer = TradeBook.offerFor(this.item);
               if (offer != null && !offer.needsCycle() && offer.uses() <= 0) {
                  this.missing.clear();
                  this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.soldout").withStyle(ChatFormatting.RED), false));
                  this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.soldout.hint").withStyle(ChatFormatting.GRAY), true));
                  this.fitMissing();
                  return;
               }
            }

            boolean ae2 = Ae2Book.canCraft(this.item);
            OrderDialog.Planned plan = null;
            if (this.stock != null) {
               Map<StackKey, Long> snapshot = this.stock.get();
               plan = this.plannedFor(this.item, count);
               if (plan != null && !force && !plan.usableWith(snapshot)) {
                  plan = null;
               }

               if (plan == null) {
                  this.confirmWhenReady = true;
                  if (this.planning == null || this.planningFor != count || this.planningItem != this.item) {
                     this.previewPending = count;
                     this.previewSince = 0L;
                     this.startPlanning(count);
                  }

                  return;
               }

               if (!trade && !ae2 && plan.checked() != null) {
                  CraftSim.Result review = CraftSim.reviewOf(plan.checked(), snapshot);
                  if (!review.isOk()) {
                     this.showMissing(review);
                     return;
                  }
               }
            }

            IntConsumer callback = this.onConfirm;
            if (this.family != null) {
               TierFamilies.remember(this.family, TierFamilies.tierOf(this.item));
            }

            this.confirmed = this.item;
            this.confirmedPlan = plan;
            this.close();
            if (callback != null) {
               callback.accept(count);
            }
         }
      }
   }

   @Nullable
   public OrderClient.Planned confirmedPlan() {
      OrderDialog.Planned plan = this.confirmedPlan;
      return plan == null ? null : new OrderClient.Planned(plan.item(), plan.amount(), plan.steps(), plan.why());
   }

   private void showMissing(CraftSim.Result result) {
      Map<StackKey, Long> missing = result.missing();
      boolean truncated = result.truncated();
      boolean needsMachine = result.needsMachine();
      this.logRefusal(missing, truncated, needsMachine);
      this.missing.clear();
      List<Component> machineLines = needsMachine ? CraftSim.machineLines(result, 3) : List.of();
      if (!machineLines.isEmpty()) {
         for (Component line : machineLines) {
            this.missing.add(new OrderDialog.Line(null, line.copy().withStyle(ChatFormatting.RED), false));
         }

         this.missing
                 .add(
                         new OrderDialog.Line(
                                 null,
                                 Component.translatable(result.machines().containsValue("@crafter") ? "scc.gui.order.needs.crafter.hint" : "scc.gui.order.nomachine.hint")
                                         .withStyle(ChatFormatting.GRAY),
                                 true
                         )
                 );
         LinkedHashMap<StackKey, Long> rest = new LinkedHashMap<>(missing);
         rest.keySet().removeAll(result.machines().keySet());
         if (rest.isEmpty()) {
            this.fitMissing();
            return;
         }

         missing = rest;
      }

      if (truncated) {
         this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.toocomplex").withStyle(ChatFormatting.RED), false));
         this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.toocomplex.hint").withStyle(ChatFormatting.GRAY), true));
         this.fitMissing();
      } else {
         for (Component line : CraftSim.seedLines(result, 2)) {
            this.missing.add(new OrderDialog.Line(null, line.copy().withStyle(ChatFormatting.RED), false));
         }

         this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.missing.title").withStyle(ChatFormatting.RED), false));
         this.choiceLines.clear();
         List<CraftStep> wish = null;
         if (this.stock != null && this.item != null) {
            try {
               wish = CraftSim.wishPlan(this.item, Math.max(1L, this.parseAmount()), new HashSet<>(), this.stock.get());
            } catch (Throwable failure) {
               wish = null;
            }
         }

         int shown = 0;

         for (Entry<StackKey, Long> entry : missing.entrySet()) {
            if (shown++ >= 6) {
               this.missing
                       .add(
                               new OrderDialog.Line(
                                       null, Component.translatable("scc.gui.order.missing.more", missing.size() - 6).withStyle(ChatFormatting.DARK_GRAY), true
                               )
                       );
               break;
            }

            this.missing
                    .add(
                            new OrderDialog.Line(
                                    entry.getKey(),
                                    Component.literal(SccGui.num(entry.getValue()) + "x ")
                                            .append(entry.getKey().display().getHoverName())
                                            .withStyle(ChatFormatting.GRAY),
                                    false
                            )
                    );
            MissingReasons.Reason reason = this.stock == null
                    ? null
                    : MissingReasons.of(entry.getKey(), entry.getValue(), result.machines(), this.stock.get());
            if (reason != null) {
               Component text = reason.text();
               this.missing.add(new OrderDialog.Line(null, Component.literal("→ ").withStyle(text.getStyle()).append(text), true, reason.root()));
            }

            String chain = chainOf(entry.getKey());
            if (!chain.isEmpty()) {
               this.missing
                       .add(
                               new OrderDialog.Line(
                                       null, Component.translatable("scc.gui.order.missing.for", chain).withStyle(ChatFormatting.DARK_GRAY), true
                               )
                       );
            }

            IngredientChoices.Choice choice = this.stock != null && this.item != null
                    ? IngredientChoices.of(
                            entry.getKey(), entry.getValue(), this.item, Math.max(1L, this.parseAmount()), wish, this.terminalPos, this.stock.get()
                    )
                    : null;
            if (choice != null) {
               OrderDialog.Line line = new OrderDialog.Line(
                       null,
                       Component.translatable("scc.gui.choice.line", SccGui.num(choice.stocked())).withStyle(ChatFormatting.GOLD),
                       true,
                       entry.getKey()
               );
               this.missing.add(line);
               this.choiceLines.put(line, choice);
            }
         }

         if (missing.isEmpty()) {
            this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.missing.unknown").withStyle(ChatFormatting.GRAY), true));
         }

         if (this.pinsInvolved()) {
            this.missing.add(new OrderDialog.Line(null, Component.translatable("scc.gui.order.missing.pinned").withStyle(ChatFormatting.GOLD), true));
         }

         this.fitMissing();
      }
   }

   private boolean pinsInvolved() {
      try {
         CalcSettings settings = CalcSettings.get();
         AnalysisManager manager = AnalysisManager.get();
         if (manager.book() == null || manager.graph() == null) {
            return false;
         }

         CraftTree.Node root = this.wishTree();
         if (root == null) {
            return false;
         }

         ArrayDeque<CraftTree.Node> queue = new ArrayDeque<>();
         queue.add(root);
         int budget = 2000;

         while (!queue.isEmpty() && budget-- > 0) {
            CraftTree.Node node = queue.poll();
            queue.addAll(node.children());
            if (node.step() != null) {
               if (settings.recipeOverride(node.item()) != null) {
                  return true;
               }

               SccRecipe recipe = manager.book().byId(node.step().recipeId());
               if (recipe != null) {
                  for (ItemGraph.Child child : manager.graph().childrenOf(recipe)) {
                     if (settings.ingredientOverride(child.key()) != null) {
                        return true;
                     }
                  }
               }
            }
         }
      } catch (Throwable failure) {
         // The original treated an analysis failure as "no pins involved".
      }

      return false;
   }

   private void logRefusal(Map<StackKey, Long> missing, boolean truncated, boolean needsMachine) {
      if (this.item != null) {
         try {
            ArrayList<String> lines = new ArrayList<>();
            lines.add("wanted: " + this.amount + (needsMachine ? "   no matching machine" : "") + (truncated ? "   check was cut short" : ""));

            for (Entry<StackKey, Long> entry : missing.entrySet()) {
               lines.add("missing " + entry.getValue() + "x " + RecipeUtil.nameOf(entry.getKey()) + "   for " + chainOf(entry.getKey()));
            }

            if (this.stock != null) {
               Map<StackKey, Long> snapshot = this.stock.get();
               lines.add("---- full report ----");
               lines.addAll(CraftSim.diagnose(this.item, snapshot));
               int shown = 0;

               for (StackKey key : missing.keySet()) {
                  if (shown++ >= 3) {
                     break;
                  }

                  lines.add("---- why is " + RecipeUtil.nameOf(key) + " missing? ----");
                  lines.addAll(CraftSim.diagnose(key, snapshot));
               }
            }

            SccLog.block("order window", "rejected: " + RecipeUtil.nameOf(this.item), lines);
         } catch (Throwable failure) {
            // Logging must not break the dialog.
         }
      }
   }

   public void showPlan() {
      this.showTree();
   }

   @Nullable
   private OrderDialog.Line lineAt(double mouseX, double mouseY) {
      if (this.missing.isEmpty()) {
         return null;
      }

      int top = this.missingTop;
      double savedX = this.mouseX;
      double savedY = this.mouseY;
      this.mouseX = mouseX;
      this.mouseY = mouseY;

      try {
         for (OrderDialog.Line line : this.missing) {
            if (this.hovering(line, top)) {
               return line;
            }

            top += this.lineHeight(SccFonts.font(), line);
         }
      } finally {
         this.mouseX = savedX;
         this.mouseY = savedY;
      }

      return null;
   }

   private void openChoice(IngredientChoices.Choice choice, double mouseX, double mouseY) {
      Minecraft minecraft = Minecraft.getInstance();
      this.choiceMenu.open(choice, mouseX, mouseY, minecraft.getWindow().getGuiScaledWidth(), minecraft.getWindow().getGuiScaledHeight(), new IngredientChoiceMenu.Listener() {
         @Override
         public void picked(IngredientChoices.Choice picked, @Nullable StackKey item) {
            IngredientChoices.pick(picked, item);
            OrderDialog.this.backToAmount();
            OrderDialog.this.planned = null;
            if (OrderDialog.this.stock != null && OrderDialog.this.parseAmount() > 0L) {
               OrderDialog.this.previewFor = -1L;
               OrderDialog.this.previewPending = OrderDialog.this.parseAmount();
               OrderDialog.this.previewSince = 0L;
               OrderDialog.this.startPlanning(OrderDialog.this.parseAmount());
            }
         }

         @Override
         public void mixed(IngredientChoices.Choice mixed) {
            OrderDialog.this.mixOrder(mixed);
         }
      });
   }

   private void mixOrder(IngredientChoices.Choice choice) {
      if (this.stock != null && this.item != null) {
         IngredientChoices.Mix mix = IngredientChoices.mix(choice, this.stock.get());
         if (mix.ok() && choice.terminal() != null) {
            IngredientChoices.send(choice, mix);
            this.close();
         } else {
            this.missing
                    .add(
                            0,
                            new OrderDialog.Line(
                                    null,
                                    Component.translatable("scc.gui.choice.short", SccGui.num(mix.planned()), SccGui.num(choice.amount()))
                                            .withStyle(ChatFormatting.RED),
                                    false
                            )
                    );
            this.fitMissing();
         }
      }
   }

   private boolean hovering(OrderDialog.Line line, int top) {
      if (!line.clickable()) {
         return false;
      }

      int height = line.icon() != null ? 19 : this.lineHeight(SccFonts.font(), line);
      int rowTop = line.icon() != null ? top - 2 : top - 1;
      return this.mouseX >= this.x + 4 && this.mouseX < this.x + this.width - 4 && this.mouseY >= rowTop && this.mouseY < rowTop + height;
   }

   @Nullable
   private OrderDialog.Line hoveredLine() {
      if (this.missing.isEmpty()) {
         return null;
      }

      int top = this.missingTop;

      for (OrderDialog.Line line : this.missing) {
         if (this.hovering(line, top)) {
            return line;
         }

         top += this.lineHeight(SccFonts.font(), line);
      }

      return null;
   }

   @Nullable
   public ViewerAreas.Spot spotAt(double mouseX, double mouseY) {
      if (this.item == null || this.tree.isOpen() || this.choiceMenu.isOpen()) {
         return null;
      }

      if (!(mouseX < this.x) && !(mouseX >= this.x + this.width) && !(mouseY < this.y) && !(mouseY >= this.y + this.height)) {
         StackKey key = null;
         int spotX = 0;
         int spotY = 0;
         if (mouseX >= this.x + 6 && mouseX < this.x + 22 && mouseY >= this.y + 17 && mouseY < this.y + 33) {
            key = this.item;
            spotX = this.x + 6;
            spotY = this.y + 17;
         }

         if (key == null && this.missing.isEmpty()) {
            int tier = this.tierAt(mouseX, mouseY);
            if (tier >= 0 && this.family != null) {
               key = this.tiers[tier] != null ? this.tiers[tier] : this.family.keys()[tier];
               spotX = this.tierX(tier) + 1;
               spotY = this.tierY() + 1;
            }
         }

         if (key == null && this.missing.isEmpty()) {
            List<OrderPreview.Cost> costs = this.costs();
            int index = SccGui.gridIndexAt(mouseX, mouseY, this.x + 8, this.y + this.costTop(), this.costCols(), this.costRows(), this.costScroll);
            if (index >= 0 && index < costs.size()) {
               key = costs.get(index).item();
               int visible = index - this.costScroll * this.costCols();
               spotX = this.x + 8 + visible % this.costCols() * 18 + 1;
               spotY = this.y + this.costTop() + visible / this.costCols() * 18 + 1;
            }
         }

         if (key == null && !this.missing.isEmpty()) {
            int top = this.missingTop;

            for (OrderDialog.Line line : this.missing) {
               if (line.icon() != null && mouseX >= this.x + 8 && mouseX < this.x + 26 && mouseY >= top - 1 && mouseY < top + 17) {
                  key = line.icon();
                  spotX = this.x + 9;
                  spotY = top;
                  break;
               }

               top += this.lineHeight(SccFonts.font(), line);
            }
         }

         if (key != null && !SubstanceItem.is(key)) {
            ItemStack stack = key.display();
            return stack.isEmpty() ? null : new ViewerAreas.Spot(stack, new Rect2i(spotX, spotY, 16, 16));
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   @Nullable
   private StackKey missingAt(double mouseX, double mouseY) {
      if (this.missing.isEmpty()) {
         return null;
      }

      int top = this.missingTop;
      double savedX = this.mouseX;
      double savedY = this.mouseY;
      this.mouseX = mouseX;
      this.mouseY = mouseY;

      try {
         for (OrderDialog.Line line : this.missing) {
            int height = this.lineHeight(SccFonts.font(), line);
            if (this.hovering(line, top)) {
               return line.target();
            }

            top += height;
         }
      } finally {
         this.mouseX = savedX;
         this.mouseY = savedY;
      }

      return null;
   }

   private void openTreeAt(StackKey key) {
      if (this.item != null) {
         this.showTree();
         if (!this.tree.isOpen() || !this.tree.focus(key)) {
            this.tree.close();
            this.openReport(key);
         }
      }
   }

   private void openReport(StackKey key) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft != null && this.stock != null) {
         String name = RecipeUtil.nameOf(key);
         SccLog.block("request", "report on " + name, CraftSim.diagnose(key, this.stock.get()));
         ReportScreen.open(minecraft.screen, key, this.stock.get());
      }
   }

   private int lineHeight(Font font, OrderDialog.Line line) {
      if (line.icon() != null) {
         return 19;
      }

      int rows = Math.max(1, font.split(line.text(), this.width - 16 - (line.clickable() ? 14 : 0)).size());
      return line.small() ? 10 * rows : Math.max(19, 10 * rows + 4);
   }

   private void fitMissing() {
      this.updateWidth();
      this.height = Math.max(this.missingHeight(), userHeight());
      this.buildButtons();
   }

   private int missingHeight() {
      int lines = 0;

      for (OrderDialog.Line line : this.missing) {
         lines += this.lineHeight(SccFonts.font(), line);
      }

      return Math.max(156 + this.shift, 46 + lines + 30);
   }

   private static String chainOf(StackKey key) {
      List<StackKey> blame = CraftSim.blameOf(key);
      if (blame.isEmpty()) {
         return "";
      }

      StringBuilder chain = new StringBuilder();

      for (int index = blame.size() - 1; index >= 0 && chain.length() < 90; index--) {
         if (chain.length() > 0) {
            chain.append(" < ");
         }

         chain.append(RecipeUtil.nameOf(blame.get(index)));
      }

      return chain.toString();
   }

   public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      this.mouseX = mouseX;
      this.mouseY = mouseY;
      if (this.item != null) {
         this.pumpTasks();
         if (this.item != null) {
            if (screenWidth() != this.laidOutW || screenHeight() != this.laidOutH) {
               this.relayout();
            }

            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 400.0F);

            try {
               this.renderPanel(graphics, font, mouseX, mouseY);
               this.tree.render(graphics, font, mouseX, mouseY);
               this.choiceMenu.render(graphics, font, mouseX, mouseY);
            } finally {
               graphics.pose().popPose();
            }
         }
      }
   }

   private void renderPanel(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), SccGui.MODAL_VEIL);
      SccGui.panel(graphics, this.x, this.y, this.width, this.height, SccGui.BG);
      SccGui.header(graphics, this.x + 1, this.y + 1, this.width - 2, 14);
      boolean noPopup = !this.tree.isOpen() && !this.choiceMenu.isOpen();
      if (this.moving || noPopup && !this.sizing && this.overHeader(mouseX, mouseY)) {
         graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + 15 - 1, this.moving ? SccGui.ROW_HOVER : SccGui.ROW_ALT);
      }

      ItemStack icon = this.item.display();
      graphics.drawString(font, Component.translatable("scc.gui.order.title").getString(), this.x + 6, this.y + 4, SccGui.ACCENT, false);
      graphics.renderItem(icon, this.x + 6, this.y + 17);
      String name = SubstanceItem.is(this.item)
              ? Component.translatable("scc.gui.order.mb", icon.getHoverName()).getString()
              : icon.getHoverName().getString();
      graphics.drawString(font, font.plainSubstrByWidth(name, this.width - (this.variants.size() > 1 ? 70 : 34)), this.x + 26, this.y + 21, SccGui.TEXT, false);
      if (this.missing.isEmpty()) {
         this.renderTiers(graphics, font, mouseX, mouseY);
      }

      if (!this.missing.isEmpty()) {
         int top = this.y + 38;
         this.missingTop = top;

         for (OrderDialog.Line line : this.missing) {
            int left = this.x + 8;
            if (line.icon() != null) {
               if (this.hovering(line, top)) {
                  graphics.fill(this.x + 4, top - 2, this.x + this.width - 4, top + 17, SccGui.ROW_HOVER);
               }

               SccGui.slot(graphics, left, top - 1);
               graphics.renderItem(line.icon().display(), left + 1, top);
               left += 22;
            } else if (line.clickable()) {
               if (this.hovering(line, top)) {
                  graphics.fill(this.x + 4, top - 1, this.x + this.width - 4, top - 1 + this.lineHeight(font, line), SccGui.ROW_HOVER);
               }

               left += 14;
            }

            int color = line.text().getStyle().getColor() == null ? SccGui.TEXT : line.text().getStyle().getColor().getValue();
            List<FormattedCharSequence> rows = font.split(line.text(), this.width - (left - this.x) - 8);
            if (line.icon() == null && rows.size() > 1) {
               for (int row = 0; row < rows.size(); row++) {
                  graphics.drawString(font, rows.get(row), left, top + row * 10, color, false);
               }
            } else {
               graphics.drawString(
                       font,
                       font.plainSubstrByWidth(line.text().getString(), this.width - (left - this.x) - 8),
                       left,
                       top + (line.icon() != null ? 5 : 0),
                       color,
                       false
               );
            }

            top += this.lineHeight(font, line);
         }
      } else {
         graphics.drawString(font, Component.translatable("scc.gui.order.amount").getString(), this.x + 8, this.y + 72 + this.shift + 4, SccGui.MUTED, false);
         Component hint = AmountMath.hint(this.amount, 1L, this.maxAmount());
         int hintWidth = hint == null ? 0 : font.width(hint) + 6;
         SccGui.textField(graphics, font, this.amount, this.x + amountX(), this.y + 72 + this.shift, this.width - amountX() - 8 - hintWidth, 14, this.focused, "1");
         if (hint != null) {
            AmountMath.drawHint(graphics, font, this.amount, 1L, this.maxAmount(), this.x + this.width - 8, this.y + 72 + this.shift + 3);
         }

         this.renderPreview(graphics, font);
         this.renderCosts(graphics, font);
      }

      SccButton.renderAll(this.buttons, graphics, font, mouseX, mouseY);
      boolean overGrip = noPopup && !this.moving && this.overGrip(mouseX, mouseY);
      this.renderGrip(graphics, this.sizing || overGrip);
      if (this.sizing) {
         this.renderSizeLabel(graphics, font);
      }

      if (!this.tree.isOpen() && !this.choiceMenu.isOpen()) {
         if (!this.moving && !this.sizing) {
            if (overGrip) {
               SccGui.tooltip(
                       graphics,
                       font,
                       List.of(Component.translatable("scc.gui.order.resize.tip"), Component.translatable("scc.gui.order.move.tip").withStyle(ChatFormatting.GRAY)),
                       mouseX,
                       mouseY
               );
            } else {
               for (SccButton button : this.buttons) {
                  if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
                     SccGui.tooltip(graphics, font, button.tooltip, mouseX, mouseY);
                     return;
                  }
               }

               if (this.missing.isEmpty()) {
                  this.renderCostTooltip(graphics, font, mouseX, mouseY);
               }

               if (this.missing.isEmpty()) {
                  this.renderTierTooltip(graphics, font, mouseX, mouseY);
               }

               OrderDialog.Line hovered = this.hoveredLine();
               if (hovered != null && this.choiceLines.containsKey(hovered)) {
                  SccGui.tooltip(
                          graphics,
                          font,
                          List.of(
                                  Component.translatable("scc.gui.choice.title", RecipeUtil.nameOf(this.choiceLines.get(hovered).missing())),
                                  Component.translatable("scc.gui.choice.line.tip").withStyle(ChatFormatting.GRAY)
                          ),
                          mouseX,
                          mouseY
                  );
               } else if (hovered != null && hovered.target() != null) {
                  SccGui.tooltip(
                          graphics,
                          font,
                          List.of(
                                  hovered.target().display().getHoverName().copy(), Component.translatable("scc.gui.order.missing.click").withStyle(ChatFormatting.GRAY)
                          ),
                          mouseX,
                          mouseY
                  );
               } else {
                  if (this.missing.isEmpty()
                          && mouseX >= this.x + amountX()
                          && mouseX < this.x + this.width - 8
                          && mouseY >= this.y + 72 + this.shift
                          && mouseY < this.y + 72 + this.shift + 14) {
                     SccGui.tooltip(
                             graphics,
                             font,
                             List.of(
                                     Component.translatable("scc.gui.amount.math.tip"),
                                     Component.translatable(SubstanceItem.is(this.item) ? "scc.gui.amount.wheel.tip.mb" : "scc.gui.amount.wheel.tip")
                                             .withStyle(ChatFormatting.GRAY)
                             ),
                             mouseX,
                             mouseY
                     );
                  }
               }
            }
         }
      }
   }

   private boolean overHeader(double mouseX, double mouseY) {
      return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + 15;
   }

   private boolean overGrip(double mouseX, double mouseY) {
      return mouseX >= this.x + this.width - 9 && mouseX < this.x + this.width && mouseY >= this.y + this.height - 9 && mouseY < this.y + this.height;
   }

   private void renderGrip(GuiGraphics graphics, boolean active) {
      int color = active ? SccGui.ACCENT : SccGui.MUTED;

      for (int row = 0; row < 3; row++) {
         for (int column = 0; column <= row; column++) {
            int left = this.x + this.width - 4 - column * 3;
            int top = this.y + this.height - 4 - (row - column) * 3;
            graphics.fill(left, top, left + 2, top + 2, color);
         }
      }
   }

   private void renderSizeLabel(GuiGraphics graphics, Font font) {
      String label = this.costCols() + " × " + this.costRowCap();
      int width = font.width(label);
      int left = this.x + this.width - 9 - width - 8;
      int top = this.y + this.height - 14;
      graphics.fill(left, top, left + width + 6, top + 11, SccGui.PLATE_BG);
      graphics.drawString(font, label, left + 3, top + 2, SccGui.ACCENT, false);
   }

   private void renderCosts(GuiGraphics graphics, Font font) {
      List<OrderPreview.Cost> costs = this.costs();
      if (!costs.isEmpty()) {
         int rows = this.costRows();
         int left = this.x + 8;
         int top = this.y + this.costTop();
         SccGui.hLine(graphics, this.x + 8, top - 4, this.width - 16, SccGui.BORDER);
         SccGui.slotGrid(graphics, left, top, this.costCols(), rows);
         int first = this.costScroll * this.costCols();

         for (int index = 0; index < rows * this.costCols(); index++) {
            int entry = first + index;
            if (entry >= costs.size()) {
               break;
            }

            OrderPreview.Cost cost = costs.get(entry);
            int cellX = left + index % this.costCols() * 18;
            int cellY = top + index / this.costCols() * 18;
            int color = costColor(cost);
            if (color != 0) {
               graphics.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, color);
            }

            graphics.renderItem(cost.item().display(), cellX + 1, cellY + 1);
            SccGui.count(graphics, font, cellX, cellY, SccGui.shortNumber(cost.total()));
         }

         int totalRows = (costs.size() + this.costCols() - 1) / this.costCols();
         if (totalRows > rows) {
            SccGui.verticalScrollbar(graphics, left + this.costCols() * 18 + 2, top, rows * 18, costs.size(), this.costCols(), rows, this.costScroll);
         }
      }
   }

   private static int costColor(OrderPreview.Cost cost) {
      if (cost.missing() > 0L) {
         return SccGui.BAD & 16777215 | 1073741824;
      } else {
         return cost.stored() > 0L ? 0 : SccGui.WARN & 16777215 | 1073741824;
      }
   }

   private void renderCostTooltip(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      List<OrderPreview.Cost> costs = this.costs();
      if (!costs.isEmpty()) {
         int rows = this.costRows();
         int index = SccGui.gridIndexAt(mouseX, mouseY, this.x + 8, this.y + this.costTop(), this.costCols(), rows, this.costScroll);
         if (index >= 0 && index < costs.size()) {
            OrderPreview.Cost cost = costs.get(index);
            String unit = SubstanceItem.is(cost.item()) ? " mB" : "";
            ArrayList<Component> lines = new ArrayList<>();
            lines.add(cost.item().display().getHoverName());
            if (cost.stored() > 0L) {
               lines.add(Component.translatable("scc.gui.order.cost.stored", SccGui.num(cost.stored()) + unit).withStyle(ChatFormatting.WHITE));
            }

            if (cost.crafted() > 0L) {
               lines.add(Component.translatable("scc.gui.order.cost.crafted", SccGui.num(cost.crafted()) + unit).withStyle(ChatFormatting.YELLOW));
            }

            if (cost.missing() > 0L) {
               lines.add(Component.translatable("scc.gui.order.cost.missing", SccGui.num(cost.missing()) + unit).withStyle(ChatFormatting.RED));
            }

            SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
         }
      }
   }

   private List<OrderPreview.Cost> costs() {
      return this.preview == null ? this.gapCosts : this.preview.costs();
   }

   private int costRows() {
      return this.costRowsFor(this.costRowCap());
   }

   private int costRowsFor(int cap) {
      int entries = this.costs().size();
      if (entries <= 0) {
         return 0;
      }

      int room = (screenHeight() - 8 - this.costTop() - 34) / 18;
      return Math.min(Math.max(1, Math.min(cap, room)), (entries + this.costCols() - 1) / this.costCols());
   }

   private int costCols() {
      return Math.max(11, (this.width - 32) / 18);
   }

   private int costRowCap() {
      int user = userHeight();
      return user <= 0 ? 3 : Math.max(3, (user - this.costTop() - 34) / 18);
   }

   private static int screenHeight() {
      return Minecraft.getInstance().getWindow().getGuiScaledHeight();
   }

   private static int screenWidth() {
      return Minecraft.getInstance().getWindow().getGuiScaledWidth();
   }

   private static int extraWidth() {
      return Math.max(0, SccWindows.offset("order_dialog.size")[0]);
   }

   private static int userHeight() {
      int value = SccWindows.offset("order_dialog.size")[1];
      return value <= 0 ? 0 : Math.min(value, screenHeight() - 8);
   }

   private void updateWidth() {
      this.width = Math.max(230, Math.min(230 + extraWidth(), screenWidth() - 8));
   }

   private void placeOnScreen() {
      int[] offset = SccWindows.offset("order_dialog");
      int wantedX = this.openCenterX - 115 + offset[0];
      int wantedY = this.openCenterY - 78 + offset[1];
      this.x = Math.max(4, Math.min(wantedX, screenWidth() - 4 - this.width));
      this.y = Math.max(4, Math.min(wantedY, screenHeight() - 4 - this.height));
      this.laidOutW = screenWidth();
      this.laidOutH = screenHeight();
   }

   private void relayout() {
      this.updateWidth();
      if (!this.missing.isEmpty()) {
         this.fitMissing();
      } else {
         this.height = -1;
         int scroll = this.costScroll;
         this.fitHeight();
         this.costScroll = scroll;
         this.clampScroll();
         this.buildButtons();
      }
   }

   private void clampScroll() {
      int rows = this.costRows();
      int total = (this.costs().size() + this.costCols() - 1) / this.costCols();
      this.costScroll = Math.max(0, Math.min(this.costScroll, total - rows));
   }

   private void backToAmount() {
      this.missing.clear();
      int scroll = this.costScroll;
      this.fitHeight();
      this.costScroll = scroll;
      this.buildButtons();
   }

   private void fitHeight() {
      int wanted = Math.max(this.naturalHeight(this.costRowCap()), userHeight());
      if (wanted != this.height) {
         this.height = wanted;
         this.costScroll = 0;
         this.buildButtons();
      }
   }

   private int naturalHeight(int cap) {
      if (!this.missing.isEmpty()) {
         return this.missingHeight();
      }

      int rows = this.costRowsFor(cap);
      return rows <= 0 ? 156 + this.shift + (this.reuseRow ? 18 : 0) : this.costTop() + rows * 18 + 34;
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
      if (this.item == null) {
         return false;
      }

      if (this.tree.isOpen()) {
         return this.tree.mouseScrolled(delta);
      }

      if (this.choiceMenu.isOpen()) {
         return this.choiceMenu.mouseScrolled(delta);
      }

      int rows = this.costRows();
      int total = (this.costs().size() + this.costCols() - 1) / this.costCols();
      boolean overCosts = rows > 0
              && mouseX >= this.x + 4
              && mouseX < this.x + this.width - 4
              && mouseY >= this.y + this.costTop() - 2
              && mouseY < this.y + this.costTop() + rows * 18 + 2;
      if (overCosts) {
         if (total <= rows) {
            return true;
         }

         this.costScroll = this.costScroll - (int)Math.signum(delta);
         this.costScroll = Math.max(0, Math.min(this.costScroll, total - rows));
         return true;
      } else if (!this.missing.isEmpty()) {
         return true;
      } else if (!(mouseX < this.x) && !(mouseX >= this.x + this.width) && !(mouseY < this.y) && !(mouseY >= this.y + this.height)) {
         this.wheelAmount(delta);
         return true;
      } else {
         return true;
      }
   }

   void wheelAmount(double delta) {
      boolean substance = SubstanceItem.is(this.item);
      long step = AmountMath.wheelStep(Screen.hasShiftDown(), Screen.hasControlDown(), substance);
      long current = this.parseAmount();
      long next = AmountMath.wheel(current, delta, step, 1L, this.maxAmount());
      if (this.pristine && delta > 0.0 && step > 1L && current == 1L && !substance) {
         next = Math.min(this.maxAmount(), step);
      }

      this.amount = String.valueOf(next);
      this.pristine = false;
   }

   private void renderPreview(GuiGraphics graphics, Font font) {
      this.updatePreview();
      int top = this.y + 72 + this.shift + 22;
      graphics.fill(this.x + 8, this.y + 72 + this.shift + 18, this.x + this.width - 8, this.y + 72 + this.shift + 19, SccGui.BORDER);
      if (this.preview == null) {
         if (this.parseAmount() > 0L) {
            if (this.previewFor == this.parseAmount() && this.maxing == null) {
               this.renderGap(graphics, font, top);
            } else {
               long seconds = this.planning == null ? 0L : (System.currentTimeMillis() - this.planningSince) / 1000L;
               String text = seconds >= 1L
                       ? Component.translatable("scc.gui.order.preview.calc", seconds).getString()
                       : Component.translatable("scc.gui.order.preview.wait").getString();
               graphics.drawString(font, text, this.x + 8, top, SccGui.MUTED, false);
               if (this.confirmWhenReady) {
                  SccGui.clipped(
                          graphics, font, Component.translatable("scc.gui.order.confirm.wait").getString(), this.x + 8, top + 10, this.width - 16, SccGui.ACCENT
                  );
               }
            }
         }
      } else {
         String line = Component.translatable(
                 "scc.gui.order.preview.line",
                 Component.translatable(
                         this.preview.steps() == 1 ? "scc.gui.order.preview.step.one" : "scc.gui.order.preview.step.many", this.preview.steps()
                 ),
                 Component.translatable(
                         this.preview.crafts() == 1L ? "scc.gui.order.preview.craft.one" : "scc.gui.order.preview.craft.many",
                         (this.preview.chance() ? "~" : "") + SccGui.num(this.preview.crafts())
                 )
         )
                 .getString();
         graphics.drawString(font, font.plainSubstrByWidth(line, this.width - 16), this.x + 8, top, SccGui.TEXT, false);
         List<String> machines = this.preview.machines();
         if (!machines.isEmpty()) {
            String text = machines.size() <= 2
                    ? String.join(", ", machines)
                    : machines.get(0)
                    + ", "
                    + machines.get(1)
                    + "  "
                    + Component.translatable("scc.gui.order.preview.more", machines.size() - 2).getString();
            graphics.drawString(font, font.plainSubstrByWidth(text, this.width - 16), this.x + 8, top + 10, SccGui.MUTED, false);
         }

         String duration = OrderPreview.duration(this.preview.ticks());
         if (this.preview.chance()) {
            String text = Component.translatable("scc.gui.order.preview.chance").getString();
            graphics.drawString(font, font.plainSubstrByWidth(text, this.width - 16), this.x + 8, top + 20, SccGui.WARN, false);
         } else if (!duration.isEmpty()) {
            graphics.drawString(
                    font, Component.translatable("scc.gui.order.preview.time", duration).getString(), this.x + 8, top + 20, SccGui.MUTED, false
            );
         }
      }
   }

   private void renderGap(GuiGraphics graphics, Font font, int top) {
      CraftSim.Result result = this.previewGap;
      if (result == null) {
         List<FormattedCharSequence> rows = font.split(Component.translatable("scc.gui.order.preview.none"), this.width - 16);

         for (int index = 0; index < Math.min(2, rows.size()); index++) {
            graphics.drawString(font, rows.get(index), this.x + 8, top + index * 10, SccGui.MUTED, false);
         }
      } else {
         List<Component> machineLines = result.needsMachine() ? CraftSim.machineLines(result, 1) : List.of();
         String text;
         if (!machineLines.isEmpty()) {
            text = machineLines.get(0).getString();
         } else if (result.truncated()) {
            text = Component.translatable("scc.gui.order.toocomplex").getString();
         } else if (!CraftSim.seedLines(result, 1).isEmpty()) {
            text = CraftSim.seedLines(result, 1).get(0).getString();
         } else if (result.missing().isEmpty()) {
            text = Component.translatable("scc.gui.order.preview.none").getString();
         } else {
            text = Component.translatable("scc.gui.order.missing.title").getString();
         }

         List<FormattedCharSequence> rows = font.split(Component.literal(text), this.width - 16);
         int count = Math.min(2, rows.size());

         for (int index = 0; index < count; index++) {
            graphics.drawString(font, rows.get(index), this.x + 8, top + index * 10, SccGui.BAD, false);
         }

         top += (count - 1) * 10;
         int missingCount = result.missing().size();
         if (!machineLines.isEmpty()) {
            missingCount = 0;

            for (StackKey key : result.missing().keySet()) {
               if (!result.machines().containsKey(key)) {
                  missingCount++;
               }
            }
         }

         if (missingCount > 0) {
            StringBuilder names = new StringBuilder();

            for (Entry<StackKey, Long> entry : result.missing().entrySet()) {
               if (machineLines.isEmpty() || !result.machines().containsKey(entry.getKey())) {
                  if (names.length() > 0) {
                     names.append(", ");
                  }

                  names.append(SccGui.num(entry.getValue())).append("x ").append(entry.getKey().display().getHoverName().getString());
                  if (names.length() > 200) {
                     break;
                  }
               }
            }

            SccGui.clipped(
                    graphics,
                    font,
                    Component.translatable("scc.gui.order.missing.names", names.toString()).getString(),
                    this.x + 8,
                    top + 10,
                    this.width - 16,
                    SccGui.MUTED
            );
         }
      }
   }

   private void updatePreview() {
      if (this.item != null && this.stock != null) {
         long amount = this.parseAmount();
         if (amount <= 0L) {
            if (this.planning != null) {
               this.planning.cancel();
               this.planning = null;
               this.planningFor = -1L;
               this.planningItem = null;
            }

            this.preview = null;
            if (this.previewFor != amount) {
               this.previewGap = null;
               this.gapCosts = List.of();
               this.fitHeight();
            }

            this.previewFor = amount;
         } else if (amount != this.previewFor) {
            if (this.planning == null || this.planningFor != amount || this.planningItem != this.item) {
               long now = System.currentTimeMillis();
               if (amount != this.previewPending) {
                  this.previewPending = amount;
                  this.previewSince = now;
               } else if (now - this.previewSince >= PREVIEW_DELAY) {
                  OrderDialog.Planned plan = this.plannedFor(this.item, amount);
                  if (plan != null && plan.usableWith(this.stock.get())) {
                     this.applyPlanned(plan);
                  } else {
                     this.startPlanning(amount);
                  }
               }
            }
         }
      }
   }

   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      if (this.item == null) {
         return false;
      }

      if (this.tree.isOpen()) {
         return this.tree.mouseClicked(mouseX, mouseY, button);
      }

      if (this.choiceMenu.isOpen()) {
         return this.choiceMenu.mouseClicked(mouseX, mouseY);
      }

      if (button == 0 && this.overGrip(mouseX, mouseY)) {
         this.sizing = true;
         this.sizeFromX = mouseX;
         this.sizeFromY = mouseY;
         this.sizeFromW = this.width;
         this.sizeFromH = this.height;
         return true;
      }

      for (SccButton buttonWidget : this.buttons) {
         if (buttonWidget.click(mouseX, mouseY)) {
            return true;
         }
      }

      if (button == 0 && this.overHeader(mouseX, mouseY)) {
         long now = System.currentTimeMillis();
         if (now - this.lastHeaderClick <= DOUBLE_CLICK_MS) {
            this.lastHeaderClick = 0L;
            SccButton.clickSound();
            SccWindows.set("order_dialog", 0, 0);
            SccWindows.set("order_dialog.size", 0, 0);
            SccWindows.commit();
            this.relayout();
            SccLog.info("ui", "order dialog reset to default place and size");
            return true;
         } else {
            this.lastHeaderClick = now;
            this.moving = true;
            this.grabX = mouseX - this.x;
            this.grabY = mouseY - this.y;
            return true;
         }
      } else if (!(mouseX < this.x) && !(mouseX >= this.x + this.width) && !(mouseY < this.y) && !(mouseY >= this.y + this.height)) {
         int tier = this.tierAt(mouseX, mouseY);
         if (tier >= 0) {
            if (this.tiers[tier] != null) {
               SccButton.clickSound();
               this.selectTier(tier);
            }

            return true;
         } else {
            OrderDialog.Line line = this.lineAt(mouseX, mouseY);
            IngredientChoices.Choice choice = line == null ? null : this.choiceLines.get(line);
            if (choice != null) {
               SccButton.clickSound();
               this.openChoice(choice, mouseX, mouseY);
               return true;
            }

            StackKey target = this.missingAt(mouseX, mouseY);
            if (target != null) {
               SccButton.clickSound();
               if (button == 1) {
                  this.openReport(target);
               } else {
                  this.openTreeAt(target);
               }

               return true;
            } else {
               this.focused = this.missing.isEmpty()
                       && mouseX >= this.x + amountX()
                       && mouseX < this.x + this.width - 8
                       && mouseY >= this.y + 72 + this.shift
                       && mouseY < this.y + 72 + this.shift + 14;
               return true;
            }
         }
      } else {
         this.close();
         return true;
      }
   }

   public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
      if (this.item == null) {
         return false;
      } else if (button != 0) {
         return true;
      } else if (this.moving) {
         int left = Math.max(4, Math.min((int)Math.round(mouseX - this.grabX), screenWidth() - 4 - this.width));
         int top = Math.max(4, Math.min((int)Math.round(mouseY - this.grabY), screenHeight() - 4 - this.height));
         SccWindows.set("order_dialog", left - (this.openCenterX - 115), top - (this.openCenterY - 78));
         this.buildButtons();
         return true;
      } else if (this.sizing) {
         int maxWidth = Math.max(230, screenWidth() - 4 - this.x);
         int width = Math.max(230, Math.min(maxWidth, this.sizeFromW + (int)Math.round(mouseX - this.sizeFromX)));
         int maxHeight = Math.max(1, screenHeight() - 4 - this.y);
         int height = Math.min(maxHeight, this.sizeFromH + (int)Math.round(mouseY - this.sizeFromY));
         this.width = width;
         int natural = this.missing.isEmpty() ? this.naturalHeight(3) : this.missingHeight();
         SccWindows.set("order_dialog.size", width - 230, height <= natural ? 0 : height);
         this.relayout();
         return true;
      } else {
         return true;
      }
   }

   public boolean mouseReleased(double mouseX, double mouseY, int button) {
      if (button != 0 || !this.moving && !this.sizing) {
         return this.item != null;
      }

      boolean resized = this.sizing;
      this.moving = false;
      this.sizing = false;
      SccWindows.commit();
      int[] size = SccWindows.offset("order_dialog.size");
      int[] offset = SccWindows.offset("order_dialog");
      SccLog.info(
              "ui",
              "order dialog "
                      + (resized ? "resized" : "moved")
                      + " to "
                      + this.x
                      + ","
                      + this.y
                      + " size "
                      + this.width
                      + "x"
                      + this.height
                      + " (extra "
                      + size[0]
                      + ", height "
                      + size[1]
                      + ", offset "
                      + offset[0]
                      + ","
                      + offset[1]
                      + ", grid "
                      + this.costCols()
                      + "x"
                      + this.costRowCap()
                      + ")"
      );
      return true;
   }

   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.item == null) {
         return false;
      }

      int viewer = RecipeViewers.viewerKey(keyCode, scanCode);
      if (viewer != 0) {
         ViewerAreas.Spot spot = this.spotAt(this.mouseX, this.mouseY);
         if (spot != null && RecipeViewers.showRecipes(spot.stack(), viewer == 2)) {
            return true;
         }
      }

      if (this.tree.isOpen()) {
         return this.tree.keyPressed(keyCode);
      }

      if (this.choiceMenu.isOpen()) {
         if (keyCode == 256) {
            this.choiceMenu.close();
         }

         return true;
      } else if (keyCode == 256) {
         if (!this.missing.isEmpty()) {
            this.backToAmount();
         } else {
            this.close();
         }

         return true;
      } else if (keyCode != 257 && keyCode != 335) {
         if (keyCode == 259 && this.focused && !this.amount.isEmpty()) {
            this.amount = this.amount.substring(0, this.amount.length() - 1);
            this.pristine = false;
            return true;
         } else {
            return true;
         }
      } else {
         if (!this.missing.isEmpty()) {
            this.backToAmount();
         } else {
            this.confirm();
         }

         return true;
      }
   }

   public boolean charTyped(char character, int modifiers) {
      if (this.item == null) {
         return false;
      }

      if (this.tree.isOpen()) {
         return true;
      }

      if (this.focused && this.missing.isEmpty() && AmountMath.allowed(character)) {
         boolean digit = character >= '0' && character <= '9';
         if (this.pristine) {
            this.amount = !digit && character != '(' ? this.amount + character : String.valueOf(character);
            this.pristine = false;
         } else if (this.amount.length() < MAX_EXPR
                 && (!digit || AmountMath.isExpression(this.amount) || this.amount.trim().length() < String.valueOf(this.maxAmount()).length())) {
            this.amount = this.amount + character;
         }
      }

      return true;
   }

   private record Line(@Nullable StackKey icon, Component text, boolean small, @Nullable StackKey target) {
      Line(@Nullable StackKey icon, Component text, boolean small) {
         this(icon, text, small, icon);
      }

      boolean clickable() {
         return this.target != null;
      }
   }

   private record MaxAnswer(long max, @Nullable CraftSim.Result probe) {
   }

   record Planned(
           StackKey item,
           long amount,
           Map<StackKey, Long> stock,
           @Nullable List<CraftStep> steps,
           @Nullable CraftSim.Result checked,
           List<OrderPreview.Cost> gapCosts,
           List<String> why,
           boolean reuse,
           Map<StackKey, Long> containers
   ) {
      boolean usableWith(Map<StackKey, Long> other) {
         return other != this.stock && !other.equals(this.stock) ? this.steps != null && CraftSim.verifyPlan(this.steps, other).isEmpty() : true;
      }
   }
}
