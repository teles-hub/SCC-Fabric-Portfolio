package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import de.scc.calculator.network.CustomRecipe;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SccWire;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Custom recipe book entry saved from {@code CustomRecipeScreen}, ported from
 * SCC 1.6.5 {@code de.scc.calculator.network.CustomRecipePayload}.
 *
 * <p>Wire format: block position, slot and the {@link SccWire} text of the
 * encoded rich recipe (empty text clears the slot). The original also carried
 * the cable {@code side} so the server could resolve the part with
 * {@code SccParts.at(level, pos, side)}; the port's menu has no side because
 * {@link ProcessingCalculatorBlockEntity#findAt} already resolves the clicked
 * cable-bus side, so that field is dropped.</p>
 *
 * <p>Fabric delivers the server receiver on the server thread, so the original
 * {@code context.enqueueWork} hop is not needed. The original has no rate
 * limit beyond the screen's dirty gate (one send per edit batch); the handler
 * keeps the same reach, pattern-module and BUILD checks.</p>
 *
 * <p>The book stores the full {@link CustomRecipe} text, so item/fluid inputs,
 * keep-in-slot inputs, byproducts, reversed order and options survive the save
 * exactly as the original stored them. Chemical inputs travel as substance item
 * keys; the runner documents how they degrade without Mekanism.</p>
 */
public record CustomRecipePayload(BlockPos pos, int slot, String recipe) implements CustomPacketPayload {
   public static final int MAX_LENGTH = 16000;
   public static final Type<CustomRecipePayload> TYPE =
           new Type<>(SuperCoolCalculator.id("custom_recipe"));
   public static final StreamCodec<RegistryFriendlyByteBuf, CustomRecipePayload> STREAM_CODEC =
           StreamCodec.of(CustomRecipePayload::encode, CustomRecipePayload::decode);

   public CustomRecipePayload {
      if (pos == null) {
         throw new IllegalArgumentException("Custom recipe needs a position");
      }
      pos = pos.immutable();
      recipe = recipe == null ? "" : recipe;
   }

   private static void encode(RegistryFriendlyByteBuf buffer, CustomRecipePayload payload) {
      buffer.writeBlockPos(payload.pos());
      buffer.writeVarInt(payload.slot());
      SccWire.write(buffer, payload.recipe());
   }

   private static CustomRecipePayload decode(RegistryFriendlyByteBuf buffer) {
      BlockPos pos = buffer.readBlockPos();
      int slot = buffer.readVarInt();
      String recipe = SccWire.read(buffer);
      if (slot < 0) {
         throw new IllegalArgumentException("Invalid SCC custom recipe slot");
      }
      return new CustomRecipePayload(pos, slot, recipe);
   }

   /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, CustomRecipePayload::handle)}. */
   public static void handle(CustomRecipePayload payload, ServerPlayer player) {
      if (!SccSecurity.inReach(player, payload.pos())) {
         return;
      }
      if (!(ProcessingCalculatorBlockEntity.findAt(player.level(), payload.pos())
              instanceof CustomProcessingCalculatorBlockEntity calculator)) {
         return;
      }
      if (!calculator.patternModule()) {
         return;
      }
      if (!SccSecurity.check(player, calculator.network(), SccSecurity.Right.BUILD)) {
         return;
      }
      String encoded = payload.recipe();
      if (encoded.length() > MAX_LENGTH) {
         SccNotices.say(player, Component.translatable("scc.msg.custom.toolong"));
         return;
      }
      CustomRecipe recipe = encoded.isBlank() ? null : CustomRecipe.decode(encoded);
      if (recipe == null && !encoded.isBlank()) {
         SccNotices.say(player, Component.translatable("scc.msg.custom.incomplete"));
         return;
      }
      if (calculator.setRecipe(payload.slot(), recipe)) {
         SccNotices.say(player, Component.translatable(
                 recipe == null ? "scc.msg.custom.cleared" : "scc.msg.custom.saved", payload.slot() + 1));
      }
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
