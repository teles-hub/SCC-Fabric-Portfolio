package de.scc.calculator.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.FluidBuckets;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class SccGui {
   public static int BG = -15855079;
   public static int PANEL = -15328217;
   public static int HEADER = -14801356;
   public static int BORDER = -13418406;
   public static int ROW_ALT = 352321535;
   public static int ROW_HOVER = 822083583;
   public static int TEXT = -1511947;
   public static int MUTED = -7497813;
   public static int ACCENT = -10499592;
   public static int GOOD = -8660849;
   public static int WARN = -868018;
   public static int BAD = -1019528;
   public static int BASE_COLOR = -11143;
   public static int MODAL_VEIL = -436207616;
   public static int FLASH_TO = -1;
   public static int CHASSIS_TOP = -13880255;
   public static int CHASSIS_BOT = -14933461;
   public static int CHASSIS_HI = -12695205;
   public static int CHASSIS_LO = -15525857;
   public static int CHASSIS_EDGE = -15920873;
   public static int CHASSIS_PANEL = -15789029;
   public static int CHASSIS_PANEL_SHADE = -16250096;
   public static int GLYPH = -10237712;
   public static int GLYPH_ON = -5642241;
   public static int GLYPH_OFF = -11906204;
   public static int PANEL_SHADOW = -16184303;
   public static int PANEL_INNER_HI = -14472389;
   public static int PANEL_INNER_LO = -15986923;
   public static int WELL_LO = -15986665;
   public static int WELL_HI = -14011578;
   public static int TAB_SEL_FLAT = -14331800;
   public static int TAB_SEL_EDGE = -13730141;
   public static int TAB_SEL_HI = -11622706;
   public static int TAB_SEL_WASH = 644073712;
   public static int RAISED_SHADOW = -15723492;
   public static int INSET_BG = -15920616;
   public static int HEADER_TOP = -14406082;
   public static int HEADER_BOT = -15064528;
   public static int HEADER_EDGE = -14142906;
   public static int HEADER_LINE = -14011578;
   public static int GRID_HOVER = 872415231;
   public static int FLUID_FALLBACK = -12882016;
   public static int SCROLL_TRACK = -15262426;
   public static int SCROLL_THUMB = -11905688;
   public static int COUNT_BG = -1072819687;
   public static int COUNT_TEXT = -854273;
   public static int RESERVED = -19641;
   public static int RESERVED_DIM = -5735867;
   public static int BADGE_BG = -804384231;
   public static int BADGE_FLUID = -9448193;
   public static int BADGE_CHEM = -8592501;
   public static int BADGE_CHEM_HI = -1638422;
   public static int BADGE_SOURCE = -2732545;
   public static int BADGE_EXACT = -15798;
   public static int BTN_TOP = -14011579;
   public static int BTN_BOT = -14999248;
   public static int BTN_HOVER_TOP = -13287334;
   public static int BTN_HOVER_BOT = -14472646;
   public static int BTN_SEL_TOP = -12944219;
   public static int BTN_SEL_BOT = -14462613;
   public static int BTN_SEL_HOVER_TOP = -12086850;
   public static int BTN_SEL_HOVER_BOT = -13868665;
   public static int BTN_OFF_TOP = -14801870;
   public static int BTN_OFF_BOT = -15262681;
   public static int BTN_SEL_TEXT = -1;
   public static int BTN_SHADOW = Integer.MIN_VALUE;
   public static int BTN_ALERT_BASE = 1448999;
   public static int SEARCH_SEL = -12817456;
   public static int SEARCH_SEL_TEXT = -1;
   public static int ROW_SELECTED = 710920696;
   public static int ROW_BTN = -14472389;
   public static int ROW_BTN_HOVER = -13748151;
   public static int BAD_HOVER = -25950;
   public static int TREE_LINE = -14011579;
   public static int TREE_CRAFT = -11894859;
   public static int BAR_BG = -15657441;
   public static int BAR_FILL = -11887420;
   public static int BAR_IDLE = -7710150;
   public static int BAR_TIGHT = -2594214;
   public static int INFINITE = -2065424;
   public static int SCREEN_BG = -267908336;
   public static int PLATE_BG = -871360992;
   public static int PLATE_GOOD = -870430166;
   public static int ITEM_VEIL = 1358954495;
   public static int ITEM_SHADE = -671088640;
   public static int CHECK_ON = -15453889;
   public static int CHECK_OFF = -15065047;
   private static int batching;
   private static final Vector3f CORNER = new Vector3f();
   public static int SLOT_BG = -15328219;
   public static int SLOT_HI = -13616567;
   public static int SLOT_LO = -15986665;
   public static int LIGHT_BG = -16118252;
   public static int LIGHT_HI = -13418406;
   public static int LIGHT_LO = -16447733;
   public static int LIGHT_TEXT = -1511947;
   public static int HINT_TEXT = -8550502;
   public static int SLOT_FACE = -13024946;
   public static int SLOT_EDGE_HI = -11642777;
   public static int SLOT_EDGE_LO = -14670290;
   private static final Map<String, String[]> GLYPHS = new HashMap<>();
   private static final Set<Item> BROKEN_TIPS = ConcurrentHashMap.newKeySet();
   public static final int TOOLTIP_WIDTH = 200;
   public static int BADGE_SOUL = -13770512;
   private static final int AE2_TEXT = -3560961;
   private static final int RS_TEXT = -7351297;
   private static final ResourceLocation SOURCE_STILL = ResourceLocation.fromNamespaceAndPath("ars_nouveau", "block/source_still");
   private static final String[] SUFFIX = new String[]{"", "K", "M", "B"};
   private static final String[][] SHORT = new String[4][1000];

   private SccGui() {
   }

   public static void begin() {
      batching++;
   }

   public static void end(GuiGraphics graphics) {
      if (batching > 1) {
         batching--;
      } else {
         batching = 0;
         graphics.flush();
      }
   }

   public static void resetBatch() {
      batching = 0;
   }

   public static void rect(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
      if (batching == 0) {
         graphics.fill(x1, y1, x2, y2, color);
      } else {
         if (x1 < x2) {
            int swap = x1;
            x1 = x2;
            x2 = swap;
         }

         if (y1 < y2) {
            int swap = y1;
            y1 = y2;
            y2 = swap;
         }

         Matrix4f pose = graphics.pose().last().pose();
         VertexConsumer vertices = graphics.bufferSource().getBuffer(RenderType.gui());
         corner(vertices, pose, x1, y1, color);
         corner(vertices, pose, x1, y2, color);
         corner(vertices, pose, x2, y2, color);
         corner(vertices, pose, x2, y1, color);
      }
   }

   private static void corner(VertexConsumer vertices, Matrix4f pose, int x, int y, int color) {
      Vector3f point = pose.transformPosition(x, y, 0.0F, CORNER);
      vertices.addVertex(point.x(), point.y(), point.z()).setColor(color);
   }

   public static void panel(GuiGraphics graphics, int x, int y, int width, int height, int fill) {
      begin();
      rect(graphics, x, y, x + width, y + height, fill);
      rect(graphics, x, y, x + width, y + 1, BORDER);
      rect(graphics, x, y + height - 1, x + width, y + height, PANEL_SHADOW);
      rect(graphics, x, y, x + 1, y + height, BORDER);
      rect(graphics, x + width - 1, y, x + width, y + height, PANEL_SHADOW);
      if (width > 4 && height > 4) {
         rect(graphics, x + 1, y + 1, x + width - 1, y + 2, PANEL_INNER_HI);
         rect(graphics, x + 1, y + 1, x + 2, y + height - 1, PANEL_INNER_HI);
         rect(graphics, x + 1, y + height - 2, x + width - 1, y + height - 1, PANEL_INNER_LO);
         rect(graphics, x + width - 2, y + 1, x + width - 1, y + height - 1, PANEL_INNER_LO);
      }

      end(graphics);
   }

   public static void rail(GuiGraphics graphics, int x, int y, int width, int height) {
      panel(graphics, x, y, width, height, BG);
   }

   public static int wrapped(GuiGraphics graphics, Font font, Component text, int x, int y, int width, int maxLines, int color) {
      List<FormattedCharSequence> lines = font.split(text, width);
      boolean clipped = maxLines > 0 && lines.size() > maxLines;
      if (clipped) {
         lines = font.split(text, Math.max(10, width - font.width("...")));
      }

      int shown = Math.min(maxLines, lines.size());

      for (int line = 0; line < shown; line++) {
         graphics.drawString(font, lines.get(line), x, y + line * 10, color, false);
      }

      if (clipped && shown > 0) {
         graphics.drawString(font, "...", x + font.width(lines.get(shown - 1)), y + (shown - 1) * 10, color, false);
      }

      return Math.max(1, shown) * 10;
   }

   public static boolean clipped(GuiGraphics graphics, Font font, String text, int x, int y, int width, int color) {
      if (font.width(text) <= width) {
         graphics.drawString(font, text, x, y, color, false);
         return false;
      } else {
         String cut = font.plainSubstrByWidth(text, Math.max(0, width - font.width(".")));
         graphics.drawString(font, cut + ".", x, y, color, false);
         return true;
      }
   }

   public static boolean fitted(GuiGraphics graphics, Font font, String text, int x, int y, int width, int color) {
      int textWidth = font.width(text);
      if (textWidth <= width) {
         graphics.drawString(font, text, x, y, color, false);
         return false;
      } else {
         float scale = Math.max(0.75F, (float)width / textWidth);
         PoseStack pose = graphics.pose();
         pose.pushPose();
         pose.translate(x, y + (1.0F - scale) * 4.0F, 0.0F);
         pose.scale(scale, scale, 1.0F);
         boolean result = clipped(graphics, font, text, 0, 0, (int)(width / scale), color);
         pose.popPose();
         return result;
      }
   }

   public static String capacity(long value) {
      return value >= 4611686018427387903L ? "∞" : num(value);
   }

   public static void rightAligned(GuiGraphics graphics, Font font, String text, int right, int y, int color) {
      graphics.drawString(font, text, right - font.width(text), y, color, false);
   }

   public static void hLine(GuiGraphics graphics, int x, int y, int width, int color) {
      graphics.fill(x, y, x + width, y + 1, color);
   }

   public static void arrow(GuiGraphics graphics, int x, int y, int width, int color) {
      begin();
      int body = Math.max(4, width - 4);
      rect(graphics, x, y - 1, x + body, y + 1, color);

      for (int step = 0; step < 4; step++) {
         int span = 4 - step;
         rect(graphics, x + body + step, y - span, x + body + step + 1, y + span, color);
      }

      end(graphics);
   }

   public static void cross(GuiGraphics graphics, int x, int y, int width, int color) {
      begin();

      for (int step = 2; step < width - 2; step++) {
         rect(graphics, x + step, y + step, x + step + 1, y + step + 1, color);
         rect(graphics, x + width - 1 - step, y + step, x + width - step, y + step + 1, color);
      }

      end(graphics);
   }

   public static void slot(GuiGraphics graphics, int x, int y) {
      begin();
      rect(graphics, x, y, x + 18, y + 18, SLOT_BG);
      rect(graphics, x, y, x + 18, y + 1, SLOT_LO);
      rect(graphics, x, y, x + 1, y + 18, SLOT_LO);
      rect(graphics, x, y + 17, x + 18, y + 18, SLOT_HI);
      rect(graphics, x + 17, y, x + 18, y + 18, SLOT_HI);
      end(graphics);
   }

   public static void denyMark(GuiGraphics graphics, int x, int y) {
      begin();
      graphics.pose().pushPose();
      graphics.pose().translate(0.0F, 0.0F, 233.0F);
      int color = BAD;
      rect(graphics, x, y, x + 18, y + 1, color);
      rect(graphics, x, y + 17, x + 18, y + 18, color);
      rect(graphics, x, y, x + 1, y + 18, color);
      rect(graphics, x + 17, y, x + 18, y + 18, color);

      for (int step = 0; step < 14; step++) {
         rect(graphics, x + 2 + step, y + 15 - step, x + 4 + step, y + 17 - step, BAD & 16777215 | -1073741824);
      }

      graphics.pose().popPose();
      end(graphics);
   }

   public static void slotGrid(GuiGraphics graphics, int x, int y, int columns, int rows) {
      begin();

      for (int row = 0; row < rows; row++) {
         for (int column = 0; column < columns; column++) {
            slot(graphics, x + column * 18, y + row * 18);
         }
      }

      end(graphics);
   }

   public static void slotLight(GuiGraphics graphics, int x, int y) {
      begin();
      rect(graphics, x, y, x + 18, y + 18, SLOT_FACE);
      rect(graphics, x, y, x + 18, y + 1, SLOT_EDGE_LO);
      rect(graphics, x, y, x + 1, y + 18, SLOT_EDGE_LO);
      rect(graphics, x, y + 17, x + 18, y + 18, SLOT_EDGE_HI);
      rect(graphics, x + 17, y, x + 18, y + 18, SLOT_EDGE_HI);
      end(graphics);
   }

   public static void slotGridLight(GuiGraphics graphics, int x, int y, int columns, int rows) {
      begin();

      for (int row = 0; row < rows; row++) {
         for (int column = 0; column < columns; column++) {
            slotLight(graphics, x + column * 18, y + row * 18);
         }
      }

      end(graphics);
   }

   public static void well(GuiGraphics graphics, int x, int y, int columns, int rows) {
      begin();
      int width = columns * 18;
      int height = rows * 18;
      rect(graphics, x - 2, y - 2, x + width + 2, y, WELL_LO);
      rect(graphics, x - 2, y + height, x + width + 2, y + height + 2, WELL_HI);
      rect(graphics, x - 2, y - 2, x, y + height + 2, WELL_LO);
      rect(graphics, x + width, y - 2, x + width + 2, y + height + 2, WELL_HI);
      end(graphics);
   }

   public static void slotsAround(GuiGraphics graphics, int x, int y, int columns, int rows) {
      slotGridLight(graphics, x - 1, y - 1, columns, rows);
   }

   public static void slotAround(GuiGraphics graphics, int x, int y) {
      slotLight(graphics, x - 1, y - 1);
   }

   public static void tab(GuiGraphics graphics, int x, int y, int width, int height, boolean selected, boolean hovered) {
      if (width >= 6 && height >= 6) {
         begin();
         int top = hovered ? lighten(CHASSIS_TOP, 0.3F) : CHASSIS_TOP;
         int bottom = hovered ? lighten(CHASSIS_BOT, 0.3F) : CHASSIS_BOT;

         for (int row = 0; row < height; row++) {
            int inset = row != 0 && row != height - 1 ? 0 : 1;
            float blend = height <= 1 ? 0.0F : (float)row / (height - 1);
            rect(graphics, x + inset, y + row, x + width - inset, y + row + 1, blend(top, bottom, blend));
         }

         int edge = selected ? TAB_SEL_EDGE : CHASSIS_EDGE;
         rect(graphics, x + 1, y, x + width - 1, y + 1, edge);
         rect(graphics, x + 1, y + height - 1, x + width - 1, y + height, edge);
         rect(graphics, x, y + 1, x + 1, y + height - 1, edge);
         rect(graphics, x + width - 1, y + 1, x + width, y + height - 1, edge);
         int highlight = selected ? TAB_SEL_HI : CHASSIS_HI;
         rect(graphics, x + 2, y + 1, x + width - 2, y + 2, highlight);
         rect(graphics, x + 1, y + 2, x + 2, y + height - 2, highlight);
         rect(graphics, x + 2, y + height - 2, x + width - 2, y + height - 1, CHASSIS_LO);
         rect(graphics, x + width - 2, y + 2, x + width - 1, y + height - 2, CHASSIS_LO);
         rect(graphics, x + 2, y + 2, x + width - 2, y + height - 2, hovered ? lighten(CHASSIS_PANEL, 0.16F) : CHASSIS_PANEL);
         rect(graphics, x + 2, y + 2, x + width - 2, y + 3, CHASSIS_PANEL_SHADE);
         rect(graphics, x + 2, y + 2, x + 3, y + height - 2, CHASSIS_PANEL_SHADE);
         if (selected) {
            rect(graphics, x + 3, y + 3, x + width - 2, y + height - 2, TAB_SEL_WASH);
         }

         end(graphics);
      } else {
         graphics.fill(x, y, x + width, y + height, selected ? TAB_SEL_FLAT : CHASSIS_BOT);
      }
   }

   public static void raised(GuiGraphics graphics, int x, int y, int width, int height, int top, int bottom, int edge) {
      begin();
      boolean bordered = width >= 4 && height >= 4;

      for (int row = 0; row < height; row++) {
         int inset = !bordered || row != 0 && row != height - 1 ? 0 : 1;
         float blend = height <= 1 ? 0.0F : (float)row / (height - 1);
         rect(graphics, x + inset, y + row, x + width - inset, y + row + 1, blend(top, bottom, blend));
      }

      int inset = bordered ? 1 : 0;
      rect(graphics, x + inset, y, x + width - inset, y + 1, edge);
      rect(graphics, x + inset, y + height - 1, x + width - inset, y + height, RAISED_SHADOW);
      rect(graphics, x, y + inset, x + 1, y + height - inset, edge);
      rect(graphics, x + width - 1, y + inset, x + width, y + height - inset, RAISED_SHADOW);
      rect(graphics, x + 1, y + 1, x + width - 1, y + 2, lighten(top, 0.25F));
      end(graphics);
   }

   private static int lighten(int color, float amount) {
      int result = color & 0xFF000000;

      for (int shift = 0; shift < 24; shift += 8) {
         int channel = color >> shift & 0xFF;
         result |= Math.min(255, (int)(channel + (255 - channel) * amount)) << shift;
      }

      return result;
   }

   private static int blend(int from, int to, float amount) {
      int result = 0;

      for (int shift = 0; shift < 32; shift += 8) {
         int left = from >> shift & 0xFF;
         int right = to >> shift & 0xFF;
         result |= (int)(left + (right - left) * amount) << shift;
      }

      return result;
   }

   public static List<Component> itemTooltip(Minecraft minecraft, ItemStack stack) {
      try {
         return Screen.getTooltipFromItem(minecraft, stack);
      } catch (RuntimeException | LinkageError error) {
         return brokenTooltip(stack, error);
      }
   }

   public static void renderItemTooltip(GuiGraphics graphics, Font font, ItemStack stack, int mouseX, int mouseY) {
      if (stack != null && !stack.isEmpty()) {
         try {
            graphics.renderTooltip(font, stack, mouseX, mouseY);
         } catch (RuntimeException | LinkageError error) {
            graphics.renderComponentTooltip(font, brokenTooltip(stack, error), mouseX, mouseY);
         }
      }
   }

   public static Optional<TooltipComponent> tooltipImage(ItemStack stack) {
      try {
         return stack.getTooltipImage();
      } catch (RuntimeException | LinkageError error) {
         return Optional.empty();
      }
   }

   private static List<Component> brokenTooltip(ItemStack stack, Throwable error) {
      Item item = stack.getItem();
      String id = String.valueOf(BuiltInRegistries.ITEM.getKey(item));
      if (BROKEN_TIPS.add(item)) {
         SccLog.error("ui", "The tooltip of " + id + " failed inside its own mod - showing only its name instead of crashing", error);
      }

      Component name;
      try {
         name = stack.getHoverName();
      } catch (RuntimeException | LinkageError failure) {
         name = Component.literal(id);
      }

      ArrayList<Component> lines = new ArrayList<>(2);
      lines.add(name);
      lines.add(Component.translatable("scc.tooltip.failed").withStyle(ChatFormatting.DARK_GRAY));
      return lines;
   }

   public static void tooltip(GuiGraphics graphics, Font font, @Nullable String text, int mouseX, int mouseY) {
      if (text != null && !text.isEmpty()) {
         if (text.indexOf(10) < 0) {
            tooltip(graphics, font, Component.literal(text), mouseX, mouseY);
         } else {
            ArrayList<Component> lines = new ArrayList<>();

            for (String line : text.split("\n")) {
               lines.add(Component.literal(line));
            }

            tooltip(graphics, font, lines, mouseX, mouseY);
         }
      }
   }

   public static void tooltip(GuiGraphics graphics, Font font, @Nullable Component text, int mouseX, int mouseY) {
      if (text != null) {
         tooltip(graphics, font, List.of(text), mouseX, mouseY);
      }
   }

   public static void tooltip(GuiGraphics graphics, Font font, @Nullable List<? extends Component> lines, int mouseX, int mouseY) {
      if (lines != null && !lines.isEmpty()) {
         int width = Math.max(120, Math.min(200, graphics.guiWidth() / 2 - 16));
         ArrayList<FormattedCharSequence> wrapped = new ArrayList<>();

         for (Component line : lines) {
            List<FormattedCharSequence> split = font.split(line, width);
            if (split.isEmpty()) {
               wrapped.add(FormattedCharSequence.EMPTY);
            } else {
               wrapped.addAll(split);
            }
         }

         graphics.renderTooltip(font, wrapped, mouseX, mouseY);
      }
   }

   public static boolean hasGlyph(String glyph) {
      return glyph != null && GLYPHS.containsKey(glyph);
   }

   public static int glyphWidth(@Nullable String glyph) {
      String[] art = glyph == null ? null : GLYPHS.get(glyph);
      return art != null && art.length != 0 ? art[0].length() : 0;
   }

   public static void glyph(GuiGraphics graphics, String glyph, int x, int y, int width, int height, int color) {
      String[] art = GLYPHS.get(glyph);
      if (art != null && art.length != 0) {
         int startX = x + (width - art[0].length()) / 2;
         int startY = y + (height - art.length) / 2;
         begin();

         for (int row = 0; row < art.length; row++) {
            String line = art[row];

            for (int column = 0; column < line.length(); column++) {
               if (line.charAt(column) == '#') {
                  rect(graphics, startX + column, startY + row, startX + column + 1, startY + row + 1, color);
               }
            }
         }

         end(graphics);
      }
   }

   public static void craftBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x + 9, y + 9, x + 16, y + 16, BADGE_BG);
      rect(graphics, x + 10, y + 12, x + 15, y + 13, ACCENT);
      rect(graphics, x + 12, y + 10, x + 13, y + 15, ACCENT);
      pose.popPose();
      end(graphics);
   }

   public static void fluidBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
      int color = BADGE_FLUID;
      rect(graphics, x + 3, y + 1, x + 4, y + 2, color);
      rect(graphics, x + 2, y + 2, x + 5, y + 4, color);
      rect(graphics, x + 1, y + 4, x + 6, y + 6, color);
      pose.popPose();
      end(graphics);
   }

   public static void sourceBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
      int color = BADGE_SOURCE;
      rect(graphics, x + 3, y + 1, x + 4, y + 6, color);
      rect(graphics, x + 2, y + 2, x + 5, y + 5, color);
      rect(graphics, x + 1, y + 3, x + 6, y + 4, color);
      rect(graphics, x + 3, y + 2, x + 4, y + 3, -603649);
      pose.popPose();
      end(graphics);
   }

   public static void soulBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
      int color = BADGE_SOUL;
      rect(graphics, x + 3, y + 1, x + 4, y + 2, color);
      rect(graphics, x + 2, y + 2, x + 5, y + 4, color);
      rect(graphics, x + 1, y + 4, x + 6, y + 6, color);
      rect(graphics, x + 3, y + 4, x + 4, y + 5, -3539969);
      pose.popPose();
      end(graphics);
   }

   public static void chemicalBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
      int color = BADGE_CHEM;
      rect(graphics, x + 2, y + 1, x + 5, y + 2, color);
      rect(graphics, x + 1, y + 2, x + 6, y + 5, color);
      rect(graphics, x + 2, y + 5, x + 5, y + 6, color);
      rect(graphics, x + 2, y + 2, x + 3, y + 3, BADGE_CHEM_HI);
      pose.popPose();
      end(graphics);
   }

   public static void exactBadge(GuiGraphics graphics, int x, int y) {
      begin();
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
      int color = BADGE_EXACT;
      rect(graphics, x + 1, y + 2, x + 6, y + 3, color);
      rect(graphics, x + 1, y + 4, x + 6, y + 5, color);
      pose.popPose();
      end(graphics);
   }

   public static void plusBadge(GuiGraphics graphics, int x, int y) {
      craftBadge(graphics, x, y);
   }

   public static void ae2Badge(GuiGraphics graphics, Font font, int x, int y) {
      ae2Badge(graphics, font, x, y, true, true);
   }

   private static void ae2Badge(GuiGraphics graphics, Font font, int x, int y, boolean background, boolean text) {
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      if (background) {
         rect(graphics, x + 5, y + 1, x + 17, y + 8, BADGE_BG);
      }

      pose.translate(x + 6, y + 2, 0.0F);
      pose.scale(0.5F, 0.5F, 1.0F);
      if (text) {
         graphics.drawString(font, "AE2", 0, 0, AE2_TEXT, false);
      }

      pose.popPose();
   }

   private static void rsBadge(GuiGraphics graphics, Font font, int x, int y, boolean background, boolean text) {
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      if (background) {
         rect(graphics, x + 9, y + 1, x + 17, y + 8, BADGE_BG);
      }

      pose.translate(x + 10, y + 2, 0.0F);
      pose.scale(0.5F, 0.5F, 1.0F);
      if (text) {
         graphics.drawString(font, "RS", 0, 0, RS_TEXT, false);
      }

      pose.popPose();
   }

   private static void netBadge(GuiGraphics graphics, Font font, int x, int y, StackKey key, boolean background, boolean text) {
      if (isRs(key)) {
         rsBadge(graphics, font, x, y, background, text);
      } else {
         ae2Badge(graphics, font, x, y, background, text);
      }
   }

   public static boolean onScrollbar(double mouseX, double mouseY, int x, int y, int height) {
      return mouseX >= x - 2 && mouseX <= x + 6 && mouseY >= y && mouseY < y + height;
   }

   public static int scrollFromMouse(double mouseY, int y, int height, int entries, int columns, int visibleRows) {
      int rows = (entries + columns - 1) / columns;
      if (rows <= visibleRows) {
         return 0;
      }

      int thumb = Math.max(12, height * visibleRows / rows);
      double track = Math.max(1, height - thumb);
      double fraction = (mouseY - y - thumb / 2.0) / track;
      return (int)Math.round(Math.max(0.0, Math.min(1.0, fraction)) * (rows - visibleRows));
   }

   public static void lightInset(GuiGraphics graphics, int x, int y, int width, int height) {
      begin();
      rect(graphics, x, y, x + width, y + height, LIGHT_BG);
      rect(graphics, x, y, x + width, y + 1, LIGHT_LO);
      rect(graphics, x, y, x + 1, y + height, LIGHT_LO);
      rect(graphics, x, y + height - 1, x + width, y + height, LIGHT_HI);
      rect(graphics, x + width - 1, y, x + width, y + height, LIGHT_HI);
      end(graphics);
   }

   public static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
      begin();
      rect(graphics, x, y, x + width, y + 1, color);
      rect(graphics, x, y + height - 1, x + width, y + height, color);
      rect(graphics, x, y + 1, x + 1, y + height - 1, color);
      rect(graphics, x + width - 1, y + 1, x + width, y + height - 1, color);
      end(graphics);
   }

   public static void textField(GuiGraphics graphics, Font font, String text, int x, int y, int width, int height, boolean focused, String hint) {
      lightInset(graphics, x, y, width, height);
      if (focused) {
         outline(graphics, x, y, width, height, ACCENT);
      }

      int lineY = y + (height - 8) / 2;
      String shown = text;
      int textWidth = width - 8;

      while (!shown.isEmpty() && font.width(shown) > textWidth) {
         shown = shown.substring(1);
      }

      if (shown.isEmpty() && !focused && hint != null && !hint.isEmpty()) {
         graphics.drawString(font, font.plainSubstrByWidth(hint, textWidth), x + 4, lineY, HINT_TEXT, false);
      } else {
         graphics.drawString(font, shown, x + 4, lineY, LIGHT_TEXT, false);
         if (focused && System.currentTimeMillis() / 500L % 2L == 0L) {
            int cursor = x + 4 + font.width(shown);
            graphics.fill(cursor, lineY - 1, cursor + 1, lineY + 9, LIGHT_TEXT);
         }
      }
   }

   public static void dropTargets(GuiGraphics graphics, List<Rect2i> areas, int mouseX, int mouseY) {
      if (areas != null && !areas.isEmpty()) {
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 350.0F);

         for (Rect2i area : areas) {
            boolean over = area.contains(mouseX, mouseY);
            graphics.fill(area.getX() + 1, area.getY() + 1, area.getX() + area.getWidth() - 1, area.getY() + area.getHeight() - 1,
                    ACCENT & 16777215 | (over ? 1610612736 : 637534208));
            outline(graphics, area.getX(), area.getY(), area.getWidth(), area.getHeight(),
                    over ? ACCENT : ACCENT & 16777215 | -1610612736);
         }

         graphics.pose().popPose();
      }
   }

   public static void inset(GuiGraphics graphics, int x, int y, int width, int height) {
      begin();
      rect(graphics, x, y, x + width, y + height, INSET_BG);
      rect(graphics, x, y, x + width, y + 1, SLOT_LO);
      rect(graphics, x, y, x + 1, y + height, SLOT_LO);
      rect(graphics, x, y + height - 1, x + width, y + height, SLOT_HI);
      rect(graphics, x + width - 1, y, x + width, y + height, SLOT_HI);
      end(graphics);
   }

   public static void header(GuiGraphics graphics, int x, int y, int width, int height) {
      begin();

      for (int row = 0; row < height; row++) {
         float blend = height <= 1 ? 0.0F : (float)row / (height - 1);
         rect(graphics, x, y + row, x + width, y + row + 1, blend(HEADER_TOP, HEADER_BOT, blend));
      }

      rect(graphics, x, y, x + width, y + 1, HEADER_EDGE);
      rect(graphics, x, y + height - 1, x + width, y + height, HEADER_LINE);
      rect(graphics, x, y + height - 1, x + 48, y + height, ACCENT);
      end(graphics);
   }

   /**
    * Draws the visible slice of a terminal snapshot.
    *
    * <p>The original took {@code TerminalBlockEntity.Entry}; the Fabric port has no such
    * terminal inventory and feeds the same grid from {@link TerminalSnapshotPayload.Entry}
    * (see {@code SccNetworkTerminalScreen}). Every original branch is preserved: the entry
    * kind replaces {@code isFluid/isChemical/isSource/isSoul}, the display stack replaces
    * {@code item().display()} and the fluid is resolved from the snapshot variant key.</p>
    */
   public static ItemStack renderItemGrid(
      GuiGraphics graphics, Font font, List<TerminalSnapshotPayload.Entry> entries, int x, int y, int columns, int rows, int scroll, int mouseX, int mouseY
   ) {
      return renderItemGrid(graphics, font, entries, x, y, columns, rows, scroll, mouseX, mouseY, false);
   }

   public static ItemStack renderItemGrid(
      GuiGraphics graphics, Font font, List<TerminalSnapshotPayload.Entry> entries, int x, int y, int columns, int rows, int scroll, int mouseX, int mouseY, boolean showCraftables
   ) {
      return renderItemGrid(graphics, font, entries, x, y, columns, rows, scroll, mouseX, mouseY, showCraftables, null);
   }

   public static ItemStack renderItemGrid(
      GuiGraphics graphics,
      Font font,
      List<TerminalSnapshotPayload.Entry> entries,
      int x,
      int y,
      int columns,
      int rows,
      int scroll,
      int mouseX,
      int mouseY,
      boolean showCraftables,
      @Nullable Map<StackKey, Long> reserved
   ) {
      Map<StackKey, Long> reservations = reserved != null && !reserved.isEmpty() ? reserved : null;
      ItemStack hovered = ItemStack.EMPTY;
      int first = scroll * columns;
      int visible = Math.max(0, Math.min(columns * rows, entries.size() - first));

      for (int index = 0; index < visible; index++) {
         int cellX = x + index % columns * 18;
         int cellY = y + index / columns * 18;
         if (mouseX >= cellX && mouseX < cellX + 18 && mouseY >= cellY && mouseY < cellY + 18) {
            graphics.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, GRID_HOVER);
            TerminalSnapshotPayload.Entry entry = entries.get(first + index);
            if (!isChemical(entry)) {
               hovered = entry.display();
            }
         }
      }

      boolean sourceAvailable = sourceSprite() != null;
      renderEntryItems(graphics, entries, first, visible, x, y, columns);
      begin();

      for (int index = 0; index < visible; index++) {
         TerminalSnapshotPayload.Entry entry = entries.get(first + index);
         int cellX = x + index % columns * 18;
         int cellY = y + index / columns * 18;
         if (!isFluid(entry) && !isChemical(entry) && (!isSource(entry) || !sourceAvailable)) {
            if (isSource(entry)) {
               sourceBadge(graphics, cellX + 1, cellY + 1);
               count(graphics, font, cellX, cellY, shortNumber(entry.count()), true, false);
            } else if (isSoul(entry)) {
               soulBadge(graphics, cellX + 1, cellY + 1);
               count(graphics, font, cellX, cellY, shortNumber(entry.count()), true, false);
            } else if (entry.count() > 0L) {
               StackKey key = itemKey(entry);
               if (reservations != null && key != null && reservations.containsKey(key)) {
                  long left = Math.max(0L, entry.count() - reservations.get(key));
                  count(graphics, font, cellX, cellY, shortNumber(left), true, false);
                  lockBadge(graphics, cellX, cellY, left > 0L ? RESERVED : RESERVED_DIM);
               } else if (entry.count() > 1L) {
                  count(graphics, font, cellX, cellY, shortNumber(entry.count()), true, false);
               }
            } else {
               plusBadge(graphics, cellX, cellY);
               StackKey key = itemKey(entry);
               if (isFamilyRow(key)) {
                  int[] tints = new int[]{-2076086, -11446, -10835713, -1644801, -5219073};
                  graphics.fill(cellX + 1, cellY + 14, cellX + 2 + tints.length * 2, cellY + 17, -1073741824);

                  for (int tint = 0; tint < tints.length; tint++) {
                     graphics.fill(cellX + 2 + tint * 2, cellY + 15, cellX + 3 + tint * 2, cellY + 16, tints[tint]);
                  }
               }

               if (showCraftables && canCraft(key)) {
                  netBadge(graphics, font, cellX, cellY, key, true, false);
               }
            }
         }
      }

      end(graphics);
      drawManaged(graphics, () -> {
         for (int index = 0; index < visible; index++) {
            TerminalSnapshotPayload.Entry entry = entries.get(first + index);
            int cellX = x + index % columns * 18;
            int cellY = y + index / columns * 18;
            if (!isFluid(entry) && !isChemical(entry) && (!isSource(entry) || !sourceAvailable)) {
               if (!isSource(entry) && !isSoul(entry)) {
                  if (entry.count() <= 0L) {
                     if (showCraftables) {
                        StackKey key = itemKey(entry);
                        if (canCraft(key)) {
                           netBadge(graphics, font, cellX, cellY, key, false, true);
                        }
                     }
                  } else {
                     StackKey key = itemKey(entry);
                     if (reservations != null && key != null && reservations.containsKey(key)) {
                        long left = Math.max(0L, entry.count() - reservations.get(key));
                        count(graphics, font, cellX, cellY, shortNumber(left), false, true, left > 0L ? RESERVED : RESERVED_DIM);
                     } else if (entry.count() > 1L) {
                        count(graphics, font, cellX, cellY, shortNumber(entry.count()), false, true);
                     }
                  }
               } else {
                  count(graphics, font, cellX, cellY, shortNumber(entry.count()), false, true);
               }
            }
         }
      });

      for (int index = 0; index < visible; index++) {
         TerminalSnapshotPayload.Entry entry = entries.get(first + index);
         int cellX = x + index % columns * 18 + 1;
         int cellY = y + index / columns * 18 + 1;
         if (isChemical(entry)) {
            chemicalIcon(graphics, font, entry.label(), cellX, cellY, entry.count());
         } else if (isSource(entry) && sourceAvailable) {
            sourceIcon(graphics, font, cellX, cellY, entry.count());
         } else if (isFluid(entry)) {
            fluidIcon(graphics, font, fluidOf(entry), cellX, cellY, entry.count());
         }
      }

      return hovered;
   }

   /** Fabric replacement for the original {@code ItemBatch}: renders the same visible slice. */
   private static void renderEntryItems(GuiGraphics graphics, List<TerminalSnapshotPayload.Entry> entries, int first, int visible, int x, int y, int columns) {
      boolean sourceAvailable = sourceSprite() != null;

      for (int index = 0; index < visible; index++) {
         TerminalSnapshotPayload.Entry entry = entries.get(first + index);
         if (!isFluid(entry) && !isChemical(entry) && (!isSource(entry) || !sourceAvailable)) {
            boolean faded = !isSource(entry) && entry.count() <= 0L;
            if (faded) {
               graphics.setColor(1.0F, 1.0F, 1.0F, 0.45F);
            }

            graphics.renderItem(entry.display(), x + index % columns * 18 + 1, y + index / columns * 18 + 1);
            if (faded) {
               graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
         }
      }
   }

   private static boolean isFluid(TerminalSnapshotPayload.Entry entry) {
      return entry.kind() == TerminalSnapshotPayload.KIND_FLUID;
   }

   private static boolean isChemical(TerminalSnapshotPayload.Entry entry) {
      return entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL;
   }

   private static boolean isSource(TerminalSnapshotPayload.Entry entry) {
      return entry.kind() == TerminalSnapshotPayload.KIND_SOURCE;
   }

   private static boolean isSoul(TerminalSnapshotPayload.Entry entry) {
      return entry.kind() == TerminalSnapshotPayload.KIND_SOUL;
   }

   @Nullable
   private static StackKey itemKey(TerminalSnapshotPayload.Entry entry) {
      return entry.isItem() ? StackKey.decode(entry.variantKey()) : null;
   }

   @Nullable
   private static Fluid fluidOf(TerminalSnapshotPayload.Entry entry) {
      if (!isFluid(entry)) {
         return null;
      }

      String key = entry.variantKey();
      return key.startsWith("fluid:") ? FluidBuckets.parse(key.substring("fluid:".length())) : null;
   }

   public static void chemicalIcon(GuiGraphics graphics, Font font, String chemical, int x, int y, long amount) {
      // Mekanism is not part of the Fabric port, so there is no chemical sprite or tint:
      // the original's fallback square is always drawn.
      graphics.fill(x, y, x + 16, y + 16, FLUID_FALLBACK);
      graphics.fill(x, y, x + 16, y + 1, 1073741824);
      graphics.fill(x, y + 15, x + 16, y + 16, 1073741824);
      graphics.fill(x, y, x + 4, y + 4, -1073741824);
      graphics.fill(x + 1, y + 1, x + 3, y + 3, -1510145);
      if (amount > 0L) {
         count(graphics, font, x - 1, y - 1, chemAmount(amount));
      }
   }

   public static String chemAmount(long amount) {
      return amount < 1000L ? amount + "mB" : shortNumber(amount / 1000L) + "B";
   }

   @Nullable
   public static TextureAtlasSprite sourceSprite() {
      try {
         TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(SOURCE_STILL);
         return sprite != null && !sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? sprite : null;
      } catch (Throwable error) {
         return null;
      }
   }

   public static void sourceIcon(GuiGraphics graphics, Font font, int x, int y, long amount) {
      TextureAtlasSprite sprite = sourceSprite();
      if (sprite != null) {
         graphics.blit(x, y, 0, 16, 16, sprite);
      } else {
         graphics.fill(x, y, x + 16, y + 16, -7450664);
      }

      graphics.fill(x, y, x + 16, y + 1, 1073741824);
      graphics.fill(x, y + 15, x + 16, y + 16, 1073741824);
      sourceBadge(graphics, x, y);
      if (amount > 0L) {
         count(graphics, font, x - 1, y - 1, shortNumber(amount));
      }
   }

   public static boolean sourceSwatch(GuiGraphics graphics, int x, int y, int size) {
      TextureAtlasSprite sprite = sourceSprite();
      if (sprite == null) {
         return false;
      }

      graphics.blit(x, y, 0, size, size, sprite);
      return true;
   }

   public static void fluidIcon(GuiGraphics graphics, Font font, Fluid fluid, int x, int y, long amount) {
      boolean drew = false;

      try {
         if (fluid != null) {
            FluidRenderHandler handler = FluidRenderHandlerRegistry.INSTANCE.get(fluid);
            if (handler != null) {
               TextureAtlasSprite[] sprites = handler.getFluidSprites(null, null, fluid.defaultFluidState());
               TextureAtlasSprite sprite = sprites == null || sprites.length == 0 ? null : sprites[0];
               if (sprite != null) {
                  int tint = handler.getFluidColor(null, null, fluid.defaultFluidState());
                  float alpha = (tint >> 24 & 0xFF) / 255.0F;
                  if (alpha <= 0.01F) {
                     alpha = 1.0F;
                  }

                  graphics.setColor((tint >> 16 & 0xFF) / 255.0F, (tint >> 8 & 0xFF) / 255.0F, (tint & 0xFF) / 255.0F, alpha);
                  graphics.blit(x, y, 0, 16, 16, sprite);
                  graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                  drew = true;
               }
            }
         }
      } catch (Throwable error) {
         graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
      }

      if (!drew) {
         graphics.fill(x, y, x + 16, y + 16, FLUID_FALLBACK);
      }

      graphics.fill(x, y, x + 16, y + 1, 1073741824);
      graphics.fill(x, y + 15, x + 16, y + 16, 1073741824);
      if (amount > 0L) {
         count(graphics, font, x - 1, y - 1, shortNumber(amount));
      }
   }

   public static void verticalScrollbar(GuiGraphics graphics, int x, int y, int height, int entries, int columns, int visibleRows, int scroll) {
      int rows = (entries + columns - 1) / columns;
      if (rows > visibleRows) {
         int thumb = Math.max(12, height * visibleRows / rows);
         int thumbY = y + (height - thumb) * scroll / Math.max(1, rows - visibleRows);
         begin();
         rect(graphics, x, y, x + 4, y + height, SCROLL_TRACK);
         rect(graphics, x + 1, thumbY + 1, x + 3, thumbY + thumb - 1, SCROLL_THUMB);
         rect(graphics, x + 1, thumbY + 1, x + 2, thumbY + thumb - 1, ACCENT);
         end(graphics);
      }
   }

   public static boolean inGrid(double mouseX, double mouseY, int x, int y, int columns, int rows) {
      return mouseX >= x && mouseX < x + columns * 18 && mouseY >= y && mouseY < y + rows * 18;
   }

   public static int gridIndexAt(double mouseX, double mouseY, int x, int y, int columns, int rows, int scroll) {
      if (!inGrid(mouseX, mouseY, x, y, columns, rows)) {
         return -1;
      }

      int column = (int)((mouseX - x) / 18.0);
      int row = (int)((mouseY - y) / 18.0);
      return column >= 0 && column < columns && row >= 0 && row < rows ? (scroll + row) * columns + column : -1;
   }

   public static void count(GuiGraphics graphics, Font font, int x, int y, String text) {
      count(graphics, font, x, y, text, true, true);
   }

   private static void count(GuiGraphics graphics, Font font, int x, int y, String text, boolean background, boolean drawText) {
      count(graphics, font, x, y, text, background, drawText, COUNT_TEXT);
   }

   static void lockBadge(GuiGraphics graphics, int x, int y, int color) {
      PoseStack pose = graphics.pose();
      pose.pushPose();
      pose.translate(0.0F, 0.0F, 260.0F);
      rect(graphics, x + 1, y + 1, x + 8, y + 9, BADGE_BG);
      rect(graphics, x + 3, y + 2, x + 6, y + 3, color);
      rect(graphics, x + 2, y + 3, x + 3, y + 5, color);
      rect(graphics, x + 6, y + 3, x + 7, y + 5, color);
      rect(graphics, x + 2, y + 5, x + 7, y + 8, color);
      pose.popPose();
   }

   private static void count(GuiGraphics graphics, Font font, int x, int y, String text, boolean background, boolean drawText, int color) {
      if (text != null && !text.isEmpty()) {
         int textWidth = font.width(text);
         float scale = 0.75F;
         if (textWidth * scale > 16.0F) {
            scale = Math.max(0.5F, 16.0F / textWidth);
         }

         int width = (int)Math.ceil(textWidth * scale);
         int height = (int)Math.ceil(7.0F * scale);
         int drawX = x + 16 - width;
         int drawY = y + 17 - height;
         PoseStack pose = graphics.pose();
         pose.pushPose();
         pose.translate(0.0F, 0.0F, 260.0F);
         if (background) {
            rect(graphics, drawX - 1, drawY - 1, x + 17, y + 17, COUNT_BG);
         }

         pose.translate(drawX, drawY, 0.0F);
         pose.scale(scale, scale, 1.0F);
         if (drawText) {
            graphics.drawString(font, text, 0, 0, color, false);
         }

         pose.popPose();
      }
   }

   public static String shortNumber(long value) {
      if (value >= 0L && value < 1000L) {
         return SHORT[0][(int)value] != null ? SHORT[0][(int)value] : (SHORT[0][(int)value] = String.valueOf(value));
      } else if (value >= 0L && value < 1000000000000L) {
         int suffix = value < 1000000L ? 1 : (value < 1000000000L ? 2 : 3);
         long divisor = suffix == 1 ? 1000L : (suffix == 2 ? 1000000L : 1000000000L);
         int index = (int)(value / divisor);
         String cached = SHORT[suffix][index];
         return cached != null ? cached : (SHORT[suffix][index] = index + SUFFIX[suffix]);
      } else if (value < 1000L) {
         return String.valueOf(value);
      } else if (value < 1000000L) {
         return value / 1000L + "K";
      } else {
         return value < 1000000000L ? value / 1000000L + "M" : value / 1000000000L + "B";
      }
   }

   static void drawManaged(GuiGraphics graphics, Runnable draw) {
      graphics.drawManaged(draw);
   }

   public static String num(long value) {
      return String.format(Locale.ROOT, "%,d", value);
   }

   public static String stacks(StackKey key, long amount) {
      int max;
      try {
         max = key.display().getMaxStackSize();
      } catch (Throwable error) {
         max = 64;
      }

      if (max > 1 && amount >= max) {
         long full = amount / max;
         long remainder = amount % max;
         return remainder == 0L ? full + " x " + max : full + " x " + max + " + " + remainder;
      } else {
         return "";
      }
   }

   public static Map<StackKey, Long> playerInventory() {
      HashMap<StackKey, Long> counts = new HashMap<>();
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         return counts;
      }

      Inventory inventory = player.getInventory();

      for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
         ItemStack stack = inventory.getItem(slot);
         if (stack != null && !stack.isEmpty()) {
            counts.merge(StackKey.of(stack), (long)stack.getCount(), Long::sum);
         }
      }

      return counts;
   }

   /**
    * The original {@code TerminalList} collapsed tier families and marked the surviving rows.
    * That list model is not part of the Fabric port, so no row is a family representative.
    */
   private static boolean isFamilyRow(@Nullable StackKey key) {
      return false;
   }

   /** AE2/RS crafting-book integration is intentionally not loaded in the Fabric port. */
   private static boolean canCraft(@Nullable StackKey key) {
      return false;
   }

   /** Refined Storage is not part of the Fabric port; every network badge is AE2-shaped. */
   private static boolean isRs(@Nullable StackKey key) {
      return false;
   }

   static {
      GLYPHS.put("category", new String[]{"###.###.", "###.###.", "###.###.", "........", "###.###.", "###.###.", "###.###.", "........"});
      GLYPHS.put("hammer", new String[]{"........", ".######.", ".######.", "..####..", "...##...", "...##...", "...##...", "........"});
      GLYPHS.put("anvil", new String[]{"........", "#######.", ".######.", "...##...", "...##...", "..####..", ".######.", "........"});
      GLYPHS.put("search", new String[]{"..###...", ".#...#..", "#.....#.", "#.....#.", ".#...#..", "..###.#.", ".......#", "........"});
      GLYPHS.put("check", new String[]{"........", "......##", ".....##.", "##..##..", ".##.##..", "..###...", "...#....", "........"});
      GLYPHS.put("sort", new String[]{"...#....", "..###...", ".#####..", "........", "........", ".#####..", "..###...", "...#...."});
      GLYPHS.put("pin", new String[]{"..####..", ".##..##.", ".##..##.", "..####..", ".######.", "...##...", "...##...", "....#..."});
      GLYPHS.put(
         "pin_big",
         new String[]{
            ".......###...",
            "......#####..",
            ".....#######.",
            ".....########",
            "....#########",
            "....#########",
            "....########.",
            "....#######..",
            "...######....",
            "..###........",
            ".###.........",
            ".##..........",
            "............."
         }
      );
      GLYPHS.put("list", new String[]{"........", "##.#####", "........", "##.#####", "........", "##.#####", "........", "........"});
      GLYPHS.put("mouse", new String[]{"..####..", ".#.##.#.", ".#.##.#.", ".#....#.", ".#....#.", ".#....#.", "..####..", "........"});
      GLYPHS.put("mouse_plus", new String[]{"..###...", ".#.#.#..", ".#.#.#..", ".#...#.#", ".#...###", ".#...#.#", "..###...", "........"});
      GLYPHS.put("refresh", new String[]{"..####..", ".##..##.", ".#....#.", "........", "........", ".#....#.", ".##..##.", "..####.."});
      GLYPHS.put("layout", new String[]{"########", "#......#", "########", "#......#", "########", "#..#...#", "#..#...#", "########"});
      GLYPHS.put("flow_in", new String[]{"........", "...##...", "...##...", ".######.", "..####..", "...##...", "........", "..####.."});
      GLYPHS.put("flow_out", new String[]{"..####..", "........", "...##...", "..####..", ".######.", "...##...", "...##...", "........"});
      GLYPHS.put("flow_both", new String[]{"...##...", "..####..", ".##..##.", "...##...", "...##...", ".##..##.", "..####..", "...##..."});
      GLYPHS.put("void", new String[]{"########", "########", ".######.", "..####..", "...##...", "...##...", "........", "...##..."});
      GLYPHS.put("hole", new String[]{"..####..", ".#....##", "#..##..#", "#.#..#.#", "#.#..#.#", "#..##..#", "##....#.", "..####.."});
      GLYPHS.put("lock", new String[]{"..####..", ".#....#.", ".#....#.", "########", "##....##", "##.##.##", "##....##", "########"});
      GLYPHS.put("battery", new String[]{"...##...", ".######.", ".#....#.", ".#..#.#.", ".#.###.#", ".#..#..#", ".#....#.", ".######."});
      GLYPHS.put("bolt", new String[]{"....###.", "...###..", "..###...", ".######.", "...###..", "..###...", ".###....", "##......"});
      GLYPHS.put("flask", new String[]{"..####..", "...##...", "...##...", "..####..", ".######.", "########", "########", ".######."});
      GLYPHS.put("clock", new String[]{"..####..", ".#....#.", "#..#...#", "#..#...#", "#..###.#", "#......#", ".#....#.", "..####.."});
      GLYPHS.put("gear", new String[]{"..#..#..", ".######.", ".##..##.", "##....##", "##....##", ".##..##.", ".######.", "..#..#.."});
      GLYPHS.put("netcheck", new String[]{"...##...", "..####..", "..#..#..", ".##..##.", ".######.", "###..###", "########", "........"});
      GLYPHS.put("bell", new String[]{"...##...", "..####..", ".######.", ".######.", ".######.", "########", "........", "...##..."});
      GLYPHS.put("bell_errors", new String[]{"...##...", "..#..#..", ".#.##.#.", ".#.##.#.", ".#....#.", "#..##..#", "########", "...##..."});
      GLYPHS.put("bell_off", new String[]{"#..##...", ".#.###..", ".##.###.", ".###.##.", ".####.#.", "######.#", "........", "...##..#"});
      GLYPHS.put("question", new String[]{"..####..", ".##..##.", ".....##.", "....##..", "...##...", "...##...", "........", "...##..."});
      GLYPHS.put("flame", new String[]{"...#....", "...##...", "..###...", "..####..", ".##.###.", ".#...##.", ".##.##..", "..###..."});
      GLYPHS.put("orders", new String[]{"..####..", "##.##.##", "#......#", "#.####.#", "#......#", "#.###..#", "#......#", "########"});
      GLYPHS.put("history", new String[]{"........", "......#.", ".....##.", ".#..###.", ".##.###.", ".######.", ".######.", "########"});
      GLYPHS.put("cross", new String[]{"........", ".#....#.", "..#..#..", "...##...", "...##...", "..#..#..", ".#....#.", "........"});
      GLYPHS.put("magnet", new String[]{".######.", "##....##", "##....##", "##....##", "##....##", "........", "##....##", "##....##"});
      GLYPHS.put("food", new String[]{"...###..", "..#####.", "..#####.", "..####..", "..###...", ".#......", "#.#.....", "##......"});
      GLYPHS.put("bag", new String[]{"..####..", "..#..#..", ".######.", "#......#", "#.####.#", "#......#", "#......#", ".######."});
      GLYPHS.put("controller", new String[]{"########", "#......#", "#....#.#", "#.#..#.#", "#.#.##.#", "########", "...##...", ".######."});
      GLYPHS.put("more", new String[]{"........", "........", "........", "##.##.##", "##.##.##", "........", "........", "........"});
      GLYPHS.put("radio", new String[]{"#......#", "#.#..#.#", "#.#..#.#", "#.#..#.#", "#..##..#", "...##...", "...##...", "..####.."});
      GLYPHS.put("hidden", new String[]{".......#", "..#####.", ".#...##.", "#..##..#", "#..##..#", ".##...#.", ".#####..", "#......."});
      GLYPHS.put("scale", new String[]{"####....", "##......", "#.#.....", "#..#....", "....#..#", ".....#.#", "......##", "....####"});
      GLYPHS.put("swap", new String[]{".....#..", "#######.", ".....#..", "........", "..#.....", ".#######", "..#.....", "........"});
      GLYPHS.put("funnel", new String[]{"########", ".######.", "..####..", "...##...", "...##...", "...##...", "...#....", "........"});
      GLYPHS.put("drop", new String[]{"...#....", "...#....", "..###...", ".#####..", ".#####..", ".#####..", "..###...", "........"});
      // Port-only glyph: SccTerminalScreen's close button uses "back"; the original
      // shipped no such entry in this map.
      GLYPHS.put("back", new String[]{"........", "...##...", "..##....", ".##.....", "##......", ".##.....", "..##....", "...##..."});
   }
}
