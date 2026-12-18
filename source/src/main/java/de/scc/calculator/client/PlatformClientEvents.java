package de.scc.calculator.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import de.scc.calculator.SccConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.CalculatorScreen;
import de.scc.calculator.client.screen.JobsPanel;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.mixin.client.AbstractContainerScreenAccessor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccCableBlockEntity;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.GuideItem;
import de.scc.calculator.client.guide.GuideScreen;
import de.scc.calculator.client.screen.StorageOverviewScreen;
import de.scc.calculator.client.screen.AnalysisStatusScreen;
import de.scc.calculator.client.screen.ItemPickerScreen;
import de.scc.calculator.network.payload.LocateResultPayload;
import de.scc.calculator.network.payload.WirelessOpenPayload;
import de.scc.calculator.network.payload.WirelessToolPayload;

/** Eventos de CLIENTE. */
@Environment(EnvType.CLIENT)
public final class PlatformClientEvents {

    /** Shared 10-tick gate of the original WIRELESS/WIRELESS_CRAFTING keys. */
    private static int wirelessCooldown;

    private PlatformClientEvents() {
    }

    @FunctionalInterface
    public interface ScreenRenderPost {
        void render(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float partialTick);
    }

    public static void registerClientEvents() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> SccConfig.save());
        // Original ScreenEvent.Opening: remember whether a recipe viewer was opened from an SCC screen.
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> RecipeViewerContext.track(screen));
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> {
                    FacadeTracker.clear();
                    ClientTerminalCache.clear();
                    SccNetworkTerminalScreen.resetCraftJobs();
                    SccNetworkTerminalScreen.resetLastOpen();
                    JobsPanel.reset();
                });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            SccHitch.tick(client);
            FacadeTracker.tick();
            SccNetworkHum.tick(client);
            de.scc.calculator.client.UpgradeFxClient.tick();
            AnalysisManager.get().tick(SccConfig.get().analysisMillisPerTick);
            // Original SccClientEvents.clientTick: notice ageing and the job-detail key.
            SccNotice.tick();
            JobToast.tick(client);
            NetStockTooltip.tick();
            // Original SccClientEvents.tickFlip: the manual eases open while GuideScreen shows.
            GuideItem.flip = ease(GuideItem.flip, client.screen instanceof GuideScreen);
            if (client.player == null || client.level == null) return;
            // Original WRENCH_MENU opens the radial while a wrench is held.
            // The analysis key has its own default now; the analysis panel only
            // opens when no screen was just opened.
            while (SccClientRegistry.WRENCH_MENU != null && SccClientRegistry.WRENCH_MENU.consumeClick()) {
                de.scc.calculator.client.screen.WrenchRadialScreen.open();
            }
            if (SccClientRegistry.OPEN_STORAGE_PANEL_KEY != null
                    && SccClientRegistry.OPEN_STORAGE_PANEL_KEY.consumeClick()
                    && client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && (client.level.getBlockEntity(hit.getBlockPos()) instanceof SccStorageBlockEntity
                    || client.level.getBlockEntity(hit.getBlockPos()) instanceof SccCableBlockEntity
                    || client.level.getBlockEntity(hit.getBlockPos()) instanceof SccTerminalBlockEntity)) {
                StorageOverviewScreen.open(hit.getBlockPos());
                PlatformNetworkClient.requestStorageOverview(hit.getBlockPos());
            }
            // Original SccKeyMappings.OPEN. The storage panel above also defaults
            // to C, so it runs first and this one only fires when no screen was
            // just opened by it.
            while (SccClientRegistry.OPEN_CALCULATOR_KEY != null
                    && SccClientRegistry.OPEN_CALCULATOR_KEY.consumeClick()) {
                if (client.screen == null && client.player != null) {
                    openCalculator(client.player.getMainHandItem(), null);
                }
            }
            // Original SccKeyMappings.SEARCH.
            while (SccClientRegistry.SEARCH_KEY != null && SccClientRegistry.SEARCH_KEY.consumeClick()) {
                client.setScreen(new ItemPickerScreen(null));
            }
            // Original WIRELESS/WIRELESS_CRAFTING share one 10-tick cooldown; when
            // both fire in the same tick the plain terminal wins (crafting && !wireless).
            boolean wireless = false;
            boolean wirelessCrafting = false;
            while (SccClientRegistry.WIRELESS_KEY != null && SccClientRegistry.WIRELESS_KEY.consumeClick()) {
                wireless = true;
            }
            while (SccClientRegistry.WIRELESS_CRAFTING_KEY != null
                    && SccClientRegistry.WIRELESS_CRAFTING_KEY.consumeClick()) {
                wirelessCrafting = true;
            }
            if (wirelessCooldown > 0) {
                wirelessCooldown--;
            } else if (wireless || wirelessCrafting) {
                wirelessCooldown = 10;
                PlatformNetworkClient.sendToServer(new WirelessOpenPayload(wirelessCrafting && !wireless));
            }
            // Original HotbarLocks.tick (ALT+K).
            HotbarLocks.tick(client);
            if (SccClientRegistry.OPEN_ANALYSIS_STATUS_KEY != null
                    && SccClientRegistry.OPEN_ANALYSIS_STATUS_KEY.consumeClick()
                    && client.screen == null) {
                client.setScreen(new AnalysisStatusScreen());
            }
            if (SccClientRegistry.OPEN_SETTINGS_KEY != null
                    && SccClientRegistry.OPEN_SETTINGS_KEY.consumeClick()
                    && client.screen == null) {
                client.setScreen(new SccSettingsScreen(null));
            }
            while (SccClientRegistry.TOGGLE_ANIMATIONS_KEY != null
                    && SccClientRegistry.TOGGLE_ANIMATIONS_KEY.consumeClick()) {
                SccConfig config = SccConfig.get();
                config.starAnimations = !config.starAnimations;
                SccConfig.save();
                announce("scc.settings.starAnimations", config.starAnimations);
            }
            while (SccClientRegistry.TOGGLE_MAGNET_KEY != null
                    && SccClientRegistry.TOGGLE_MAGNET_KEY.consumeClick()) {
                // Original SccClientEvents.java:262-264 sent WirelessToolPayload(TOGGLE_MAGNET);
                // the server toggles the saved RestockConfig and reports it back.
                PlatformNetworkClient.sendToServer(new WirelessToolPayload(WirelessToolPayload.TOGGLE_MAGNET));
            }
            while (SccClientRegistry.TOGGLE_SOUNDS_KEY != null
                    && SccClientRegistry.TOGGLE_SOUNDS_KEY.consumeClick()) {
                SccConfig config = SccConfig.get();
                config.starSounds = !config.starSounds;
                SccConfig.save();
                announce("scc.settings.starSounds", config.starSounds);
            }
        });
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            ScreenKeyboardEvents.allowKeyPress(screen)
                    .register((s, key, scancode, modifiers) -> onScreenKeyPressed(s, key, scancode));
            // Original ScreenEvent.MouseButtonPressed.Pre: a click on a fresh toast opens its job board.
            ScreenMouseEvents.allowMouseClick(screen)
                    .register((s, mouseX, mouseY, button) -> JobToast.click(mouseX, mouseY, button));
            // Original AnalysisHud ScreenEvent.Render.Post / MouseButtonPressed.Pre subscribers.
            ScreenEvents.afterRender(screen)
                    .register((s, graphics, mouseX, mouseY, partialTick) ->
                            AnalysisHud.renderScreen(graphics, mouseX, mouseY));
            ScreenMouseEvents.allowMouseClick(screen)
                    .register((s, mouseX, mouseY, button) -> AnalysisHud.click(mouseX, mouseY, button));
            // Original HotbarLocks.screen (ContainerScreenEvent.Render.Foreground).
            if (screen instanceof AbstractContainerScreen<?> container) {
                ScreenEvents.afterRender(screen).register((s, graphics, mouseX, mouseY, partialTick) ->
                        HotbarLocks.renderSlots(container, graphics));
            }
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(CollectorOverlay::render);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(LocateOverlay::render);
        // Original SccClientSetup: LocateResultPayload.clientHandler = LocateOverlay::receive.
        LocateResultPayload.clientHandler = LocateOverlay::receive;
        // Original SccClientEvents.onSystemChat: the notice policy hides the matching chat line.
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> AutocraftNotices.allows(message));
        HudRenderCallback.EVENT.register((graphics, tickCounter) -> {
            WrenchHud.render(graphics);
            // Original HotbarLocks.hud (RenderGuiLayerEvent.Post of the hotbar layer).
            HotbarLocks.renderHud(graphics);
            // Original SccClientEvents.renderHudLayer.
            if (!Minecraft.getInstance().options.hideGui) {
                SccNotice.render(graphics, tickCounter.getGameTimeDeltaPartialTick(false));
                AnalysisHud.renderInWorld(graphics);
            }
        });
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            // Original SccTooltips.onTooltip: generic description, tier, quarry
            // power, perk, wireless link, wrench mode and storage lines.
            SccTooltips.append(stack, lines);
        });
    }

    /**
     * CORRECAO: ScreenEvent.Render.Post do NeoForge equivale a ScreenEvents.afterRender(screen), NAO a HudRenderCallback.
     * O registro e feito por tela, no AFTER_INIT.
     */
    public static void onScreenRenderPost(ScreenRenderPost callback) {
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) ->
                ScreenEvents.afterRender(screen).register(callback::render));
    }

    /**
     * Original {@code SccClientEvents.onScreenKeyPressed}: OPEN over an item opens
     * the calculator. Returns false to cancel the key, as the original cancels the event.
     */
    private static boolean onScreenKeyPressed(Screen screen, int key, int scancode) {
        // Original HotbarLocks.key is a separate subscriber: ALT+K over an
        // inventory slot toggles the lock and cancels the key.
        if (screen instanceof AbstractContainerScreen<?> container && !typing(screen)
                && HotbarLocks.key(container, key, scancode)) {
            return false;
        }
        if (screen instanceof CalculatorScreen || screen instanceof ItemPickerScreen || typing(screen)) {
            return true;
        }
        // Original SccClientEvents.onScreenKeyPressed checks SEARCH before OPEN.
        KeyMapping search = SccClientRegistry.SEARCH_KEY;
        if (search != null && search.matches(key, scancode)) {
            Minecraft.getInstance().setScreen(new ItemPickerScreen(screen));
            return false;
        }
        KeyMapping open = SccClientRegistry.OPEN_CALCULATOR_KEY;
        if (open == null || !open.matches(key, scancode)) {
            return true;
        }
        ItemStack hovered = hoveredStack(screen);
        if (hovered.isEmpty()) {
            return true;
        }
        CalculatorScreen.open(StackKey.of(hovered), screen);
        return false;
    }

    /** Original {@code SccClientEvents.announce}. */
    private static void announce(String key, boolean on) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.displayClientMessage(Component.translatable(key)
                    .append(": ")
                    .append(Component.translatable(on ? "scc.settings.on" : "scc.settings.off")), true);
        }
    }

    /** Original {@code SccClientEvents.openWith}; the item picker fallback is not ported. */
    private static void openCalculator(ItemStack stack, Screen parent) {
        if (!stack.isEmpty()) {
            CalculatorScreen.open(StackKey.of(stack), parent);
        }
    }

    /** Original {@code SccClientEvents.hoveredStack}. */
    private static ItemStack hoveredStack(Screen screen) {
        ItemStack hovered = RecipeViewers.hoveredStack(screen);
        if (!hovered.isEmpty()) {
            return hovered;
        }
        if (screen instanceof SccNetworkTerminalScreen<?> terminal) {
            ItemStack stack = terminal.hoveredStack();
            if (!stack.isEmpty()) {
                return stack;
            }
        }
        if (screen instanceof AbstractContainerScreen<?> container) {
            Slot slot = ((AbstractContainerScreenAccessor) container).scc_getHoveredSlot();
            if (slot != null && slot.hasItem()) {
                return slot.getItem();
            }
        }
        return ItemStack.EMPTY;
    }

    /** Minimal {@code KeyFocus.typing}: a text field in the focus chain. */
    private static boolean typing(Screen screen) {
        GuiEventListener focused = screen.getFocused();
        for (int depth = 0; focused != null && depth < 16; depth++) {
            if (focused.isFocused() && (focused instanceof EditBox || focused instanceof MultiLineEditBox)) {
                return true;
            }
            focused = focused instanceof ContainerEventHandler container ? container.getFocused() : null;
        }
        return false;
    }

    /** Original {@code SccClientEvents.ease}: 0.25 per tick, clamped to [0, 1]. */
    private static float ease(float value, boolean opening) {
        float next = value + (opening ? 0.25F : -0.25F);
        return next < 0.0F ? 0.0F : (next > 1.0F ? 1.0F : next);
    }
}
