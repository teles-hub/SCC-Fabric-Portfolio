package de.scc.calculator.client.jei;

import de.scc.calculator.calc.RecipeSource;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.fabric.ingredients.fluids.IJeiFluidIngredient;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler.Target;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IBookmarkOverlay;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IIngredientListOverlay;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Runtime bridge into JEI, ported from SCC 1.6.5. The NeoForge platform
 * hooks were replaced by their Fabric equivalents: the screen pre-click event
 * became a direct {@link Screen#mouseClicked} call and NeoForge's
 * {@code FluidStack} ingredient class became JEI Fabric's
 * {@link IJeiFluidIngredient}. Everything else keeps the original order and
 * fallbacks, including the silent degradation when JEI is absent or throws.
 */
@Environment(EnvType.CLIENT)
public final class JeiIntegration {
    @Nullable
    private static IJeiRuntime runtime;

    private JeiIntegration() {
    }

    public static void setRuntime(@Nullable IJeiRuntime runtime) {
        JeiIntegration.runtime = runtime;
    }

    public static String devGhost(Screen screen, ItemStack stack, int index) {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return "no JEI runtime";
        }

        Optional<IGhostIngredientHandler<Screen>> handler = jei.getScreenHelper().getGhostIngredientHandler(screen);
        if (handler.isEmpty()) {
            return "no ghost handler for " + screen.getClass().getSimpleName();
        }

        Optional<ITypedIngredient<ItemStack>> typed =
                jei.getIngredientManager().createTypedIngredient(VanillaTypes.ITEM_STACK, stack);
        if (typed.isEmpty()) {
            return "not an ingredient";
        }

        List<Target<ItemStack>> targets = handler.get().getTargetsTyped(screen, typed.get(), false);
        if (index >= targets.size()) {
            return targets.size() + " target(s), none at " + index;
        }

        Target<ItemStack> target = targets.get(index);
        target.accept(stack);
        handler.get().onComplete();
        Rect2i area = target.getArea();
        return targets.size() + " target(s), dropped on #" + index + " at " + area.getX() + "," + area.getY();
    }

    public static String devGhostResource(Screen screen, String ingredientId, int index) {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return "no JEI runtime";
        }

        Optional<IGhostIngredientHandler<Screen>> handler = jei.getScreenHelper().getGhostIngredientHandler(screen);
        if (handler.isEmpty()) {
            return "no ghost handler for " + screen.getClass().getSimpleName();
        }

        IIngredientManager manager = jei.getIngredientManager();
        boolean wantsFluid = ingredientId.startsWith("fluid/");
        boolean wantsChemical = ingredientId.startsWith("chem/");
        String wanted = wantsFluid || wantsChemical
                ? ingredientId.substring(ingredientId.indexOf('/') + 1)
                : ingredientId;

        for (IIngredientType<?> type : manager.getRegisteredIngredientTypes()) {
            if (type == VanillaTypes.ITEM_STACK) {
                continue;
            }
            String dropped = tryDrop(manager, type, wanted, wantsFluid, wantsChemical, screen, handler.get(), index);
            if (dropped != null) {
                return dropped;
            }
        }

        return "no JEI ingredient " + wanted;
    }

    private static <T> String tryDrop(IIngredientManager manager, IIngredientType<T> type, String wanted,
                                      boolean wantsFluid, boolean wantsChemical, Screen screen,
                                      IGhostIngredientHandler<Screen> handler, int index) {
        boolean fluidType = type.getIngredientClass() == IJeiFluidIngredient.class;
        if ((wantsFluid && !fluidType) || (wantsChemical && fluidType)) {
            return null;
        }

        IIngredientHelper<T> helper = manager.getIngredientHelper(type);
        for (T ingredient : manager.getAllIngredients(type)) {
            ResourceLocation ingredientLocation;
            try {
                ingredientLocation = helper.getResourceLocation(ingredient);
            } catch (Throwable ignored) {
                continue;
            }
            if (ingredientLocation == null || !wanted.equals(ingredientLocation.toString())) {
                continue;
            }

            Optional<ITypedIngredient<T>> typed = manager.createTypedIngredient(type, ingredient);
            if (typed.isEmpty()) {
                return "not an ingredient";
            }

            List<Target<T>> targets = handler.getTargetsTyped(screen, typed.get(), false);
            String typeName = type.getIngredientClass().getSimpleName();
            if (index >= targets.size()) {
                return typeName + ": " + targets.size() + " target(s), none at " + index;
            }

            targets.get(index).accept(ingredient);
            handler.onComplete();
            return typeName + ": " + targets.size() + " target(s), dropped on #" + index;
        }
        return null;
    }

    public static ItemStack hoveredStack() {
        ItemStack stack = fromList();
        if (!stack.isEmpty()) {
            return stack;
        }

        stack = fromBookmarks();
        if (!stack.isEmpty()) {
            return stack;
        }

        stack = fromHistory();
        if (!stack.isEmpty()) {
            return stack;
        }

        stack = fromRecipe();
        if (!stack.isEmpty()) {
            return stack;
        }

        stack = fromScreen();
        return !stack.isEmpty() ? stack : fromOpenScreenDirectly();
    }

    private static ItemStack fromOpenScreenDirectly() {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            Screen screen = minecraft.screen;
            if (screen == null) {
                return ItemStack.EMPTY;
            }

            double scale = (double) minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
            if (!(call(screen, "getIngredientUnderMouse", new Class[]{double.class, double.class},
                    minecraft.mouseHandler.xpos() * scale, minecraft.mouseHandler.ypos() * scale) instanceof Stream<?> stream)) {
                return ItemStack.EMPTY;
            }

            for (Object value : stream.toList()) {
                if (call(value, "getTypedIngredient", new Class[0]) instanceof ITypedIngredient<?> typed) {
                    ItemStack stack = typed.getItemStack().orElse(ItemStack.EMPTY);
                    if (!stack.isEmpty()) {
                        return stack;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        return ItemStack.EMPTY;
    }

    @Nullable
    private static Object call(Object target, String name, Class<?>[] parameterTypes, Object... args) throws Exception {
        for (Class<?> type : target.getClass().getInterfaces()) {
            try {
                return type.getMethod(name, parameterTypes).invoke(target, args);
            } catch (NoSuchMethodException ignored) {
            }
        }

        return target.getClass().getMethod(name, parameterTypes).invoke(target, args);
    }

    private static ItemStack fromList() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return ItemStack.EMPTY;
        }

        try {
            IIngredientListOverlay overlay = jei.getIngredientListOverlay();
            ItemStack stack = overlay.getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            return stack == null ? ItemStack.EMPTY : stack;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack fromBookmarks() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return ItemStack.EMPTY;
        }

        try {
            IBookmarkOverlay overlay = jei.getBookmarkOverlay();
            ItemStack stack = overlay.getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            return stack == null ? ItemStack.EMPTY : stack;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack fromHistory() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return ItemStack.EMPTY;
        }

        try {
            Minecraft minecraft = Minecraft.getInstance();
            double scale = (double) minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
            double mouseX = minecraft.mouseHandler.xpos() * scale;
            double mouseY = minecraft.mouseHandler.ypos() * scale;

            for (Object overlay : new Object[]{jei.getIngredientListOverlay(), jei.getBookmarkOverlay()}) {
                ItemStack stack = itemFrom(call(overlay, "getIngredientUnderMouse",
                        new Class[]{double.class, double.class}, mouseX, mouseY));
                if (!stack.isEmpty()) {
                    return stack;
                }
            }
        } catch (Throwable ignored) {
        }

        return ItemStack.EMPTY;
    }

    private static ItemStack itemFrom(@Nullable Object value) {
        if (value instanceof Stream<?> stream) {
            try {
                for (Object entry : stream.toList()) {
                    if (call(entry, "getTypedIngredient", new Class[0]) instanceof ITypedIngredient<?> typed) {
                        ItemStack stack = typed.getItemStack().orElse(ItemStack.EMPTY);
                        if (!stack.isEmpty()) {
                            return stack;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return ItemStack.EMPTY;
    }

    public static String devHistoryClick() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return "no JEI runtime";
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null) {
            return "no screen";
        }

        StringBuilder report = new StringBuilder();
        for (Object overlay : new Object[]{jei.getIngredientListOverlay(), jei.getBookmarkOverlay()}) {
            Object history;
            try {
                Field field = overlay.getClass().getDeclaredField("lookupHistoryOverlay");
                field.setAccessible(true);
                history = field.get(overlay);
            } catch (Throwable ignored) {
                report.append(overlay.getClass().getSimpleName()).append(": no history field; ");
                continue;
            }

            if (history == null) {
                continue;
            }

            try {
                Object area = history.getClass().getMethod("getArea").invoke(history);
                int x = (Integer) area.getClass().getMethod("getX").invoke(area);
                int y = (Integer) area.getClass().getMethod("getY").invoke(area);
                int width = (Integer) area.getClass().getMethod("getWidth").invoke(area);
                int height = (Integer) area.getClass().getMethod("getHeight").invoke(area);
                boolean shown = (Boolean) history.getClass().getMethod("isListDisplayed").invoke(history);
                report.append(overlay.getClass().getSimpleName())
                        .append(": area ").append(x).append(',').append(y)
                        .append(' ').append(width).append('x').append(height)
                        .append(" shown=").append(shown).append("; ");

                for (int row = y + 1; row < y + height; row += 3) {
                    for (int column = x + 1; column < x + width; column += 3) {
                        ItemStack stack = itemFrom(call(history, "getIngredientUnderMouse",
                                new Class[]{double.class, double.class}, (double) column, (double) row));
                        if (stack.isEmpty()) {
                            continue;
                        }

                        double inverseScale = (double) minecraft.getWindow().getScreenWidth()
                                / minecraft.getWindow().getGuiScaledWidth();
                        Field xpos = minecraft.mouseHandler.getClass().getDeclaredField("xpos");
                        Field ypos = minecraft.mouseHandler.getClass().getDeclaredField("ypos");
                        xpos.setAccessible(true);
                        ypos.setAccessible(true);
                        xpos.setDouble(minecraft.mouseHandler, (column + 0.5) * inverseScale);
                        ypos.setDouble(minecraft.mouseHandler, (row + 0.5) * inverseScale);
                        String hovered = name(hoveredStack());
                        String hoverReport = hoverReport();
                        // No Fabric equivalent of the NeoForge pre-click hook is needed here:
                        // the original only set devCtrl around it, and the port has no such flag.
                        boolean taken = minecraft.screen.mouseClicked(column + 0.5, row + 0.5, 0);

                        return report + "history item " + name(stack) + " at " + column + "," + row
                                + ", hovered=" + hovered + ", click taken=" + taken
                                + " [" + hoverReport + "]";
                    }
                }
            } catch (Throwable error) {
                report.append("failed: ").append(error).append("; ");
            }
        }

        return report + "no item in the history";
    }

    private static ItemStack fromRecipe() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return ItemStack.EMPTY;
        }

        try {
            return jei.getRecipesGui().getIngredientUnderMouse(VanillaTypes.ITEM_STACK).orElse(ItemStack.EMPTY);
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack fromScreen() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return ItemStack.EMPTY;
        }

        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen == null) {
                return ItemStack.EMPTY;
            }

            double scale = (double) minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
            double mouseX = minecraft.mouseHandler.xpos() * scale;
            double mouseY = minecraft.mouseHandler.ypos() * scale;
            return jei.getScreenHelper().getClickableIngredientUnderMouse(minecraft.screen, mouseX, mouseY)
                    .<Object>map(IClickableIngredient::getIngredient)
                    .filter(value -> value instanceof ItemStack)
                    .map(value -> (ItemStack) value)
                    .findFirst()
                    .orElse(ItemStack.EMPTY);
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    public static String hoverReport() {
        if (runtime == null) {
            return "no JEI runtime";
        }

        String gui;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            double scale = (double) minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
            double mouseX = minecraft.mouseHandler.xpos() * scale;
            double mouseY = minecraft.mouseHandler.ypos() * scale;
            gui = ", sameGui="
                    + (runtime.getRecipesGui() == minecraft.screen)
                    + ", mouse="
                    + Math.round(mouseX)
                    + "/"
                    + Math.round(mouseY)
                    + " of "
                    + minecraft.getWindow().getGuiScaledWidth()
                    + "x"
                    + minecraft.getWindow().getGuiScaledHeight()
                    + ", layout="
                    + layoutUnderMouse(minecraft.screen, mouseX, mouseY);
        } catch (Throwable ignored) {
            gui = ", sameGui=?";
        }

        return "list="
                + name(fromList())
                + ", bookmarks="
                + name(fromBookmarks())
                + ", history="
                + name(fromHistory())
                + ", recipe="
                + name(fromRecipe())
                + ", screen="
                + name(fromScreen())
                + ", direct="
                + name(fromOpenScreenDirectly())
                + gui;
    }

    private static String name(ItemStack stack) {
        return stack.isEmpty() ? "-" : stack.getHoverName().getString();
    }

    private static String layoutUnderMouse(@Nullable Screen screen, double mouseX, double mouseY) {
        if (screen == null) {
            return "?";
        }

        try {
            if (call(screen, "getRecipeLayoutUnderMouse", new Class[]{double.class, double.class}, mouseX, mouseY)
                    instanceof Optional<?> layout) {
                return layout.isPresent() ? "yes" : "no";
            }
            return "?";
        } catch (Throwable ignored) {
            return "?";
        }
    }

    public static boolean hasKeyboardFocus() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return false;
        }

        try {
            return jei.getIngredientListOverlay().hasKeyboardFocus();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAvailable() {
        return runtime != null;
    }

    public static boolean showInfo(ItemStack stack) {
        IJeiRuntime jei = runtime;
        if (jei == null || stack == null || stack.isEmpty()) {
            return false;
        }

        try {
            IFocus<ItemStack> focus = jei.getJeiHelpers().getFocusFactory()
                    .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack);
            var type = RecipeTypes.INFORMATION;
            var recipes = jei.getRecipeManager().createRecipeLookup(type)
                    .limitFocus(List.of(focus)).get().toList();
            if (recipes.isEmpty()) {
                return false;
            }

            jei.getRecipesGui().showRecipes(jei.getRecipeManager().getRecipeCategory(type), recipes, List.of(focus));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean showRecipes(ItemStack stack, boolean uses) {
        IJeiRuntime jei = runtime;
        if (jei == null || stack == null || stack.isEmpty()) {
            return false;
        }

        try {
            IFocus<ItemStack> focus = jei.getJeiHelpers().getFocusFactory()
                    .createFocus(uses ? RecipeIngredientRole.INPUT : RecipeIngredientRole.OUTPUT,
                            VanillaTypes.ITEM_STACK, stack);
            if (uses) {
                IFocus<ItemStack> catalyst = jei.getJeiHelpers().getFocusFactory()
                        .createFocus(RecipeIngredientRole.CATALYST, VanillaTypes.ITEM_STACK, stack);
                jei.getRecipesGui().show(List.of(focus, catalyst));
                return true;
            }

            jei.getRecipesGui().show(focus);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean showMachineRecipes(ItemStack stack) {
        IJeiRuntime jei = runtime;
        if (jei == null || stack == null || stack.isEmpty()) {
            return false;
        }

        try {
            IFocus<ItemStack> focus = jei.getJeiHelpers().getFocusFactory()
                    .createFocus(RecipeIngredientRole.CATALYST, VanillaTypes.ITEM_STACK, stack);
            boolean machine = jei.getRecipeManager().createRecipeCategoryLookup()
                    .limitFocus(List.of(focus)).get().findAny().isPresent();
            if (!machine) {
                return showRecipes(stack, true);
            }

            jei.getRecipesGui().show(focus);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setFilterText(String text) {
        IJeiRuntime jei = runtime;
        if (jei != null) {
            try {
                jei.getIngredientFilter().setFilterText(text == null ? "" : text);
            } catch (Throwable ignored) {
            }
        }
    }

    public static String filterText() {
        IJeiRuntime jei = runtime;
        if (jei == null) {
            return "";
        }

        try {
            return jei.getIngredientFilter().getFilterText();
        } catch (Throwable ignored) {
            return "";
        }
    }

    @Nullable
    public static RecipeSource createSource() {
        // shortcut: JeiRecipeSource is not ported; JEI recipes reach the analyzer through
        // SccJeiRecipeProvider, so this returns null exactly like an unavailable JEI runtime.
        return null;
    }
}

