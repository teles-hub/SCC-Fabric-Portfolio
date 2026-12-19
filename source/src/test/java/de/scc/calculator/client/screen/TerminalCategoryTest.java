package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalItemTags;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerminalCategoryTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        // Item tags are normally loaded from the datapack at server start; a unit
        // test has no server, so bind the tags the category predicates consult.
        Map<TagKey<Item>, List<Holder<Item>>> tags = Map.of(
                ItemTags.COAL_ORES, holders(Items.COAL_ORE),
                ItemTags.DIAMOND_ORES, holders(Items.DEEPSLATE_DIAMOND_ORE),
                ItemTags.GOLD_ORES, holders(Items.NETHER_GOLD_ORE),
                ConventionalItemTags.RAW_MATERIALS, holders(Items.RAW_IRON));
        BuiltInRegistries.ITEM.bindTags(tags);
        TerminalCategory.clearCaches();
    }

    private static List<Holder<Item>> holders(Item... items) {
        List<Holder<Item>> holders = new ArrayList<>(items.length);
        for (Item item : items) {
            holders.add(item.builtInRegistryHolder());
        }
        return holders;
    }

    private static boolean matches(TerminalCategory category, Item item) {
        return category.matches(StackKey.of(item));
    }

    @Test
    void oresMatchSeveralOreFamilies() {
        assertTrue(matches(TerminalCategory.ORES, Items.COAL_ORE));
        assertTrue(matches(TerminalCategory.ORES, Items.DEEPSLATE_DIAMOND_ORE));
        assertTrue(matches(TerminalCategory.ORES, Items.NETHER_GOLD_ORE));
    }

    @Test
    void materialsMatchRawMaterials() {
        assertTrue(matches(TerminalCategory.MATERIALS, Items.RAW_IRON));
    }

    @Test
    void gearMatchesToolsAndArmor() {
        assertTrue(matches(TerminalCategory.GEAR, Items.IRON_PICKAXE));
        assertTrue(matches(TerminalCategory.GEAR, Items.DIAMOND_SWORD));
        assertTrue(matches(TerminalCategory.GEAR, Items.IRON_HELMET));
    }

    @Test
    void blocksAndFoodMatchTheirItems() {
        assertTrue(matches(TerminalCategory.BLOCKS, Items.STONE));
        assertTrue(matches(TerminalCategory.FOOD, Items.APPLE));
    }

    @Test
    void stickIsNotAnOre() {
        assertFalse(matches(TerminalCategory.ORES, Items.STICK));
    }
}
