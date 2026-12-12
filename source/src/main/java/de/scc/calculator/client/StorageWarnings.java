package de.scc.calculator.client;

import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;

/**
 * Port of the original {@code StorageWarnings}.
 *
 * <p>The original read the terminal block entity's synced fill fields. The port
 * reads the same values from {@link TerminalSnapshotPayload}, which carries
 * slots used/total, fluid and energy per-mille and the warning threshold.</p>
 */
public final class StorageWarnings {
   public static final String ICON_GAP = "   ";

   private StorageWarnings() {
   }

   public static void chime(@Nullable Component message) {
      if (message != null && message.getContents() instanceof TranslatableContents contents) {
         String key = contents.getKey();
         if (key.startsWith("scc.msg.storage.")) {
            boolean full = key.endsWith(".full");
            Minecraft.getInstance()
               .getSoundManager()
               .play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), full ? 0.6F : 0.9F, 0.8F));
         }
      }
   }

   public static int level(@Nullable TerminalSnapshotPayload snapshot) {
      if (snapshot == null) {
         return 0;
      }
      float threshold = snapshot.warnThreshold();
      float fill = Math.max(snapshot.storageFill(), snapshot.fluidFill());
      if (fill >= 0.999F) {
         return 2;
      }
      return fill >= threshold ? 1 : 0;
   }

   public static int color(int level) {
      return level >= 2 ? SccGui.BAD : SccGui.WARN;
   }

   public static void drawIcon(GuiGraphics graphics, Font font, int x, int y, int level) {
      int color = color(level);
      graphics.fill(x + 1, y, x + 8, y + 9, color);
      graphics.fill(x, y + 1, x + 9, y + 8, color);
      graphics.drawString(font, "!", x + 3, y + 1, -15068666, false);
   }

   public static List<Component> tooltip(TerminalSnapshotPayload snapshot) {
      ArrayList<Component> lines = new ArrayList<>();
      lines.add(Component.translatable("scc.gui.storagewarn.title").withStyle(ChatFormatting.GOLD));
      float threshold = snapshot.warnThreshold();
      if (snapshot.storageFill() >= 0.0F) {
         lines.add(Component.translatable("scc.gui.storagewarn.items",
               percent(snapshot.storageFill()), SccGui.num(snapshot.slotsUsed()), SccGui.num(snapshot.slotsTotal()))
            .withStyle(style(snapshot.storageFill(), threshold)));
      }
      if (snapshot.fluidFill() >= 0.0F) {
         lines.add(Component.translatable("scc.gui.storagewarn.fluids", percent(snapshot.fluidFill()))
            .withStyle(style(snapshot.fluidFill(), threshold)));
      }
      if (snapshot.energyFill() >= 0.0F) {
         lines.add(Component.translatable("scc.gui.storagewarn.energy", percent(snapshot.energyFill()))
            .withStyle(ChatFormatting.GRAY));
      }
      lines.add(Component.translatable("scc.gui.storagewarn.hint", Math.round(threshold * 100.0F))
         .withStyle(ChatFormatting.DARK_GRAY));
      return lines;
   }

   private static int percent(float fill) {
      return (int) Math.floor(Math.min(1.0F, fill) * 100.0F);
   }

   private static ChatFormatting style(float fill, float threshold) {
      if (fill >= 0.999F) {
         return ChatFormatting.RED;
      }
      return fill >= threshold ? ChatFormatting.YELLOW : ChatFormatting.GRAY;
   }
}
