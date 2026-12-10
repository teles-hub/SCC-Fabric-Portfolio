package de.scc.calculator.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import de.scc.calculator.network.DesignBrushItem;
import de.scc.calculator.network.GuideItem;
import de.scc.calculator.client.guide.GuideOpener;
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
        StockHistoryClient.init();
        RecentOrdersClient.init();
        de.scc.calculator.client.screen.StockChart.init();

        SccClientRegistry.registerScreens();
        de.scc.calculator.client.screen.ProcessingCalculatorScreens.register();
        SccClientRegistry.registerRenderers();
        SccClientRegistry.registerRenderLayers();
        SccClientRegistry.registerKeybinds();
        SccClientRegistry.registerColorProviders();
        SccClientRegistry.registerItemProperties();
        SccClientRegistry.registerPickBlockCallbacks();
        SccGuiModels.register();
        // Secao 5 do guia (triagem Q22). Portados: AnalysisHud (HUD de analise, via
        // PlatformClientEvents) e SccTooltips (linhas extras de tooltip). Ja estavam:
        // WrenchHud, SccNotice, JobToast, HotbarLocks, AutocraftNotices, CollectorOverlay,
        // LocateOverlay, UpgradeFxClient, SccThemeLoader e os renderers de cabo/fachada/
        // monitores.
        // Pulados por dependerem do StarFx de mundo/Shaders (sistema estelar fora de
        // escopo, UI_PORT_QUEUE.md:210): PortOverlay, QuarrySurveyOverlay,
        // DistributorOverlay.java:52-134 (feixes) e AsleepMarker.java:117-192 (marcador;
        // o texto do tooltip ja esta em AsleepAreas.markerTooltip).
        // Pulados por dependerem de subsistemas ausentes: NetStockTooltip.java:6,143
        // (StockQueryPayload e StockTooltips do servidor nao portados, SccConfig.stockTooltip
        // ausente, FluidUtil e do NeoForge); WirelessPoseLayer.java:28 (WirelessPosePayload/
        // WirelessPoseClient); SccTooltipColors.java:8 (sem evento equivalente no Fabric e as
        // cores de TooltipRenderUtil sao constantes privadas - exigiria mixin novo);
        // FacadeItemRenderer/SubstanceItemRenderer (Fabric nao tem IClientItemExtensions; a
        // fachada ja usa SccGuiModels e SubstanceItemRenderer.java:19,34 depende de Mekanism);
        // StorageFillRenderer/CraftingTerminalRenderer (StorageSymbols e os auxiliares de
        // fachada/pose ainda ausentes).
        // Shaders, ceu, renderers de star/observatory/wormhole e ArmorRenderer do gear:
        // fora de escopo (sistema estelar e gear).

        GravityLiftClient.install();

        PlatformClientEvents.registerClientEvents();
        SccThemeBridge.install();
        SccThemeLoader.init();
        BlockDesignClient.init();
        DesignBrushItem.setScreenOpener(DesignBrushScreen::open);
        // The guide opener is client-only; inject it into the common item.
        GuideItem.setOpener(GuideOpener::open);
        AtlasSourceTypeRegistry.register(DesignSpriteSource.ID, DesignSpriteSource.TYPE);

        LOGGER.info("Cliente do SCC inicializado.");
    }
}
