package de.scc.calculator.client;

import de.scc.calculator.client.screen.SccButton;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.client.screen.SccPanelScreen;
import de.scc.calculator.network.DesignBrushItem;
import de.scc.calculator.network.payload.DesignBrushPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Design Brush picker, ported from SCC 1.6.5 {@code DesignBrushScreen}.
 *
 * <p>Same panel as the original: a scrollable design list with colour
 * swatches on the left and the description column with the 3D block preview on
 * the right. Picking a row stores the design on the brush through
 * {@link DesignBrushPayload} and requests the block textures for the preview.</p>
 *
 * <p>Fabric adaptation: the payload travels with
 * {@link ClientPlayNetworking#send} instead of NeoForge's
 * {@code PacketDistributor}, and the payload record lives in
 * {@code de.scc.calculator.network.payload}. Everything else (layout, palette,
 * buttons, tooltips, keyboard, interactions) is unchanged.</p>
 */
public class DesignBrushScreen extends SccPanelScreen {
   private static final int ROW = 13;
   private static final int LIST_W = 120;
   private static final int TOP_PAD = 20;
   private static final int BOTTOM_PAD = 24;
   private final List<String> entries = new ArrayList<>();
   private final InteractionHand hand;
   private final List<SccButton> buttons = new ArrayList<>();
   private String picked;
   private int scroll;

   private DesignBrushScreen(InteractionHand hand, @Nullable String design) {
      super(Component.translatable("item.scc.design_brush"));
      this.hand = hand;
      this.entries.add("");
      this.entries.addAll(SccDesigns.ids());
      this.picked = design == null ? "" : design;
   }

   public static void open(InteractionHand hand) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null) {
         ItemStack stack = minecraft.player.getItemInHand(hand);
         minecraft.setScreen(new DesignBrushScreen(hand, DesignBrushItem.design(stack)));
      }
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 300);
      this.panelH = Math.min(this.height - 20, 210);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15)
               .icon("close")
         );
      int index = this.entries.indexOf(this.picked);
      this.scroll = Math.max(0, Math.min(this.maxScroll(), index - 3));
   }

   private int visible() {
      return Math.max(1, (this.panelH - 20 - 24) / 13);
   }

   private int maxScroll() {
      return Math.max(0, this.entries.size() - this.visible());
   }

   static int[] swatch(@Nullable String design) {
      if (design == null || design.isEmpty()) {
         return new int[]{12107464, 3818064};
      }

      if ("dark".equals(design)) {
         return new int[]{2239032, 790293};
      }

      if ("light".equals(design)) {
         return new int[]{12898011, 5200491};
      }

      SccDesigns.Design candidate = SccDesigns.byId(design);
      return candidate == null ? new int[]{8421504, 2105376} : new int[]{candidate.base(), candidate.edge()};
   }

   private static String label(String design) {
      return design.isEmpty() ? Component.translatable("scc.brush.standard").getString() : Component.translatable("scc.design." + design).getString();
   }

   @Nullable
   private String hovered(int mouseX, int mouseY) {
      int x = this.left + 6;
      int y = this.top + 20;
      if (mouseX >= x && mouseX < x + 120 && mouseY >= y && mouseY < y + this.visible() * 13) {
         int index = this.scroll + (mouseY - y) / 13;
         return index >= 0 && index < this.entries.size() ? this.entries.get(index) : null;
      } else {
         return null;
      }
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.renderBackground(graphics, mouseX, mouseY, partialTick);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
      SccGui.clipped(graphics, this.font, this.title.getString(), this.left + 6, this.top + 4, this.panelW - 12, SccGui.ACCENT);
      int listX = this.left + 6;
      int listY = this.top + 20;
      int rows = this.visible();
      graphics.enableScissor(listX, listY, listX + 120, listY + rows * 13);

      for (int index = this.scroll; index < this.entries.size() && index < this.scroll + rows; index++) {
         String entry = this.entries.get(index);
         int rowY = listY + (index - this.scroll) * 13;
         if (entry.equals(this.picked)) {
            graphics.fill(listX, rowY, listX + 120 - 6, rowY + 13, SccGui.HEADER);
         }

         if (mouseX >= listX && mouseX < listX + 120 - 6 && mouseY >= rowY && mouseY < rowY + 13) {
            graphics.fill(listX, rowY, listX + 120 - 6, rowY + 13, SccGui.ROW_HOVER);
         }

         int[] colors = swatch(entry);
         graphics.fill(listX + 2, rowY + 1, listX + 12, rowY + 11, 0xFF000000 | colors[1]);
         graphics.fill(listX + 4, rowY + 3, listX + 10, rowY + 9, 0xFF000000 | colors[0]);
         SccGui.clipped(graphics, this.font, label(entry), listX + 16, rowY + 2, 96, SccGui.TEXT);
      }

      graphics.disableScissor();
      if (this.maxScroll() > 0) {
         SccGui.verticalScrollbar(graphics, listX + 120 - 5, listY, rows * 13, this.entries.size(), 1, rows, this.scroll);
      }

      String hovered = this.hovered(mouseX, mouseY);
      String shown = hovered != null ? hovered : this.picked;
      String design = shown.isEmpty() ? SccDesigns.current() : shown;
      int previewX = listX + 120 + 6;
      int previewW = this.left + this.panelW - 6 - previewX;
      SccGui.clipped(graphics, this.font, label(shown), previewX, listY, previewW, SccGui.ACCENT);
      DesignPreview.scene(graphics, previewX, listY + 12, previewW, 80.0F, design);
      int textY = listY + 98;
      MutableComponent description = Component.translatable(shown.isEmpty() ? "scc.brush.gui.standard" : "scc.brush.gui.design");
      textY += SccGui.wrapped(graphics, this.font, description, previewX, textY, previewW, 3, SccGui.MUTED);
      if (!shown.isEmpty() && !BlockDesignClient.ready(shown)) {
         SccGui.wrapped(graphics, this.font, Component.translatable("scc.brush.notLoaded"), previewX, textY + 4, previewW, 4, SccGui.WARN);
      } else {
         SccGui.wrapped(graphics, this.font, Component.translatable("scc.brush.gui.hint"), previewX, textY + 4, previewW, 4, SccGui.MUTED);
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton widget : this.buttons) {
         if (widget.click(mouseX, mouseY)) {
            return true;
         }
      }

      String hovered = this.hovered((int) mouseX, (int) mouseY);
      if (hovered != null) {
         this.pick(hovered);
         return true;
      } else {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }
   }

   static void devPick(String design) {
      Minecraft minecraft = Minecraft.getInstance();
      if (!(minecraft.screen instanceof DesignBrushScreen)) {
         open(InteractionHand.MAIN_HAND);
      }

      if (minecraft.screen instanceof DesignBrushScreen screen) {
         screen.pick("-".equals(design) ? "" : design);
      }
   }

   private void pick(String design) {
      this.picked = design;
      ClientPlayNetworking.send(new DesignBrushPayload(design, this.hand == InteractionHand.OFF_HAND));
      if (!design.isEmpty()) {
         BlockDesignClient.need(design);
         BlockDesignClient.tellIfMissing(design);
      }
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int) Math.signum(scrollY) * 2));
      return true;
   }

   @Override
   public void removed() {
      super.removed();
      DesignPreview.release();
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }
}
