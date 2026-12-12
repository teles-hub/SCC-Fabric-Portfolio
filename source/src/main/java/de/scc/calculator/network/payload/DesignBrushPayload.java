package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.DesignBrushItem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Client-to-server update of the Design Brush: the chosen design id and which
 * hand holds the brush. The server validates the id and the held item before
 * writing the {@code brush_design} component (same contract as the original).
 */
public record DesignBrushPayload(String design, boolean offHand) implements CustomPacketPayload {

    public static final int MAX_DESIGN = 64;
    public static final Type<DesignBrushPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("design_brush"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DesignBrushPayload> STREAM_CODEC =
            StreamCodec.of(DesignBrushPayload::encode, DesignBrushPayload::decode);

    public DesignBrushPayload {
        design = design == null ? "" : design;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, DesignBrushPayload payload) {
        buffer.writeUtf(payload.design(), MAX_DESIGN);
        buffer.writeBoolean(payload.offHand());
    }

    private static DesignBrushPayload decode(RegistryFriendlyByteBuf buffer) {
        String design = buffer.readUtf(MAX_DESIGN);
        if (!DesignBrushItem.validId(design)) {
            throw new IllegalArgumentException("Invalid SCC brush design id");
        }
        return new DesignBrushPayload(design, buffer.readBoolean());
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, DesignBrushPayload::handle)}. */
    public static void handle(DesignBrushPayload payload, ServerPlayer player) {
        ItemStack stack = player.getItemInHand(
                payload.offHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        if (stack.getItem() instanceof DesignBrushItem && DesignBrushItem.validId(payload.design())) {
            DesignBrushItem.setDesign(stack, payload.design());
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
