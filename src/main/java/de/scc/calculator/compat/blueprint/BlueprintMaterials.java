package de.scc.calculator.compat.blueprint;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Agrega os materiais lidos de um blueprint (itens, blocos sem item, fluidos e
 * estados desconhecidos) e serializa o resultado no formato NBT consumido pelo
 * {@code BlueprintScreen}.
 *
 * <p>Port fiel de SCC 1.6.5; a API usada é toda vanilla, então não há adaptação
 * de plataforma. {@link StackKey} vem do bytecode original embarcado em
 * {@code src/main/resources}.</p>
 */
public final class BlueprintMaterials {
    private static final Set<Block> SILENT = Set.of(
            Blocks.STRUCTURE_VOID, Blocks.PISTON_HEAD, Blocks.MOVING_PISTON, Blocks.VOID_AIR, Blocks.CAVE_AIR);

    private BlueprintMaterials() {
    }

    static long perBlock(BlockState state) {
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE)
                && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) {
            return 2L;
        }

        for (IntegerProperty property : new IntegerProperty[]{
                BlockStateProperties.CANDLES, BlockStateProperties.PICKLES,
                BlockStateProperties.EGGS, BlockStateProperties.FLOWER_AMOUNT}) {
            if (state.hasProperty(property)) {
                return Math.max(1, state.getValue(property));
            }
        }

        return state.getBlock() == Blocks.SNOW && state.hasProperty(BlockStateProperties.LAYERS)
                ? Math.max(1, state.getValue(BlockStateProperties.LAYERS))
                : 1L;
    }

    public static final class Builder {
        private final Map<Item, Long> items = new LinkedHashMap<>();
        private final Map<String, Long> noItem = new LinkedHashMap<>();
        private final List<String> unknown = new ArrayList<>();
        private long blocks;
        private long fluids;

        public void block(BlockState state, long count) {
            if (count > 0L && state != null && !state.isAir()) {
                Block block = state.getBlock();
                if (!BlueprintMaterials.SILENT.contains(block)) {
                    this.blocks += count;
                    if (!(block instanceof LiquidBlock) && block != Blocks.BUBBLE_COLUMN) {
                        if (!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                                || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.UPPER) {
                            if (!state.hasProperty(BlockStateProperties.BED_PART)
                                    || state.getValue(BlockStateProperties.BED_PART) != BedPart.HEAD) {
                                long per = BlueprintMaterials.perBlock(state);
                                Item item = block.asItem();
                                if (item != null && item != Items.AIR) {
                                    this.item(item, count * per);
                                } else {
                                    this.noItem.merge(BuiltInRegistries.BLOCK.getKey(block).toString(), count, Long::sum);
                                }
                            }
                        }
                    } else {
                        this.fluids += count;
                    }
                }
            }
        }

        public void item(Item item, long count) {
            if (item != null && item != Items.AIR && count > 0L) {
                this.items.merge(item, count, (left, right) -> Math.min(2305843009213693951L, left + right));
            }
        }

        public void unknown(String name) {
            if (this.unknown.size() < 64) {
                this.unknown.add(name);
            }
        }

        public BlueprintMaterials.Result build(String name) {
            ArrayList<Map.Entry<Item, Long>> sorted = new ArrayList<>(this.items.entrySet());
            sorted.sort(Map.Entry.comparingByValue(Comparator.reverseOrder()));
            LinkedHashMap<Item, Long> ordered = new LinkedHashMap<>();

            for (Map.Entry<Item, Long> entry : sorted) {
                ordered.put(entry.getKey(), entry.getValue());
            }

            return new BlueprintMaterials.Result(
                    name, ordered, this.blocks, this.noItem, this.fluids, List.copyOf(this.unknown));
        }
    }

    public record Result(
            String name,
            Map<Item, Long> items,
            long blocks,
            Map<String, Long> noItem,
            long fluids,
            List<String> unknown) {
        public boolean isEmpty() {
            return this.items.isEmpty();
        }

        public CompoundTag write(int maxLines) {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", this.name);
            ListTag lines = new ListTag();
            int dropped = 0;

            for (Map.Entry<Item, Long> entry : this.items.entrySet()) {
                StackKey key = StackKey.of(entry.getKey());
                if (key != null) {
                    if (lines.size() >= maxLines) {
                        dropped++;
                    } else {
                        CompoundTag line = new CompoundTag();
                        line.putString("k", key.encode());
                        line.putLong("n", entry.getValue());
                        lines.add(line);
                    }
                }
            }

            tag.put("lines", lines);
            tag.putInt("dropped", dropped);
            tag.putLong("blocks", this.blocks);
            tag.putLong("fluids", this.fluids);
            ListTag noItems = new ListTag();

            for (Map.Entry<String, Long> entry : this.noItem.entrySet()) {
                if (noItems.size() >= 12) {
                    break;
                }

                CompoundTag block = new CompoundTag();
                block.putString("b", entry.getKey());
                block.putLong("n", entry.getValue());
                noItems.add(block);
            }

            tag.put("noitem", noItems);
            tag.putInt("unknown", this.unknown.size());
            return tag;
        }
    }
}
