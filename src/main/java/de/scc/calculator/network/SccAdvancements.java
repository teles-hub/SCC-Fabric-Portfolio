package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Awards the "code" criterion of SCC's custom advancements.
 *
 * <p>Ported from the NeoForge original; the award path is pure vanilla
 * ({@link MinecraftServer#getAdvancements()}, {@link PlayerAdvancements}), so no
 * platform API was needed. Type adaptations: {@code NetworkView} is
 * {@link SccNetworkView}, and {@code CraftJob} is
 * {@link SccCraftJobQueue.Job} whose owner is the persisted UUID string instead
 * of a {@link UUID} object. The advancement JSONs (all with an
 * {@code minecraft:impossible} "code" criterion) are not registered in this
 * port's resources yet; they only live under
 * {@code docs/source/datapack-unregistered}, so awards silently no-op until
 * they are copied to {@code data/scc/advancement}.</p>
 */
public final class SccAdvancements {
    private static final String CRITERION = "code";
    private static final int BIG_NETWORK = 100;
    private static final int LONG_JOB = 10;

    private SccAdvancements() {
    }

    public static void terminalOpened(@Nullable Player player, @Nullable SccNetworkView view) {
        if (view == null) return;
        if (view.online() && !view.storages().isEmpty()) {
            award(player, "terminal");
        }
        if (view.nodeCount() >= BIG_NETWORK) {
            award(player, "big_network");
        }
    }

    public static void itemStored(@Nullable Player player) {
        award(player, "stored");
    }

    public static void machineFound(@Nullable Player player, ProcessingCalculatorBlockEntity machine) {
        if (machine != null && machine.hasInventory()) {
            award(player, "processing");
        }
    }

    public static void jobFinished(@Nullable Level level, SccCraftJobQueue.Job job) {
        if (SccCraftJobQueue.Status.FAILED.key().equals(job.status())
                || SccCraftJobQueue.Status.CANCELLED.key().equals(job.status())) {
            return;
        }
        ServerPlayer owner = ownerOf(level, job);
        if (owner == null) return;
        award(owner, "autocraft");
        if (job.stepCount() > 1) {
            award(owner, "multistep");
        }
        if (job.stepCount() >= LONG_JOB) {
            award(owner, "big_job");
        }
    }

    @Nullable
    private static ServerPlayer ownerOf(@Nullable Level level, SccCraftJobQueue.Job job) {
        if (level == null || job.owner().isEmpty()) return null;
        MinecraftServer server = level.getServer();
        if (server == null) return null;
        UUID owner;
        try {
            owner = UUID.fromString(job.owner());
        } catch (IllegalArgumentException invalidOwner) {
            return null;
        }
        return server.getPlayerList().getPlayer(owner);
    }

    public static void tierUpgraded(@Nullable Player player) {
        award(player, "upgrade");
    }

    public static void wirelessBound(@Nullable Player player) {
        award(player, "wireless");
    }

    public static void wormholeJumped(@Nullable Player player) {
        award(player, "wormhole");
    }

    public static void bridgeBuilt(@Nullable Player player) {
        award(player, "bridge");
    }

    public static boolean awardNear(@Nullable Level level, BlockPos pos, String advancement) {
        if (level == null || level.isClientSide) return false;
        boolean awarded = false;
        for (Player player : level.players()) {
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 1024.0) {
                award(player, advancement);
                awarded = true;
            }
        }
        return awarded;
    }

    private static void award(@Nullable Player player, String advancement) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        try {
            MinecraftServer server = serverPlayer.getServer();
            if (server == null) return;
            AdvancementHolder holder = server.getAdvancements()
                    .get(ResourceLocation.fromNamespaceAndPath("scc", advancement));
            if (holder == null) return;
            PlayerAdvancements progress = serverPlayer.getAdvancements();
            if (progress.getOrStartProgress(holder).isDone()) return;
            progress.award(holder, CRITERION);
        } catch (Exception failure) {
            SccLog.caught("advancement", advancement, failure);
        }
    }
}
