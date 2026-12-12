package de.scc.calculator.network;

import de.scc.calculator.network.payload.CraftingGridTransferPayload;
import de.scc.calculator.network.payload.NetworkActionResultPayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Server-side registration and validation for crafting-terminal recipe transfers. */
public final class SccCraftingTerminalNetwork {
    private static final Map<UUID, Long> LAST_TRANSFER = new ConcurrentHashMap<>();

    private SccCraftingTerminalNetwork() { }

    public static synchronized void register() {
        PlatformNetwork.registerC2S(
                CraftingGridTransferPayload.TYPE, CraftingGridTransferPayload.STREAM_CODEC);
        PlatformNetwork.handleC2S(
                CraftingGridTransferPayload.TYPE, SccCraftingTerminalNetwork::handleTransfer);
    }

    private static void handleTransfer(CraftingGridTransferPayload request, ServerPlayer player) {
        if (!(player.containerMenu instanceof SccCraftingTerminalMenu menu)
                || menu.containerId != request.containerId()
                || !menu.pos().equals(request.pos())
                || !menu.stillValid(player)) {
            return;
        }

        long now = System.nanoTime();
        Long previous = LAST_TRANSFER.put(player.getUUID(), now);
        if (previous != null && now - previous < 150_000_000L) return;

        SccCraftingTerminalMenu.TransferResult result =
                menu.applyRecipeTransferResult(request.recipeId(), request.patternKeys());
        if (!result.applied()) {
            LAST_TRANSFER.remove(player.getUUID(), now);
        }
        if (result.status() != SccCraftingTerminalMenu.TransferStatus.APPLIED) {
            PlatformNetwork.sendToPlayer(player, new NetworkActionResultPayload(
                    menu.pos(), feedback(result), feedbackAmount(result)));
        }
    }

    /** Maps a transfer outcome to the bounded status vocabulary of the action payload. */
    private static String feedback(SccCraftingTerminalMenu.TransferResult result) {
        return switch (result.status()) {
            case APPLIED -> "craft_applied";
            case APPLIED_WITH_LEFTOVER -> "craft_leftover";
            case APPLIED_INCOMPLETE -> "craft_incomplete";
            case REJECTED_PATTERN -> "craft_invalid";
            case REJECTED_RECIPE -> "craft_no_recipe";
            case REJECTED_NETWORK -> "craft_network_unavailable";
        };
    }

    private static long feedbackAmount(SccCraftingTerminalMenu.TransferResult result) {
        return switch (result.status()) {
            case APPLIED_INCOMPLETE -> result.missingSlots();
            case APPLIED_WITH_LEFTOVER -> (long) result.returnedToPlayer() + result.dropped();
            default -> 0L;
        };
    }

    public static void clearPlayer(UUID playerId) {
        if (playerId != null) LAST_TRANSFER.remove(playerId);
    }

    public static void clearAll() {
        LAST_TRANSFER.clear();
    }
}
