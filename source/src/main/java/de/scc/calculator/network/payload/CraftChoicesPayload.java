package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-client recipe choice list for the crafting terminal.
 *
 * <p>The original screen shows a popup above the result slot when more than one
 * distinct output matches the current 3x3 grid. {@code selected} is the index
 * of the recipe currently used by the result slot; the client sends
 * {@code ACTION_PICK_RECIPE + index} back.</p>
 */
public record CraftChoicesPayload(int containerId, List<ItemStack> results, int selected)
        implements CustomPacketPayload {
    public static final int MAX_CHOICES = 64;

    public static final Type<CraftChoicesPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("craft_choices"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CraftChoicesPayload> STREAM_CODEC =
            StreamCodec.of(CraftChoicesPayload::encode, CraftChoicesPayload::decode);

    public CraftChoicesPayload {
        results = results == null ? List.of() : List.copyOf(results);
        if (results.size() > MAX_CHOICES) {
            results = List.copyOf(results.subList(0, MAX_CHOICES));
        }
        selected = selected < -1 || selected >= results.size() ? -1 : selected;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, CraftChoicesPayload payload) {
        buffer.writeVarInt(payload.containerId());
        buffer.writeVarInt(payload.results().size());
        for (ItemStack stack : payload.results()) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, stack);
        }
        buffer.writeVarInt(payload.selected() + 1);
    }

    private static CraftChoicesPayload decode(RegistryFriendlyByteBuf buffer) {
        int containerId = buffer.readVarInt();
        int size = buffer.readVarInt();
        if (containerId < 0 || size < 0 || size > MAX_CHOICES) {
            throw new IllegalArgumentException("Invalid SCC crafting choices header");
        }
        List<ItemStack> results = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            ItemStack stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
            if (stack == null) {
                throw new IllegalArgumentException("Invalid SCC crafting choice entry");
            }
            results.add(stack);
        }
        int selected = buffer.readVarInt() - 1;
        if (selected < -1 || selected >= results.size()) {
            throw new IllegalArgumentException("Invalid SCC crafting choice selection");
        }
        return new CraftChoicesPayload(containerId, results, selected);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
