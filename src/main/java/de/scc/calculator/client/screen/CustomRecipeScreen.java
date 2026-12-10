package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomRecipe;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ProcessingCalculatorMenu;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.payload.CustomRecipePayload;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Custom Processing Calculator recipe editor, ported from SCC 1.6.5
 * {@code de.scc.calculator.client.screen.CustomRecipeScreen}.
 *
 * <p>Preserved: the slot tabs with page button, the 3x3 input page, the main
 * output, byproducts and two fluid fields, the wheel / middle-click / typed
 * amount editing with {@link AmountMath} hints, the routing marks and flow
 * summary, every rail button, the tooltips and the ghost slots exposed to
 * recipe viewers.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code CustomRecipeMenu} is replaced by the existing
 *       {@link ProcessingCalculatorMenu} (the task's port binding). The menu
 *       has no {@code side()}; {@code SccParts.at(level, pos, side)} became
 *       {@link ProcessingCalculatorBlockEntity#findAt(net.minecraft.world.level.Level, net.minecraft.core.BlockPos)},
 *       which already resolves the clicked cable-bus side.</li>
 *   <li>The menu's player slots sit at {@link ProcessingCalculatorMenu#INV_Y},
 *       so the panel height follows the menu instead of the original 206 px,
 *       and the inventory slot frames are drawn from the menu's own slots.</li>
 *   <li>The block entity stores the full {@link CustomRecipe} value, so the
 *       draft and the durable book share one model: outputs, inputs (consumed
 *       or kept), fluids, reversed order and options are all loaded and saved.
 *       Chemical inputs travel as substance item keys, like the original.</li>
 *   <li>{@code CustomRecipePayload} is the port's
 *       {@link de.scc.calculator.network.payload.CustomRecipePayload}. It
 *       carries the menu position instead of the original cable side because
 *       the port's menu has no side. {@code save()}/{@code saveIfDirty()} keep
 *       the original dirty gate, and the server stores the rich recipe text
 *       directly in the book.</li>
 *   <li>{@code JeiTransfer} is not ported: {@code containerTick()} is omitted
 *       and {@link #takeFromJei(List, List, List)} stays available for a future
 *       JEI bridge.</li>
 *   <li>NeoForge {@code FluidStack} became {@link SccFluidStack} and
 *       {@code FluidUtil.getFluidContained} uses Fabric's
 *       {@code FluidStorage.ITEM}; fluid hover names use the bucket item's
 *       name with the registry id as fallback.</li>
 *   <li>The back rail button reopens the port's
 *       {@link ProcessingCalculatorScreen} instead of the original processor
 *       config screen.</li>
 * </ul>
 */
public class CustomRecipeScreen extends SccContainerScreen<ProcessingCalculatorMenu> implements ViewerAreas.Ghost, SccTextInput {
   private static final int SLOT = 18;
   private static final int TABS_Y = 17;
   private static final int GRID_X = 14;
   private static final int GRID_Y = 36;
   private static final int MAIN_X = 104;
   private static final int MAIN_Y = 54;
   private static final int BY_X = 85;
   private static final int BY_Y = 76;
   private static final int FLUID_X = 168;
   private static final int FLUID_Y = 45;
   private static final int STATUS_Y = 100;
   private final List<SccButton> buttons = new ArrayList<>();
   private int selected;
   public static int openAt = -1;
   private boolean dirty;
   private boolean loadedOnce;
   private final StackKey[] outKey = new StackKey[4];
   private final int[] outCount = new int[4];
   private int inPage;
   private final StackKey[] inKey = new StackKey[18];
   private final int[] inCount = new int[18];
   private final boolean[] inKeep = new boolean[18];
   private final String[] fluidId = new String[2];
   private final int[] fluidMb = new int[2];
   private boolean reversed;
   private final CustomFlowDraft flow = new CustomFlowDraft();
   private int editField = -1;
   private int editIndex;
   private String typed = "";
   private boolean typedPristine;
   private int editX;
   private int editY;
   private int editW;
   private static final int EDIT_H = 14;
   @Nullable
   private SccButton bookButton;
   @Nullable
   private SccButton jeiButton;
   @Nullable
   private SccButton pageButton;
   @Nullable
   private SccButton flowButton;
   @Nullable
   private SccButton reverseButton;
   private static final int[] FIELDS = new int[]{0, 1, 2, 3, 10, 11, 12, 13, 14, 15, 16, 17, 18, 20, 21};

   @Override
   public boolean sccTyping() {
      return this.editField >= 0;
   }

   public CustomRecipeScreen(ProcessingCalculatorMenu var1, Inventory var2, Component var3) {
      super(var1, var2, var3);
      this.imageWidth = 196;
      this.imageHeight = ProcessingCalculatorMenu.INV_Y + 58 + 24;
   }

   @Nullable
   private CustomProcessingCalculatorBlockEntity be() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return ProcessingCalculatorBlockEntity.findAt(this.minecraft.level, this.menu.pos()) instanceof CustomProcessingCalculatorBlockEntity var1
            ? var1
            : null;
      } else {
         return null;
      }
   }

   private int slots() {
      CustomProcessingCalculatorBlockEntity var1 = this.be();
      return var1 == null ? 3 : var1.slots();
   }

   @Override
   protected void init() {
      super.init();
      if (!this.loadedOnce) {
         int var1 = openAt >= 0 && openAt < this.slots() ? openAt : 0;
         openAt = -1;
         this.load(var1);
         this.loadedOnce = true;
      }

      this.buildButtons();
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   private void buildButtons() {
      this.buttons.clear();
      this.clearRail();
      int var1 = this.slots();
      int var2 = var1 > 15 ? 14 : var1;
      int var3 = this.selected / Math.max(1, var2) * var2;
      int var4 = Math.min(var1, var3 + var2);
      if (var1 > 15) {
         int var5 = var4 >= var1 ? 0 : var4;
         this.buttons
            .add(
               new SccButton("»", () -> this.select(var5))
                  .bounds(this.leftPos + 8 + 168, this.topPos + 17, 11, 12)
                  .tooltip(Component.translatable("scc.gui.custom.page", var3 / var2 + 1, (var1 + var2 - 1) / var2).getString())
            );
      }

      for (int var10 = var3; var10 < var4; var10++) {
         int var6 = var10;
         SccButton var7 = new SccButton(String.valueOf(var10 + 1), () -> this.select(var6))
            .bounds(this.leftPos + 8 + (var10 - var3) * 12, this.topPos + 17, 11, 12);
         CustomProcessingCalculatorBlockEntity var8 = this.be();
         CustomRecipe var9 = var8 == null ? null : var8.recipe(var10);
         var7.selected = var10 == this.selected;
         var7.tooltip = var9 != null && var9.main() != null
            ? Component.translatable("scc.gui.custom.tab", var10 + 1, RecipeUtil.nameOf(var9.main().item())).getString()
            : Component.translatable("scc.gui.custom.tab.empty", var10 + 1).getString();
         this.buttons.add(var7);
      }

      int var11 = (this.inPage + 1) % this.pages();
      this.pageButton = new SccButton(this.inPage + 1 + "/" + this.pages() + (this.pageUsed(var11) ? "+" : ""), () -> {
            this.inPage = (this.inPage + 1) % this.pages();
            this.buildButtons();
         })
         .bounds(this.leftPos + 14 + 54 + 3, this.topPos + 36 - 1, 30, 12)
         .tooltip(Component.translatable("scc.gui.custom.inpage", this.inPage + 1, this.pages()).getString());
      this.buttons.add(this.pageButton);
      this.buttons
         .add(
            this.rail(
               SccSettings.action(
                  new SccButton(Component.translatable("scc.gui.custom.save").getString(), this::save),
                  "check",
                  Component.translatable("scc.gui.custom.save"),
                  Component.translatable("scc.gui.custom.save.tip")
               )
            )
         );
      this.buttons
         .add(
            this.rail(
               SccSettings.action(
                  new SccButton(Component.translatable("scc.gui.custom.clear").getString(), this::clearDraft),
                  "trash",
                  Component.translatable("scc.gui.custom.clear"),
                  Component.translatable("scc.gui.custom.clear.tip")
               )
            )
         );
      this.bookButton = new SccButton(Component.translatable("scc.gui.custom.book").getString(), () -> {
         this.saveIfDirty();
         if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, ProcessingCalculatorMenu.ACTION_OWN_BOOK);
         }
      });
      this.labelBook();
      this.buttons.add(this.rail(this.bookButton));
      this.jeiButton = new SccButton(Component.translatable("scc.gui.custom.jei").getString(), () -> {
         this.saveIfDirty();
         if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, ProcessingCalculatorMenu.ACTION_ALSO_JEI);
         }
      });
      this.labelJei();
      this.buttons.add(this.rail(this.jeiButton));
      this.reverseButton = new SccButton(Component.translatable("scc.gui.custom.reverse").getString(), () -> {
         this.reversed = !this.reversed;
         this.dirty = true;
         this.labelReverse();
      });
      this.labelReverse();
      this.buttons.add(this.rail(this.reverseButton));
      this.flowButton = new SccButton(Component.translatable("scc.gui.custom.flow").getString(), this::openFlow);
      this.labelFlow();
      this.buttons.add(this.rail(this.flowButton));
      this.buttons.add(this.rail(SccSettings.action(new SccButton(Component.translatable("scc.gui.custom.back").getString(), () -> {
         this.commitEdit();
         this.saveIfDirty();
         if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.setScreen(
               new ProcessingCalculatorScreen(this.menu, this.minecraft.player.getInventory(), Component.translatable("scc.gui.processor.title"))
            );
         }
      }), "arrow_left", Component.translatable("scc.gui.custom.back"), null)));
   }

   private void labelJei() {
      if (this.jeiButton != null) {
         CustomProcessingCalculatorBlockEntity var1 = this.be();
         boolean var2 = var1 != null && var1.alsoJei();
         this.jeiButton.icon(var2 ? "lock_open" : "lock");
         this.jeiButton.toggled(!var2);
         this.jeiButton.label = Component.translatable(var2 ? "scc.gui.custom.jei.on" : "scc.gui.custom.jei.off").getString();
         this.jeiButton
            .describe(
               Component.translatable("scc.gui.custom.jei"),
               Component.translatable(var2 ? "scc.gui.custom.jei.on" : "scc.gui.custom.jei.off"),
               Component.translatable("scc.gui.custom.jei.tip")
            );
      }
   }

   private void labelFlow() {
      if (this.flowButton != null) {
         boolean var1 = this.flow.anySet(this.usedInputs());
         SccSettings.toggle(
            this.flowButton, "beams", var1, "scc.gui.custom.flow", "scc.gui.custom.flow.tip", Component.translatable("scc.gui.custom.flow").getString()
         );
      }
   }

   public void openFlow() {
      this.commitEdit();
      if (this.minecraft != null) {
         this.minecraft.setScreen(new CustomFlowScreen(this));
      }
   }

   private boolean[] usedInputs() {
      boolean[] var1 = new boolean[18];

      for (int var2 = 0; var2 < var1.length; var2++) {
         var1[var2] = this.inKey[var2] != null;
      }

      return var1;
   }

   CustomFlowDraft flowDraft() {
      return this.flow;
   }

   @Nullable
   CustomProcessingCalculatorBlockEntity blockEntity() {
      return this.be();
   }

   int selectedSlot() {
      return this.selected;
   }

   @Nullable
   StackKey inputKey(int var1) {
      return var1 >= 0 && var1 < this.inKey.length ? this.inKey[var1] : null;
   }

   int inputCount(int var1) {
      return var1 >= 0 && var1 < this.inCount.length ? this.inCount[var1] : 0;
   }

   boolean inputKeep(int var1) {
      return var1 >= 0 && var1 < this.inKeep.length && this.inKeep[var1];
   }

   @Nullable
   String fluidFieldId(int var1) {
      return var1 >= 0 && var1 < this.fluidId.length ? this.fluidId[var1] : null;
   }

   @Nullable
   Fluid fluidOfField(int var1) {
      return fluidOf(this.fluidFieldId(var1));
   }

   @Nullable
   StackKey mainOutput() {
      return this.outKey[0];
   }

   void markDirty() {
      this.dirty = true;
   }

   private void labelReverse() {
      if (this.reverseButton != null) {
         SccSettings.toggle(
            this.reverseButton,
            "reverse_order",
            this.reversed,
            "scc.gui.custom.reverse",
            "scc.gui.custom.reverse.tip",
            Component.translatable("scc.gui.custom.reverse").getString()
         );
      }
   }

   private void labelBook() {
      if (this.bookButton != null) {
         CustomProcessingCalculatorBlockEntity var1 = this.be();
         boolean var2 = var1 != null && var1.ownBook();
         this.bookButton.icon(var2 ? "unlink" : "link");
         this.bookButton.toggled(!var2);
         this.bookButton.label = Component.translatable(var2 ? "scc.gui.custom.book.own" : "scc.gui.custom.book.shared").getString();
         this.bookButton
            .describe(
               Component.translatable("scc.gui.custom.book"),
               Component.translatable(var2 ? "scc.gui.custom.book.own" : "scc.gui.custom.book.shared"),
               Component.translatable("scc.gui.custom.book.tip")
            );
      }
   }

   private void select(int var1) {
      if (var1 != this.selected) {
         this.saveIfDirty();
         this.load(var1);
         this.buildButtons();
      }
   }

   private void resetDraft() {
      Arrays.fill(this.outKey, null);
      Arrays.fill(this.outCount, 0);
      Arrays.fill(this.inKey, null);
      Arrays.fill(this.inCount, 0);
      Arrays.fill(this.inKeep, false);
      Arrays.fill(this.fluidId, null);
      Arrays.fill(this.fluidMb, 0);
      this.reversed = false;
      this.flow.reset();
      this.cancelEdit();
   }

   private void load(int var1) {
      this.selected = var1;
      this.inPage = 0;
      this.dirty = false;
      this.resetDraft();
      CustomProcessingCalculatorBlockEntity var2 = this.be();
      CustomRecipe var3 = var2 == null ? null : var2.recipe(var1);
      if (var3 != null) {
         for (int var5 = 0; var5 < var3.outputs().size() && var5 < this.outKey.length; var5++) {
            this.outKey[var5] = var3.outputs().get(var5).item();
            this.outCount[var5] = var3.outputs().get(var5).count();
         }

         for (int var5 = 0; var5 < var3.inputs().size() && var5 < this.inKey.length; var5++) {
            this.inKey[var5] = var3.inputs().get(var5).item();
            this.inCount[var5] = var3.inputs().get(var5).count();
            this.inKeep[var5] = !var3.inputs().get(var5).consumed();
         }

         for (int var5 = 0; var5 < var3.fluids().size() && var5 < this.fluidId.length; var5++) {
            this.fluidId[var5] = var3.fluids().get(var5).fluid();
            this.fluidMb[var5] = var3.fluids().get(var5).amount();
         }

         this.reversed = var3.reversed();
         this.flow.load(var3.options());
      }
   }

   private CustomRecipe draft() {
      ArrayList var1 = new ArrayList();

      for (int var2 = 0; var2 < this.outKey.length; var2++) {
         if (this.outKey[var2] != null && this.outCount[var2] > 0) {
            var1.add(new CustomRecipe.Out(this.outKey[var2], this.outCount[var2]));
         }
      }

      ArrayList var7 = new ArrayList();
      ArrayList var3 = new ArrayList();

      for (int var4 = 0; var4 < this.inKey.length; var4++) {
         if (this.inKey[var4] != null && this.inCount[var4] > 0) {
            var7.add(new CustomRecipe.In(this.inKey[var4], this.inCount[var4], !this.inKeep[var4]));
            var3.add(var4);
         }
      }

      ArrayList var8 = new ArrayList();
      ArrayList var5 = new ArrayList();

      for (int var6 = 0; var6 < this.fluidId.length; var6++) {
         if (this.fluidId[var6] != null && this.fluidMb[var6] > 0) {
            var8.add(new CustomRecipe.FluidIn(this.fluidId[var6], this.fluidMb[var6]));
            var5.add(var6);
         }
      }

      return new CustomRecipe(var1, var7, var8, this.reversed, this.flow.build(var3, var5));
   }

   private boolean draftEmpty() {
      CustomRecipe var1 = this.draft();
      return var1.outputs().isEmpty() && var1.inputs().isEmpty() && var1.fluids().isEmpty();
   }

   private void save() {
      CustomRecipe var1 = this.draft();
      if (var1.usable() || this.draftEmpty()) {
         PlatformNetworkClient.sendToServer(
            new CustomRecipePayload(this.menu.pos(), this.selected, this.draftEmpty() ? "" : var1.encode())
         );
         this.dirty = false;
      }
   }

   private void saveIfDirty() {
      if (this.dirty) {
         CustomRecipe var1 = this.draft();
         if (var1.usable() || this.draftEmpty()) {
            this.save();
         }
      }
   }

   private void clearDraft() {
      this.resetDraft();
      this.dirty = true;
   }

   public void onClose() {
      this.commitEdit();
      this.saveIfDirty();
      super.onClose();
   }

   private int fieldX(int var1) {
      if (var1 >= 20) {
         return this.leftPos + 168;
      } else if (var1 >= 10) {
         return this.leftPos + 14 + (var1 - 10) % 3 * 18;
      } else {
         return var1 == 0 ? this.leftPos + 104 : this.leftPos + 85 + (var1 - 1) * 18;
      }
   }

   private int fieldY(int var1) {
      if (var1 >= 20) {
         return this.topPos + 45 + (var1 - 20) * 18;
      } else if (var1 >= 10) {
         return this.topPos + 36 + (var1 - 10) / 3 * 18;
      } else {
         return var1 == 0 ? this.topPos + 54 : this.topPos + 76;
      }
   }

   private int in(int var1) {
      return this.inPage * 9 + (var1 - 10);
   }

   private int pages() {
      return 2;
   }

   private boolean pageUsed(int var1) {
      for (int var2 = var1 * 9; var2 < Math.min(this.inKey.length, (var1 + 1) * 9); var2++) {
         if (this.inKey[var2] != null) {
            return true;
         }
      }

      return false;
   }

   private int fieldAt(double var1, double var3) {
      for (int var8 : FIELDS) {
         int var9 = this.fieldX(var8);
         int var10 = this.fieldY(var8);
         if (var1 >= var9 - 1 && var1 < var9 + 17 && var3 >= var10 - 1 && var3 < var10 + 17) {
            return var8;
         }
      }

      return -1;
   }

   private void put(int var1, ItemStack var2, boolean var3) {
      if (var2 != null && !var2.isEmpty()) {
         if (SubstanceItem.valueOf(var2) != null) {
            this.putSubstance(var1, StackKey.of(var2));
         } else {
            if (var1 >= 20) {
               SccFluidStack var4 = containedFluid(var2);
               if (var4 == null || var4.isEmpty()) {
                  return;
               }

               int var5 = var1 - 20;
               this.fluidId[var5] = String.valueOf(BuiltInRegistries.FLUID.getKey(var4.getFluid()));
               if (this.fluidMb[var5] <= 0) {
                  this.fluidMb[var5] = Math.max(1, var4.getAmount());
               }
            } else if (var1 >= 10) {
               int var6 = this.in(var1);
               this.inKey[var6] = StackKey.of(var2);
               if (this.inCount[var6] <= 0) {
                  this.inCount[var6] = var3 ? var2.getCount() : 1;
               }
            } else {
               this.outKey[var1] = StackKey.of(var2);
               if (this.outCount[var1] <= 0) {
                  this.outCount[var1] = var3 ? var2.getCount() : 1;
               }
            }

            this.dirty = true;
         }
      }
   }

   private void putFluidOn(int var1, SccFluidStack var2) {
      if (var2 != null && !var2.isEmpty()) {
         if (var1 < 10) {
            StackKey var5 = SubstanceItem.fluidKey(String.valueOf(BuiltInRegistries.FLUID.getKey(var2.getFluid())));
            if (var5 != null) {
               this.outKey[var1] = var5;
               if (this.outCount[var1] <= 0) {
                  this.outCount[var1] = Math.max(1, Math.min(1000, var2.getAmount()));
               }

               this.dirty = true;
            }
         } else {
            int var3 = 0;

            for (int var4 = 0; var4 < this.fluidId.length; var4++) {
               if (this.fluidId[var4] == null) {
                  var3 = var4;
                  break;
               }
            }

            this.putFluid(var3, var2);
         }
      }
   }

   private void putSubstance(int var1, @Nullable StackKey var2) {
      if (var2 != null) {
         Fluid var3 = SubstanceItem.fluidOf(var2);
         if (var1 >= 20) {
            if (var3 != null) {
               this.putFluid(var1 - 20, new SccFluidStack(var3, 1000));
               return;
            }

            int var4 = -1;

            for (int var5 = 0; var5 < this.inKey.length; var5++) {
               if (this.inKey[var5] == null) {
                  var4 = var5;
                  break;
               }
            }

            if (var4 < 0) {
               return;
            }

            this.inKey[var4] = var2;
            if (this.inCount[var4] <= 0) {
               this.inCount[var4] = 1000;
            }
         } else if (var1 >= 10) {
            int var6 = this.in(var1);
            this.inKey[var6] = var2;
            if (this.inCount[var6] <= 0) {
               this.inCount[var6] = 1000;
            }
         } else {
            this.outKey[var1] = var2;
            if (this.outCount[var1] <= 0) {
               this.outCount[var1] = 1000;
            }
         }

         this.dirty = true;
      }
   }

   private void putFluid(int var1, SccFluidStack var2) {
      if (var2 != null && !var2.isEmpty()) {
         this.fluidId[var1] = String.valueOf(BuiltInRegistries.FLUID.getKey(var2.getFluid()));
         if (this.fluidMb[var1] <= 0) {
            this.fluidMb[var1] = Math.max(1, Math.min(1000, var2.getAmount()));
         }

         this.dirty = true;
      }
   }

   private void clearField(int var1) {
      if (var1 >= 20) {
         this.fluidId[var1 - 20] = null;
         this.fluidMb[var1 - 20] = 0;
         this.flow.fluidTarget[var1 - 20] = 0;
      } else if (var1 >= 10) {
         this.inKey[this.in(var1)] = null;
         this.inCount[this.in(var1)] = 0;
         this.inKeep[this.in(var1)] = false;
         this.flow.clearInput(this.in(var1));
      } else {
         this.outKey[var1] = null;
         this.outCount[var1] = 0;
      }

      this.dirty = true;
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      if (this.editField >= 0) {
         if (var1 >= this.editX && var1 < this.editX + this.editW && var3 >= this.editY && var3 < this.editY + 14) {
            return true;
         }

         this.commitEdit();
      }

      for (SccButton var7 : this.buttons) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      int var9 = this.fieldAt(var1, var3);
      if (var9 < 0) {
         return super.sccMouseClicked(var1, var3, var5);
      }

      if (var5 == 1) {
         this.clearField(var9);
         return true;
      }

      if (var5 == 2) {
         if (hasShiftDown()) {
            if (var9 >= 10 && var9 < 20 && this.inKey[this.in(var9)] != null) {
               this.inKeep[this.in(var9)] = !this.inKeep[this.in(var9)];
               this.dirty = true;
            }
         } else {
            this.startEdit(var9);
         }

         return true;
      } else {
         ItemStack var10 = this.menu.getCarried();
         if (!var10.isEmpty()) {
            this.put(var9, var10, true);
            return true;
         }

         if (this.minecraft != null) {
            int field = var9;
            this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
               if (key != null) {
                  if (SubstanceItem.is(key)) {
                     this.putSubstance(field, key);
                  } else {
                     this.put(field, key.display(), false);
                  }
               }
            }).withSubstances());
         }

         return true;
      }
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      this.commitEdit();
      int var9 = this.fieldAt(var1, var3);
      if (var9 >= 0 && var7 != 0.0) {
         int var10 = var7 > 0.0 ? 1 : -1;
         if (var9 >= 20) {
            int var11 = var9 - 20;
            if (this.fluidId[var11] == null) {
               return true;
            }

            int var12 = hasControlDown() ? 10000 : (hasShiftDown() ? 1000 : 100);
            this.fluidMb[var11] = clamp(this.fluidMb[var11] + var10 * var12, 1, 1000000);
         } else if (var9 >= 10) {
            int var13 = this.in(var9);
            if (this.inKey[var13] == null) {
               return true;
            }

            this.inCount[var13] = clamp(this.inCount[var13] + var10 * step(), 1, 9999);
         } else {
            if (this.outKey[var9] == null) {
               return true;
            }

            if (SubstanceItem.is(this.outKey[var9])) {
               int var14 = hasControlDown() ? 10000 : (hasShiftDown() ? 1000 : 100);
               this.outCount[var9] = clamp(this.outCount[var9] + var10 * var14, 1, 1000000);
            } else {
               this.outCount[var9] = clamp(this.outCount[var9] + var10 * step(), 1, 9999);
            }
         }

         this.dirty = true;
         return true;
      } else {
         return super.sccMouseScrolled(var1, var3, var5, var7);
      }
   }

   private int editMax(int var1) {
      if (var1 >= 20) {
         return 1000000;
      } else if (var1 >= 10) {
         return 9999;
      } else {
         return this.outKey[var1] != null && SubstanceItem.is(this.outKey[var1]) ? 1000000 : 9999;
      }
   }

   private int editValue() {
      if (this.editField >= 20) {
         return this.fluidId[this.editIndex] == null ? 0 : this.fluidMb[this.editIndex];
      } else if (this.editField >= 10) {
         return this.inKey[this.editIndex] == null ? 0 : this.inCount[this.editIndex];
      } else {
         return this.outKey[this.editIndex] == null ? 0 : this.outCount[this.editIndex];
      }
   }

   private void startEdit(int var1) {
      int var2 = var1 >= 20 ? var1 - 20 : (var1 >= 10 ? this.in(var1) : var1);
      boolean var3 = var1 >= 20 ? this.fluidId[var2] != null : (var1 >= 10 ? this.inKey[var2] != null : this.outKey[var2] != null);
      if (var3) {
         this.editField = var1;
         this.editIndex = var2;
         this.typed = String.valueOf(this.editValue());
         this.typedPristine = true;
      }
   }

   private void commitEdit() {
      if (this.editField >= 0) {
         int var1 = this.editField;
         int var2 = this.editIndex;
         String var3 = this.typed;
         this.cancelEdit();
         long var4 = AmountMath.eval(var3);
         if (var4 != Long.MIN_VALUE) {
            int var6 = (int)Math.max(1L, Math.min(this.editMax(var1), var4));
            if (var1 >= 20) {
               if (this.fluidId[var2] == null || this.fluidMb[var2] == var6) {
                  return;
               }

               this.fluidMb[var2] = var6;
            } else if (var1 >= 10) {
               if (this.inKey[var2] == null || this.inCount[var2] == var6) {
                  return;
               }

               this.inCount[var2] = var6;
            } else {
               if (this.outKey[var2] == null || this.outCount[var2] == var6) {
                  return;
               }

               this.outCount[var2] = var6;
            }

            this.dirty = true;
         }
      }
   }

   private void cancelEdit() {
      this.editField = -1;
      this.typed = "";
   }

   @Override
   public boolean charTyped(char var1, int var2) {
      if (this.editField >= 0 && AmountMath.allowed(var1)) {
         boolean var3 = var1 >= '0' && var1 <= '9';
         if (this.typedPristine) {
            this.typed = !var3 && var1 != '(' ? this.typed + var1 : String.valueOf(var1);
            this.typedPristine = false;
         } else if (this.typed.length() < 24
            && (!var3 || AmountMath.isExpression(this.typed) || this.typed.trim().length() < String.valueOf(this.editMax(this.editField)).length())) {
            this.typed = this.typed + var1;
         }

         return true;
      } else {
         return this.editField >= 0 ? true : super.charTyped(var1, var2);
      }
   }

   @Override
   public boolean keyPressed(int var1, int var2, int var3) {
      if (this.editField >= 0) {
         if (var1 == 259) {
            if (!this.typed.isEmpty()) {
               this.typed = this.typed.substring(0, this.typed.length() - 1);
            }

            this.typedPristine = false;
            return true;
         } else if (var1 == 257 || var1 == 335) {
            this.commitEdit();
            return true;
         } else if (var1 == 256) {
            this.cancelEdit();
            return true;
         } else {
            return true;
         }
      } else {
         return super.keyPressed(var1, var2, var3);
      }
   }

   private void renderEdit(GuiGraphics var1) {
      if (this.editField >= 0) {
         if (this.editValue() <= 0) {
            this.cancelEdit();
         } else {
            int var2 = this.editMax(this.editField);
            Component var3 = AmountMath.hint(this.typed, 1L, var2);
            int var4 = var3 == null ? 0 : this.font.width(var3) + 4;
            int var5 = Math.max(36, this.font.width(this.typed) + 12);
            this.editW = var5 + var4;
            int var6 = this.fieldX(this.editField);
            int var7 = this.fieldY(this.editField);
            this.editX = Math.max(this.leftPos + 3, Math.min(var6 - 1, this.leftPos + this.imageWidth - 3 - this.editW));
            this.editY = var7 + 18;
            var1.pose().pushPose();
            var1.pose().translate(0.0F, 0.0F, 300.0F);
            SccGui.outline(var1, var6 - 1, var7 - 1, 18, 18, SccGui.ACCENT);
            SccGui.panel(var1, this.editX - 2, this.editY - 2, this.editW + 4, 18, SccGui.BG);
            SccGui.textField(var1, this.font, this.typed, this.editX, this.editY, var5, 14, true, "1");
            if (var3 != null) {
               AmountMath.drawHint(var1, this.font, this.typed, 1L, var2, this.editX + this.editW, this.editY + 3);
            }

            var1.pose().popPose();
         }
      }
   }

   private static int step() {
      return hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
   }

   private static int clamp(int var0, int var1, int var2) {
      return Math.max(var1, Math.min(var2, var0));
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      ArrayList var1 = new ArrayList();

      for (int var5 : FIELDS) {
         int var6 = var5;
         var1.add(
            new ViewerAreas.GhostSlot(
                  new Rect2i(this.fieldX(var5) - 1, this.fieldY(var5) - 1, 18, 18),
                  var2 -> this.put(var6, var2, false),
                  var5 >= 20 ? var2 -> this.putFluid(var6 - 20, var2) : var2 -> this.putFluidOn(var6, var2)
               )
               .withChemical(var2 -> this.putSubstance(var6, SubstanceItem.chemicalKey(var2)))
         );
      }

      return var1;
   }

   public void takeFromJei(List<ItemStack> var1, List<ItemStack> var2, List<SccFluidStack> var3) {
      this.cancelEdit();
      boolean var4 = this.reversed;
      CustomRecipe.Options var5 = this.flow.build(List.of(), List.of());
      this.resetDraft();
      this.reversed = var4;
      this.flow.load(var5);
      this.inPage = 0;
      int var6 = 0;

      for (ItemStack var8 : var1) {
         if (!var8.isEmpty() && var6 < this.outKey.length) {
            this.outKey[var6] = StackKey.of(var8);
            this.outCount[var6++] = Math.max(1, var8.getCount());
         }
      }

      if (var2.size() <= this.inKey.length) {
         for (int var13 = 0; var13 < var2.size(); var13++) {
            ItemStack var16 = var2.get(var13);
            if (!var16.isEmpty()) {
               this.inKey[var13] = StackKey.of(var16);
               this.inCount[var13] = Math.max(1, var16.getCount());
            }
         }
      } else {
         for (ItemStack var17 : var2) {
            if (!var17.isEmpty()) {
               StackKey var9 = StackKey.of(var17);
               int var10 = -1;
               boolean var11 = false;

               for (int var12 = 0; var12 < this.inKey.length; var12++) {
                  if (var9.equals(this.inKey[var12])) {
                     this.inCount[var12] = clamp(this.inCount[var12] + var17.getCount(), 1, 9999);
                     var11 = true;
                     break;
                  }

                  if (this.inKey[var12] == null && var10 < 0) {
                     var10 = var12;
                  }
               }

               if (!var11 && var10 >= 0) {
                  this.inKey[var10] = var9;
                  this.inCount[var10] = Math.max(1, var17.getCount());
               }
            }
         }
      }

      int var15 = 0;

      for (SccFluidStack var19 : var3) {
         if (!var19.isEmpty() && var15 < this.fluidId.length) {
            this.fluidId[var15] = String.valueOf(BuiltInRegistries.FLUID.getKey(var19.getFluid()));
            this.fluidMb[var15++] = Math.max(1, var19.getAmount());
         }
      }

      this.dirty = true;
   }

   @Override
   protected void renderBg(GuiGraphics var1, float var2, int var3, int var4) {
      SccGui.panel(var1, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(var1, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      SccGui.slotsAround(var1, this.leftPos + 14, this.topPos + 36, 3, 3);
      SccGui.slotAround(var1, this.leftPos + 104, this.topPos + 54);
      SccGui.slotsAround(var1, this.leftPos + 85, this.topPos + 76, 3, 1);
      SccGui.slotsAround(var1, this.leftPos + 168, this.topPos + 45, 1, 2);

      for (Slot var5 : this.menu.slots) {
         SccGui.slotAround(var1, this.leftPos + var5.x, this.topPos + var5.y);
      }
   }

   @Override
   protected void renderLabels(GuiGraphics var1, int var2, int var3) {
      var1.drawString(this.font, this.title.getString(), 8, 4, SccGui.ACCENT, false);
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      super.sccRender(var1, var2, var3, var4);
      SccGui.arrow(var1, this.leftPos + 14 + 54 + 6, this.topPos + 54 + 8, 18, SccGui.ACCENT);
      SccGui.outline(var1, this.leftPos + 104 - 3, this.topPos + 54 - 3, 22, 22, SccGui.ACCENT);

      for (int var5 = 0; var5 < this.fluidId.length; var5++) {
         int var6 = this.fieldX(20 + var5);
         int var7 = this.fieldY(20 + var5);
         var1.fill(var6 - 1, var7 - 1, var6 + 17, var7, -12944427);
      }

      for (int var9 = 0; var9 < 9; var9++) {
         int var13 = this.in(10 + var9);
         if (var13 < this.inKey.length && this.inKey[var13] != null) {
            int var17 = this.fieldX(10 + var9);
            int var8 = this.fieldY(10 + var9);
            var1.renderItem(this.inKey[var13].display(), var17, var8);
            if (this.inCount[var13] > 1) {
               SccGui.count(var1, this.font, var17 - 1, var8 - 1, SccGui.shortNumber(this.inCount[var13]));
            }

            if (this.inKeep[var13]) {
               var1.fill(var17, var8, var17 + 4, var8 + 1, SccGui.WARN);
               var1.fill(var17, var8, var17 + 1, var8 + 4, SccGui.WARN);
            }

            this.routeMarks(var1, var13, var17, var8);
         }
      }

      for (int var10 = 0; var10 < this.outKey.length; var10++) {
         if (this.outKey[var10] != null) {
            int var14 = this.fieldX(var10);
            int var18 = this.fieldY(var10);
            var1.renderItem(this.outKey[var10].display(), var14, var18);
            if (this.outCount[var10] > 1) {
               SccGui.count(var1, this.font, var14 - 1, var18 - 1, SccGui.shortNumber(this.outCount[var10]));
            }
         }
      }

      for (int var11 = 0; var11 < this.fluidId.length; var11++) {
         Fluid var15 = fluidOf(this.fluidId[var11]);
         if (var15 != null) {
            int var19 = this.fieldX(20 + var11);
            int var21 = this.fieldY(20 + var11);
            SccGui.fluidIcon(var1, this.font, var15, var19, var21, 0L);
            SccGui.count(var1, this.font, var19 - 1, var21 - 1, SccGui.shortNumber(this.fluidMb[var11]));
         }
      }

      this.labelBook();
      this.labelJei();
      this.labelReverse();
      this.labelFlow();
      if (this.pageButton != null) {
         this.pageButton.label = this.inPage + 1 + "/" + this.pages() + (this.pageUsed((this.inPage + 1) % this.pages()) ? "+" : "");
      }

      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);
      CustomRecipe var20 = this.draft();
      String var12;
      int var16;
      if (!var20.usable() && !this.draftEmpty()) {
         var12 = Component.translatable("scc.gui.custom.incomplete").getString();
         var16 = SccGui.WARN;
      } else if (this.dirty) {
         var12 = Component.translatable("scc.gui.custom.unsaved").getString();
         var16 = SccGui.MUTED;
      } else if (this.draftEmpty()) {
         var12 = Component.translatable("scc.gui.custom.empty").getString();
         var16 = SccGui.MUTED;
      } else if (var20.options().routed()) {
         var12 = Component.translatable("scc.gui.custom.flow.summary", this.flowSummary(var20.options())).getString();
         var16 = SccGui.ACCENT;
      } else {
         var12 = Component.translatable("scc.gui.custom.slots", this.selected + 1, this.slots()).getString();
         var16 = SccGui.MUTED;
      }

      SccGui.wrapped(var1, this.font, Component.literal(var12), this.leftPos + 8, this.topPos + 100, this.imageWidth - 16, 2, var16);
      this.renderEdit(var1);
      this.renderTooltips(var1, var2, var3);
   }

   private void routeMarks(GuiGraphics var1, int var2, int var3, int var4) {
      CustomRecipe.Route var5 = this.flow.route(var2);
      if (!var5.isDefault()) {
         var1.pose().pushPose();
         var1.pose().translate(0.0F, 0.0F, 200.0F);
         if (var5.target() != 0) {
            String var6 = var5.target() == -1 ? "*" : String.valueOf(var5.target());
            int var7 = this.font.width(var6) + 2;
            var1.fill(var3 + 16 - var7, var4, var3 + 16, var4 + 8, SccGui.BADGE_BG);
            var1.drawString(this.font, var6, var3 + 17 - var7, var4, var5.target() == -1 ? SccGui.BASE_COLOR : SccGui.ACCENT, false);
         }

         if (var5.wave() > 0) {
            var1.pose().pushPose();
            var1.pose().translate(var3 + 11, var4 + 11, 0.0F);
            var1.pose().scale(0.5F, 0.5F, 1.0F);
            var1.drawString(this.font, "W" + (var5.wave() + 1), 0, 0, SccGui.WARN, true);
            var1.pose().popPose();
         }

         var1.pose().popPose();
      }
   }

   private String flowSummary(CustomRecipe.Options var1) {
      ArrayList var2 = new ArrayList();
      int var3 = var1.lastWave() + 1;
      if (var3 > 1) {
         var2.add(Component.translatable("scc.gui.custom.flow.waves", var3).getString());
      }

      TreeSet var4 = new TreeSet();
      boolean var5 = false;

      for (CustomRecipe.Route var7 : var1.routes()) {
         if (var7.target() > 0) {
            var4.add(var7.target());
         }

         var5 |= var7.target() == -1;
      }

      if (!var4.isEmpty() || var5) {
         var2.add(Component.translatable(var5 ? "scc.gui.custom.flow.spread" : "scc.gui.custom.flow.targets", var4.size()).getString());
      }

      if (var1.redstoneOut() > 0) {
         var2.add(Component.translatable("scc.gui.flow.rsout." + var1.redstoneOut()).getString());
      }

      if (var1.redstoneIn() > 0) {
         var2.add(Component.translatable("scc.gui.flow.rsin." + var1.redstoneIn()).getString());
      }

      if (var1.resultFrom() > 0) {
         var2.add("→ #" + var1.resultFrom());
      }

      if (var2.isEmpty()) {
         var2.add(Component.translatable("scc.gui.custom.flow.set").getString());
      }

      return String.join(" · ", var2);
   }

   private void renderTooltips(GuiGraphics var1, int var2, int var3) {
      if (this.menu.getCarried().isEmpty()) {
         if (!SccButton.renderTooltips(this.buttons, var1, this.font, var2, var3)) {
            if (this.editField < 0) {
               if (this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
                  this.renderTooltip(var1, var2, var3);
               } else {
                  int var4 = this.fieldAt(var2, var3);
                  if (var4 >= 0) {
                     ArrayList var5 = new ArrayList();
                     if (var4 >= 20) {
                        int var6 = var4 - 20;
                        Fluid var7 = fluidOf(this.fluidId[var6]);
                        if (var7 != null) {
                           var5.add(fluidName(var7));
                           var5.add(Component.literal(SccGui.num(this.fluidMb[var6]) + " mB").withStyle(ChatFormatting.GRAY));
                           var5.add(Component.translatable("scc.gui.custom.wheel.fluid").withStyle(ChatFormatting.DARK_GRAY));
                           var5.add(Component.translatable("scc.gui.custom.type").withStyle(ChatFormatting.DARK_GRAY));
                        } else {
                           var5.add(Component.translatable("scc.gui.custom.fluids").withStyle(ChatFormatting.AQUA));
                           var5.add(Component.translatable("scc.gui.custom.pick.fluid").withStyle(ChatFormatting.GRAY));
                        }
                     } else if (var4 >= 10) {
                        int var9 = this.in(var4);
                        if (this.inKey[var9] != null) {
                           var5.add(Component.literal(RecipeUtil.nameOf(this.inKey[var9])));
                           var5.add(Component.literal(this.inCount[var9] + "x").withStyle(ChatFormatting.GRAY));
                           var5.add(
                              Component.translatable(this.inKeep[var9] ? "scc.gui.custom.keep" : "scc.gui.custom.consumed")
                                 .withStyle(this.inKeep[var9] ? ChatFormatting.GOLD : ChatFormatting.GRAY)
                           );
                           CustomRecipe.Route var11 = this.flow.route(var9);
                           if (!var11.isDefault()) {
                              String var8 = var11.target() == 0
                                 ? Component.translatable("scc.gui.flow.target.machine").getString()
                                 : (
                                    var11.target() == -1
                                       ? Component.translatable("scc.gui.flow.target.spread").getString()
                                       : Component.translatable("scc.gui.flow.target.port", var11.target()).getString()
                                 );
                              var5.add(Component.translatable("scc.gui.custom.route.target", var8).withStyle(ChatFormatting.AQUA));
                              if (var11.wave() > 0) {
                                 var5.add(Component.translatable("scc.gui.custom.route.wave", var11.wave() + 1).withStyle(ChatFormatting.AQUA));
                              }
                           }

                           var5.add(Component.translatable("scc.gui.custom.wheel").withStyle(ChatFormatting.DARK_GRAY));
                           var5.add(Component.translatable("scc.gui.custom.type").withStyle(ChatFormatting.DARK_GRAY));
                           var5.add(Component.translatable("scc.gui.custom.middle").withStyle(ChatFormatting.DARK_GRAY));
                        } else {
                           var5.add(Component.translatable("scc.gui.custom.inputs").withStyle(ChatFormatting.AQUA));
                           var5.add(Component.translatable("scc.gui.custom.pick").withStyle(ChatFormatting.GRAY));
                        }
                     } else if (this.outKey[var4] != null) {
                        boolean var10 = SubstanceItem.is(this.outKey[var4]);
                        var5.add(Component.literal(RecipeUtil.nameOf(this.outKey[var4])));
                        var5.add(Component.literal(var10 ? SccGui.num(this.outCount[var4]) + " mB" : this.outCount[var4] + "x").withStyle(ChatFormatting.GRAY));
                        var5.add(
                           Component.translatable(var4 == 0 ? "scc.gui.custom.main" : "scc.gui.custom.byproduct")
                              .withStyle(var4 == 0 ? ChatFormatting.AQUA : ChatFormatting.GRAY)
                        );
                        var5.add(Component.translatable("scc.gui.custom.wheel").withStyle(ChatFormatting.DARK_GRAY));
                        var5.add(Component.translatable("scc.gui.custom.type").withStyle(ChatFormatting.DARK_GRAY));
                     } else {
                        var5.add(
                           Component.translatable(var4 == 0 ? "scc.gui.custom.main" : "scc.gui.custom.byproduct")
                              .withStyle(var4 == 0 ? ChatFormatting.AQUA : ChatFormatting.GRAY)
                        );
                        var5.add(Component.translatable("scc.gui.custom.pick").withStyle(ChatFormatting.GRAY));
                     }

                     var5.add(Component.translatable("scc.gui.custom.clearfield").withStyle(ChatFormatting.DARK_GRAY));
                     SccGui.tooltip(var1, this.font, var5, var2, var3);
                  }
               }
            }
         }
      }
   }

   @Nullable
   private static Fluid fluidOf(@Nullable String var0) {
      if (var0 == null) {
         return null;
      }

      ResourceLocation var1 = ResourceLocation.tryParse(var0);
      return var1 != null && BuiltInRegistries.FLUID.containsKey(var1) ? BuiltInRegistries.FLUID.get(var1) : null;
   }

   /**
    * Fabric replacement for {@code FluidUtil.getFluidContained}: reads the fluid
    * tank of the item's {@code FluidStorage.ITEM} capability.
    */
   @Nullable
   private static SccFluidStack containedFluid(ItemStack var0) {
      Storage<FluidVariant> var1 = ContainerItemContext.withConstant(var0).find(FluidStorage.ITEM);
      if (var1 == null) {
         return null;
      }

      for (StorageView<FluidVariant> var2 : var1) {
         if (!var2.isResourceBlank() && var2.getAmount() > 0L) {
            return SccFluidStack.fromVariant(var2.getResource(), var2.getAmount());
         }
      }

      return null;
   }

   /** Replacement for {@code new FluidStack(fluid, 1).getHoverName()}. */
   private static Component fluidName(Fluid var0) {
      Item var1 = var0.getBucket();
      return var1 != Items.AIR
         ? new ItemStack(var1).getHoverName()
         : Component.literal(String.valueOf(BuiltInRegistries.FLUID.getKey(var0)));
   }

   public boolean isPauseScreen() {
      return false;
   }
}
