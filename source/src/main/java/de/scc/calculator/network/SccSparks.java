package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/** Small server-side particle accents for machine activity, as in the original. */
public final class SccSparks {
    private static final Vector3f CYAN = new Vector3f(0.373F, 0.788F, 0.973F);
    private static final DustParticleOptions DUST = new DustParticleOptions(CYAN, 0.7F);

    private SccSparks() { }

    public static void idle(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return;
        try {
            double x = pos.getX() + 0.2 + server.random.nextDouble() * 0.6;
            double z = pos.getZ() + 0.2 + server.random.nextDouble() * 0.6;
            server.sendParticles(DUST, x, pos.getY() + 1.02, z, 1, 0.0, 0.0, 0.0, 0.0);
        } catch (Throwable error) {
            SccLog.caught("spark", "idle particle", error);
        }
    }

    public static void done(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return;
        try {
            server.sendParticles(DUST, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                    8, 0.22, 0.12, 0.22, 0.02);
            server.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                    1, 0.05, 0.05, 0.05, 0.01);
        } catch (Throwable error) {
            SccLog.caught("spark", "completion particle", error);
        }
    }
}
