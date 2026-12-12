package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Network report viewer, ported from the original {@code NetworkReportScreen}.
 *
 * <p>Keeps the original row parsing ({@code T} text, {@code H} heading,
 * {@code I} item, {@code L} linked blocks, {@code D} diagnostic card,
 * {@code S} summary, {@code M} muted, {@code G} good, {@code B} bad), the
 * filter field with the lazy tag/tooltip search window, the problems-only
 * toggle, the copy-to-clipboard action, the scrollbar drag, the mouse wheel,
 * the keyboard paging and the rejected-order choice mode (choice rows, the
 * choice popup, the terminal reopen through
 * {@link SccNetworkTerminalScreen#reopenOrder}, the plan button and the
 * summary note). The report lines come from the port's server-built report
 * ({@code ReportRequestPayload}), so the screen takes raw lines instead of a
 * {@code NetworkReport} object.</p>
 */
public class NetworkReportScreen extends SccPanelScreen {
   private static final int LINE = 11;
   private static final int ICON = 18;
   private static final int PAD = 10;
   private static final int TOP_PAD = 36;
   private static final int BOTTOM_PAD = 26;
   private final List<Row> rows = new ArrayList<>();
   private final List<Row> shown = new ArrayList<>();
   private final List<String> raw;
   private final List<SccButton> buttons = new ArrayList<>();
   @Nullable
   private final Screen parent;
   private SearchBox filter;
   private String query = "";
   private int scroll;
   private boolean copied;
   private boolean problemsOnly;
   private boolean dragBar;
   private static final String REJECTED = "scc.gui.report.missing.title";
   private final boolean rejected;
   private final Map<Row, IngredientChoices.Choice> choices = new IdentityHashMap<>();
   private final IngredientChoiceMenu choiceMenu = new IngredientChoiceMenu();
   private int textGen;
   private long textAt;
   private boolean textSlow;

   public NetworkReportScreen(String title, List<String> lines, @Nullable Screen parent) {
      super(title != null && title.startsWith("scc.") ? Component.translatable(title) : Component.literal(String.valueOf(title)));
      this.raw = List.copyOf(lines);
      this.parent = parent;
      this.rejected = REJECTED.equals(title);
      Map<StackKey, Long> stock = this.rejected ? TerminalStock.current() : Map.of();

      for (String line : lines) {
         Row row = parse(line);
         this.rows.add(row);
         if (this.rejected) {
            this.findChoice(row, line, stock);
         }
      }

      this.shown.addAll(this.rows);
   }

   private void findChoice(Row row, String line, Map<StackKey, Long> stock) {
      if (row.kind() == 'I' && line.startsWith("I\t")) {
         try {
            String[] parts = line.split("\t", 3);
            if (parts.length < 3) {
               return;
            }

            StackKey missing = StackKey.decode(parts[1]);
            if (missing == null) {
               return;
            }

            long amount = 1L;
            int times = parts[2].indexOf('x');
            if (times > 0) {
               try {
                  amount = Long.parseLong(parts[2].substring(0, times).replace(",", "").replace(".", "").trim());
               } catch (NumberFormatException ignored) {
                  amount = 1L;
               }
            }

            IngredientChoices.Choice choice = IngredientChoices.forRejected(missing, amount, stock);
            if (choice != null) {
               this.choices.put(row, choice);
            }
         } catch (Throwable failure) {
            SccLog.caught("choice", "rejected order row", failure);
         }
      }
   }

   @Nullable
   private SccNetworkTerminalScreen<?> terminal() {
      Screen screen = this.parent;

      for (int depth = 0; depth < 3 && screen != null; depth++) {
         if (screen instanceof SccNetworkTerminalScreen<?> terminal) {
            return terminal;
         }

         screen = screen instanceof ReportScreen report ? report.parentScreen() : null;
      }

      return null;
   }

   private void reopen(StackKey key, long amount, boolean showPlan) {
      SccNetworkTerminalScreen<?> terminal = this.terminal();
      if (terminal != null && this.minecraft != null) {
         this.minecraft.setScreen(terminal);
         terminal.reopenOrder(key, amount, showPlan);
      }
   }

   private void openChoice(IngredientChoices.Choice choice, double mouseX, double mouseY) {
      this.choiceMenu.open(choice, mouseX, mouseY, this.width, this.height, new IngredientChoiceMenu.Listener() {
         @Override
         public void picked(IngredientChoices.Choice picked, @Nullable StackKey item) {
            IngredientChoices.pick(picked, item);
            if (NetworkReportScreen.this.terminal() != null) {
               NetworkReportScreen.this.reopen(picked.ordered(), picked.amount(), false);
            } else {
               NetworkReportScreen.this.note('G', Component.translatable("scc.gui.choice.saved").getString());
            }
         }

         @Override
         public void mixed(IngredientChoices.Choice mixed) {
            IngredientChoices.Mix mix = IngredientChoices.mix(mixed, TerminalStock.current());
            if (mix.ok() && mixed.terminal() != null) {
               IngredientChoices.send(mixed, mix);
               SccNetworkTerminalScreen<?> terminal = NetworkReportScreen.this.terminal();
               if (terminal != null && NetworkReportScreen.this.minecraft != null) {
                  NetworkReportScreen.this.minecraft.setScreen(terminal);
               } else {
                  NetworkReportScreen.this.onClose();
               }
            } else {
               NetworkReportScreen.this.note('B', Component.translatable("scc.gui.choice.short",
                     SccGui.num(mix.planned()), SccGui.num(mixed.amount())).getString());
            }
         }
      });
   }

   private void note(char kind, String text) {
      this.rows.add(0, new Row(kind, text, List.of()));
      this.scroll = 0;
      this.applyFilter();
   }

   @Nullable
   private Row rowAt(double mouseX, double mouseY) {
      int listTop = this.top + 36;
      int listBottom = this.top + this.panelH - 26;
      if (mouseY < listTop || mouseY >= listBottom || mouseX < this.left + 10 || mouseX >= this.left + this.panelW - 10) {
         return null;
      }

      int rowY = listTop - this.scroll;

      for (Row row : this.shown) {
         int height = this.heightOf(row);
         if (mouseY >= rowY && mouseY < rowY + height) {
            return row;
         }

         rowY += height;
      }

      return null;
   }

   public static void open(String title, List<String> lines) {
      Minecraft minecraft = Minecraft.getInstance();
      minecraft.setScreen(new NetworkReportScreen(title, lines, minecraft.screen));
   }

   private static Row parse(String line) {
      if (line != null && !line.isEmpty()) {
         char kind = line.charAt(0);
         String text = line.length() > 2 ? line.substring(2) : "";
         if (kind == 'I') {
            int tab = text.indexOf(9);
            if (tab < 0) {
               return new Row('T', text, List.of());
            }

            ItemStack icon = iconOf(text.substring(0, tab));
            return new Row('I', text.substring(tab + 1), icon.isEmpty() ? List.of() : List.of(icon));
         } else if (kind == 'D') {
            String[] parts = text.split("\t", -1);
            if (parts.length < 6) {
               return new Row('T', text, List.of());
            }

            int severity = 0;

            try {
               severity = Integer.parseInt(parts[0].trim());
            } catch (NumberFormatException ignored) {
               // A bad severity still shows the card, as info.
            }

            ItemStack icon = "-".equals(parts[1]) ? ItemStack.EMPTY : iconOf(parts[1]);
            return new Row(
               'D', parts[2], icon.isEmpty() ? List.of() : List.of(icon), severity, dash(parts[3]), dash(parts[4]), dash(parts[5])
            );
         } else if (kind == 'S') {
            String[] parts = text.split("\t", -1);
            int problems = 0;
            int warnings = 0;

            try {
               problems = Integer.parseInt(parts[0].trim());
               if (parts.length > 1) {
                  warnings = Integer.parseInt(parts[1].trim());
               }
            } catch (NumberFormatException ignored) {
               // Keep the zero counts when the summary line is malformed.
            }

            return new Row('S', "", List.of(), problems, String.valueOf(warnings), "", "");
         } else {
            if (kind != 'L') {
               return new Row(kind, text, List.of());
            }

            int tab = text.indexOf(9);
            if (tab < 0) {
               return new Row('T', text, List.of());
            }

            ArrayList<ItemStack> icons = new ArrayList<>();

            for (String id : text.substring(tab + 1).split(" ")) {
               if (!id.isBlank()) {
                  ItemStack icon = iconOf(id);
                  if (!icon.isEmpty()) {
                     icons.add(icon);
                  }

                  if (icons.size() >= 8) {
                     break;
                  }
               }
            }

            return new Row('L', text.substring(0, tab), icons);
         }
      } else {
         return new Row('T', "", List.of());
      }
   }

   private static String dash(String value) {
      return value != null && !"-".equals(value) ? value : "";
   }

   private static ItemStack iconOf(String id) {
      try {
         String cleaned = id.trim();
         int meta = cleaned.indexOf(126);
         if (meta > 0) {
            cleaned = cleaned.substring(0, meta);
         }

         ResourceLocation location = ResourceLocation.tryParse(cleaned);
         if (location == null) {
            return ItemStack.EMPTY;
         }

         Item item = BuiltInRegistries.ITEM.get(location);
         if (item != Items.AIR) {
            return new ItemStack(item);
         }

         Block block = BuiltInRegistries.BLOCK.get(location);
         ItemStack stack = new ItemStack(block);
         return stack.isEmpty() ? ItemStack.EMPTY : stack;
      } catch (Throwable ignored) {
         return ItemStack.EMPTY;
      }
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 460);
      this.panelH = Math.min(this.height - 20, 300);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.filter = new SearchBox(this.font, this.left + 10 + 3, this.top + 20, this.panelW - 20 - 6, 11, Component.translatable("scc.gui.report.filter"));
      this.filter.setMaxLength(48);
      this.filter.setValue(this.query);
      this.filter.history();
      this.filter.setResponder(value -> {
         this.query = value;
         this.scroll = 0;
         this.applyFilter();
      });
      this.addWidget(this.filter);
      this.filter.setFocused(false);
      this.setFocused(null);
      this.applyFilter();
      this.buttons.clear();
      this.buttons.add(new SccButton(Component.translatable("scc.gui.report.copy").getString(), () -> {
         if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(this.plainText());
            this.copied = true;
         }
      }).bounds(this.left + 10, this.top + this.panelH - 20, 70, 14).icon("copy"));
      SccButton problems = new SccButton(Component.translatable(this.problemsOnly ? "scc.gui.report.all" : "scc.gui.report.problems").getString(), () -> {
         this.problemsOnly = !this.problemsOnly;
         this.scroll = 0;
         this.rebuild();
      }).bounds(this.left + 10 + 76, this.top + this.panelH - 20, 84, 14).icon("warning");
      problems.selected = this.problemsOnly;
      this.buttons.add(problems);
      StackKey last = this.rejected ? IngredientChoices.lastItem() : null;
      if (last != null && this.terminal() != null) {
         long amount = IngredientChoices.lastAmount();
         this.buttons.add(new SccButton(Component.translatable("scc.gui.report.plan").getString(), () -> this.reopen(last, amount, true))
               .bounds(this.left + 10 + 166, this.top + this.panelH - 20, 90, 14)
               .icon("craft")
               .tooltip(Component.translatable("scc.gui.report.plan.tip").getString()));
      }

      this.buttons.add(new SccButton(Component.translatable(this.parent != null ? "scc.gui.report.back" : "scc.gui.report.close").getString(), this::onClose)
            .bounds(this.left + this.panelW - 10 - 54, this.top + this.panelH - 20, 54, 14)
            .icon(this.parent != null ? "arrow_left" : "close"));
   }

   private void rebuild() {
      this.applyFilter();
      if (this.minecraft != null) {
         this.rebuildWidgets();
      }
   }

   private void applyFilter() {
      this.textGen = SearchQuery.generation();
      this.textAt = Util.getMillis();
      SearchQuery.allowInline(3000000L);

      try {
         this.applyFilterNow();
      } finally {
         SearchQuery.endInline();
      }
   }

   private void applyFilterNow() {
      this.shown.clear();
      if (this.problemsOnly) {
         for (Row row : this.rows) {
            if (row.kind() == 'D' || row.kind() == 'S') {
               this.shown.add(row);
            }
         }

         this.scroll = Math.min(this.scroll, this.maxScroll());
      } else {
         SearchQuery parsed = SearchQuery.parse(this.query);
         this.textSlow = parsed.isSlow();
         if (parsed.isEmpty()) {
            this.shown.addAll(this.rows);
            this.scroll = Math.min(this.scroll, this.maxScroll());
         } else {
            Row heading = null;

            for (Row row : this.rows) {
               if (row.kind() == 'H') {
                  heading = row;
               } else {
                  ArrayList<Item> items = new ArrayList<>(row.icons().size());

                  for (ItemStack icon : row.icons()) {
                     items.add(icon.getItem());
                  }

                  if (parsed.matches(row.text() + " " + row.detail() + " " + row.fix(), items)) {
                     if (heading != null) {
                        this.shown.add(heading);
                        heading = null;
                     }

                     this.shown.add(row);
                  }
               }
            }

            this.scroll = Math.min(this.scroll, this.maxScroll());
         }
      }
   }

   @Override
   public void removed() {
      if (this.filter != null) {
         this.filter.remember();
      }

      super.removed();
   }

   public void onClose() {
      if (this.minecraft != null && this.parent != null) {
         this.minecraft.setScreen(this.parent);
      } else {
         super.onClose();
      }
   }

   private String plainText() {
      StringBuilder out = new StringBuilder(this.raw.size() * 48);

      for (Row row : this.rows) {
         if (row.kind() != 'S') {
            if (row.kind() == 'D') {
               out.append('[').append(Component.translatable(severityKey(row.sev())).getString()).append("] ").append(row.text()).append('\n');
               if (!row.detail().isEmpty()) {
                  out.append("      ").append(row.detail()).append('\n');
               }

               if (!row.fix().isEmpty()) {
                  out.append("   -> ").append(row.fix()).append('\n');
               }

               if (!row.where().isEmpty()) {
                  out.append("      @ ").append(row.where()).append('\n');
               }
            } else {
               if (row.kind() == 'H') {
                  out.append('\n');
               }

               out.append(row.kind() == 'H' ? "== " : "   ").append(row.text());
               if (!row.icons().isEmpty() && row.kind() == 'L') {
                  out.append("  [").append(row.icons().size()).append(" blocks]");
               }

               out.append('\n');
            }
         }
      }

      return out.toString();
   }

   private int heightOf(Row row) {
      if (row.kind() == 'D') {
         return this.cardHeight(row);
      } else if (row.kind() == 'S') {
         return 22;
      } else if (row.kind() == 'I' || row.kind() == 'L') {
         return 20;
      } else {
         return row.kind() == 'H' ? 17 : 11;
      }
   }

   private int cardHeight(Row row) {
      int textWidth = this.cardTextWidth(!row.icons().isEmpty());
      int height = 15;
      if (!row.detail().isEmpty()) {
         height += filled(this.wrapped(row.detail(), textWidth)) * 9;
      }

      if (!row.fix().isEmpty()) {
         height += 2 + Math.max(1, filled(this.wrapped(row.fix(), textWidth - 8))) * 9;
      }

      height += 6;
      return Math.max(height, 28);
   }

   private static int filled(List<String> lines) {
      int count = 0;

      for (String line : lines) {
         if (!line.isEmpty()) {
            count++;
         }
      }

      return count;
   }

   private int cardTextWidth(boolean hasIcon) {
      return this.panelW - 20 - 8 - (hasIcon ? 24 : 0) - 6;
   }

   private List<String> wrapped(String text, int width) {
      ArrayList<String> lines = new ArrayList<>();
      if (!text.isEmpty() && width > 8) {
         for (FormattedCharSequence sequence : this.font.split(Component.literal(text), width)) {
            StringBuilder line = new StringBuilder();
            sequence.accept((index, style, codePoint) -> {
               line.appendCodePoint(codePoint);
               return true;
            });
            lines.add(line.toString());
            if (lines.size() >= 4) {
               break;
            }
         }

         if (lines.isEmpty()) {
            lines.add(text);
         }

         return lines;
      } else {
         lines.add(text);
         return lines;
      }
   }

   private int totalHeight() {
      int height = 0;

      for (Row row : this.shown) {
         height += this.heightOf(row);
      }

      return height;
   }

   private int viewHeight() {
      return this.panelH - 36 - 26;
   }

   private int maxScroll() {
      return Math.max(0, this.totalHeight() - this.viewHeight());
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      if (SearchQuery.refilterDue(this.textSlow, this.textGen, this.textAt)) {
         this.applyFilter();
      }

      this.renderTransparentBackground(graphics);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
      graphics.drawString(this.font, this.title.getString(), this.left + 6, this.top + 4, SccGui.ACCENT, false);
      this.filter.renderInto(graphics, this.font, this.left + 10, this.top + 17, this.panelW - 20, 14, Component.translatable("scc.gui.report.filter").getString());
      int listTop = this.top + 36;
      int listBottom = this.top + this.panelH - 26;
      graphics.enableScissor(this.left, listTop, this.left + this.panelW, listBottom);
      int rowY = listTop - this.scroll;
      ItemStack hovered = ItemStack.EMPTY;

      for (Row row : this.shown) {
         int height = this.heightOf(row);
         if (rowY + height >= listTop && rowY <= listBottom) {
            ItemStack over = this.drawRow(graphics, row, rowY, mouseX, mouseY);
            if (!over.isEmpty()) {
               hovered = over;
            }
         }

         rowY += height;
      }

      if (this.shown.isEmpty()) {
         graphics.drawString(this.font, Component.translatable("scc.gui.report.nomatch").getString(), this.left + 10, listTop + 4, SccGui.MUTED, false);
      }

      graphics.disableScissor();
      if (this.maxScroll() > 0) {
         SccGui.verticalScrollbar(graphics, this.left + this.panelW - 5, listTop, this.viewHeight(), this.totalHeight(), 1, this.viewHeight(), this.scroll);
      }

      SccGui.hLine(graphics, this.left + 10, this.top + this.panelH - 24, this.panelW - 20, SccGui.BORDER);
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (this.copied) {
         graphics.drawString(this.font, Component.translatable("scc.gui.report.copied").getString(), this.left + 10 + 76, this.top + this.panelH - 17, SccGui.GOOD, false);
      }

      if (this.choiceMenu.isOpen()) {
         this.choiceMenu.render(graphics, this.font, mouseX, mouseY);
      } else if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         Row over = this.rejected ? this.rowAt(mouseX, mouseY) : null;
         if (over != null && this.choices.containsKey(over) && hovered.isEmpty()) {
            SccGui.tooltip(graphics, this.font, List.of(
                  Component.translatable("scc.gui.choice.title", RecipeUtil.nameOf(this.choices.get(over).missing())),
                  Component.translatable("scc.gui.choice.line.tip").withStyle(ChatFormatting.GRAY)
            ), mouseX, mouseY);
         } else if (!hovered.isEmpty()) {
            SccGui.renderItemTooltip(graphics, this.font, hovered, mouseX, mouseY);
         }
      }
   }

   private static int severityColor(int severity) {
      return switch (severity) {
         case 0 -> SccGui.GOOD;
         default -> SccGui.ACCENT;
         case 2 -> SccGui.WARN;
         case 3 -> SccGui.BAD;
      };
   }

   private static String severityKey(int severity) {
      return switch (severity) {
         case 0 -> "scc.diag.sev.ok";
         default -> "scc.diag.sev.info";
         case 2 -> "scc.diag.sev.warn";
         case 3 -> "scc.diag.sev.error";
      };
   }

   private ItemStack drawCard(GuiGraphics graphics, Row row, int y, int mouseX, int mouseY) {
      int x = this.left + 10;
      int width = this.panelW - 20;
      int height = this.cardHeight(row);
      int color = severityColor(row.sev());
      graphics.fill(x, y, x + width, y + height - 3, SccGui.PANEL);
      graphics.fill(x, y, x + 3, y + height - 3, color);
      SccGui.hLine(graphics, x + 3, y + height - 4, width - 3, SccGui.BORDER);
      int textX = x + 8;
      ItemStack hovered = ItemStack.EMPTY;
      if (!row.icons().isEmpty()) {
         ItemStack icon = row.icons().get(0);
         SccGui.slot(graphics, textX, y + 4);
         graphics.renderItem(icon, textX + 1, y + 5);
         if (over(mouseX, mouseY, textX, y + 4, 18, 18)) {
            hovered = icon;
         }

         textX += 24;
      }

      int textWidth = this.left + this.panelW - 10 - 6 - textX;
      int textY = y + 5;
      graphics.drawString(this.font, this.font.plainSubstrByWidth(row.text(), textWidth), textX, textY, color, false);
      textY += 9;

      for (String line : this.wrapped(row.detail(), textWidth)) {
         if (!line.isEmpty()) {
            graphics.drawString(this.font, line, textX, textY, SccGui.MUTED, false);
            textY += 9;
         }
      }

      if (!row.fix().isEmpty()) {
         textY += 2;
         graphics.drawString(this.font, ">", textX, textY, SccGui.ACCENT, false);

         for (String line : this.wrapped(row.fix(), textWidth - 8)) {
            if (!line.isEmpty()) {
               graphics.drawString(this.font, line, textX + 8, textY, SccGui.ACCENT, false);
               textY += 9;
            }
         }
      }

      if (!row.where().isEmpty()) {
         String where = Component.translatable("scc.diag.at", row.where()).getString();
         int whereWidth = this.font.width(where);
         if (whereWidth < textWidth - 40) {
            graphics.drawString(this.font, where, this.left + this.panelW - 10 - 6 - whereWidth, y + 5, SccGui.MUTED, false);
         }
      }

      return hovered;
   }

   private void drawSummary(GuiGraphics graphics, Row row, int y) {
      int x = this.left + 10;
      int severity = row.sev();
      int problems = 0;

      try {
         problems = Integer.parseInt(row.detail());
      } catch (NumberFormatException ignored) {
         // A summary without a problem count still shows its severity.
      }

      String text = severity == 0 && problems == 0
         ? Component.translatable("scc.diag.sum.clean").getString()
         : Component.translatable("scc.diag.sum", severity, problems).getString();
      int color = severity > 0 ? SccGui.BAD : (problems > 0 ? SccGui.WARN : SccGui.GOOD);
      graphics.fill(x, y + 2, x + this.panelW - 20, y + 17, SccGui.HEADER);
      graphics.fill(x, y + 2, x + 3, y + 17, color);
      graphics.drawString(this.font, this.font.plainSubstrByWidth(text, this.panelW - 20 - 14), x + 8, y + 6, color, false);
   }

   private ItemStack drawRow(GuiGraphics graphics, Row row, int y, int mouseX, int mouseY) {
      int x = this.left + 10;
      switch (row.kind()) {
         case 'B':
            graphics.drawString(this.font, this.clip(row.text()), x, y, SccGui.BAD, false);
            break;
         case 'C':
         case 'E':
         case 'F':
         case 'J':
         case 'K':
         case 'N':
         case 'O':
         case 'P':
         case 'Q':
         case 'R':
         default:
            graphics.drawString(this.font, this.clip(row.text()), x, y, SccGui.TEXT, false);
            break;
         case 'D':
            return this.drawCard(graphics, row, y, mouseX, mouseY);
         case 'G':
            graphics.drawString(this.font, this.clip(row.text()), x, y, SccGui.GOOD, false);
            break;
         case 'H':
            graphics.drawString(this.font, this.clip(row.text()), x, y + 3, SccGui.ACCENT, false);
            SccGui.hLine(graphics, x, y + 13, this.panelW - 20, SccGui.BORDER);
            break;
         case 'I':
            ItemStack hovered = ItemStack.EMPTY;
            IngredientChoices.Choice choice = this.choices.get(row);
            int textWidth = this.panelW - 20 - 18 - 6;
            if (choice != null) {
               if (!this.choiceMenu.isOpen() && over(mouseX, mouseY, x, y, this.panelW - 20, 20)) {
                  graphics.fill(x - 2, y - 1, x + this.panelW - 20, y + 18 + 1, SccGui.ROW_HOVER);
               }

               String label = Component.translatable("scc.gui.choice.row").getString();
               int labelWidth = this.font.width(label);
               int labelX = this.left + this.panelW - 10 - labelWidth - 4;
               SccGui.glyph(graphics, "category", labelX - 12, y + 5, 8, 8, SccGui.ACCENT);
               graphics.drawString(this.font, label, labelX, y + 5, SccGui.ACCENT, false);
               textWidth -= labelWidth + 20;
            }

            if (!row.icons().isEmpty()) {
               ItemStack icon = row.icons().get(0);
               SccGui.slot(graphics, x, y);
               graphics.renderItem(icon, x + 1, y + 1);
               if (over(mouseX, mouseY, x, y, 18, 18)) {
                  hovered = icon;
               }
            }

            graphics.drawString(this.font, this.font.plainSubstrByWidth(row.text(), textWidth), x + 18 + 6, y + 5, SccGui.TEXT, false);
            return hovered;
         case 'L':
            graphics.drawString(this.font, this.font.plainSubstrByWidth(row.text(), this.panelW - 20 - 160), x, y + 5, SccGui.TEXT, false);
            ItemStack linkHover = ItemStack.EMPTY;
            int iconX = this.left + this.panelW - 10 - row.icons().size() * 18;

            for (ItemStack icon : row.icons()) {
               SccGui.slot(graphics, iconX, y);
               graphics.renderItem(icon, iconX + 1, y + 1);
               if (over(mouseX, mouseY, iconX, y, 18, 18)) {
                  linkHover = icon;
               }

               iconX += 18;
            }

            return linkHover;
         case 'M':
            graphics.drawString(this.font, this.clip(row.text()), x, y, SccGui.MUTED, false);
            break;
         case 'S':
            this.drawSummary(graphics, row, y);
            return ItemStack.EMPTY;
      }

      return ItemStack.EMPTY;
   }

   private String clip(String text) {
      return this.font.plainSubstrByWidth(text, this.panelW - 20 - 6);
   }

   private static boolean over(int mouseX, int mouseY, int x, int y, int width, int height) {
      return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.choiceMenu.isOpen()) {
         return this.choiceMenu.mouseScrolled(scrollY);
      }

      this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)(scrollY * 11.0 * 3.0)));
      return true;
   }

   @Override
   protected boolean modalOpen() {
      return this.choiceMenu.isOpen();
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.choiceMenu.isOpen()) {
         return this.choiceMenu.mouseClicked(mouseX, mouseY);
      }

      if (this.rejected && button == 0) {
         Row row = this.rowAt(mouseX, mouseY);
         IngredientChoices.Choice choice = row == null ? null : this.choices.get(row);
         if (choice != null) {
            SccButton.clickSound();
            this.openChoice(choice, mouseX, mouseY);
            return true;
         }
      }

      for (SccButton button0 : this.buttons) {
         if (button0.click(mouseX, mouseY)) {
            return true;
         }
      }

      if (over((int)mouseX, (int)mouseY, this.left + 10, this.top + 17, this.panelW - 20, 14)) {
         this.filter.setFocused(true);
         this.setFocused(this.filter);
         this.filter.clickAt(this.font, mouseX, this.left + 10, this.panelW - 20, hasShiftDown());
         return true;
      } else {
         this.filter.setFocused(false);
         if (this.maxScroll() > 0 && over((int)mouseX, (int)mouseY, this.left + this.panelW - 6, this.top + 36, 6, this.viewHeight())) {
            this.dragBar = true;
            this.dragTo(mouseY);
            return true;
         } else {
            return super.sccMouseClicked(mouseX, mouseY, button);
         }
      }
   }

   @Override
   protected boolean sccMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
      if (this.dragBar) {
         this.dragTo(mouseY);
         return true;
      } else {
         return super.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
      }
   }

   @Override
   protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
      this.dragBar = false;
      return super.sccMouseReleased(mouseX, mouseY, button);
   }

   private void dragTo(double mouseY) {
      int view = this.viewHeight();
      if (view > 0) {
         double ratio = (mouseY - (this.top + 36)) / view;
         this.scroll = (int)Math.max(0L, Math.min(this.maxScroll(), Math.round(ratio * this.maxScroll())));
      }
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.choiceMenu.isOpen() && keyCode == 256) {
         this.choiceMenu.close();
         return true;
      }

      if (this.filter.isFocused()) {
         if (keyCode == 256) {
            this.filter.setFocused(false);
            this.setFocused(null);
            return true;
         }

         if (this.filter.keyPressed(keyCode, scanCode, modifiers) || this.filter.canConsumeInput()) {
            return true;
         }
      }

      if (keyCode == 267) {
         this.scroll = Math.min(this.maxScroll(), this.scroll + this.viewHeight());
         return true;
      } else if (keyCode == 266) {
         this.scroll = Math.max(0, this.scroll - this.viewHeight());
         return true;
      } else if (keyCode == 268) {
         this.scroll = 0;
         return true;
      } else if (keyCode == 269) {
         this.scroll = this.maxScroll();
         return true;
      } else {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
   }

   @Override
   public boolean charTyped(char codePoint, int modifiers) {
      return this.filter.isFocused() ? this.filter.charTyped(codePoint, modifiers) : super.charTyped(codePoint, modifiers);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private record Row(char kind, String text, List<ItemStack> icons, int sev, String detail, String fix, String where) {
      Row(char kind, String text, List<ItemStack> icons) {
         this(kind, text, icons, 0, "", "", "");
      }
   }
}
