package de.scc.calculator.client.screen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Network tool report viewer, ported from SCC 1.6.5 {@code NetworkToolScreen}.
 *
 * <p>Keeps the original row parsing ({@code <tone>|<text>}), the tone colours,
 * the copy-to-clipboard action, the NetCheck shortcut, the close button, the
 * scrollbar and the mouse wheel.</p>
 *
 * <p>Omitted: the Constellation shortcut button
 * (NetworkToolScreen.java:58-65). It is gated behind the remembered
 * {@code Constellation.toolPos}, and the Constellation screen is not part of
 * the Fabric port, so there is no screen to open. The NetCheck shortcut keeps
 * the original position: it is read from the machine-written position row of
 * the report, which is the same block position the original remembered.</p>
 */
public class NetworkToolScreen extends SccPanelScreen {
   private final List<NetworkToolScreen.Row> rows = new ArrayList<>();
   private final List<SccButton> buttons = new ArrayList<>();
   private final String raw;
   @Nullable
   private final BlockPos pos;
   private int scroll;
   private boolean copied;
   private static final int LINE = 10;
   private static final int TOP_PAD = 20;
   private static final int BOTTOM_PAD = 24;

   private NetworkToolScreen(String var1) {
      super(Component.translatable("scc.gui.tool.title"));
      this.raw = var1 == null ? "" : var1;

      for (String var5 : this.raw.split("\n")) {
         if (var5.length() >= 2 && var5.charAt(1) == '|') {
            this.rows.add(new NetworkToolScreen.Row(var5.charAt(0), var5.substring(2)));
         } else if (!var5.isBlank()) {
            this.rows.add(new NetworkToolScreen.Row('n', var5));
         }
      }

      this.pos = reportPos(this.rows);
   }

   /**
    * The report starts with the title row and then the machine-written
    * {@code X / Y / Z} position row (see {@code NetworkToolItem.report}).
    */
   @Nullable
   private static BlockPos reportPos(List<NetworkToolScreen.Row> rows) {
      if (rows.size() < 2 || rows.get(1).tone() != 'm') {
         return null;
      }

      String[] parts = rows.get(1).text().split("/");
      if (parts.length != 3) {
         return null;
      }

      try {
         return new BlockPos(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()),
               Integer.parseInt(parts[2].trim()));
      } catch (NumberFormatException error) {
         return null;
      }
   }

   public static void open(String var0) {
      Minecraft.getInstance().setScreen(new NetworkToolScreen(var0));
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 300);
      this.panelH = Math.min(this.height - 20, 240);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      this.buttons.add(new SccButton(Component.translatable("scc.gui.report.copy").getString(), () -> {
         if (this.minecraft != null) {
            StringBuilder var1x = new StringBuilder(this.raw.length());

            for (NetworkToolScreen.Row var3x : this.rows) {
               var1x.append(var3x.text()).append('\n');
            }

            this.minecraft.keyboardHandler.setClipboard(var1x.toString());
         }

         this.copied = true;
      }).bounds(this.left + 6, this.top + this.panelH - 20, 90, 15).icon("copy"));
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15)
               .icon("close")
         );
      if (this.pos != null) {
         String open = Component.translatable("scc.netcheck.open").getString();
         int width = Math.min(110, this.font.width(open) + 22);
         SccButton netcheck = new SccButton(open, () -> NetCheckScreen.openAtBlock(this, this.pos))
            .bounds(this.left + this.panelW - width - 4, this.top + 3, width, 13)
            .icon("warning");
         netcheck.tooltip = Component.translatable("scc.netcheck.open.tip").getString();
         this.buttons.add(netcheck);
      }
   }

   private int colorOf(char var1) {
      return switch (var1) {
         case 'a' -> SccGui.ACCENT;
         case 'b' -> SccGui.BAD;
         case 'g' -> SccGui.GOOD;
         case 'm' -> SccGui.MUTED;
         case 't' -> SccGui.TEXT;
         case 'w' -> SccGui.WARN;
         default -> SccGui.TEXT;
      };
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      int var5 = (this.panelH - TOP_PAD - BOTTOM_PAD) / LINE;
      int var6 = Math.max(0, this.rows.size() - var5);
      if (this.scroll > var6) {
         this.scroll = var6;
      }

      var1.enableScissor(this.left + 2, this.top + TOP_PAD - 2, this.left + this.panelW - 2, this.top + this.panelH - BOTTOM_PAD);
      int var7 = this.top + TOP_PAD;

      for (int var8 = this.scroll; var8 < this.rows.size() && var8 < this.scroll + var5; var8++) {
         NetworkToolScreen.Row var9 = this.rows.get(var8);
         var1.drawString(this.font, this.font.plainSubstrByWidth(var9.text(), this.panelW - 16), this.left + 8, var7, this.colorOf(var9.tone()), false);
         var7 += LINE;
      }

      var1.disableScissor();
      if (var6 > 0) {
         SccGui.verticalScrollbar(var1, this.left + this.panelW - 6, this.top + TOP_PAD, this.panelH - TOP_PAD - BOTTOM_PAD, this.rows.size(), 1, var5, this.scroll);
      }

      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);
      SccButton.renderTooltips(this.buttons, var1, this.font, var2, var3);
      if (this.copied) {
         var1.drawString(
            this.font, Component.translatable("scc.gui.report.copied").getString(), this.left + 100, this.top + this.panelH - 17, SccGui.GOOD, false
         );
      }
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      int var9 = (this.panelH - TOP_PAD - BOTTOM_PAD) / LINE;
      int var10 = Math.max(0, this.rows.size() - var9);
      this.scroll = Math.max(0, Math.min(var10, this.scroll - (int)Math.signum(var7) * 3));
      return true;
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      for (SccButton var7 : this.buttons) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      return super.sccMouseClicked(var1, var3, var5);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private record Row(char tone, String text) {
   }
}
