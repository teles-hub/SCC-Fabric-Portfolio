package de.scc.calculator.network;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Exact, data-driven ore tag resolution used by the quarry survey/UI.
 *
 * <p>Only tag ids that exist in the active modpack are listed. Cobblemon's
 * {@code c:ores} tag references each {@code cobblemon:*_stone_ores} tag, so the
 * quarry resolves both the aggregating tag and the exact stone-family tags.</p>
 */
public final class QuarryOreTags {
    public static final TagKey<Block> COMMON_ORES = tag("c", "ores");

    private static final List<TagKey<Block>> TAGS = List.of(
            BlockTags.COAL_ORES, BlockTags.IRON_ORES, BlockTags.COPPER_ORES,
            BlockTags.GOLD_ORES, BlockTags.REDSTONE_ORES, BlockTags.LAPIS_ORES,
            BlockTags.DIAMOND_ORES, BlockTags.EMERALD_ORES,
            COMMON_ORES,
            tag("c", "ores_in_ground/stone"),
            tag("c", "ores_in_ground/deepslate"),
            tag("c", "ores_in_ground/netherrack"),
            tag("cobblemon", "fire_stone_ores"),
            tag("cobblemon", "water_stone_ores"),
            tag("cobblemon", "thunder_stone_ores"),
            tag("cobblemon", "leaf_stone_ores"),
            tag("cobblemon", "moon_stone_ores"),
            tag("cobblemon", "sun_stone_ores"),
            tag("cobblemon", "shiny_stone_ores"),
            tag("cobblemon", "dawn_stone_ores"),
            tag("cobblemon", "dusk_stone_ores"),
            tag("cobblemon", "ice_stone_ores"));

    private QuarryOreTags() { }

    public static List<TagKey<Block>> tags() { return TAGS; }

    public static boolean isOre(BlockState state) {
        if (state == null || state.isAir()) return false;
        for (TagKey<Block> tag : TAGS) {
            if (state.is(tag)) return true;
        }
        return false;
    }

    private static TagKey<Block> tag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }
}
