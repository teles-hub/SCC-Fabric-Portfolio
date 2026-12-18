package de.scc.calculator.network;

import de.scc.calculator.registry.SccNetworkBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure state-helper rules shared by every wall panel. */
class SccPanelPropsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void defaultsClearsPanelFlags() {
        BlockState screen = MonitorBlocks.CALCULATOR_MONITOR.get().defaultBlockState()
                .setValue(SccPanelProps.NECK, true).setValue(SccPanelProps.FLIPPED, true);
        BlockState cleared = SccPanelProps.defaults(screen);
        assertFalse(cleared.getValue(SccPanelProps.NECK));
        assertFalse(cleared.getValue(SccPanelProps.FLIPPED));
    }

    @Test
    void inHostOnlyAddsTheNeckOnACableAndNeverWhenFlipped() {
        BlockState screen = MonitorBlocks.CALCULATOR_MONITOR.get().defaultBlockState();
        assertTrue(SccPanelProps.inHost(screen, true).getValue(SccPanelProps.NECK));
        assertFalse(SccPanelProps.inHost(screen, false).getValue(SccPanelProps.NECK));
        BlockState flipped = screen.setValue(SccPanelProps.FLIPPED, true);
        assertFalse(SccPanelProps.inHost(flipped, true).getValue(SccPanelProps.NECK));

        BlockState connector = SccNetworkBlocks.STORAGE_CONNECTOR.get().defaultBlockState();
        assertTrue(SccPanelProps.inHost(connector, true).getValue(SccPanelProps.NECK));
    }

    @Test
    void thicknessDistinguishesMonitorsAndConnectorsFromPlainPanels() {
        assertEquals(3, SccPanelProps.thickness(SccNetworkBlocks.STORAGE_CONNECTOR.get().defaultBlockState()));
        assertEquals(3, SccPanelProps.thickness(MonitorBlocks.CALCULATOR_MONITOR.get().defaultBlockState()));
        assertEquals(3, SccPanelProps.thickness(MonitorBlocks.STORAGE_MONITOR.get().defaultBlockState()));
        assertEquals(3, SccPanelProps.thickness(MonitorBlocks.CRAFTING_MONITOR.get().defaultBlockState()));
        assertEquals(2, SccPanelProps.thickness(SccNetworkBlocks.WALL_TERMINAL.get().defaultBlockState()));
        assertEquals(2, SccPanelProps.thickness(SccNetworkBlocks.WALL_REDSTONE_EMITTER.get().defaultBlockState()));
    }

    @Test
    void drawnFacingLooksBackAtTheInstallationSide() {
        for (Direction direction : Direction.values()) {
            assertEquals(direction.getOpposite(), SccPanelProps.drawnFacing(direction));
        }
    }

    @Test
    void storageConnectorPointsAtTheClickedInventoryAndExposesEveryOtherFace() {
        BlockPos pos = new BlockPos(10, 64, -3);
        for (Direction facing : Direction.values()) {
            BlockState state = SccNetworkBlocks.STORAGE_CONNECTOR.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, facing);
            SccStorageConnectorBlockEntity connector = new SccStorageConnectorBlockEntity(pos, state);
            assertEquals(pos.relative(facing), connector.storagePos(),
                    "storage target for facing " + facing);
            assertFalse(connector.canConnect(facing), "storage face must not expose the network");
            for (Direction other : Direction.values()) {
                if (other == facing) continue;
                assertTrue(connector.canConnect(other), "face " + other + " must connect at " + facing);
            }
        }
    }

    @Test
    void storeKeysForTheSameInventoryAreEqual() {
        SccStorageConnectorBlockEntity.StoreKey first =
                new SccStorageConnectorBlockEntity.StoreKey(net.minecraft.world.level.Level.OVERWORLD,
                        new BlockPos(1, 2, 3), Direction.NORTH);
        SccStorageConnectorBlockEntity.StoreKey second =
                new SccStorageConnectorBlockEntity.StoreKey(net.minecraft.world.level.Level.OVERWORLD,
                        new BlockPos(1, 2, 3), Direction.NORTH);
        SccStorageConnectorBlockEntity.StoreKey otherFace =
                new SccStorageConnectorBlockEntity.StoreKey(net.minecraft.world.level.Level.OVERWORLD,
                        new BlockPos(1, 2, 3), null);
        assertEquals(first, second);
        assertFalse(first.equals(otherFace));
    }
}
