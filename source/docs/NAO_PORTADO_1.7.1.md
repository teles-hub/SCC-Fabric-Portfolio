# O que nao foi portado do SCC original (referencia 1.7.1)

Gerado a partir do censo da trilha F: 984 classes originais, 705 no escopo revisado, 279 fora do escopo.

## 1. Fora do escopo (nao revisadas para port)

### gear (73)

`BladeAbilities`, `BladeCooldownPayload`, `BowAbilities`, `ConstellationExpansionItem`, `ConstellationPedestalBlock`, `ConstellationPedestalMenu`, `ExoEvents`, `GadgetEvents`, `GadgetLights`, `Gauntlet`, `GearActionPayload`, `GearDesign`, `GearEffect`, `GearEnchants`, `GearEnergy`, `GearEvents`, `GearLink`, `GearModEvents`, `GearModules`, `GearScreens`, `GearSwingPayload`, `GravityBoots`, `GravityFrame`, `GravityGauntletItem`, `GravityGrenadeEntity`, `GravityGrenadeItem`, `GravityHolder`, `LittleStarEntity`, `LittleStarItem`, `MiniSunBlock`, `MiniSunBlockEntity`, `MiniSunEntity`, `MiniSunItem`, `ModuleActionPayload`, `ModuleEvents`, `ModuleInfo`, `ModuleStockPayload`, `OmniMiningUpgradeItem`, `OrbitFormationItem`, `OrbitHide`, `OrbitLightBlock`, `OrbitRole`, `OrbitSatelliteItem`, `OrbitSyncPayload`, `OrbitTicker`, `OrbitTogglePayload`, `PlanetariumBlock`, `PlanetariumBlockEntity`, `PlanetariumMenu`, `PlasmaSickleEntity`, `PocketActionPayload`, `PocketMenu`, `ShieldEvents`, `StarAnvilBlock`, `StarAnvilMenu`, `StarArrowEntity`, `StarBoltEntity`, `StarBubbleItem`, `StarCoreItem`, `StarGadgets`, `StarLassoItem`, `StarShieldItem`, `StellarBladeItem`, `StellarBowItem`, `StellarDrillItem`, `StellarExoItem`, `StellarGear`, `StellarGearItem`, `StellarModule`, `StellarModuleItem`, `StellarPocket`, `StellarPocketItem`, `TimeStop`

### telas/render de gear (36)

`ConstellationPedestalScreen`, `ExoArmorModel`, `ExoClient`, `ExoFx`, `ExoModelClient`, `ExoScreen`, `GadgetClient`, `GearChargeWarning`, `GearClient`, `GearHologram`, `GearLook`, `GearPanel`, `GravityClient`, `HammerPreview`, `LittleStarLight`, `LittleStarRenderer`, `MiniSunRenderer`, `ModuleHud`, `ModuleQuickScreen`, `ModuleScreen`, `ModuleSounds`, `OrbitLook`, `PlanetariumProjection`, `PlanetariumRenderer`, `PlanetariumScreen`, `PlasmaSickleRenderer`, `PocketScreen`, `PocketWheelScreen`, `StarAnvilScreen`, `StarArrowRenderer`, `StarShieldRenderer`, `StarSightClient`, `StarVoxels`, `StarWingsClient`, `StellarGearScreen`, `VoxelMesh`

### sistema estelar (34)

`ConfinementCoilBlock`, `Conjunctions`, `CradleDeckBlock`, `CradleObeliskBlock`, `FocusPylonBlock`, `ForgeNetProcessor`, `GreatCradleBlock`, `GreatCrafterBlock`, `GreatCrafterBlockEntity`, `GreatCrafterMenu`, `GreatHarvester`, `GreatHarvesterBlock`, `HarvesterMastBlock`, `HarvesterMirrorBlock`, `LensItem`, `Multiblock`, `MultiblockDeckBlock`, `MultiblockPillarBlock`, `Photons`, `SkyEvents`, `SkyHarvesterBlock`, `SkyHarvesterBlockEntity`, `SkyHarvesterMenu`, `SkyObject`, `StarBurstPayload`, `StarChartItem`, `StarForgeBlock`, `StarForgeBlockEntity`, `StarForgeFrameBlock`, `StarForgeMenu`, `StarForgingRecipe`, `StellarCradleBlock`, `StellarCradleBlockEntity`, `StellarCradleMenu`

### telas/render estelares (17)

`BlackHole`, `CradleClient`, `CradleShow`, `ForgeClient`, `GreatCrafterRenderer`, `GreatHarvesterRenderer`, `HarvesterClient`, `SkyHarvesterRenderer`, `SkyShader`, `SpyglassSky`, `StarForgeRenderer`, `StarFx`, `StarParts`, `StarQuarryRenderer`, `StarSkyRenderer`, `StellarCradleRenderer`, `VoxelHole`

### sistema cosmico (15)

`ClaimMods`, `Cosmos`, `CosmosModEvents`, `Crater`, `GravityLift`, `GravityLiftBlock`, `GravityLiftBlockEntity`, `MeteorEntity`, `MeteorLoot`, `MeteorShowers`, `MeteoriteBlock`, `Meteors`, `SkySensorBlock`, `SkySensorBlockEntity`, `SkySensorMenu`

### mod ausente no alvo: ae2 (11)

`Ae2AntennaBlockEntity`, `Ae2Bridge`, `Ae2Craft`, `Ae2Events`, `Ae2Hooks`, `Ae2Inscribers`, `Ae2Kinds`, `Ae2MeStore`, `Ae2Provider`, `Ae2Shared`, `Ae2Tanks`

### telas/render cosmicas (9)

`CosmosClient`, `CosmosTooltips`, `GravityLiftRenderer`, `LiftClient`, `MeteorClient`, `MeteorRenderer`, `ShootingStars`, `SkyFeaturesClient`, `SkySensorScreen`

### mod ausente no alvo: chisel (6)

`ChippedChisel`, `ChiselGroups`, `ChiselMod`, `ChiselSource`, `ChiselStation`, `Chisels`

### mod ausente no alvo: lognet (6)

`LnAccess`, `LnCraft`, `LnEndpoint`, `LnHooks`, `LnNames`, `LnStorage`

### mod ausente no alvo: powah (6)

`EnergizingSocketBlock`, `EnergizingSocketBlockEntity`, `EnergizingSocketMenu`, `PowahOrb`, `PowahRods`, `PowahSocket`

### mod ausente no alvo: create (5)

`CreateAssembly`, `CreateClipboard`, `CreateCrafters`, `CreateFan`, `CreateKit`

### mod ausente no alvo: enderio (5)

`EnderIoConduits`, `EnderIoHooks`, `EnderIoToolSlots`, `SccConduitConnectionConfig`, `SccNetworkConduit`

### mod ausente no alvo: rs (5)

`RsCraft`, `RsHooks`, `RsNet`, `RsSccStorage`, `RsStore`

### mod ausente no alvo: ars (4)

`ArsSites`, `ArsSource`, `ArsSourceJars`, `ArsSourceReach`

### mod ausente no alvo: replication (4)

`LinkFactory`, `MatterLinkWithReplication`, `ReplicationBridge`, `ReplicationRecipes`

### cliente Powah (3)

`EnergizingSocketRenderer`, `EnergizingSocketScreen`, `SocketClient`

### mod ausente no alvo: blueprint (3)

`BlueprintFiles`, `BlueprintMaterials`, `GadgetBlueprint`

### mod ausente no alvo: effortless (3)

`EffortlessBridge`, `EffortlessClient`, `EffortlessEvents`

### mod ausente no alvo: justdire (3)

`GooDrops`, `JustDireRecipes`, `JustDireTools`

### mod ausente no alvo: apothic (2)

`AffixRarity`, `RavenInfusion`

### mod ausente no alvo: ftbteams (2)

`FtbTeamsBridge`, `FtbTeamsHooks`

### mod ausente no alvo: mekanism (2)

`MekChemicals`, `QioStore`

### mod ausente no alvo: sticks (2)

`StickBridge`, `StickEvents`

### mod ausente no alvo: actuallyadditions (1)

`AaReconstructor`

### mod ausente no alvo: custommachinery (1)

`CmMachines`

### mod ausente no alvo: domum (1)

`ArchitectsCutter`

### mod ausente no alvo: draconic (1)

`DeFusion`

### mod ausente no alvo: extendedcrafting (1)

`EcTables`

### mod ausente no alvo: ftbic (1)

`FtbicSlots`

### mod ausente no alvo: hbm (1)

`HbmMachineSlots`

### mod ausente no alvo: ifsouls (1)

`IfSouls`

### mod ausente no alvo: industrialforegoing (1)

`IfPotionBrewer`

### mod ausente no alvo: ironfurnaces (1)

`IronFurnaceCatalysts`

### mod ausente no alvo: kubejs (1)

`SccKubeJSPlugin`

### mod ausente no alvo: ltxi (1)

`LtxMachines`

### mod ausente no alvo: magic (1)

`MagicMods`

### mod ausente no alvo: mmr (1)

`MmrMachines`

### mod ausente no alvo: mysticalagriculture (1)

`SoulExtraction`

### mod ausente no alvo: mysticalautomation (1)

`Altarnator`

### mod ausente no alvo: neovitae (1)

`NeoVitae`

### mod ausente no alvo: occultism (1)

`OccultismRitual`

### mod ausente no alvo: oritech (1)

`OritechTanks`

### mod ausente no alvo: polymorph (1)

`PolymorphCompat`

### mod ausente no alvo: qed (1)

`QedBridge`

### mod ausente no alvo: rechiseled (1)

`RechiseledChisel`

### mod ausente no alvo: villagers (1)

`VillagerTrades`

## 2. No escopo, descartadas com motivo

### de.scc.calculator.api.event (1)

- `CradleStageChangedEvent`: Postado so por star/StellarCradleBlockEntity e consumido por KubeJS; Cradle nao existe no port (star fora de escopo); reintroduzir se o Cradle for portado

### de.scc.calculator.calc (2)

- `PlanChildRemoved`: Classe vazia @Deprecated, sem referencias no jar 1.7.1; codigo morto
- `RecipeIndexRemoved`: Classe vazia @Deprecated, sem referencias no jar 1.7.1; codigo morto

### de.scc.calculator.client (22)

- `AsleepMarker`: marker de mundo usa StarFx.glow(BEAM)/ribbon (estelar fora de escopo); tooltip já em AsleepAreas.markerTooltip
- `CraftingGridFill`: Preenchimento da grade de crafting do EMI; EMI nao esta no Cobbleverse (viewer e REI)
- `FacadeLevelView`: helper de ModelData do FacadeBakedModel (NeoForge); sem uso quando a fachada é BER
- `FacadeRefresh`: ModelDataManager.requestRefresh do NeoForge; Fabric renderiza fachada por BER, sem model data
- `MatterFluidClient`: IClientFluidTypeExtensions sobre ReplicationBridge; Replication não está no port
- `MatterLinkClientEvents`: limpa ReplicationRecipes no logout; compat Replication ausente
- `MissingIngredients`: Overlay de faltantes consumido so pelos handlers JEI/EMI; nenhum dos dois esta no Cobbleverse (viewer e REI)
- `NetworkTint`: classe vazia (só construtor privado), código morto
- `ObservatoryRenderer`: renderer estelar (StarFx, ObservatoryBlockEntity), fora de escopo
- `PortOverlay`: feixes usam StarFx.glow(BEAM)/ribbon; sistema estelar fora de escopo
- `QuarrySurveyOverlay`: usa StarFx.LASER/ribbon (Types.far); fora de escopo
- `SccRenderBuffers`: RegisterRenderBuffersEvent é só NeoForge; sem render buffer a registrar no Fabric
- `Shaders`: probe Iris usado só por sky/wormhole (estelar fora de escopo)
- `StarLogClient`: subsistema estelar (StarLogScreen/StarLog), fora de escopo
- `StarLogToast`: toast de milestone estelar, fora de escopo
- `SubstanceItemRenderer`: depende de Mekanism (comentário do port); compat ausente
- `WormholeClickClient`: subsistema wormhole fora de escopo (decisão 2026-12-10)
- `WormholeFx`: wormhole + StarFx, fora de escopo
- `WormholePortalRenderer`: wormhole + StarFx, fora de escopo
- `WormholeRiftRenderer`: wormhole + StarFx, fora de escopo
- `WormholeViewClient`: wormhole view + StarFx, fora de escopo
- `WormholeViewScene`: cena da wormhole view, fora de escopo

### de.scc.calculator.client.screen (14)

- `ConstellationData`: Sistema de constelacao/astronomia ausente no port (sem network/Constellation ou payloads); omissao documentada em CalculatorControllerScreen e WrenchRadialScreen.
- `ConstellationScreen`: Sem equivalente; documentada como nao portada em CalculatorControllerScreen.java:46 e WrenchRadialScreen.
- `ConstellationView`: Sem equivalente; view astronomica (RenderSystem/BufferBuilder de constelacao) sem subsistema no port.
- `JustGooeyCalculatorScreen`: Tela da maquina de Just Dire Things; mod ausente no alvo Cobbleverse
- `JustTransformationCalculatorScreen`: Tela da maquina de Just Dire Things; mod ausente no alvo Cobbleverse
- `ObservatoryScreen`: Subsistema de observatorio/astronomia ausente no port (ObservatoryBlock/Menu e ObservatoryRenderer sem contraparte).
- `ReconstructorCalculatorScreen`: Tela da Reconstructor Calculator (Actually Additions); mod ausente no alvo Cobbleverse
- `SkyHarvesterScreen`: Subsistema estelar/sky ausente no port (SkyHarvesterBlock/Entity sem contraparte).
- `SkyMap`: Mapa do ceu/constelacoes; subsistema astronomico ausente no port.
- `StarChartScreen`: Subsistema estelar/astronomia ausente no port.
- `StarForgeScreen`: StarForge ausente no port; ledger de StarProvider ja marca o subsistema estelar fora de escopo.
- `StarLogScreen`: StarLog/astronomia ausente no port (StarLogClient tambem MISSING).
- `StellarCradleScreen`: StellarCradle ausente no port; subsistema estelar fora do escopo.
- `WormholeGateScreen`: WormholeGateBlock/Entity ausentes no port (so mencoes em config/guia); subsistema wormhole fora do escopo.

### de.scc.calculator.compat (4)

- `BridgeGuard`: guard de reentrancia usado so por bridges AE2/RS (Ae2MeStore, RsSccStorage); mods ausentes no alvo
- `GadgetLink`: integracao com buildinggadgets2; mod ausente no alvo
- `SccInfoPages`: paginas de info de itens dependem de gear/StellarGear (fora de escopo) e mods ausentes (Powah, apothic, draconic...)
- `StorageParts`: sem chamadores na 1.7.1 (reflective helper morto)

### de.scc.calculator.compat.emi (4)

- `EmiIntegration`: EMI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `EmiRecipeSource`: EMI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `SccEmiPlugin`: EMI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `StarForgingEmi`: sem subsistema estelar no port (StarForgingRecipe e STAR_FORGE ausentes); nao ha categoria EMI de star forging

### de.scc.calculator.compat.jade (2)

- `StarProvider`: SkyHarvester, StellarCradle e StarForge nao existem no port (subsistema estelar fora do port)
- `WormholeProvider`: nao ha WormholeGateBlock/BlockEntity no port (so mencoes em config/guia)

### de.scc.calculator.compat.jei (13)

- `CraftingTerminalTransferHandler`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `CustomRecipeTransferHandler`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `FacadeJeiRecipes`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `JeiIntegration`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `JeiRecipeSource`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `MissingIngredientDecorator`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `SccGhostSlots`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `SccGuiAreas`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `SccJeiPlugin`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `SccScreenBounds`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar
- `StarAnvilCategory`: StellarGear/StarAnvil nao existem no port
- `StarForgingCategory`: StarForgingRecipe e STAR_FORGE nao existem no port
- `StockTransferError`: JEI nao faz parte do Cobbleverse 1.8.x (viewer do alvo e REI 16.0.799); integracao opcional, nao portar

### de.scc.calculator.compat.projecte (4)

- `EmcFactory`: ProjectE ignorado por decisao do usuario (2026-12-11); mod sem alvo
- `EmcLinks`: ProjectE ignorado por decisao do usuario (2026-12-11); mod sem alvo
- `EmcStore`: ProjectE ignorado por decisao do usuario (2026-12-11); mod sem alvo
- `KnowledgeCache`: ProjectE ignorado por decisao do usuario (2026-12-11); mod sem alvo

### de.scc.calculator.compat.tacz (1)

- `GunSmithBench`: Integracao TACZ nao existe no port e o mod nao faz parte do alvo

### de.scc.calculator.mixin (15)

- `BuildingGadgetsMixin`: mixin do Building Gadgets 2; mod ausente no alvo (prune_compat.sh remove)
- `EffortlessAe2Mixin`: mixin do Effortless Building (+AE2); mods ausentes no alvo (prune_compat.sh remove)
- `EffortlessClientMixin`: mixin do Effortless Building (+AE2); mods ausentes no alvo (prune_compat.sh remove)
- `EffortlessRenderMixin`: mixin do Effortless Building (+AE2); mods ausentes no alvo (prune_compat.sh remove)
- `GravityCameraMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityDirectionMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityDropMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityEntityMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityLivingMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityLocalPlayerMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityOverlayMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityPlayerMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityProjectileMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityRenderMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar
- `GravityTeleportMixin`: mixin do sistema de gravidade (gear); pacote gear fora do escopo estelar

### de.scc.calculator.network (59)

- `Ae2MaxAnswerPayload`: Compat AE2: mod ausente no port (build.gradle sem AE2); payload de resposta do max de AE2.
- `Ae2MaxProbes`: Compat AE2 ausente; probes de estoque AE2 (import de.scc.calculator.compat.ae2.Ae2Hooks).
- `Ae2MaxRequestPayload`: Compat AE2 ausente; request de max AE2 (Ae2Hooks).
- `AssemblyStation`: Integração Create ausente (sem de.scc.calculator.compat.create no port); estação de assembly do Create.
- `CablePaint`: Classe vazia no original (CablePaint.java: só construtor privado) - código morto.
- `CastingTableView`: Integração de mod ausente (estação de casting/pouring, sem dep no port).
- `Constellation`: Subsistema estelar/cósmico fora de escopo (censo: estelar fora de escopo); só chaves de lang citadas no port.
- `ConstellationOpenPayload`: Subsistema estelar fora de escopo; sem equivalente no port.
- `ConstellationPartPayload`: Subsistema estelar fora de escopo; sem equivalente no port.
- `ConstellationRequestPayload`: Subsistema estelar fora de escopo; sem equivalente no port.
- `CrafterStation`: Integração Create ausente (CreateCrafters/CreateKit não existem no port).
- `CuttingBoardStation`: Integração de mod ausente (tábua de corte, Farmer's Delight); sem dep no port.
- `EmcLinkBlock`: Compat ProjectE ausente (EmcLinks não existe no port).
- `EmcLinkBlockEntity`: Compat ProjectE ausente; owner/burn/shownState do link EMC não aplicáveis.
- `EmcShownPayload`: Compat ProjectE ausente; payload de EMC exibido não aplicável.
- `GooDropsPayload`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `GrillStation`: Integração de mod ausente (grill, Farmer's Delight); sem dep no port.
- `JustGooeyCalculatorBlock`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `JustGooeyCalculatorBlockEntity`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `JustGooeyCalculatorMenu`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `JustTransformationCalculatorBlock`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `JustTransformationCalculatorBlockEntity`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `JustTransformationCalculatorMenu`: Integracao com Just Dire Things (justdirethings); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `LinkTargets`: Compat AE2 ausente; link/unlink de alvos AE2 não aplicável.
- `LoadedChunks`: Infraestrutura de eventos de chunk do NeoForge sem consumidor no port (FactoryReport não portado); substituível por ServerLevel.hasChunkAt.
- `MachineDrain`: Depende de AE2Tanks e MekChemicals, ambos ausentes; drenagem de máquinas para a rede não aplicável.
- `MekRecipeSwitch`: Compat Mekanism ausente (MekChemicals não existe no port).
- `MekRotary`: Compat Mekanism ausente; sem equivalente.
- `ObservatoryBlock`: subsistema estelar/observatorio fora de escopo (CENSO_FIDELIDADE:279 fora de escopo)
- `ObservatoryBlockEntity`: subsistema estelar/observatorio fora de escopo
- `ObservatoryPayload`: subsistema estelar/observatorio fora de escopo
- `PanelMigration`: migracao de paineis de mundos antigos (usada so por NetworkBlockEntity/PanelPlacement originais); nao se aplica a um port novo
- `RavenInfuser`: infusor do Apothic (import de.scc.calculator.compat.apothic.RavenInfusion); mod ausente no alvo
- `RecipeIdUtil`: codigo morto: 0 usos na 1.7.1 (grep RecipeIdUtil. no decompilado)
- `ReconstructorCalculatorBlock`: Integracao com Actually Additions (AaReconstructor); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `ReconstructorCalculatorBlockEntity`: Integracao com Actually Additions (AaReconstructor); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `ReconstructorCalculatorMenu`: Integracao com Actually Additions (AaReconstructor); mod ausente no alvo Cobbleverse (ABSENT_MODS do censo)
- `SccAliases`: aliases de ids antigos de blocos para migracao; o port novo nao carrega ids legados e nao ha uso
- `SidelessGuard`: guard para classes Sided da lib com.valoryk.vlib; mod ausente no alvo
- `StarLog`: subsistema estelar fora de escopo
- `StarLogPayload`: subsistema estelar fora de escopo
- `StarLogbookItem`: subsistema estelar fora de escopo
- `StarStats`: subsistema estelar fora de escopo
- `StarStatsPayload`: subsistema estelar fora de escopo
- `WormholeColorPayload`: subsistema Wormhole ausente no port (censo: fora de escopo)
- `WormholeColors`: subsistema Wormhole ausente no port
- `WormholeGateBlock`: subsistema Wormhole ausente no port
- `WormholeGateBlockEntity`: subsistema Wormhole ausente no port
- `WormholeGateMenu`: subsistema Wormhole ausente no port
- `WormholeGates`: subsistema Wormhole ausente no port
- `WormholeOpenPayload`: subsistema Wormhole ausente no port
- `WormholePortalEntity`: subsistema Wormhole ausente no port
- `WormholeRemote`: subsistema Wormhole ausente no port; so a config SccServerConfig menciona wormhole
- `WormholeRemoteItem`: subsistema Wormhole ausente no port
- `WormholeRenamePayload`: subsistema Wormhole ausente no port
- `WormholeTravel`: subsistema Wormhole ausente no port
- `WormholeView`: subsistema Wormhole ausente no port
- `WormholeViewPayload`: subsistema Wormhole ausente no port
- `WormholeViewRequestPayload`: subsistema Wormhole ausente no port

## 3. Portadas com limitacao documentada (ADAPTADA com perda citada)

98 classes. Lista completa no ledger do censo (docs/port/LEDGER_FIDELIDADE_1.7.1_2026-12-12.csv). Principais:

- `de.scc.calculator.SccConfig`: Port SccConfig.java:26-33 camada minima; original 1.7.1 SccConfig.java:368-417 carrega scc-client.json com migrate()+sanitize(); port carrega config/scc/config.json via ConfigData 
- `de.scc.calculator.SccLog`: Ponte JUL com os 7 mesmos metodos; sem writer de arquivo, roll de 2 MB, begin/flush; on() ligado a JUL FINE em vez de SccConfig.logDetail; original SccLog.java:80-165 escreve logs/
- `de.scc.calculator.SccMixinPlugin`: Port SccMixinPlugin.java:28-31 sempre retorna true; original filtra mixins Effortless/BuildingGadgets; scc.mixins.json do port so declara mixins de nucleo, entao os filtrados nao e
- `de.scc.calculator.SccProfiler`: SccProfiler.java: mesma logica de marcas/GC/alocacao/relatorio; /scc profile on|off|reset|report em SccCommands (saida so no chat - DoctorPayload nao portado); marcas ligadas em Sc
- `de.scc.calculator.SccServerConfig`: Estrutura equivalente; power default false (Cobbleverse) vs true no original; faltam orbitVisualsEnabled, bigHarvesterPhotons/Matter, hugeHarvester* e justTransformMaxKeep
- `de.scc.calculator.SuperCoolCalculator`: ModInitializer do Fabric vs construtor @Mod; mantem config, registros, rede e eventos; hooks de compat EnderIO/Ln/Replication/Rs e SccLog.begin(versao) sem contraparte
- `de.scc.calculator.api.SccMachines`: SccMachines.java:63-80: accepts() omite o filtro LtxMachines.runsStep do original; demais membros equivalentes; compat.ltxi ausente no port
- `de.scc.calculator.api.SccTerminal`: SccTerminal.java:23-53: ENTRIES LinkedHashMap com putIfAbsent (primeiro ganha; original ultimo ganha), entries() imutavel, Handle sem screen(), count() clampa negativos; javadoc do
- `de.scc.calculator.api.event.CraftingJobFinishedEvent`: api/event/CraftingJobFinishedEvent.java: mesmos campos/getters; post por lista estatica de listeners (Fabric sem event bus) e disparo em SccTerminalBlockEntity.announceFinished par
- `de.scc.calculator.calc.AnalysisManager`: Port reescrito: sem cache analysis.dat, sem pendingDelta e sem pickSource JEI/EMI; viewerRetried mantido (116-126); diferencas em PLANO_CHERRY_PICK_SCC_1.7.1.txt A4
- `de.scc.calculator.calc.RecipeBook`: RecipeBook.java: RecipePolicy substitui SccConfig/CreateFan e SoulExtraction.rewrite sumiu; duplicateOfCrafting inverte a condicao de namespace (1.7.1:81 !equals; port:115 equals) 
- `de.scc.calculator.calc.SccExtraRecipes`: SccExtraRecipes.java: addContainers reduzido a agua/lava (74-78); ids fill_bucket->bucket/; composting ordena so por encode (1.7.1 poe vanilla primeiro)
- `de.scc.calculator.calc.VanillaRecipeSource`: client/VanillaRecipeSource.java delega a LevelRecipeSource; CraftOrders.usable virou usable() local; sem catalisador star_forging e com pots Cobblemon; SccExtraRecipes/providers no
- `de.scc.calculator.calc.ViewerRecipeSource`: calc/ViewerRecipeSource.java e so o hook de deadline; a varredura EMI vive em client/emi/EmiRecipeSource.java com degradacoes documentadas (43-49)
- `de.scc.calculator.client.AnalysisHud`: ScreenEvent.Render/Mouse→renderScreen/click (PlatformClientEvents); hasResult()→plan()==null; reset em level==null perdido
- `de.scc.calculator.client.CraftingMonitorRenderer`: progresso por fração de passo (sem done/count); reasonKey mapeia status; facade via drawFacade
- `de.scc.calculator.client.FacadeBakedModel`: fachada via BER; wrapper ModelData/xray sem equivalente no Fabric
- `de.scc.calculator.client.RecipeRulesClient`: migrateOnce omitido (sem regras do controller no snapshot); menus via SccTerminalView
- `de.scc.calculator.client.RequesterPlanner`: plano síncrono via CalculationEngine; fila fatiada, AE2 e trades omitidos (documentado)
- `de.scc.calculator.client.SccDoctor`: client/SccDoctor.java: mesma abertura do NetworkReportScreen e diagnostico do CraftSim; sem GooDrops (Just Dire Things fora do alvo)
- `de.scc.calculator.client.SccHitch`: client/SccHitch.java: mesma deteccao de hitch (>100 ms apos 30 s de warmup), throttle de 5 s, GC e heap no log; mede o intervalo entre ticks do cliente (sem RenderFrameEvent no Fab
- `de.scc.calculator.client.SccKeyMappings`: 11 de 12 teclas; POCKET não registrada (PocketWheelScreen ausente); LOCK_SLOT sem contexto/modificador
- `de.scc.calculator.client.SccSettingsScreen`: linhas reduzidas (preloadDesigns, recipeViewerMarks, openKeyWithoutItem, stockHistory, módulos, gravity, gear, estelares); fonte e som de job extras
- `de.scc.calculator.client.SccTooltips`: linhas de compat/estrela omitidas; registries renomeados; quarries via QuarryTierProfile
- `de.scc.calculator.client.StorageFillRenderer`: client/renderer/StorageFillRenderer.java: gauge/barra registrado para o storage; sem modo xray
- `de.scc.calculator.client.TradeBook`: CraftSim.plan→RequesterPlanner.plan; capacity/poolKey/shortfall omitidos
- `de.scc.calculator.client.guide.Guide`: Modelo chapter/page/part e ids de capitulo; header documenta DeferredHolder->SccHolder e capitulos nao portados; Kind.IMAGE e Page.image nao existem no port
- `de.scc.calculator.client.guide.GuideRecipes`: Port GuideRecipes.java:65-87 replica original :52-81 para crafting vanilla; ramo StarForgingRecipe omitido (documentado no header); Shown.forge sempre false e energy 0
- `de.scc.calculator.client.guide.GuideScreen`: Mesmos parts/scroll/ancoras exceto IMAGE: original calcula imageWidth/imageHeight; switch do port nao tem caso IMAGE e os helpers nao existem
- `de.scc.calculator.client.screen.CalculatorControllerScreen`: Header: "adaptations and omissions" - mapView/upgrade/ghost slots/popups omitidos; editores movidos para Controller*Panel e ControllerRuleEditor.
- `de.scc.calculator.client.screen.CalculatorMonitorScreen`: Report vem de CalculatorMonitorMenu data slots (BE hosted pode ser shell); aviso de quimicos sem item e clique para NetworkReportScreen omitidos (header).
- `de.scc.calculator.client.screen.ControllerMaterialPanel`: Sem Screen owner: picks usam o item da mao em vez de ItemPickerScreen; SccSettings/StarFx via ControllerPanelSupport (header).
- `de.scc.calculator.client.screen.CustomFlowScreen`: Clique de link no mapa virou no-op (CustomRecipeMenu.linkButton sem equivalente); hover de fluido usa nome do bucket/registry id - documentado.
- `de.scc.calculator.client.screen.CustomRecipeScreen`: Menu trocado por ProcessingCalculatorMenu; containerTick() omitido porque JeiTransfer nao foi portado; display quimico/fluido adaptado (header).
- `de.scc.calculator.client.screen.InterfaceScreen`: Template quimico omitido; ConnectorFilterPayload ausente; renderSlotContents nao existe em 1.21.1 - documentado no header.
- `de.scc.calculator.client.screen.ItemPickerScreen`: Chemical ids de Mekanism omitidos (sem compat Mekanism); fluid keys mantidos - documentado.
- `de.scc.calculator.client.screen.JobBoardScreen`: JobsPanel.refresh passou a (Level, BlockPos) sem o BE; constantes VIA_TOAST/VIA_MONITOR; demais fluxos de painel/toast iguais (header).
- `de.scc.calculator.client.screen.JobStrip`: update(TerminalBlockEntity)->update(String): relatorio vem do protocolo de job-detail, nao do BE (header: "Only divergence").
- `de.scc.calculator.client.screen.JobsPanel`: refresh sem o BE; notas de rede via SccNetworkView; outras divergencias de infraestrutura documentadas no header.
- `de.scc.calculator.client.screen.LogicEditorScreen`: Modo "step" do choice fill/step/edge omitido e largura do yield difere; registry/payload renomeados no port.
- `de.scc.calculator.client.screen.MachineOverviewScreen`: Header: clique direito volta ao terminal sem abrir; posicao do terminal vem do menu; adaptacoes documentadas.
- `de.scc.calculator.client.screen.NetCheckScreen`: AsleepMarker.markOne (marcadores em beam) nao portado; PacketDistributor->PlatformNetworkClient; header documenta.
- `de.scc.calculator.client.screen.NetworkAntennaScreen`: Equivalente SccAntennaScreen; LinkTargets.canLink reduzido ao ramo wireless porque AE2/Gadget nao estao no port (header).
- `de.scc.calculator.client.screen.NetworkToolScreen`: Botao/atalho de Constellation omitido (screen nao portada); NetCheck usa a posicao do relatorio (header).
- `de.scc.calculator.client.screen.OrderClient`: reuseContainers virou flag de sessao (SccConfig nao tem); envio TerminalItemPayload sem plano omitido (payload inexistente) - documentado.
- `de.scc.calculator.client.screen.OrderDialog`: Resposta onAe2Max omitida (payload/handler ausentes); reuseContainers de sessao; header lista adaptacoes.
- `de.scc.calculator.client.screen.QuarrySurveyScreen`: Overlay omitido; mapa em painel mantem reach box/area; sliders/fields/tooltips/reset preservados (header).
- `de.scc.calculator.client.screen.RequesterScreen`: Equivalente SccRequesterScreen; Row.gaps nao persistido -> linhas de ingrediente faltante omitidas; jobFails nao existe (header).
- `de.scc.calculator.client.screen.RestockScreen`: JeiTransfer nao portado: ramo de transferencia de receita do containerTick ausente; ghost slots/drag seguem.
- `de.scc.calculator.client.screen.SccPanelScreen`: SccFonts/UiHooks ausentes: grip aplica escala vanilla sem persistir por janela, fonte vanilla e hover override omitido (header).
- `de.scc.calculator.client.screen.SearchQuery`: ModList->FabricLoader e texto de affix do Apothic omitido (tooltip so vanilla) - documentado.
- `de.scc.calculator.client.screen.StarQuarryScreen`: Header: NBT do BE nao sincroniza no client; preview omitido; lista de encontrados, hint adiado e nome/icone do fill-item omitidos (dados indisponiveis).
- `de.scc.calculator.client.screen.StorageConnectorScreen`: Equivalente SccStorageConnectorScreen; nome de tanque quimico e aviso de rede de energia estrangeira omitidos; ConnectorFilterPayload ausente (header).
- `de.scc.calculator.client.screen.TerminalIngredients`: Reescrita sobre SccNetworkTerminalScreen.storageEntryAt; ramos orderDialog/jobsPanel e transform de escala do original nao existem; chemical mantem "sem ingrediente" (header).
- `de.scc.calculator.client.screen.TerminalScreen`: Equivalente SccTerminalScreen; terminalSide() omitido e adaptacoes documentadas no header.
- `de.scc.calculator.client.screen.TransferCalculatorScreen`: Header: stage seed sem menu.side(), apenas item, chemical tab desabilitada sem Mekanism, source/raridade nunca detectados; ProcessorConfigScreen nao portada.
- `de.scc.calculator.client.screen.TransmitterScreen`: Equivalente SccTransmitterScreen; contadores/back button omitidos, sem os 3 upgrade slots virtuais (header).
- `de.scc.calculator.client.screen.WrenchRadialScreen`: Cunha "sky" e atalho de Constellation omitidos (screens nao portadas); anel/paginas/hover mantidos - header.
- `de.scc.calculator.compat.DropEvents`: BlockDropsEvent do NeoForge nao existe no Fabric 1.21.1; assinatura mantida e drops inalterados (documentado na classe)
- `de.scc.calculator.compat.jade.ProcessingCalculatorProvider`: port mantem machine/working/why/chisel/job/modules/ports/ownbook; omite fan/recon/reconState, dilation e fuel; job vem de heldJob()+queue.jobById
- `de.scc.calculator.compat.jade.SccJadePlugin`: port registra 23 dos 26 providers - faltam STAR (SkyHarvester/StarForge/StellarCradle), WORMHOLE e SKY_FEATURES
- `de.scc.calculator.compat.jade.SkyFeaturesProvider`: compat/jade/SkyFeaturesProvider.java: parte do Gravity Lift portada (fe/cap, rede, ride, power-free) e registrada no SccJadePlugin; SkySensor/Planetarium sao do sistema estelar e n
- `de.scc.calculator.compat.jade.StorageConnectorProvider`: port omite linhas me/rsnet/foreign; linked=hasItem/Fluid/EnergyEndpoint vs isConnected(); voided=voidedItems() vs voidedCount(); flow=name().toLowerCase vs id()
- `de.scc.calculator.network.AdvancedProcessingCalculatorBlockEntity`: mesmo roteamento multi-lado/portas e batch; energia e lados via ProcessingCalculatorSideModes/SccMachineProcessor, com mensagens de config reduzidas (AdvancedProcessingCalculatorBl
- `de.scc.calculator.network.BreakingCalculatorBlockEntity`: mesma ferramenta/filtros/overdrive/grade e NBT; handlers NeoForge trocados por SccItemStackHandler/Fabric e mensagens de upgrade reduzidas (BreakingCalculatorBlockEntity.java vs or
- `de.scc.calculator.network.CableLinks`: Propriedades de conexão por lado agora em SccCableBlock.propertyFor e atualizadas em SccCableBusBlock.hasNetworkPort (sem helpers withLinks/refresh).
- `de.scc.calculator.network.CalculatorMonitorBlock`: mesmo shape por face, uso (shift cicla slot, senão abre menu) e waterlog; port usa MonitorBlocks/SccPanelProps, menu sem side e drops com dados do BE (CalculatorMonitorBlock.java v
- `de.scc.calculator.network.ChiselCalculatorBlock`: mesmo shell (menu no servidor, PASS sem BE); base ProcessingCalculatorBlock com SccTier e PlatformMenuHelper; BE/menu equivalentes (ChiselCalculatorBlock.java vs original 1-36)
- `de.scc.calculator.network.ConstructorBlock`: mesmo FACING/menu; port sem CableLinks/Waterlog e sem wrench tag, com facade shift-use e SccFacadeShell; ticker/menu equivalentes (ConstructorBlock.java vs original 1-97)
- `de.scc.calculator.network.ConstructorBlockEntity`: mesmo filtro/modo/ordem/every/placed em NBT, place/drop e giveBack; usa SccNetworkView transacional e THROWN_TAG, mas sem o check SccProtection.Reach/twoPart/isUnobstructed do orig
- `de.scc.calculator.network.ControllerRemotePayload`: mesmos campos pos/tag; codec manual com limite 1MB e handle sem IPayloadContext (clientHandler) (ControllerRemotePayload.java vs original 1-18)
- `de.scc.calculator.network.CreativeStorageBlock`: mesmo use abre menu e PASS sem BE; port adiciona getDrops preservando filtro, invalidação de cache e SccFacadeShell; menu SccStorageConnectorMenu (CreativeStorageBlock.java vs orig
- `de.scc.calculator.network.DestructorBlock`: mesmo FACING/menu/dropTool; port sem CableLinks/Waterlog (bus hospeda a peça), sem useItemOn de chave, adiciona remoção de facade em shift-use e SccFacadeShell (DestructorBlock.jav
- `de.scc.calculator.network.DestructorBlockEntity`: mesmo filtro/every/slot de ferramenta/status e NBT, drops direto na rede; sem mending de XP e hooks de fake-player (documentado), ConstructorFilter e SccItemStackHandler (Destructo
- `de.scc.calculator.network.FluidBuckets`: mesmos parse/fluidOf/emptyFromStorage e BUCKET=1000; fill/empty/fillCarried e variantes químicas Mekanism foram reduzidos, com interação de balde em SccTerminalMenu:178 e refill em
- `de.scc.calculator.network.ItemCollectorBlockEntity`: mesmos range/every/filter/collected em NBT e sweep/insert, sync de updates; ConstructorFilter no lugar de ItemFilter, grace de item lançado por tickCount+THROWN_TAG e sem claimOk/S
- `de.scc.calculator.network.JobDetails`: mesmas linhas overview/detail e answer; CraftJob->SccCraftJobQueue.Job, CraftStep->PlannedStep e campos vivos sem equivalente omitidos/derivados (JobDetails.java vs original 1-516)
- `de.scc.calculator.network.JobWake`: Contadores de chegada/liberação do job fazem parte da fila simplificada SccCraftJobQueue (sem classe própria).
- `de.scc.calculator.network.LegacyCalculatorRecipe`: recipe/LegacyCalculatorRecipe.java: matches/assemble/canCraftInDimensions identicos; sem CommonHooks no Fabric, usa sempre o ramo sem jogador do original (modulos voltam como remai
- `de.scc.calculator.network.LogicCalculatorBlock`: mesmo facing/owner/editor/sinal 6 lados e ticker; port abre LogicPayload.open sem SccSecurity.check(BUILD) na abertura (original LogicCalculatorBlock.java:41-47 checava; save em Lo