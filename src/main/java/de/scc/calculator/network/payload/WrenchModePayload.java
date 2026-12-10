package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.WrenchItem;
import de.scc.calculator.network.WrenchModes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Client-to-server wrench mode choice, ported from SCC 1.6.5.
 *
 * <p>{@code item} is the chosen item id, or blank to restore the plain wrench.
 * The server only accepts a mode that the live wrench ring knows and only
 * writes it into a held {@link WrenchItem}.</p>
 */
public record WrenchModePayload(String item, boolean offHand) implements CustomPacketPayload {

    public static final int MAX_ITEM = 256;
    public static final Type<WrenchModePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("wrench_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WrenchModePayload> STREAM_CODEC =
            StreamCodec.of(WrenchModePayload::encode, WrenchModePayload::decode);

    public WrenchModePayload {
        item = item == null ? "" : item;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, WrenchModePayload payload) {
        buffer.writeUtf(payload.item(), MAX_ITEM);
        buffer.writeBoolean(payload.offHand());
    }

    private static WrenchModePayload decode(RegistryFriendlyByteBuf buffer) {
        String item = buffer.readUtf(MAX_ITEM);
        boolean offHand = buffer.readBoolean();
        if (item.length() > MAX_ITEM) {
            throw new IllegalArgumentException("Invalid SCC wrench mode");
        }
        return new WrenchModePayload(item, offHand);
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, WrenchModePayload::handle)}. */
    public static void handle(WrenchModePayload payload, ServerPlayer player) {
        InteractionHand hand = payload.offHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof WrenchItem)) {
            return;
        }

        String chosen = payload.item();
        if (chosen == null || chosen.isBlank()) {
            WrenchModes.select(stack, null);
            return;
        }

        ResourceLocation id = ResourceLocation.tryParse(chosen);
        if (id == null) {
            return;
        }

        Item item = BuiltInRegistries.ITEM.get(id);
        if (WrenchModes.known(item)) {
            WrenchModes.select(stack, item);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
