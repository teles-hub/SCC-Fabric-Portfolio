package de.scc.calculator.network;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps every node of a scanned component to the shared topology result, so a
 * second origin inside the same component can rebuild its view without walking
 * the graph again. Origin-dependent data stays in {@link SccNetworkView}.
 */
final class SccTopologyIndex {
    private final Map<BlockPos, SccNetworkTopology.Result> byNode = new HashMap<>();

    void put(SccNetworkTopology.Result topology) {
        for (SccNetworkTopology.Node node : topology.nodes()) {
            byNode.put(pos(node), topology);
        }
    }

    SccNetworkTopology.Result get(BlockPos pos) {
        return byNode.get(pos);
    }

    void clear() {
        byNode.clear();
    }

    int size() {
        return byNode.size();
    }

    private static BlockPos pos(SccNetworkTopology.Node node) {
        return new BlockPos(node.position().x(), node.position().y(), node.position().z());
    }
}
