package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccTier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client request for the network-upgrade panel of a terminal.
 *
 * <p>Same wire format as the original {@code ControllerUpgradePayload}:
 * {@code "?tier"} asks for a preview, {@code "!tier;budget;priority"} starts the
 * upgrade and an empty string stops it.</p>
 */
public record ControllerUpgradePayload(BlockPos pos, String tier) implements CustomPacketPayload {
    public static final Type<ControllerUpgradePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("controller_upgrade"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ControllerUpgradePayload> STREAM_CODEC =
            StreamCodec.of(ControllerUpgradePayload::encode, ControllerUpgradePayload::decode);

    private static final int MAX_TIER_LENGTH = 512;

    private static void encode(RegistryFriendlyByteBuf buffer, ControllerUpgradePayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.tier(), MAX_TIER_LENGTH);
    }

    private static ControllerUpgradePayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String tier = buffer.readUtf(MAX_TIER_LENGTH);
        if (!tier.isEmpty() && tier.charAt(0) != '?' && tier.charAt(0) != '!') {
            throw new IllegalArgumentException("Invalid SCC controller upgrade request");
        }
        return new ControllerUpgradePayload(pos, tier);
    }

    public ControllerUpgradePayload {
        tier = tier == null ? "" : tier;
    }

    public static ControllerUpgradePayload preview(BlockPos pos, SccTier tier) {
        return new ControllerUpgradePayload(pos, tier == null ? "?" : "?" + tier.id());
    }

    public static ControllerUpgradePayload start(BlockPos pos, SccTier tier, String budget, String priority) {
        return new ControllerUpgradePayload(pos, "!" + tier.id() + ";"
                + (budget == null ? "" : budget) + ";" + (priority == null ? "" : priority));
    }

    public static ControllerUpgradePayload stop(BlockPos pos) {
        return new ControllerUpgradePayload(pos, "");
    }

    /** Parses {@code tier=count,tier=count} into a per-tier budget. */
    public static long[] parseBudget(String encoded) {
        long[] budget = new long[SccTier.values().length];
        if (encoded == null || encoded.isEmpty()) return budget;
        for (String part : encoded.split(",")) {
            int separator = part.indexOf('=');
            if (separator <= 0) continue;
            SccTier tier = SccTier.byId(part.substring(0, separator));
            if (tier == null) continue;
            try {
                budget[tier.ordinal()] = Math.max(0L, Math.min(1_000_000L,
                        Long.parseLong(part.substring(separator + 1))));
            } catch (NumberFormatException ignored) {
                // Ignore malformed entries; the rest of the budget still applies.
            }
        }
        return budget;
    }

    public static String writeBudget(long[] budget) {
        if (budget == null) return "";
        StringBuilder result = new StringBuilder();
        for (SccTier tier : SccTier.values()) {
            long value = tier.ordinal() < budget.length ? budget[tier.ordinal()] : 0L;
            if (value <= 0L) continue;
            if (result.length() > 0) result.append(',');
            result.append(tier.id()).append('=').append(value);
        }
        return result.toString();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
