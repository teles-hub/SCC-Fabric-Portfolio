package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Serverbound craft plan built by the client, as in SCC 1.6.5: a terminal
 * position plus the newline-separated {@code CraftStep} lines produced by the
 * crafting simulation.
 *
 * <p>The original codec was a composite of {@code BlockPos.STREAM_CODEC} and
 * {@code SccWire.TEXT}; {@code SccWire} is not part of this port, so the
 * manual codec below keeps the same fields as a bounded UTF string and the
 * server decodes every line with {@code CraftStep.decode}.</p>
 */
public record CraftPlanPayload(BlockPos pos, String plan) implements CustomPacketPayload {
    public static final int MAX_PLAN_CHARS = 400_000;
    public static final Type<CraftPlanPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("craft_plan"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CraftPlanPayload> STREAM_CODEC =
            StreamCodec.of(CraftPlanPayload::encode, CraftPlanPayload::decode);

    public CraftPlanPayload {
        if (pos == null) throw new IllegalArgumentException("Missing terminal position");
        plan = plan == null ? "" : plan;
        if (plan.length() > MAX_PLAN_CHARS) throw new IllegalArgumentException("Craft plan too long");
    }

    private static void encode(RegistryFriendlyByteBuf buffer, CraftPlanPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.plan(), MAX_PLAN_CHARS);
    }

    private static CraftPlanPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String plan = buffer.readUtf(MAX_PLAN_CHARS);
        if (plan.length() > MAX_PLAN_CHARS) throw new IllegalArgumentException("Craft plan too long");
        return new CraftPlanPayload(pos, plan);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
