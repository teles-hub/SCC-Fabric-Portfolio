package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.QuarrySurveyItem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Survey-tool field save, ported from SCC 1.6.5 {@code QuarrySurveyPayload}.
 *
 * <p>The client sends the six edited offset/size fields and the hand that holds
 * the tool. The server only writes them into the sending player's held
 * {@link QuarrySurveyItem} through {@link QuarrySurveyItem#setFields}, which
 * clamps every field with {@code QuarrySurvey.clampAll} against the tool's own
 * limits. The original registered this payload with {@code playToServer}.</p>
 */
public record QuarrySurveyPayload(boolean offHand, int[] fields) implements CustomPacketPayload {

    public static final int MAX_FIELDS = 16;
    public static final Type<QuarrySurveyPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("quarry_survey"));
    public static final StreamCodec<RegistryFriendlyByteBuf, QuarrySurveyPayload> STREAM_CODEC =
            StreamCodec.of(QuarrySurveyPayload::encode, QuarrySurveyPayload::decode);

    public QuarrySurveyPayload {
        if (fields == null) {
            throw new IllegalArgumentException("Survey payload needs fields");
        }
        fields = fields.clone();
    }

    private static void encode(RegistryFriendlyByteBuf buffer, QuarrySurveyPayload payload) {
        buffer.writeBoolean(payload.offHand());
        buffer.writeVarInt(payload.fields().length);
        for (int field : payload.fields()) {
            buffer.writeVarInt(field);
        }
    }

    private static QuarrySurveyPayload decode(RegistryFriendlyByteBuf buffer) {
        boolean offHand = buffer.readBoolean();
        int length = Math.min(MAX_FIELDS, buffer.readVarInt());
        if (length < 0) {
            throw new IllegalArgumentException("Invalid SCC quarry survey field count");
        }
        int[] fields = new int[length];
        for (int index = 0; index < length; index++) {
            fields[index] = buffer.readVarInt();
        }
        return new QuarrySurveyPayload(offHand, fields);
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, QuarrySurveyPayload::handle)}. */
    public static void handle(QuarrySurveyPayload payload, ServerPlayer player) {
        InteractionHand hand = payload.offHand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof QuarrySurveyItem) || QuarrySurveyItem.survey(stack) == null) {
            return;
        }
        QuarrySurveyItem.setFields(stack, payload.fields());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
