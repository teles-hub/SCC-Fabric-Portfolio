package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the original {@code Multiblock} helper used by the Great
 * Crafter. A core scans its lattice ring and corner spires, reports what is
 * missing and flips the shared {@code formed} state on the parts.
 */
public final class SccMultiblock {
    public static final int MAX_REACH = 3;
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");

    private SccMultiblock() { }

    public static int reach(int size) {
        return size / 2;
    }

    public static int pillarHeight(int size) {
        return size >= 5 ? 2 : 1;
    }

    public static int units(int size) {
        return size * size;
    }

    /** Core position for a formed lattice or spire part, or null. */
    @Nullable
    public static BlockPos coreFor(Level level, BlockPos part) {
        if (level == null || part == null) return null;
        BlockState state = level.getBlockState(part);
        if (state.getBlock() instanceof SccMultiblockDeckBlock) return coreForDeck(level, part);
        if (state.getBlock() instanceof SccMultiblockPillarBlock) return coreForPillar(level, part);
        return null;
    }

    @Nullable
    public static Survey survey(Level level, BlockPos corePos, Core core) {
        int size = core.multiblockSize();
        int reach = reach(size);
        int decks = 0;
        int pillars = 0;
        BlockPos first = null;
        boolean firstPillar = false;

        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos pos = corePos.offset(x, 0, z);
                if (!level.isLoaded(pos)) return null;
                if (!core.isDeck(level.getBlockState(pos).getBlock())) {
                    decks++;
                    if (first == null) first = pos.immutable();
                }
            }
        }

        for (int x = -reach; x <= reach; x += 2 * reach) {
            for (int z = -reach; z <= reach; z += 2 * reach) {
                for (int y = 1; y <= pillarHeight(size); y++) {
                    BlockPos pos = corePos.offset(x, y, z);
                    if (!core.isPillar(level.getBlockState(pos).getBlock())) {
                        pillars++;
                        if (first == null) {
                            first = pos.immutable();
                            firstPillar = true;
                        }
                    }
                }
            }
        }

        boolean blocked = false;
        int radius = reach + 2;
        for (int x = -radius; x <= radius && !blocked; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos pos = corePos.offset(x, 0, z);
                if (!level.isLoaded(pos)) continue;
                Block block = level.getBlockState(pos).getBlock();
                int other = block instanceof SccGreatCrafterBlock great ? great.multiblockSize() : 0;
                if (other > 0) {
                    int overlap = reach + reach(other);
                    if (Math.abs(x) <= overlap && Math.abs(z) <= overlap) {
                        blocked = true;
                        break;
                    }
                }
            }
        }

        return new Survey(decks, pillars, first, firstPillar, blocked);
    }

    public static void applyFormed(Level level, BlockPos corePos, Core core, boolean formed) {
        int size = core.multiblockSize();
        int reach = reach(size);
        if (reach <= 0) return;

        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos pos = corePos.offset(x, 0, z);
                if (core.isDeck(level.getBlockState(pos).getBlock())) setFormed(level, pos, formed);
            }
        }

        for (int x = -reach; x <= reach; x += 2 * reach) {
            for (int z = -reach; z <= reach; z += 2 * reach) {
                for (int y = 1; y <= pillarHeight(size); y++) {
                    BlockPos pos = corePos.offset(x, y, z);
                    if (core.isPillar(level.getBlockState(pos).getBlock())) setFormed(level, pos, formed);
                }
            }
        }

        setFormed(level, corePos, formed);
    }

    public static void unform(Level level, BlockPos corePos, Core core) {
        int size = core.multiblockSize();
        int reach = reach(size);
        if (reach <= 0) return;

        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos pos = corePos.offset(x, 0, z);
                if (core.isDeck(level.getBlockState(pos).getBlock())) setFormed(level, pos, false);
            }
        }

        for (int x = -reach; x <= reach; x += 2 * reach) {
            for (int z = -reach; z <= reach; z += 2 * reach) {
                for (int y = 1; y <= pillarHeight(size); y++) {
                    BlockPos pos = corePos.offset(x, y, z);
                    if (core.isPillar(level.getBlockState(pos).getBlock())) setFormed(level, pos, false);
                }
            }
        }
    }

    private static void setFormed(Level level, BlockPos pos, boolean formed) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(FORMED)) return;
        if (state.getValue(FORMED) == formed) {
            if (formed && state.getBlock() instanceof SccMultiblockDeckBlock) {
                BlockState linked = SccMultiblockDeckBlock.withLinks(state, level, pos);
                if (linked != state) level.setBlock(pos, linked, 3);
            }
            return;
        }
        BlockState updated = state.setValue(FORMED, formed);
        if (state.getBlock() instanceof SccMultiblockDeckBlock) {
            updated = SccMultiblockDeckBlock.withLinks(updated, level, pos);
        }
        level.setBlock(pos, updated, 3);
    }

    @Nullable
    public static BlockPos coreForDeck(BlockGetter level, BlockPos part) {
        BlockState state = level.getBlockState(part);
        if (!state.hasProperty(FORMED) || !state.getValue(FORMED)) return null;
        for (int x = -MAX_REACH; x <= MAX_REACH; x++) {
            for (int z = -MAX_REACH; z <= MAX_REACH; z++) {
                if (x == 0 && z == 0) continue;
                BlockPos core = part.offset(x, 0, z);
                if (level.getBlockState(core).getBlock() instanceof Core candidate
                        && candidate.isDeck(state.getBlock())) {
                    int reach = reach(candidate.multiblockSize());
                    if (Math.abs(x) <= reach && Math.abs(z) <= reach) return core.immutable();
                }
            }
        }
        return null;
    }

    @Nullable
    public static BlockPos coreForPillar(BlockGetter level, BlockPos part) {
        BlockState state = level.getBlockState(part);
        if (!state.hasProperty(FORMED) || !state.getValue(FORMED)) return null;
        for (int y = 1; y <= 2; y++) {
            for (int distance = 1; distance <= MAX_REACH; distance++) {
                if (y > pillarHeight(distance * 2 + 1)) continue;
                for (int sx = -1; sx <= 1; sx += 2) {
                    for (int sz = -1; sz <= 1; sz += 2) {
                        BlockPos core = part.offset(sx * distance, -y, sz * distance);
                        if (level.getBlockState(core).getBlock() instanceof Core candidate
                                && reach(candidate.multiblockSize()) == distance
                                && candidate.isPillar(state.getBlock())) {
                            return core.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    public interface Core {
        int multiblockSize();
        boolean isDeck(Block block);
        boolean isPillar(Block block);
    }

    public record Survey(int decks, int pillars, @Nullable BlockPos first,
                         boolean firstPillar, boolean blocked) {
        public boolean complete() {
            return decks == 0 && pillars == 0 && !blocked;
        }
    }
}
