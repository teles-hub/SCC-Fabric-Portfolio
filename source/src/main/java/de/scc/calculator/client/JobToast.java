package de.scc.calculator.client;

import com.mojang.blaze3d.platform.InputConstants;
import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.JobBoardScreen;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.payload.JobToastPayload;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Faithful port of the original finished-job toast.
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>The NeoForge event subscribers became {@link #tick(Minecraft)} (client
 *       tick) and {@link #click(double, double, int)} (registered through
 *       {@code ScreenMouseEvents.allowMouseClick}; returning {@code false} is the
 *       original {@code setCanceled(true)}). The key is registered by
 *       {@code SccClientRegistry.registerKeybinds}.</li>
 *   <li>{@link JobToastPayload#send} and {@link JobToastPayload#answer} are
 *       ported against the Fabric job queue (original
 *       {@code JobToastPayload.java:60-102}).</li>
 * </ul>
 */
public final class JobToast implements Toast {
   private static final long SHOW = 7000L;
   private static final int W = 200;
   private static final int H = 32;
   public static final KeyMapping KEY = new KeyMapping(
      "key.scc.job_details", InputConstants.Type.KEYSYM, 39, "key.categories.scc"); // apostrophe (K is Iris)
   @Nullable
   private static JobToastPayload last;
   private static long lastAt;
   @Nullable
   private static JobToast shown;
   private static float shownX = -1.0F;
   private static float shownY = -1.0F;
   private static long shownAt;
   private final JobToastPayload data;
   private final ItemStack icon;
   private final String title;
   private final String line;

   private JobToast(JobToastPayload payload) {
      this.data = payload;
      StackKey key = StackKey.decode(payload.item());
      this.icon = key == null ? ItemStack.EMPTY : key.display();
      String name = this.icon.isEmpty() ? payload.item() : this.icon.getHoverName().getString();
      this.title = (payload.count() > 1L ? SccGui.num(payload.count()) + "x " : "") + name;
      if (payload.failed()) {
         this.line = Component.translatable(
            "scc.toast.job.failed", Component.translatable("scc.msg.job.reason." + payload.status())).getString();
      } else if (payload.millis() > 0L) {
         this.line = Component.translatable(
            "scc.toast.job.done.time", payload.steps(), duration(payload.millis())).getString();
      } else {
         this.line = Component.translatable("scc.toast.job.done", payload.steps()).getString();
      }
   }

   static String duration(long millis) {
      long seconds = Math.max(0L, millis / 1000L);
      long hours = seconds / 3600L;
      long minutes = seconds % 3600L / 60L;
      long rest = seconds % 60L;
      return hours > 0L
         ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
         : String.format(Locale.ROOT, "%d:%02d", minutes, rest);
   }

   public static void show(JobToastPayload payload) {
      last = payload;
      lastAt = Util.getMillis();
      if (wanted(payload.failed())) {
         Minecraft minecraft = Minecraft.getInstance();
         minecraft.getToasts().addToast(new JobToast(payload));
         SccLog.info(
            "ui",
            "job toast: " + payload.item() + " x" + payload.count()
               + (payload.failed() ? " failed (" + payload.status() + ")" : " done")
               + ", " + payload.steps() + " steps, " + payload.millis() + " ms"
         );
      }
   }

   public static boolean wanted(boolean failed) {
      if (!SccConfig.get().jobToast) {
         return false;
      }

      String level = AutocraftNotices.level();
      return "off".equals(level) ? false : failed || "all".equals(level);
   }

   /** Client-tick half of the original {@code Events.tick}. */
   public static void tick(Minecraft minecraft) {
      while (KEY.consumeClick()) {
         if (last != null && Util.getMillis() - lastAt < 1800000L
            && (minecraft.screen == null || UiHooks.isPlaceholder(minecraft.screen))) {
            open(last);
         }
      }
   }

   /** Mouse half of the original {@code Events.click}; {@code false} cancels the click. */
   static boolean click(double mouseX, double mouseY, int button) {
      JobToast toast = shown;
      if (toast != null && button == 0 && Util.getMillis() - shownAt <= 150L) {
         if (!(mouseX < shownX) && !(mouseX >= shownX + 200.0F)
            && !(mouseY < shownY) && !(mouseY >= shownY + 32.0F)) {
            shown = null;
            open(toast.data);
            return false;
         }
      }
      return true;
   }

   @Override
   public int width() {
      return 200;
   }

   @Override
   public int height() {
      return 32;
   }

   @Override
   public Visibility render(GuiGraphics graphics, ToastComponent toastComponent, long timeSinceLastVisible) {
      Font font = toastComponent.getMinecraft().font;
      int color = this.data.failed() ? SccGui.BAD : SccGui.GOOD;
      graphics.fill(0, 0, 200, 32, SccGui.BG);
      graphics.fill(0, 0, 200, 1, color);
      graphics.fill(0, 31, 200, 32, color);
      graphics.fill(0, 0, 1, 32, color);
      graphics.fill(199, 0, 200, 32, color);
      if (!this.icon.isEmpty()) {
         graphics.renderItem(this.icon, 8, 8);
      }

      String key = KEY.isUnbound() ? "" : "[" + KEY.getTranslatedKeyMessage().getString() + "]";
      int keyWidth = key.isEmpty() ? 0 : font.width(key) + 4;
      graphics.drawString(font, font.plainSubstrByWidth(this.title, 166 - keyWidth), 30, 7, SccGui.TEXT, false);
      if (!key.isEmpty()) {
         graphics.drawString(font, key, 196 - font.width(key) - 2, 7, SccGui.MUTED, false);
      }

      graphics.drawString(font, font.plainSubstrByWidth(this.line, 164), 30, 18, color, false);
      Matrix4f pose = graphics.pose().last().pose();
      shown = this;
      shownX = pose.m30();
      shownY = pose.m31();
      shownAt = Util.getMillis();
      return timeSinceLastVisible >= 7000.0 * toastComponent.getNotificationDisplayTimeMultiplier()
         ? Visibility.HIDE : Visibility.SHOW;
   }

   private static void open(JobToastPayload payload) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null && minecraft.screen instanceof AbstractContainerScreen) {
         minecraft.player.closeContainer();
      }

      JobBoardScreen.openFinished(payload.pos(), payload.job());
   }
}
