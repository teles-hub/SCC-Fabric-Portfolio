package de.scc.calculator.network;

import de.scc.calculator.network.payload.NoticePayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Original {@code SccNotices}: server players receive a {@link NoticePayload}
 * so the client can apply the notice policy; a local player gets the plain
 * action-bar message.
 */
public final class SccNotices {
    private SccNotices() {
    }

    public static void say(@Nullable Player player, Component message) {
        say(player, ItemStack.EMPTY, message, true);
    }

    public static void warn(@Nullable Player player, Component message) {
        say(player, ItemStack.EMPTY, message, false);
    }

    public static void say(@Nullable Player player, ItemStack icon, Component message, boolean good) {
        if (player == null || message == null) return;
        if (player instanceof ServerPlayer serverPlayer) {
            PlatformNetwork.sendToPlayer(serverPlayer,
                    new NoticePayload(NoticePayload.iconOf(icon), message, good));
        } else {
            player.displayClientMessage(message, true);
        }
    }
}
