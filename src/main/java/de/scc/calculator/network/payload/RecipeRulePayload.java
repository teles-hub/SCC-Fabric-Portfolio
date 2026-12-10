package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.SccWire;
import de.scc.calculator.network.WirelessAccess;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Terminal recipe-rule edit, matching the SCC 1.6.5 {@code RecipeRulePayload}
 * contract.
 *
 * <p>The client sends one encoded operation ({@code pick}, {@code front},
 * {@code move}, {@code unrank}, {@code never}, {@code del}) or a multi-line
 * {@code import} of its own choices. The server resolves the controller behind
 * the open terminal (or controller) menu, checks reach and the BUILD right, and
 * persists the rule through {@link CalculatorControllerBlockEntity}.</p>
 *
 * <p>{@code TerminalMenu}/{@code CraftingTerminalMenu} became the shared
 * {@link SccTerminalView} interface and {@code TerminalAccess.terminal} became
 * {@link SccTerminalBlockEntity#findAt} with
 * {@link WirelessAccess#networkLevel}, so a wireless session resolves the
 * antenna's dimension exactly like the original.</p>
 */
public record RecipeRulePayload(String op) implements CustomPacketPayload {
    private static final int MAX_OP = 524288;
    public static final Type<RecipeRulePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("recipe_rule"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RecipeRulePayload> STREAM_CODEC =
            StreamCodec.of(RecipeRulePayload::encode, RecipeRulePayload::decode);

    public RecipeRulePayload {
        op = op == null ? "" : op;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, RecipeRulePayload payload) {
        SccWire.write(buffer, payload.op());
    }

    private static RecipeRulePayload decode(RegistryFriendlyByteBuf buffer) {
        String op = SccWire.read(buffer);
        if (op.length() > MAX_OP) {
            throw new IllegalArgumentException("SCC recipe rule too long");
        }
        return new RecipeRulePayload(op);
    }

    /** Server branch of the original {@code handle}: the terminal owns the rule. */
    public static void handle(RecipeRulePayload payload, ServerPlayer player) {
        String op = payload.op();
        if (op.isEmpty() || op.length() > MAX_OP) {
            return;
        }
        CalculatorControllerBlockEntity controller = controllerOf(player);
        if (controller == null) {
            return;
        }
        SccNetworkView network = controller.network();
        String by = player.getGameProfile().getName();
        if (op.startsWith("import\n")) {
            if (SccSecurity.may(player, network, SccSecurity.Right.BUILD)) {
                int imported = controller.importRecipeRules(player.getUUID(), op.substring(7), by);
                if (imported > 0) {
                    SccNotices.say(player, Component.translatable("scc.msg.reciperules.imported", imported));
                }
            }
        } else if (SccSecurity.check(player, network, SccSecurity.Right.BUILD)) {
            String error = controller.applyRecipeRule(op, by);
            if (error != null) {
                SccNotices.warn(player, Component.translatable("scc.msg.reciperules." + error));
            }
        }
    }

    @Nullable
    private static CalculatorControllerBlockEntity controllerOf(ServerPlayer player) {
        if (player.containerMenu instanceof CalculatorControllerMenu menu) {
            if (menu.remote() || !SccSecurity.inReach(player, menu.pos())) {
                return null;
            }
            if (player.level().getBlockEntity(menu.pos()) instanceof CalculatorControllerBlockEntity controller) {
                List<CalculatorControllerBlockEntity> controllers =
                        ControllerRegistry.controllers(controller.network());
                return controllers.isEmpty() ? controller : controllers.get(0);
            }
            return null;
        }
        if (player.containerMenu instanceof SccTerminalView menu) {
            ServerLevel level = WirelessAccess.networkLevel(player, menu.pos());
            if (level == null || !level.hasChunkAt(menu.pos())) {
                return null;
            }
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, menu.pos());
            if (terminal == null) {
                return null;
            }
            if (!menu.wireless() && !SccSecurity.inReach(player, terminal.getBlockPos())) {
                return null;
            }
            List<CalculatorControllerBlockEntity> controllers =
                    ControllerRegistry.controllers(terminal.network());
            return controllers.isEmpty() ? null : controllers.get(0);
        }
        return null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
