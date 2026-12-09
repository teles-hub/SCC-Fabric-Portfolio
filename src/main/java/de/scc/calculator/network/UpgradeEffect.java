package de.scc.calculator.network;

import de.scc.calculator.network.payload.UpgradeFxPayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server half of the tier-upgrade effect: block-break particles, the anvil and
 * level-up sounds, and the particle shot for nearby clients.
 */
public final class UpgradeEffect {
    private UpgradeEffect() {
    }

    public static void play(Level level, BlockPos pos, int from, int to, float step) {
        if (!(level instanceof ServerLevel server) || pos == null) return;
        BlockPos at = pos.immutable();
        BlockState state = level.getBlockState(at);
        level.levelEvent(2001, at, Block.getId(state));
        level.playSound(null, at, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F, 1.4F);
        level.playSound(null, at, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS,
                0.55F, 0.9F + step * 0.5F);
        PlatformNetwork.sendToPlayersTrackingBlock(server, at, new UpgradeFxPayload(at, from, to));
    }
}
