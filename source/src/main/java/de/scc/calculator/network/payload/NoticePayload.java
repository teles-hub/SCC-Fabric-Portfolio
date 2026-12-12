package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * S2C corner notice with an optional item icon, gated by
 * {@code AutocraftNotices.allows} in the client receiver.
 *
 * <p>Produced by {@code SccNotices} on the server and gated by
 * {@code AutocraftNotices.allows} in the client receiver. The original
 * {@code handle} lives in {@code PlatformNetworkClient} like every other
 * Fabric payload handler.</p>
 */
public record NoticePayload(int iconId, Component text, boolean good) implements CustomPacketPayload {
   public static final Type<NoticePayload> TYPE = new Type<>(SuperCoolCalculator.id("notice"));
   public static final StreamCodec<RegistryFriendlyByteBuf, NoticePayload> STREAM_CODEC = StreamCodec.composite(
      ByteBufCodecs.VAR_INT,
      NoticePayload::iconId,
      ComponentSerialization.STREAM_CODEC,
      NoticePayload::text,
      ByteBufCodecs.BOOL,
      NoticePayload::good,
      NoticePayload::new
   );

   public static int iconOf(ItemStack stack) {
      return stack != null && !stack.isEmpty() ? BuiltInRegistries.ITEM.getId(stack.getItem()) : 0;
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
