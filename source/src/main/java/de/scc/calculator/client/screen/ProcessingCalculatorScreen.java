package de.scc.calculator.client.screen;

import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.AdvancedProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomRecipe;
import de.scc.calculator.network.OrderTimeouts;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ProcessingCalculatorMenu;
import de.scc.calculator.network.ProcessorModules;
import de.scc.calculator.network.SccParts;
import de.scc.calculator.network.TableStation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Processing Calculator configuration screen, ported from SCC 1.7.1
 * {@code ProcessorConfigScreen} (2924 decompiled lines). The original class name
 * does not exist in the 1.7.1 tree: the processing family's screen is
 * {@code ProcessorConfigScreen}, fed by {@code ProcessorConfigMenu}; this port
 * keeps the file name used by the Fabric project and adapts the menu binding.
 *
 * <p>Preserved: the four tabs (machine, routing, supply, pattern) with their
 * remembered selection, tab icons and tooltips, the animated stage, the machine
 * slot and status text, detect / auto-pull / auto-drain / lock / order-patience
 * / reverse / batch / priority controls, the batch text field, the module row,
 * the routing cross with resource tabs, legend and per-side tooltips, the ports
 * summary, fuel keep controls, the table-station row (item / extra / keep or
 * level limit / enchanting option / status), the custom recipe list with its
 * scrollbar, editor and new-recipe button, and all key / mouse gestures that
 * only need the screen.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code SccParts.at(level, pos, side)} became
 *       {@link ProcessingCalculatorBlockEntity#findAt(net.minecraft.world.level.Level, net.minecraft.core.BlockPos)}:
 *       the Fabric menu does not carry the clicked side, and {@code findAt}
 *       already falls back to the cable bus' last menu side.</li>
 *   <li>{@code ProcessorConfigMenu} is replaced by the existing
 *       {@link ProcessingCalculatorMenu}. It did not expose batch entry,
 *       priority steps, reverse, order patience, fuel keep / fuel item,
 *       table-station slot / keep / item, all-sides cycling or custom recipe
 *       deletion, so those button ids were added to the menu (and the screen
 *       uses the menu's own side-mode ids instead of the original numeric
 *       constants). The menu's inventory row moved down so the faithful layout
 *       fits.</li>
 *   <li>Module slots use the port's virtual-slot pipeline
 *       ({@link ModuleSlotClient} through {@code ModuleSlots.Menu}) instead of
 *       the original {@code ProcessorModules.click} and {@code OrderDialog}.</li>
 *   <li>{@code MachinePickerScreen} is wired back in: the manual-machine
 *       button keeps the original position and a right-click on the machine
 *       stage opens it too (see {@link #openMachinePicker()}). Fuel slots open
 *       {@code ItemPickerScreen} on an empty cursor (or clear on shift-click).</li>
 *   <li>{@code MachineStatusClient}, {@code RecipeViewers} and
 *       {@code CmMachines} are not ported: the live row and the stage are drawn
 *       from the menu's progress / awaiting data slots and from the recipe book
 *       the port already has, and clicking the machine does not open a recipe
 *       viewer.</li>
 *   <li>{@code MekChemicals} is not ported: the chemical routing tab only
 *       appears when a chemical side was configured by hand, like the original
 *       without Mekanism.</li>
 *   <li>The NeoForge energy capability is replaced by the menu's network energy
 *       data slots for the supply bar.</li>
 *   <li>{@code TableStation} rows are kept: the Fabric block entity carries
 *       the station ({@link ProcessingCalculatorBlockEntity#tableStation()})
 *       and the menu gained the station slot / keep / item actions. Villager
 *       trading rows are omitted: the Fabric block entity has no
 *       {@code tradesText}/{@code tradeSlot} field
 *       (ProcessingCalculatorBlockEntity.java:79-90) and the menu has no trader
 *       flag (ProcessingCalculatorMenu.java:62-88), so the trade buttons have
 *       no state to drive even though {@code VillagerTrades} is ported.</li>
 *   <li>Time Dilation is omitted: the Fabric block entity has no dilation or
 *       chronon field (ProcessingCalculatorBlockEntity.java:79-90).</li>
 *   <li>Liquid fuel and the FE-supply toggle are omitted: the block entity
 *       stores a fuel item and keep amount only
 *       (ProcessingCalculatorBlockEntity.java:79-80), and the menu publishes
 *       just those two (ProcessingCalculatorMenu.java:86-88).</li>
 *   <li>{@code PortOverlay} is omitted: the port has no world-space port beam
 *       overlay (the original toggle at ProcessorConfigScreen.java:936-945 has
 *       no equivalent); the ports stay listed in the ports button tooltip and
 *       clear on shift-click.</li>
 *   <li>The custom recipe editor is wired to the port's
 *       {@link CustomRecipeScreen}: edit, new and a row click open it with
 *       {@code openAt}, and it saves through {@code CustomRecipePayload}.</li>
 * </ul>
 */
public class ProcessingCalculatorScreen extends SccContainerScreen<ProcessingCalculatorMenu>
      implements ViewerAreas.Ghost, SccTextInput {
   static final int TAB_MACHINE = 0;
   static final int TAB_ROUTING = 1;
   static final int TAB_SUPPLY = 2;
   static final int TAB_PATTERN = 3;
   private static final int TAB_W = 26;
   private static final int TAB_H = 22;
   private static final int TAB_UP = 20;
   private static int rememberedTab = 0;
   private int tab = 0;
   private final List<Integer> tabs = new ArrayList<>(4);
   private int builtModules = -1;
   private static final int NET_X = 8;
   private static final int NET_Y = 30;
   private static final Direction[] ORDER = new Direction[]{
      Direction.UP, Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.DOWN
   };
   private static final int COL_X = 116;
   private static final int COL_W = 52;
   private static final int LEGEND_Y = 110;
   private int resTab = 0;
   private static final int LIST_Y = 30;
   private static final int ROW_H = 20;
   private static final int ROWS = 3;
   private int listScroll;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<SccButton> sideButtons = new ArrayList<>();
   private final List<SccButton> kindButtons = new ArrayList<>();
   private SccButton pullButton;
   private SccButton drainButton;
   private SccButton lockButton;
   private SccButton batchButton;
   private boolean batchTyping;
   private String batchText = "";
   private boolean batchFresh;
   private SccButton fuelButton;
   @Nullable
   private SccButton autoButton;
   @Nullable
   private SccButton portsButton;
   private final List<Integer> rowSlots = new ArrayList<>();
   private int fuelRowY;
   private int batchRowY;
   private int modulesRowY;
   private int stationRowY;
   private SccButton stationItemButton;
   @Nullable
   private SccButton stationExtraButton;
   @Nullable
   private SccButton stationSlotButton;
   @Nullable
   private String stationTip;
   @Nullable
   private SccButton newRecipeButton;
   private static final int MOD_X = 114;
   private static final int MODULE_GHOST = -1275068416;
   @Nullable
   private SccButton detectButton;
   @Nullable
   private SccButton manualButton;
   @Nullable
   private SccButton fuelMinus;
   @Nullable
   private SccButton fuelPlus;
   private int recipeTipSlot = -1;
   private SccButton prioButton;
   private SccButton timeoutButton;
   private SccButton reverseButton;
   private BlockState spriteState;
   private final TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
   @Nullable
   private List<Component> energyTip;
   @Nullable
   private List<Component> statusTip;
   private static final int STAGE_Y = 17;
   private static final int STAGE_H = 50;
   private static final int MACH_X = 14;
   private static final int MACH_Y = 24;
   private static final Map<StackKey, List<ItemStack>> INPUTS = new HashMap<>();
   private static final Map<String, String> CATEGORY_TITLES = new HashMap<>();
   private int nameX0;
   private int nameX1;
   private int nameY0;
   private boolean overMachine;

   @Override
   public boolean sccTyping() {
      return this.batchTyping;
   }

   public ProcessingCalculatorScreen(ProcessingCalculatorMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 176;
      this.imageHeight = ProcessingCalculatorMenu.INV_Y + 58 + 24;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
      this.inventoryLabelY = ProcessingCalculatorMenu.INV_Y - 11;
   }

   @Nullable
   private ProcessingCalculatorBlockEntity be() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return ProcessingCalculatorBlockEntity.findAt(this.minecraft.level, this.menu.pos());
      } else {
         return null;
      }
   }

   @Nullable
   private AdvancedProcessingCalculatorBlockEntity advancedBe() {
      return this.be() instanceof AdvancedProcessingCalculatorBlockEntity advanced ? advanced : null;
   }

   @Nullable
   private CustomProcessingCalculatorBlockEntity customBe() {
      return this.be() instanceof CustomProcessingCalculatorBlockEntity custom ? custom : null;
   }

   private boolean module(int bit) {
      ProcessingCalculatorBlockEntity be = this.be();
      return be == null || !be.takesModules() || be.hasModule(bit);
   }

   private boolean routing() {
      return this.module(ProcessingCalculatorBlockEntity.MODULE_ROUTING);
   }

   private boolean supply() {
      return this.module(ProcessingCalculatorBlockEntity.MODULE_SUPPLY);
   }

   private boolean pattern() {
      return this.module(ProcessingCalculatorBlockEntity.MODULE_PATTERN);
   }

   private boolean showsModules() {
      ProcessingCalculatorBlockEntity be = this.be();
      return this.menu.advanced() && be != null && be.takesModules();
   }

   private List<Integer> wantedTabs() {
      List<Integer> wanted = new ArrayList<>(4);
      wanted.add(TAB_MACHINE);
      ProcessingCalculatorBlockEntity be = this.be();
      if (be == null) {
         return wanted;
      }

      if (this.menu.advanced() && be instanceof AdvancedProcessingCalculatorBlockEntity && this.routing()) {
         wanted.add(TAB_ROUTING);
      }

      if (this.supply() && !(be != null && be.isStation())) {
         wanted.add(TAB_SUPPLY);
      }

      if (be instanceof CustomProcessingCalculatorBlockEntity && this.pattern()) {
         wanted.add(TAB_PATTERN);
      }

      if (wanted.size() == 1) {
         wanted.clear();
      }

      return wanted;
   }

   private int tabX(int index) {
      return this.leftPos + 4 + index * 28;
   }

   private int tabY() {
      return this.topPos - TAB_UP;
   }

   private int tabAt(double mouseX, double mouseY) {
      if (mouseY < this.tabY() || mouseY >= this.tabY() + 20) {
         return -1;
      }
      for (int index = 0; index < this.tabs.size(); index++) {
         if (mouseX >= this.tabX(index) && mouseX < this.tabX(index) + TAB_W) {
            return this.tabs.get(index);
         }
      }
      return -1;
   }

   private void selectTab(int selected) {
      if (selected != this.tab) {
         this.tab = selected;
         rememberedTab = selected;
         this.listScroll = 0;
         this.rebuild();
      }
   }

   private ItemStack tabIcon(int iconTab) {
      return switch (iconTab) {
         case TAB_ROUTING -> ProcessorModules.stack(1);
         case TAB_SUPPLY -> ProcessorModules.stack(2);
         case TAB_PATTERN -> ProcessorModules.stack(4);
         default -> {
            ItemStack machine = machineStack(this.be());
            if (!machine.isEmpty()) {
               yield machine;
            }
            ProcessingCalculatorBlockEntity be = this.be();
            yield be == null ? ItemStack.EMPTY : new ItemStack(be.getBlockState().getBlock().asItem());
         }
      };
   }

   private List<Component> tabTip(int tipTab) {
      String key = switch (tipTab) {
         case TAB_ROUTING -> "routing";
         case TAB_SUPPLY -> "supply";
         case TAB_PATTERN -> "pattern";
         default -> "machine";
      };
      List<Component> lines = new ArrayList<>(2);
      lines.add(Component.translatable("scc.gui.proc.tab." + key).withStyle(ChatFormatting.WHITE));
      lines.add(Component.translatable("scc.gui.proc.tab." + key + ".tip").withStyle(ChatFormatting.GRAY));
      return lines;
   }

   private void drawTabs(GuiGraphics graphics, int mouseX, int mouseY, boolean selectedPass) {
      for (int index = 0; index < this.tabs.size(); index++) {
         int which = this.tabs.get(index);
         boolean selected = which == this.tab;
         if (selected == selectedPass) {
            int x = this.tabX(index);
            int y = this.tabY() + (selected ? 0 : 2);
            int height = selected ? TAB_H : 20;
            boolean hovered = mouseX >= x && mouseX < x + TAB_W
                  && mouseY >= this.tabY() && mouseY < this.tabY() + 20;
            SccGui.tab(graphics, x, y, TAB_W, height, selected, hovered);
            if (selected) {
               graphics.fill(x + 1, this.topPos, x + TAB_W - 1, this.topPos + 2, SccGui.HEADER_TOP);
            }
         }
      }
   }

   private void drawTabIcons(GuiGraphics graphics) {
      for (int index = 0; index < this.tabs.size(); index++) {
         int which = this.tabs.get(index);
         ItemStack icon = this.tabIcon(which);
         if (!icon.isEmpty()) {
            int y = this.tabY() + (which == this.tab ? 3 : 4);
            graphics.renderItem(icon, this.tabX(index) + 5, y);
         }
      }
   }

   private int moduleX(int index) {
      return this.leftPos + MOD_X + index * 18;
   }

   private int moduleY() {
      return this.topPos + this.modulesRowY - 1;
   }

   private int moduleAt(double mouseX, double mouseY) {
      if (this.showsModules() && this.tab == TAB_MACHINE && this.modulesRowY > 0) {
         for (int index = 0; index < ProcessorModules.BITS.length; index++) {
            int x = this.moduleX(index);
            int y = this.moduleY();
            if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
               return index;
            }
         }
      }
      return -1;
   }

   @Override
   protected int moduleVirtualAt(double mouseX, double mouseY) {
      int module = this.moduleAt(mouseX, mouseY);
      return module < 0 ? Integer.MIN_VALUE : -1 - module;
   }

   private void drawModules(GuiGraphics graphics, ProcessingCalculatorBlockEntity be) {
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.proc.modules").getString(),
            this.leftPos + 8, this.topPos + this.modulesRowY + 4, 102, SccGui.MUTED);

      for (int index = 0; index < ProcessorModules.BITS.length; index++) {
         int bit = ProcessorModules.BITS[index];
         int x = this.moduleX(index);
         int y = this.moduleY();
         SccGui.slot(graphics, x, y);
         ItemStack stack = ProcessorModules.stack(bit);
         if (!stack.isEmpty()) {
            if (be.hasModule(bit)) {
               graphics.renderItem(stack, x + 1, y + 1);
            } else {
               graphics.renderFakeItem(stack, x + 1, y + 1);
               graphics.pose().pushPose();
               graphics.pose().translate(0.0F, 0.0F, 232.0F);
               graphics.fill(x + 1, y + 1, x + 17, y + 17, SccGui.SLOT_FACE & 16777215 | MODULE_GHOST);
               if ((be.pendingModules() & bit) != 0) {
                  SccGui.glyph(graphics, "clock", x + 9, y + 9, 8, 8, SccGui.ACCENT);
               }
               graphics.pose().popPose();
            }
         }
      }
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (!this.batchTyping || ModuleSlotClient.busy(this)) {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
      if (keyCode == 259) {
         if (this.batchFresh) {
            this.batchText = "";
         } else if (!this.batchText.isEmpty()) {
            this.batchText = this.batchText.substring(0, this.batchText.length() - 1);
         }
         this.batchFresh = false;
      } else if (keyCode == 257 || keyCode == 335) {
         this.commitBatch();
      } else if (keyCode == 256) {
         this.batchTyping = false;
         this.batchText = "";
      }
      return true;
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (!this.batchTyping || ModuleSlotClient.busy(this)) {
         return super.charTyped(character, modifiers);
      }
      if (AmountMath.allowed(character)) {
         if (this.batchFresh) {
            this.batchText = "";
         }
         this.batchFresh = false;
         if (this.batchText.length() < 16) {
            this.batchText = this.batchText + character;
         }
      }
      return true;
   }

   @Override
   protected void init() {
      super.init();
      if (this.topPos < TAB_UP && this.height - this.imageHeight >= TAB_UP) {
         this.topPos = TAB_UP;
      }
      this.tab = rememberedTab;
      this.builtModules = -1;
      this.rebuild();
   }

   @Override
   protected void containerTick() {
      super.containerTick();
      ProcessingCalculatorBlockEntity be = this.be();
      int modules = be == null ? 0 : be.modules();
      if (modules != this.builtModules) {
         this.rebuild();
      }
   }

   private void rebuild() {
      ProcessingCalculatorBlockEntity be = this.be();
      this.builtModules = be == null ? 0 : be.modules();
      this.tabs.clear();
      this.tabs.addAll(this.wantedTabs());
      if (!this.tabs.contains(this.tab)) {
         this.tab = TAB_MACHINE;
      }

      this.buttons.clear();
      this.sideButtons.clear();
      this.kindButtons.clear();
      this.rowSlots.clear();
      this.clearRail();
      this.pullButton = null;
      this.drainButton = null;
      this.lockButton = null;
      this.batchButton = null;
      this.batchTyping = false;
      this.prioButton = null;
      this.fuelButton = null;
      this.fuelMinus = null;
      this.fuelPlus = null;
      this.timeoutButton = null;
      this.reverseButton = null;
      this.detectButton = null;
      this.manualButton = null;
      this.autoButton = null;
      this.portsButton = null;
      this.fuelRowY = 0;
      this.batchRowY = 0;
      this.modulesRowY = 0;
      this.stationRowY = 0;
      this.stationItemButton = null;
      this.stationExtraButton = null;
      this.stationSlotButton = null;
      this.newRecipeButton = null;
      switch (this.tab) {
         case TAB_ROUTING -> this.buildRouting();
         case TAB_SUPPLY -> this.buildSupply();
         case TAB_PATTERN -> this.buildPattern();
         default -> this.buildMachine(be);
      }
   }

   /**
    * Opens the manual machine picker, like the original
    * {@code ProcessorConfigScreen.openMachinePicker}
    * (ProcessorConfigScreen.java:614-628).
    *
    * <p>The original passed {@code ProcessorConfigMenu.side()}. The Fabric
    * {@link ProcessingCalculatorMenu} carries no side, so the host side of the
    * calculator part is read from {@link SccParts#sideOf} instead (-1 when the
    * calculator is not hosted on a cable bus). The {@code MachinePickPayload}
    * handler uses that side to resolve the same part and falls back to
    * {@link ProcessingCalculatorBlockEntity#findAt} for -1.</p>
    */
   private void openMachinePicker() {
      if (this.minecraft != null) {
         ProcessingCalculatorBlockEntity be = this.be();
         this.minecraft.setScreen(new MachinePickerScreen(
               this,
               this.menu.pos(),
               SccParts.sideOf(be),
               be == null ? null : be.manualMachine(),
               be == null ? null : be.manualCategory()));
      }
   }

   private static int[] cellOf(Direction side) {
      int column = switch (side) {
         case WEST -> 0;
         case EAST -> 2;
         case SOUTH -> 3;
         default -> 1;
      };
      int row = side == Direction.UP ? 0 : (side == Direction.DOWN ? 2 : 1);
      return new int[]{NET_X + column * 26, NET_Y + row * 26};
   }

   private boolean kindRelevant(int kind) {
      if (kind == 0) {
         return true;
      }
      AdvancedProcessingCalculatorBlockEntity advanced = this.advancedBe();
      if (advanced != null && advanced.resourceManual(kind)) {
         return true;
      }
      return kind == 2 ? false : this.machineTakesFluids();
   }

   private boolean machineTakesFluids() {
      ProcessingCalculatorBlockEntity be = this.be();
      if (be != null && this.minecraft != null && this.minecraft.level != null && be.hasMachine()) {
         BlockPos machine = be.machinePos();
         try {
            if (FluidStorage.SIDED.find(this.minecraft.level, machine, null) != null) {
               return true;
            }
            for (Direction side : Direction.values()) {
               if (FluidStorage.SIDED.find(this.minecraft.level, machine, side) != null) {
                  return true;
               }
            }
         } catch (RuntimeException ignored) {
            // A broken foreign storage must not break the screen.
         }
         return false;
      }
      return false;
   }

   private void buildRouting() {
      if (!this.kindRelevant(this.resTab)) {
         this.resTab = 0;
      }

      for (Direction side : ORDER) {
         int[] cell = cellOf(side);
         SccButton button = new SccButton(this.sideLabel(side), () -> this.cycleSide(side, false))
               .bounds(this.leftPos + cell[0], this.topPos + cell[1], 24, 24);
         this.buttons.add(button);
         this.sideButtons.add(button);
      }

      List<Integer> kinds = new ArrayList<>(3);
      for (int kind = 0; kind < 3; kind++) {
         if (this.kindRelevant(kind)) {
            kinds.add(kind);
         }
      }

      int y = this.topPos + NET_Y;
      if (kinds.size() > 1) {
         String[] icons = new String[]{"chest", "bucket", null};
         for (int index = 0; index < kinds.size(); index++) {
            int kind = kinds.get(index);
            SccButton button = new SccButton(Component.translatable("scc.gui.sides.tab." + kind).getString(),
                  () -> this.resTab = kind)
               .bounds(this.leftPos + COL_X + index * 18, y, 16, 16);
            if (icons[kind] != null) {
               button.icon(icons[kind]);
            } else {
               button.glyph("flask");
            }
            this.buttons.add(button);
            this.kindButtons.add(button);
         }
         y += 20;
      }

      this.autoButton = new SccButton(Component.translatable("scc.gui.sides.auto").getString(),
            () -> this.autoClick(hasShiftDown(), hasControlDown()))
         .icon("wand")
         .bounds(this.leftPos + COL_X, y, COL_W, 16);
      this.buttons.add(this.autoButton);
      y += 20;
      this.portsButton = new SccButton(Component.translatable("scc.gui.ports").getString(),
            () -> this.portsClick(hasShiftDown()))
         .icon("beams")
         .bounds(this.leftPos + COL_X, y, COL_W, 16);
      this.buttons.add(this.portsButton);
   }

   private void autoClick(boolean shift, boolean control) {
      if (!this.routing()) {
         return;
      }
      AdvancedProcessingCalculatorBlockEntity advanced = this.advancedBe();
      boolean itemTab = this.resTab == 0;
      if (shift) {
         if (itemTab) {
            if (advanced != null) {
               advanced.setAll(false);
            }
            this.send(ProcessingCalculatorMenu.ACTION_ALL_OFF);
         } else {
            if (advanced != null) {
               advanced.resourcesOff(this.resTab);
            }
            this.send(ProcessingCalculatorMenu.ACTION_RES_OFF + this.resTab);
         }
      } else if (control) {
         if (itemTab) {
            if (advanced != null) {
               advanced.cycleAll();
            }
            this.send(ProcessingCalculatorMenu.ACTION_ALL_CYCLE);
         } else {
            if (advanced != null) {
               advanced.cycleAllResources(this.resTab);
            }
            this.send(ProcessingCalculatorMenu.ACTION_RES_ALL + this.resTab);
         }
      } else if (itemTab) {
         this.send(ProcessingCalculatorMenu.ACTION_AUTO_SIDES);
      } else {
         if (advanced != null) {
            advanced.resourcesAuto(this.resTab);
         }
         this.send(ProcessingCalculatorMenu.ACTION_RES_AUTO + this.resTab);
      }
   }

   private void portsClick(boolean shift) {
      if (shift) {
         AdvancedProcessingCalculatorBlockEntity advanced = this.advancedBe();
         if (this.routing() && advanced != null && !advanced.ports().isEmpty()) {
            this.send(ProcessingCalculatorMenu.ACTION_CLEAR_PORTS);
         }
      }
      // Without shift the original toggles PortOverlay (ProcessorConfigScreen.java:936-945);
      // the overlay is not ported, so the ports stay listed in the button tooltip.
   }

   private void buildSupply() {
      int row = 32;
      this.fuelRowY = row;
      this.fuelButton = new SccButton(Component.translatable("scc.gui.sides.fuel").getString(), this::pickFuel)
         .bounds(this.leftPos + 30, this.topPos + row, 82, 14)
         .icon("fuel")
         .tooltip(Component.translatable("scc.gui.sides.fuel.tip").getString()
               + "\n" + Component.translatable("scc.gui.sides.fuel.fluid.hint").getString());
      this.buttons.add(this.fuelButton);
      this.fuelMinus = SccSettings.action(new SccButton("-", () -> {
            if (this.supply()) {
               this.send(ProcessingCalculatorMenu.ACTION_FUEL_MINUS + fuelStep());
            }
         }), "minus", Component.translatable("scc.gui.sides.fuel.less"),
            Component.translatable("scc.gui.sides.fuel.amount.tip"))
         .bounds(this.leftPos + COL_X, this.topPos + row, 14, 14);
      this.fuelPlus = SccSettings.action(new SccButton("+", () -> {
            if (this.supply()) {
               this.send(ProcessingCalculatorMenu.ACTION_FUEL_PLUS + fuelStep());
            }
         }), "plus", Component.translatable("scc.gui.sides.fuel.more"),
            Component.translatable("scc.gui.sides.fuel.amount.tip"))
         .bounds(this.leftPos + 154, this.topPos + row, 14, 14);
      this.buttons.add(this.fuelMinus);
      this.buttons.add(this.fuelPlus);
      // The original also adds the FE supply toggle and accepts a liquid fuel
      // (ProcessorConfigScreen.java:969-979); this block entity has neither
      // fuelEnergy nor a fuel tank (ProcessingCalculatorBlockEntity.java:79-80).
   }

   private static int fuelStep() {
      return hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
   }

   private void pickFuel() {
      if (this.minecraft == null || !this.supply()) {
         return;
      }
      if (hasShiftDown()) {
         this.send(ProcessingCalculatorMenu.ACTION_FUEL_ITEM);
         return;
      }
      ItemStack carried = this.menu.getCarried();
      if (!carried.isEmpty()) {
         this.setFuel(StackKey.of(carried));
      } else if (this.minecraft != null) {
         this.minecraft.setScreen(new ItemPickerScreen(this, this::setFuel));
      }
   }

   private void setFuel(@Nullable StackKey key) {
      if (key != null && this.supply()) {
         this.send(ProcessingCalculatorMenu.ACTION_FUEL_ITEM + BuiltInRegistries.ITEM.getId(key.item()));
      }
   }

   private List<Integer> usedSlots() {
      CustomProcessingCalculatorBlockEntity custom = this.customBe();
      List<Integer> used = new ArrayList<>();
      if (custom == null) {
         return used;
      }
      for (int slot = 0; slot < custom.slots(); slot++) {
         if (custom.recipe(slot) != null) {
            used.add(slot);
         }
      }
      return used;
   }

   private int firstFreeSlot() {
      CustomProcessingCalculatorBlockEntity custom = this.customBe();
      if (custom == null) {
         return -1;
      }
      for (int slot = 0; slot < custom.slots(); slot++) {
         if (custom.recipe(slot) == null) {
            return slot;
         }
      }
      return -1;
   }

   private void buildPattern() {
      List<Integer> used = this.usedSlots();
      int maxScroll = Math.max(0, used.size() - 3);
      this.listScroll = Math.max(0, Math.min(maxScroll, this.listScroll));

      for (int row = 0; row < ROWS && this.listScroll + row < used.size(); row++) {
         int slot = used.get(this.listScroll + row);
         int y = this.topPos + LIST_Y + row * ROW_H + 1;
         SccButton edit = SccSettings.action(
               new SccButton(Component.translatable("scc.gui.proc.recipes.edit").getString(),
                     () -> this.openEditor(slot)),
               "rename",
               Component.translatable("scc.gui.proc.recipes.edit"),
               Component.translatable("scc.gui.proc.recipes.edit.tip"))
            .bounds(this.leftPos + 130, y, 16, 16);
         SccButton delete = SccSettings.action(
               new SccButton(Component.translatable("scc.gui.proc.recipes.delete").getString(), () -> {
                  if (hasShiftDown()) {
                     this.send(ProcessingCalculatorMenu.ACTION_CUSTOM_DELETE_BASE + slot);
                  }
               }),
               "trash",
               Component.translatable("scc.gui.proc.recipes.delete"),
               Component.translatable("scc.gui.proc.recipes.delete.tip"))
            .bounds(this.leftPos + 148, y, 16, 16);
         this.buttons.add(edit);
         this.buttons.add(delete);
         this.rowSlots.add(slot);
      }

      this.newRecipeButton = new SccButton(Component.translatable("scc.gui.proc.recipes.new").getString(), () -> {
         int free = this.firstFreeSlot();
         if (free >= 0) {
            this.openEditor(free);
         }
      }).icon("add").bounds(this.leftPos + 8, this.topPos + LIST_Y + 60 + 4, 96, 16);
      this.buttons.add(this.newRecipeButton);
   }

   private void openEditor(int slot) {
      if (!this.pattern() || this.minecraft == null || this.minecraft.player == null) {
         return;
      }
      CustomRecipeScreen.openAt = slot;
      // The server owns the menu: ask it to open CustomRecipeMenu.
      this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId,
            ProcessingCalculatorMenu.ACTION_CUSTOM_EDITOR_BASE + slot);
   }

   private void drawPattern(GuiGraphics graphics, int mouseX, int mouseY) {
      CustomProcessingCalculatorBlockEntity custom = this.customBe();
      List<Integer> used = this.usedSlots();
      int slots = custom == null ? 0 : custom.slots();
      SccGui.clipped(graphics, this.font,
            Component.translatable("scc.gui.proc.recipes.title", used.size(), slots).getString(),
            this.leftPos + 8, this.topPos + 19, this.imageWidth - 16, SccGui.TEXT);
      List<Integer> shown = new ArrayList<>();
      for (int row = 0; row < ROWS && this.listScroll + row < used.size(); row++) {
         shown.add(used.get(this.listScroll + row));
      }

      if (!shown.equals(this.rowSlots)) {
         this.rebuild();
         return;
      }

      if (used.isEmpty()) {
         SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.proc.recipes.none"),
               this.leftPos + 8, this.topPos + LIST_Y + 4, this.imageWidth - 16, 3, SccGui.MUTED);
      }

      for (int row = 0; row < this.rowSlots.size(); row++) {
         int slot = this.rowSlots.get(row);
         CustomRecipe recipe = custom == null ? null : custom.recipe(slot);
         int y = this.topPos + LIST_Y + row * ROW_H;
         SccGui.inset(graphics, this.leftPos + 8, y, 120, 18);
         if (recipe != null) {
            int x = this.leftPos + 10;
            int drawn = 0;
            for (CustomRecipe.In entry : recipe.inputs()) {
               if (drawn == 3) {
                  break;
               }
               this.renderStack(graphics, entry.item().display(), entry.count(), x + drawn * 17, y + 1);
               drawn++;
            }
            int extra = recipe.inputs().size() - 3;
            if (extra > 0) {
               graphics.drawString(this.font, "+" + extra, x + 51, y + 5, SccGui.MUTED, false);
            }

            SccGui.arrow(graphics, this.leftPos + 72, y + 9, 10, SccGui.MUTED);
            CustomRecipe.Out main = recipe.main();
            if (main != null) {
               this.renderStack(graphics, main.item().display(), main.count(), this.leftPos + 88, y + 1);
            }
         }
      }

      if (used.size() > 3) {
         int trackY = this.topPos + LIST_Y;
         int trackH = 58;
         graphics.fill(this.leftPos + 166, trackY, this.leftPos + 168, trackY + trackH, SccGui.SCROLL_TRACK);
         int thumb = Math.max(6, trackH * 3 / used.size());
         int thumbY = trackY + (trackH - thumb) * this.listScroll / Math.max(1, used.size() - 3);
         graphics.fill(this.leftPos + 166, thumbY, this.leftPos + 168, thumbY + thumb, SccGui.SCROLL_THUMB);
      }

      for (int row = 0; row < this.rowSlots.size(); row++) {
         int y = this.topPos + LIST_Y + row * ROW_H;
         if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 128
               && mouseY >= y && mouseY < y + 18) {
            graphics.fill(this.leftPos + 9, y + 1, this.leftPos + 127, y + 17, SccGui.ROW_HOVER);
            this.recipeTipSlot = this.rowSlots.get(row);
         }
      }

      if (this.newRecipeButton != null) {
         boolean free = this.firstFreeSlot() >= 0;
         this.newRecipeButton.active = free;
         this.newRecipeButton.describe(
               Component.translatable("scc.gui.proc.recipes.new"),
               free ? null : Component.translatable("scc.gui.proc.recipes.full", slots),
               Component.translatable("scc.gui.proc.recipes.new.tip"));
      }
   }

   private List<Component> recipeTip(int slot) {
      CustomProcessingCalculatorBlockEntity custom = this.customBe();
      CustomRecipe recipe = custom == null ? null : custom.recipe(slot);
      List<Component> lines = new ArrayList<>();
      if (recipe == null) {
         return lines;
      }
      CustomRecipe.Out main = recipe.main();
      if (main != null) {
         lines.add(Component.literal(main.count() + "x " + main.item().display().getHoverName().getString())
               .withStyle(ChatFormatting.WHITE));
      }
      for (CustomRecipe.In entry : recipe.inputs()) {
         lines.add(Component.literal("  " + entry.count() + "x " + entry.item().display().getHoverName().getString())
               .withStyle(ChatFormatting.GRAY));
      }
      for (CustomRecipe.FluidIn entry : recipe.fluids()) {
         lines.add(Component.literal("  " + entry.amount() + " mB " + entry.fluid())
               .withStyle(ChatFormatting.AQUA));
      }
      lines.add(Component.translatable("scc.gui.proc.recipes.edit.tip").withStyle(ChatFormatting.DARK_GRAY));
      return lines;
   }

   private void renderStack(GuiGraphics graphics, ItemStack stack, int count, int x, int y) {
      graphics.renderItem(stack, x, y);
      if (count > 1) {
         SccGui.count(graphics, this.font, x, y, String.valueOf(count));
      }
   }

   private static int prioStep() {
      return hasShiftDown() ? 10 : 1;
   }

   private static String prioLabel(int value) {
      return value > 0 ? "+" + value : String.valueOf(value);
   }

   private void stepTimeout(boolean backwards) {
      this.send(backwards
            ? ProcessingCalculatorMenu.ACTION_ORDER_TIMEOUT_BACK
            : ProcessingCalculatorMenu.ACTION_ORDER_TIMEOUT);
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      if (this.stationRowY > 0) {
         List<ViewerAreas.GhostSlot> slots = new ArrayList<>(2);
         for (int index = 0; index < (this.anvilStation() ? 2 : 1); index++) {
            int slot = index;
            slots.add(new ViewerAreas.GhostSlot(
                  new Rect2i(this.leftPos + 8, this.stationSlotY(index), 18, 18),
                  stack -> this.setStation(slot, StackKey.of(stack))));
         }
         return slots;
      }
      // The fuel slot accepts an item exactly like a click with the item on
      // the cursor. A fluid cannot be kept: the block entity has no fuel tank
      // (ProcessingCalculatorBlockEntity.java:79-80).
      return this.fuelRowY <= 0
            ? List.of()
            : List.of(new ViewerAreas.GhostSlot(
                  new Rect2i(this.leftPos + 8, this.topPos + this.fuelRowY - 2, 18, 18),
                  stack -> this.setFuel(StackKey.of(stack))));
   }

   @Override
   protected void sccPopupAreas(List<Rect2i> areas) {
      if (!this.tabs.isEmpty()) {
         areas.add(new Rect2i(this.leftPos, this.tabY(), this.tabs.size() * 28 + 4, 20));
      }
   }

   @Override
   protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
      return this.tabAt(mouseX, mouseY) >= 0 ? false : super.hasClickedOutside(mouseX, mouseY, guiLeft, guiTop, button);
   }

   private static String batchLabel(int value) {
      return "x" + Math.max(1, value);
   }

   private void syncButtons(@Nullable ProcessingCalculatorBlockEntity be) {
      if (this.detectButton != null) {
         SccSettings.action(this.detectButton, "search", Component.translatable("scc.gui.sides.detect"),
               Component.translatable("scc.gui.sides.detect.tip"));
      }

      if (this.manualButton != null) {
         this.manualButton.selected = be != null && be.manualPick();
      }

      if (this.pullButton != null) {
         SccSettings.toggle(this.pullButton, "magnet", be != null && be.autoPull(),
               "scc.gui.sides.autopull", "scc.gui.sides.autopull.tip",
               Component.translatable("scc.gui.sides.autopull").getString());
      }

      if (this.drainButton != null) {
         SccSettings.toggle(this.drainButton, "drain", be != null && be.autoDrain(),
               "scc.gui.sides.autodrain", "scc.gui.sides.autodrain.tip",
               Component.translatable("scc.gui.sides.autodrain").getString());
      }

      if (this.lockButton != null) {
         ProcessingCalculatorBlockEntity.LockMode mode =
               be == null ? ProcessingCalculatorBlockEntity.LockMode.OFF : be.lockMode();
         this.lockButton.icon(switch (mode) {
            case RESULT -> "lock_result";
            case EMPTY -> "lock_empty";
            case REDSTONE -> "lock_signal";
            default -> "lock_open";
         });
         this.lockButton.label = lockLabel(be);
         this.lockButton.selected = false;
         this.lockButton.dim = false;
         this.lockButton.tipLines = lockTip(mode);
      }

      if (this.reverseButton != null) {
         SccSettings.toggle(this.reverseButton, "reverse_order", this.menu.reverseInsert(),
               "scc.gui.sides.reverse", "scc.gui.sides.reverse.tip",
               Component.translatable("scc.gui.sides.reverse").getString());
      }

      if (this.timeoutButton != null) {
         int timeout = this.menu.orderTimeout();
         String name = OrderTimeouts.nameOf(timeout);
         this.timeoutButton.icon("clock");
         this.timeoutButton.toggled(timeout != 0);
         this.timeoutButton.label = Component.translatable("scc.gui.sides.timeout").getString();
         this.timeoutButton.describe(
               Component.translatable("scc.gui.sides.timeout"),
               Component.translatable("scc.gui.sides.timeout.state",
                     Component.translatable("scc.settings.orderTimeout." + name)),
               Component.translatable("scc.gui.sides.timeout.tip"));
      }

      if (this.batchButton != null) {
         int batch = be == null ? 1 : be.batchMultiplier();
         this.batchButton.label = batchLabel(batch);
         this.batchButton.selected = batch > 1;
      }

      if (this.prioButton != null) {
         int priority = be == null ? 0 : be.priority();
         this.prioButton.label = prioLabel(priority);
         this.prioButton.selected = priority != 0;
      }

      if (this.fuelButton != null) {
         ItemStack fuel = this.menu.fuelStack();
         this.fuelButton.label = fuel.isEmpty()
               ? Component.translatable("scc.gui.sides.fuel").getString()
               : fuel.getHoverName().getString();
         this.fuelButton.selected = false;
         this.fuelButton.dim = fuel.isEmpty();
      }

      if (!this.sideButtons.isEmpty()) {
         this.syncRouting(be);
      }
   }

   private void syncRouting(@Nullable ProcessingCalculatorBlockEntity be) {
      AdvancedProcessingCalculatorBlockEntity advanced =
            be instanceof AdvancedProcessingCalculatorBlockEntity value ? value : null;
      boolean itemTab = this.resTab == 0;

      for (int index = 0; index < this.sideButtons.size() && index < ORDER.length; index++) {
         int mode = this.shownMode(advanced, ORDER[index]);
         SccButton button = this.sideButtons.get(index);
         button.selected = itemTab ? mode != 0 : mode != 0 && mode != 1;
         MutableComponent title = Component.literal(
               this.sideLabel(ORDER[index]) + " - " + Component.translatable("scc.gui.sides.tab." + this.resTab).getString());
         button.describe(
               title,
               Component.literal(itemTab ? this.modeLabel(mode) : this.resModeLabel(mode)),
               Component.translatable(itemTab ? "scc.gui.sides.tip" : "scc.gui.sides.res.tip." + this.resTab));
      }

      for (SccButton button : this.kindButtons) {
         int kind = -1;
         for (int candidate = 0; candidate < 3; candidate++) {
            if (button.label.equals(Component.translatable("scc.gui.sides.tab." + candidate).getString())) {
               kind = candidate;
            }
         }
         if (kind >= 0) {
            button.selected = kind == this.resTab;
            button.dim = false;
            MutableComponent state = kind == 0 ? null
                  : Component.translatable(advanced != null && advanced.resourceManual(kind)
                        ? "scc.gui.sides.res.manual" : "scc.gui.sides.res.auto");
            button.describe(Component.translatable("scc.gui.sides.tab." + kind), state,
                  Component.translatable("scc.gui.sides.tab.tip"));
         }
      }

      if (this.autoButton != null) {
         this.autoButton.label = Component.translatable("scc.gui.sides.auto").getString();
         List<Component> lines = new ArrayList<>(4);
         lines.add(Component.translatable(itemTab ? "scc.gui.sides.auto" : "scc.gui.sides.res.reset")
               .withStyle(ChatFormatting.WHITE));
         lines.add(Component.translatable(itemTab ? "scc.gui.sides.auto.tip" : "scc.gui.sides.res.reset.tip")
               .withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.proc.auto.more").withStyle(ChatFormatting.DARK_GRAY));
         this.autoButton.tipLines = lines;
      }

      if (this.portsButton != null) {
         int ports = advanced == null ? 0 : advanced.ports().size();
         this.portsButton.label = Component.translatable("scc.gui.proc.ports", ports).getString();
         this.portsButton.toggled(false);
         this.portsButton.dim = false;
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.ports").withStyle(ChatFormatting.WHITE));
         if (ports == 0) {
            lines.add(Component.translatable("scc.gui.ports.none").withStyle(ChatFormatting.AQUA));
         } else {
            for (AdvancedProcessingCalculatorBlockEntity.Port port : advanced.ports()) {
               BlockPos pos = advanced.portPos(port);
               String name = this.minecraft != null && this.minecraft.level != null
                     ? this.minecraft.level.getBlockState(pos).getBlock().getName().getString()
                     : pos.toShortString();
               lines.add(Component.translatable("scc.gui.ports.line", name,
                           Component.translatable("scc.side." + port.face().getSerializedName()),
                           this.modeLabel(port.mode()))
                     .withStyle(ChatFormatting.GOLD));
            }
         }
         lines.add(Component.translatable("scc.gui.ports.tip").withStyle(ChatFormatting.GRAY));
         if (ports > 0) {
            lines.add(Component.translatable("scc.gui.ports.clear.tip", ports).withStyle(ChatFormatting.DARK_GRAY));
         }
         this.portsButton.tipLines = lines;
      }
   }

   static int modeColour(int mode, boolean resource) {
      int normalized = resource ? switch (mode) {
         case 2 -> 1;
         case 3 -> 2;
         case 4 -> 3;
         case 5 -> 4;
         default -> 0;
      } : mode;
      boolean light = SccTheme.isLight();
      return switch (normalized) {
         case 1 -> light ? -12615712 : -13671484;
         case 2 -> light ? -1734102 : -4165604;
         case 3 -> light ? -12605862 : -13728186;
         case 4 -> light ? -3125185 : -5752276;
         default -> 0;
      };
   }

   static int darker(int color, float factor) {
      int red = (int) ((color >> 16 & 0xFF) * factor);
      int green = (int) ((color >> 8 & 0xFF) * factor);
      int blue = (int) ((color & 0xFF) * factor);
      return color & 0xFF000000 | red << 16 | green << 8 | blue;
   }

   @Nullable
   private TextureAtlasSprite faceSprite(Direction side) {
      ProcessingCalculatorBlockEntity be = this.be();
      if (be != null && this.minecraft != null && this.minecraft.level != null && be.hasMachine()) {
         BlockState state = this.minecraft.level.getBlockState(be.machinePos());
         if (state.isAir()) {
            return null;
         }
         if (state != this.spriteState) {
            this.spriteState = state;
            Arrays.fill(this.sprites, null);
            try {
               BakedModel model = this.minecraft.getBlockRenderer().getBlockModel(state);
               RandomSource random = RandomSource.create(42L);
               for (Direction direction : Direction.values()) {
                  List<BakedQuad> quads = model.getQuads(state, direction, random);
                  TextureAtlasSprite sprite = quads.isEmpty() ? null : quads.get(0).getSprite();
                  if (sprite == null) {
                     for (BakedQuad quad : model.getQuads(state, null, random)) {
                        if (quad.getDirection() == direction) {
                           sprite = quad.getSprite();
                           break;
                        }
                     }
                  }
                  this.sprites[direction.ordinal()] = sprite != null ? sprite : model.getParticleIcon();
               }
            } catch (RuntimeException ignored) {
               // A broken machine model only loses the face preview.
            }
         }
         return this.sprites[side.ordinal()];
      }
      return null;
   }

   private void drawSideCell(GuiGraphics graphics, SccButton button, Direction side, int mode,
                             int mouseX, int mouseY) {
      boolean resource = this.resTab != 0;
      int colour = modeColour(mode, resource);
      boolean hovered = button.isOver(mouseX, mouseY);
      boolean automatic = resource && mode == 0;
      TextureAtlasSprite sprite = this.faceSprite(side);
      graphics.fill(button.x, button.y, button.x + button.w, button.y + button.h, SccGui.SLOT_FACE);
      if (sprite != null) {
         graphics.blit(button.x + 2, button.y + 2, 0, button.w - 4, button.h - 4, sprite);
      }

      int border = colour != 0 ? colour : (automatic ? darker(SccGui.ACCENT, 0.8F) : SccGui.BORDER);
      if (colour == 0) {
         graphics.fill(button.x + 2, button.y + 2, button.x + button.w - 2, button.y + button.h - 2,
               automatic ? 1711276032 : -1728053248);
      }

      SccGui.outline(graphics, button.x, button.y, button.w, button.h, border);
      SccGui.outline(graphics, button.x + 1, button.y + 1, button.w - 2, button.h - 2,
            colour != 0 ? darker(colour, 0.75F) : SccGui.BG);
      if (hovered) {
         SccGui.outline(graphics, button.x + 1, button.y + 1, button.w - 2, button.h - 2, -855638017);
      }

      String letter = this.sideLabel(side).substring(0, 1).toUpperCase(Locale.ROOT);
      graphics.drawString(this.font, letter, button.x + 3, button.y + 3,
            colour != 0 ? -1 : SccGui.MUTED, true);
      if (automatic) {
         badge(graphics, button, darker(SccGui.ACCENT, 0.6F));
         graphics.drawString(this.font, "A", button.x + button.w - 8, button.y + button.h - 9, -1, false);
      } else {
         String glyph = this.modeGlyph(mode, resource);
         if (glyph != null && colour != 0) {
            badge(graphics, button, colour);
            SccGui.glyph(graphics, glyph, button.x + button.w - 10, button.y + button.h - 10, 8, 8, -1);
         }
      }
   }

   @Nullable
   private String modeGlyph(int mode, boolean resource) {
      int normalized = resource ? switch (mode) {
         case 2 -> 1;
         case 3 -> 2;
         case 4 -> 3;
         case 5 -> 4;
         default -> 0;
      } : mode;
      return switch (normalized) {
         case 1 -> "flow_in";
         case 2 -> "flow_out";
         case 3 -> "flow_both";
         case 4 -> "flame";
         default -> null;
      };
   }

   private static void badge(GuiGraphics graphics, SccButton button, int color) {
      graphics.fill(button.x + button.w - 11, button.y + button.h - 11,
            button.x + button.w - 1, button.y + button.h - 1, darker(color, 0.55F));
      graphics.fill(button.x + button.w - 10, button.y + button.h - 10,
            button.x + button.w - 1, button.y + button.h - 1, color);
   }

   private void drawLegend(GuiGraphics graphics) {
      List<Integer> modes = new ArrayList<>(5);
      modes.add(1);
      modes.add(2);
      modes.add(3);
      if (this.resTab != 2) {
         modes.add(4);
      }
      boolean resource = this.resTab != 0;
      int count = modes.size() + (resource ? 1 : 0);
      int step = (this.imageWidth - 16) / count;
      int x = this.leftPos + 8;
      int y = this.topPos + LEGEND_Y;
      String[] keys = new String[]{"", "scc.gui.proc.legend.in", "scc.gui.proc.legend.out",
         "scc.gui.proc.legend.both", "scc.gui.proc.legend.fuel"};

      for (int mode : modes) {
         int colour = modeColour(mode, false);
         graphics.fill(x, y + 1, x + 6, y + 7, colour);
         SccGui.fitted(graphics, this.font, Component.translatable(keys[mode]).getString(),
               x + 8, y, step - 10, SccGui.MUTED);
         x += step;
      }

      if (resource) {
         graphics.fill(x, y + 1, x + 6, y + 7, darker(SccGui.ACCENT, 0.6F));
         SccGui.fitted(graphics, this.font, Component.translatable("scc.gui.proc.legend.auto").getString(),
               x + 8, y, step - 10, SccGui.MUTED);
      }
   }

   private static ItemStack machineStack(@Nullable ProcessingCalculatorBlockEntity be) {
      if (be != null && be.hasMachine()) {
         if (be.manualPick()) {
            ItemStack manual = manualStack(be);
            if (!manual.isEmpty()) {
               return manual;
            }
         }
         ResourceLocation id = ResourceLocation.tryParse(be.machineName());
         if (id == null) {
            return ItemStack.EMPTY;
         }
         Block block = BuiltInRegistries.BLOCK.get(id);
         return block.asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(block.asItem());
      }
      return ItemStack.EMPTY;
   }

   /**
    * Label of the manual choice, from the original
    * {@code ProcessorConfigScreen.manualLabel} (ProcessorConfigScreen.java:630-654):
    * the picked item's name, else the recipe type title, else the raw id.
    */
   @Nullable
   private static String manualLabel(@Nullable ProcessingCalculatorBlockEntity be) {
      if (be == null || !be.manualPick()) {
         return null;
      }
      ItemStack stack = manualStack(be);
      if (!stack.isEmpty()) {
         return stack.getHoverName().getString();
      }
      String category = be.manualCategory();
      if (category == null) {
         return be.manualMachine();
      }
      return CATEGORY_TITLES.computeIfAbsent(category, id -> {
         RecipeBook book = AnalysisManager.get().book();
         if (book != null) {
            for (SccRecipe recipe : book.all().values()) {
               if (id.equals(recipe.typeId().toString()) && recipe.typeName() != null && !recipe.typeName().isBlank()) {
                  return recipe.typeName();
               }
            }
         }
         return id;
      });
   }

   /**
    * Item of the manual choice, from the original
    * {@code ProcessorConfigScreen.manualStack} (ProcessorConfigScreen.java:656-665).
    * Picker entries are item ids, so this reads the item registry.
    */
   private static ItemStack manualStack(ProcessingCalculatorBlockEntity be) {
      String machine = be.manualMachine();
      ResourceLocation id = machine == null ? null : ResourceLocation.tryParse(machine);
      if (id == null) {
         return ItemStack.EMPTY;
      }
      Item item = BuiltInRegistries.ITEM.get(id);
      return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
   }

   private int shownMode(@Nullable AdvancedProcessingCalculatorBlockEntity advanced, Direction side) {
      if (advanced == null) {
         return 0;
      }
      if (this.resTab == 0) {
         return advanced.modeOf(side);
      }
      return advanced.resourceMode(this.resTab, side);
   }

   private void cycleSide(Direction side, boolean backwards) {
      if (!this.routing()) {
         return;
      }
      AdvancedProcessingCalculatorBlockEntity advanced = this.advancedBe();
      if (this.resTab == 0) {
         int steps = backwards ? 4 : 1;
         for (int step = 0; step < steps; step++) {
            if (advanced != null) {
               advanced.cycleMode(side);
            }
            this.send(ProcessingCalculatorMenu.ACTION_SIDE_BASE + side.ordinal());
         }
      } else {
         if (advanced != null) {
            advanced.cycleResource(this.resTab, side, backwards);
         }
         this.send((backwards ? ProcessingCalculatorMenu.ACTION_RES_BACK_BASE
               : ProcessingCalculatorMenu.ACTION_RES_BASE) + this.resTab * 6 + side.ordinal());
      }
   }

   private String resModeLabel(int mode) {
      return switch (mode) {
         case 0 -> Component.translatable("scc.gui.sides.res.autoside").getString();
         case 1 -> Component.translatable("scc.gui.sides.off").getString();
         case 2 -> Component.translatable("scc.gui.sides.in").getString();
         case 3 -> Component.translatable("scc.gui.sides.out").getString();
         case 4 -> Component.translatable("scc.gui.sides.both").getString();
         case 5 -> Component.translatable("scc.gui.sides.fuelside").getString();
         default -> Component.translatable("scc.gui.sides.off").getString();
      };
   }

   private String modeLabel(int mode) {
      return switch (mode) {
         case 1 -> Component.translatable("scc.gui.sides.in").getString();
         case 2 -> Component.translatable("scc.gui.sides.out").getString();
         case 3 -> Component.translatable("scc.gui.sides.both").getString();
         case 4 -> Component.translatable("scc.gui.sides.fuelside").getString();
         default -> Component.translatable("scc.gui.sides.off").getString();
      };
   }

   private String sideLabel(Direction side) {
      return Component.translatable("scc.side." + side.getSerializedName()).getString();
   }

   private void send(int id) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
      }
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      this.drawTabs(graphics, mouseX, mouseY, false);
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      this.drawTabs(graphics, mouseX, mouseY, true);
      if (this.tab == TAB_MACHINE) {
         this.stage(graphics, this.be(), this.leftPos + 7, this.topPos + STAGE_Y, this.imageWidth - 14, STAGE_H);
      }

      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + ProcessingCalculatorMenu.INV_Y, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + ProcessingCalculatorMenu.INV_Y + 58, 9, 1);
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      ProcessingCalculatorBlockEntity be = this.be();
      this.drawTabIcons(graphics);
      this.recipeTipSlot = -1;
      this.energyTip = null;
      this.statusTip = null;
      this.stationTip = null;
      this.overMachine = false;
      this.nameX1 = this.nameX0;
      switch (this.tab) {
         case TAB_ROUTING -> this.drawRouting(graphics, be);
         case TAB_SUPPLY -> this.drawSupply(graphics, mouseX, mouseY);
         case TAB_PATTERN -> this.drawPattern(graphics, mouseX, mouseY);
         default -> this.drawMachine(graphics, be, mouseX, mouseY);
      }

      this.syncButtons(be);
      this.syncStation();
      AdvancedProcessingCalculatorBlockEntity advanced =
            be instanceof AdvancedProcessingCalculatorBlockEntity value ? value : null;

      for (SccButton button : this.buttons) {
         int index = this.sideButtons.indexOf(button);
         if (index >= 0) {
            this.drawSideCell(graphics, button, ORDER[index], this.shownMode(advanced, ORDER[index]), mouseX, mouseY);
         } else {
            button.render(graphics, this.font, mouseX, mouseY);
         }
      }

      if (this.batchTyping && this.batchButton != null) {
         SccGui.textField(graphics, this.font, this.batchFresh ? "" : this.batchText,
               this.batchButton.x, this.batchButton.y, this.batchButton.w, this.batchButton.h,
               true, this.batchFresh ? this.batchText : "");
      }

      int hoveredTab = this.tabAt(mouseX, mouseY);
      if (hoveredTab >= 0) {
         SccGui.tooltip(graphics, this.font, this.tabTip(hoveredTab), mouseX, mouseY);
      } else if (!this.batchTyping || this.batchButton == null || !this.batchButton.isOver(mouseX, mouseY)) {
         if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            ItemStack machine = this.overMachine ? machineStack(be) : ItemStack.EMPTY;
            if (!machine.isEmpty()) {
               graphics.renderTooltip(this.font, machine, mouseX, mouseY);
            } else if (this.recipeTipSlot >= 0) {
               SccGui.tooltip(graphics, this.font, this.recipeTip(this.recipeTipSlot), mouseX, mouseY);
            } else if (this.energyTip != null) {
               SccGui.tooltip(graphics, this.font, this.energyTip, mouseX, mouseY);
            } else if (this.stationTip != null) {
               graphics.renderComponentTooltip(this.font, List.of(Component.literal(this.stationTip)), mouseX, mouseY);
            } else if (this.statusTip != null) {
               SccGui.tooltip(graphics, this.font, this.statusTip, mouseX, mouseY);
            } else {
               this.renderTooltip(graphics, mouseX, mouseY);
            }
         }
      }
   }

   private String machineTitle(@Nullable ProcessingCalculatorBlockEntity be, int maxWidth) {
      boolean custom = be instanceof CustomProcessingCalculatorBlockEntity;
      String title = be != null && be.hasMachine()
            ? be.machineName()
            : Component.translatable(custom ? "scc.gui.sides.nomachine.short" : "scc.gui.sides.nomachine").getString();
      if (this.font.width(title) > maxWidth) {
         int colon = title.indexOf(58);
         if (colon > 0) {
            title = title.substring(colon + 1);
         }
      }

      ItemStack stack = machineStack(be);
      if (!stack.isEmpty()) {
         title = stack.getHoverName().getString();
      }

      String manual = manualLabel(be);
      return manual != null ? manual : title;
   }

   private void drawMachine(GuiGraphics graphics, @Nullable ProcessingCalculatorBlockEntity be,
                            int mouseX, int mouseY) {
      int textWidth = 92;
      String title = this.machineTitle(be, textWidth);
      ItemStack machine = machineStack(be);
      SccGui.slot(graphics, this.leftPos + MACH_X, this.topPos + MACH_Y);
      if (!machine.isEmpty()) {
         graphics.renderItem(machine, this.leftPos + MACH_X + 1, this.topPos + MACH_Y + 1);
      }

      String shown = this.font.plainSubstrByWidth(title, textWidth);
      int colour = be == null || !be.hasInventory() ? SccGui.BAD : SccGui.GOOD;
      int titleX = this.leftPos + MACH_X + 26;
      graphics.drawString(this.font, shown, titleX, this.topPos + STAGE_Y + 4, colour, false);

      if (be != null && be.hasMachine()) {
         boolean awaiting = this.menu.awaiting();
         String status = Component.translatable(awaiting
               ? "scc.gui.sides.waiting"
               : (!be.hasInventory() ? "scc.gui.proc.status.noaccess" : "scc.gui.proc.status.ready")).getString();
         SccGui.clipped(graphics, this.font, status, titleX, this.topPos + STAGE_Y + 14, textWidth,
               awaiting ? SccGui.WARN : -6310968);
      }

      this.nameX0 = titleX;
      this.nameX1 = this.nameX0 + Math.min(textWidth, this.font.width(shown));
      this.nameY0 = this.topPos + STAGE_Y + 3;
      this.overMachine = this.overMachine(mouseX, mouseY);
      if (be != null && be.hasMachine() && this.stationRowY <= 0) {
         String batch = "x" + be.batchMultiplier();
         graphics.drawString(this.font, batch, titleX, this.topPos + STAGE_Y + 40, -6310968, false);
      }
      if (mouseX >= this.nameX0 && mouseX < this.nameX1
            && mouseY >= this.nameY0 && mouseY < this.nameY0 + 10) {
         graphics.fill(this.nameX0, this.nameY0 + 10, this.nameX1, this.nameY0 + 11, colour);
      }

      if (this.batchRowY > 0) {
         SccGui.fitted(graphics, this.font, Component.translatable("scc.gui.sides.batch").getString(),
               this.leftPos + 8, this.topPos + this.batchRowY + 3, 40, SccGui.MUTED);
         SccGui.fitted(graphics, this.font, Component.translatable("scc.gui.sides.priority").getString(),
               this.leftPos + 86, this.topPos + this.batchRowY + 3, 54, SccGui.MUTED);
      }

      if (be != null && this.modulesRowY > 0) {
         this.drawModules(graphics, be);
      }

      if (this.stationRowY > 0) {
         this.drawStation(graphics, mouseX, mouseY);
      }

      this.drawLiveStatus(graphics, be, mouseX, mouseY);
   }

   private void drawRouting(GuiGraphics graphics, @Nullable ProcessingCalculatorBlockEntity be) {
      String title = this.machineTitle(be, 140);
      SccGui.clipped(graphics, this.font,
            Component.translatable("scc.gui.proc.sides.title", title).getString(),
            this.leftPos + 8, this.topPos + 19, this.imageWidth - 16, SccGui.TEXT);
      this.drawLegend(graphics);
   }

   private void drawSupply(GuiGraphics graphics, int mouseX, int mouseY) {
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.proc.tab.supply").getString(),
            this.leftPos + 8, this.topPos + 19, this.imageWidth - 16, SccGui.TEXT);
      SccGui.slot(graphics, this.leftPos + 8, this.topPos + this.fuelRowY - 2);
      ItemStack fuel = this.menu.fuelStack();
      if (!fuel.isEmpty()) {
         graphics.renderItem(fuel, this.leftPos + 9, this.topPos + this.fuelRowY - 1);
      }

      String keepText = String.valueOf(this.menu.fuelKeep());
      graphics.drawString(this.font, keepText,
            this.leftPos + 142 - this.font.width(keepText) / 2, this.topPos + this.fuelRowY + 3,
            fuel.isEmpty() ? SccGui.MUTED : SccGui.ACCENT, false);
      String keepLine = fuel.isEmpty()
            ? Component.translatable("scc.gui.proc.supply.nofuel").getString()
            : Component.translatable("scc.gui.proc.supply.keep", this.menu.fuelKeep()).getString();
      SccGui.clipped(graphics, this.font, keepLine, this.leftPos + 30, this.topPos + this.fuelRowY + 17,
            this.imageWidth - 38, SccGui.MUTED);

      int barX = this.leftPos + 88;
      int barY = this.topPos + 67;
      int barW = this.imageWidth - 96;
      long stored = this.menu.energy();
      long capacity = this.menu.capacity();
      if (capacity > 0) {
         SccGui.inset(graphics, barX, barY, barW, 6);
         int fill = (int) Math.round((barW - 2) * Math.min(1.0, (double) stored / capacity));
         if (fill > 0) {
            graphics.fill(barX + 1, barY + 1, barX + 1 + fill, barY + 5, SccGui.MUTED);
         }
         if (mouseX >= barX && mouseX < barX + barW && mouseY >= barY - 4 && mouseY < barY + 10) {
            this.energyTip = List.of(Component.translatable("scc.gui.proc.supply.fe.level",
                  SccGui.num(stored), SccGui.num(capacity)));
         }
      } else {
         SccGui.clipped(graphics, this.font,
               Component.translatable("scc.gui.proc.supply.fe.none").getString(),
               barX, this.topPos + 66, barW, SccGui.MUTED);
      }

      SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.proc.supply.hint"),
            this.leftPos + 8, this.topPos + 88, this.imageWidth - 16, 3, SccGui.MUTED);
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.batchButton != null && this.batchButton.isOver(mouseX, mouseY) && scrollY != 0.0) {
         this.commitBatch();
         ProcessingCalculatorBlockEntity be = this.be();
         int current = be == null ? 1 : be.batchMultiplier();
         int step = hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
         this.setBatch(current + (scrollY > 0.0 ? step : -step));
         return true;
      }
      if (this.tab == TAB_PATTERN && scrollY != 0.0) {
         int before = this.listScroll;
         this.listScroll = Math.max(0, this.listScroll + (scrollY > 0.0 ? -1 : 1));
         this.rebuild();
         if (this.listScroll != before) {
            return true;
         }
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   private void focusBatch() {
      ProcessingCalculatorBlockEntity be = this.be();
      this.batchTyping = true;
      this.batchText = String.valueOf(be == null ? 1 : be.batchMultiplier());
      this.batchFresh = true;
   }

   private void commitBatch() {
      if (!this.batchTyping) {
         return;
      }
      String text = this.batchText.trim();
      boolean fresh = this.batchFresh;
      this.batchTyping = false;
      this.batchText = "";
      if (!fresh && !text.isEmpty()) {
         long value = AmountMath.eval(text);
         if (value != Long.MIN_VALUE && value > 0L) {
            this.setBatch((int) Math.min(4096L, value));
         }
      }
   }

   private void setBatch(int value) {
      int bounded = Math.max(1, Math.min(4096, value));
      ProcessingCalculatorBlockEntity be = this.be();
      if (be != null && be.batchMultiplier() == bounded) {
         return;
      }
      this.send(ProcessingCalculatorMenu.ACTION_BATCH_SET + bounded);
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (!this.batchTyping || this.batchButton != null && this.batchButton.isOver(mouseX, mouseY) && button == 0) {
         if (this.batchTyping) {
            return true;
         }
      } else {
         this.commitBatch();
      }

      int clickedTab = this.tabAt(mouseX, mouseY);
      if (clickedTab >= 0) {
         if (button == 0 && clickedTab != this.tab) {
            SccButton.clickSound();
            this.selectTab(clickedTab);
         }
         return true;
      }

      if (button == 1 && this.batchButton != null && this.batchButton.isOver(mouseX, mouseY)) {
         ProcessingCalculatorBlockEntity be = this.be();
         int current = be == null ? 1 : be.batchMultiplier();
         this.setBatch(current <= 1 ? 4096 : current / 2);
         return true;
      }

      if (button == 1 && this.timeoutButton != null && this.timeoutButton.isOver(mouseX, mouseY)) {
         this.stepTimeout(true);
         return true;
      }

      if (button == 1 && this.prioButton != null && this.prioButton.isOver(mouseX, mouseY)) {
         this.send(ProcessingCalculatorMenu.ACTION_PRIO_MINUS + prioStep());
         return true;
      }

      if (this.stationRowY > 0) {
         for (int index = 0; index < (this.anvilStation() ? 2 : 1); index++) {
            int slotX = this.leftPos + 8;
            int slotY = this.stationSlotY(index);
            if (mouseX >= slotX && mouseX < slotX + 18 && mouseY >= slotY && mouseY < slotY + 18) {
               if (button == 1) {
                  this.setStation(index, null);
               } else {
                  this.pickStation(index);
               }
               return true;
            }
         }
      }

      if (this.fuelRowY > 0) {
         int fuelX = this.leftPos + 8;
         int fuelY = this.topPos + this.fuelRowY - 2;
         if (mouseX >= fuelX && mouseX < fuelX + 18 && mouseY >= fuelY && mouseY < fuelY + 18) {
            if (button == 1) {
               this.send(ProcessingCalculatorMenu.ACTION_FUEL_ITEM);
            } else {
               this.pickFuel();
            }
            return true;
         }
      }

      if (button == 1) {
         for (int index = 0; index < this.sideButtons.size() && index < ORDER.length; index++) {
            if (this.sideButtons.get(index).isOver(mouseX, mouseY)) {
               SccButton.clickSound();
               this.cycleSide(ORDER[index], true);
               return true;
            }
         }
      }

      for (SccButton button2 : this.buttons) {
         if (button2.click(mouseX, mouseY)) {
            return true;
         }
      }

      if (button == 0 && this.tab == TAB_PATTERN) {
         for (int row = 0; row < this.rowSlots.size(); row++) {
            int y = this.topPos + LIST_Y + row * ROW_H;
            if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 128
                  && mouseY >= y && mouseY < y + 18) {
               SccButton.clickSound();
               this.openEditor(this.rowSlots.get(row));
               return true;
            }
         }
      }

      if (button == 1 && this.tab == TAB_MACHINE && this.overMachine(mouseX, mouseY)) {
         SccButton.clickSound();
         this.openMachinePicker();
         return true;
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   private boolean overMachine(double mouseX, double mouseY) {
      if (mouseX >= this.nameX0 && mouseX < this.nameX1
            && mouseY >= this.nameY0 && mouseY < this.nameY0 + 10) {
         return true;
      }
      int x = this.leftPos + MACH_X;
      int y = this.topPos + MACH_Y;
      return mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
   }

   private static List<ItemStack> inputsOf(@Nullable StackKey key) {
      return key == null ? List.of() : INPUTS.computeIfAbsent(key, value -> {
         List<ItemStack> inputs = new ArrayList<>(3);
         RecipeBook book = AnalysisManager.get().book();
         if (book == null) {
            return inputs;
         }
         List<SccRecipe> recipes = book.recipesFor(value);
         if (recipes.isEmpty()) {
            return inputs;
         }
         for (SccRecipe.Input input : recipes.get(0).inputs()) {
            if (!input.options().isEmpty()) {
               inputs.add(input.options().get(0).display());
               if (inputs.size() >= 3) {
                  break;
               }
            }
         }
         return inputs;
      });
   }

   @Override
   protected int frameRgb() {
      ProcessingCalculatorBlockEntity be = this.be();
      return be == null ? super.frameRgb() : tierRgb(be.tierFromBlock());
   }

   @Override
   protected String frameBadge() {
      ProcessingCalculatorBlockEntity be = this.be();
      return be == null ? null : tierName(be.tierFromBlock());
   }

   private void stage(GuiGraphics graphics, @Nullable ProcessingCalculatorBlockEntity be,
                      int x, int y, int width, int height) {
      int colour = this.frameRgb();
      StarFx.stage(graphics, x, y, width, height, colour, this.menu.pos().asLong() * 13L);
      float time = StarFx.time();
      boolean live = this.menu.awaiting();
      boolean active = live || this.menu.progress() > 0 || be != null && be.progressPercent() > 0;
      int centreX = this.leftPos + MACH_X + 9;
      int centreY = this.topPos + MACH_Y + 9;
      int period = be == null ? 40 : Math.max(10, be.tierFromBlock().ticksPerOperation);
      float phase = time % period / period;
      StarFx.glow(graphics, centreX, centreY, 20, live ? colour : 6122890,
            live ? 0.8F + 0.2F * (float) Math.sin(time * 0.2F) : 0.35F);
      StarFx.disc(graphics, centreX, centreY, 15, -1072687582);
      if (active) {
         StarFx.ring(graphics, centreX, centreY, 15, StarFx.argb(colour, 0.35F));
         int progress = be == null ? this.menu.progress() : be.progressPercent();
         StarFx.arc(graphics, centreX, centreY, 15, 0.0F,
               Math.max(0.02F, progress / 100.0F), colour, 1.0F);
      } else {
         for (int angle = 0; angle < 360; angle += 6) {
            if (angle / 6 % 2 == 0) {
               int px = centreX + Math.round(15 * (float) Math.cos(Math.toRadians(angle)));
               int py = centreY + Math.round(15 * (float) Math.sin(Math.toRadians(angle)));
               StarFx.px(graphics, px, py, StarFx.argb(9082280, 0.55F));
            }
         }
      }

      int cornerRadius = 12;
      int cornerColour = StarFx.argb(live ? 16777215 : colour, live ? 0.75F : 0.45F);
      StarFx.corners(graphics, centreX - cornerRadius, centreY - cornerRadius,
            cornerRadius * 2, cornerRadius * 2, 4, cornerColour);
      int orbX = x + width - 12;
      int orbY = y + height - 17;
      float glow = live ? 0.7F + 0.3F * (float) Math.sin(time * 0.18F) : 0.3F;
      StarFx.glow(graphics, orbX, orbY, 10, colour, glow);
      StarFx.ring(graphics, orbX, orbY, 7, StarFx.argb(colour, 0.4F));
      StarFx.disc(graphics, orbX, orbY, 3, StarFx.argb(colour, 0.5F + 0.3F * glow));
      StarFx.disc(graphics, orbX, orbY, 1, StarFx.argb(16777215, 0.8F));

      int lineFrom = centreX + 17;
      int lineTo = orbX - 9;
      int lineTop = orbY - 5;
      int lineBottom = orbY + 6;
      graphics.fill(lineFrom, lineTop, lineTo, lineTop + 1, StarFx.argb(colour, live ? 0.45F : 0.15F));
      graphics.fill(lineFrom, lineBottom, lineTo, lineBottom + 1, StarFx.argb(8116367, live ? 0.45F : 0.12F));

      StackKey output = be == null ? null : be.expectedOutputKey();
      List<ItemStack> inputs = inputsOf(output);
      for (int dot = 0; dot < 3; dot++) {
         float position = (phase + dot / 3.0F) % 1.0F;
         int dotX = lineTo - Math.round((lineTo - lineFrom) * position);
         float alpha = position < 0.1F ? position / 0.1F : (position > 0.9F ? (1.0F - position) / 0.1F : 1.0F);
         if (inputs.isEmpty()) {
            StarFx.disc(graphics, dotX, lineTop, 1,
                  StarFx.argb(StarFx.blend(0xFF000000 | colour, -1, 0.5F) & 16777215, alpha));
         } else {
            ItemStack input = inputs.get((Math.round(time / period) + dot) % inputs.size());
            StarFx.itemAt(graphics, input, dotX - 5, lineTop - 5, 0.625F);
            StarFx.flat(graphics);
         }
      }

      ItemStack outputStack = output == null ? ItemStack.EMPTY : output.display();
      int headX = lineFrom + Math.round((lineTo - lineFrom) * phase);
      for (int tail = 1; tail <= 8; tail++) {
         int tailX = headX - tail * 2;
         if (tailX >= lineFrom) {
            graphics.fill(tailX, lineBottom, tailX + 2, lineBottom + 1,
                  StarFx.argb(8116367, 0.5F * (1.0F - tail / 8.0F)));
         }
      }
      if (outputStack.isEmpty()) {
         StarFx.disc(graphics, headX, lineBottom, 2, -4656956);
      } else {
         StarFx.itemAt(graphics, outputStack, headX - 5, lineBottom - 5, 0.625F);
         StarFx.flat(graphics);
      }
   }

   private static List<Component> lockTip(ProcessingCalculatorBlockEntity.LockMode mode) {
      List<Component> lines = new ArrayList<>(7);
      lines.add(Component.translatable("scc.gui.sides.lock").withStyle(ChatFormatting.WHITE));
      for (ProcessingCalculatorBlockEntity.LockMode value : ProcessingCalculatorBlockEntity.LockMode.values()) {
         boolean selected = value == mode;
         lines.add(Component.literal(selected ? "\u25B6 " : "\u2022 ")
               .append(Component.translatable("scc.gui.sides.lock.mode." + value.id()))
               .withStyle(selected ? ChatFormatting.GOLD : ChatFormatting.GRAY));
      }
      lines.add(Component.translatable("scc.gui.sides.lock.click").withStyle(ChatFormatting.DARK_GRAY));
      return lines;
   }

   private void drawLiveStatus(GuiGraphics graphics, @Nullable ProcessingCalculatorBlockEntity be,
                               int mouseX, int mouseY) {
      // The original hides the live row while a table station is configured
      // (ProcessorConfigScreen.java:2786); the station status takes its place.
      if (be == null || this.stationRowY > 0) {
         return;
      }
      int y = this.topPos + this.statusY();
      int x = this.leftPos + 8;
      int width = this.imageWidth - 16;
      graphics.fill(x, y - 3, x + width, y - 2, SccGui.HEADER_LINE);
      String head = Component.translatable("scc.gui.proc.live").getString() + " ";
      int headWidth = this.font.width(head);
      graphics.drawString(this.font, head, x, y, SccGui.MUTED, false);
      boolean awaiting = this.menu.awaiting();
      String text;
      int colour;
      if (awaiting) {
         text = Component.translatable("scc.gui.sides.waiting").getString();
         colour = SccGui.WARN;
      } else if (be.expectedUnits() > 0L) {
         text = be.progressPercent() + "% (" + SccGui.num(be.gotUnits()) + "/" + SccGui.num(be.expectedUnits()) + ")";
         colour = SccGui.TEXT;
      } else {
         text = Component.translatable("scc.gui.sides.lock.mode." + be.lockMode().id()).getString();
         colour = SccGui.MUTED;
      }
      SccGui.clipped(graphics, this.font, text, x + headWidth, y, width - headWidth, colour);
      Component held = Component.translatable("scc.gui.sides.lock." + be.lockMode().id());
      SccGui.wrapped(graphics, this.font, held, x, y + 10, width, 2, SccGui.MUTED);
      if (mouseX >= x && mouseX < x + width && mouseY >= y - 1 && mouseY < y + 29) {
         List<Component> tip = new ArrayList<>(4);
         tip.add(Component.literal(text).withStyle(ChatFormatting.WHITE));
         tip.add(held.copy().withStyle(ChatFormatting.GRAY));
         tip.add(Component.translatable("scc.gui.proc.live.tip").withStyle(ChatFormatting.DARK_GRAY));
         this.statusTip = tip;
      }
   }

   private int statusY() {
      return ProcessingCalculatorMenu.INV_Y - 11 - 32;
   }

   private static String lockLabel(@Nullable ProcessingCalculatorBlockEntity be) {
      String id = be == null ? "off" : be.lockMode().id();
      return Component.translatable("scc.gui.sides.lock." + id).getString();
   }

   private void buildMachine(@Nullable ProcessingCalculatorBlockEntity be) {
      this.detectButton = SccSettings.action(
            new SccButton(Component.translatable("scc.gui.sides.detect").getString(), () -> {
               this.send(ProcessingCalculatorMenu.ACTION_DETECT);
               this.rebuild();
            }), "search", Component.translatable("scc.gui.sides.detect"),
            Component.translatable("scc.gui.sides.detect.tip"))
         .bounds(this.leftPos + 152, this.topPos + 19, 16, 16);
      this.buttons.add(this.detectButton);

      this.manualButton = SccSettings.action(
            new SccButton(Component.translatable("scc.gui.machine.manual").getString(), this::openMachinePicker),
            "rename",
            Component.translatable("scc.gui.machine.manual"),
            Component.translatable("scc.gui.machine.manual.tip"))
         .bounds(this.leftPos + 134, this.topPos + 19, 16, 16);
      this.manualButton.selected = be != null && be.manualPick();
      this.buttons.add(this.manualButton);

      int x = this.leftPos + 8;
      int y = this.topPos + 70;
      this.pullButton = new SccButton(Component.translatable("scc.gui.sides.autopull").getString(), () -> {
         this.send(ProcessingCalculatorMenu.ACTION_AUTOPULL);
         this.rebuild();
      }).bounds(x, y, 16, 16);
      this.buttons.add(this.pullButton);
      this.drainButton = new SccButton(Component.translatable("scc.gui.sides.autodrain").getString(), () -> {
         this.send(ProcessingCalculatorMenu.ACTION_AUTODRAIN);
         this.rebuild();
      }).bounds(x + 18, y, 16, 16);
      this.buttons.add(this.drainButton);
      this.lockButton = new SccButton(lockLabel(be), () -> {
         this.send(ProcessingCalculatorMenu.ACTION_LOCK);
         this.rebuild();
      }).bounds(x + 36, y, 16, 16);
      this.buttons.add(this.lockButton);
      this.timeoutButton = new SccButton(Component.translatable("scc.gui.sides.timeout").getString(),
            () -> this.stepTimeout(false)).bounds(x + 72, y, 16, 16);
      this.buttons.add(this.timeoutButton);
      this.reverseButton = new SccButton(Component.translatable("scc.gui.sides.reverse").getString(), () -> {
         this.send(ProcessingCalculatorMenu.ACTION_REVERSE);
         this.rebuild();
      }).bounds(x + 90, y, 16, 16);
      this.buttons.add(this.reverseButton);
      // Time Dilation is omitted: the block entity has no dilation field
      // (ProcessingCalculatorBlockEntity.java:79-90).

      boolean station = be != null && be.isStation();
      int row = 90;
      if (!station) {
         this.batchRowY = row;
         SccButton batch = new SccButton(batchLabel(be == null ? 1 : be.batchMultiplier()), () -> {
            if (!hasShiftDown()) {
               this.focusBatch();
            } else {
               this.send(ProcessingCalculatorMenu.ACTION_BATCH);
               this.rebuild();
            }
         }).bounds(this.leftPos + 50, this.topPos + row, 32, 14)
            .tooltip(Component.translatable("scc.gui.sides.batch.tip").getString());
         this.buttons.add(batch);
         this.batchButton = batch;
         SccButton priority = new SccButton(prioLabel(be == null ? 0 : be.priority()), () -> {
            this.send(ProcessingCalculatorMenu.ACTION_PRIO_PLUS + prioStep());
         }).bounds(this.leftPos + 142, this.topPos + row, 26, 14)
            .tooltip(Component.translatable("scc.gui.sides.priority.tip").getString());
         this.buttons.add(priority);
         this.prioButton = priority;
         row += 20;
      }

      if (this.showsModules()) {
         this.modulesRowY = row;
         row += 20;
      }

      if (station) {
         this.buildStation(row);
      }
      // Villager trade rows are omitted: the block entity has no trade text or
      // chosen slot (ProcessingCalculatorBlockEntity.java:79-90).
   }

   private void buildStation(int row) {
      this.stationRowY = row;
      boolean anvil = this.anvilStation();
      this.stationItemButton = new SccButton(
            Component.translatable(anvil ? "scc.gui.station.anvil.item" : "scc.gui.station.enchant.item").getString(),
            () -> this.pickStation(0))
         .bounds(this.leftPos + 30, this.topPos + row, 82, 14)
         .tooltip(Component.translatable(anvil ? "scc.gui.station.anvil.item.tip" : "scc.gui.station.enchant.item.tip").getString());
      this.buttons.add(this.stationItemButton);
      MutableComponent tip = Component.translatable(anvil ? "scc.gui.station.anvil.levels.tip" : "scc.gui.station.enchant.keep.tip");
      MutableComponent label = Component.translatable(anvil ? "scc.gui.station.anvil.levels" : "scc.gui.station.enchant.keep");
      this.buttons.add(
         SccSettings.action(new SccButton("-", () -> this.send(ProcessingCalculatorMenu.ACTION_STATION_MINUS + fuelStep())),
               "minus", label, tip)
            .bounds(this.leftPos + COL_X, this.topPos + row, 14, 14));
      this.buttons.add(
         SccSettings.action(new SccButton("+", () -> this.send(ProcessingCalculatorMenu.ACTION_STATION_PLUS + fuelStep())),
               "plus", label, tip)
            .bounds(this.leftPos + 154, this.topPos + row, 14, 14));
      this.stationExtraButton = null;
      this.stationSlotButton = null;
      if (anvil) {
         this.stationExtraButton = new SccButton(Component.translatable("scc.gui.station.anvil.extra").getString(),
               () -> this.pickStation(1))
            .bounds(this.leftPos + 30, this.topPos + row + 20, 82, 14)
            .tooltip(Component.translatable("scc.gui.station.anvil.extra.tip").getString());
         this.buttons.add(this.stationExtraButton);
      } else {
         this.stationSlotButton = new SccButton(this.slotLabel(), () -> {
            TableStation station = this.station();
            if (station != null) {
               station.setLocal(station.item(), station.extra(), station.keep(), station.maxLevels(),
                     (station.slotMode() + 1) % 4);
            }
            this.send(ProcessingCalculatorMenu.ACTION_STATION_SLOT);
         }).bounds(this.leftPos + 70, this.topPos + row + 20, 42, 14)
            .tooltip(Component.translatable("scc.gui.station.enchant.slot.tip").getString());
         this.buttons.add(this.stationSlotButton);
      }
   }

   @Nullable
   private TableStation station() {
      ProcessingCalculatorBlockEntity be = this.be();
      return be == null ? null : be.tableStation();
   }

   private boolean anvilStation() {
      TableStation station = this.station();
      return station != null && station.kind() == TableStation.ANVIL;
   }

   private String slotLabel() {
      TableStation station = this.station();
      int mode = station == null ? 0 : station.slotMode();
      return mode == 0 ? Component.translatable("scc.gui.station.enchant.slot.best").getString() : String.valueOf(mode);
   }

   private void pickStation(int slot) {
      if (this.minecraft == null) {
         return;
      }
      if (hasShiftDown()) {
         this.setStation(slot, null);
         return;
      }
      ItemStack carried = this.menu.getCarried();
      if (!carried.isEmpty()) {
         this.setStation(slot, StackKey.of(carried));
      } else {
         this.minecraft.setScreen(new ItemPickerScreen(this, key -> this.setStation(slot, key)));
      }
   }

   private void setStation(int slot, @Nullable StackKey key) {
      TableStation station = this.station();
      if (station != null) {
         station.setLocal(
            slot == 0 ? (key == null ? null : StackKey.of(key.item())) : station.item(),
            slot == 1 ? key : station.extra(),
            station.keep(),
            station.maxLevels(),
            station.slotMode());
      }
      this.send(ProcessingCalculatorMenu.ACTION_STATION_ITEM_BASE + (slot << 16)
            + (key == null ? 0 : BuiltInRegistries.ITEM.getId(key.item()) + 1));
   }

   private int stationSlotY(int index) {
      return this.topPos + this.stationRowY - 2 + index * 20;
   }

   private void drawStation(GuiGraphics graphics, int mouseX, int mouseY) {
      TableStation station = this.station();
      boolean anvil = this.anvilStation();
      for (int index = 0; index < (anvil ? 2 : 1); index++) {
         int y = this.stationSlotY(index);
         SccGui.slot(graphics, this.leftPos + 8, y);
         StackKey key = station == null ? null : (index == 0 ? station.item() : station.extra());
         if (key != null) {
            graphics.renderItem(key.display(), this.leftPos + 9, y + 1);
         }
      }

      int amount = station == null ? 0 : (anvil ? station.maxLevels() : station.keep());
      String text = String.valueOf(amount);
      graphics.drawString(this.font, text,
            this.leftPos + 142 - this.font.width(text) / 2,
            this.topPos + this.stationRowY + 3,
            station != null && station.item() != null ? SccGui.ACCENT : SccGui.MUTED, false);
      if (!anvil) {
         SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.station.enchant.slot").getString(),
               this.leftPos + 30, this.topPos + this.stationRowY + 23, 38, SccGui.MUTED);
      }

      if (mouseX >= this.leftPos + 130 && mouseX < this.leftPos + 154
            && mouseY >= this.topPos + this.stationRowY && mouseY < this.topPos + this.stationRowY + 14) {
         this.stationTip = Component.translatable(anvil
               ? "scc.gui.station.anvil.levels.tip" : "scc.gui.station.enchant.keep.tip").getString();
      }

      if (station != null) {
         String status = station.status().getString();
         int colour = switch (station.statusLevel()) {
            case 1 -> SccGui.GOOD;
            case 2 -> SccGui.WARN;
            default -> SccGui.MUTED;
         };
         int statusY = this.topPos + this.stationRowY + 40;
         int width = this.imageWidth - 16;
         List<FormattedCharSequence> lines = this.font.split(station.status(), width);
         for (int index = 0; index < Math.min(2, lines.size()); index++) {
            graphics.drawString(this.font, lines.get(index), this.leftPos + 8, statusY + index * 10, colour, false);
         }
         if (lines.size() > 2 && mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 8 + width
               && mouseY >= statusY - 1 && mouseY < statusY + 20) {
            this.stationTip = status;
         }
      }
   }

   private void syncStation() {
      TableStation station = this.station();
      if (this.stationItemButton != null) {
         StackKey key = station == null ? null : station.item();
         this.stationItemButton.label = key == null
               ? Component.translatable(this.anvilStation()
                     ? "scc.gui.station.anvil.item" : "scc.gui.station.enchant.item").getString()
               : RecipeUtil.nameOf(key);
         this.stationItemButton.dim = key == null;
      }
      if (this.stationExtraButton != null) {
         StackKey key = station == null ? null : station.extra();
         this.stationExtraButton.label = key == null
               ? Component.translatable("scc.gui.station.anvil.extra").getString() : extraName(key);
         this.stationExtraButton.dim = key == null;
      }
      if (this.stationSlotButton != null) {
         this.stationSlotButton.label = this.slotLabel();
         this.stationSlotButton.selected = station != null && station.slotMode() != 0;
      }
   }

   private static String extraName(StackKey key) {
      ItemStack stack = key.display();
      ItemEnchantments stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
      if (stored != null && !stored.isEmpty()) {
         StringBuilder text = new StringBuilder();
         for (Object2IntMap.Entry<Holder<Enchantment>> entry : stored.entrySet()) {
            if (text.length() > 0) {
               text.append(", ");
            }
            text.append(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getString());
         }
         return text.toString();
      }
      return stack.getHoverName().getString();
   }
}
