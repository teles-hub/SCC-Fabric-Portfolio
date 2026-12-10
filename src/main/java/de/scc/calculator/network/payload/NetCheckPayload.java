package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.NetCheck;
import de.scc.calculator.platform.PlatformNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Network-check request/reply, matching the SCC 1.6.5 {@code NetCheckPayload}
 * contract.
 *
 * <p>The client sends {@link #ask(BlockPos, int)} with a terminal or block
 * position; the server answers with the findings collected by {@link NetCheck}
 * and the block count, or {@code -1} when no network was found. The original
 * registered this payload with {@code playBidirectional}
 * ({@code SccPackets.playBidirectional(NetCheckPayload.TYPE, ...)}), so the
 * port registers it as both C2S and S2C. The original {@code handle} dispatched
 * on the flow direction; in Fabric the serverbound receiver lives in
 * {@code PlatformNetwork} and the clientbound one in
 * {@code PlatformNetworkClient}, so the payload keeps only the codec and the
 * reply helper.</p>
 */
public record NetCheckPayload(BlockPos pos, int via, int nodes, List<NetCheck.Entry> entries)
      implements CustomPacketPayload {
   public static final int VIA_TERMINAL = 0;
   public static final int VIA_BLOCK = 1;
   private static final int MAX_ENTRIES = 512;
   public static final Type<NetCheckPayload> TYPE =
         new Type<>(SuperCoolCalculator.id("net_check"));
   public static final StreamCodec<RegistryFriendlyByteBuf, NetCheckPayload> STREAM_CODEC =
         StreamCodec.of(NetCheckPayload::encode, NetCheckPayload::decode);

   public NetCheckPayload {
      if (pos == null) {
         throw new IllegalArgumentException("Net check needs a position");
      }

      pos = pos.immutable();
      entries = entries == null ? List.of() : List.copyOf(entries);
   }

   private static void encode(RegistryFriendlyByteBuf buffer, NetCheckPayload payload) {
      buffer.writeBlockPos(payload.pos());
      buffer.writeVarInt(payload.via());
      buffer.writeVarInt(payload.nodes());
      buffer.writeVarInt(payload.entries().size());

      for (NetCheck.Entry entry : payload.entries()) {
         buffer.writeByte(entry.sev());
         buffer.writeUtf(entry.icon(), 256);
         ComponentSerialization.STREAM_CODEC.encode(buffer, entry.head());
         ComponentSerialization.STREAM_CODEC.encode(buffer, entry.detail());
         ComponentSerialization.STREAM_CODEC.encode(buffer, entry.fix());
         buffer.writeUtf(entry.dim(), 256);
         buffer.writeBoolean(entry.pos() != null);
         if (entry.pos() != null) {
            buffer.writeBlockPos(entry.pos());
         }

         buffer.writeByte(entry.mark());
      }
   }

   private static NetCheckPayload decode(RegistryFriendlyByteBuf buffer) {
      BlockPos pos = buffer.readBlockPos();
      int via = buffer.readVarInt();
      int nodes = buffer.readVarInt();
      int declared = buffer.readVarInt();
      // The original caps the list at 512; a negative count is malformed and
      // would otherwise fail inside ArrayList's constructor.
      if (declared < 0) {
         throw new IllegalArgumentException("net check: " + declared + " entries");
      }

      int count = Math.min(declared, MAX_ENTRIES);
      ArrayList<NetCheck.Entry> entries = new ArrayList<>(count);

      for (int index = 0; index < count; index++) {
         byte severity = buffer.readByte();
         String icon = buffer.readUtf(256);
         Component head = ComponentSerialization.STREAM_CODEC.decode(buffer);
         Component detail = ComponentSerialization.STREAM_CODEC.decode(buffer);
         Component fix = ComponentSerialization.STREAM_CODEC.decode(buffer);
         String dim = buffer.readUtf(256);
         BlockPos at = buffer.readBoolean() ? buffer.readBlockPos() : null;
         byte mark = buffer.readByte();
         entries.add(new NetCheck.Entry(severity, icon, head, detail, fix, dim, at, mark));
      }

      return new NetCheckPayload(pos, via, nodes, entries);
   }

   public static NetCheckPayload ask(BlockPos pos, int via) {
      return new NetCheckPayload(pos, via, 0, List.of());
   }

   public static void reply(ServerPlayer player, NetCheckPayload request, List<NetCheck.Entry> entries, int nodes) {
      PlatformNetwork.sendToPlayer(player, new NetCheckPayload(request.pos(), request.via(), nodes, entries));
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
