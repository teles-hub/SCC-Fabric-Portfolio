package de.scc.calculator.calc;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflective chance lookup for recipe-viewer ingredients, ported from the
 * original. Recipes from many mods expose their output chance under different
 * methods; each class shape is resolved once and cached.
 */
public final class ChanceReader {
    private static final Map<Class<?>, Methods> CACHE = new ConcurrentHashMap<>();

    private ChanceReader() { }

    public static float chanceOf(@Nullable Object recipe, @Nullable StackKey key) {
        if (recipe == null || key == null) return 1.0F;
        try {
            Object value = recipe instanceof RecipeHolder<?> holder ? holder.value() : recipe;
            if (value == null) return 1.0F;

            Methods methods = CACHE.computeIfAbsent(value.getClass(), ChanceReader::find);
            if (!methods.any()) return 1.0F;

            if (methods.outputChance() != null && methods.outputChance().invoke(value) instanceof Number number) {
                return clamp(number.floatValue());
            }

            if (methods.rollable() != null) {
                Object rollable = methods.rollable().invoke(value);
                if (rollable instanceof List<?> results) {
                    for (Object result : results) {
                        ItemStack stack = stackOf(result);
                        if (stack == null || stack.isEmpty() || stack.getItem() != key.item()) continue;
                        Method getChance = result.getClass().getMethod("getChance");
                        if (getChance.invoke(result) instanceof Number number) {
                            return clamp(number.floatValue());
                        }
                        return 1.0F;
                    }
                }
            }

            if (methods.thermalItems() != null && methods.thermalChances() != null) {
                Object items = methods.thermalItems().invoke(value);
                Object chances = methods.thermalChances().invoke(value);
                if (items instanceof List<?> itemList && chances instanceof List<?> chanceList) {
                    for (int index = 0; index < itemList.size() && index < chanceList.size(); index++) {
                        if (itemList.get(index) instanceof ItemStack stack && stack.getItem() == key.item()) {
                            if (chanceList.get(index) instanceof Number number) {
                                return clamp(number.floatValue());
                            }
                            return 1.0F;
                        }
                    }
                }
            }

            if (methods.outputs() != null) {
                Object outputs = methods.outputs().invoke(value);
                if (outputs instanceof List<?> entries) {
                    for (Object entry : entries) {
                        if (entry == null) continue;
                        if (entry.getClass().getMethod("getItemStack").invoke(entry) instanceof ItemStack stack
                                && !stack.isEmpty() && stack.getItem() == key.item()) {
                            if (entry.getClass().getMethod("chance").invoke(entry) instanceof Number number) {
                                return clamp(number.floatValue());
                            }
                            return 1.0F;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // A mod recipe that does not expose its chance is treated as certain.
        }
        return 1.0F;
    }

    private static float clamp(float value) {
        return value > 0.0F && value < 1.0F ? value : 1.0F;
    }

    @Nullable
    private static ItemStack stackOf(Object value) {
        try {
            return value.getClass().getMethod("getStack").invoke(value) instanceof ItemStack stack ? stack : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Methods find(Class<?> type) {
        return new Methods(
                method(type, "getRollableResults"),
                method(type, "getOutputChance"),
                method(type, "getOutputItems"),
                method(type, "getOutputItemChances"),
                method(type, "outputs"));
    }

    @Nullable
    private static Method method(Class<?> type, String name) {
        try {
            Method method = type.getMethod(name);
            return method.getParameterCount() == 0 ? method : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private record Methods(@Nullable Method rollable, @Nullable Method outputChance,
                           @Nullable Method thermalItems, @Nullable Method thermalChances,
                           @Nullable Method outputs) {
        private boolean any() {
            return rollable != null || outputChance != null || thermalItems != null || outputs != null;
        }
    }
}
