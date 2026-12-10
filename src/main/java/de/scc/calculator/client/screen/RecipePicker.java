package de.scc.calculator.client.screen;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.RecipeRulesClient;
import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.CustomRecipe;
import de.scc.calculator.network.RecipeRules;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccTerminalView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe picker card list shown by {@link CraftTreePanel}, ported from SCC 1.6.5.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code TerminalMenu}/{@code CraftingTerminalMenu} became the shared
 *       {@link SccTerminalView}; the wireless flag comes from
 *       {@link SccTerminalView#wireless()} and the crafting menu is recognised
 *       by {@link SccCraftingTerminalMenu}.</li>
 *   <li>NeoForge {@code FluidStack} hover names use the bucket item name (the
 *       convention of the other ported screens).</li>
 *   <li>{@code WirelessToolPayload} is not ported: clicking the recipe-rule
 *       badge still closes the picker and selects the controller recipes tab,
 *       but it cannot open the remote controller.</li>
 * </ul>
 */
final class RecipePicker {
    static final int MARGIN = 5;
    private static final int HEAD = 18;
    private static final int FOOT = 14;
    private static final int GAP = 3;
    private static final int PAD = 3;
    private static final int ROW_MAX = 6;
    private static final int MACHINE_X_MAX = 174;
    private static final int WHEEL = 22;
    private final StackKey item;
    private final long amount;
    @Nullable
    private final String planned;
    private final List<Card> cards = new ArrayList<>();
    private final int contentH;
    private final int machineX;
    @Nullable
    private final Supplier<Map<StackKey, Long>> stock;
    private final Consumer<String> onPick;
    private final Runnable onClose;
    private final int left;
    private final int top;
    private final int w;
    private final int h;
    private int scroll;
    @Nullable
    private List<Component> tip;
    private ItemStack tipStack = ItemStack.EMPTY;
    private static final Map<String, String> CATEGORY_NAMES = new HashMap<>();
    @Nullable
    private static RecipeBook CATEGORY_BOOK;
    private static int CATEGORY_COUNT = -1;

    RecipePicker(StackKey item, long amount, List<SccRecipe> recipes, @Nullable String planned,
                 @Nullable Supplier<Map<StackKey, Long>> stock, int left, int top, int width,
                 int height, Consumer<String> onPick, Runnable onClose) {
        this.item = item;
        this.amount = Math.max(1L, amount);
        this.planned = planned;
        this.stock = stock;
        this.onPick = onPick;
        this.onClose = onClose;
        this.left = left;
        this.top = top;
        this.w = width;
        this.h = height;
        RecipeBook book = AnalysisManager.get().book();
        int y = 0;
        this.cards.add(new Card(null, y, 24, List.of(), 0, ItemStack.EMPTY, Component.empty(), true));
        y += 27;
        for (SccRecipe recipe : recipes) {
            Card card = this.build(recipe, y, book);
            this.cards.add(card);
            y += card.h() + GAP;
        }
        this.contentH = y - GAP;
        int widest = 0;
        for (Card card : this.cards) {
            if (card.recipe() != null) {
                widest = Math.max(widest, card.arrowX() + WHEEL + 18 + 10);
            }
        }
        this.machineX = Math.min(MACHINE_X_MAX, Math.max(96, widest));
        String override = CalcSettings.get().recipeOverride(item);
        String selected = override != null ? override : planned;
        for (Card card : this.cards) {
            if (card.recipe() != null && card.recipe().id().equals(selected)) {
                this.scroll = card.y() + card.h() > this.areaH() ? card.y() : 0;
                break;
            }
        }
        this.clampScroll();
    }

    StackKey item() {
        return this.item;
    }

    private Card build(SccRecipe recipe, int y, @Nullable RecipeBook book) {
        long runs = recipe.runsFor(this.amount);
        ArrayList<Slot> slots = new ArrayList<>();
        int rows = crafting(recipe) ? this.grid(recipe, runs, slots) : 0;
        if (rows == 0) {
            slots.clear();
            rows = row(recipe, runs, slots);
        }
        int columns = 0;
        for (Slot slot : slots) {
            columns = Math.max(columns, slot.dx() / 18 + 1);
        }
        int gridWidth = 14 + columns * 18 + 4;
        int cardHeight = Math.max(1, rows) * 18 + 6;
        slots.add(new Slot(Kind.OUTPUT, gridWidth + WHEEL, (cardHeight - 18) / 2 - 3,
                List.of(recipe.output()), recipe.outputCount(), 0L, false, null));
        ItemStack machine = machineStack(recipe, book);
        Component machineName = machine.isEmpty() ? Component.literal(recipe.typeName()) : machine.getHoverName();
        boolean runnable = true;
        try {
            if (book != null) {
                runnable = CraftSim.canRun(recipe, book);
            }
        } catch (Throwable ignored) {
        }
        return new Card(recipe, y, cardHeight, slots, gridWidth, machine, machineName, runnable);
    }

    private static boolean crafting(SccRecipe recipe) {
        return "minecraft".equals(recipe.typeId().getNamespace())
                && "crafting".equals(recipe.typeId().getPath());
    }

    private int grid(SccRecipe recipe, long runs, List<Slot> slots) {
        ArrayList<List<StackKey>> options = new ArrayList<>();
        int width = 3;
        try {
            ClientLevel level = Minecraft.getInstance().level;
            ResourceLocation id = ResourceLocation.tryParse(recipe.id());
            RecipeHolder<?> holder = level != null && id != null
                    ? level.getRecipeManager().byKey(id).orElse(null)
                    : null;
            if (holder != null && holder.value() instanceof CraftingRecipe crafting) {
                NonNullList<Ingredient> ingredients = crafting.getIngredients();
                if (crafting instanceof ShapedRecipe shaped) {
                    width = shaped.getWidth();
                    for (Ingredient ingredient : ingredients) {
                        options.add(RecipeUtil.options(ingredient));
                    }
                } else {
                    for (Ingredient ingredient : ingredients) {
                        List<StackKey> opts = RecipeUtil.options(ingredient);
                        if (!opts.isEmpty()) {
                            options.add(opts);
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            options.clear();
        }
        if (options.isEmpty()) {
            width = 3;
            for (SccRecipe.Input input : recipe.inputs()) {
                for (int count = 0; count < input.count(); count++) {
                    options.add(input.options());
                }
            }
        }
        if (options.isEmpty() || options.size() > 9 || width < 1 || width > 3) {
            return 0;
        }
        int rows = (options.size() + width - 1) / width;
        if (rows > 3) {
            return 0;
        }
        for (int index = 0; index < options.size(); index++) {
            List<StackKey> opts = options.get(index);
            if (!opts.isEmpty()) {
                SccRecipe.Input input = inputOf(recipe, opts);
                long need = input == null ? runs : (input.consumed() ? runs * input.count() : input.count());
                slots.add(new Slot(Kind.INPUT, 14 + index % width * 18, index / width * 18,
                        opts, 1L, need, input != null && !input.consumed(), null));
            }
        }
        return rows;
    }

    @Nullable
    private static SccRecipe.Input inputOf(SccRecipe recipe, List<StackKey> options) {
        for (SccRecipe.Input input : recipe.inputs()) {
            if (input.options().equals(options)) {
                return input;
            }
        }
        for (SccRecipe.Input input : recipe.inputs()) {
            for (StackKey option : options) {
                if (input.options().contains(option)) {
                    return input;
                }
            }
        }
        return null;
    }

    @Nullable
    private static Fluid fluidOf(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null && BuiltInRegistries.FLUID.containsKey(key)
                ? BuiltInRegistries.FLUID.get(key)
                : null;
    }

    private static Component fluidName(Fluid fluid) {
        Item bucket = fluid.getBucket();
        return bucket != Items.AIR
                ? new ItemStack(bucket).getHoverName()
                : Component.literal(String.valueOf(BuiltInRegistries.FLUID.getKey(fluid)));
    }

    private static int row(SccRecipe recipe, long runs, List<Slot> slots) {
        int index = 0;
        for (SccRecipe.Input input : recipe.inputs()) {
            if (!input.options().isEmpty()) {
                long need = input.consumed() ? runs * input.count() : input.count();
                slots.add(new Slot(Kind.INPUT, 14 + index % ROW_MAX * 18, index / ROW_MAX * 18,
                        input.options(), input.count(), need, !input.consumed(), null));
                index++;
            }
        }
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            String chosen = CraftSim.fluidFor(fluid);
            Fluid shown = fluidOf(chosen);
            if (shown != null) {
                ArrayList<Fluid> alternatives = new ArrayList<>();
                for (String altId : fluid.all()) {
                    Fluid alt = altId.equals(chosen) ? null : fluidOf(altId);
                    if (alt != null) {
                        alternatives.add(alt);
                    }
                }
                slots.add(new Slot(Kind.FLUID, 14 + index % ROW_MAX * 18, index / ROW_MAX * 18,
                        List.of(), fluid.amount(), fluid.amount() * runs, fluid.optional(),
                        shown, List.copyOf(alternatives)));
                index++;
            }
        }
        return Math.max(1, (index + ROW_MAX - 1) / ROW_MAX);
    }

    private static ItemStack machineStack(SccRecipe recipe, @Nullable RecipeBook book) {
        ArrayList<String> candidates = new ArrayList<>();
        if (crafting(recipe)) {
            candidates.add("scc:calculation_crafter");
        } else if (VillagerTrades.isTrade(recipe.typeId())) {
            candidates.add("easy_villagers:auto_trader");
            candidates.add("easy_villagers:trader");
            candidates.add("minecraft:emerald");
        } else if (CustomRecipe.isCustomCategory(recipe.typeId())) {
            candidates.add(recipe.typeId().toString());
        } else if (book != null) {
            String planned = CraftSim.plannedMachine(recipe, book);
            if (!planned.isEmpty()) {
                candidates.add(planned);
            }
            candidates.addAll(book.catalystsOf(recipe.typeId().toString()));
        }
        for (String candidate : candidates) {
            ResourceLocation id = ResourceLocation.tryParse(candidate);
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
                if (!stack.isEmpty()) {
                    return stack;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private Map<StackKey, Long> have() {
        try {
            return this.stock == null ? Map.of() : this.stock.get();
        } catch (Throwable failure) {
            return Map.of();
        }
    }

    private static long haveOf(List<StackKey> options, Map<StackKey, Long> stock) {
        long total = 0L;
        for (StackKey option : options) {
            total += stock.getOrDefault(option, 0L);
        }
        return total;
    }

    private static State stateOf(List<StackKey> options, long need, Map<StackKey, Long> stock,
                                 @Nullable RecipeBook book) {
        if (haveOf(options, stock) >= Math.max(1L, need)) {
            return State.STORAGE;
        }
        if (book != null) {
            for (StackKey option : options) {
                if (book.isCraftable(option)) {
                    return State.CRAFT;
                }
            }
        }
        return State.MISSING;
    }

    static int colourOf(State state) {
        return switch (state) {
            case STORAGE -> SccGui.GOOD;
            case CRAFT -> SccGui.TREE_CRAFT;
            case MISSING -> SccGui.BAD;
        };
    }

    private static StackKey shown(List<StackKey> options, Map<StackKey, Long> stock) {
        StackKey best = null;
        long most = 0L;
        for (StackKey option : options) {
            long have = stock.getOrDefault(option, 0L);
            if (have > most) {
                most = have;
                best = option;
            }
        }
        if (best != null) {
            return best;
        }
        int index = (int) (System.currentTimeMillis() / 1000L % options.size());
        return options.get(index);
    }

    private int areaX() {
        return this.left + 4;
    }

    private int areaY() {
        return this.top + HEAD;
    }

    private int areaW() {
        return this.w - 8 - 6;
    }

    private int areaH() {
        return this.h - HEAD - FOOT;
    }

    private void clampScroll() {
        int max = Math.max(0, this.contentH - this.areaH());
        if (this.scroll > max) {
            this.scroll = max;
        }
        if (this.scroll < 0) {
            this.scroll = 0;
        }
    }

    @Nullable
    private int[] ruleBadge(Font font, int right) {
        if (CraftSim.netRules().forItem(this.item) == null) {
            return null;
        }
        int width = Math.min(font.width(ruleLabel()) + 8, this.w / 3);
        return new int[]{right - width, this.top + 3, width, 12};
    }

    private static String ruleLabel() {
        return Component.translatable("scc.gui.reciperules.badge").getString();
    }

    private List<Component> ruleTip() {
        ArrayList<Component> lines = new ArrayList<>();
        RecipeRules.Rule rule = CraftSim.netRules().forItem(this.item);
        lines.add(Component.translatable("scc.gui.reciperules.badge.title").withStyle(ChatFormatting.GOLD));
        if (rule != null) {
            if (!rule.pick().isEmpty()) {
                lines.add(Component.translatable("scc.gui.reciperules.prefers", rule.pick())
                        .withStyle(ChatFormatting.GRAY));
            }
            lines.add(RecipeRulesClient.summary(rule, RecipePicker::categoryName).copy()
                    .withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("scc.gui.reciperules.badge.tip").withStyle(ChatFormatting.DARK_GRAY));
        if (wirelessMenu() != null) {
            lines.add(Component.translatable("scc.gui.reciperules.badge.open").withStyle(ChatFormatting.AQUA));
        }
        return lines;
    }

    @Nullable
    private static Boolean wirelessMenu() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        if (player.containerMenu instanceof SccTerminalView view && view.wireless()) {
            return view instanceof SccCraftingTerminalMenu;
        }
        return null;
    }

    static String categoryName(String id) {
        RecipeBook book = AnalysisManager.get().book();
        if (book != null && (CATEGORY_BOOK != book || CATEGORY_COUNT != book.recipeCount())) {
            CATEGORY_NAMES.clear();
            CATEGORY_BOOK = book;
            CATEGORY_COUNT = book.recipeCount();
            for (SccRecipe recipe : book.all().values()) {
                CATEGORY_NAMES.putIfAbsent(recipe.typeId().toString(), recipe.typeName());
            }
        }
        String name = CATEGORY_NAMES.get(id);
        return name != null && !name.isBlank() ? name : id;
    }

    @Nullable
    private int[] viewerButton(Font font) {
        if (!RecipeViewers.any()) {
            return null;
        }
        String label = viewerLabel();
        int width = Math.min(font.width(label) + 10, this.w / 2 - 10);
        return new int[]{this.left + this.w - 18 - width, this.top + 3, width, 12};
    }

    private static String viewerLabel() {
        return Component.translatable("scc.gui.tree.pick.viewer", RecipeViewers.name()).getString();
    }

    private int[] closeButton() {
        return new int[]{this.left + this.w - 15, this.top + 3, 12, 12};
    }

    private static boolean in(double x, double y, int[] bounds) {
        return bounds != null && x >= bounds[0] && x < bounds[0] + bounds[2]
                && y >= bounds[1] && y < bounds[1] + bounds[3];
    }

    boolean contains(double x, double y) {
        return x >= this.left && x < this.left + this.w && y >= this.top && y < this.top + this.h;
    }

    void draw(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        this.tip = null;
        this.tipStack = ItemStack.EMPTY;
        SccGui.panel(graphics, this.left, this.top, this.w, this.h, SccGui.PANEL);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.w - 2, 15);
        graphics.renderItem(this.item.display(), this.left + 4, this.top + 1);
        int[] viewer = this.viewerButton(font);
        int right = (viewer != null ? viewer[0] : this.left + this.w - 18) - 4;
        int[] badge = this.ruleBadge(font, right);
        if (badge != null) {
            boolean over = in(mouseX, mouseY, badge);
            SccGui.raised(graphics, badge[0], badge[1], badge[2], badge[3],
                    over ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                    over ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT, SccGui.WARN);
            SccGui.fitted(graphics, font, ruleLabel(), badge[0] + 4, badge[1] + 2, badge[2] - 6, SccGui.WARN);
            if (over) {
                this.tip = this.ruleTip();
            }
            right = badge[0] - 4;
        }
        SccGui.clipped(graphics, font,
                Component.translatable("scc.gui.tree.pick.title", RecipeUtil.nameOf(this.item)).getString(),
                this.left + 23, this.top + 5, right - this.left - 23, SccGui.ACCENT);
        if (viewer != null) {
            boolean over = in(mouseX, mouseY, viewer);
            SccGui.raised(graphics, viewer[0], viewer[1], viewer[2], viewer[3],
                    over ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                    over ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                    over ? SccGui.ACCENT : SccGui.BORDER);
            SccGui.fitted(graphics, font, viewerLabel(), viewer[0] + 5, viewer[1] + 2, viewer[2] - 8, SccGui.TEXT);
            if (over) {
                this.tip = List.of(Component.translatable("scc.gui.tree.pick.viewer.tip", RecipeViewers.name()));
            }
        }
        int[] close = this.closeButton();
        boolean overClose = in(mouseX, mouseY, close);
        SccGui.raised(graphics, close[0], close[1], close[2], close[3],
                overClose ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                overClose ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                overClose ? SccGui.ACCENT : SccGui.BORDER);
        SccGui.glyph(graphics, "cross", close[0], close[1], close[2], close[3],
                overClose ? SccGui.BAD : SccGui.MUTED);
        if (overClose) {
            this.tip = List.of(Component.translatable("scc.gui.tree.close"));
        }
        int areaX = this.areaX();
        int areaY = this.areaY();
        int areaW = this.areaW();
        int areaH = this.areaH();
        SccGui.inset(graphics, areaX - 1, areaY - 1, areaW + 2, areaH + 2);
        boolean overArea = mouseX >= areaX && mouseX < areaX + areaW
                && mouseY >= areaY && mouseY < areaY + areaH;
        Map<StackKey, Long> stock = this.have();
        RecipeBook book = AnalysisManager.get().book();
        String preferred = CraftSim.netRules().preferredRecipe(this.item);
        if (preferred == null) {
            preferred = CalcSettings.get().recipeOverride(this.item);
        }
        graphics.enableScissor(areaX, areaY, areaX + areaW, areaY + areaH);
        for (Card card : this.cards) {
            int cardY = areaY + card.y() - this.scroll;
            if (cardY + card.h() >= areaY && cardY <= areaY + areaH) {
                this.drawCard(graphics, font, card, areaX + 1, cardY, areaW - 2,
                        overArea ? mouseX : -1, overArea ? mouseY : -1, stock, book, preferred);
            }
        }
        graphics.disableScissor();
        if (this.contentH > areaH) {
            int trackX = areaX + areaW + 2;
            graphics.fill(trackX, areaY, trackX + 4, areaY + areaH, SccGui.SCROLL_TRACK);
            int thumb = Math.max(12, areaH * areaH / this.contentH);
            int thumbY = areaY + (areaH - thumb) * this.scroll / Math.max(1, this.contentH - areaH);
            graphics.fill(trackX + 1, thumbY + 1, trackX + 3, thumbY + thumb - 1, SccGui.SCROLL_THUMB);
            graphics.fill(trackX + 1, thumbY + 1, trackX + 2, thumbY + thumb - 1, SccGui.ACCENT);
        }
        int legendY = this.top + this.h - FOOT + 4;
        int legendX = this.left + 6;
        legendX = legend(graphics, font, legendX, legendY, SccGui.GOOD, "scc.gui.tree.legend.storage");
        legendX = legend(graphics, font, legendX, legendY, SccGui.TREE_CRAFT, "scc.gui.tree.legend.craft");
        legendX = legend(graphics, font, legendX, legendY, SccGui.BAD, "scc.gui.tree.legend.missing");
        String hint = Component.translatable("scc.gui.tree.pick.hint").getString();
        int room = this.left + this.w - 6 - legendX;
        if (room > 30) {
            int width = Math.min(font.width(hint), room);
            SccGui.clipped(graphics, font, hint, this.left + this.w - 6 - width, legendY,
                    width, SccGui.MUTED);
        }
    }

    private static int legend(GuiGraphics graphics, Font font, int x, int y, int colour, String key) {
        graphics.fill(x, y, x + 3, y + 7, colour);
        String text = Component.translatable(key).getString();
        graphics.drawString(font, text, x + 6, y, SccGui.MUTED, false);
        return x + 6 + font.width(text) + 8;
    }

    private void drawCard(GuiGraphics graphics, Font font, Card card, int cardX, int cardY,
                          int cardW, int mouseX, int mouseY, Map<StackKey, Long> stock,
                          @Nullable RecipeBook book, @Nullable String preferred) {
        SccRecipe recipe = card.recipe();
        boolean fixed = recipe == null ? preferred == null : recipe.id().equals(preferred);
        RecipeRules rules = CraftSim.netRules();
        boolean neverType = recipe != null && rules.forbidsRecipe(this.item, recipe.typeId().toString());
        boolean never = neverType || recipe != null && rules.forbidsRecipeId(this.item, recipe.id());
        int rank = recipe == null ? Integer.MAX_VALUE : rules.categoryRank(this.item, recipe.typeId().toString());
        boolean planned = recipe != null && recipe.id().equals(this.planned);
        boolean over = mouseX >= cardX && mouseX < cardX + cardW
                && mouseY >= cardY && mouseY < cardY + card.h();
        graphics.fill(cardX, cardY, cardX + cardW, cardY + card.h(),
                over ? SccGui.ROW_HOVER : SccGui.ROW_ALT);
        int edge = never ? SccGui.BAD
                : (fixed ? SccGui.WARN : (planned ? SccGui.ACCENT : (over ? SccGui.BORDER : 0)));
        if (edge != 0) {
            SccGui.outline(graphics, cardX, cardY, cardW, card.h(), edge);
        }
        if (fixed) {
            SccGui.glyph(graphics, "pin", cardX + 2, cardY + (card.h() - 8) / 2, 8, 8, SccGui.WARN);
        } else if (planned) {
            graphics.fill(cardX + 5, cardY + card.h() / 2 - 1, cardX + 8, cardY + card.h() / 2 + 2,
                    SccGui.ACCENT);
        }
        if (recipe == null) {
            SccGui.slot(graphics, cardX + 14, cardY + 3);
            SccGui.glyph(graphics, "refresh", cardX + 14, cardY + 3, 18, 18, SccGui.ACCENT);
            SccGui.clipped(graphics, font,
                    Component.translatable("scc.gui.tree.pick.auto").getString(),
                    cardX + 38, cardY + 3 + 5, cardW - 42, fixed ? SccGui.WARN : SccGui.TEXT);
            if (over) {
                this.tip = List.of(
                        Component.translatable("scc.gui.tree.pick.auto"),
                        Component.translatable("scc.gui.tree.pick.auto.tip").withStyle(ChatFormatting.GRAY));
            }
            return;
        }
        int slotsY = cardY + 3;
        for (Slot slot : card.slots()) {
            int slotX = cardX + slot.dx();
            int slotY = slotsY + slot.dy();
            boolean overSlot = mouseX >= slotX && mouseX < slotX + 18
                    && mouseY >= slotY && mouseY < slotY + 18;
            SccGui.slot(graphics, slotX, slotY);
            if (overSlot) {
                graphics.fill(slotX + 1, slotY + 1, slotX + 17, slotY + 17, SccGui.GRID_HOVER);
            }
            switch (slot.kind()) {
                case INPUT -> {
                    StackKey option = shown(slot.options(), stock);
                    graphics.renderItem(option.display(), slotX + 1, slotY + 1);
                    if (slot.count() > 1L) {
                        SccGui.count(graphics, font, slotX, slotY, SccGui.shortNumber(slot.count()));
                    }
                    State state = stateOf(slot.options(), slot.need(), stock, book);
                    SccGui.outline(graphics, slotX, slotY, 18, 18, colourOf(state));
                    if (overSlot) {
                        this.ingredientTip(option, slot, state, stock);
                    }
                }
                case FLUID -> {
                    if (slot.fluid() != null) {
                        SccGui.fluidIcon(graphics, font, slot.fluid(), slotX + 1, slotY + 1, slot.count());
                    }
                    if (overSlot && slot.fluid() != null) {
                        this.tip = new ArrayList<>(List.of(
                                fluidName(slot.fluid()),
                                Component.translatable("scc.gui.tree.pick.fluid", SccGui.num(slot.count()))
                                        .withStyle(ChatFormatting.GRAY)));
                        if (!slot.fluidAlts().isEmpty()) {
                            MutableComponent alternatives = Component.empty();
                            for (int index = 0; index < slot.fluidAlts().size(); index++) {
                                if (index > 0) {
                                    alternatives.append(", ");
                                }
                                alternatives.append(fluidName(slot.fluidAlts().get(index)));
                            }
                            this.tip.add(Component.translatable("scc.gui.tree.pick.fluid_alts", alternatives)
                                    .withStyle(ChatFormatting.DARK_AQUA));
                        }
                    }
                }
                case OUTPUT -> {
                    ItemStack output = slot.options().get(0).display();
                    graphics.renderItem(output, slotX + 1, slotY + 1);
                    if (slot.count() > 1L) {
                        SccGui.count(graphics, font, slotX, slotY, SccGui.shortNumber(slot.count()));
                    }
                    if (overSlot) {
                        this.itemTip(output, List.of(
                                Component.translatable("scc.gui.tree.pick.makes", SccGui.num(slot.count()))
                                        .withStyle(ChatFormatting.AQUA)));
                    }
                }
                default -> {
                }
            }
        }
        SccGui.arrow(graphics, cardX + card.arrowX(), cardY + card.h() / 2, 16,
                never ? SccGui.BAD : SccGui.MUTED);
        if (never) {
            graphics.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + card.h() - 1, 1711276032);
        } else if (rank != Integer.MAX_VALUE) {
            String label = "#" + (rank + 1);
            graphics.drawString(font, label, cardX + cardW - 3 - font.width(label), cardY + 2,
                    SccGui.WARN, false);
        }
        int machineSlotX = cardX + this.machineX;
        int machineSlotY = cardY + (card.h() - 18) / 2;
        boolean overMachine = mouseX >= machineSlotX && mouseX < machineSlotX + 18
                && mouseY >= machineSlotY && mouseY < machineSlotY + 18;
        ItemStack machine = machineStack(recipe, book);
        Component machineName = machine.isEmpty() ? card.machineName() : machine.getHoverName();
        String type = recipe.typeId().toString();
        boolean pinnedMachine = book != null && choosable(recipe) && CraftSim.pinnedMachine(type, book) != null;
        SccGui.slot(graphics, machineSlotX, machineSlotY);
        if (overMachine && choosable(recipe)) {
            graphics.fill(machineSlotX + 1, machineSlotY + 1, machineSlotX + 17, machineSlotY + 17,
                    SccGui.GRID_HOVER);
        }
        if (machine.isEmpty()) {
            SccGui.glyph(graphics, "gear", machineSlotX, machineSlotY, 18, 18, SccGui.GLYPH);
        } else {
            graphics.renderItem(machine, machineSlotX + 1, machineSlotY + 1);
        }
        if (!card.runnable()) {
            SccGui.outline(graphics, machineSlotX, machineSlotY, 18, 18, SccGui.BAD);
        } else if (pinnedMachine) {
            SccGui.outline(graphics, machineSlotX, machineSlotY, 18, 18, SccGui.WARN);
        }
        int nameX = machineSlotX + WHEEL;
        int nameWidth = cardX + cardW - 4 - nameX;
        int lines = card.h() >= 30 ? 2 : 1;
        int nameY = cardY + (card.h() - lines * 10) / 2 + 1;
        SccGui.fitted(graphics, font, machineName.getString(), nameX, nameY, nameWidth,
                card.runnable() ? (pinnedMachine ? SccGui.WARN : SccGui.TEXT) : SccGui.BAD);
        if (lines > 1) {
            String sub = never
                    ? Component.translatable("scc.gui.reciperules.card.never").getString()
                    : (fixed
                            ? Component.translatable("scc.gui.tree.pick.fixed").getString()
                            : (planned
                                    ? Component.translatable("scc.gui.tree.pick.planned").getString()
                                    : recipe.typeName()));
            SccGui.fitted(graphics, font, sub, nameX, nameY + 10, nameWidth,
                    never ? SccGui.BAD : (fixed ? SccGui.WARN : (planned ? SccGui.ACCENT : SccGui.MUTED)));
        }
        if (overMachine) {
            ArrayList<Component> linesTip = new ArrayList<>();
            linesTip.add(machineName);
            linesTip.add(Component.literal(recipe.typeName()).withStyle(ChatFormatting.GRAY));
            if (!card.runnable()) {
                linesTip.add(Component.translatable("scc.gui.tree.pick.nomachine").withStyle(ChatFormatting.RED));
            }
            if (book != null && choosable(recipe)) {
                linesTip.add(Component.translatable(
                                pinnedMachine ? "scc.gui.tree.pick.machine.fixed" : "scc.gui.tree.pick.machine.auto",
                                recipe.typeName())
                        .withStyle(pinnedMachine ? ChatFormatting.GOLD : ChatFormatting.AQUA));
                linesTip.add(Component.translatable("scc.gui.tree.pick.machine.cycle",
                                recipe.typeName(), CraftSim.machinesForCategory(type, book).size())
                        .withStyle(ChatFormatting.GRAY));
            }
            linesTip.add(Component.literal(recipe.id()).withStyle(ChatFormatting.DARK_GRAY));
            this.tip = linesTip;
            this.tipStack = ItemStack.EMPTY;
        } else if (over && this.tip == null) {
            ArrayList<Component> linesTip = new ArrayList<>();
            if (never) {
                linesTip.add((neverType
                        ? Component.translatable("scc.gui.reciperules.card.never.tip", recipe.typeName())
                        : Component.translatable("scc.gui.reciperules.card.never.one.tip"))
                        .withStyle(ChatFormatting.RED));
            } else if (fixed) {
                linesTip.add(Component.translatable("scc.gui.tree.pick.fixed").withStyle(ChatFormatting.GOLD));
            } else if (planned) {
                linesTip.add(Component.translatable("scc.gui.tree.pick.planned").withStyle(ChatFormatting.AQUA));
            }
            if (rank != Integer.MAX_VALUE) {
                linesTip.add(Component.translatable("scc.gui.reciperules.card.rank", rank + 1, recipe.typeName())
                        .withStyle(ChatFormatting.GOLD));
            }
            linesTip.add(Component.translatable(fixed
                            ? "scc.gui.tree.pick.card.chosen"
                            : "scc.gui.tree.pick.card.tip")
                    .withStyle(ChatFormatting.GRAY));
            if (RecipeRulesClient.atTerminal()) {
                linesTip.add(Component.translatable("scc.gui.reciperules.card.keys", recipe.typeName())
                        .withStyle(ChatFormatting.DARK_GRAY));
                linesTip.add(Component.translatable("scc.gui.reciperules.card.keys2", recipe.typeName())
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            this.tip = linesTip;
        }
    }

    private void ingredientTip(StackKey option, Slot slot, State state, Map<StackKey, Long> stock) {
        ArrayList<Component> lines = new ArrayList<>();
        long have = haveOf(slot.options(), stock);
        lines.add(Component.translatable("scc.gui.tree.pick.need", SccGui.num(slot.need()))
                .withStyle(ChatFormatting.GRAY));
        lines.add(switch (state) {
            case STORAGE -> Component.translatable("scc.gui.tree.pick.have", SccGui.num(have))
                    .withStyle(ChatFormatting.GREEN);
            case CRAFT -> Component.translatable("scc.gui.tree.pick.craft", SccGui.num(have))
                    .withStyle(ChatFormatting.BLUE);
            case MISSING -> Component.translatable("scc.gui.tree.pick.missing", SccGui.num(have))
                    .withStyle(ChatFormatting.RED);
        });
        if (slot.options().size() > 1) {
            lines.add(Component.translatable("scc.gui.tree.pick.any", slot.options().size())
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        if (slot.kept()) {
            lines.add(Component.translatable("scc.gui.tree.tool.tip").withStyle(ChatFormatting.GRAY));
        }
        this.itemTip(option.display(), lines);
    }

    private void itemTip(ItemStack stack, List<Component> extra) {
        ArrayList<Component> lines = new ArrayList<>(SccGui.itemTooltip(Minecraft.getInstance(), stack));
        lines.addAll(extra);
        this.tip = lines;
        this.tipStack = stack;
    }

    void tooltip(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (this.tip != null && !this.tip.isEmpty()) {
            if (!this.tipStack.isEmpty()) {
                graphics.renderTooltip(font, this.tip, SccGui.tooltipImage(this.tipStack), mouseX, mouseY);
            } else {
                SccGui.tooltip(graphics, font, this.tip, mouseX, mouseY);
            }
        }
    }

    boolean click(double mouseX, double mouseY, Font font) {
        return this.click(mouseX, mouseY, 0, font);
    }

    boolean click(double mouseX, double mouseY, int button, Font font) {
        int[] badge = this.ruleBadge(font,
                (this.viewerButton(font) != null ? this.viewerButton(font)[0] : this.left + this.w - 18) - 4);
        if (in(mouseX, mouseY, badge)) {
            if (wirelessMenu() != null) {
                this.onClose.run();
                CalculatorControllerScreen.openOnRecipeRules();
                // WirelessToolPayload não existe no port: o controlador remoto não pode ser aberto daqui.
            }
            return true;
        }
        if (!this.contains(mouseX, mouseY) || in(mouseX, mouseY, this.closeButton())) {
            this.onClose.run();
            return true;
        }
        int[] viewer = this.viewerButton(font);
        if (in(mouseX, mouseY, viewer)) {
            this.onClose.run();
            RecipeViewers.showRecipes(this.item.display(), false);
            return true;
        }
        int areaX = this.areaX();
        int areaY = this.areaY();
        if (mouseX < areaX || mouseX >= areaX + this.areaW()
                || mouseY < areaY || mouseY >= areaY + this.areaH()) {
            return true;
        }
        double contentY = mouseY - areaY + this.scroll;
        for (Card card : this.cards) {
            if (card.recipe() != null && contentY >= card.y() && contentY < card.y() + card.h()
                    && choosable(card.recipe())) {
                int slotX = areaX + 1 + this.machineX;
                int slotY = areaY + card.y() - this.scroll + (card.h() - 18) / 2;
                if (mouseX >= slotX && mouseX < slotX + 18
                        && mouseY >= slotY && mouseY < slotY + 18) {
                    cycleMachine(card.recipe());
                    return true;
                }
            }
            if (contentY >= card.y() && contentY < card.y() + card.h()) {
                SccRecipe recipe = card.recipe();
                if (recipe != null && RecipeRulesClient.atTerminal() && (button == 1 || Screen.hasShiftDown())) {
                    String category = recipe.typeId().toString();
                    boolean forbid = button == 1
                            && (Screen.hasControlDown() || CraftSim.netRules().forbidsRecipe(this.item, category));
                    if (forbid) {
                        RecipeRulesClient.toggleNever(this.item, category);
                    } else if (button == 1) {
                        RecipeRulesClient.toggleNeverRecipe(this.item, recipe.id());
                    } else {
                        RecipeRulesClient.front(this.item, category);
                    }
                    SuperCoolCalculator.LOGGER.info("[ui] recipe rule {} {} for {}",
                            forbid ? "never" : (button == 1 ? "never one" : "front"),
                            button == 1 && !forbid ? recipe.id() : category, this.item.encode());
                    SccButton.clickSound();
                    return true;
                }
                if (button == 1) {
                    return true;
                }
                this.onPick.accept(recipe == null ? null : recipe.id());
                return true;
            }
        }
        return true;
    }

    private static boolean choosable(SccRecipe recipe) {
        return !crafting(recipe) && !CustomRecipe.isCustomCategory(recipe.typeId())
                && !CraftStep.isExternal(recipe.typeId());
    }

    private static void cycleMachine(SccRecipe recipe) {
        RecipeBook book = AnalysisManager.get().book();
        if (book != null) {
            String type = recipe.typeId().toString();
            List<String> machines = CraftSim.machinesForCategory(type, book);
            CalcSettings settings = CalcSettings.get();
            String pinned = CraftSim.pinnedMachine(type, book);
            String next;
            if (machines.isEmpty()) {
                next = null;
            } else if (pinned == null) {
                next = machines.get(0);
            } else {
                int index = machines.indexOf(pinned);
                next = index >= 0 && index + 1 < machines.size() ? machines.get(index + 1) : null;
            }
            settings.setMachine(type, next);
            RecipeRulesClient.pickMachine(type, next);
            SuperCoolCalculator.LOGGER.info("[ui] machine for {} -> {}", type, next == null ? "auto" : next);
        }
    }

    void scroll(double delta) {
        this.scroll -= (int) Math.signum(delta) * WHEEL;
        this.clampScroll();
    }

    @Nullable
    int[] devSpot(String selector, String spot, Font font) {
        if ("jei".equals(selector)) {
            int[] viewer = this.viewerButton(font);
            return viewer == null ? null : new int[]{viewer[0] + viewer[2] / 2, viewer[1] + viewer[3] / 2};
        }
        int index = -1;
        if (selector.chars().allMatch(Character::isDigit)) {
            index = Integer.parseInt(selector);
        } else {
            for (int card = 0; card < this.cards.size(); card++) {
                if (this.cards.get(card).recipe() != null
                        && this.cards.get(card).recipe().id().equals(selector)) {
                    index = card;
                }
            }
        }
        if (index < 0 || index >= this.cards.size()) {
            return null;
        }
        Card card = this.cards.get(index);
        if (card.y() < this.scroll || card.y() + card.h() > this.scroll + this.areaH()) {
            this.scroll = card.y();
            this.clampScroll();
        }
        int x = this.areaX() + 1;
        int y = this.areaY() + card.y() - this.scroll;
        if ("machine".equals(spot)) {
            return new int[]{x + this.machineX + 9, y + (card.h() - 18) / 2 + 9};
        }
        if (spot != null && !spot.isEmpty() && !"card".equals(spot)) {
            int slotIndex = 0;
            for (Slot slot : card.slots()) {
                boolean match = "out".equals(spot)
                        ? slot.kind() == Kind.OUTPUT
                        : slot.kind() != Kind.OUTPUT && String.valueOf(slotIndex++).equals(spot);
                if (match) {
                    return new int[]{x + slot.dx() + 9, y + 3 + slot.dy() + 9};
                }
            }
            return null;
        }
        return new int[]{x + this.areaW() - 30, y + card.h() / 2};
    }

    String devReport() {
        StringBuilder report = new StringBuilder();
        for (int index = 0; index < this.cards.size(); index++) {
            Card card = this.cards.get(index);
            report.append(index)
                    .append('=')
                    .append(card.recipe() == null ? "auto" : card.recipe().id())
                    .append('(')
                    .append(card.slots().size())
                    .append(" slots, h")
                    .append(card.h())
                    .append(") ");
        }
        return report.toString();
    }

    private record Card(@Nullable SccRecipe recipe, int y, int h, List<Slot> slots, int arrowX,
                        ItemStack machine, Component machineName, boolean runnable) {
    }

    private enum Kind {
        INPUT,
        FLUID,
        OUTPUT,
        MACHINE
    }

    private record Slot(Kind kind, int dx, int dy, List<StackKey> options, long count, long need,
                        boolean kept, @Nullable Fluid fluid, List<Fluid> fluidAlts) {
        Slot(Kind kind, int dx, int dy, List<StackKey> options, long count, long need,
             boolean kept, @Nullable Fluid fluid) {
            this(kind, dx, dy, options, count, need, kept, fluid, List.of());
        }
    }

    enum State {
        STORAGE,
        CRAFT,
        MISSING
    }
}
