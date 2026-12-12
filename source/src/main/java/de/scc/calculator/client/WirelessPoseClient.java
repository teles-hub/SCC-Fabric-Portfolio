package de.scc.calculator.client;

import de.scc.calculator.network.WirelessPose;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client mirror of the wireless-terminal poses, ported from SCC 1.7.1.
 *
 * <p>The original was a NeoForge {@code @EventBusSubscriber} client class.
 * Fabric has no equivalent events for all of it, so {@link #register()}
 * installs the replacements:</p>
 * <ul>
 *    <li>{@code EntityLeaveLevelEvent} ->
 *        {@link ClientEntityEvents#ENTITY_UNLOAD};</li>
 *    <li>{@code ClientPlayerNetworkEvent.LoggingOut} ->
 *        {@link ClientPlayConnectionEvents#DISCONNECT};</li>
 *    <li>{@code RenderPlayerEvent.Pre} has no Fabric event; it is replaced by
 *        {@code WirelessPoseRenderMixin}, which calls
 *        {@link #applyArmPose} after vanilla's {@code setModelProperties}
 *        (add that mixin to {@code scc.mixins.json} under {@code client});</li>
 *    <li>{@code AddLayers} -> {@link LivingEntityFeatureRendererRegistrationCallback},
 *        which registers {@link WirelessPoseLayer} on the player renderer.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public final class WirelessPoseClient {
    private static final Map<UUID, Byte> ACTIVE = new ConcurrentHashMap<>();

    private static boolean registered;

    private WirelessPoseClient() {
    }

    /** Client receiver of {@code WirelessPosePayload}. */
    public static void accept(UUID player, byte kind) {
        if (player == null) return;
        if (kind == WirelessPose.NONE) {
            ACTIVE.remove(player);
        } else {
            ACTIVE.put(player, kind);
        }
    }

    public static byte kind(UUID player) {
        Byte kind = ACTIVE.get(player);
        return kind == null ? WirelessPose.NONE : kind;
    }

    public static void clear() {
        ACTIVE.clear();
    }

    /**
     * Registers the client event replacements. Call once from
     * {@code SuperCoolCalculatorClient.onInitializeClient()} (or another
     * client initializer) before the player renderers are created.
     */
    public static void register() {
        if (registered) return;
        registered = true;
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register(
                (entityType, entityRenderer, registrationHelper, context) -> {
                    if (entityRenderer instanceof PlayerRenderer playerRenderer) {
                        registrationHelper.register(
                                new WirelessPoseLayer(playerRenderer, context.getItemInHandRenderer()));
                    }
                });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (!ACTIVE.isEmpty() && entity instanceof Player player) {
                ACTIVE.remove(player.getUUID());
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
    }

    /**
     * Original {@code RenderPlayerEvent.Pre} subscriber: while a player has a
     * wireless terminal open, force the arm that would hold it into
     * {@link ArmPose#BOW_AND_ARROW}.
     */
    public static void applyArmPose(AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model) {
        if (ACTIVE.isEmpty() || kind(player.getUUID()) == WirelessPose.NONE) return;
        HumanoidArm arm = player.getMainArm();
        if (arm == HumanoidArm.RIGHT) {
            model.rightArmPose = ArmPose.BOW_AND_ARROW;
            model.leftArmPose = ArmPose.EMPTY;
        } else {
            model.leftArmPose = ArmPose.BOW_AND_ARROW;
            model.rightArmPose = ArmPose.EMPTY;
        }
    }
}
