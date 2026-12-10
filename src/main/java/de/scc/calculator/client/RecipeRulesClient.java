package de.scc.calculator.client;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.CraftSim;
import de.scc.calculator.network.RecipeRules;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.payload.RecipeRulePayload;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of the terminal recipe-rule editor, ported from SCC 1.6.5.
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code TerminalMenu}/{@code CraftingTerminalMenu} became the shared
 *       {@link SccTerminalView} interface implemented by both Fabric menus.</li>
 *   <li>{@code SccBig.toServer} lives in {@link SccBigClient}; {@link #send(String)}
 *       sends the ported {@link RecipeRulePayload} and keeps the original local
 *       preview.</li>
 *   <li>{@code SccNotice} is ported, so {@link #preferMaterial(StackKey)} shows
 *       the original corner notice again.</li>
 *   <li>{@code migrateOnce(TerminalBlockEntity)} is omitted: it needs the
 *       original terminal access and the Fabric terminal snapshot has no
 *       controller rules to migrate.</li>
 * </ul>
 */
public final class RecipeRulesClient {
    private RecipeRulesClient() {
    }

    public static boolean atTerminal() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.containerMenu instanceof SccTerminalView;
    }

    public static void send(String op) {
        SccBigClient.toServer(new RecipeRulePayload(op));
        CraftSim.previewRule(op);
    }

    public static void pickRecipe(StackKey item, @Nullable String recipeId) {
        if (atTerminal() && item != null) {
            send("pick\t" + item.encode() + "\t" + (recipeId == null ? "" : recipeId));
        }
    }

    public static void pickMachine(String machine, @Nullable String recipeId) {
        if (atTerminal() && machine != null) {
            send("pick\t@" + machine + "\t" + (recipeId == null ? "" : recipeId));
        }
    }

    public static void toggleNever(StackKey item, String entry) {
        if (atTerminal() && item != null) {
            boolean add = !CraftSim.netRules().forbidsRecipe(item, entry);
            send("never\t" + item.encode() + "\t" + entry + "\t" + (add ? "1" : "0"));
        }
    }

    public static void toggleNeverRecipe(StackKey item, String recipeId) {
        if (atTerminal() && item != null && recipeId != null) {
            boolean add = !CraftSim.netRules().forbidsRecipeId(item, recipeId);
            send("never\t" + item.encode() + "\t" + RecipeRules.recipeEntry(recipeId) + "\t" + (add ? "1" : "0"));
        }
    }

    public static void front(StackKey item, String entry) {
        if (atTerminal() && item != null) {
            send("front\t" + item.encode() + "\t" + entry);
        }
    }

    public static void preferMaterial(StackKey item) {
        if (atTerminal() && item != null) {
            send("front\t~*\t" + item.encode());
            SccNotice.show(item.display(),
                    Component.translatable("scc.msg.material.preferred", item.display().getHoverName()), true);
        }
    }

    public static Component summary(RecipeRules.Rule rule, Function<String, String> names) {
        MutableComponent summary = Component.empty();
        boolean any = false;
        if (!rule.order().isEmpty()) {
            StringBuilder order = new StringBuilder();
            for (int index = 0; index < rule.order().size(); index++) {
                if (index > 0) {
                    order.append(", ");
                }
                order.append(index + 1).append(' ').append(names.apply(rule.order().get(index)));
            }
            summary.append(Component.translatable("scc.gui.reciperules.order", order.toString()));
            any = true;
        }
        if (!rule.never().isEmpty()) {
            StringBuilder never = new StringBuilder();
            for (int index = 0; index < rule.never().size(); index++) {
                if (index > 0) {
                    never.append(", ");
                }
                String entry = rule.never().get(index);
                never.append(RecipeRules.isRecipeEntry(entry) ? RecipeRules.recipeEntryName(entry) : names.apply(entry));
            }
            if (any) {
                summary.append("  ·  ");
            }
            summary.append(Component.translatable("scc.gui.reciperules.never", never.toString()));
            any = true;
        }
        if (!any && !rule.pick().isEmpty()) {
            summary.append(Component.translatable("scc.gui.reciperules.pickonly"));
        }
        return summary;
    }
}
