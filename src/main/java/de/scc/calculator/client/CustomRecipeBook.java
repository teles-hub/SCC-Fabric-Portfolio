package de.scc.calculator.client;

import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomRecipe;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * Custom pattern recipes sent by the terminal, keyed by their output.
 *
 * <p>Ported from the original SCC 1.6.5 {@code CustomRecipeBook}. The same
 * {@code category \t id \t encoded} lines are decoded with
 * {@link CustomProcessingCalculatorBlockEntity#decodeDurable} and turned into
 * {@link SccRecipe}s through {@link CustomRecipe#toSccRecipe}, exactly like
 * {@code SccServerRecipePlanner.customSccRecipe}; chemical notes are forwarded
 * to {@link RecipeBook#setCustomChemicals}. Per-recipe priorities are not kept
 * because the port's recipe format carries none. Cache invalidation uses
 * {@link AnalysisManager#onRecipesChanged()} where the original called
 * {@code CraftSim.invalidate()}.</p>
 */
public final class CustomRecipeBook {
    private static String lastText = "";
    private static Map<StackKey, List<SccRecipe>> byOutput = Map.of();

    private CustomRecipeBook() {
    }

    public static synchronized void set(String text) {
        String value = text == null ? "" : text;
        if (value.equals(lastText)) {
            return;
        }
        lastText = value;
        Map<StackKey, List<SccRecipe>> parsed = new HashMap<>();
        Map<String, List<RecipeBook.ChemicalInput>> chemicals = new HashMap<>();
        if (!value.isBlank()) {
            for (String line : value.split("\n")) {
                String[] fields = line.split("\t", 3);
                if (fields.length < 3) {
                    continue;
                }
                ResourceLocation category = ResourceLocation.tryParse(fields[0]);
                if (category == null) {
                    continue;
                }
                CustomRecipe recipe = CustomProcessingCalculatorBlockEntity.decodeDurable(fields[2]);
                if (recipe == null || !recipe.usable()) {
                    continue;
                }
                SccRecipe converted = recipe.toSccRecipe(category, fields[1]);
                parsed.computeIfAbsent(converted.output(), output -> new ArrayList<>()).add(converted);
                for (Map.Entry<String, Long> note : recipe.chemicalNotes().entrySet()) {
                    chemicals.computeIfAbsent(converted.id(), id -> new ArrayList<>())
                            .add(new RecipeBook.ChemicalInput(note.getKey(), note.getValue(), List.of()));
                }
            }
        }

        RecipeBook.setCustomChemicals(chemicals);
        byOutput = parsed;
        AnalysisManager.get().onRecipesChanged();
    }

    public static List<SccRecipe> forOutput(StackKey item) {
        List<SccRecipe> recipes = byOutput.get(item);
        return recipes == null ? List.of() : recipes;
    }

    public static java.util.Set<StackKey> results() {
        return byOutput.keySet();
    }

    public static boolean isEmpty() {
        return byOutput.isEmpty();
    }
}
