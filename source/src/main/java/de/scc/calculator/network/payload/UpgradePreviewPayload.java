package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.NetworkUpgrade;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.TierUpgrades;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Server snapshot for the upgrade confirmation and priority panels.
 *
 * <p>The original also carried a {@code FuelOrders.PlanContext}; the Fabric port
 * has no material planner, so the payload carries the terminal flag, the stone
 * rows (needed / stored / free) and the current job state instead.</p>
 */
public record UpgradePreviewPayload(
        BlockPos pos, String tier, int blocks, String rows, boolean terminal,
        String groups, String priority, String budget,
        boolean active, int done, int total, int reached, String result)
        implements CustomPacketPayload {
    public static final Type<UpgradePreviewPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("upgrade_preview"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UpgradePreviewPayload> STREAM_CODEC =
            StreamCodec.of(UpgradePreviewPayload::encode, UpgradePreviewPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, UpgradePreviewPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.tier(), 32);
        buffer.writeVarInt(payload.blocks());
        buffer.writeUtf(payload.rows(), 32_767);
        buffer.writeBoolean(payload.terminal());
        buffer.writeUtf(payload.groups(), 32_767);
        buffer.writeUtf(payload.priority(), 4_096);
        buffer.writeUtf(payload.budget(), 4_096);
        buffer.writeBoolean(payload.active());
        buffer.writeVarInt(payload.done());
        buffer.writeVarInt(payload.total());
        buffer.writeVarInt(payload.reached());
        buffer.writeUtf(payload.result(), 1_024);
    }

    private static UpgradePreviewPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String tier = buffer.readUtf(32);
        int blocks = buffer.readVarInt();
        String rows = buffer.readUtf(32_767);
        boolean terminal = buffer.readBoolean();
        String groups = buffer.readUtf(32_767);
        String priority = buffer.readUtf(4_096);
        String budget = buffer.readUtf(4_096);
        boolean active = buffer.readBoolean();
        int done = buffer.readVarInt();
        int total = buffer.readVarInt();
        int reached = buffer.readVarInt();
        String result = buffer.readUtf(1_024);
        if (blocks < 0 || done < 0 || total < 0 || reached < 0) {
            throw new IllegalArgumentException("Invalid SCC upgrade preview counters");
        }
        return new UpgradePreviewPayload(pos, tier, blocks, rows, terminal, groups,
                priority, budget, active, done, total, reached, result);
    }

    /** One line per step stone: registry id, needed, stored and free counts. */
    public static String rows(SccNetworkView view, NetworkUpgrade.Plan plan) {
        StringBuilder result = new StringBuilder(128);
        for (SccTier tier : SccTier.values()) {
            Integer needed = plan.steps().get(tier);
            if (needed == null || needed <= 0) continue;
            Item stone = TierUpgrades.stepStone(tier);
            if (stone == null) continue;
            var key = de.scc.calculator.calc.StackKey.of(new ItemStack(stone));
            if (result.length() > 0) result.append('\n');
            result.append(BuiltInRegistries.ITEM.getKey(stone)).append('\t')
                    .append(needed).append('\t')
                    .append(view == null || key == null ? 0L : view.count(key)).append('\t')
                    .append(view == null || key == null ? 0L : view.count(key));
        }
        return result.toString();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
