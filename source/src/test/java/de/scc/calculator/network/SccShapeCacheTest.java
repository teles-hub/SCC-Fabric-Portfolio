package de.scc.calculator.network;

import de.scc.calculator.registry.SccNetworkBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Geometry caches must reuse equal shapes and still react to state changes. */
class SccShapeCacheTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void cableShapeIsReusedPerArmMaskAndFollowsTheArms() {
        BlockState base = SccNetworkBlocks.CABLE.get().defaultBlockState();
        VoxelShape plain = base.getShape(null, null);
        assertSame(plain, base.getShape(null, null), "plain cable shape must be cached");

        BlockState north = base.setValue(SccCableBlock.NORTH, true);
        VoxelShape armed = north.getShape(null, null);
        assertSame(armed, north.getShape(null, null), "armed cable shape must be cached");
        assertNotSame(plain, armed, "a different arm mask needs a different shape");

        assertFalse(contains(plain, 0.5D, 0.5D, 0.25D));
        assertTrue(contains(armed, 0.5D, 0.5D, 0.25D));
    }

    @Test
    void busShapeIsCachedForTheSameStateAndParts() {
        BlockState state = SccNetworkBlocks.CABLE_BUS.get().defaultBlockState();
        SccCableBusBlockEntity bus = new SccCableBusBlockEntity(BlockPos.ZERO, state);
        VoxelShape cached = bus.cachedShape(state);
        assertSame(cached, bus.cachedShape(state), "same state and parts must reuse the shape");

        BlockState armed = state.setValue(SccCableBusBlock.propertyFor(Direction.UP), true);
        VoxelShape other = bus.cachedShape(armed);
        assertNotSame(cached, other, "a changed bus state needs a new shape");
        assertTrue(contains(other, 0.5D, 0.75D, 0.5D));
    }

    private static boolean contains(VoxelShape shape, double x, double y, double z) {
        for (AABB box : shape.toAabbs()) {
            if (x >= box.minX && x <= box.maxX && y >= box.minY && y <= box.maxY
                    && z >= box.minZ && z <= box.maxZ) {
                return true;
            }
        }
        return false;
    }
}
