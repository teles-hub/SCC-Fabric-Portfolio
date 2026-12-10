package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.MagnetPickup;
import de.scc.calculator.network.RestockConfig;
import de.scc.calculator.network.RestockMenu;
import de.scc.calculator.network.SccLabels;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.WirelessAccess;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Quick actions of the wireless terminal, matching the SCC 1.6.5
 * {@code WirelessToolPayload} contract: open the restock editor, toggle the
 * magnet or auto-feed, and open the linked controller (normal or crafting).
 *
 * <p>Every action resolves the wireless terminal the player carries through
 * {@link WirelessAccess}; the controller open keeps the original checks
 * (antenna linked, in range, TAKE right) and the remote menu session. The
 * controller menu opening data now carries the remote flag, so the client
 * screen knows it is watching a controller in another dimension.</p>
 */
public record WirelessToolPayload(int action) implements CustomPacketPayload {
    public static final int OPEN_RESTOCK = 0;
    public static final int TOGGLE_MAGNET = 1;
    public static final int OPEN_CONTROLLER = 2;
    public static final int OPEN_CONTROLLER_CRAFTING = 3;
    public static final int TOGGLE_FEED = 4;

    public static final Type<WirelessToolPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("wireless_tool"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WirelessToolPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, WirelessToolPayload::action,
                    WirelessToolPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, WirelessToolPayload::handle)}. */
    public static void handle(WirelessToolPayload payload, ServerPlayer player) {
        ItemStack terminal = WirelessAccess.findAny(player);
        if (terminal.isEmpty()) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.none"));
            return;
        }
        switch (payload.action()) {
            case OPEN_RESTOCK -> openRestock(player);
            case TOGGLE_MAGNET -> {
                RestockConfig config = RestockConfig.of(terminal);
                boolean on = !config.magnet();
                config.withMagnet(on, config.magnetBlacklist(), config.magnetFilter()).saveTo(terminal);
                MagnetPickup.forget(player);
                player.displayClientMessage(Component.translatable("scc.gui.restock.magnet")
                        .append(": ")
                        .append(Component.translatable(on ? "scc.settings.on" : "scc.settings.off")), true);
            }
            case OPEN_CONTROLLER -> openController(player, false);
            case OPEN_CONTROLLER_CRAFTING -> openController(player, true);
            case TOGGLE_FEED -> {
                RestockConfig config = RestockConfig.of(terminal);
                boolean on = !config.feed();
                config.withFeed(on, config.feedBlacklist(), config.feedFilter()).saveTo(terminal);
                player.displayClientMessage(Component.translatable("scc.gui.restock.feed")
                        .append(": ")
                        .append(Component.translatable(on ? "scc.settings.on" : "scc.settings.off")), true);
            }
            default -> { }
        }
    }

    /** Original {@code WirelessToolPayload.openController}. */
    private static void openController(ServerPlayer player, boolean crafting) {
        ItemStack terminal = WirelessAccess.findTerminal(player, crafting);
        if (terminal.isEmpty()) {
            terminal = WirelessAccess.findAny(player);
        }
        BlockPos antennaPos = WirelessAccess.linkedPos(terminal);
        ResourceKey<Level> antennaDim = WirelessAccess.linkedDim(terminal);
        if (antennaPos == null || antennaDim == null) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.unlinked"));
            return;
        }
        SccNetworkAntennaBlockEntity antenna = WirelessAccess.antenna(player, terminal);
        if (antenna == null) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.noantenna"));
            return;
        }
        if (!WirelessAccess.inRange(player, antenna, antennaDim)) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.outofrange", antenna.range()));
            return;
        }
        SccNetworkView network = antenna.network();
        if (!SccSecurity.check(player, network, SccSecurity.Right.TAKE)) {
            return;
        }
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(network);
        CalculatorControllerBlockEntity controller = controllers.isEmpty() ? null : controllers.get(0);
        if (controller == null || !(controller.getLevel() instanceof ServerLevel level)) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.nocontroller"));
            return;
        }
        BlockPos controllerPos = controller.getBlockPos().immutable();
        CalculatorControllerMenu.keep(level, controllerPos);
        MutableComponent title = SccLabels.title(level, controllerPos, "scc.gui.controller.title")
                .copy()
                .append(" - ")
                .append(Component.translatable("scc.gui.controller.remote.view"));
        CalculatorControllerMenu.OpenData data =
                new CalculatorControllerMenu.OpenData(controllerPos, true, crafting);
        PlatformMenuHelper.openExtendedMenu(player,
                new SimpleMenuProvider((id, inventory, user) -> CalculatorControllerMenu.remote(id,
                        inventory, controllerPos, level.dimension(), antennaPos, antennaDim, crafting),
                        title), data);
    }

    /** Original {@code WirelessToolPayload.openRestock}. */
    private static void openRestock(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inventory, user) -> new RestockMenu(id, inventory),
                Component.translatable("scc.gui.restock.title")));
    }
}
