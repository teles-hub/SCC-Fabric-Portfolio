package de.scc.calculator.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import de.scc.calculator.network.payload.JobDetailPayload;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of the original {@code JobBoardScreen}: the standalone window
 * that hosts {@link JobsPanel} (opened from a finished-job toast or from the
 * terminal's job list), keeps the panel centered, ticks it every frame and
 * closes it when the player walks more than 30 blocks away.
 *
 * <p>Adaptations forced by the Fabric port:</p>
 * <ul>
 *   <li>{@code JobDetailPayload} keeps its original role as the panel's wire
 *       envelope; the clientbound receiver is registered in
 *       {@code PlatformNetworkClient} and the serverbound answer in
 *       {@code JobDetails}.</li>
 *   <li>{@code JobsPanel.refresh(Level, BlockPos, TerminalBlockEntity)} became
 *       {@link JobsPanel#refresh(net.minecraft.world.level.Level, BlockPos)}
 *       because the port's panel does not take the terminal block entity.</li>
 *   <li>{@code JobToast} is ported: {@link #openFinished} is its click/key target.</li>
 * </ul>
 */
public final class JobBoardScreen extends Screen {
   private final JobsPanel panel = new JobsPanel();
   private final BlockPos pos;
   @Nullable
   private final JobDetailPayload first;
   private final long toastJob;

   private JobBoardScreen(BlockPos pos, @Nullable JobDetailPayload first, long toastJob) {
      super(Component.translatable("scc.gui.jobs.title"));
      this.pos = pos;
      this.first = first;
      this.toastJob = toastJob;
   }

   public static void openFinished(BlockPos pos, long job) {
      Minecraft.getInstance().setScreen(new JobBoardScreen(pos, null, job));
   }

   static void open(JobDetailPayload message) {
      Minecraft.getInstance().setScreen(new JobBoardScreen(message.pos(), message, 0L));
   }

   public JobsPanel panel() {
      return this.panel;
   }

   @Override
   protected void init() {
      boolean wasClosed = !this.panel.isOpen();
      this.panel.setSource(this.toastJob != 0L ? JobDetailPayload.VIA_TOAST : JobDetailPayload.VIA_MONITOR, this.pos);
      this.panel.setOnClose(null);
      this.panel.open(this.width / 2, this.height / 2, null);
      this.panel.setOnClose(this::onClose);
      if (wasClosed && this.first != null) {
         this.panel.accept(this.first);
      }

      if (this.toastJob != 0L) {
         this.panel.showFinished(this.toastJob);
      }
   }

   @Override
   public void tick() {
      this.panel.refresh(null, null);
      if (this.toastJob == 0L && this.minecraft != null && this.minecraft.player != null
            && this.minecraft.player.distanceToSqr(this.pos.getCenter()) > 900.0) {
         this.onClose();
      }
   }

   @Override
   public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.panel.render(graphics, this.font, mouseX, mouseY);
   }

   @Override
   public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
   }

   @Override
   public boolean mouseClicked(double mouseX, double mouseY, int button) {
      this.panel.mouseClicked(mouseX, mouseY, button);
      return true;
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      return this.panel.mouseScrolled(scrollY);
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
         this.onClose();
         return true;
      }
      return this.panel.keyPressed(keyCode);
   }

   @Override
   public void onClose() {
      this.panel.setOnClose(null);
      if (this.panel.isOpen()) {
         this.panel.close();
      }

      super.onClose();
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }
}
