package de.scc.calculator.client.screen;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.client.LocateOverlay;
import de.scc.calculator.client.MachineStatusClient;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Machine overview of a network terminal, ported from SCC 1.7.1.
 *
 * <p>Preserved: header summary, filter and sort cycles, scrolling list, row
 * icons and state colours, tooltips and the click gestures. Fabric
 * adaptations:</p>
 * <ul>
 *   <li>{@code NetworkTerminalScreen} is {@link SccNetworkTerminalScreen}; the
 *       terminal position comes from the open menu.</li>
 *   <li>Marking a machine restores the world marker through
 *       {@link LocateOverlay#mark} and closes the screen through
 *       {@link LocateOverlay#closeAll}, like the original.</li>
 *   <li>The terminal's jobs overlay is private and has no job-detail
 *       selection, so a right-click returns to the terminal without opening the
 *       order detail.</li>
 * </ul>
 */
public class MachineOverviewScreen extends SccPanelScreen {
   private static final int ROW = 24;
   private static final int HEAD = 42;
   private static final int FOOT = 26;
   private static int filter;
   private static int sort;
   private static final String[] FILTERS = new String[]{"all", "blocked", "working", "free", "unloaded"};
   private static final String[] SORTS = new String[]{"state", "name", "near"};
   private final SccNetworkTerminalScreen<?> parent;
   private final BlockPos terminal;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<MachineStatusClient.Entry> shown = new ArrayList<>();
   private int listX;
   private int listY;
   private int listW;
   private int listH;
   private int scroll;
   private int builtRevision = Integer.MIN_VALUE;
   private int builtFilter = -1;
   private int builtSort = -1;
   private BlockPos builtPlayer;

   public MachineOverviewScreen(SccNetworkTerminalScreen<?> parent, BlockPos terminal) {
      super(Component.translatable("scc.gui.machines.title"));
      this.parent = parent;
      this.terminal = terminal;
   }

   public static void open(SccNetworkTerminalScreen<?> parent) {
      BlockPos terminal = parent.getMenu().pos();
      MachineStatusClient.pollList(terminal, true);
      Minecraft.getInstance().setScreen(new MachineOverviewScreen(parent, terminal));
      SuperCoolCalculator.LOGGER.info("[ui] machine overview opened at {}", terminal.toShortString());
   }

   private static String tr(String key, Object... args) {
      return Component.translatable(key, args).getString();
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 16, 380);
      this.panelH = Math.min(this.height - 16, 280);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.listX = this.left + 6;
      this.listY = this.top + HEAD;
      this.listW = this.panelW - 12;
      this.listH = this.panelH - HEAD - FOOT;
      this.buttons.clear();
      this.buttons.add(new SccButton(tr("scc.gui.machines.sort." + SORTS[sort]), () -> {
         sort = (sort + 1) % SORTS.length;
         this.sccInit();
      }).bounds(this.left + 8, this.top + 22, 110, 14).icon("sort").tooltip(tr("scc.gui.machines.sort.tip")));
      SccButton filterButton = new SccButton(tr("scc.gui.machines.filter." + FILTERS[filter]), () -> {
         filter = (filter + 1) % FILTERS.length;
         this.scroll = 0;
         this.sccInit();
      }).bounds(this.left + 122, this.top + 22, 120, 14).icon("funnel").tooltip(tr("scc.gui.machines.filter.tip"));
      filterButton.selected = filter != 0;
      this.buttons.add(filterButton);
      this.buttons.add(
              new SccButton(Component.translatable("gui.done").getString(), this::onClose)
                      .bounds(this.left + this.panelW - 68, this.top + this.panelH - 20, 60, 16));
   }

   private static boolean passes(MachineStatusClient.Entry entry) {
      return switch (filter) {
         case 1 -> entry.state() == 2;
         case 2 -> entry.state() == 1;
         case 3 -> entry.state() == 0;
         case 4 -> entry.state() == 3;
         default -> true;
      };
   }

   private static int rank(MachineStatusClient.Entry entry) {
      return switch (entry.state()) {
         case 1 -> 1;
         case 2 -> 0;
         case 3 -> 2;
         default -> 3;
      };
   }

   private double distance(MachineStatusClient.Entry entry) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player == null) {
         return 0.0;
      }

      double distance = minecraft.player.position().distanceToSqr(Vec3.atCenterOf(entry.pc()));
      if (minecraft.level != null && !minecraft.level.dimension().location().toString().equals(entry.dim())) {
         distance += 1.0E12;
      }

      return distance;
   }

   /** Rebuilds only when the server list, the filter or the sort actually changed. */
   private void ensureList() {
      BlockPos player = Minecraft.getInstance().player == null
            ? BlockPos.ZERO : Minecraft.getInstance().player.blockPosition();
      if (MachineStatusClient.revision() == builtRevision && filter == builtFilter
            && sort == builtSort && (sort != 2 || player.equals(builtPlayer))) {
         return;
      }
      rebuildList();
   }

   private void rebuildList() {
      this.shown.clear();

      for (MachineStatusClient.Entry entry : MachineStatusClient.list()) {
         if (passes(entry)) {
            this.shown.add(entry);
         }
      }

      Comparator<MachineStatusClient.Entry> byName =
              Comparator.comparing(entry -> MachineStatusClient.name(entry).toLowerCase(Locale.ROOT));
      switch (sort) {
         case 1:
            this.shown.sort(byName.thenComparingInt(MachineOverviewScreen::rank));
            break;
         case 2:
            this.shown.sort(Comparator.comparingDouble(this::distance));
            break;
         default:
            this.shown.sort(Comparator.comparingInt(MachineOverviewScreen::rank).thenComparing(byName));
      }

      int maxScroll = Math.max(0, this.shown.size() - this.listH / ROW);
      this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));
      this.builtRevision = MachineStatusClient.revision();
      this.builtFilter = filter;
      this.builtSort = sort;
      this.builtPlayer = Minecraft.getInstance().player == null
            ? BlockPos.ZERO : Minecraft.getInstance().player.blockPosition();
   }

   private int rowAt(double mouseX, double mouseY) {
      if (!(mouseX < this.listX) && !(mouseX >= this.listX + this.listW)
              && !(mouseY < this.listY) && !(mouseY >= this.listY + this.listH)) {
         int row = (int) ((mouseY - this.listY) / (double) ROW) + this.scroll;
         return row >= 0 && row < this.shown.size() ? row : -1;
      } else {
         return -1;
      }
   }

   private String place(MachineStatusClient.Entry entry) {
      BlockPos machine = entry.machine();
      String place = machine.getX() + " " + machine.getY() + " " + machine.getZ();
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level != null && !minecraft.level.dimension().location().toString().equals(entry.dim())) {
         String dim = entry.dim();
         int colon = dim.indexOf(58);
         place = place + " (" + (colon >= 0 ? dim.substring(colon + 1) : dim) + ")";
      }

      return place;
   }

   @Override
   public void tick() {
      super.tick();
      MachineStatusClient.pollList(this.terminal, false);
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.renderBackground(graphics, mouseX, mouseY, partialTick);
      this.ensureList();
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 18);
      graphics.drawString(this.font, tr("scc.gui.machines.title"), this.left + 8, this.top + 6,
              SccGui.ACCENT, false);
      int[] states = new int[4];

      for (MachineStatusClient.Entry entry : MachineStatusClient.list()) {
         states[Math.max(0, Math.min(3, entry.state()))]++;
      }

      String summary = tr("scc.gui.machines.summary", states[1], states[2], states[0]);
      if (states[3] > 0) {
         summary = summary + " · " + tr("scc.gui.machines.summary.unloaded", states[3]);
      }

      int summaryWidth = this.font.width(summary);
      SccGui.clipped(graphics, this.font, summary,
              Math.max(this.left + 90, this.left + this.panelW - 8 - summaryWidth), this.top + 6,
              Math.min(summaryWidth, this.panelW - 98), SccGui.MUTED);
      SccGui.inset(graphics, this.listX, this.listY - 2, this.listW, this.listH + 4);
      ArrayList<String> notes = new ArrayList<>();
      if (!MachineStatusClient.listAnswered()) {
         notes.add(tr("scc.gui.jobs.detail.loading"));
      } else if (!MachineStatusClient.listOnline()) {
         notes.add(tr("scc.gui.machines.offline"));
      } else if (MachineStatusClient.list().isEmpty()) {
         notes.add(tr("scc.gui.machines.none"));
      } else if (this.shown.isEmpty()) {
         notes.add(tr("scc.gui.machines.none.filter"));
      }

      int noteY = this.listY + 8;

      for (String note : notes) {
         for (FormattedCharSequence line : this.font.split(Component.literal(note), this.listW - 16)) {
            graphics.drawString(this.font, line, this.listX + 8, noteY, SccGui.MUTED, false);
            noteY += 10;
         }
      }

      int hovered = this.rowAt(mouseX, mouseY);
      int rows = this.listH / ROW + 1;
      graphics.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);

      for (int row = 0; row < rows; row++) {
         int index = this.scroll + row;
         if (index >= this.shown.size()) {
            break;
         }

         MachineStatusClient.Entry entry = this.shown.get(index);
         int rowY = this.listY + row * ROW;
         if (index == hovered) {
            graphics.fill(this.listX + 1, rowY, this.listX + this.listW - 1, rowY + ROW, SccGui.ROW_HOVER);
         }

         int colour = MachineStatusClient.colour(entry.state());
         graphics.fill(this.listX + 1, rowY + 2, this.listX + 3, rowY + ROW - 2, colour);
         ItemStack icon = MachineStatusClient.icon(entry);
         if (!icon.isEmpty()) {
            graphics.renderItem(icon, this.listX + 6, rowY + 4);
         }

         String place = this.place(entry);
         int placeWidth = this.font.width(place);
         graphics.drawString(this.font, place, this.listX + this.listW - 6 - placeWidth, rowY + 3,
                 SccGui.MUTED, false);
         String name = MachineStatusClient.name(entry);
         if (!entry.label().isEmpty()) {
            name = entry.label() + " - " + name;
         }

         SccGui.clipped(graphics, this.font, name, this.listX + 26, rowY + 3,
                 this.listW - 26 - placeWidth - 12, SccGui.TEXT);
         String status = MachineStatusClient.text(entry).getString();
         Component held = MachineStatusClient.held(entry);
         if (held != null) {
            status = status + " · " + held.getString();
         }

         SccGui.clipped(graphics, this.font, status, this.listX + 26, rowY + 13, this.listW - 32, colour);
      }

      graphics.disableScissor();
      if (this.shown.size() > this.listH / ROW) {
         int total = this.shown.size();
         int bar = Math.max(10, this.listH * (this.listH / ROW) / total);
         int barY = this.listY + (this.listH - bar) * this.scroll / Math.max(1, total - this.listH / ROW);
         graphics.fill(this.listX + this.listW - 3, barY, this.listX + this.listW - 1, barY + bar, SccGui.MUTED);
      }

      String footer = MachineStatusClient.listTruncated()
              ? tr("scc.gui.machines.truncated") : tr("scc.gui.machines.help");
      SccGui.clipped(graphics, this.font, footer, this.left + 8, this.top + this.panelH - 16,
              this.panelW - 84, SccGui.MUTED);
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         if (hovered >= 0) {
            MachineStatusClient.Entry entry = this.shown.get(hovered);
            ArrayList<Component> lines = new ArrayList<>(6);
            lines.add(Component.literal(MachineStatusClient.name(entry)).withStyle(ChatFormatting.WHITE));
            lines.add(MachineStatusClient.text(entry).copy().withStyle(entry.state() == 2
                    ? ChatFormatting.GOLD : (entry.state() == 1 ? ChatFormatting.GREEN : ChatFormatting.GRAY)));
            Component held = MachineStatusClient.held(entry);
            if (held != null) {
               lines.add(held.copy().withStyle(ChatFormatting.AQUA));
            }

            lines.add(Component.translatable("scc.gui.machines.pos", this.place(entry)).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("scc.gui.machines.row.mark").withStyle(ChatFormatting.DARK_GRAY));
            if (entry.job() != 0L) {
               lines.add(Component.translatable("scc.gui.machines.row.job").withStyle(ChatFormatting.DARK_GRAY));
            }

            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         }
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton button1 : this.buttons) {
         if (button1.click(mouseX, mouseY)) {
            return true;
         }
      }

      int row = this.rowAt(mouseX, mouseY);
      if (row >= 0) {
         MachineStatusClient.Entry entry = this.shown.get(row);
         SccButton.clickSound();
         if (button == 1) {
            if (entry.job() != 0L) {
               this.openJob(entry);
            }

            return true;
         } else {
            this.mark(entry);
            return true;
         }
      } else {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY != 0.0) {
         this.scroll = Math.max(0, this.scroll + (scrollY > 0.0 ? -1 : 1));
         return true;
      } else {
         return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
      }
   }

   private void mark(MachineStatusClient.Entry entry) {
      LocateOverlay.mark(entry.dim(), entry.machine());
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         minecraft.player.displayClientMessage(
                 Component.translatable("scc.gui.jobs.detail.marked",
                         MachineStatusClient.name(entry) + " (" + this.place(entry) + ")")
                         .withStyle(ChatFormatting.AQUA), false);
      }

      SuperCoolCalculator.LOGGER.info("[ui] machine overview: marked {} at {}",
              MachineStatusClient.name(entry), this.place(entry));
      LocateOverlay.closeAll();
   }

   private void openJob(MachineStatusClient.Entry entry) {
      Minecraft.getInstance().setScreen(this.parent);
      // shortcut: the port terminal keeps its jobs overlay private and has no job-detail selection.
      SuperCoolCalculator.LOGGER.info("[ui] machine overview: requested job {} of {}",
              entry.job(), MachineStatusClient.name(entry));
   }

   @Override
   public void onClose() {
      Minecraft.getInstance().setScreen(this.parent);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   public static void dev(String command) {
      Minecraft minecraft = Minecraft.getInstance();
      String[] parts = command.split(",");
      if ("open".equals(parts[0])) {
         if (minecraft.screen instanceof SccNetworkTerminalScreen<?> terminal) {
            open(terminal);
         } else {
            SuperCoolCalculator.LOGGER.info("[ui] machines open: no terminal open ({})", minecraft.screen);
         }
      } else if (minecraft.screen instanceof MachineOverviewScreen screen) {
         int value = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
         switch (parts[0]) {
            case "filter":
               filter = Math.max(0, Math.min(FILTERS.length - 1, value));
               screen.sccInit();
               break;
            case "sort":
               sort = Math.max(0, Math.min(SORTS.length - 1, value));
               screen.sccInit();
               break;
            case "row":
               screen.rebuildList();
               if (value < screen.shown.size()) {
                  screen.mark(screen.shown.get(value));
               }

               return;
            case "job":
               screen.rebuildList();
               if (value < screen.shown.size()) {
                  screen.openJob(screen.shown.get(value));
               }

               return;
         }

         screen.rebuildList();
         StringBuilder listing = new StringBuilder();

         for (MachineStatusClient.Entry entry : screen.shown) {
            listing.append(MachineStatusClient.name(entry))
                    .append(" @")
                    .append(entry.machine().toShortString())
                    .append(" [")
                    .append(entry.state())
                    .append("] ")
                    .append(MachineStatusClient.text(entry).getString());
            Component held = MachineStatusClient.held(entry);
            if (held != null) {
               listing.append(" / ").append(held.getString());
            }

            listing.append(" | ");
         }

         SuperCoolCalculator.LOGGER.info("[ui] machines {} (filter {}, sort {}): {} of {}: {}",
                 command, FILTERS[filter], SORTS[sort], screen.shown.size(),
                 MachineStatusClient.list().size(), listing);
      } else {
         SuperCoolCalculator.LOGGER.info("[ui] machines {}: window not open", command);
      }
   }
}
