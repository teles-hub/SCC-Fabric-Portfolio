package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client half of the tier-upgrade animation, ported from the original
 * {@code UpgradeFxClient}. A server {@code UpgradeFxPayload} starts one shot
 * and the client tick advances it for twenty frames.
 */
public final class UpgradeFxClient {
    private static final int LENGTH = 19;
    private static final int MAX = 12;
    private static final List<Shot> RUNNING = new ArrayList<>();

    private UpgradeFxClient() {
    }

    public static void start(BlockPos pos, int from, int to) {
        if (pos == null || RUNNING.size() >= MAX) return;
        if (SccConfig.get().upgradeParticles == SccConfig.UpgradeParticles.OFF) return;
        RUNNING.add(new Shot(pos.immutable(), from, to, new int[1]));
    }

    /** Called from the Fabric client tick event. */
    public static void tick() {
        SccConfig.UpgradeParticles particles = SccConfig.get().upgradeParticles;
        if (particles == SccConfig.UpgradeParticles.OFF) {
            RUNNING.clear();
            return;
        }
        if (RUNNING.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            RUNNING.clear();
            return;
        }
        if (Minecraft.getInstance().isPaused()) return;
        boolean reduced = particles == SccConfig.UpgradeParticles.REDUCED || RUNNING.size() > 3;
        Iterator<Shot> iterator = RUNNING.iterator();
        while (iterator.hasNext()) {
            Shot shot = iterator.next();
            frame(level, shot, reduced);
            if (++shot.tick()[0] > LENGTH) iterator.remove();
        }
    }

    private static void frame(ClientLevel level, Shot shot, boolean reduced) {
        Vec3 center = Vec3.atCenterOf(shot.pos());
        int t = shot.tick()[0];
        RandomSource random = level.getRandom();
        if (t == 0) {
            emit(level, random, ParticleTypes.FLASH, center.x, center.y, center.z, 1, 0.0, 0.0, 0.0, 0.0);
            emit(level, random, ParticleTypes.EXPLOSION, center.x, center.y + 0.45, center.z, 1, 0.0, 0.0, 0.0, 0.0);
            if (!reduced) {
                emit(level, random, ParticleTypes.EXPLOSION, center.x + 0.45, center.y, center.z - 0.45, 1, 0.0, 0.0, 0.0, 0.0);
                emit(level, random, ParticleTypes.EXPLOSION, center.x - 0.45, center.y, center.z + 0.45, 1, 0.0, 0.0, 0.0, 0.0);
            }
            emit(level, random, ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z,
                    reduced ? 6 : 16, 0.3, 0.3, 0.3, 0.4);
        }

        if (t <= 7 && (!reduced || t % 2 == 0)) {
            double radius = 0.35 + t * 0.28;
            float scale = (float) (1.7 - t * 0.15);
            wave(level, center, radius, scale, shot.to(), reduced ? 6 : 12, t, !reduced);
        }

        if ((t == 6 || t == 12) && !reduced) {
            wave(level, center, 0.4, 1.4F, shot.to(), 10, 0, false);
            emit(level, random, ParticleTypes.END_ROD, center.x, center.y, center.z, 4, 0.2, 0.2, 0.2, 0.04);
        }

        if (t <= 10) {
            double y = 0.2 + t * 0.16;
            double phase = t * 1.1;
            DustColorTransitionOptions dust = fade(shot.from(), shot.to(), 1.0F);
            int count = reduced ? 1 : 3;
            for (int index = 0; index < count; index++) {
                double angle = phase + index * (Math.PI * 2.0 / 3.0);
                level.addParticle(dust, center.x + Math.cos(angle) * 0.32, center.y + y,
                        center.z + Math.sin(angle) * 0.32, 0.0, 0.0, 0.0);
            }
        }

        if (t >= 8 && t < 18 && (!reduced || t % 2 == 0)) {
            int count = reduced ? 1 : 2;
            for (int index = 0; index < count; index++) {
                double angle = t * 0.9 + index * Math.PI;
                double x = center.x + Math.cos(angle) * 1.8;
                double y = center.y + (index == 0 ? -0.3 : 0.3);
                double z = center.z + Math.sin(angle) * 1.8;
                level.addParticle(ParticleTypes.ENCHANT, x, y, z,
                        center.x - x, center.y - y, center.z - z);
            }
        }
    }

    private static void wave(ClientLevel level, Vec3 center, double radius, float scale,
                             int color, int count, int frame, boolean sphere) {
        DustColorTransitionOptions dust = fade(color, color, Math.max(0.6F, scale));
        for (int index = 0; index < count; index++) {
            double angle = (Math.PI * 2) * index / count + frame * 0.12;
            level.addParticle(dust, center.x + Math.cos(angle) * radius, center.y,
                    center.z + Math.sin(angle) * radius, 0.0, 0.0, 0.0);
        }
        if (sphere) {
            for (int index = 0; index < 6; index++) {
                double y = 1.0 - 2.0 * (index + 0.5) / 6.0;
                double ring = Math.sqrt(Math.max(0.0, 1.0 - y * y));
                double angle = Math.PI * (3.0 - Math.sqrt(5.0)) * (index + frame);
                level.addParticle(dust, center.x + Math.cos(angle) * ring * radius,
                        center.y + y * radius * 0.8,
                        center.z + Math.sin(angle) * ring * radius, 0.0, 0.0, 0.0);
            }
        }
    }

    private static void emit(ClientLevel level, RandomSource random, ParticleOptions particle,
                             double x, double y, double z, int count,
                             double spreadX, double spreadY, double spreadZ, double speed) {
        for (int index = 0; index < count; index++) {
            level.addParticle(particle,
                    x + random.nextGaussian() * spreadX,
                    y + random.nextGaussian() * spreadY,
                    z + random.nextGaussian() * spreadZ,
                    random.nextGaussian() * speed,
                    random.nextGaussian() * speed,
                    random.nextGaussian() * speed);
        }
    }

    private static DustColorTransitionOptions fade(int from, int to, float scale) {
        return new DustColorTransitionOptions(rgb(from), rgb(to), scale);
    }

    private static Vector3f rgb(int color) {
        return new Vector3f((color >> 16 & 0xFF) / 255.0F,
                (color >> 8 & 0xFF) / 255.0F,
                (color & 0xFF) / 255.0F);
    }

    private record Shot(BlockPos pos, int from, int to, int[] tick) { }
}
