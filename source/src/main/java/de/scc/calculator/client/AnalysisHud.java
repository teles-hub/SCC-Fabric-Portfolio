package de.scc.calculator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.client.screen.AnalysisScreen;
import de.scc.calculator.client.screen.SccGui;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Analysis progress panel, ported from SCC 1.7.1 {@code AnalysisHud}.
 *
 * <p>The in-world panel is drawn from the HUD callback. The NeoForge
 * {@code ScreenEvent.Render.Post} and {@code ScreenEvent.MouseButtonPressed.Pre}
 * subscribers became {@link #renderScreen} and {@link #click}, registered per
 * screen through Fabric's {@code ScreenEvents.afterRender} and
 * {@code ScreenMouseEvents.allowMouseClick} in {@link PlatformClientEvents}.
 * The original {@code AnalysisManager.hasResult()} is {@code plan() != null}
 * here, and {@code SccKeyMappings.OPEN} is {@link SccClientRegistry#OPEN_CALCULATOR_KEY}.</p>
 */
@Environment(EnvType.CLIENT)
public final class AnalysisHud {
    private static final int W = 150;
    private static final int H_WORLD = 34;
    private static final int H_SCREEN = 44;
    private static final int X = 6;
    private static final long DONE_MILLIS = 4000L;
    private static boolean wasRunning;
    private static long doneUntil;
    private static int buttonX;
    private static int buttonY;
    private static int buttonW;
    private static boolean buttonShown;

    private AnalysisHud() {
    }

    private static boolean visible() {
        if (Minecraft.getInstance().level == null) {
            wasRunning = false;
            doneUntil = 0L;
            return false;
        }
        AnalysisManager manager = AnalysisManager.get();
        boolean running = manager.isRunning() && manager.plan() == null;
        if (wasRunning && !running && manager.isReady()) {
            doneUntil = System.currentTimeMillis() + DONE_MILLIS;
        }
        wasRunning = running;
        return running || System.currentTimeMillis() < doneUntil;
    }

    private static int top() {
        return SccNotice.active() ? SccNotice.maxBottom() + 4 : 6;
    }

    /** Original {@code AnalysisHud.renderInWorld}, called from the HUD callback. */
    public static void renderInWorld(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null && !minecraft.options.hideGui && minecraft.player != null) {
            if (visible()) {
                draw(graphics, false, -1, -1);
            }
        }
    }

    /** Original {@code ScreenEvent.Render.Post} handler, registered per screen. */
    public static void renderScreen(GuiGraphics graphics, int mouseX, int mouseY) {
        buttonShown = false;
        Screen screen = Minecraft.getInstance().screen;
        if (showsOn(screen) && visible()) {
            draw(graphics, true, mouseX, mouseY);
        }
    }

    /**
     * Original {@code ScreenEvent.MouseButtonPressed.Pre} handler. Returns false
     * to cancel the click, as the original cancels the event.
     */
    public static boolean click(double mouseX, double mouseY, int button) {
        if (button == 0 && buttonShown && showsOn(Minecraft.getInstance().screen)) {
            if (!(mouseX < buttonX) && !(mouseX >= buttonX + buttonW)
                    && !(mouseY < buttonY) && !(mouseY >= buttonY + 12)) {
                AnalysisScreen.open(Minecraft.getInstance().screen, null);
                return false;
            }
        }
        return true;
    }

    private static boolean showsOn(Screen screen) {
        return screen != null && !screen.getClass().getName().startsWith("de.scc.calculator.");
    }

    private static void draw(GuiGraphics graphics, boolean onScreen, int mouseX, int mouseY) {
        Minecraft minecraft = Minecraft.getInstance();
        AnalysisManager manager = AnalysisManager.get();
        boolean running = manager.isRunning();
        int y = top();
        int height = running && onScreen ? H_SCREEN : (running ? H_WORLD : 20);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 400.0F);
        graphics.fill(X, y, X + W, y + height, 0xF0000000 | SccGui.PANEL & 0xFFFFFF);
        graphics.fill(X, y, X + W, y + 1, SccGui.BORDER);
        graphics.fill(X, y + height - 1, X + W, y + height, SccGui.BORDER);
        graphics.fill(X, y, X + 1, y + height, SccGui.BORDER);
        graphics.fill(X + W - 1, y, X + W, y + height, SccGui.BORDER);
        graphics.fill(X, y, X + 2, y + height, running ? SccGui.ACCENT : SccGui.GOOD);
        if (!running) {
            graphics.drawString(minecraft.font, Component.translatable("scc.hud.analysis.done").getString(),
                    X + 7, y + 6, SccGui.GOOD, false);
        } else {
            int percent = (int) Math.round(Math.max(0.0, Math.min(1.0, manager.progress())) * 100.0);
            String label = Component.translatable("scc.hud.analysis.running").getString();
            String shown = percent + "%";
            graphics.drawString(minecraft.font,
                    minecraft.font.plainSubstrByWidth(label, 130 - minecraft.font.width(shown)),
                    X + 7, y + 5, SccGui.TEXT, false);
            graphics.drawString(minecraft.font, shown, X + W - 6 - minecraft.font.width(shown), y + 5,
                    SccGui.ACCENT, false);
            int bar = y + 16;
            graphics.fill(X + 7, bar, X + W - 6, bar + 3, SccGui.BAR_BG);
            graphics.fill(X + 7, bar, X + 7 + (int) ((W - 13) * percent / 100.0), bar + 3, SccGui.ACCENT);
            if (onScreen) {
                String text = Component.translatable("scc.hud.analysis.button").getString();
                buttonW = W - 13;
                buttonX = X + 7;
                buttonY = y + 25;
                boolean hovered = mouseX >= buttonX && mouseX < buttonX + buttonW
                        && mouseY >= buttonY && mouseY < buttonY + 12;
                graphics.fill(buttonX, buttonY, buttonX + buttonW, buttonY + 12,
                        hovered ? SccGui.ACCENT : SccGui.HEADER);
                graphics.drawString(minecraft.font, text,
                        buttonX + (buttonW - minecraft.font.width(text)) / 2, buttonY + 2,
                        hovered ? SccGui.BG : SccGui.TEXT, false);
                buttonShown = true;
            } else {
                var key = SccClientRegistry.OPEN_CALCULATOR_KEY;
                String text = key == null ? "" : Component
                        .translatable("scc.hud.analysis.key", key.getTranslatedKeyMessage()).getString();
                graphics.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(text, W - 13),
                        X + 7, y + 23, SccGui.MUTED, false);
            }
        }
        pose.popPose();
    }
}
