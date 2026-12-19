package de.scc.calculator.compat.blueprint;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Leitura de arquivos de blueprint: estrutura vanilla (.nbt), litematica
 * (.litematic) e WorldEdit/Sponge (.schem/.schematic), além da classificação
 * por extensão usada pela tela.
 *
 * <p>Port fiel de SCC 1.7.1. Todas as APIs usadas existem no Minecraft 1.21.1
 * Fabric com mappings oficiais, então não há adaptação de plataforma; apenas
 * {@code NbtUtils.readBlockState}/{@code BlockStateParser} recebem o lookup de
 * blocos do registry.</p>
 */
public final class BlueprintFiles {
    public static final long MAX_FILE = 67108864L;
    private static final int MAX_PALETTE_INDEX = 1 << 20;

    private BlueprintFiles() {
    }

    @Nullable
    public static String kind(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".litematic")) {
            return "litematica";
        } else if (name.endsWith(".nbt")) {
            return "structure";
        } else if (name.endsWith(".schem") || name.endsWith(".schematic")) {
            return "worldedit";
        } else {
            return !name.endsWith(".txt") && !name.endsWith(".csv") ? null : "list";
        }
    }

    public static BlueprintMaterials.Result read(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE) {
            throw new IOException("file too large");
        }

        CompoundTag tag = readNbt(path);
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf(46);
        if (dot > 0) {
            name = name.substring(0, dot);
        }

        return read(tag, name);
    }

    static CompoundTag readNbt(Path path) throws IOException {
        try {
            return NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException compressedFailure) {
            try (
                    InputStream input = Files.newInputStream(path);
                    DataInputStream data = new DataInputStream(input)
            ) {
                return NbtIo.read(data, NbtAccounter.unlimitedHeap());
            } catch (IOException | RuntimeException rawFailure) {
                throw new IOException("not an NBT file: " + compressedFailure.getMessage());
            }
        }
    }

    public static BlueprintMaterials.Result read(CompoundTag tag, String name) throws IOException {
        BlueprintMaterials.Builder builder = new BlueprintMaterials.Builder();
        if (tag.contains("Regions", 10)) {
            String named = tag.getCompound("Metadata").getString("Name").strip();
            if (!named.isEmpty()) {
                name = named;
            }

            litematic(tag.getCompound("Regions"), builder);
        } else if (tag.contains("blocks", 9)) {
            structure(tag, builder);
        } else if (tag.contains("Schematic", 10)) {
            sponge(tag.getCompound("Schematic"), builder);
        } else {
            if (!tag.contains("Palette", 10) && !tag.contains("Blocks", 10)) {
                throw new IOException("unknown blueprint format");
            }

            sponge(tag, builder);
        }

        return builder.build(name);
    }

    private static void structure(CompoundTag tag, BlueprintMaterials.Builder builder) {
        ListTag palette = tag.contains("palettes", 9) ? tag.getList("palettes", 9).getList(0) : tag.getList("palette", 10);
        long[] counts = new long[palette.size()];
        ListTag blocks = tag.getList("blocks", 10);

        for (int index = 0; index < blocks.size(); index++) {
            int state = blocks.getCompound(index).getInt("state");
            if (state >= 0 && state < counts.length) {
                counts[state]++;
            }
        }

        for (int index = 0; index < counts.length; index++) {
            if (counts[index] > 0L) {
                addState(palette.getCompound(index), counts[index], builder);
            }
        }
    }

    private static void litematic(CompoundTag regions, BlueprintMaterials.Builder builder) {
        for (String regionName : regions.getAllKeys()) {
            CompoundTag region = regions.getCompound(regionName);
            ListTag palette = region.getList("BlockStatePalette", 10);
            long[] states = region.getLongArray("BlockStates");
            CompoundTag size = region.getCompound("Size");
            long volume = (long) Math.abs(size.getInt("x")) * Math.abs(size.getInt("y")) * Math.abs(size.getInt("z"));
            if (!palette.isEmpty() && states.length != 0 && volume > 0L) {
                int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                long mask = (1L << bits) - 1L;
                volume = Math.min(volume, states.length * 64L / bits);
                long[] counts = new long[palette.size()];

                for (long index = 0L; index < volume; index++) {
                    long bit = index * bits;
                    int first = (int) (bit >> 6);
                    int last = (int) ((index + 1L) * bits - 1L >> 6);
                    int offset = (int) (bit & 63L);
                    long value;
                    if (first == last) {
                        value = states[first] >>> offset & mask;
                    } else {
                        value = (states[first] >>> offset | states[last] << 64 - offset) & mask;
                    }

                    if (value < counts.length) {
                        counts[(int) value]++;
                    }
                }

                for (int index = 0; index < counts.length; index++) {
                    if (counts[index] > 0L) {
                        addState(palette.getCompound(index), counts[index], builder);
                    }
                }
            }
        }
    }

    private static void sponge(CompoundTag tag, BlueprintMaterials.Builder builder) throws IOException {
        CompoundTag palette;
        byte[] data;
        if (tag.contains("Blocks", 10)) {
            CompoundTag blocks = tag.getCompound("Blocks");
            palette = blocks.getCompound("Palette");
            data = blocks.getByteArray("Data");
        } else {
            palette = tag.getCompound("Palette");
            data = tag.getByteArray("BlockData");
        }

        if (palette.isEmpty()) {
            throw new IOException("old MCEdit schematic (numeric IDs) - not supported");
        }

        int largest = 0;

        for (String key : palette.getAllKeys()) {
            largest = Math.max(largest, palette.getInt(key));
        }

        // largest is a file-controlled array index: cap it so a hostile palette cannot force a huge allocation.
        if (largest >= MAX_PALETTE_INDEX) {
            throw new IOException("palette index out of range: " + largest);
        }

        long[] counts = new long[largest + 1];
        int cursor = 0;

        while (cursor < data.length) {
            int value = 0;
            byte shift = 0;

            byte current;
            do {
                current = data[cursor++];
                value |= (current & 127) << shift;
                shift += 7;
            } while ((current & 128) != 0 && cursor < data.length && shift < 35);

            if (value >= 0 && value < counts.length) {
                counts[value]++;
            }
        }

        for (String key : palette.getAllKeys()) {
            long count = counts[palette.getInt(key)];
            if (count > 0L) {
                try {
                    BlockState state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), key, false).blockState();
                    builder.block(state, count);
                } catch (Exception ignored) {
                    builder.unknown(key);
                }
            }
        }
    }

    private static void addState(CompoundTag stateTag, long count, BlueprintMaterials.Builder builder) {
        String name = stateTag.getString("Name");
        ResourceLocation id = ResourceLocation.tryParse(name);
        if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
            builder.block(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), stateTag), count);
        } else {
            if (!name.isEmpty() && !name.endsWith(":air")) {
                builder.unknown(name);
            }
        }
    }
}
