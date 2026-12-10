package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SecurityTerminalAcl;
import de.scc.calculator.network.WirelessAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client request for a Calculator Controller configuration edit.
 *
 * <p>Same operation strings as the original SCC 1.6.5 payload:
 * {@code rule:}, {@code power:}, {@code compress:}, {@code timeout:} plus the
 * ported {@code recipe:} and {@code upgrade:} prefixes. The handler validates
 * reach, menu session and the player's right before touching the controller.</p>
 *
 * <p>Registration is intentionally left to the integration layer: see the
 * controller integration note (PlatformNetwork).</p>
 */
public record ControllerConfigPayload(BlockPos pos, String op) implements CustomPacketPayload {
    public static final Type<ControllerConfigPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("controller_config"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ControllerConfigPayload> STREAM_CODEC =
            StreamCodec.of(ControllerConfigPayload::encode, ControllerConfigPayload::decode);

    private static final int MAX_OP = 1024;

    public ControllerConfigPayload {
        if (pos == null) throw new IllegalArgumentException("Missing controller position");
        if (op == null) op = "";
        if (op.length() > MAX_OP) throw new IllegalArgumentException("Controller op too long");
    }

    private static void encode(RegistryFriendlyByteBuf buffer, ControllerConfigPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.op(), MAX_OP);
    }

    private static ControllerConfigPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String op = buffer.readUtf(MAX_OP);
        if (op.length() > MAX_OP) throw new IllegalArgumentException("Controller op too long");
        return new ControllerConfigPayload(pos, op);
    }

    /** Server-side handler; call from the payload receiver once the type is registered. */
    public static void handle(ControllerConfigPayload payload, ServerPlayer player) {
        if (player == null) return;
        BlockPos pos = payload.pos();
        ServerLevel remoteLevel = CalculatorControllerMenu.remoteOpen(player, pos);
        ServerLevel level = remoteLevel != null ? remoteLevel : WirelessAccess.networkLevel(player, pos);
        if (level == null || !level.hasChunkAt(pos)) return;
        if (remoteLevel == null && !ControllerRegistry.inReach(player, pos)) return;
        CalculatorControllerBlockEntity controller = CalculatorControllerBlockEntity.findAt(level, pos);
        if (controller == null) return;

        String op = payload.op();
        if (op.startsWith("rule:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.ORDER)) return;
            String error = controller.applyRule(op.substring(5));
            if (error != null) {
                SccNotices.warn(player, Component.translatable("scc.msg.rules." + error));
            }
        } else if (op.startsWith("power:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.BUILD)) return;
            controller.applyPower(op.substring(6));
        } else if (op.startsWith("compress:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.BUILD)) return;
            controller.applyCompress(op.substring(9));
        } else if (op.startsWith("timeout:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.BUILD)) return;
            controller.applyOrderTimeout(op.substring(8));
        } else if (op.startsWith("recipe:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.ORDER)) return;
            String error = controller.applyRecipeRule(op.substring(7), player.getGameProfile().getName());
            if (error != null) {
                SccNotices.warn(player, Component.translatable("scc.msg.rules." + error));
            }
        } else if (op.startsWith("upgrade:")) {
            if (!allowed(controller, player, SecurityTerminalAcl.Right.BUILD)) return;
            String error = controller.applyConfig(op);
            if (error != null) {
                player.displayClientMessage(Component.translatable("scc.msg.upgrade.net." + error), false);
            }
        }
    }

    private static boolean allowed(CalculatorControllerBlockEntity controller, ServerPlayer player,
                                   SecurityTerminalAcl.Right right) {
        SccSecurity.Right converted = SccSecurity.Right.of(right.id());
        return converted != null && SccSecurity.check(player, controller.network(), converted);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
