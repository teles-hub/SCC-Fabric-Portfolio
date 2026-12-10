package de.scc.calculator.client.screen;

import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

public final class SccButton {
   public int x;
   public int y;
   public int w;
   public int h;
   public String label;
   public String tooltip;
   public boolean active = true;
   public boolean selected = false;
   public boolean tabStyle = false;
   public boolean alert = false;
   public boolean hidden = false;
   private final SccButton.Action action;
   public String glyph;
   public String icon;
   public boolean dim = false;
   public List<Component> tipLines;
   private static final int GOLD_EDGE = -2054874;
   private static final int GOLD_EDGE_LIGHT = -4689396;

   private static float pulse() {
      double var0 = System.currentTimeMillis() % 1400L / 1400.0;
      return (float)(0.5 - 0.5 * Math.cos(var0 * Math.PI * 2.0));
   }

   private static int alertColor(int var0) {
      float var1 = 0.35F + 0.45F * pulse();
      int var2 = var0 >> 16 & 0xFF;
      int var3 = var0 >> 8 & 0xFF;
      int var4 = var0 & 0xFF;
      int var5 = SccGui.BAD >> 16 & 0xFF;
      int var6 = SccGui.BAD >> 8 & 0xFF;
      int var7 = SccGui.BAD & 0xFF;
      int var8 = Math.round(var2 + (var5 - var2) * var1);
      int var9 = Math.round(var3 + (var6 - var3) * var1);
      int var10 = Math.round(var4 + (var7 - var4) * var1);
      return 0xFF000000 | var8 << 16 | var9 << 8 | var10;
   }

   public SccButton(String var1, SccButton.Action var2) {
      this.label = var1;
      this.action = var2;
   }

   public SccButton bounds(int var1, int var2, int var3, int var4) {
      this.x = var1;
      this.y = var2;
      this.w = var3;
      this.h = var4;
      return this;
   }

   public SccButton tooltip(String var1) {
      this.tooltip = var1;
      return this;
   }

   public SccButton glyph(String var1) {
      this.glyph = var1;
      return this;
   }

   public SccButton icon(String var1) {
      this.icon = var1;
      return this;
   }

   public SccButton toggled(boolean var1) {
      this.selected = var1;
      this.dim = !var1;
      return this;
   }

   public SccButton describe(Component var1, @Nullable Component var2, @Nullable Component var3) {
      ArrayList var4 = new ArrayList(3);
      var4.add(var1.copy().withStyle(ChatFormatting.WHITE));
      if (var2 != null) {
         var4.add(var2.copy().withStyle(this.selected ? ChatFormatting.GOLD : ChatFormatting.AQUA));
      }

      if (var3 != null && !var3.getString().isEmpty()) {
         var4.add(var3.copy().withStyle(ChatFormatting.GRAY));
      }

      this.tipLines = var4;
      return this;
   }

   public static boolean renderTooltips(Iterable<SccButton> var0, GuiGraphics var1, Font var2, int var3, int var4) {
      for (SccButton var6 : var0) {
         if (var6 != null && var6.isOver(var3, var4)) {
            if (var6.tipLines != null && (var6.active || var6.icon != null)) {
               SccGui.tooltip(var1, var2, var6.tipLines, var3, var4);
               return true;
            }

            if (var6.tooltip != null && var6.active) {
               SccGui.tooltip(var1, var2, var6.tooltip, var3, var4);
               return true;
            }
         }
      }

      return false;
   }

   public boolean isOver(double var1, double var3) {
      return this.hidden ? false : var1 >= this.x && var1 < this.x + this.w && var3 >= this.y && var3 < this.y + this.h;
   }

   public boolean click(double var1, double var3) {
      if (this.active && this.isOver(var1, var3)) {
         clickSound();
         this.action.run();
         return true;
      } else {
         return false;
      }
   }

   public static void clickSound() {
      SccSoundGate.ui(SccSounds.UI_CLICK, 0.7F, 1.0F);
   }

   public void render(GuiGraphics var1, Font var2, int var3, int var4) {
      SccGui.begin();
      this.paint(var1, var2, var3, var4, true, false);
      SccGui.end(var1);
      this.paint(var1, var2, var3, var4, false, true);
   }

   public static void renderAll(Iterable<SccButton> var0, GuiGraphics var1, Font var2, int var3, int var4) {
      SccGui.begin();

      for (SccButton var6 : var0) {
         if (var6 != null) {
            var6.paint(var1, var2, var3, var4, true, false);
         }
      }

      SccGui.end(var1);
      var1.drawManaged(() -> {
         for (SccButton var6x : var0) {
            if (var6x != null) {
               var6x.paint(var1, var2, var3, var4, false, true);
            }
         }
      });
   }

   private void paint(GuiGraphics var1, Font var2, int var3, int var4, boolean var5, boolean var6) {
      if (!this.hidden) {
         if (SccIcons.has(this.icon) && !this.tabStyle) {
            this.renderIcon(var1, var2, var3, var4, var5, var6);
         } else if (this.tabStyle) {
            if (var5) {
               SccGui.tab(var1, this.x, this.y, this.w, this.h, this.selected, this.isOver(var3, var4));
            }

            if (var5 && this.alert && this.w > 4 && this.h > 4) {
               SccGui.rect(var1, this.x + 3, this.y + 3, this.x + this.w - 2, this.y + this.h - 2, alertColor(SccGui.BTN_ALERT_BASE) & -1711276033);
            }

            int var12 = !this.active ? SccGui.GLYPH_OFF : (this.alert ? alertColor(SccGui.GLYPH) : (this.selected ? SccGui.GLYPH_ON : SccGui.GLYPH));
            if (SccGui.hasGlyph(this.glyph)) {
               if (var5) {
                  SccGui.glyph(var1, this.glyph, this.x, this.y, this.w, this.h, var12);
               }
            } else {
               int var13 = SccTheme.isLight() ? SccGui.GLYPH_ON : SccGui.BTN_SEL_TEXT;
               int var14 = !this.active ? SccGui.MUTED : (this.alert ? alertColor(SccGui.TEXT) : (this.selected ? var13 : SccGui.TEXT));
               if (var6) {
                  fitted(var1, var2, this.label, this.w - 6, this.x + this.w / 2, this.y + (this.h - 8) / 2 + 1, var14, 0);
               }
            }
         } else {
            int var7 = this.selected ? SccGui.BTN_SEL_TOP : SccGui.BTN_TOP;
            int var8 = this.selected ? SccGui.BTN_SEL_BOT : SccGui.BTN_BOT;
            if (!this.active) {
               var7 = SccGui.BTN_OFF_TOP;
               var8 = SccGui.BTN_OFF_BOT;
            } else if (this.isOver(var3, var4)) {
               var7 = this.selected ? SccGui.BTN_SEL_HOVER_TOP : SccGui.BTN_HOVER_TOP;
               var8 = this.selected ? SccGui.BTN_SEL_HOVER_BOT : SccGui.BTN_HOVER_BOT;
            }

            if (this.alert && this.active) {
               var7 = alertColor(var7);
               var8 = alertColor(var8);
            }

            if (var5) {
               SccGui.raised(var1, this.x, this.y, this.w, this.h, var7, var8, this.selected ? SccGui.ACCENT : SccGui.BORDER);
            }

            int var9 = !this.active ? SccGui.MUTED : (this.selected ? SccGui.BTN_SEL_TEXT : SccGui.TEXT);
            if (this.alert && this.active) {
               var9 = SccGui.BTN_SEL_TEXT;
            }

            if (!SccGui.hasGlyph(this.glyph) || this.label != null && !this.label.isEmpty() && this.w >= 40) {
               int var10 = 0;
               if (SccGui.hasGlyph(this.glyph)) {
                  int var11 = SccGui.glyphWidth(this.glyph);
                  if (var5) {
                     SccGui.glyph(var1, this.glyph, this.x + 5, this.y, var11, this.h, var9);
                  }

                  var10 = var11 + 5;
               }

               if (var6) {
                  fitted(var1, var2, this.label, this.w - 6 - var10, this.x + var10 + (this.w - var10) / 2, this.y + (this.h - 8) / 2, var9, SccGui.BTN_SHADOW);
               }
            } else {
               if (var5) {
                  SccGui.glyph(var1, this.glyph, this.x, this.y, this.w, this.h, var9);
               }
            }
         }
      }
   }

   private void renderIcon(GuiGraphics var1, Font var2, int var3, int var4, boolean var5, boolean var6) {
      boolean var7 = SccTheme.isLight();
      boolean var8 = this.active && this.isOver(var3, var4);
      int var9;
      int var10;
      int var11;
      if (!this.active) {
         var9 = SccGui.BTN_OFF_TOP;
         var10 = SccGui.BTN_OFF_BOT;
         var11 = SccGui.BORDER;
      } else if (this.selected) {
         var9 = var7 ? (var8 ? -1824 : -3121) : (var8 ? -11910872 : -12963040);
         var10 = var7 ? (var8 ? -597078 : -861030) : (var8 ? -13752295 : -14409964);
         var11 = var7 ? -4689396 : -2054874;
      } else {
         var9 = var8 ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP;
         var10 = var8 ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT;
         var11 = var8 ? SccGui.ACCENT : SccGui.BORDER;
      }

      if (this.alert && this.active) {
         var9 = alertColor(var9);
         var10 = alertColor(var10);
      }

      if (var5) {
         SccGui.raised(var1, this.x, this.y, this.w, this.h, var9, var10, var11);
      }

      SccIcons.Look var12 = !this.active ? SccIcons.Look.DISABLED : (this.dim && !var8 ? SccIcons.Look.DIM : SccIcons.Look.NORMAL);
      boolean var13 = this.label != null && !this.label.isEmpty() && this.w >= 40;
      if (!var13) {
         if (var5) {
            SccIcons.draw(var1, this.icon, this.x, this.y, this.w, this.h, var12);
         }
      } else {
         int var14 = Math.min(this.h, 16);
         if (var5) {
            SccIcons.draw(var1, this.icon, this.x + 2, this.y + (this.h - var14) / 2, var14, var14, var12);
         }

         int var15 = !this.active ? SccGui.MUTED : SccGui.TEXT;
         int var16 = var14 + 2;
         if (var6) {
            fitted(
               var1,
               var2,
               this.label,
               this.w - 6 - var16,
               this.x + var16 + (this.w - var16) / 2,
               this.y + (this.h - 8) / 2,
               var15,
               this.selected ? 0 : SccGui.BTN_SHADOW
            );
         }
      }
   }

   private static void fitted(GuiGraphics var0, Font var1, String var2, int var3, int var4, int var5, int var6, int var7) {
      if (var2 != null && var3 > 0) {
         int var8 = var1.width(var2);
         float var9 = var8 <= var3 ? 1.0F : Math.max(0.7F, (float)var3 / var8);
         int var10 = (int)(var3 / var9);
         String var11 = var8 > var10 ? var1.plainSubstrByWidth(var2, var10) : var2;
         float var12 = var1.width(var11) * var9;
         var0.pose().pushPose();
         var0.pose().translate(var4 - var12 / 2.0F, var5 + 8.0F * (1.0F - var9) / 2.0F, 0.0F);
         var0.pose().scale(var9, var9, 1.0F);
         if (var7 != 0) {
            var0.drawString(var1, var11, 0, 1, var7, false);
         }

         var0.drawString(var1, var11, 0, 0, var6, false);
         var0.pose().popPose();
      }
   }

   public interface Action {
      void run();
   }
}
