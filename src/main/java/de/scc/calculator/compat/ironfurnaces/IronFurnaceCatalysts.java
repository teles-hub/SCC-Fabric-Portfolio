package de.scc.calculator.compat.ironfurnaces;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Optional Iron Furnaces integration.
 *
 * <p>Iron Furnaces registers one block per furnace tier under the
 * {@code ironfurnaces} namespace. The mod is never linked: its blocks are
 * discovered in the block registry, and every furnace that has no JEI
 * catalyst yet receives the same categories as the reference iron furnace
 * (falling back to vanilla smelting). A missing mod simply means no matching
 * blocks, so the integration stays inert. Ported from SCC 1.6.5
 * {@code IronFurnaceCatalysts}.</p>
 */
public final class IronFurnaceCatalysts {
    private static final String NAMESPACE = "ironfurnaces";
    private static final String REFERENCE = "ironfurnaces:iron_furnace";
    private static final String FALLBACK = "minecraft:smelting";

    private IronFurnaceCatalysts() {
    }

    public static void add(RecipeBook book) {
        if (book == null) return;
        try {
            Set<String> categories = new LinkedHashSet<>(book.categoriesForMachine(REFERENCE));
            if (categories.isEmpty()) categories.add(FALLBACK);

            int added = 0;
            for (ResourceLocation id : BuiltInRegistries.BLOCK.keySet()) {
                if (!NAMESPACE.equals(id.getNamespace()) || !id.getPath().endsWith("_furnace")) continue;
                String machine = id.toString();
                if (!book.categoriesForMachine(machine).isEmpty()) continue;
                for (String category : categories) book.addCatalyst(category, machine);
                added++;
            }

            if (added > 0) {
                SccLog.info("analysis", "Iron Furnaces: " + added
                        + " furnace(s) without a JEI catalyst added as " + String.join(", ", categories));
            }
        } catch (Throwable ignored) {
            // Optional integration: an incompatible registry or recipe book leaves it inert.
        }
    }
}
