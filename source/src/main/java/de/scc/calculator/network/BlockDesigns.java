package de.scc.calculator.network;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtOps;
import de.scc.calculator.SuperCoolCalculator;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.stream.LongStream;

/**
 * Per-chunk storage of the Design Brush marks.
 *
 * <p>Port of the original NeoForge attachment: the data now uses Fabric's
 * {@code fabric-data-attachment-api-v1} on {@link LevelChunk} targets. The
 * attachment is persistent (same {@code p}/{@code d}/{@code b} layout used by
 * the original serializer) and synchronized to every client that tracks the
 * chunk. Break/place cleanup is done with Fabric events instead of NeoForge
 * block events, and stale marks are pruned when a chunk loads.</p>
 *
 * <p>{@link #clientSink} is kept for the client renderer (G2-8). The client
 * must call {@link #publishClient(LevelChunk)} after the synchronized
 * attachment is read (chunk load/tick) so the renderer can diff and rebuild.</p>
 */
public final class BlockDesigns {

    /** A full chunk column is 16 x 16 x 384 blocks in 1.21.1. */
    private static final int MAX_MARKS = 16 * 16 * 384;
    private static final int MAX_DESIGN = 64;
    private static final int MAX_BLOCK = 256;

    /** Long list that NBT stores as a LongArrayTag, matching the original "p" field. */
    private static final Codec<List<Long>> LONG_ARRAY = new Codec<>() {
        @Override
        public <T> DataResult<Pair<List<Long>, T>> decode(DynamicOps<T> ops, T input) {
            if (ops instanceof NbtOps && input instanceof LongArrayTag array) {
                return DataResult.success(Pair.of(Arrays.stream(array.getAsLongArray()).boxed().toList(), ops.empty()));
            }
            return ops.getStream(input).flatMap(stream -> {
                List<Long> values = new ArrayList<>();
                for (T element : stream.toList()) {
                    DataResult<Number> number = ops.getNumberValue(element);
                    if (number.error().isPresent()) {
                        return DataResult.error(() -> "Expected a numeric long array element");
                    }
                    values.add(number.result().orElseThrow().longValue());
                }
                return DataResult.success(Pair.of(List.copyOf(values), ops.empty()));
            });
        }

        @Override
        public <T> DataResult<T> encode(List<Long> input, DynamicOps<T> ops, T prefix) {
            LongStream values = input.stream().mapToLong(Long::longValue);
            if (ops instanceof NbtOps) {
                @SuppressWarnings("unchecked")
                T tag = (T) new LongArrayTag(values.toArray());
                return DataResult.success(tag);
            }
            return DataResult.success(ops.createLongList(values));
        }
    };

    /** Persistence codec, mirroring the original parallel position/design/block lists. */
    public static final Codec<Data> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            LONG_ARRAY.optionalFieldOf("p", List.of()).forGetter(Data::positions),
            Codec.STRING.listOf().optionalFieldOf("d", List.of()).forGetter(Data::designs),
            Codec.STRING.listOf().optionalFieldOf("b", List.of()).forGetter(Data::blocks)
    ).apply(instance, BlockDesigns::readData));

    /** Network codec used by the attachment sync (design max 64 chars, block id max 256). */
    public static final StreamCodec<RegistryFriendlyByteBuf, Data> STREAM_CODEC =
            StreamCodec.of(BlockDesigns::writeSync, BlockDesigns::readSync);

    public static final AttachmentType<Data> TYPE = AttachmentRegistry.create(
            SuperCoolCalculator.id("block_designs"),
            builder -> builder
                    .persistent(CODEC)
                    .syncWith(STREAM_CODEC, AttachmentSyncPredicate.all()));

    /** Client-side receiver; set by the renderer (G2-8). Never called on the server. */
    public static volatile BiConsumer<ChunkPos, Map<Long, Mark>> clientSink = (pos, marks) -> { };

    private static boolean initialized;

    private BlockDesigns() {
    }

    /**
     * Registers the attachment (by touching {@link #TYPE}) and the Fabric event
     * listeners. Must run once during mod initialization, before any world loads.
     */
    public static synchronized void init() {
        if (initialized) return;
        initialized = true;
        Objects.requireNonNull(TYPE, "block_designs attachment");
        ServerChunkEvents.CHUNK_LOAD.register(BlockDesigns::onChunkLoad);
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (world instanceof ServerLevel level) clear(level, pos);
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world instanceof ServerLevel level) onUseBlock(level, player, hand, hit);
            return InteractionResult.PASS;
        });
    }

    /** True for non-air blocks registered under the {@code scc} namespace. */
    public static boolean paintable(BlockState state) {
        return !state.isAir()
                && "scc".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace());
    }

    /** The design stored at {@code pos}, or null when absent or the block changed. */
    @Nullable
    public static String get(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        Data data = attachment(level.getChunkAt(pos));
        Mark mark = data == null ? null : data.map.get(pos.asLong());
        return mark != null && mark.matches(level.getBlockState(pos)) ? mark.design() : null;
    }

    private static boolean marked(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        Data data = attachment(level.getChunkAt(pos));
        return data != null && data.map.containsKey(pos.asLong());
    }

    /** Paints {@code design} at {@code pos}; a null design removes the mark. */
    public static void set(ServerLevel level, BlockPos pos, @Nullable String design) {
        if (!level.isLoaded(pos)) return;
        LevelChunk chunk = level.getChunkAt(pos);
        Data data = attachment(chunk);
        if (data == null) {
            if (design == null) return;
            data = new Data();
        }
        Mark mark = design == null ? null : new Mark(design,
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
        Mark previous = mark == null ? data.map.remove(pos.asLong()) : data.map.put(pos.asLong(), mark);
        if (!Objects.equals(previous, mark)) {
            // setAttached marks the chunk dirty and synchronizes the new value;
            // removing the attachment when the map is empty keeps saved chunks clean.
            setAttachment(chunk, data.map.isEmpty() ? null : data);
        }
    }

    /**
     * Removes a mark at {@code pos}. Exposed so SCC blocks can call it from
     * {@code onPlace}/{@code onRemove}; the Fabric listeners below already
     * cover player break/place when {@link #init()} is registered.
     */
    public static void clear(ServerLevel level, BlockPos pos) {
        if (marked(level, pos)) set(level, pos, null);
    }

    /** Forwards the synchronized attachment of a client chunk to {@link #clientSink}. */
    public static void publishClient(LevelChunk chunk) {
        Data data = attachment(chunk);
        clientSink.accept(chunk.getPos(), data == null ? Map.of() : Map.copyOf(data.map));
    }

    private static void onChunkLoad(ServerLevel level, LevelChunk chunk) {
        Data data = attachment(chunk);
        if (data == null || data.map.isEmpty()) return;
        boolean changed = data.map.entrySet().removeIf(entry ->
                !entry.getValue().matches(chunk.getBlockState(BlockPos.of(entry.getKey()))));
        if (changed) {
            setAttachment(chunk, data.map.isEmpty() ? null : data);
        }
    }

    /**
     * Reads the attachment through {@link AttachmentTarget}. The explicit cast
     * keeps the code compiling whether or not Loom's dependency interface
     * injection is enabled for the Fabric API modules.
     */
    @Nullable
    private static Data attachment(LevelChunk chunk) {
        return ((AttachmentTarget) chunk).getAttached(TYPE);
    }

    private static void setAttachment(LevelChunk chunk, @Nullable Data data) {
        ((AttachmentTarget) chunk).setAttached(TYPE, data);
    }

    private static void onUseBlock(ServerLevel level, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(player.getItemInHand(hand).getItem() instanceof BlockItem)) return;
        BlockPos pos = hit.getBlockPos();
        if (!level.getBlockState(pos).canBeReplaced()) pos = pos.relative(hit.getDirection());
        if (!marked(level, pos)) return;
        BlockPos target = pos.immutable();
        BlockState before = level.getBlockState(target);
        // The place happens after this callback; verify on the next task so a
        // failed placement keeps the mark (equivalent to NeoForge EntityPlaceEvent).
        level.getServer().execute(() -> {
            if (!level.isLoaded(target)) return;
            BlockState after = level.getBlockState(target);
            if (!after.equals(before) && marked(level, target)) set(level, target, null);
        });
    }

    private static Data readData(List<Long> positions, List<String> designs, List<String> blocks) {
        Data data = new Data();
        int size = Math.min(positions.size(), Math.min(designs.size(), blocks.size()));
        for (int index = 0; index < size; index++) {
            Long pos = positions.get(index);
            if (pos != null) data.map.put(pos, new Mark(designs.get(index), blocks.get(index)));
        }
        return data;
    }

    private static void writeSync(RegistryFriendlyByteBuf buffer, Data data) {
        buffer.writeVarInt(data.map.size());
        for (Map.Entry<Long, Mark> entry : data.map.entrySet()) {
            buffer.writeLong(entry.getKey());
            buffer.writeUtf(entry.getValue().design(), MAX_DESIGN);
            buffer.writeUtf(entry.getValue().block(), MAX_BLOCK);
        }
    }

    private static Data readSync(RegistryFriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_MARKS) {
            throw new IllegalArgumentException("Invalid SCC block design count: " + size);
        }
        Data data = new Data();
        for (int index = 0; index < size; index++) {
            long pos = buffer.readLong();
            String design = buffer.readUtf(MAX_DESIGN);
            String block = buffer.readUtf(MAX_BLOCK);
            data.map.put(pos, new Mark(design, block));
        }
        return data;
    }

    /** Mutable attachment value; replaced through {@code setAttached} after every change. */
    public static final class Data {
        final Map<Long, Mark> map = new HashMap<>();

        public Map<Long, Mark> view() {
            return Collections.unmodifiableMap(this.map);
        }

        List<Long> positions() {
            return List.copyOf(this.map.keySet());
        }

        List<String> designs() {
            return this.map.values().stream().map(Mark::design).toList();
        }

        List<String> blocks() {
            return this.map.values().stream().map(Mark::block).toList();
        }
    }

    public record Mark(String design, String block) {
        public boolean matches(BlockState state) {
            return this.block.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        }
    }
}
