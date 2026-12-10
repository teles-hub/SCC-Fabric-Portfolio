package de.scc.calculator.client.screen;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.ProcessingCalculatorSideModes;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.TransferCalculatorBlockEntity;
import de.scc.calculator.network.TransferCalculatorMenu;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Transfer Calculator screen, ported faithfully from SCC 1.6.5
 * ({@code TransferCalculatorScreen}, 903 decompiled lines): stage animation,
 * rail buttons, import/export tabs, the 9x3 filter grid with its gestures,
 * the side configuration cross, tooltips and every state are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code SccParts.at(level, pos, side)} became
 *       {@link TransferCalculatorBlockEntity#findAt(net.minecraft.world.level.Level, net.minecraft.core.BlockPos)}:
 *       the Fabric menu does not carry the clicked side, and {@code findAt}
 *       already falls back to the cable bus' last menu side. The same applies
 *       to the stage seed, which no longer adds {@code menu.side()}.</li>
 *   <li>{@code tier()} became {@link TransferCalculatorBlockEntity#tierFromBlock()},
 *       the port's accessor for the tier of the block (or hosted part).</li>
 *   <li>Part state that the cable bus keeps server-side (mode, filters, keep,
 *       deny, exact, aspects, tags, craft toggle, sides, status) is read from
 *       {@link TransferCalculatorMenu}'s data slots, the port's client view;
 *       the block entity only provides facing, tier, batch and the machine
 *       preview.</li>
 *   <li>{@code PacketDistributor.sendToServer(MenuItemPayload)} and
 *       {@code ConnectorFilterPayload} are not ported: filter, keep, exact,
 *       deny, aspect and tag changes go through the menu button ids the Fabric
 *       menu handles. Components of a carried stack are kept server-side when
 *       the item id matches; a ghost drop of a component-bearing stack keeps
 *       only the item.</li>
 *   <li>{@code ItemPickerScreen} is reconnected for empty filter slots. A fluid
 *       pick sets the bucket item and toggles the fluid aspect; a chemical pick
 *       sends nothing because the port has no chemical registry to number an
 *       id.</li>
 *   <li>{@code ProcessorConfigScreen.modeColour/darker} are copied locally
 *       (that screen is not part of the port), with the port's side-mode
 *       constants: 1 off, 2 input, 3 output, 4 both, 5 fuel.</li>
 *   <li>{@code MekChemicals}, {@code ArsSource} and {@code AffixRarity} are not
 *       ported: the chemical side tab stays disabled (as the original does
 *       without Mekanism), and source/rarity aspects are never detected.
 *       Chemical filters are still recognised through the port's substance
 *       item, and tag choices come from {@link TransferCalculatorMenu#tagChoices}.</li>
 *   <li>The block entity has no {@code *Local} side mutators: side clicks only
 *       send the menu action and the cross refreshes from the synced part.</li>
 * </ul>
 */
public class TransferCalculatorScreen extends SccContainerScreen<TransferCalculatorMenu> implements ViewerAreas.Ghost {
   private final List<SccButton> buttons = new ArrayList<>();
   private SccButton modeButton;
   private SccButton redstoneButton;
   private SccButton filterButton;
   private SccButton importTab;
   private SccButton exportTab;
   private SccButton energyButton;
   private SccButton sidesButton;
   private SccButton quietButton;
   private SccButton craftButton;
   private int page = 0;
   private int shownMode = -1;
   private boolean sidesOpen;
   private int sideTab = 0;
   private final List<SccButton> sideButtons = new ArrayList<>();
   private final List<SccButton> sideTabs = new ArrayList<>();
   private final List<SccButton> sideCells = new ArrayList<>();
   private static final Direction[] SIDE_ORDER = new Direction[]{
      Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
   };
   private static final int SIDE_CELL = 18;
   private static final int SIDE_Y = 72;
   private static final int TAB_Y = 56;
   private static final int STATUS_Y = 129;

   private static int[] sideCellOf(Direction side) {
      int left = 8;
      int top = 72;
      int cell = 18;

      return switch (side) {
         case NORTH -> new int[]{left + cell + 2, top};
         case WEST -> new int[]{left, top + cell + 2};
         case EAST -> new int[]{left + 2 * cell + 4, top + cell + 2};
         case SOUTH -> new int[]{left + cell + 2, top + 2 * cell + 4};
         case UP -> new int[]{left + 3 * cell + 14, top};
         default -> new int[]{left + 3 * cell + 14, top + 2 * cell + 4};
      };
   }

   private void buildSides() {
      this.sideButtons.clear();
      this.sideTabs.clear();
      this.sideCells.clear();
      int tabWidth = (this.imageWidth - 16 - 4) / 3;

      for (int tab = 0; tab < 3; tab++) {
         int index = tab;
         SccButton button = new SccButton(Component.translatable("scc.gui.sides.tab." + tab).getString(),
               () -> this.sideTab = index)
            .bounds(this.leftPos + 8 + tab * (tabWidth + 2), this.topPos + TAB_Y, tabWidth, 14);
         button.tabStyle = true;
         this.sideTabs.add(button);
         this.sideButtons.add(button);
      }

      for (Direction side : SIDE_ORDER) {
         int[] cell = sideCellOf(side);
         SccButton button = new SccButton(side.getName(), () -> this.cycleSide(side, false))
            .bounds(this.leftPos + cell[0], this.topPos + cell[1], SIDE_CELL, SIDE_CELL);
         this.sideCells.add(button);
         this.sideButtons.add(button);
      }

      int actionX = this.leftPos + 8 + 54 + 40;
      int actionY = this.topPos + SIDE_Y + SIDE_CELL + 3;
      this.sideButtons.add(new SccButton(Component.translatable("scc.gui.sides.all").getString(),
            () -> this.send(TransferCalculatorMenu.ACTION_SIDES_ALL + this.sideTab))
         .icon("cycle").bounds(actionX, actionY, 16, 16));
      this.sideButtons.add(new SccButton(Component.translatable("scc.gui.sides.none").getString(),
            () -> this.send(TransferCalculatorMenu.ACTION_SIDES_OFF + this.sideTab))
         .icon("sides_none").bounds(actionX + 18, actionY, 16, 16));
      this.sideButtons.add(new SccButton(Component.translatable("scc.gui.sides.res.reset").getString(),
            () -> this.send(TransferCalculatorMenu.ACTION_SIDES_AUTO + this.sideTab))
         .icon("wand").bounds(actionX + 36, actionY, 16, 16));
   }

   private void cycleSide(Direction side, boolean backwards) {
      // The Fabric block entity has no *Local mutators: the menu action updates
      // the server part and the cross refreshes from the synced block entity.
      this.send(TransferCalculatorMenu.sideAction(this.sideTab, side, backwards));
   }

   @Nullable
   private Direction ownFace(@Nullable TransferCalculatorBlockEntity transfer) {
      return transfer == null ? null : transfer.facing().getOpposite();
   }

   private String sideModeLabel(int mode) {
      return Component.translatable(switch (mode) {
         case ProcessingCalculatorSideModes.MODE_IN -> "scc.gui.transfer.side.in";
         case ProcessingCalculatorSideModes.MODE_OUT -> "scc.gui.transfer.side.out";
         case ProcessingCalculatorSideModes.MODE_BOTH -> "scc.gui.transfer.side.both";
         case ProcessingCalculatorSideModes.MODE_OFF -> "scc.gui.sides.off";
         // Fuel is input-only; the transfer GUI never cycles to it.
         case ProcessingCalculatorSideModes.MODE_FUEL -> "scc.gui.transfer.side.in";
         default -> "scc.gui.sides.res.autoside";
      }).getString();
   }

   private void renderSides(GuiGraphics graphics, TransferCalculatorBlockEntity transfer, int mouseX, int mouseY) {
      boolean manual = this.menu.sidesManual(this.sideTab);

      for (int tab = 0; tab < this.sideTabs.size(); tab++) {
         SccButton button = this.sideTabs.get(tab);
         button.selected = tab == this.sideTab;
         // Mekanism is not part of the Fabric port, so chemicals stay disabled
         // exactly like the original without Mekanism.
         boolean available = tab != ProcessingCalculatorSideModes.RESOURCE_CHEMICAL;
         button.active = available;
         button.describe(
            Component.translatable("scc.gui.sides.tab." + tab),
            Component.translatable(this.menu.sidesManual(tab) ? "scc.gui.sides.res.manual" : "scc.gui.sides.res.auto"),
            Component.translatable(available ? "scc.gui.transfer.sides.tab.tip" : "scc.gui.sides.tab.nomek")
         );
      }

      Direction own = this.ownFace(transfer);

      for (int index = 0; index < this.sideCells.size(); index++) {
         Direction side = SIDE_ORDER[index];
         SccButton cell = this.sideCells.get(index);
         int mode = this.menu.sideMode(this.sideTab, side);
         String title = Component.translatable("scc.side." + side.getSerializedName()).getString()
            + " - "
            + Component.translatable("scc.gui.sides.tab." + this.sideTab).getString();
         MutableComponent tip = Component.translatable(side == own ? "scc.gui.transfer.side.own" : "scc.gui.transfer.side.tip");
         cell.describe(
            Component.literal(title),
            Component.literal(
               manual
                  ? this.sideModeLabel(mode)
                  : (
                     side == own
                        ? Component.translatable("scc.gui.transfer.side.auto.own").getString()
                        : Component.translatable("scc.gui.sides.off").getString()
                  )
            ),
            tip
         );
      }

      SccButton all = this.sideButtons.get(this.sideTabs.size() + this.sideCells.size());
      all.describe(Component.translatable("scc.gui.sides.all"), null, Component.translatable("scc.gui.sides.res.all.tip"));
      SccButton none = this.sideButtons.get(this.sideTabs.size() + this.sideCells.size() + 1);
      none.describe(Component.translatable("scc.gui.sides.none"), null, Component.translatable("scc.gui.sides.res.none.tip"));
      SccButton reset = this.sideButtons.get(this.sideTabs.size() + this.sideCells.size() + 2);
      reset.describe(Component.translatable("scc.gui.sides.res.reset"), null, Component.translatable("scc.gui.transfer.sides.reset.tip"));

      for (SccButton button : this.sideButtons) {
         int cellIndex = this.sideCells.indexOf(button);
         if (cellIndex < 0) {
            button.render(graphics, this.font, mouseX, mouseY);
         } else {
            Direction side = SIDE_ORDER[cellIndex];
            int mode = this.menu.sideMode(this.sideTab, side);
            boolean ownAuto = !manual && side == own;
            int colour = manual ? modeColour(mode) : 0;
            boolean hovered = button.isOver(mouseX, mouseY);
            if (colour == 0) {
               SccGui.raised(
                  graphics,
                  button.x,
                  button.y,
                  button.w,
                  button.h,
                  hovered ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                  hovered ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                  !hovered && !ownAuto ? SccGui.BORDER : SccGui.ACCENT
               );
            } else {
               int shaded = hovered ? colour | 0xFF000000 : colour;
               SccGui.raised(
                  graphics, button.x, button.y, button.w, button.h, shaded, darker(shaded, 0.72F), darker(shaded, 0.55F)
               );
            }

            String letter = Component.translatable("scc.side." + side.getSerializedName()).getString().substring(0, 1).toUpperCase(Locale.ROOT);
            if (ownAuto) {
               graphics.drawString(this.font, letter, button.x + 3, button.y + 2, SccGui.MUTED, false);
               graphics.drawString(this.font, "A", button.x + 10, button.y + 9, SccGui.ACCENT, false);
            } else if (colour == 0) {
               graphics.drawString(this.font, letter, button.x + (button.w - this.font.width(letter)) / 2 + 1, button.y + 5, SccGui.MUTED, false);
            } else {
               graphics.drawString(this.font, letter, button.x + 3, button.y + 2, -1, false);

               String flow = switch (mode) {
                  case ProcessingCalculatorSideModes.MODE_IN -> "flow_in";
                  case ProcessingCalculatorSideModes.MODE_OUT -> "flow_out";
                  case ProcessingCalculatorSideModes.MODE_FUEL -> "flow_in";
                  default -> "flow_both";
               };
               SccGui.glyph(graphics, flow, button.x + 9, button.y + 9, 8, 8, -1);
            }
         }
      }

      int[] north = sideCellOf(Direction.NORTH);
      int slotX = this.leftPos + north[0];
      int slotY = this.topPos + north[1] + SIDE_CELL + 2;
      SccGui.slot(graphics, slotX, slotY);
      if (this.minecraft != null && this.minecraft.level != null) {
         Item item = this.minecraft.level.getBlockState(transfer.getBlockPos().relative(transfer.facing())).getBlock().asItem();
         if (item != Items.AIR) {
            graphics.renderItem(new ItemStack(item), slotX + 1, slotY + 1);
         }
      }

      int[] up = sideCellOf(Direction.UP);
      int lineX = this.leftPos + up[0] + 9;
      graphics.fill(lineX, this.topPos + up[1] + SIDE_CELL + 2, lineX + 1, this.topPos + up[1] + 2 * SIDE_CELL + 2, SccGui.BORDER);
      int labelX = this.leftPos + 8 + 54 + 40;
      SccGui.clipped(
         graphics,
         this.font,
         Component.translatable(manual ? "scc.gui.sides.res.manual" : "scc.gui.sides.res.auto").getString(),
         labelX,
         this.topPos + SIDE_Y + 6,
         this.imageWidth - (labelX - this.leftPos) - 6,
         manual ? SccGui.ACCENT : SccGui.MUTED
      );
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable("scc.gui.transfer.sides.legend").getString(),
         this.leftPos + 8,
         this.topPos + SIDE_Y + 54 + 6,
         this.imageWidth - 16,
         SccGui.MUTED
      );
   }

   public TransferCalculatorScreen(TransferCalculatorMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 176;
      this.imageHeight = 230;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private TransferCalculatorBlockEntity block() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return TransferCalculatorBlockEntity.findAt(this.minecraft.level, this.menu.pos());
      }
      return null;
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      this.modeButton = this.rail(new SccButton("", () -> this.send(1)));
      this.buttons.add(this.modeButton);
      this.redstoneButton = this.rail(new SccButton("", () -> this.send(2)));
      this.buttons.add(this.redstoneButton);
      this.filterButton = this.rail(new SccButton("", () -> this.send(3)));
      this.buttons.add(this.filterButton);
      this.craftButton = this.rail(new SccButton("", () -> this.send(TransferCalculatorMenu.ACTION_CRAFT_EXPORTS)));
      this.buttons.add(this.craftButton);
      int tabWidth = (this.imageWidth - 16 - 2) / 2;
      this.importTab = new SccButton(Component.translatable("scc.gui.transfer.list.import").getString(), () -> {
         this.page = 0;
         this.send(4);
      }).bounds(this.leftPos + 8, this.topPos + TAB_Y, tabWidth, 14);
      this.importTab.tabStyle = true;
      this.exportTab = new SccButton(Component.translatable("scc.gui.transfer.list.export").getString(), () -> {
         this.page = 1;
         this.send(5);
      }).bounds(this.leftPos + 10 + tabWidth, this.topPos + TAB_Y, tabWidth, 14);
      this.exportTab.tabStyle = true;
      this.buttons.add(this.importTab);
      this.buttons.add(this.exportTab);
      this.energyButton = this.rail(new SccButton("", () -> this.send(7)));
      this.buttons.add(this.energyButton);
      this.sidesButton = this.rail(new SccButton(Component.translatable("scc.gui.transfer.sides").getString(), () -> this.sidesOpen = !this.sidesOpen));
      this.buttons.add(this.sidesButton);
      this.quietButton = this.rail(new SccButton("", () -> this.send(8)));
      this.buttons.add(this.quietButton);
      this.buildSides();
   }

   private boolean tabsVisible(@Nullable TransferCalculatorBlockEntity transfer) {
      return transfer != null;
   }

   private int activeList(@Nullable TransferCalculatorBlockEntity transfer) {
      return this.page;
   }

   private static boolean listUsed(TransferCalculatorMenu menu, int list) {
      return listUsedBySides(menu, list) || menu.mode() == TransferCalculatorBlockEntity.MODE_BOTH
            || (list == 1) == (menu.mode() == TransferCalculatorBlockEntity.MODE_EXPORT);
   }

   /**
    * The original block entity method. The cable bus keeps its parts' sides
    * server-side, so the input/output rule is evaluated on the menu's synced
    * side table with the port's mode constants (input includes fuel, output
    * does not).
    */
   private static boolean listUsedBySides(TransferCalculatorMenu menu, int list) {
      for (int resource = 0; resource < ProcessingCalculatorSideModes.RESOURCES; resource++) {
         if (!menu.sidesManual(resource)) continue;
         for (Direction side : Direction.values()) {
            int mode = menu.sideMode(resource, side);
            boolean used = list == 1
               ? mode == ProcessingCalculatorSideModes.MODE_IN
                  || mode == ProcessingCalculatorSideModes.MODE_BOTH
                  || mode == ProcessingCalculatorSideModes.MODE_FUEL
               : mode == ProcessingCalculatorSideModes.MODE_OUT
                  || mode == ProcessingCalculatorSideModes.MODE_BOTH;
            if (used) return true;
         }
      }
      return false;
   }

   private void followMode() {
      int mode = this.menu.mode();
      if (mode != this.shownMode) {
         this.shownMode = mode;
         if (mode != TransferCalculatorBlockEntity.MODE_BOTH) {
            this.page = mode == TransferCalculatorBlockEntity.MODE_EXPORT ? 1 : 0;
            this.send(this.page == 1 ? 5 : 4);
         }
      }
   }

   @Override
   protected int frameRgb() {
      TransferCalculatorBlockEntity transfer = this.block();
      return transfer == null ? super.frameRgb() : tierRgb(transfer.tierFromBlock());
   }

   @Override
   protected String frameBadge() {
      TransferCalculatorBlockEntity transfer = this.block();
      return transfer == null ? null : tierName(transfer.tierFromBlock());
   }

   private void stage(GuiGraphics graphics, @Nullable TransferCalculatorBlockEntity transfer, int x, int y, int width, int height) {
      int colour = this.frameRgb();
      StarFx.stage(graphics, x, y, width, height, colour, this.menu.pos().asLong() * 17L);
      float time = StarFx.time();
      boolean working = transfer != null && "working".equals(this.menu.status());
      int discY = y + 13;
      int discX = x + 18;
      int energyX = x + width - 18;
      StarFx.disc(graphics, discX, discY, 11, -1072687582);
      StarFx.ring(graphics, discX, discY, 11, StarFx.argb(colour, 0.35F));
      ItemStack machine = ItemStack.EMPTY;
      if (transfer != null && this.minecraft != null && this.minecraft.level != null) {
         Item item = this.minecraft.level.getBlockState(transfer.getBlockPos().relative(transfer.facing())).getBlock().asItem();
         if (item != Items.AIR) {
            machine = new ItemStack(item);
         }
      }

      if (machine.isEmpty()) {
         for (int step = -6; step <= 6; step += 3) {
            graphics.fill(discX + step, discY - 7, discX + step + 2, discY - 6, StarFx.argb(9082280, 0.6F));
            graphics.fill(discX + step, discY + 7, discX + step + 2, discY + 8, StarFx.argb(9082280, 0.6F));
         }
      } else {
         graphics.renderItem(machine, discX - 8, discY - 8);
         StarFx.flat(graphics);
      }

      float pulse = working ? 0.7F + 0.3F * (float)Math.sin(time * 0.18F) : 0.3F;
      StarFx.glow(graphics, energyX, discY, 13, colour, pulse);
      StarFx.ring(graphics, energyX, discY, 11, StarFx.argb(colour, 0.35F));
      StarFx.ring(graphics, energyX, discY, 7, StarFx.argb(colour, 0.25F));
      StarFx.disc(graphics, energyX, discY, 5, StarFx.argb(colour, 0.4F + 0.3F * pulse));
      StarFx.disc(graphics, energyX, discY, 2, StarFx.argb(16777215, 0.6F + 0.4F * pulse));

      for (int point = 0; point < 3; point++) {
         double angle = point * Math.PI * 2.0 / 3.0 + (working ? time * 0.05 : 0.0);
         StarFx.px(
            graphics,
            energyX + (int)Math.round(Math.cos(angle) * 10.0),
            discY + (int)Math.round(Math.sin(angle) * 10.0),
            StarFx.argb(16777215, working ? 0.9F : 0.4F)
         );
      }

      int beamFrom = discX + 14;
      int beamTo = energyX - 14;
      graphics.fill(beamFrom, discY - 1, beamTo, discY + 2, StarFx.argb(colour, working ? 0.18F : 0.08F));
      graphics.fill(beamFrom, discY, beamTo, discY + 1, StarFx.argb(colour, working ? 0.65F : 0.25F));
      int mode = transfer == null ? TransferCalculatorBlockEntity.MODE_IMPORT : this.menu.mode();
      boolean in = mode != TransferCalculatorBlockEntity.MODE_EXPORT;
      boolean out = mode != TransferCalculatorBlockEntity.MODE_IMPORT;
      int beamColour = StarFx.argb(colour, working ? 0.9F : 0.45F);
      if (in) {
         graphics.fill(beamTo - 2, discY - 2, beamTo - 1, discY + 3, beamColour);
         graphics.fill(beamTo - 1, discY - 1, beamTo, discY + 2, beamColour);
      }

      if (out) {
         graphics.fill(beamFrom + 1, discY - 2, beamFrom + 2, discY + 3, beamColour);
         graphics.fill(beamFrom, discY - 1, beamFrom + 1, discY + 2, beamColour);
      }

      if (transfer != null) {
         int ticks = Math.max(4, transfer.tierFromBlock().ticksPerOperation);
         long cycle = (long)(time / ticks);
         float progress = time % ticks / ticks;
         if (working) {
            boolean forward = mode == TransferCalculatorBlockEntity.MODE_BOTH ? cycle % 2L == 0L : in;
            float raw = Math.min(1.0F, progress / 0.8F);
            float eased = raw * raw * (3.0F - 2.0F * raw);
            int head = forward
               ? beamFrom + Math.round((beamTo - beamFrom) * eased)
               : beamTo - Math.round((beamTo - beamFrom) * eased);

            for (int trail = 1; trail <= 10; trail++) {
               int at = head + (forward ? -trail * 2 : trail * 2);
               if (at >= beamFrom && at <= beamTo) {
                  graphics.fill(at, discY - 1, at + 2, discY + 2, StarFx.argb(16777215, 0.35F * (1.0F - trail / 10.0F)));
               }
            }

            if (this.menu.energyMode()) {
               StarFx.glow(graphics, head, discY, 6, 16769146, 1.0F);
               StarFx.disc(graphics, head, discY, 2, -3408);
            } else {
               ItemStack token = this.token(cycle);
               if (token.isEmpty()) {
                  StarFx.glow(graphics, head, discY, 6, colour, 1.0F);
                  graphics.fill(head - 3, discY - 3, head + 3, discY + 3, StarFx.argb(StarFx.blend(0xFF000000 | colour, -1, 0.4F) & 16777215, 0.95F));
                  graphics.fill(head - 3, discY - 3, head + 3, discY - 2, -1056964609);
               } else {
                  graphics.pose().pushPose();
                  graphics.pose().translate(head - 6, discY - 7, 0.0F);
                  graphics.pose().scale(0.75F, 0.75F, 0.75F);
                  graphics.renderItem(token, 0, 0);
                  graphics.pose().popPose();
                  StarFx.flat(graphics);
               }
            }

            if (progress >= 0.8F) {
               float burst = (progress - 0.8F) / 0.2F;
               int centre = forward ? energyX : discX;
               StarFx.ring(graphics, centre, discY, 11 + Math.round(burst * 4.0F), StarFx.argb(16777215, 0.6F * (1.0F - burst)));
            }
         }
      }
   }

   private ItemStack token(long cycle) {
      int list = this.activeList(this.block());
      ArrayList<ItemStack> pool = new ArrayList<>();

      for (int slot = 0; slot < TransferCalculatorBlockEntity.FILTER_SLOTS; slot++) {
         ItemStack stack = this.menu.filter(list, slot);
         if (!stack.isEmpty() && !this.menu.filterDenied(list, slot)) {
            pool.add(stack);
         }
      }

      return pool.isEmpty() ? ItemStack.EMPTY : pool.get((int)(cycle % pool.size()));
   }

   private boolean overStage(int mouseX, int mouseY) {
      int y = this.topPos + 18;
      return mouseX >= this.leftPos + 7 && mouseX < this.leftPos + this.imageWidth - 7 && mouseY >= y && mouseY < y + 36;
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      this.stage(graphics, this.block(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 36);
      if (!this.sidesOpen) {
         SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 73, 9, 3);
         SccGui.inset(graphics, this.leftPos + 7, this.topPos + STATUS_Y, this.imageWidth - 14, 14);
      }

      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + TransferCalculatorMenu.INV_Y, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + TransferCalculatorMenu.INV_Y + 58, 9, 1);
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      TransferCalculatorBlockEntity transfer = this.block();
      if (transfer != null) {
         this.followMode();
      }

      int list = this.activeList(transfer);
      if (transfer != null) {
         this.modeButton.icon(switch (this.menu.mode()) {
            case TransferCalculatorBlockEntity.MODE_EXPORT -> "dir_out";
            case TransferCalculatorBlockEntity.MODE_BOTH -> "dir_both";
            default -> "dir_in";
         });
         this.modeButton.label = Component.translatable("scc.gui.transfer.mode." + this.menu.mode()).getString();
         this.modeButton.describe(
            Component.translatable("scc.gui.transfer.mode.title"), Component.literal(this.modeButton.label),
            Component.translatable("scc.gui.transfer.mode.tip")
         );
         SccSettings.redstone(this.redstoneButton, this.menu.redstone(), "scc.gui.transfer.redstone.tip");
         SccSettings.filterList(this.filterButton, this.menu.blacklist(), "scc.gui.transfer.filtermode.tip");
         this.filterButton.active = this.menu.mode() != TransferCalculatorBlockEntity.MODE_EXPORT;
         SccSettings.toggle(
            this.craftButton,
            "craft",
            this.menu.craftExports(),
            "scc.gui.transfer.autocraft.title",
            "scc.gui.transfer.autocraft.tip",
            Component.translatable(this.menu.craftExports()
               ? "scc.gui.transfer.autocraft.on" : "scc.gui.transfer.autocraft.off").getString()
         );
         this.craftButton.active = this.menu.mode() != TransferCalculatorBlockEntity.MODE_IMPORT;
         boolean tabsVisible = this.tabsVisible(transfer) && !this.sidesOpen;
         boolean anyManual = false;

         for (int resource = 0; resource < 3; resource++) {
            anyManual |= this.menu.sidesManual(resource);
         }

         SccSettings.toggle(
            this.sidesButton,
            "area",
            this.sidesOpen || anyManual,
            "scc.gui.transfer.sides",
            "scc.gui.transfer.sides.tip",
            Component.translatable("scc.gui.transfer.sides").getString()
         );
         this.sidesButton.describe(
            Component.translatable("scc.gui.transfer.sides"),
            Component.translatable(anyManual ? "scc.gui.sides.res.manual" : "scc.gui.sides.res.auto"),
            Component.translatable("scc.gui.transfer.sides.tip")
         );
         this.sidesButton.selected = this.sidesOpen;
         boolean quiet = this.menu.quiet();
         this.quietButton.icon(quiet ? "sound_off" : "sound").toggled(!quiet);
         this.quietButton.describe(
            Component.translatable("scc.gui.transfer.quiet.title"),
            Component.translatable(quiet ? "scc.gui.transfer.quiet.on.state" : "scc.gui.transfer.quiet.off.state"),
            Component.translatable(quiet ? "scc.gui.transfer.quiet.on" : "scc.gui.transfer.quiet.off")
         );
         this.quietButton.active = this.menu.mode() != TransferCalculatorBlockEntity.MODE_IMPORT;
         SccSettings.toggle(
            this.energyButton,
            "energy",
            this.menu.energyMode(),
            "scc.gui.transfer.energy.title",
            "scc.gui.transfer.energy.tip",
            Component.translatable("scc.gui.transfer.energy").getString()
         );
         this.importTab.selected = list == 0;
         this.exportTab.selected = list == 1;

         this.importTab.active = tabsVisible;
         this.exportTab.active = tabsVisible;

         boolean used = listUsed(this.menu, list);

         this.importTab.tooltip = listUsed(this.menu, 0) ? null : Component.translatable("scc.gui.transfer.list.unused").getString();
         this.exportTab.tooltip = listUsed(this.menu, 1) ? null : Component.translatable("scc.gui.transfer.list.unused").getString();

         for (SccButton button : this.buttons) {
            if ((button != this.importTab && button != this.exportTab) || tabsVisible) {
               button.render(graphics, this.font, mouseX, mouseY);
            }
         }

         String rate = Component.translatable(
            "scc.gui.transfer.rate", transfer.batch(), transfer.tierFromBlock().ticksPerOperation).getString();
         int rateWidth = this.imageWidth - 14 - 36;
         String shownRate = this.font.plainSubstrByWidth(rate, rateWidth);
         graphics.drawString(this.font, shownRate, this.leftPos + (this.imageWidth - this.font.width(shownRate)) / 2,
               this.topPos + 18 + 36 - 10, -6310968, false);
         if (this.sidesOpen) {
            this.renderSides(graphics, transfer, mouseX, mouseY);
            if (SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
               return;
            }

            if (SccButton.renderTooltips(this.sideButtons, graphics, this.font, mouseX, mouseY)) {
               return;
            }

            if (this.overStage(mouseX, mouseY)) {
               SccGui.tooltip(graphics, this.font, this.stageTip(), mouseX, mouseY);
               return;
            }

            this.renderTooltip(graphics, mouseX, mouseY);
            return;
         }

         for (int slot = 0; slot < TransferCalculatorBlockEntity.FILTER_SLOTS; slot++) {
            ItemStack stack = this.menu.filter(list, slot);
            if (!stack.isEmpty()) {
               graphics.renderItem(stack, this.filterX(slot), this.filterY(slot));
               int aspect = this.menu.filterAspect(list, slot);
               if (aspect == 1) {
                  SccGui.fluidBadge(graphics, this.filterX(slot) + 9, this.filterY(slot) + 9);
               } else if (aspect == 2) {
                  SccGui.chemicalBadge(graphics, this.filterX(slot) + 9, this.filterY(slot) + 9);
               } else if (aspect == 3) {
                  SccGui.sourceBadge(graphics, this.filterX(slot) + 9, this.filterY(slot) + 9);
               } else if (this.menu.filterExact(list, slot)) {
                  SccGui.exactBadge(graphics, this.filterX(slot) + 9, this.filterY(slot) + 9);
               }

               if (this.menu.filterDenied(list, slot)) {
                  SccGui.denyMark(graphics, this.filterX(slot) - 1, this.filterY(slot) - 1);
               }

               if (this.menu.keep(list, slot) > 0) {
                  SccGui.count(graphics, this.font, this.filterX(slot) - 1, this.filterY(slot) - 1, SccGui.shortNumber(this.menu.keep(list, slot)));
               }
            }
         }

         int statusWidth = this.imageWidth - 27;
         String status = this.menu.status();
         if (!used) {
            for (int slot = 0; slot < TransferCalculatorBlockEntity.FILTER_SLOTS; slot++) {
               graphics.fill(
                  this.filterX(slot) - 1, this.filterY(slot) - 1, this.filterX(slot) + 17, this.filterY(slot) + 17,
                  -1728053248 | SccGui.BG & 16777215
               );
            }

            StarFx.statusDot(graphics, this.leftPos + 10, this.topPos + STATUS_Y + 4, SccGui.MUTED & 16777215, false);
            SccGui.clipped(
               graphics,
               this.font,
               Component.translatable("scc.gui.transfer.list.unused").getString(),
               this.leftPos + 19,
               this.topPos + STATUS_Y + 3,
               statusWidth,
               SccGui.MUTED
            );
         } else if (!status.isEmpty()) {
            StarFx.statusDot(graphics, this.leftPos + 10, this.topPos + STATUS_Y + 4, colourOf(status) & 16777215, "working".equals(status));
            SccGui.clipped(
               graphics,
               this.font,
               Component.translatable("scc.gui.transfer.state." + status).getString(),
               this.leftPos + 19,
               this.topPos + STATUS_Y + 3,
               statusWidth,
               colourOf(status)
            );
         }
      }

      if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         if (transfer != null) {
            int filter = this.filterAt(mouseX, mouseY);
            if (filter >= 0) {
               ItemStack stack = this.menu.filter(list, filter);
               if (!stack.isEmpty()) {
                  ArrayList<Component> lines = new ArrayList<>(SccGui.itemTooltip(this.minecraft, stack));
                  String filterTag = this.menu.filterTag(list, filter);
                  if (filterTag != null) {
                     lines.add(Component.literal("#" + filterTag).withStyle(ChatFormatting.YELLOW));
                  }

                  Fluid fluid = fluidOf(stack);
                  String chemical = SubstanceItem.chemicalOf(stack);
                  if (filterTag != null) {
                     fluid = null;
                     chemical = null;
                  }

                  int aspect = this.menu.filterAspect(list, filter);
                  if (aspect == 1) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.fluid").withStyle(ChatFormatting.AQUA));
                  } else if (aspect == 2) {
                     String id = this.menu.filterChemical(list, filter);
                     lines.add(Component.translatable("scc.gui.transfer.filter.chemical", id == null ? "?" : id)
                           .withStyle(ChatFormatting.GREEN));
                  } else if (aspect == 3) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.source").withStyle(ChatFormatting.LIGHT_PURPLE));
                  } else if (fluid != null || chemical != null) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.item").withStyle(ChatFormatting.GRAY));
                  }

                  if (fluid != null || chemical != null) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.switch").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  if (this.menu.filterExact(list, filter)) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.exact").withStyle(ChatFormatting.GOLD));
                  }

                  if (filterTag == null && fluid == null && chemical == null) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.exact.tip").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  boolean export = list == 1;
                  int keep = this.menu.keep(list, filter);
                  lines.add(
                     (keep > 0
                           ? Component.translatable(export ? "scc.gui.transfer.keep" : "scc.gui.transfer.leave", keep)
                           : Component.translatable(export ? "scc.gui.transfer.keep.full" : "scc.gui.transfer.leave.none"))
                        .withStyle(ChatFormatting.AQUA)
                  );
                  lines.add(Component.translatable(export ? "scc.gui.transfer.keep.tip" : "scc.gui.transfer.leave.tip").withStyle(ChatFormatting.DARK_GRAY));

                  if (!TransferCalculatorMenu.tagChoices(stack).isEmpty()) {
                     lines.add(Component.translatable("scc.gui.transfer.filter.tagtip").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  if (this.menu.filterDenied(list, filter)) {
                     lines.add(Component.translatable("scc.gui.connector.filter.deny").withStyle(ChatFormatting.RED));
                  }

                  lines.add(Component.translatable("scc.gui.connector.filter.deny.tip").withStyle(ChatFormatting.DARK_GRAY));
                  SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
                  return;
               }

               if (this.menu.getCarried().isEmpty()) {
                  SccGui.tooltip(graphics, this.font,
                        List.of(Component.translatable("scc.gui.transfer.filter.empty").withStyle(ChatFormatting.AQUA)), mouseX, mouseY);
                  return;
               }
            }

            if (this.overStage(mouseX, mouseY)) {
               SccGui.tooltip(graphics, this.font, this.stageTip(), mouseX, mouseY);
               return;
            }
         }

         this.renderTooltip(graphics, mouseX, mouseY);
      }
   }

   private List<Component> stageTip() {
      ArrayList<Component> lines = new ArrayList<>(3);
      lines.add(Component.translatable("scc.gui.transfer.mode.title").append(": ")
            .append(Component.translatable("scc.gui.transfer.mode." + this.menu.mode())));
      TransferCalculatorBlockEntity transfer = this.block();
      int ticks = transfer == null ? 1 : transfer.tierFromBlock().ticksPerOperation;
      int batch = transfer == null ? 0 : transfer.batch();
      lines.add(Component.translatable("scc.gui.transfer.rate", batch, ticks)
            .withStyle(ChatFormatting.GRAY));
      String status = this.menu.status();
      if (!status.isEmpty()) {
         lines.add(
            Component.translatable("scc.gui.transfer.state." + status)
               .withStyle("working".equals(status) ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY)
         );
      }

      return lines;
   }

   private static int colourOf(String status) {
      return switch (status) {
         case "working" -> SccGui.GOOD;
         case "notarget", "nostorage", "offline", "protected" -> SccGui.BAD;
         default -> SccGui.MUTED;
      };
   }

   private int filterX(int slot) {
      return this.leftPos + 8 + slot % 9 * 18;
   }

   private int filterY(int slot) {
      return this.topPos + 73 + slot / 9 * 18;
   }

   /**
    * Fluid carried by a filter stack: the port's synthetic substance item or a
    * real fluid container, the Fabric equivalent of the original
    * {@code FluidBuckets.fluidOf(ItemStack)}.
    */
   @Nullable
   private static Fluid fluidOf(ItemStack stack) {
      Fluid substance = SubstanceItem.fluidOf(stack);
      if (substance != null) {
         return substance;
      }
      if (stack == null || stack.isEmpty()) {
         return null;
      }
      try {
         Storage<FluidVariant> storage = ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM);
         if (storage == null) {
            return null;
         }
         for (StorageView<FluidVariant> view : storage) {
            if (!view.isResourceBlank() && view.getAmount() > 0L) {
               return view.getResource().getFluid();
            }
         }
      } catch (Throwable ignored) {
         // Unregistered item or no fluid component.
      }
      return null;
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.sidesOpen) {
         if (button == 1) {
            for (int index = 0; index < this.sideCells.size(); index++) {
               if (this.sideCells.get(index).isOver(mouseX, mouseY)) {
                  SccButton.clickSound();
                  this.cycleSide(SIDE_ORDER[index], true);
                  return true;
               }
            }
         }

         for (SccButton sideButton : this.sideButtons) {
            if (sideButton.click(mouseX, mouseY)) {
               return true;
            }
         }
      }

      for (SccButton railButton : this.buttons) {
         if (this.sidesOpen && (railButton == this.importTab || railButton == this.exportTab)) {
            continue;
         }

         if (railButton.click(mouseX, mouseY)) {
            return true;
         }
      }

      if (this.sidesOpen) {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }

      int filter = this.filterAt(mouseX, mouseY);
      if (filter < 0) {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }

      int list = this.activeList(this.block());
      ItemStack carried = this.menu.getCarried();
      if (button == 1 && hasShiftDown() && !this.menu.filter(list, filter).isEmpty()) {
         this.send(TransferCalculatorMenu.exactAction(list, filter));
         return true;
      }

      if (button == 1) {
         // Original :838-842: cycle the aspect when the stack provides one,
         // otherwise clear the slot. Chemical/source detection degrades to
         // absent without Mekanism/Ars Nouveau, exactly as in the original.
         if (fluidOf(this.menu.filter(list, filter)) != null) {
            this.send(TransferCalculatorMenu.filterFluidButton(list, filter));
         } else {
            this.send(TransferCalculatorMenu.filterButton(list, filter, null));
         }
         return true;
      }

      if (button == 0 && hasShiftDown() && carried.isEmpty() && !this.menu.filter(list, filter).isEmpty()) {
         this.send(TransferCalculatorMenu.denyAction(list, filter));
         return true;
      }

      if (!carried.isEmpty()) {
         this.setFilterStack(list, filter, carried);
         return true;
      }

      if (button == 0 && carried.isEmpty() && this.menu.filter(list, filter).isEmpty()) {
         this.pickFilter(list, filter);
         return true;
      }

      Item item = carried.isEmpty() ? null : carried.getItem();
      this.send(TransferCalculatorMenu.filterButton(list, filter, item));
      return true;
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int filter = this.sidesOpen ? -1 : this.filterAt(mouseX, mouseY);
      if (filter >= 0 && !this.menu.filter(this.page, filter).isEmpty() && hasAltDown()) {
         this.cycleTag(this.page, filter, scrollY < 0 ? 1 : -1);
         return true;
      }

      if (filter >= 0 && !this.menu.filter(this.page, filter).isEmpty()) {
         int step = hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
         int next = this.menu.keep(this.page, filter) + (scrollY > 0 ? step : -step);
         next = Math.max(0, Math.min(TransferCalculatorBlockEntity.KEEP_MAX, next));
         TransferCalculatorBlockEntity transfer = this.block();
         if (transfer != null) {
            transfer.setKeep(this.page, filter, next);
         }

         this.send(TransferCalculatorMenu.keepButton(this.page, filter, next));
         return true;
      }

      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      if (this.sidesOpen) {
         return List.of();
      }

      int count = TransferCalculatorBlockEntity.FILTER_SLOTS;
      ArrayList<ViewerAreas.GhostSlot> ghosts = new ArrayList<>(count);

      for (int index = 0; index < count; index++) {
         int slot = index;
         ghosts.add(new ViewerAreas.GhostSlot(
            new Rect2i(this.filterX(index), this.filterY(index), 18, 18),
            stack -> this.setFilterStack(this.activeList(this.block()), slot, stack),
            (SccFluidStack fluid) -> {
               // Original :909-914: set the bucket as the filter and cycle its aspect.
               Item bucket = fluid.getFluid().getBucket();
               if (bucket != null && bucket != Items.AIR) {
                  int list = this.activeList(this.block());
                  this.send(TransferCalculatorMenu.filterButton(list, slot, bucket));
                  this.send(TransferCalculatorMenu.filterFluidButton(list, slot));
               }
            }
         ).withChemical(chemical -> {
            int action = TransferCalculatorMenu.filterChemicalButton(this.activeList(this.block()), slot, chemical);
            if (action >= 0) {
               this.send(action);
            }
         }));
      }

      return ghosts;
   }

   private int filterAt(double mouseX, double mouseY) {
      int x = this.leftPos + 8;
      int y = this.topPos + 73;
      int column = (int)((mouseX - x) / 18.0);
      int row = (int)((mouseY - y) / 18.0);
      return !(mouseX < x) && !(mouseY < y) && column >= 0 && column < 9 && row >= 0 && row < 3 ? row * 9 + column : -1;
   }

   private void pickFilter(int list, int slot) {
      if (this.minecraft == null) {
         return;
      }

      this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
         SuperCoolCalculator.LOGGER.info("[ui] transfer filter {}.{} picked {}", list, slot, key.display().getHoverName().getString());
         String chemical = SubstanceItem.chemicalOf(key);
         if (chemical != null) {
            int action = TransferCalculatorMenu.filterChemicalButton(list, slot, chemical);
            if (action >= 0) {
               this.send(action);
            }
         } else {
            Fluid fluid = SubstanceItem.fluidOf(key);
            if (fluid != null) {
               Item bucket = fluid.getBucket();
               if (bucket != null && bucket != Items.AIR) {
                  this.send(TransferCalculatorMenu.filterButton(list, slot, bucket));
                  this.send(TransferCalculatorMenu.filterFluidButton(list, slot));
               }
            } else {
               this.setFilterStack(list, slot, key.display());
            }
         }
      }).withSubstances());
   }

   private void setFilterStack(int list, int slot, ItemStack stack) {
      // MenuItemPayload is not part of the Fabric port: the menu encodes the item
      // id, and the server keeps the carried stack's components when they match.
      this.send(TransferCalculatorMenu.filterButton(list, slot, stack.getItem()));
   }

   /** Alt-scroll tag cycle of the original ({@code :980-1012}); the payload became a menu action. */
   private void cycleTag(int list, int slot, int step) {
      List<String> choices = TransferCalculatorMenu.tagChoices(this.menu.filter(list, slot));
      if (choices.isEmpty()) {
         return;
      }

      String current = this.menu.filterTag(list, slot);
      int index = current == null ? -1 : choices.indexOf(current);
      int next = Math.floorMod(index + 1 + step, choices.size() + 1) - 1;
      this.send(TransferCalculatorMenu.tagAction(list, slot, next + 1));
   }

   private void send(int id) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
      }
   }

   private static int modeColour(int mode) {
      boolean light = SccTheme.isLight();

      return switch (mode) {
         case ProcessingCalculatorSideModes.MODE_IN -> light ? -12615712 : -13671484;
         case ProcessingCalculatorSideModes.MODE_OUT -> light ? -1734102 : -4165604;
         case ProcessingCalculatorSideModes.MODE_BOTH -> light ? -12605862 : -13728186;
         case ProcessingCalculatorSideModes.MODE_FUEL -> light ? -3125185 : -5752276;
         default -> 0;
      };
   }

   private static int darker(int color, float factor) {
      int red = (int)((color >> 16 & 0xFF) * factor);
      int green = (int)((color >> 8 & 0xFF) * factor);
      int blue = (int)((color & 0xFF) * factor);
      return color & 0xFF000000 | red << 16 | green << 8 | blue;
   }
}
