package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client click on a virtual module slot.
 *
 * <p>{@code slot} is the menu slot index (negative for virtual slots),
 * {@code item} is the chosen StackKey (empty for a removal), {@code how} is
 * 0 = install, 1 = order, 2 = remove and {@code count} 0 means "as many as fit".</p>
 */
public record ModuleSlotClickPayload(int containerId, int slot, String item, int how, int count)
        implements CustomPacketPayload {
    public static final int MAX_ITEM = 4_000;
    public static final Type<ModuleSlotClickPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("module_slot_click"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModuleSlotClickPayload> STREAM_CODEC =
            StreamCodec.of(ModuleSlotClickPayload::encode, ModuleSlotClickPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, ModuleSlotClickPayload payload) {
        buffer.writeVarInt(payload.containerId());
        buffer.writeInt(payload.slot());
        buffer.writeUtf(payload.item(), MAX_ITEM);
        buffer.writeVarInt(payload.how());
        buffer.writeVarInt(payload.count());
    }

    private static ModuleSlotClickPayload decode(RegistryFriendlyByteBuf buffer) {
        int containerId = buffer.readVarInt();
        int slot = buffer.readInt();
        String item = buffer.readUtf(MAX_ITEM);
        int how = buffer.readVarInt();
        int count = buffer.readVarInt();
        if (containerId < 0 || how < 0 || how > 2 || count < 0) {
            throw new IllegalArgumentException("Invalid SCC module slot click");
        }
        return new ModuleSlotClickPayload(containerId, slot, item, how, count);
    }

    public ModuleSlotClickPayload {
        item = item == null ? "" : item.length() <= MAX_ITEM ? item : item.substring(0, MAX_ITEM);
        how = Math.max(0, Math.min(2, how));
        count = Math.max(0, count);
    }

    public ModuleSlotClickPayload(int containerId, int slot, String item, int how) {
        this(containerId, slot, item, how, 1);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
