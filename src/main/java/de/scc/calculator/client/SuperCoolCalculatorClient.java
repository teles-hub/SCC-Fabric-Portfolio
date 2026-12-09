package de.scc.calculator.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import de.scc.calculator.network.DesignBrushItem;
import net.fabricmc.fabric.api.client.rendering.v1.AtlasSourceTypeRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entrypoint de cliente (substitui @Mod(dist = CLIENT)). */
@Environment(EnvType.CLIENT)
public class SuperCoolCalculatorClient implements ClientModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("SCC-Client");

    @Override
    public void onInitializeClient() {
        LOGGER.info("Inicializando cliente do SCC (Fabric 1.21.1)...");

        PlatformNetworkClient.registerClientReceivers();

        SccClientRegistry.registerScreens();
        de.scc.calculator.client.screen.ProcessingCalculatorScreens.register();
        SccClientRegistry.registerRenderers();
        SccClientRegistry.registerRenderLayers();
        SccClientRegistry.registerKeybinds();
        SccClientRegistry.registerColorProviders();
        SccClientRegistry.registerPickBlockCallbacks();
        SccGuiModels.register();
        // TODO (secao 5 do guia): renderizadores de entidade, shaders, camadas de jogador,
        // HUD, reload listeners, ceu, IClientItemExtensions, ArmorRenderer.

        GravityLiftClient.install();

        PlatformClientEvents.registerClientEvents();
        SccThemeBridge.install();
        BlockDesignClient.init();
        DesignBrushItem.setScreenOpener(DesignBrushScreen::open);
        AtlasSourceTypeRegistry.register(DesignSpriteSource.ID, DesignSpriteSource.TYPE);

        LOGGER.info("Cliente do SCC inicializado.");
    }
}
