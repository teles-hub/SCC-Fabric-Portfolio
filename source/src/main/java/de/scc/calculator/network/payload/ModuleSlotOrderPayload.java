package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Explicit order amount for a virtual module slot. */
public record ModuleSlotOrderPayload(int containerId, int slot, String item, int amount)
        implements CustomPacketPayload {
    public static final int MAX_ITEM = 4_000;
    public static final Type<ModuleSlotOrderPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("module_slot_order"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModuleSlotOrderPayload> STREAM_CODEC =
            StreamCodec.of(ModuleSlotOrderPayload::encode, ModuleSlotOrderPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, ModuleSlotOrderPayload payload) {
        buffer.writeVarInt(payload.containerId());
        buffer.writeInt(payload.slot());
        buffer.writeUtf(payload.item(), MAX_ITEM);
        buffer.writeVarInt(payload.amount());
    }

    private static ModuleSlotOrderPayload decode(RegistryFriendlyByteBuf buffer) {
        int containerId = buffer.readVarInt();
        int slot = buffer.readInt();
        String item = buffer.readUtf(MAX_ITEM);
        int amount = buffer.readVarInt();
        if (containerId < 0 || amount < 1 || amount > 4_096) {
            throw new IllegalArgumentException("Invalid SCC module slot order");
        }
        return new ModuleSlotOrderPayload(containerId, slot, item, amount);
    }

    public ModuleSlotOrderPayload {
        item = item == null ? "" : item.length() <= MAX_ITEM ? item : item.substring(0, MAX_ITEM);
        amount = Math.max(1, Math.min(4_096, amount));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
