package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.screen.SccGui;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Faithful port of the original corner notice: slide-in, hold, fade and stack limit. */
public final class SccNotice {
   private static final int SLIDE = 4;
   private static final int HOLD = 40;
   private static final int FADE = 8;
   private static final int LIFE = 52;
   private static final int WIDTH = 150;
   private static final int MARGIN = 6;
   private static final int ICON = 20;
   private static final int LINE = 10;
   private static final int MAX_LINES = 6;
   private static ItemStack icon = ItemStack.EMPTY;
   private static Component text;
   private static boolean good;
   private static int age = 52;
   public static final String[] CORNERS = new String[]{"top_left", "top_right", "bottom_left", "bottom_right"};

   private SccNotice() {
   }

   public static void show(ItemStack stack, Component message, boolean positive) {
      icon = stack == null ? ItemStack.EMPTY : stack;
      text = message;
      good = positive;
      age = 0;
   }

   public static void tick() {
      if (age < 52) {
         age++;
      }
   }

   public static boolean active() {
      return text != null && age < 52 && corner().equals("top_left");
   }

   static String corner() {
      String configured = SccConfig.get().noticePosition;
      return configured == null ? "top_left" : configured;
   }

   public static int maxBottom() {
      return 6 + Math.max(20, 68);
   }

   public static void render(GuiGraphics graphics, float partialTick) {
      if (text != null && age < 52) {
         Minecraft minecraft = Minecraft.getInstance();
         float time = age + partialTick;
         float slide = Math.min(1.0F, time / 4.0F);
         slide = 1.0F - (1.0F - slide) * (1.0F - slide);
         float alpha = time <= 44.0F ? 1.0F : Math.max(0.0F, 1.0F - (time - 4.0F - 40.0F) / 8.0F);
         if (!(alpha <= 0.0F)) {
            int textX = icon.isEmpty() ? 6 : 26;
            int textWidth = 150 - textX - 6;
            List<FormattedCharSequence> lines = minecraft.font.split(text, textWidth);
            int lineCount = Math.max(1, Math.min(6, lines.size()));
            int height = Math.max(20, lineCount * 10 + 8);
            String corner = corner();
            boolean right = corner.endsWith("right");
            boolean bottom = corner.startsWith("bottom");
            int guiWidth = graphics.guiWidth();
            int guiHeight = graphics.guiHeight();
            int x = right ? (int)(guiWidth - 6 - 150.0F * slide) : (int)(-150.0F + 156.0F * slide);
            int y = 6;
            if (bottom) {
               int edge = right ? guiWidth - 6 - 150 : 156;
               boolean overlaps = right ? edge < guiWidth / 2 + 100 : edge > guiWidth / 2 - 100;
               y = guiHeight - 6 - height - (overlaps ? 56 : 0);
            }

            int veil = (int)(255.0F * alpha) << 24;
            graphics.fill(x, y, x + 150, y + height, veil | SccGui.PANEL & 16777215);
            graphics.fill(x, y, x + 150, y + 1, veil | SccGui.BORDER & 16777215);
            graphics.fill(x, y + height - 1, x + 150, y + height, veil | SccGui.BORDER & 16777215);
            graphics.fill(x + 150 - 1, y, x + 150, y + height, veil | SccGui.BORDER & 16777215);
            graphics.fill(x, y, x + 1, y + height, veil | SccGui.BORDER & 16777215);
            int edgeColor = good ? SccGui.ACCENT : SccGui.BAD;
            int edgeX = right ? x : x + 150 - 2;
            graphics.fill(edgeX, y, edgeX + 2, y + height, veil | edgeColor & 16777215);
            if (!icon.isEmpty()) {
               graphics.renderItem(icon, x + 3, y + (height - 16) / 2);
            }

            int lineY = y + (height - lineCount * 10) / 2 + 1;
            int textColor = (veil == 0 ? -16777216 : veil) | SccGui.TEXT & 16777215;

            for (int line = 0; line < lineCount; line++) {
               graphics.drawString(minecraft.font, lines.get(line), x + textX, lineY, textColor, false);
               lineY += 10;
            }
         }
      }
   }
}
