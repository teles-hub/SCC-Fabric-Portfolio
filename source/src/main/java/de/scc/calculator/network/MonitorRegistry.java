package de.scc.calculator.network;

import net.minecraft.world.level.block.Block;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Registry of the blocks that behave as SCC monitors. The monitor family
 * blocks (storage, calculator and crafting) register themselves here during
 * mod initialization; wall detection and slot logic only ask
 * {@link #isMonitor(Block)} instead of hard-coding the family classes.
 *
 * <p>This class is also the template for future family registries: a single
 * static set, idempotent registration and read-only snapshots.</p>
 */
public final class MonitorRegistry {
    private static final Set<Block> MONITORS =
            Collections.synchronizedSet(new LinkedHashSet<>());

    private MonitorRegistry() { }

    /** Registers one or more monitor blocks; null entries are ignored. */
    public static void register(Block... blocks) {
        if (blocks == null) return;
        for (Block block : blocks) {
            if (block != null) MONITORS.add(block);
        }
    }

    /** Registers a whole monitor family (for example every tier of one block). */
    public static void registerAll(Collection<? extends Block> blocks) {
        if (blocks == null) return;
        for (Block block : blocks) {
            if (block != null) MONITORS.add(block);
        }
    }

    public static boolean isMonitor(Block block) {
        return block != null && MONITORS.contains(block);
    }

    /** Immutable snapshot of every registered monitor block. */
    public static Set<Block> monitors() {
        synchronized (MONITORS) {
            return Set.copyOf(MONITORS);
        }
    }

    public static int count() {
        synchronized (MONITORS) {
            return MONITORS.size();
        }
    }
}
