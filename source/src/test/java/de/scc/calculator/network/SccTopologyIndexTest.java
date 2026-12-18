package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared topology index must serve every node of one component. */
class SccTopologyIndexTest {
    @Test
    void sharesOneTopologyAcrossEveryNodeOfTheComponent() {
        SccNetworkTopology.Result result = new SccNetworkTopology.Result(
                List.of(node(0, 0, 0), node(1, 0, 0), node(0, 1, 0)), false);
        SccTopologyIndex index = new SccTopologyIndex();
        index.put(result);

        assertSame(result, index.get(new BlockPos(0, 0, 0)));
        assertSame(result, index.get(new BlockPos(1, 0, 0)));
        assertSame(result, index.get(new BlockPos(0, 1, 0)));
        assertNull(index.get(new BlockPos(9, 9, 9)));
        assertEquals(3, index.size());

        index.clear();
        assertNull(index.get(new BlockPos(0, 0, 0)));
    }

    @Test
    void truncationSurvivesTheSharing() {
        SccNetworkTopology.Result result = new SccNetworkTopology.Result(
                List.of(node(4, 5, 6)), true);
        SccTopologyIndex index = new SccTopologyIndex();
        index.put(result);

        assertTrue(index.get(new BlockPos(4, 5, 6)).truncated());
    }

    private static SccNetworkTopology.Node node(int x, int y, int z) {
        return new SccNetworkTopology.Node(new SccNetworkTopology.Cell(x, y, z),
                SccNetworkTopology.Kind.CABLE, "", SccNetworkTopology.ALL_PORTS, true);
    }
}
