package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.network.CalculatorControllerBlock;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.registry.SccSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance.Attenuation;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Port of the original network hum: a bounded loop per active Calculator
 * Controller near the player. The sound switch in {@link SccSoundGate} is kept
 * as a second guard for any other hum instance.
 */
public final class SccNetworkHum {
    private static final int RANGE = 16;
    private static final int MAX = 3;
    private static final int EVERY = 20;

    private static final Map<BlockPos, Loop> RUNNING = new HashMap<>();
    private static int wait;

    private SccNetworkHum() { }

    public static void tick(Minecraft minecraft) {
        if (--wait > 0) return;
        wait = EVERY;

        Iterator<Map.Entry<BlockPos, Loop>> entries = RUNNING.entrySet().iterator();
        while (entries.hasNext()) {
            if (entries.next().getValue().isStopped()) entries.remove();
        }

        ClientLevel level = minecraft == null ? null : minecraft.level;
        if (level == null || minecraft.player == null) {
            clear();
            return;
        }
        if (!SccConfig.get().sounds || !SccConfig.get().networkHum) {
            clear();
            return;
        }
        if (RUNNING.size() >= MAX) return;

        BlockPos center = minecraft.player.blockPosition();
        int chunkX = center.getX() >> 4;
        int chunkZ = center.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                LevelChunk chunk = level.getChunk(chunkX + dx, chunkZ + dz);
                for (Map.Entry<BlockPos, ?> entry : chunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof CalculatorControllerBlockEntity)) continue;
                    BlockPos pos = entry.getKey();
                    if (RUNNING.containsKey(pos) || center.distSqr(pos) > (double) (RANGE * RANGE)) continue;
                    if (!active(level, pos)) continue;
                    Loop loop = new Loop(pos);
                    RUNNING.put(pos.immutable(), loop);
                    minecraft.getSoundManager().play(loop);
                    if (RUNNING.size() >= MAX) return;
                }
            }
        }
    }

    public static void clear() {
        for (Loop loop : RUNNING.values()) loop.halt();
        RUNNING.clear();
    }

    private static boolean active(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(CalculatorControllerBlock.ACTIVE) && state.getValue(CalculatorControllerBlock.ACTIVE);
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        private final BlockPos pos;

        private Loop(BlockPos pos) {
            super(SccSounds.NETWORK_HUM.get(), SoundSource.BLOCKS, RandomSource.create());
            this.pos = pos.immutable();
            this.looping = true;
            this.delay = 0;
            this.volume = 0.7F;
            this.pitch = 1.0F;
            this.attenuation = Attenuation.LINEAR;
            this.x = pos.getX() + 0.5;
            this.y = pos.getY() + 0.5;
            this.z = pos.getZ() + 0.5;
        }

        @Override
        public void tick() {
            Minecraft minecraft = Minecraft.getInstance();
            ClientLevel level = minecraft == null ? null : minecraft.level;
            if (level == null || minecraft.player == null) {
                halt();
            } else if (!SccConfig.get().sounds || !SccConfig.get().networkHum) {
                halt();
            } else if (level.isLoaded(pos) && active(level, pos)) {
                if (minecraft.player.distanceToSqr(x, y, z) > 576.0) halt();
            } else {
                halt();
            }
        }

        private void halt() {
            stop();
        }
    }
}
