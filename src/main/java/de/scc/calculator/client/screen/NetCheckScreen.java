package de.scc.calculator.client.screen;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.client.LocateOverlay;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.NetCheck;
import de.scc.calculator.network.payload.NetCheckPayload;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent.Action;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;

/**
 * Network-check viewer, ported from the original {@code NetCheckScreen}.
 *
 * <p>Keeps the panel layout, the severity-sorted list, the summary bar, the
 * 26-pixel rows with item icon, location and mark button, the 5-second refresh,
 * the scroll wheel and the copy/refresh/close buttons.</p>
 *
 * <p>Adaptations: {@code PacketDistributor} becomes
 * {@link PlatformNetworkClient#sendToServer}. Box markers are restored through
 * {@link LocateOverlay#mark}; {@code AsleepMarker.markOne} (beam markers) is not
 * part of this port, so that case only announces the coordinates in chat.
 * Marking still announces the coordinates and closes the window. Everything
 * else is the original logic.</p>
 */
public class NetCheckScreen extends SccPanelScreen {
   private static final int ROW_H = 26;
   private static final int TOP_PAD = 38;
   private static final int BOTTOM_PAD = 24;
   private static final long REFRESH_MS = 5000L;
   @Nullable
   private final Screen parent;
   private final BlockPos pos;
   private final int via;
   private List<NetCheck.Entry> entries = List.of();
   private int nodes = -2;
   private long askedAt;
   private long gotAt;
   private int scroll;
   private boolean copied;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<SccButton> markButtons = new ArrayList<>();
   private final List<NetCheck.Entry> markFor = new ArrayList<>();

   private NetCheckScreen(@Nullable Screen parent, BlockPos pos, int via) {
      super(Component.translatable("scc.netcheck.title"));
      this.parent = parent;
      this.pos = pos.immutable();
      this.via = via;
   }

   public static void openFromTerminal(Screen parent, BlockPos pos) {
      Minecraft.getInstance().setScreen(new NetCheckScreen(parent, pos, NetCheckPayload.VIA_TERMINAL));
   }

   public static void openAtBlock(@Nullable Screen parent, BlockPos pos) {
      Minecraft.getInstance().setScreen(new NetCheckScreen(parent, pos, NetCheckPayload.VIA_BLOCK));
   }

   public static void receive(NetCheckPayload payload) {
      if (Minecraft.getInstance().screen instanceof NetCheckScreen screen) {
         if (screen.pos.equals(payload.pos()) && screen.via == payload.via()) {
            screen.nodes = payload.nodes();
            screen.entries = sorted(payload.entries());
            screen.gotAt = Util.getMillis();
            SuperCoolCalculator.LOGGER.info("[ui] netcheck: {} finding(s), {} blocks", screen.entries.size(), screen.nodes);
         }
      }
   }

   private void ask() {
      this.askedAt = Util.getMillis();
      PlatformNetworkClient.sendToServer(NetCheckPayload.ask(this.pos, this.via));
   }

   private static List<NetCheck.Entry> sorted(List<NetCheck.Entry> entries) {
      ArrayList<NetCheck.Entry> sorted = new ArrayList<>(entries);
      sorted.sort(Comparator.<NetCheck.Entry>comparingInt(entry -> -entry.sev()).thenComparingDouble(NetCheckScreen::distance));
      return sorted;
   }

   private static double distance(NetCheck.Entry entry) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (entry.pos() == null) {
         return -1.0;
      } else if (player == null) {
         return 0.0;
      } else {
         return !player.level().dimension().location().toString().equals(entry.dim())
               ? 1.0E12
               : Math.sqrt(player.blockPosition().distSqr(entry.pos()));
      }
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 340);
      this.panelH = Math.min(this.height - 20, 260);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      int buttonsY = this.top + this.panelH - 20;
      this.buttons.add(new SccButton(Component.translatable("scc.netcheck.refresh").getString(), this::ask)
            .bounds(this.left + 6, buttonsY, 70, 15).icon("cycle"));
      this.buttons.add(new SccButton(Component.translatable("scc.gui.report.copy").getString(), this::copy)
            .bounds(this.left + 80, buttonsY, 70, 15).icon("copy"));
      this.buttons.add(new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
            .bounds(this.left + this.panelW - 66, buttonsY, 60, 15).icon("close"));
      if (this.nodes == -2 || this.askedAt == 0L) {
         this.ask();
      }
   }

   private void copy() {
      StringBuilder text = new StringBuilder();
      text.append(this.title.getString()).append('\n');

      for (NetCheck.Entry entry : this.entries) {
         text.append('[').append(Component.translatable(sevKey(entry.sev())).getString()).append("] ").append(entry.head().getString());
         if (entry.pos() != null) {
            text.append(" @ ").append(at(entry.pos())).append(' ').append(entry.dim());
         }

         text.append("\n  ").append(entry.detail().getString()).append("\n  > ").append(entry.fix().getString()).append('\n');
      }

      if (this.minecraft != null) {
         this.minecraft.keyboardHandler.setClipboard(text.toString());
      }

      this.copied = true;
   }

   public void onClose() {
      if (this.minecraft != null && this.parent != null) {
         this.minecraft.setScreen(this.parent);
      } else {
         super.onClose();
      }
   }

   public boolean isPauseScreen() {
      return false;
   }

   private static int sevColor(int severity) {
      return switch (severity) {
         case 0 -> SccGui.GOOD;
         default -> SccGui.ACCENT;
         case 2 -> SccGui.WARN;
         case 3 -> SccGui.BAD;
      };
   }

   private static String sevKey(int severity) {
      return switch (severity) {
         case 0 -> "scc.diag.sev.ok";
         default -> "scc.diag.sev.info";
         case 2 -> "scc.diag.sev.warn";
         case 3 -> "scc.diag.sev.error";
      };
   }

   private String clip(String text, int width) {
      return this.font.width(text) <= width
            ? text
            : this.font.plainSubstrByWidth(text, Math.max(0, width - this.font.width("…"))) + "…";
   }

   private static String at(BlockPos pos) {
      return pos.getX() + " " + pos.getY() + " " + pos.getZ();
   }

   private static ItemStack icon(String id) {
      ResourceLocation location = ResourceLocation.tryParse(id);
      return location != null && BuiltInRegistries.ITEM.containsKey(location)
            ? new ItemStack(BuiltInRegistries.ITEM.get(location)) : ItemStack.EMPTY;
   }

   private int listTop() {
      return this.top + TOP_PAD;
   }

   private int visibleRows() {
      return Math.max(1, (this.panelH - TOP_PAD - BOTTOM_PAD) / ROW_H);
   }

   private String whereText(NetCheck.Entry entry) {
      if (entry.pos() == null) {
         return "";
      }

      double distance = distance(entry);
      String where = distance >= 1.0E11
            ? Component.translatable("scc.netcheck.otherdim").getString()
            : (distance < 6.0 ? Component.translatable("scc.netcheck.here").getString() : Math.round(distance) + " m");
      return at(entry.pos()) + "  " + where;
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      long now = Util.getMillis();
      if (this.askedAt > 0L && now - this.askedAt > REFRESH_MS) {
         this.ask();
      }

      this.renderTransparentBackground(graphics);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
      graphics.drawString(this.font, this.title.getString(), this.left + 6, this.top + 4, SccGui.ACCENT, false);
      if (this.nodes >= 0) {
         String blocks = Component.translatable("scc.netcheck.blocks", this.nodes).getString();
         graphics.drawString(this.font, blocks, this.left + this.panelW - 6 - this.font.width(blocks),
               this.top + 4, SccGui.MUTED, false);
      }

      this.drawSummary(graphics);
      this.markButtons.clear();
      this.markFor.clear();
      List<Component> hover = null;
      int rows = this.visibleRows();
      int maxScroll = Math.max(0, this.entries.size() - rows);
      if (this.scroll > maxScroll) {
         this.scroll = maxScroll;
      }

      int rowY = this.listTop();
      if (this.nodes >= 0 && this.entries.isEmpty()) {
         this.drawAllOk(graphics, rowY);
      } else if (this.nodes == -1) {
         graphics.drawString(this.font, Component.translatable("scc.netcheck.nonet").getString(),
               this.left + 10, rowY + 6, SccGui.MUTED, false);
      }

      for (int index = this.scroll; index < this.entries.size() && index < this.scroll + rows; index++) {
         NetCheck.Entry entry = this.entries.get(index);
         boolean over = mouseX >= this.left + 4 && mouseX < this.left + this.panelW - 8
               && mouseY >= rowY && mouseY < rowY + ROW_H - 2;
         List<Component> tip = this.drawRow(graphics, entry, index, rowY, mouseX, mouseY, over);
         if (tip != null) {
            hover = tip;
         }

         rowY += ROW_H;
      }

      if (maxScroll > 0) {
         SccGui.verticalScrollbar(graphics, this.left + this.panelW - 6, this.listTop(), rows * ROW_H,
               this.entries.size(), 1, rows, this.scroll);
      }

      SccGui.hLine(graphics, this.left + 4, this.top + this.panelH - BOTTOM_PAD, this.panelW - 8, SccGui.BORDER);
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      SccButton.renderAll(this.markButtons, graphics, this.font, mouseX, mouseY);
      if (this.copied) {
         graphics.drawString(this.font, Component.translatable("scc.gui.report.copied").getString(),
               this.left + 156, this.top + this.panelH - 16, SccGui.GOOD, false);
      } else if (this.gotAt > 0L) {
         String updated = Component.translatable("scc.netcheck.updated", (now - this.gotAt) / 1000L).getString();
         SccGui.fitted(graphics, this.font, updated, this.left + 156, this.top + this.panelH - 16,
               this.panelW - 230, SccGui.MUTED);
      }

      for (SccButton button : this.markButtons) {
         if (button != null && button.isOver(mouseX, mouseY)) {
            hover = List.of(Component.literal(button.tooltip).withStyle(ChatFormatting.GRAY));
         }
      }

      if (hover != null) {
         SccGui.tooltip(graphics, this.font, hover, mouseX, mouseY);
      } else {
         SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY);
      }
   }

   private void drawSummary(GuiGraphics graphics) {
      int x = this.left + 4;
      int y = this.top + 18;
      int width = this.panelW - 8;
      int errors = 0;
      int warnings = 0;
      int notes = 0;

      for (NetCheck.Entry entry : this.entries) {
         if (entry.sev() == NetCheck.ERROR) {
            errors++;
         } else if (entry.sev() == NetCheck.WARN) {
            warnings++;
         } else {
            notes++;
         }
      }

      int color = this.nodes < 0 ? SccGui.MUTED
            : (errors > 0 ? SccGui.BAD : (warnings > 0 ? SccGui.WARN : SccGui.GOOD));
      graphics.fill(x, y, x + width, y + 15, SccGui.HEADER);
      graphics.fill(x, y, x + 3, y + 15, color);
      String text;
      if (this.nodes == -2) {
         text = Component.translatable("scc.netcheck.loading").getString();
      } else if (this.nodes == -1) {
         text = Component.translatable("scc.netcheck.nonet").getString();
      } else if (this.entries.isEmpty()) {
         text = Component.translatable("scc.netcheck.ok.head").getString();
      } else {
         text = Component.translatable("scc.netcheck.sum", errors, warnings, notes).getString();
      }

      SccGui.fitted(graphics, this.font, text, x + 8, y + 4, width - 12, color);
   }

   private void drawAllOk(GuiGraphics graphics, int y) {
      int x = this.left + 4;
      int width = this.panelW - 8;
      graphics.fill(x, y, x + width, y + 40, SccGui.PANEL);
      graphics.fill(x, y, x + 3, y + 40, SccGui.GOOD);
      SccGui.glyph(graphics, "check", x + 10, y + 12, 16, 16, SccGui.GOOD);
      graphics.drawString(this.font, Component.translatable("scc.netcheck.ok.head").getString(),
            x + 32, y + 9, SccGui.GOOD, false);
      SccGui.fitted(graphics, this.font, Component.translatable("scc.netcheck.ok.why", this.nodes).getString(),
            x + 32, y + 22, width - 40, SccGui.MUTED);
   }

   @Nullable
   private List<Component> drawRow(GuiGraphics graphics, NetCheck.Entry entry, int index, int y,
                                   int mouseX, int mouseY, boolean over) {
      int x = this.left + 4;
      int width = this.panelW - 8 - (this.entries.size() > this.visibleRows() ? 6 : 0);
      int color = sevColor(entry.sev());
      graphics.fill(x, y, x + width, y + ROW_H - 2, SccGui.PANEL);
      if (over) {
         graphics.fill(x, y, x + width, y + ROW_H - 2, SccGui.ROW_ALT);
      }

      graphics.fill(x, y, x + 3, y + ROW_H - 2, color);
      ItemStack icon = icon(entry.icon());
      if (!icon.isEmpty()) {
         graphics.renderItem(icon, x + 6, y + 4);
      }

      int textX = x + 26;
      int right = x + width - 4;
      if (entry.pos() != null && entry.mark() != NetCheck.MARK_NONE) {
         String label = Component.translatable("scc.netcheck.mark").getString();
         int buttonWidth = Math.max(44, this.font.width(label) + 20);
         SccButton button = new SccButton(label, () -> this.mark(entry))
               .bounds(right - buttonWidth, y + 6, buttonWidth, 13).icon("eye");
         button.tooltip = Component.translatable(
               entry.mark() == NetCheck.MARK_BEAM ? "scc.netcheck.mark.beam.tip" : "scc.netcheck.mark.tip").getString();
         this.markButtons.add(button);
         this.markFor.add(entry);
         right -= buttonWidth + 4;
      }

      String where = this.whereText(entry);
      int whereWidth = where.isEmpty() ? 0 : Math.min(this.font.width(where), 110);
      if (whereWidth > 0) {
         SccGui.fitted(graphics, this.font, where, right - whereWidth, y + 9, whereWidth, SccGui.MUTED);
         right -= whereWidth + 6;
      }

      graphics.drawString(this.font, this.clip(entry.head().getString(), right - textX), textX, y + 3, color, false);
      graphics.drawString(this.font, this.clip(entry.detail().getString(), right - textX), textX, y + 14, SccGui.MUTED, false);
      if (!over) {
         return null;
      }

      for (SccButton button : this.markButtons) {
         if (button.isOver(mouseX, mouseY)) {
            return null;
         }
      }

      ArrayList<Component> tip = new ArrayList<>();
      tip.add(entry.head().copy().withStyle(style -> style.withColor(color & 16777215)));
      tip.add(Component.literal("[" + Component.translatable(sevKey(entry.sev())).getString() + "]").withStyle(ChatFormatting.DARK_GRAY));
      tip.add(entry.detail().copy().withStyle(ChatFormatting.GRAY));
      if (!entry.fix().getString().isBlank()) {
         tip.add(Component.literal("> ").append(entry.fix()).withStyle(ChatFormatting.AQUA));
      }

      if (entry.pos() != null) {
         tip.add(Component.translatable("scc.diag.at", at(entry.pos()) + " (" + entry.dim() + ")").withStyle(ChatFormatting.DARK_GRAY));
      }

      return tip;
   }

   private void mark(NetCheck.Entry entry) {
      if (entry.pos() != null) {
         Minecraft minecraft = Minecraft.getInstance();
         if (entry.mark() != NetCheck.MARK_BEAM) {
            // AsleepMarker (the beam marker) is not ported; the box marker is.
            LocateOverlay.mark(entry.dim(), entry.pos());
         }

         if (minecraft.player != null) {
            String where = at(entry.pos());
            MutableComponent coordinates = Component.literal(where)
                  .withStyle(style -> style.withColor(ChatFormatting.YELLOW)
                        .withClickEvent(new ClickEvent(Action.COPY_TO_CLIPBOARD, where))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                              Component.translatable("scc.asleep.copy", where))));
            minecraft.player.displayClientMessage(
                  Component.translatable("scc.netcheck.marked", entry.head(), coordinates).withStyle(ChatFormatting.AQUA), false);
         }

         SuperCoolCalculator.LOGGER.info("[ui] netcheck: marked {} at {} ({})",
               entry.head().getString(), entry.pos(), entry.mark() == NetCheck.MARK_BEAM ? "beam" : "box");
         if (this.parent instanceof AbstractContainerScreen && minecraft.player != null) {
            minecraft.player.closeContainer();
         } else {
            minecraft.setScreen(null);
         }
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (button == 0) {
         for (SccButton candidate : this.buttons) {
            if (candidate.click(mouseX, mouseY)) {
               return true;
            }
         }

         for (SccButton candidate : new ArrayList<>(this.markButtons)) {
            if (candidate.click(mouseX, mouseY)) {
               return true;
            }
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int maxScroll = Math.max(0, this.entries.size() - this.visibleRows());
      this.scroll = Math.max(0, Math.min(maxScroll, this.scroll - (int)Math.signum(scrollY)));
      return true;
   }

   public static int devCount() {
      return Minecraft.getInstance().screen instanceof NetCheckScreen screen && screen.nodes >= 0
            ? screen.entries.size() : -1;
   }

   public static boolean devMarkKind(byte mark) {
      if (Minecraft.getInstance().screen instanceof NetCheckScreen screen) {
         for (NetCheck.Entry entry : screen.entries) {
            if (entry.pos() != null && entry.mark() == mark) {
               screen.mark(entry);
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   public static boolean devMark(int index) {
      if (Minecraft.getInstance().screen instanceof NetCheckScreen screen) {
         if (index >= 0 && index < screen.markFor.size()) {
            screen.mark(screen.markFor.get(index));
            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }
}
