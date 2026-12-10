package de.scc.calculator.client.screen;

import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.QuarryArea;
import de.scc.calculator.network.QuarrySurvey;
import de.scc.calculator.network.QuarrySurveyItem;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.payload.QuarrySurveyPayload;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * Quarry Survey Tool editor, ported faithfully from SCC 1.6.5
 * ({@code QuarrySurveyScreen}, 512 decompiled lines): the panel layout, the six
 * slider rows (offset X/Z/top, size width/length/depth) with drag and scroll
 * steps, the number fields with typing and commit, the map sketch (reach box,
 * area, core/back marker and A/B points), the tier badge, the linked/limits/area
 * lines, tooltips and the reset/close buttons are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code QuarrySurveyItem.Survey} became {@link QuarrySurvey}, the
 *       port's immutable survey record; {@code survey.core()/back()/a()/b()} and
 *       the limit accessors keep their names.</li>
 *   <li>{@code StarQuarryBlockEntity.areaOf(...)} and its nested
 *       {@code Area} became {@link QuarryArea#from(net.minecraft.core.BlockPos,
 *       net.minecraft.core.Direction, int[], int, int, int)} and
 *       {@link QuarryArea}, the port's extraction of the same area algorithm
 *       (same bounds accessors; it additionally keeps the whole column inside
 *       the build limits).</li>
 *   <li>{@code StarQuarryBlockEntity.effective(int)} became
 *       {@link StarQuarryBlockEntity#field(int)}: the Fabric block entity only
 *       exposes the persisted fields, and the values are clamped again by
 *       {@link QuarrySurvey#clampAll(int[])}.</li>
 *   <li>{@code QuarrySurveyOverlay.preview(...)} is not ported (the world-space
 *       preview is a separate client renderer), so the preview calls are
 *       omitted; the in-panel map sketch still draws the reach box and area.</li>
 *   <li>The field save is sent through the Fabric transport:
 *       {@link QuarrySurveyPayload} lives in {@code network.payload} and
 *       {@link PlatformNetworkClient#sendToServer} replaces
 *       {@code PacketDistributor.sendToServer}; the debounced flush, dirty flag
 *       and {@code devSet/devLimits} helpers match the original.</li>
 * </ul>
 */
public class QuarrySurveyScreen extends SccPanelScreen implements SccTextInput {
   private static final int[] ROWS = new int[]{3, 4, 5, 1, 0, 2};
   private static final int ROW_H = 15;
   private static final int LABEL_W = 52;
   private static final int SLIDER_X = 62;
   private static final int SLIDER_W = 84;
   private static final int NUM_X = 150;
   private static final int NUM_W = 36;
   private static final int MAP_X = 194;
   private static final int MAP_Y = 20;
   private static final int MAP_W = 100;
   private static final int MAP_H = 112;
   private final InteractionHand hand;
   private final QuarrySurvey survey;
   private int[] fields;
   private final List<SccButton> buttons = new ArrayList<>();
   private int dragging = -1;
   private int typing = -1;
   private String typed = "";
   private boolean dirty;
   private int sendWait;

   private QuarrySurveyScreen(InteractionHand hand, QuarrySurvey survey) {
      super(Component.translatable("item.scc.quarry_survey_tool"));
      this.hand = hand;
      this.survey = survey;
      this.fields = survey.clampAll(survey.fields());
   }

   public static void open(InteractionHand hand) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         ItemStack stack = minecraft.player.getItemInHand(hand);
         QuarrySurvey survey = QuarrySurveyItem.survey(stack);
         if (survey != null) {
            minecraft.setScreen(new QuarrySurveyScreen(hand, survey));
         }
      }
   }

   @Override
   public boolean sccTyping() {
      return this.typing >= 0;
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 300);
      this.panelH = Math.min(this.height - 20, 204);
      this.left = Math.max(10, Math.min(24, (this.width - this.panelW) / 2));
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.survey.reset").getString(), this::resetToQuarry)
               .bounds(this.left + 6, this.top + this.panelH - 20, 110, 15)
               .icon("cycle")
               .tooltip(Component.translatable("scc.gui.survey.reset.tip").getString())
         );
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15)
               .icon("close")
         );
   }

   private void resetToQuarry() {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level != null && minecraft.level.getBlockEntity(this.survey.core()) instanceof StarQuarryBlockEntity quarry) {
         int[] values = new int[6];

         for (int field = 0; field < 6; field++) {
            values[field] = quarry.field(field);
         }

         this.change(values);
      } else if (this.survey.a() != null && this.survey.b() != null) {
         this.change(this.survey.fieldsFor(this.survey.a(), this.survey.b()));
      }
   }

   private void change(int[] values) {
      int[] clamped = this.survey.clampAll(values);
      if (!Arrays.equals(clamped, this.fields)) {
         this.fields = clamped;
         this.dirty = true;
      }
   }

   private void set(int field, int value) {
      int[] values = this.fields.clone();
      values[field] = value;
      this.change(values);
   }

   @Override
   public void tick() {
      super.tick();
      if (this.dirty && ++this.sendWait >= 3) {
         this.flush();
      }
   }

   private void flush() {
      if (this.dirty) {
         this.dirty = false;
         this.sendWait = 0;
         PlatformNetworkClient.sendToServer(
               new QuarrySurveyPayload(this.hand == InteractionHand.OFF_HAND, this.fields.clone()));
      }
   }

   @Override
   public void removed() {
      this.commitTyped();
      this.flush();
      super.removed();
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
   }

   private int min(int field) {
      return switch (field) {
         case 3, 4 -> -this.survey.maxSide();
         case 5 -> -this.survey.maxDepth();
         default -> 1;
      };
   }

   private int max(int field) {
      return switch (field) {
         case 2 -> this.survey.maxDepth();
         case 3 -> this.survey.maxSide() + this.survey.maxSize() - this.fields[1];
         case 4 -> this.survey.maxSide() + this.survey.maxSize() - this.fields[0];
         case 5 -> this.survey.maxHeight();
         default -> this.survey.maxSize();
      };
   }

   private int rgb() {
      SccTier tier = this.survey.sccTier();
      return tier == SccTier.BASIC ? 14722618 : tier.color() & 16777215;
   }

   private int rowY(int row) {
      return this.top + (row < 3 ? 32 : 46) + row * ROW_H;
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      int rgb = this.rgb();
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
      StarFx.frame(graphics, this.left, this.top, this.panelW, this.panelH, rgb);
      String tierName = Component.translatable("scc.tier." + this.survey.sccTier().getSerializedName()).getString();
      StarFx.badge(graphics, this.font, tierName, this.left + this.panelW - 8, this.top + 4, rgb);
      SccGui.clipped(graphics, this.font, this.getTitle().getString(), this.left + 8, this.top + 4,
            this.panelW - 24 - this.font.width(tierName), SccGui.ACCENT);
      StarFx.section(graphics, this.font, Component.translatable("scc.gui.survey.offset").getString(),
            this.left + 8, this.top + 20, this.left + 186, rgb);
      StarFx.section(graphics, this.font, Component.translatable("scc.gui.survey.size").getString(),
            this.left + 8, this.top + 79, this.left + 186, rgb);
      int hoveredRow = -1;

      for (int row = 0; row < ROWS.length; row++) {
         int field = ROWS[row];
         int y = this.rowY(row);
         SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.quarry.f." + field).getString(),
               this.left + 8, y + 2, LABEL_W, SccGui.MUTED);
         this.slider(graphics, this.left + SLIDER_X, y + 1, field, rgb,
               this.dragging == row || this.overSlider(row, mouseX, mouseY));
         if (this.typing == row) {
            SccGui.textField(graphics, this.font, this.typed, this.left + NUM_X, y, NUM_W, 11, true, "");
         } else {
            SccGui.inset(graphics, this.left + NUM_X, y, NUM_W, 11);
            String value = String.valueOf(this.fields[field]);
            graphics.drawString(this.font, value, this.left + NUM_X + NUM_W - 3 - this.font.width(value), y + 2,
                  SccGui.TEXT, false);
         }

         if (mouseX >= this.left + 8 && mouseX < this.left + NUM_X + NUM_W && mouseY >= y && mouseY < y + ROW_H - 2) {
            hoveredRow = row;
         }
      }

      StarFx.stage(graphics, this.left + MAP_X - 1, this.top + MAP_Y - 1, MAP_W + 2, MAP_H + 2, rgb,
            this.survey.core().asLong());
      this.sketch(graphics, this.left + MAP_X, this.top + MAP_Y, MAP_W, MAP_H, rgb);
      int infoY = this.top + 138;
      BlockPos core = this.survey.core();
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable(
               "scc.gui.survey.linked",
               Component.translatable("scc.tier." + this.survey.sccTier().id()), core.getX(), core.getY(), core.getZ()
            )
            .getString(),
         this.left + 8,
         infoY,
         this.panelW - 16,
         SccGui.TEXT
      );
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable("scc.gui.survey.limits", this.survey.maxSize(), this.survey.maxSide(), this.survey.maxDepth())
            .getString(),
         this.left + 8,
         infoY + 11,
         this.panelW - 16,
         SccGui.MUTED
      );
      QuarryArea area = QuarryArea.from(
         this.survey.core(), this.survey.back(), this.fields, this.survey.minY(), this.survey.maxY(), 1
      );
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable("scc.gui.survey.area", area.sizeX(), area.sizeZ(), area.sizeY(), area.maxY(), area.minY())
            .getString(),
         this.left + 8,
         infoY + 22,
         this.panelW - 16,
         -8519760
      );
      SccGui.fitted(graphics, this.font, Component.translatable("scc.gui.survey.hint").getString(),
            this.left + 8, infoY + 36, this.panelW - 16, SccGui.MUTED);
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         if (hoveredRow >= 0 && this.dragging < 0) {
            int field = ROWS[hoveredRow];
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("scc.gui.quarry.f." + field).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("scc.gui.quarry.f." + field + ".tip").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("scc.gui.survey.range", this.min(field), this.max(field))
                  .withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("scc.gui.survey.step").withStyle(ChatFormatting.DARK_GRAY));
            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         } else if (mouseX >= this.left + MAP_X && mouseX < this.left + MAP_X + MAP_W
               && mouseY >= this.top + MAP_Y && mouseY < this.top + MAP_Y + MAP_H) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("scc.gui.survey.map").withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("scc.gui.survey.map.tip").withStyle(ChatFormatting.GRAY));
            lines.add(
               Component.literal(area.minX() + " " + area.maxY() + " " + area.minZ() + "  →  "
                     + area.maxX() + " " + area.minY() + " " + area.maxZ())
                  .withStyle(ChatFormatting.DARK_GRAY)
            );
            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         }
      }
   }

   private void slider(GuiGraphics graphics, int x, int y, int field, int rgb, boolean hovered) {
      int min = this.min(field);
      int max = this.max(field);
      float progress = max <= min ? 1.0F : (float)(this.fields[field] - min) / (max - min);
      SccGui.inset(graphics, x, y + 2, SLIDER_W, 6);
      int fill = Math.round(82.0F * progress);
      if (fill > 0) {
         StarFx.vGradient(
            graphics, x + 1, y + 3, x + 1 + fill, y + 7, StarFx.blend(0xFF000000 | rgb, -1, 0.2F),
            StarFx.blend(0xFF000000 | rgb, -16777216, 0.4F)
         );
      }

      if (min < 0 && max > 0) {
         int zero = x + 1 + Math.round(82.0F * ((float)(-min) / (max - min)));
         graphics.fill(zero, y + 1, zero + 1, y + 9, StarFx.argb(16777215, 0.35F));
      }

      int knob = x + 1 + fill;
      graphics.fill(knob - 2, y, knob + 2, y + 10, hovered ? -1 : StarFx.blend(0xFF000000 | rgb, -1, 0.5F));
      graphics.fill(knob - 1, y + 1, knob + 1, y + 9, 0xFF000000 | rgb);
      if (hovered) {
         StarFx.glow(graphics, knob, y + 5, 5, rgb, 0.5F);
      }
   }

   private void sketch(GuiGraphics graphics, int x, int y, int width, int height, int rgb) {
      AABB reach = this.survey.reachBox(this.survey.core().getY());
      QuarryArea area = QuarryArea.from(
         this.survey.core(), this.survey.back(), this.fields, this.survey.minY(), this.survey.maxY(), 1
      );
      double spanX = reach.maxX - reach.minX;
      double spanZ = reach.maxZ - reach.minZ;
      float scale = (float)Math.min((width - 12) / spanX, (height - 22) / spanZ);
      double originX = x + (width - spanX * scale) / 2.0;
      double originY = y + 4 + (height - 16 - spanZ * scale) / 2.0;
      DoubleUnaryOperator toX = value -> originX + (value - reach.minX) * scale;
      DoubleUnaryOperator toY = value -> originY + (value - reach.minZ) * scale;
      int reachX1 = (int)Math.round(toX.applyAsDouble(reach.minX));
      int reachX2 = (int)Math.round(toX.applyAsDouble(reach.maxX));
      int reachZ1 = (int)Math.round(toY.applyAsDouble(reach.minZ));
      int reachZ2 = (int)Math.round(toY.applyAsDouble(reach.maxZ));
      graphics.fill(reachX1, reachZ1, reachX2, reachZ2, StarFx.argb(rgb, 0.08F));
      SccGui.outline(graphics, reachX1, reachZ1, reachX2 - reachX1, reachZ2 - reachZ1, StarFx.argb(rgb, 0.7F));
      StarFx.corners(graphics, reachX1 - 1, reachZ1 - 1, reachX2 - reachX1 + 2, reachZ2 - reachZ1 + 2, 4,
            StarFx.argb(rgb, 1.0F));
      int areaX1 = (int)Math.floor(toX.applyAsDouble(area.minX()));
      int areaX2 = (int)Math.ceil(toX.applyAsDouble(area.maxX() + 1));
      int areaZ1 = (int)Math.floor(toY.applyAsDouble(area.minZ()));
      int areaZ2 = (int)Math.ceil(toY.applyAsDouble(area.maxZ() + 1));
      areaX2 = Math.max(areaX2, areaX1 + 2);
      areaZ2 = Math.max(areaZ2, areaZ1 + 2);
      float pulse = 0.75F + 0.25F * (float)Math.sin(StarFx.time() * 0.15F);
      graphics.fill(areaX1, areaZ1, areaX2, areaZ2, StarFx.argb(8257456, 0.28F));
      SccGui.outline(graphics, areaX1, areaZ1, areaX2 - areaX1, areaZ2 - areaZ1, StarFx.argb(8257456, pulse));
      BlockPos core = this.survey.core();
      int coreX = (int)Math.round(toX.applyAsDouble(core.getX() + 0.5));
      int coreZ = (int)Math.round(toY.applyAsDouble(core.getZ() + 0.5));
      Direction back = this.survey.back();
      StarFx.wire(graphics, coreX, coreZ, coreX + back.getStepX() * 7, coreZ + back.getStepZ() * 7, -14802);
      StarFx.glow(graphics, coreX, coreZ, 4, 16762414, 0.7F);
      graphics.fill(coreX - 1, coreZ - 1, coreX + 2, coreZ + 2, -14802);

      for (BlockPos point : new BlockPos[]{this.survey.a(), this.survey.b()}) {
         if (point != null) {
            int pointX = (int)Math.round(toX.applyAsDouble(point.getX() + 0.5));
            int pointZ = (int)Math.round(toY.applyAsDouble(point.getZ() + 0.5));
            graphics.fill(pointX - 1, pointZ - 1, pointX + 2, pointZ + 2, -10955009);
         }
      }

      graphics.drawString(this.font, "N", x + width - 8, y + 2, -1593835521, true);
      String size = area.sizeX() + "×" + area.sizeZ() + "×" + area.sizeY();
      SccGui.clipped(graphics, this.font, size, x + 3, y + height - 10, width - 6, -520093697);
   }

   private boolean overSlider(int row, double mouseX, double mouseY) {
      int y = this.rowY(row);
      return mouseX >= this.left + SLIDER_X - 2 && mouseX < this.left + SLIDER_X + SLIDER_W + 2
            && mouseY >= y && mouseY < y + 11;
   }

   private int numberFieldAt(double mouseX, double mouseY) {
      if (!(mouseX < this.left + NUM_X) && !(mouseX >= this.left + NUM_X + NUM_W)) {
         for (int row = 0; row < ROWS.length; row++) {
            int y = this.rowY(row);
            if (mouseY >= y && mouseY < y + 11) {
               return row;
            }
         }

         return -1;
      } else {
         return -1;
      }
   }

   private void dragTo(double mouseX) {
      if (this.dragging >= 0) {
         int field = ROWS[this.dragging];
         int min = this.min(field);
         int max = this.max(field);
         double progress = Math.max(0.0, Math.min(1.0, (mouseX - this.left - SLIDER_X - 1.0) / 82.0));
         this.set(field, (int)Math.round(min + progress * (max - min)));
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      int fieldRow = this.numberFieldAt(mouseX, mouseY);
      if (fieldRow >= 0 && button == 0) {
         this.commitTyped();
         this.typing = fieldRow;
         this.typed = "";
         return true;
      }

      this.commitTyped();

      for (SccButton entry : this.buttons) {
         if (entry.active && entry.click(mouseX, mouseY)) {
            return true;
         }
      }

      for (int row = 0; row < ROWS.length; row++) {
         if (button == 0 && this.overSlider(row, mouseX, mouseY)) {
            this.dragging = row;
            this.dragTo(mouseX);
            return true;
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
      if (this.dragging >= 0) {
         this.dragTo(mouseX);
         return true;
      } else {
         return super.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
      }
   }

   @Override
   protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
      if (this.dragging >= 0) {
         this.dragging = -1;
         this.flush();
         return true;
      } else {
         return super.sccMouseReleased(mouseX, mouseY, button);
      }
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      for (int row = 0; row < ROWS.length; row++) {
         int y = this.rowY(row);
         if (mouseX >= this.left + 8 && mouseX < this.left + NUM_X + NUM_W
               && mouseY >= y && mouseY < y + ROW_H) {
            int step = hasControlDown() ? 64 : (hasShiftDown() ? 16 : 1);
            this.set(ROWS[row], this.fields[ROWS[row]] + (scrollY > 0.0 ? step : -step));
            return true;
         }
      }

      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   private void commitTyped() {
      if (this.typing >= 0) {
         int field = ROWS[this.typing];
         this.typing = -1;
         String text = this.typed.trim();
         this.typed = "";
         if (!text.isEmpty() && !text.equals("-")) {
            try {
               this.set(field, Integer.parseInt(text));
            } catch (NumberFormatException ignored) {
            }
         }
      }
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (this.typing < 0) {
         return super.charTyped(character, modifiers);
      }

      if (character >= '0' && character <= '9' && this.typed.replace("-", "").length() < 5
            || character == '-' && this.typed.isEmpty()) {
         this.typed = this.typed + character;
      }

      return true;
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.typing < 0) {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }

      if (keyCode == 259) {
         if (!this.typed.isEmpty()) {
            this.typed = this.typed.substring(0, this.typed.length() - 1);
         }
      } else if (keyCode == 257 || keyCode == 335 || keyCode == 258) {
         int next = this.typing + 1;
         boolean down = keyCode == 258;
         this.commitTyped();
         if (down && next < ROWS.length) {
            this.typing = next;
         }
      } else if (keyCode == 256) {
         this.typing = -1;
         this.typed = "";
      }

      return true;
   }

   public static void devSet(int field, int value) {
      if (Minecraft.getInstance().screen instanceof QuarrySurveyScreen screen) {
         screen.set(field, value);
         screen.flush();
      }
   }

   public static String devLimits() {
      if (!(Minecraft.getInstance().screen instanceof QuarrySurveyScreen screen)) {
         return "no survey screen";
      }

      StringBuilder limits = new StringBuilder();
      for (int field : ROWS) {
         limits.append(field).append('=').append(screen.min(field)).append("..").append(screen.max(field))
               .append('(').append(screen.fields[field]).append(") ");
      }

      return limits.toString().trim();
   }
}
