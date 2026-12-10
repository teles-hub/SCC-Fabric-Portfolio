package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.jetbrains.annotations.Nullable;

/**
 * Black-hole dump window of the storage terminal.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.HoleDialog}. Layout, fields,
 * limits and validation are the original ones. Fabric adaptations:</p>
 * <ul>
 *   <li>{@code HoleInfoPayload} is not part of the port, so {@link Info}
 *       mirrors its fields and {@link #receive(Info)} is the handler a future
 *       payload registration would call.</li>
 *   <li>The dump request ({@code HoleDumpPayload}, original
 *       {@code HoleDialog.java:105-109}) is not sent: neither the payload nor
 *       its server handler (which needs the Stellar Cradle) exists in the
 *       port. Without an answer the dialog stays in the original "looking
 *       for a black hole" state; every other behaviour is unchanged.</li>
 * </ul>
 */
public final class HoleDialog {
   @Nullable
   private static HoleDialog current;
   private boolean open;
   private BlockPos terminal = BlockPos.ZERO;
   @Nullable
   private StackKey item;
   private boolean carried;
   private ItemStack icon = ItemStack.EMPTY;
   @Nullable
   private Info info;
   private int mode = 1;
   private String typed = "";
   private boolean armed;
   private int x;
   private int y;
   private static final int W = 216;
   private static final int H = 164;
   private final List<SccButton> buttons = new ArrayList<>();
   private SccButton one;
   private SccButton stack;
   private SccButton all;
   private SccButton confirm;
   private long listedCount = -1L;

   /**
    * Port mirror of the original {@code HoleInfoPayload}: the hole answer
    * carries the item key, the source, the hole state and the amounts shown by
    * the dialog.
    */
   public record Info(
         String key, boolean carried, boolean hole, boolean allowed, long free, long reserved,
         int perItem, long thrown, long fe, String where, boolean cleared) {
   }

   public boolean isOpen() {
      return this.open;
   }

   public boolean typing() {
      return this.open && this.mode == 3;
   }

   public void openNetwork(BlockPos terminal, StackKey item, int width, int height) {
      this.openNetwork(terminal, item, -1L, width, height);
   }

   public void openNetwork(BlockPos terminal, StackKey item, long listedCount, int width, int height) {
      this.start(terminal, item, false, item.display().copy(), width, height);
      this.listedCount = listedCount;
   }

   private boolean ghost() {
      return this.info != null && this.info.cleared() && !this.carried && this.listedCount != 0L;
   }

   public void openCarried(BlockPos terminal, ItemStack icon, int width, int height) {
      this.start(terminal, null, true, icon.copy(), width, height);
   }

   public void openHint(BlockPos terminal, int width, int height) {
      this.start(terminal, null, false, ItemStack.EMPTY, width, height);
   }

   private void start(BlockPos terminal, @Nullable StackKey item, boolean carried, ItemStack icon,
                      int width, int height) {
      this.terminal = terminal;
      this.item = item;
      this.carried = carried;
      this.icon = icon;
      this.info = null;
      this.mode = 1;
      this.listedCount = -1L;
      this.typed = "";
      this.armed = false;
      this.x = (width - 216) / 2;
      this.y = (height - 164) / 2;
      this.open = true;
      current = this;
      this.layout();
      // The HoleDumpPayload request is not sent: the payload and its server handler
      // are not part of the port (original HoleDialog.java:91,105-109).
   }

   public void close() {
      this.open = false;
      if (current == this) {
         current = null;
      }
   }

   private boolean hasItem() {
      return this.item != null || this.carried;
   }

   public static void receive(Info info) {
      HoleDialog dialog = current;
      if (dialog != null && dialog.open) {
         String key = dialog.item == null ? "" : dialog.item.encode();
         if (info.carried() == dialog.carried && info.key().equals(key)) {
            if (info.thrown() > 0L) {
               dialog.close();
            } else {
               dialog.info = info;
            }
         }
      }
   }

   private void layout() {
      this.buttons.clear();
      int row = this.y + 84;
      this.one = new SccButton(Component.translatable("scc.gui.hole.one").getString(), () -> this.pick(0))
            .bounds(this.x + 8, row, 30, 14);
      this.stack = new SccButton(Component.translatable("scc.gui.hole.stack").getString(), () -> this.pick(1))
            .bounds(this.x + 41, row, 46, 14);
      this.all = new SccButton(Component.translatable("scc.gui.hole.all").getString(), () -> this.pick(2))
            .bounds(this.x + 90, row, 40, 14);
      this.confirm = new SccButton("", this::fire).bounds(this.x + 8, this.y + 164 - 22, 140, 16);
      this.confirm.alert = true;
      SccButton cancel = new SccButton(Component.translatable("scc.gui.hole.cancel").getString(), this::close)
            .bounds(this.x + 216 - 64, this.y + 164 - 22, 56, 16);
      if (this.hasItem()) {
         this.buttons.add(this.one);
         this.buttons.add(this.stack);
         this.buttons.add(this.all);
         this.buttons.add(this.confirm);
      }

      this.buttons.add(cancel);
   }

   private void pick(int mode) {
      this.mode = mode;
      this.armed = false;
   }

   private long amount() {
      long free = this.info == null ? 0L : this.info.free();

      long wanted = switch (this.mode) {
         case 0 -> 1L;
         case 1 -> Math.max(1, this.icon.getMaxStackSize());
         case 2 -> free;
         default -> parse(this.typed);
      };
      return Math.max(0L, Math.min(wanted, free));
   }

   private static long parse(String text) {
      if (text.isEmpty()) {
         return 0L;
      }

      try {
         return Long.parseLong(text);
      } catch (NumberFormatException error) {
         return Long.MAX_VALUE;
      }
   }

   private boolean ready() {
      return this.info != null && this.info.hole() && this.info.allowed() && this.amount() > 0L;
   }

   private List<Component> risks() {
      ArrayList<Component> lines = new ArrayList(3);
      if (this.icon.isEmpty()) {
         return lines;
      }

      if (this.icon.isEnchanted() || this.icon.has(DataComponents.STORED_ENCHANTMENTS)) {
         lines.add(Component.translatable("scc.gui.hole.warn.enchanted"));
      }

      if (this.icon.has(DataComponents.CUSTOM_NAME)) {
         lines.add(Component.translatable("scc.gui.hole.warn.named"));
      }

      ItemContainerContents container = this.icon.get(DataComponents.CONTAINER);
      BundleContents bundle = this.icon.get(DataComponents.BUNDLE_CONTENTS);
      if (container != null && container.nonEmptyStream().findAny().isPresent()
            || bundle != null && !bundle.isEmpty()) {
         lines.add(Component.translatable("scc.gui.hole.warn.contents"));
      }

      return lines;
   }

   private void fire() {
      if (this.ready()) {
         if (!this.risks().isEmpty() && !this.armed) {
            this.armed = true;
         } else {
            // The throw request is not sent (original HoleDialog.java:206); no hole
            // payload exists in the port, so the answer can never arrive.
            this.info = null;
            this.armed = false;
         }
      }
   }

   public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
      if (this.open) {
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 400.0F);

         try {
            graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), SccGui.MODAL_VEIL);
            SccGui.panel(graphics, this.x, this.y, 216, 164, SccGui.BG);
            SccGui.header(graphics, this.x + 1, this.y + 1, 214, 14);
            MutableComponent title = Component.translatable("scc.gui.hole.title");
            graphics.drawString(font, title, this.x + (216 - font.width(title)) / 2, this.y + 4,
                  SccGui.BAD, false);
            int row = this.y + 20;
            if (this.hasItem()) {
               graphics.renderItem(this.icon, this.x + 8, row);
               SccGui.clipped(graphics, font, this.icon.getHoverName().getString(), this.x + 28,
                     row + 4, 180, SccGui.TEXT);
            }

            row += 20;
            row = this.status(graphics, font, row);
            if (this.hasItem()) {
               this.one.selected = this.mode == 0;
               this.stack.selected = this.mode == 1;
               this.all.selected = this.mode == 2;
               int fieldX = this.x + 134;
               SccGui.textField(graphics, font, this.typed, fieldX, this.y + 84, 74, 14,
                     this.mode == 3, Component.translatable("scc.gui.hole.amount.hint").getString());
               long count = this.amount();
               int lineY = this.y + 102;
               long fe = this.info == null ? 0L : count * this.info.perItem();
               if (this.info != null && this.info.hole()) {
                  graphics.drawString(font, Component.translatable("scc.gui.hole.fe", SccGui.num(fe)),
                        this.x + 8, lineY, SccGui.MUTED, false);
               }

               lineY += 10;
               List<Component> risks = this.risks();
               if (!risks.isEmpty()) {
                  graphics.drawString(font, font.plainSubstrByWidth(risks.get(0).getString(), 200),
                        this.x + 8, lineY, SccGui.WARN, false);
                  lineY += 10;
               }

               graphics.drawString(font,
                     font.plainSubstrByWidth(Component.translatable("scc.gui.hole.gone").getString(), 200),
                     this.x + 8, lineY, SccGui.BAD, false);
               this.confirm.active = this.ready();
               this.confirm.label = this.armed
                     ? Component.translatable("scc.gui.hole.confirm.again").getString()
                     : Component.translatable("scc.gui.hole.confirm", SccGui.num(count)).getString();
            } else {
               SccGui.wrapped(graphics, font,
                     Component.translatable("scc.gui.hole.noitem", holeKeyName()),
                     this.x + 8, row + 4, 200, 6, SccGui.MUTED);
            }

            SccButton.renderAll(this.buttons, graphics, font, mouseX, mouseY);
            if (this.hasItem() && mouseX >= this.x + 8 && mouseX < this.x + 216 - 8
                  && mouseY >= this.y + 102 && mouseY < this.y + 132) {
               List<Component> risks = this.risks();
               if (!risks.isEmpty()) {
                  SccGui.tooltip(graphics, font, risks, mouseX, mouseY);
               }
            }
         } finally {
            graphics.pose().popPose();
         }
      }
   }

   /**
    * Port stand-in for {@code SccKeyMappings.HOLE.getTranslatedKeyMessage()}:
    * resolves the registered {@code key.scc.hole} mapping and shows "?" when
    * it is absent (original {@code HoleDialog.java:265}).
    */
   public static Component holeKeyName() {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft != null) {
         for (KeyMapping mapping : minecraft.options.keyMappings) {
            if ("key.scc.hole".equals(mapping.getName())) {
               return mapping.getTranslatedKeyMessage();
            }
         }
      }

      return Component.literal("?");
   }

   private int status(GuiGraphics graphics, Font font, int row) {
      if (this.info == null) {
         graphics.drawString(font, Component.translatable("scc.gui.hole.asking"), this.x + 8, row,
               SccGui.MUTED, false);
         return row + 10;
      }

      if (this.ghost()) {
         return row + SccGui.wrapped(graphics, font, Component.translatable("scc.gui.hole.ghost"),
               this.x + 8, row, 200, 3, SccGui.WARN);
      }

      if (!this.info.hole()) {
         return row + SccGui.wrapped(graphics, font, Component.translatable("scc.gui.hole.none"),
               this.x + 8, row, 200, 4, SccGui.BAD);
      }

      graphics.drawString(font, Component.translatable("scc.gui.hole.at", this.info.where()),
            this.x + 8, row, SccGui.GOOD, false);
      row += 10;
      if (!this.info.allowed()) {
         graphics.drawString(font, Component.translatable("scc.gui.hole.denied"), this.x + 8, row,
               SccGui.BAD, false);
         row += 10;
      }

      if (!this.hasItem()) {
         return row;
      }

      graphics.drawString(font,
            Component.translatable(this.carried ? "scc.gui.hole.hand" : "scc.gui.hole.free",
                  SccGui.num(this.info.free())),
            this.x + 8, row, SccGui.TEXT, false);
      row += 10;
      if (this.info.reserved() > 0L) {
         graphics.drawString(font,
               Component.translatable("scc.gui.hole.reserved", SccGui.num(this.info.reserved())),
               this.x + 8, row, SccGui.RESERVED, false);
         row += 10;
      }

      return row;
   }

   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      if (!this.open) {
         return false;
      }

      if (this.hasItem() && mouseX >= this.x + 134 && mouseX < this.x + 216 - 8
            && mouseY >= this.y + 84 && mouseY < this.y + 98) {
         this.mode = 3;
         this.armed = false;
         if (button == 1) {
            this.typed = "";
         }

         return true;
      } else {
         for (SccButton candidate : this.buttons) {
            if (candidate.click(mouseX, mouseY)) {
               return true;
            }
         }

         if (mouseX < this.x || mouseX >= this.x + 216 || mouseY < this.y || mouseY >= this.y + 164) {
            this.close();
         }

         return true;
      }
   }

   public boolean keyPressed(int keyCode) {
      if (!this.open) {
         return false;
      }

      switch (keyCode) {
         case 256:
            this.close();
            break;
         case 257:
         case 335:
            this.fire();
            break;
         case 259:
            if (this.mode == 3 && !this.typed.isEmpty()) {
               this.typed = this.typed.substring(0, this.typed.length() - 1);
               this.armed = false;
            }
      }

      return true;
   }

   public boolean charTyped(char character) {
      if (!this.open) {
         return false;
      }

      if (this.hasItem() && character >= '0' && character <= '9' && this.typed.length() < 12) {
         if (this.mode != 3) {
            this.typed = "";
         }

         this.mode = 3;
         this.typed = this.typed + character;
         this.armed = false;
      }

      return true;
   }
}
