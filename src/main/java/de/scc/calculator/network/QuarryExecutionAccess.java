package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Objects;

/**
 * Explicit seam for the bounded quarry extraction engine.
 *
 * <p>{@link QuarryRuntime#install()} registers the real engine during SCC
 * initialization. If that registration is absent the block remains paused, so
 * a UI toggle cannot imply that an unimplemented mining pipeline is active.</p>
 */
public final class QuarryExecutionAccess {
    private static volatile Engine engine;

    private QuarryExecutionAccess() { }

    public static void register(Engine value) { engine = Objects.requireNonNull(value, "engine"); }
    public static boolean available() { return engine != null; }

    public static void tick(ServerLevel level, BlockPos pos, StarQuarryBlockEntity quarry) {
        Engine current = engine;
        if (current != null) current.tick(level, pos, quarry);
    }

    public static void clearForTests() { engine = null; }

    @FunctionalInterface
    public interface Engine {
        void tick(ServerLevel level, BlockPos pos, StarQuarryBlockEntity quarry);
    }
}
