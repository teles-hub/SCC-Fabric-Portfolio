package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.ProcessingCalculatorRegistry;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.payload.MachinePickPayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Manual machine picker for a Processing Calculator, ported from SCC 1.6.5.
 *
 * <p>Preserved: the catalogue built from the analysis recipe book (machine
 * blocks and recipe types without a block), tier-variant hiding, search
 * matching, keyboard focus and the scroll window. Fabric adaptations:</p>
 * <ul>
 *   <li>{@code SccRegistry.PROCESSING_CALCULATORS} is
 *       {@link ProcessingCalculatorRegistry#PROCESSING}.</li>
 *   <li>{@code PacketDistributor.sendToServer} is
 *       {@link PlatformNetworkClient#sendToServer} with the port's
 *       {@link MachinePickPayload}.</li>
 * </ul>
 */
public class MachinePickerScreen extends SccPanelScreen {
   private static final String[] TIERS = new String[]{"basic_", "advanced_", "elite_", "ultimate_"};
   private static final int ROW = 22;
   private static final int TOP_PAD = 36;
   private static final int BOTTOM_PAD = 26;
   @Nullable
   private final Screen parent;
   private final BlockPos pos;
   private final int side;
   @Nullable
   private final String currentMachine;
   @Nullable
   private final String currentCategory;
   private final List<Entry> all = new ArrayList<>();
   private final List<Entry> shown = new ArrayList<>();
   private final List<SccButton> buttons = new ArrayList<>();
   private SearchBox search;
   private String query = "";
   private int scroll;
   private int hidden;
   private boolean scrolledToCurrent;

   public MachinePickerScreen(@Nullable Screen parent, BlockPos pos, int side,
                              @Nullable String currentMachine, @Nullable String currentCategory) {
      super(Component.translatable("scc.gui.machine.title"));
      this.parent = parent;
      this.pos = pos;
      this.side = side;
      this.currentMachine = currentMachine;
      this.currentCategory = currentCategory;
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 320);
      this.panelH = Math.min(this.height - 20, 240);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      if (this.all.isEmpty()) {
         this.collect();
      }

      this.filter(this.query);
      if (!this.scrolledToCurrent) {
         this.scrolledToCurrent = true;

         for (int index = 0; index < this.shown.size(); index++) {
            if (this.isCurrent(this.shown.get(index))) {
               this.scroll = Math.max(0, Math.min(this.maxScroll(), index - 1));
               break;
            }
         }
      }

      this.search = new SearchBox(this.font, this.left + 9, this.top + 22, this.panelW - 18, 11,
              Component.translatable("scc.gui.machine.search"));
      this.search.setMaxLength(64);
      this.search.setValue(this.query);
      this.search.history();
      this.search.setResponder(value -> {
         this.query = value;
         this.scroll = 0;
         this.filter(value);
      });
      this.addWidget(this.search);
      this.setInitialFocus(this.search);
      this.buttons.clear();
      this.buttons.add(
              new SccButton(Component.translatable("scc.gui.machine.auto").getString(), () -> this.pick(null))
                      .bounds(this.left + 6, this.top + this.panelH - 20, 80, 15)
                      .tooltip(Component.translatable("scc.gui.machine.auto.tip").getString()));
      this.buttons.add(
              new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
                      .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15));
   }

   private void collect() {
      this.all.clear();
      RecipeBook book = AnalysisManager.get().book();
      if (book == null) {
         return;
      }

      LinkedHashMap<String, String> typeNames = new LinkedHashMap<>();
      LinkedHashMap<String, Integer> typeCounts = new LinkedHashMap<>();

      for (SccRecipe recipe : book.all().values()) {
         String type = recipe.typeId().toString();
         if (recipe.typeName() != null && !recipe.typeName().isBlank()) {
            typeNames.putIfAbsent(type, recipe.typeName());
         }

         typeCounts.merge(type, 1, Integer::sum);
      }

      LinkedHashMap<String, TreeSet<String>> catalystsByItem = new LinkedHashMap<>();

      for (Map.Entry<String, Set<String>> catalyst : book.catalysts().entrySet()) {
         for (String type : catalyst.getValue()) {
            catalystsByItem.computeIfAbsent(type, ignored -> new TreeSet<>()).add(catalyst.getKey());
         }
      }

      Set<String> tierVariants = tierVariants(book);

      for (Map.Entry<String, TreeSet<String>> catalyst : catalystsByItem.entrySet()) {
         ResourceLocation id = ResourceLocation.tryParse(catalyst.getKey());
         if (id == null) {
            continue;
         }

         Item item = BuiltInRegistries.ITEM.get(id);
         ItemStack icon = item != null && item != Items.AIR ? new ItemStack(item) : ItemStack.EMPTY;
         String name = icon.isEmpty() ? catalyst.getKey() : icon.getHoverName().getString();
         ArrayList<String> categories = new ArrayList<>();

         for (String type : catalyst.getValue()) {
            categories.add(typeNames.getOrDefault(type, type));
         }

         String joined = String.join(", ", categories);
         String category = catalyst.getValue().iterator().next();
         this.all.add(new Entry(icon, name, catalyst.getKey(), category, joined,
                 (name + " " + catalyst.getKey() + " " + joined + " "
                         + String.join(" ", catalyst.getValue())).toLowerCase(Locale.ROOT),
                 tierVariants.contains(catalyst.getKey())));
      }

      ItemStack calculatorIcon = new ItemStack(ProcessingCalculatorRegistry.PROCESSING.get(SccTier.BASIC).get());

      for (Map.Entry<String, Integer> entry : typeCounts.entrySet()) {
         String type = entry.getKey();
         if (book.catalystsOf(type).isEmpty() && !type.startsWith("minecraft:crafting") && !type.startsWith("scc:")) {
            String name = typeNames.getOrDefault(type, type);
            String detail = Component.translatable("scc.gui.machine.noblock", entry.getValue()).getString();
            this.all.add(new Entry(calculatorIcon, name, "", type, detail + " - " + type,
                    (name + " " + type).toLowerCase(Locale.ROOT), false));
         }
      }

      this.all.sort((left, right) -> left.name().compareToIgnoreCase(right.name()));
   }

   private static Set<String> tierVariants(RecipeBook book) {
      HashSet<String> variants = new HashSet<>();
      HashSet<String> plain = new HashSet<>();

      for (Map.Entry<String, Set<String>> catalyst : book.catalysts().entrySet()) {
         LinkedHashMap<String, List<String>> byNamespace = new LinkedHashMap<>();
         LinkedHashMap<String, HashSet<String>> tiersByNamespace = new LinkedHashMap<>();
         HashSet<String> noTier = new HashSet<>();

         for (String id : catalyst.getValue()) {
            int colon = id.indexOf(58);
            if (colon > 0) {
               String namespace = id.substring(0, colon);
               String tier = tierOf(id.substring(colon + 1));
               if (tier == null) {
                  noTier.add(namespace);
               } else {
                  byNamespace.computeIfAbsent(namespace, ignored -> new ArrayList<>()).add(id);
                  tiersByNamespace.computeIfAbsent(namespace, ignored -> new HashSet<>()).add(tier);
               }
            }
         }

         for (Map.Entry<String, List<String>> candidate : byNamespace.entrySet()) {
            boolean variant = noTier.contains(candidate.getKey())
                    && tiersByNamespace.getOrDefault(candidate.getKey(), new HashSet<>()).size() >= 2;
            if (variant) {
               variants.addAll(candidate.getValue());
            } else {
               plain.addAll(candidate.getValue());
            }
         }
      }

      variants.removeAll(plain);
      return variants;
   }

   @Nullable
   private static String tierOf(String id) {
      for (String tier : TIERS) {
         if (id.startsWith(tier)) {
            return tier;
         }
      }

      return null;
   }

   private void filter(String text) {
      SearchQuery query = SearchQuery.parse(text);
      this.shown.clear();
      this.hidden = 0;

      for (Entry entry : this.all) {
         List<Item> items = !entry.id().isEmpty() && !entry.icon().isEmpty()
                 ? List.of(entry.icon().getItem()) : List.of();
         if (query.matches(entry.search(), items)) {
            if (entry.tierVariant() && query.isEmpty()) {
               this.hidden++;
            } else {
               this.shown.add(entry);
            }
         }
      }

      this.scroll = Math.max(0, Math.min(this.scroll, this.maxScroll()));
   }

   private void pick(@Nullable Entry entry) {
      PlatformNetworkClient.sendToServer(new MachinePickPayload(this.pos, this.side,
              entry == null ? "" : entry.id(), entry == null ? "" : entry.category()));
      this.onClose();
   }

   private boolean isCurrent(Entry entry) {
      return this.currentMachine != null && !entry.id().isEmpty()
              ? this.currentMachine.equals(entry.id())
              : this.currentMachine == null && this.currentCategory != null
                      && entry.id().isEmpty() && this.currentCategory.equals(entry.category());
   }

   private int rows() {
      return Math.max(1, (this.panelH - TOP_PAD - BOTTOM_PAD) / ROW);
   }

   private int maxScroll() {
      return Math.max(0, this.shown.size() - this.rows());
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.renderTransparentBackground(graphics);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
      graphics.drawString(this.font, this.title.getString(), this.left + 6, this.top + 4, SccGui.ACCENT, false);
      this.search.renderInto(graphics, this.font, this.left + 6, this.top + 19, this.panelW - 12, 14,
              Component.translatable("scc.gui.machine.search").getString());
      int listTop = this.top + TOP_PAD;
      int listBottom = this.top + this.panelH - BOTTOM_PAD;
      graphics.enableScissor(this.left + 2, listTop, this.left + this.panelW - 2, listBottom);
      int rowY = listTop;
      Entry hovered = null;

      for (int index = this.scroll; index < this.shown.size() && rowY < listBottom; rowY += ROW) {
         Entry entry = this.shown.get(index);
         boolean over = mouseX >= this.left + 4 && mouseX < this.left + this.panelW - 4
                 && mouseY >= rowY && mouseY < rowY + ROW && mouseY < listBottom;
         if (this.isCurrent(entry)) {
            graphics.fill(this.left + 4, rowY, this.left + this.panelW - 4, rowY + ROW, SccGui.ROW_SELECTED);
         }

         if (over) {
            graphics.fill(this.left + 4, rowY, this.left + this.panelW - 4, rowY + ROW, SccGui.ROW_HOVER);
            hovered = entry;
         }

         SccGui.slot(graphics, this.left + 6, rowY + 2);
         if (!entry.icon().isEmpty()) {
            graphics.renderItem(entry.icon(), this.left + 7, rowY + 3);
         }

         graphics.drawString(this.font,
                 this.font.plainSubstrByWidth(entry.name(), this.panelW - 40),
                 this.left + 28, rowY + 3, this.isCurrent(entry) ? SccGui.ACCENT : SccGui.TEXT, false);
         graphics.drawString(this.font,
                 this.font.plainSubstrByWidth(entry.categories(), this.panelW - 40),
                 this.left + 28, rowY + 13, SccGui.MUTED, false);
         index++;
      }

      graphics.disableScissor();
      if (this.shown.isEmpty()) {
         graphics.drawString(this.font, Component.translatable("scc.gui.machine.none").getString(),
                 this.left + 8, listTop + 4, SccGui.MUTED, false);
      }

      if (this.hidden > 0) {
         SccGui.fitted(graphics, this.font,
                 Component.translatable("scc.gui.machine.tiers", this.hidden).getString(),
                 this.left + 92, this.top + this.panelH - 16, this.panelW - 164, SccGui.MUTED);
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         if (hovered != null) {
            ArrayList<Component> lines = new ArrayList<>();
            lines.add(Component.literal(hovered.name()));
            lines.add(Component.literal(hovered.categories()).withStyle(ChatFormatting.GRAY));
            if (!hovered.id().isEmpty()) {
               lines.add(Component.literal(hovered.id()).withStyle(ChatFormatting.DARK_GRAY));
            }

            graphics.renderComponentTooltip(this.font, lines, mouseX, mouseY);
         }
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton control : this.buttons) {
         if (control.click(mouseX, mouseY)) {
            return true;
         }
      }

      int listTop = this.top + TOP_PAD;
      int listBottom = this.top + this.panelH - BOTTOM_PAD;
      if (button == 0 && mouseX >= this.left + 4 && mouseX < this.left + this.panelW - 4
              && mouseY >= listTop && mouseY < listBottom) {
         int row = this.scroll + (int) ((mouseY - listTop) / (double) ROW);
         if (row >= 0 && row < this.shown.size()) {
            SccButton.clickSound();
            this.pick(this.shown.get(row));
            return true;
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int) Math.signum(scrollY)));
      return true;
   }

   @Override
   public void removed() {
      if (this.search != null) {
         this.search.remember();
      }

      super.removed();
   }

   @Override
   public void onClose() {
      Minecraft.getInstance().setScreen(this.parent);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private record Entry(ItemStack icon, String name, String id, String category, String categories,
                        String search, boolean tierVariant) {
   }
}
