package de.scc.calculator;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.scc.calculator.data.SccBalance;
import de.scc.calculator.network.SccStorageLimits;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.StorageTier;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import net.fabricmc.loader.api.FabricLoader;

public final class SccServerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static SccServerConfig INSTANCE;
    public boolean power = false;
    public boolean requireController = true;
    public int controllerCapacity = 4000000;
    public int controllerTransfer = 100000;
    public int powerVersion = 0;
    public int powerFactor = 100;
    public boolean security = false;
    public int timeDilation = 8;
    public int chrononCost2x = 1;
    public int chrononCost4x = 4;
    public int chrononCost8x = 16;
    public int cradleFoodPerChronon = 40;
    public boolean timeDilationEnabled = true;
    public int dilationStep1 = 2;
    public int dilationStep2 = 4;
    public int dilationStep3 = 8;
    public int breakBlocksBasic = 1;
    public int breakBlocksRedDwarf = 1;
    public int breakBlocksYellowStar = 1;
    public int breakBlocksBlueGiant = 4;
    public int breakBlocksNeutronStar = 8;
    public int breakBlocksSingularity = 16;
    public int breakTicksBasic = 40;
    public int breakTicksRedDwarf = 20;
    public int breakTicksYellowStar = 10;
    public int breakTicksBlueGiant = 10;
    public int breakTicksNeutronStar = 10;
    public int breakTicksSingularity = 10;
    public boolean overdrive = true;
    public int overdriveMax = 128;
    public int chrononResonanceMax = 50;
    public int overdriveRampSeconds = 15;
    public int overdriveCost1 = 1;
    public int overdriveCost2 = 2;
    public int overdriveCost3 = 4;
    public int overdriveCost4 = 8;
    public int breakVersion = 0;
    public int quarryTicksBasic = 10;
    public int quarryTicksRedDwarf = 5;
    public int quarryTicksYellowStar = 2;
    public int quarryTicksBlueGiant = 1;
    public int quarryTicksNeutronStar = 1;
    public int quarryTicksSingularity = 1;
    public int quarryFeBasic = 800;
    public int quarryFeRedDwarf = 1000;
    public int quarryFeYellowStar = 1200;
    public int quarryFeBlueGiant = 1500;
    public int quarryFeNeutronStar = 2000;
    public int quarryFeSingularity = 2500;
    public boolean quarryLoadsWorkChunk = true;
    public boolean quarryLoadsOwnChunk = true;
    public int quarrySurveyBonus = 150;
    public int orbitMagicResistPerStrength = 15;
    public int orbitMagicResistCap = 60;
    public int harvestSpeed = 100;
    public int forgeEnergy = 100;
    public int harvestEnergy = 100;
    public int photonOutput = 100;
    public int photonRange = 16;
    public boolean conjunctions = true;
    public boolean skyHarvesterNoSky = false;
    public int skyHarvesterNoSkyCost = 200;
    public int wormholeCap = 16384;
    public int instantCrafts = 256;
    public int parallelSteps = 4;
    public int wormholeBase = 1000;
    public int wormholePerBlock = 10;
    public int wormholeDimension = 50000;
    public int wormholeCooldown = 5;
    public boolean wormholeLeashed = true;
    public int wormholeRemoteCost = 150;
    public int wormholeRemoteCooldown = 30;
    public int wormholeRemoteOpen = 10;
    public boolean wormholeRemoteShared = true;
    public boolean wormholePreview = true;
    public boolean stockTooltips = true;
    public boolean stockHistory = true;
    public boolean factoryLog = true;
    public boolean furnaceXp = true;
    public boolean bredSeedsAsIngredients = true;
    public boolean enchantedAsIngredients = true;
    public boolean ae2Provider = true;
    public int cradleSpeed = 100;
    public int cradleRange = 64;
    public int cradleHoleMerges = 1;
    public int cradleHoleMergeBonus = 10000;
    public boolean cradleBlast = false;
    public int distRateBasic = 2000;
    public int distRateRedDwarf = 8000;
    public int distRateYellowStar = 32000;
    public int distRateBlueGiant = 128000;
    public int distRateNeutronStar = 512000;
    public int distRateSingularity = 0;
    public int distTargetsBasic = 16;
    public int distTargetsRedDwarf = 32;
    public int distTargetsYellowStar = 64;
    public int distTargetsBlueGiant = 128;
    public int distTargetsNeutronStar = 256;
    public int distTargetsSingularity = 1024;
    public int distBaseCost = 400;
    public int distTargetCost = 10;
    public int distLossFree = 16;
    public int distLossStep = 16;
    public int distLossMax = 10;
    public int distInfiniteLoss = 15;
    public int distDimensionalLoss = 25;
    public int distVersion = 0;
    public boolean meteors = true;
    public int meteorChance = 12;
    public boolean meteorsAvoidClaims = true;
    public boolean meteorShowers = true;
    public int meteorShowerEvery = 1;
    public int meteorShowerMeteors = 4;
    public boolean littleStarLightBlocks = false;
    public boolean storageWarnings = true;
    public int storageWarnPercent = 90;
    public int orderTimeout = 0;
    public int orderTimeoutMax = 0;
    public long storageItemsBasic = 4000L;
    public long storageItemsRedDwarf = 16000L;
    public long storageItemsYellowStar = 64000L;
    public long storageItemsBlueGiant = 256000L;
    public long storageItemsNeutronStar = 1000000L;
    public long storageItemsSingularity = 0L;
    public long storageTanksBasic = 4L;
    public long storageTanksRedDwarf = 6L;
    public long storageTanksYellowStar = 8L;
    public long storageTanksBlueGiant = 10L;
    public long storageTanksNeutronStar = 12L;
    public long storageTanksSingularity = 0L;
    public long storageFluidPerTankBasic = 4000L;
    public long storageFluidPerTankRedDwarf = 8000L;
    public long storageFluidPerTankYellowStar = 16000L;
    public long storageFluidPerTankBlueGiant = 32000L;
    public long storageFluidPerTankNeutronStar = 64000L;
    public long storageFluidPerTankSingularity = 0L;
    public long storageChemicalPerTankBasic = 64000L;
    public long storageChemicalPerTankRedDwarf = 256000L;
    public long storageChemicalPerTankYellowStar = 1000000L;
    public long storageChemicalPerTankBlueGiant = 4000000L;
    public long storageChemicalPerTankNeutronStar = 16000000L;
    public long storageChemicalPerTankSingularity = 0L;
    public long storageEnergyBasic = 1000000L;
    public long storageEnergyRedDwarf = 4000000L;
    public long storageEnergyYellowStar = 16000000L;
    public long storageEnergyBlueGiant = 64000000L;
    public long storageEnergyNeutronStar = 256000000L;
    public long storageEnergySingularity = 0L;
    public long storageSourceBasic = 40000L;
    public long storageSourceRedDwarf = 160000L;
    public long storageSourceYellowStar = 640000L;
    public long storageSourceBlueGiant = 2560000L;
    public long storageSourceNeutronStar = 10240000L;
    public long storageSourceSingularity = 0L;
    public long storageSoulsBasic = 5000L;
    public long storageSoulsRedDwarf = 20000L;
    public long storageSoulsYellowStar = 80000L;
    public long storageSoulsBlueGiant = 320000L;
    public long storageSoulsNeutronStar = 1280000L;
    public long storageSoulsSingularity = 0L;
    public long calcTicksPerOperationBasic = -1L;
    public long calcTicksPerOperationRedDwarf = -1L;
    public long calcTicksPerOperationYellowStar = -1L;
    public long calcTicksPerOperationBlueGiant = -1L;
    public long calcTicksPerOperationNeutronStar = -1L;
    public long calcTicksPerOperationSingularity = -1L;
    public long calcParallelJobsBasic = -1L;
    public long calcParallelJobsRedDwarf = -1L;
    public long calcParallelJobsYellowStar = -1L;
    public long calcParallelJobsBlueGiant = -1L;
    public long calcParallelJobsNeutronStar = -1L;
    public long calcParallelJobsSingularity = -1L;
    public long calcEnergyPerTickBasic = -1L;
    public long calcEnergyPerTickRedDwarf = -1L;
    public long calcEnergyPerTickYellowStar = -1L;
    public long calcEnergyPerTickBlueGiant = -1L;
    public long calcEnergyPerTickNeutronStar = -1L;
    public long calcEnergyPerTickSingularity = -1L;
    public long calcRangeBonusBasic = -1L;
    public long calcRangeBonusRedDwarf = -1L;
    public long calcRangeBonusYellowStar = -1L;
    public long calcRangeBonusBlueGiant = -1L;
    public long calcRangeBonusNeutronStar = -1L;
    public long calcRangeBonusSingularity = -1L;
    public static final String[] TIER_SUFFIXES = new String[]{"Basic", "RedDwarf", "YellowStar", "BlueGiant", "NeutronStar", "Singularity"};
    public static final String[] STORAGE_PREFIXES = new String[]{
            "storageItems", "storageTanks", "storageFluidPerTank", "storageChemicalPerTank", "storageEnergy", "storageSource", "storageSouls"
    };
    public static final String[] CALC_PREFIXES = new String[]{"calcTicksPerOperation", "calcParallelJobs", "calcEnergyPerTick", "calcRangeBonus"};
    private static final Map<String, Field> TIERED_FIELDS = new ConcurrentHashMap<>();
    public static final Map<String, String> GROUP_BEFORE = Map.of(
            "storageItemsBasic", "scc.gui.report.settings.group.storage", "calcTicksPerOperationBasic", "scc.gui.report.settings.group.calc"
    );
    private static Map<String, SccServerConfig.Setting> settings;

    private static Field tieredField(String prefix, int tier) {
        String name = prefix + TIER_SUFFIXES[Math.max(0, Math.min(5, tier))];
        return TIERED_FIELDS.computeIfAbsent(name, fieldName -> {
            try {
                return SccServerConfig.class.getField(fieldName);
            } catch (NoSuchFieldException error) {
                throw new IllegalArgumentException("unknown tiered setting " + fieldName, error);
            }
        });
    }

    public long tiered(String prefix, int tier) {
        try {
            return tieredField(prefix, tier).getLong(this);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
    }

    private void setTiered(String prefix, int tier, long value) {
        try {
            tieredField(prefix, tier).setLong(this, value);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
    }

    private SccServerConfig() {
    }

    public static SccServerConfig get() {
        if (INSTANCE == null) {
            load();
        }

        return INSTANCE;
    }

    public static void changed() {
        SccServerConfig config = get();
        // Storage limits and calculator tier values live in this server config in
        // the original; the Fabric-side store/properties file is only a legacy view.
        for (String prefix : STORAGE_PREFIXES) {
            for (int tier = 0; tier < TIER_SUFFIXES.length; tier++) {
                SccStorageLimits.set(prefix, tier, config.tiered(prefix, tier));
            }
        }
        StorageTier.reloadLimits();
        for (SccTier tier : SccTier.values()) {
            int index = tier.ordinal();
            long ticks = config.tiered("calcTicksPerOperation", index);
            long jobs = config.tiered("calcParallelJobs", index);
            long energy = config.tiered("calcEnergyPerTick", index);
            long range = config.tiered("calcRangeBonus", index);
            SccBalance.TierValues builtIn = tier.builtIn();
            SccBalance.TierValues values = ticks <= 0L && jobs <= 0L && energy < 0L && range < 0L
                    ? builtIn
                    : new SccBalance.TierValues(
                            ticks > 0L ? (int) Math.min(72000L, ticks) : builtIn.ticksPerOperation(),
                            jobs > 0L ? (int) Math.min(4096L, jobs) : builtIn.parallelJobs(),
                            energy >= 0L ? energy : builtIn.energyPerTick(),
                            range >= 0L ? (int) Math.min(1000000L, range) : builtIn.rangeBonus());
            tier.balance(values.ticksPerOperation(), values.parallelJobs(),
                    values.energyRate(), values.rangeBonus());
        }
    }

    public static Map<String, SccServerConfig.Setting> settings() {
        if (settings != null) {
            return settings;
        }

        LinkedHashMap<String, SccServerConfig.Setting> map = new LinkedHashMap<>();
        add(
                map,
                SccServerConfig.Setting.of("power", "Does the network need power (FE)?", true, 0, 1, () -> get().power ? 1 : 0, value -> get().power = value != 0)
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "requireController",
                        "Does every network need a Calculator Controller?",
                        true,
                        0,
                        1,
                        () -> get().requireController ? 1 : 0,
                        value -> get().requireController = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "controllerCapacity",
                        "How much FE the controller holds.",
                        false,
                        1000,
                        100000000,
                        () -> get().controllerCapacity,
                        value -> get().controllerCapacity = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "controllerTransfer",
                        "How much FE may flow in per tick.",
                        false,
                        1,
                        10000000,
                        () -> get().controllerTransfer,
                        value -> get().controllerTransfer = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "security",
                        "Do players need rights on a network that is not theirs?",
                        true,
                        0,
                        1,
                        () -> get().security ? 1 : 0,
                        value -> get().security = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "powerFactor", "All power costs in percent (100 = normal, 0 = free).", false, 0, 10000, () -> get().powerFactor, value -> get().powerFactor = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "timeDilation",
                        "The highest Time Dilation a Singularity Processing Calculator may use (1 = off, 8 = up to 8x).",
                        false,
                        1,
                        16,
                        () -> get().timeDilation,
                        value -> get().timeDilation = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "chrononCost2x",
                        "Chronon per second for Time Dilation 2x (0 = free).",
                        false,
                        0,
                        10000,
                        () -> get().chrononCost2x,
                        value -> get().chrononCost2x = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "chrononCost4x",
                        "Chronon per second for Time Dilation 4x (0 = free).",
                        false,
                        0,
                        10000,
                        () -> get().chrononCost4x,
                        value -> get().chrononCost4x = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "chrononCost8x",
                        "Chronon per second for Time Dilation 8x (0 = free).",
                        false,
                        0,
                        10000,
                        () -> get().chrononCost8x,
                        value -> get().chrononCost8x = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "timeDilationEnabled",
                        "Is there Time Dilation at all (Singularity Processing Calculator)? Off: no button, no machine is sped up.",
                        true,
                        0,
                        1,
                        () -> get().timeDilationEnabled ? 1 : 0,
                        value -> get().timeDilationEnabled = value != 0
                )
        );

        for (int step = 1; step <= 3; step++) {
            int index = step;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "dilationStep" + step,
                            "Time Dilation step "
                                    + step
                                    + ": how many times faster the machine runs (default "
                                    + (1 << step)
                                    + "x; its cost is chrononCost"
                                    + (1 << step)
                                    + "x).",
                            false,
                            2,
                            16,
                            () -> get().dilationStep(index),
                            value -> get().setDilationStep(index, value)
                    )
            );
        }

        add(
                map,
                SccServerConfig.Setting.of(
                        "overdrive",
                        "Does the Singularity Breaking Calculator have the Chronon Overdrive?",
                        true,
                        0,
                        1,
                        () -> get().overdrive ? 1 : 0,
                        value -> get().overdrive = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "overdriveMax",
                        "Chronon Overdrive: blocks per second at the top step.",
                        false,
                        1,
                        100000,
                        () -> get().overdriveMax,
                        value -> get().overdriveMax = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "overdriveRampSeconds",
                        "Chronon Overdrive: seconds per step while speeding up (4 steps).",
                        false,
                        0,
                        3600,
                        () -> get().overdriveRampSeconds,
                        value -> get().overdriveRampSeconds = value
                )
        );

        for (int cost = 1; cost <= 4; cost++) {
            int index = cost;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "overdriveCost" + cost,
                            "Chronon Overdrive: Chronon per second on step " + cost + " (0 = free).",
                            false,
                            0,
                            10000,
                            () -> get().overdriveCost(index),
                            value -> get().setOverdriveCost(index, value)
                    )
            );
        }

        add(
                map,
                SccServerConfig.Setting.of(
                        "chrononResonanceMax",
                        "Stellar Blade Chronon Resonance: how many upgrades (+1 damage each, the n-th costs n Chronon) a blade may get at the Star Anvil (0 = off, -1 = unlimited).",
                        false,
                        -1,
                        1000000,
                        () -> get().chrononResonanceMax,
                        value -> get().chrononResonanceMax = value
                )
        );
        String[] tiers = new String[]{"Basic", "RedDwarf", "YellowStar", "BlueGiant", "NeutronStar", "Singularity"};

        for (int tier = 0; tier < tiers.length; tier++) {
            int index = tier;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "breakBlocks" + tiers[tier],
                            "Breaking Calculator (" + tiers[tier] + "): blocks per operation.",
                            false,
                            1,
                            1024,
                            () -> get().breakBlocks(index),
                            value -> get().setBreakBlocks(index, value)
                    )
            );
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "breakTicks" + tiers[tier],
                            "Breaking Calculator (" + tiers[tier] + "): ticks between two operations (20 = 1 s).",
                            false,
                            1,
                            1200,
                            () -> get().breakTicks(index),
                            value -> get().setBreakTicks(index, value)
                    )
            );
        }

        for (int tier = 0; tier < tiers.length; tier++) {
            int index = tier;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "quarryTicks" + tiers[tier],
                            "Star Quarry (" + tiers[tier] + "): ticks per operation (lower = faster).",
                            false,
                            1,
                            1200,
                            () -> get().quarryTicks(index),
                            value -> get().setQuarryTicks(index, value)
                    )
            );
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "quarryFe" + tiers[tier],
                            "Star Quarry (" + tiers[tier] + "): FE per block before hardness and cards.",
                            false,
                            0,
                            10000000,
                            () -> get().quarryFe(index),
                            value -> get().setQuarryFe(index, value)
                    )
            );
        }

        add(
                map,
                SccServerConfig.Setting.of(
                        "quarryLoadsWorkChunk",
                        "Star Quarry: does it keep the chunk it is mining loaded (max. 2 chunks; its own chunk: quarryLoadsOwnChunk)? Off: it only mines loaded chunks and comes back to the others later.",
                        true,
                        0,
                        1,
                        () -> get().quarryLoadsWorkChunk ? 1 : 0,
                        value -> get().quarryLoadsWorkChunk = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "quarryLoadsOwnChunk",
                        "Star Quarry: while it runs, does it keep its own chunk loaded and ticking (so it keeps mining with nobody nearby)? Released a few seconds after it stops, finishes or gets a redstone signal.",
                        true,
                        0,
                        1,
                        () -> get().quarryLoadsOwnChunk ? 1 : 0,
                        value -> get().quarryLoadsOwnChunk = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "quarrySurveyBonus",
                        "Star Quarry: with a Quarry Survey Tool in its survey slot the area may be this many percent of the tier's side length (150 = 1.5x, 100 = no bonus).",
                        false,
                        100,
                        400,
                        () -> get().quarrySurveyBonus,
                        value -> get().quarrySurveyBonus = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "orbitMagicResistPerStrength",
                        "Magic Ward satellite: percent less magic damage per strength (one satellite = 1).",
                        false,
                        0,
                        100,
                        () -> get().orbitMagicResistPerStrength,
                        value -> get().orbitMagicResistPerStrength = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "orbitMagicResistCap",
                        "Magic Ward satellite: highest magic damage reduction in percent.",
                        false,
                        0,
                        100,
                        () -> get().orbitMagicResistCap,
                        value -> get().orbitMagicResistCap = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "harvestSpeed", "Sky Harvester speed in percent (100 = normal).", false, 1, 10000, () -> get().harvestSpeed, value -> get().harvestSpeed = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "forgeEnergy",
                        "Star Forge power cost in percent (100 = normal, 0 = free).",
                        false,
                        0,
                        10000,
                        () -> get().forgeEnergy,
                        value -> get().forgeEnergy = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "harvestEnergy",
                        "Sky Harvester power cost in percent (100 = normal, 0 = free).",
                        false,
                        0,
                        10000,
                        () -> get().harvestEnergy,
                        value -> get().harvestEnergy = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "photonOutput",
                        "Sky Harvester photon mode output in percent (100 = normal, 0 = photon mode off).",
                        false,
                        0,
                        10000,
                        () -> get().photonOutput,
                        value -> get().photonOutput = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "photonRange",
                        "Blocks within which Sky Harvesters in photon mode share the sky (0 = no sharing).",
                        false,
                        0,
                        256,
                        () -> get().photonRange,
                        value -> get().photonRange = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "conjunctions",
                        "Do sky conjunctions give the Sky Harvester double yield of the two objects?",
                        true,
                        0,
                        1,
                        () -> get().conjunctions ? 1 : 0,
                        value -> get().conjunctions = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "skyHarvesterNoSky",
                        "Can the Sky Harvester harvest matter without open sky (worlds without a sky, e.g. StoneBlock)? It then uses more power (skyHarvesterNoSkyCost). Photon mode still needs the sky.",
                        true,
                        0,
                        1,
                        () -> get().skyHarvesterNoSky ? 1 : 0,
                        value -> get().skyHarvesterNoSky = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "skyHarvesterNoSkyCost",
                        "Sky Harvester power cost without sky, in percent of its normal cost (200 = double).",
                        false,
                        100,
                        10000,
                        () -> get().skyHarvesterNoSkyCost,
                        value -> get().skyHarvesterNoSkyCost = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeCap",
                        "Most items a Singularity Transfer Calculator moves per run.",
                        false,
                        64,
                        1000000,
                        () -> get().wormholeCap,
                        value -> get().wormholeCap = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "instantCrafts",
                        "Single-step crafts a Singularity crafter finishes in the tick they arrive.",
                        false,
                        0,
                        100000,
                        () -> get().instantCrafts,
                        value -> get().instantCrafts = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "parallelSteps",
                        "Independent steps of one order that run at the same time as their own orders (0 = one step after another).",
                        false,
                        0,
                        16,
                        () -> get().parallelSteps,
                        value -> get().parallelSteps = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeBase",
                        "Wormhole Gate: FE every jump costs, however short.",
                        false,
                        0,
                        100000000,
                        () -> get().wormholeBase,
                        value -> get().wormholeBase = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholePerBlock",
                        "Wormhole Gate: FE per block of distance within one dimension.",
                        false,
                        0,
                        1000000,
                        () -> get().wormholePerBlock,
                        value -> get().wormholePerBlock = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeDimension",
                        "Wormhole Gate: FE for a jump into another dimension (replaces base and distance).",
                        false,
                        0,
                        1000000000,
                        () -> get().wormholeDimension,
                        value -> get().wormholeDimension = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeCooldown",
                        "Wormhole Gate: seconds before a player may jump again.",
                        false,
                        0,
                        3600,
                        () -> get().wormholeCooldown,
                        value -> get().wormholeCooldown = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeLeashed",
                        "Wormhole Gate: do leashed animals travel along?",
                        true,
                        0,
                        1,
                        () -> get().wormholeLeashed ? 1 : 0,
                        value -> get().wormholeLeashed = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeRemoteCost",
                        "Wormhole Remote: price in percent of the gate price for the same jump.",
                        false,
                        0,
                        10000,
                        () -> get().wormholeRemoteCost,
                        value -> get().wormholeRemoteCost = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeRemoteCooldown",
                        "Wormhole Remote: seconds before a player may open the next pocket rift.",
                        false,
                        0,
                        3600,
                        () -> get().wormholeRemoteCooldown,
                        value -> get().wormholeRemoteCooldown = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeRemoteOpen",
                        "Wormhole Remote: seconds a pocket rift stays open.",
                        false,
                        2,
                        120,
                        () -> get().wormholeRemoteOpen,
                        value -> get().wormholeRemoteOpen = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholeRemoteShared",
                        "Wormhole Remote: may other players walk through someone else's pocket rift?",
                        true,
                        0,
                        1,
                        () -> get().wormholeRemoteShared ? 1 : 0,
                        value -> get().wormholeRemoteShared = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "wormholePreview",
                        "Wormhole Gate/Remote: send players a live picture of the destination inside the portal?",
                        true,
                        0,
                        1,
                        () -> get().wormholePreview ? 1 : 0,
                        value -> get().wormholePreview = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "stockTooltips",
                        "Item tooltips: show players with a linked Wireless Terminal how many of the item their network holds?",
                        true,
                        0,
                        1,
                        () -> get().stockTooltips ? 1 : 0,
                        value -> get().stockTooltips = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "stockHistory",
                        "Terminal tooltips: record a 24-hour stock history per item (only items that change or are looked at)?",
                        true,
                        0,
                        1,
                        () -> get().stockHistory ? 1 : 0,
                        value -> get().stockHistory = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "factoryLog",
                        "Stellar Observatory: do networks record how busy their machines are (a few machines per second, kept for 30 days)?",
                        true,
                        0,
                        1,
                        () -> get().factoryLog ? 1 : 0,
                        value -> get().factoryLog = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "ae2Provider",
                        "Does the Network Antenna offer what SCC can build to an AE2 network it touches, so AE2 jobs can use it?",
                        true,
                        0,
                        1,
                        () -> get().ae2Provider ? 1 : 0,
                        value -> get().ae2Provider = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteors",
                        "Do meteors fall at night (craters, or caught by a Sky Harvester)?",
                        true,
                        0,
                        1,
                        () -> get().meteors ? 1 : 0,
                        value -> get().meteors = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteorChance",
                        "Chance per player and night that a meteor falls nearby, in percent.",
                        false,
                        0,
                        100,
                        () -> get().meteorChance,
                        value -> get().meteorChance = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteorsAvoidClaims",
                        "Do meteors avoid claimed chunks (FTB Chunks, Open Parties and Claims) and protected areas?",
                        true,
                        0,
                        1,
                        () -> get().meteorsAvoidClaims ? 1 : 0,
                        value -> get().meteorsAvoidClaims = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteorShowers",
                        "Is every new moon night (see meteorShowerEvery) an announced meteor shower?",
                        true,
                        0,
                        1,
                        () -> get().meteorShowers ? 1 : 0,
                        value -> get().meteorShowers = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteorShowerEvery",
                        "Meteor showers: every how many new moon nights one comes (1 = every new moon, every 8 days).",
                        false,
                        1,
                        100,
                        () -> get().meteorShowerEvery,
                        value -> get().meteorShowerEvery = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "meteorShowerMeteors",
                        "Meteor showers: real meteors per player in a shower night (0 = only shooting stars in the sky).",
                        false,
                        0,
                        20,
                        () -> get().meteorShowerMeteors,
                        value -> get().meteorShowerMeteors = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "storageWarnings",
                        "Warn players with terminal access when a network's storage reaches storageWarnPercent and when it is full?",
                        true,
                        0,
                        1,
                        () -> get().storageWarnings ? 1 : 0,
                        value -> get().storageWarnings = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "storageWarnPercent",
                        "Storage warning: from how many percent full (50-100). It warns again after the storage drops 5 points below.",
                        false,
                        50,
                        100,
                        () -> get().storageWarnPercent,
                        value -> get().storageWarnPercent = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "orderTimeout",
                        "Autocrafting: seconds a waiting order may stand still before it gives up, for players who chose Default in F7 and orders without a player (0 = built-in: 1 min, 6 min while a machine still works).",
                        false,
                        0,
                        604800,
                        () -> get().orderTimeout,
                        value -> get().orderTimeout = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "orderTimeoutMax",
                        "Autocrafting: the longest wait players (F7) and Processing Calculators may choose, in seconds (0 = no limit, Never allowed).",
                        false,
                        0,
                        604800,
                        () -> get().orderTimeoutMax,
                        value -> get().orderTimeoutMax = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "littleStarLightBlocks",
                        "Does the Little Star place invisible light blocks in dark places (as up to 1.4.0)? Off = it only glows on the client.",
                        true,
                        0,
                        1,
                        () -> get().littleStarLightBlocks ? 1 : 0,
                        value -> get().littleStarLightBlocks = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "bredSeedsAsIngredients",
                        "Do bred seeds (items that only differ by breeding traits, e.g. Productive Farming) count as the plain item in recipes? Weakest are used first.",
                        true,
                        0,
                        1,
                        () -> get().bredSeedsAsIngredients ? 1 : 0,
                        value -> get().bredSeedsAsIngredients = value != 0
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "furnaceXp",
                        "Does a Processing Calculator send a furnace's experience into the network as liquid experience?",
                        true,
                        0,
                        1,
                        () -> get().furnaceXp ? 1 : 0,
                        value -> get().furnaceXp = value != 0
                )
        );
        cradle(
                map,
                "cradleSpeed",
                "Stellar Cradle: how fast star lifetimes run, in percent (100 = normal).",
                1,
                100000000,
                () -> get().cradleSpeed,
                value -> get().cradleSpeed = value
        );
        cradle(
                map,
                "cradleRange",
                "Stellar Cradle: range of gravitational interference and black hole mergers, in blocks.",
                0,
                1024,
                () -> get().cradleRange,
                value -> get().cradleRange = value
        );
        cradle(
                map,
                "cradleHoleMerges",
                "Stellar Cradle: how many other black holes one black hole may absorb (0 = they never merge).",
                0,
                1000,
                () -> get().cradleHoleMerges,
                value -> get().cradleHoleMerges = value
        );
        cradle(
                map,
                "cradleHoleMergeBonus",
                "Stellar Cradle: FE/t more limit for each absorbed black hole (10,000 = 10 more items eaten per second).",
                0,
                100000000,
                () -> get().cradleHoleMergeBonus,
                value -> get().cradleHoleMergeBonus = value
        );
        cradle(
                map,
                "cradleFoodPerChronon",
                "Stellar Cradle: how many eaten food items make one Chronon in a black hole (0 = none).",
                0,
                1000000,
                () -> get().cradleFoodPerChronon,
                value -> get().cradleFoodPerChronon = value
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "cradleBlast",
                        "Stellar Cradle: does a failed supernova explode and break blocks?",
                        true,
                        0,
                        1,
                        () -> get().cradleBlast ? 1 : 0,
                        value -> get().cradleBlast = value != 0
                )
        );
        String[] namedTiers = new String[]{"Basic", "RedDwarf", "YellowStar", "BlueGiant", "NeutronStar", "Singularity"};

        for (int tier = 0; tier < namedTiers.length; tier++) {
            int index = tier;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "distRate" + namedTiers[tier],
                            "Stellar Distributor (" + namedTiers[tier] + "): FE per tick for power and charging together" + (tier == 5 ? " (0 = unlimited)." : "."),
                            false,
                            tier == 5 ? 0 : 1,
                            2000000000,
                            () -> get().distRate(index),
                            value -> get().setDistRate(index, value)
                    )
            );
        }

        for (int tier = 0; tier < namedTiers.length; tier++) {
            int index = tier;
            add(
                    map,
                    SccServerConfig.Setting.of(
                            "distTargets" + namedTiers[tier],
                            "Stellar Distributor (" + namedTiers[tier] + "): most blocks it supplies (1-1024).",
                            false,
                            1,
                            1024,
                            () -> get().distTargets(index),
                            value -> get().setDistTargets(index, value)
                    )
            );
        }

        add(
                map,
                SccServerConfig.Setting.of(
                        "distBaseCost",
                        "Stellar Distributor base cost in 1/100 FE per tick (400 = 4 FE/t).",
                        false,
                        0,
                        1000000,
                        () -> get().distBaseCost,
                        value -> get().distBaseCost = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distTargetCost",
                        "Stellar Distributor cost per supplied block in 1/100 FE per tick (10 = 0.1 FE/t).",
                        false,
                        0,
                        100000,
                        () -> get().distTargetCost,
                        value -> get().distTargetCost = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distLossFree",
                        "Stellar Distributor: no transfer loss up to this many blocks.",
                        false,
                        0,
                        100000,
                        () -> get().distLossFree,
                        value -> get().distLossFree = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distLossStep",
                        "Stellar Distributor: +1 % loss per this many blocks beyond that.",
                        false,
                        1,
                        100000,
                        () -> get().distLossStep,
                        value -> get().distLossStep = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distLossMax", "Stellar Distributor: most loss by distance in percent.", false, 0, 90, () -> get().distLossMax, value -> get().distLossMax = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distInfiniteLoss",
                        "Stellar Distributor: loss in percent beyond every range tier (Infinite Range).",
                        false,
                        0,
                        90,
                        () -> get().distInfiniteLoss,
                        value -> get().distInfiniteLoss = value
                )
        );
        add(
                map,
                SccServerConfig.Setting.of(
                        "distDimensionalLoss",
                        "Stellar Distributor: loss in percent into another dimension (Dimensional).",
                        false,
                        0,
                        90,
                        () -> get().distDimensionalLoss,
                        value -> get().distDimensionalLoss = value
                )
        );
        String[] displayTiers = new String[]{"Basic", "Red Dwarf", "Yellow Star", "Blue Giant", "Neutron Star", "Singularity"};
        String fullStorageNote = " A fuller storage keeps its contents and only refuses new inserts.";
        String[][] storageHelp = new String[][]{
                {"storageItems", "Item Storage (%s): items it holds, counted in items, not slots (0 = unlimited)."},
                {
                        "storageTanks",
                        "Fluid and Chemical Storage (%s): tanks, i.e. how many different fluids or chemicals (0 = unlimited). Item Storage: also its number of slots for the 'one slot per type' void mode."
                },
                {"storageFluidPerTank", "Fluid Storage (%s): mB per tank (0 = unlimited, at most 2,000,000,000)."},
                {"storageChemicalPerTank", "Chemical Storage (%s): mB per tank (0 = unlimited)."},
                {"storageEnergy", "Energy Storage (%s): FE it holds (0 = unlimited)."},
                {"storageSource", "Source Storage (%s): Source it holds (0 = unlimited)."},
                {"storageSouls", "Soul Storage (%s): souls it holds (0 = unlimited)."}
        };
        long[] storageMax = new long[]{
                1000000000000000000L, 1000000L, 2000000000L, 1000000000000000000L, 1000000000000000000L, 1000000000000000000L, 1000000000000000000L
        };

        for (int prefix = 0; prefix < storageHelp.length; prefix++) {
            String name = storageHelp[prefix][0];

            for (int tier = 0; tier < 6; tier++) {
                int index = tier;
                add(
                        map,
                        new SccServerConfig.Setting(
                                name + TIER_SUFFIXES[tier],
                                String.format(Locale.ROOT, storageHelp[prefix][1], displayTiers[tier]) + fullStorageNote,
                                false,
                                0L,
                                storageMax[prefix],
                                () -> get().tiered(name, index),
                                value -> get().setTiered(name, index, value)
                        )
                );
            }
        }

        String[][] calcHelp = new String[][]{
                {"calcTicksPerOperation", "Calculators and devices (%s): ticks per work step, 1-72000 (-1 = use the datapack scc_balance/tier)."},
                {"calcParallelJobs", "Calculators (%s): jobs at the same time, 1-4096 (-1 = use the datapack)."},
                {"calcEnergyPerTick", "Calculators and devices (%s): FE per tick a device moves (0 = unlimited, -1 = use the datapack)."},
                {"calcRangeBonus", "Network devices (%s): range in blocks a device adds to the network (-1 = use the datapack)."}
        };
        long[] calcMax = new long[]{72000L, 4096L, 9007199254740991L, 1000000L};

        for (int prefix = 0; prefix < calcHelp.length; prefix++) {
            String name = calcHelp[prefix][0];

            for (int tier = 0; tier < 6; tier++) {
                int index = tier;
                add(
                        map,
                        new SccServerConfig.Setting(
                                name + TIER_SUFFIXES[tier],
                                String.format(Locale.ROOT, calcHelp[prefix][1], displayTiers[tier]),
                                false,
                                -1L,
                                calcMax[prefix],
                                () -> get().tiered(name, index),
                                value -> get().setTiered(name, index, value)
                        )
                );
            }
        }

        settings = map;
        return map;
    }

    private static void cradle(Map<String, SccServerConfig.Setting> map, String name, String help, int min, int max, IntSupplier read, IntConsumer write) {
        add(map, SccServerConfig.Setting.of(name, help, false, min, max, read, write));
    }

    public int distRate(int tier) {
        return switch (tier) {
            case 0 -> this.distRateBasic;
            case 1 -> this.distRateRedDwarf;
            case 2 -> this.distRateYellowStar;
            case 3 -> this.distRateBlueGiant;
            case 4 -> this.distRateNeutronStar;
            default -> this.distRateSingularity;
        };
    }

    private void setDistRate(int tier, int value) {
        switch (tier) {
            case 0:
                this.distRateBasic = value;
                break;
            case 1:
                this.distRateRedDwarf = value;
                break;
            case 2:
                this.distRateYellowStar = value;
                break;
            case 3:
                this.distRateBlueGiant = value;
                break;
            case 4:
                this.distRateNeutronStar = value;
                break;
            default:
                this.distRateSingularity = value;
        }
    }

    public int distTargets(int tier) {
        return switch (tier) {
            case 0 -> this.distTargetsBasic;
            case 1 -> this.distTargetsRedDwarf;
            case 2 -> this.distTargetsYellowStar;
            case 3 -> this.distTargetsBlueGiant;
            case 4 -> this.distTargetsNeutronStar;
            default -> this.distTargetsSingularity;
        };
    }

    private void setDistTargets(int tier, int value) {
        switch (tier) {
            case 0:
                this.distTargetsBasic = value;
                break;
            case 1:
                this.distTargetsRedDwarf = value;
                break;
            case 2:
                this.distTargetsYellowStar = value;
                break;
            case 3:
                this.distTargetsBlueGiant = value;
                break;
            case 4:
                this.distTargetsNeutronStar = value;
                break;
            default:
                this.distTargetsSingularity = value;
        }
    }

    public int dilationStep(int step) {
        return switch (step) {
            case 1 -> this.dilationStep1;
            case 2 -> this.dilationStep2;
            case 3 -> this.dilationStep3;
            default -> 1;
        };
    }

    private void setDilationStep(int step, int value) {
        switch (step) {
            case 1:
                this.dilationStep1 = value;
                break;
            case 2:
                this.dilationStep2 = value;
                break;
            default:
                this.dilationStep3 = value;
        }
    }

    public int overdriveCost(int step) {
        return switch (step) {
            case 1 -> this.overdriveCost1;
            case 2 -> this.overdriveCost2;
            case 3 -> this.overdriveCost3;
            case 4 -> this.overdriveCost4;
            default -> 0;
        };
    }

    private void setOverdriveCost(int step, int value) {
        switch (step) {
            case 1:
                this.overdriveCost1 = value;
                break;
            case 2:
                this.overdriveCost2 = value;
                break;
            case 3:
                this.overdriveCost3 = value;
                break;
            default:
                this.overdriveCost4 = value;
        }
    }

    public int breakBlocks(int tier) {
        return switch (tier) {
            case 0 -> this.breakBlocksBasic;
            case 1 -> this.breakBlocksRedDwarf;
            case 2 -> this.breakBlocksYellowStar;
            case 3 -> this.breakBlocksBlueGiant;
            case 4 -> this.breakBlocksNeutronStar;
            default -> this.breakBlocksSingularity;
        };
    }

    private void setBreakBlocks(int tier, int value) {
        switch (tier) {
            case 0:
                this.breakBlocksBasic = value;
                break;
            case 1:
                this.breakBlocksRedDwarf = value;
                break;
            case 2:
                this.breakBlocksYellowStar = value;
                break;
            case 3:
                this.breakBlocksBlueGiant = value;
                break;
            case 4:
                this.breakBlocksNeutronStar = value;
                break;
            default:
                this.breakBlocksSingularity = value;
        }
    }

    public int breakTicks(int tier) {
        return switch (tier) {
            case 0 -> this.breakTicksBasic;
            case 1 -> this.breakTicksRedDwarf;
            case 2 -> this.breakTicksYellowStar;
            case 3 -> this.breakTicksBlueGiant;
            case 4 -> this.breakTicksNeutronStar;
            default -> this.breakTicksSingularity;
        };
    }

    private void setBreakTicks(int tier, int value) {
        switch (tier) {
            case 0:
                this.breakTicksBasic = value;
                break;
            case 1:
                this.breakTicksRedDwarf = value;
                break;
            case 2:
                this.breakTicksYellowStar = value;
                break;
            case 3:
                this.breakTicksBlueGiant = value;
                break;
            case 4:
                this.breakTicksNeutronStar = value;
                break;
            default:
                this.breakTicksSingularity = value;
        }
    }

    public int quarryTicks(int tier) {
        return switch (tier) {
            case 0 -> this.quarryTicksBasic;
            case 1 -> this.quarryTicksRedDwarf;
            case 2 -> this.quarryTicksYellowStar;
            case 3 -> this.quarryTicksBlueGiant;
            case 4 -> this.quarryTicksNeutronStar;
            default -> this.quarryTicksSingularity;
        };
    }

    private void setQuarryTicks(int tier, int value) {
        switch (tier) {
            case 0:
                this.quarryTicksBasic = value;
                break;
            case 1:
                this.quarryTicksRedDwarf = value;
                break;
            case 2:
                this.quarryTicksYellowStar = value;
                break;
            case 3:
                this.quarryTicksBlueGiant = value;
                break;
            case 4:
                this.quarryTicksNeutronStar = value;
                break;
            default:
                this.quarryTicksSingularity = value;
        }
    }

    public int quarryFe(int tier) {
        return switch (tier) {
            case 0 -> this.quarryFeBasic;
            case 1 -> this.quarryFeRedDwarf;
            case 2 -> this.quarryFeYellowStar;
            case 3 -> this.quarryFeBlueGiant;
            case 4 -> this.quarryFeNeutronStar;
            default -> this.quarryFeSingularity;
        };
    }

    private void setQuarryFe(int tier, int value) {
        switch (tier) {
            case 0:
                this.quarryFeBasic = value;
                break;
            case 1:
                this.quarryFeRedDwarf = value;
                break;
            case 2:
                this.quarryFeYellowStar = value;
                break;
            case 3:
                this.quarryFeBlueGiant = value;
                break;
            case 4:
                this.quarryFeNeutronStar = value;
                break;
            default:
                this.quarryFeSingularity = value;
        }
    }

    private static void add(Map<String, SccServerConfig.Setting> map, SccServerConfig.Setting setting) {
        map.put(setting.name().toLowerCase(Locale.ROOT), setting);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("scc-server.json");
    }

    public static synchronized void load() {
        SccServerConfig loaded = null;

        try {
            Path path = file();
            if (Files.exists(path)) {
                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    loaded = GSON.fromJson(reader, SccServerConfig.class);
                }
            }
        } catch (Exception error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] config/scc-server.json is not readable - using the defaults.", error);
        }

        INSTANCE = loaded == null ? new SccServerConfig() : loaded;
        INSTANCE.clamp();
        settings = null;
        save();
        changed();
    }

    public static synchronized void save() {
        if (INSTANCE != null) {
            INSTANCE.clamp();

            try {
                Path path = file();
                Files.createDirectories(path.getParent());

                try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                    GSON.toJson(INSTANCE, writer);
                }
            } catch (Exception error) {
                SuperCoolCalculator.LOGGER.warn("[SCC] config/scc-server.json could not be written.", error);
            }
        }
    }

    private void clamp() {
        if (this.powerVersion < 1) {
            if (this.controllerCapacity == 200000) {
                this.controllerCapacity = 4000000;
            }

            if (this.controllerTransfer == 5000) {
                this.controllerTransfer = 100000;
            }

            this.powerVersion = 1;
        }

        if (this.powerVersion < 2) {
            // Cobbleverse: power is off by default. Keep an explicit value, only advance the version.
            this.powerVersion = 2;
        }

        if (this.controllerCapacity < 1000) {
            this.controllerCapacity = 1000;
        }

        if (this.controllerTransfer < 1) {
            this.controllerTransfer = 1;
        }

        if (this.powerFactor < 0) {
            this.powerFactor = 0;
        }

        if (this.powerFactor > 10000) {
            this.powerFactor = 10000;
        }

        if (this.timeDilation < 1) {
            this.timeDilation = 8;
        }

        if (this.timeDilation > 16) {
            this.timeDilation = 16;
        }

        if (this.chrononCost2x < 0) {
            this.chrononCost2x = 1;
        }

        if (this.chrononCost4x < 0) {
            this.chrononCost4x = 4;
        }

        if (this.chrononCost8x < 0) {
            this.chrononCost8x = 16;
        }

        if (this.cradleFoodPerChronon < 0) {
            this.cradleFoodPerChronon = 40;
        }

        if (this.harvestSpeed < 1) {
            this.harvestSpeed = 100;
        }

        if (this.forgeEnergy < 0) {
            this.forgeEnergy = 100;
        }

        if (this.harvestEnergy < 0) {
            this.harvestEnergy = 100;
        }

        if (this.photonOutput < 0) {
            this.photonOutput = 100;
        }

        if (this.photonRange < 0) {
            this.photonRange = 16;
        }

        if (this.photonRange > 256) {
            this.photonRange = 256;
        }

        if (this.skyHarvesterNoSkyCost < 100) {
            this.skyHarvesterNoSkyCost = 200;
        }

        if (this.wormholeCap < 64) {
            this.wormholeCap = 16384;
        }

        if (this.instantCrafts < 0) {
            this.instantCrafts = 256;
        }

        if (this.parallelSteps < 0 || this.parallelSteps > 16) {
            this.parallelSteps = 4;
        }

        if (this.wormholeBase < 0) {
            this.wormholeBase = 1000;
        }

        if (this.wormholePerBlock < 0) {
            this.wormholePerBlock = 10;
        }

        if (this.wormholeDimension < 0) {
            this.wormholeDimension = 50000;
        }

        if (this.wormholeCooldown < 0) {
            this.wormholeCooldown = 5;
        }

        if (this.wormholeRemoteCost < 0) {
            this.wormholeRemoteCost = 150;
        }

        if (this.wormholeRemoteCooldown < 0) {
            this.wormholeRemoteCooldown = 30;
        }

        if (this.wormholeRemoteOpen < 2) {
            this.wormholeRemoteOpen = 10;
        }

        if (this.cradleSpeed < 1) {
            this.cradleSpeed = 100;
        }

        if (this.cradleRange < 0) {
            this.cradleRange = 64;
        }

        if (this.cradleHoleMerges < 0) {
            this.cradleHoleMerges = 1;
        }

        if (this.cradleHoleMergeBonus < 0) {
            this.cradleHoleMergeBonus = 10000;
        }

        if (this.distVersion < 1) {
            SccServerConfig defaults = new SccServerConfig();

            for (int tier = 0; tier < 6; tier++) {
                if (this.distRate(tier) <= 0) {
                    this.setDistRate(tier, defaults.distRate(tier));
                }

                if (this.distTargets(tier) <= 0) {
                    this.setDistTargets(tier, defaults.distTargets(tier));
                }
            }

            if (this.distBaseCost <= 0) {
                this.distBaseCost = defaults.distBaseCost;
            }

            if (this.distTargetCost <= 0) {
                this.distTargetCost = defaults.distTargetCost;
            }

            if (this.distLossFree <= 0) {
                this.distLossFree = defaults.distLossFree;
            }

            if (this.distLossStep <= 0) {
                this.distLossStep = defaults.distLossStep;
            }

            if (this.distLossMax <= 0) {
                this.distLossMax = defaults.distLossMax;
            }

            if (this.distInfiniteLoss <= 0) {
                this.distInfiniteLoss = defaults.distInfiniteLoss;
            }

            if (this.distDimensionalLoss <= 0) {
                this.distDimensionalLoss = defaults.distDimensionalLoss;
            }

            this.distVersion = 1;
        }

        for (int tier = 0; tier < 6; tier++) {
            if (this.distRate(tier) < 0) {
                this.setDistRate(tier, 0);
            }

            if (this.distTargets(tier) < 1) {
                this.setDistTargets(tier, 1);
            }

            if (this.distTargets(tier) > 1024) {
                this.setDistTargets(tier, 1024);
            }
        }

        if (this.breakVersion < 1) {
            SccServerConfig defaults = new SccServerConfig();

            for (int tier = 0; tier < 6; tier++) {
                if (this.breakBlocks(tier) <= 0) {
                    this.setBreakBlocks(tier, defaults.breakBlocks(tier));
                }

                if (this.breakTicks(tier) <= 0) {
                    this.setBreakTicks(tier, defaults.breakTicks(tier));
                }

                if (this.quarryTicks(tier) <= 0) {
                    this.setQuarryTicks(tier, defaults.quarryTicks(tier));
                }

                if (this.quarryFe(tier) <= 0) {
                    this.setQuarryFe(tier, defaults.quarryFe(tier));
                }
            }

            for (int step = 1; step <= 4; step++) {
                if (this.overdriveCost(step) <= 0) {
                    this.setOverdriveCost(step, defaults.overdriveCost(step));
                }
            }

            for (int step = 1; step <= 3; step++) {
                if (this.dilationStep(step) <= 0) {
                    this.setDilationStep(step, defaults.dilationStep(step));
                }
            }

            if (this.overdriveMax <= 0) {
                this.overdriveMax = defaults.overdriveMax;
            }

            if (this.overdriveRampSeconds <= 0) {
                this.overdriveRampSeconds = defaults.overdriveRampSeconds;
            }

            this.breakVersion = 1;
        }

        for (int tier = 0; tier < 6; tier++) {
            this.setBreakBlocks(tier, Math.max(1, Math.min(1024, this.breakBlocks(tier))));
            this.setBreakTicks(tier, Math.max(1, Math.min(1200, this.breakTicks(tier))));
            this.setQuarryTicks(tier, Math.max(1, Math.min(1200, this.quarryTicks(tier))));
            if (this.quarryFe(tier) < 0) {
                this.setQuarryFe(tier, 0);
            }
        }

        for (int step = 1; step <= 4; step++) {
            if (this.overdriveCost(step) < 0) {
                this.setOverdriveCost(step, 0);
            }
        }

        for (int step = 1; step <= 3; step++) {
            this.setDilationStep(step, Math.max(2, Math.min(16, this.dilationStep(step))));
        }

        this.overdriveMax = Math.max(1, Math.min(100000, this.overdriveMax));
        this.chrononResonanceMax = Math.max(-1, Math.min(1000000, this.chrononResonanceMax));
        this.overdriveRampSeconds = Math.max(0, Math.min(3600, this.overdriveRampSeconds));
        if (this.distBaseCost < 0) {
            this.distBaseCost = 0;
        }

        if (this.distTargetCost < 0) {
            this.distTargetCost = 0;
        }

        if (this.distLossStep < 1) {
            this.distLossStep = 1;
        }

        this.distLossMax = Math.max(0, Math.min(90, this.distLossMax));
        this.distInfiniteLoss = Math.max(0, Math.min(90, this.distInfiniteLoss));
        this.distDimensionalLoss = Math.max(0, Math.min(90, this.distDimensionalLoss));
        this.meteorShowerEvery = Math.max(1, Math.min(100, this.meteorShowerEvery));
        if (this.quarrySurveyBonus <= 0) {
            this.quarrySurveyBonus = 150;
        }

        this.quarrySurveyBonus = Math.max(100, Math.min(400, this.quarrySurveyBonus));
        this.meteorShowerMeteors = Math.max(0, Math.min(20, this.meteorShowerMeteors));
        if (this.storageWarnPercent <= 0) {
            this.storageWarnPercent = 90;
        }

        this.storageWarnPercent = Math.max(50, Math.min(100, this.storageWarnPercent));
        this.orbitMagicResistPerStrength = Math.max(0, Math.min(100, this.orbitMagicResistPerStrength));
        this.orbitMagicResistCap = Math.max(0, Math.min(100, this.orbitMagicResistCap));
        this.orderTimeout = Math.max(0, Math.min(604800, this.orderTimeout));
        this.orderTimeoutMax = Math.max(0, Math.min(604800, this.orderTimeoutMax));
        SccServerConfig defaults = null;

        for (String prefix : STORAGE_PREFIXES) {
            for (int tier = 0; tier < 6; tier++) {
                if (this.tiered(prefix, tier) < 0L) {
                    if (defaults == null) {
                        defaults = new SccServerConfig();
                    }

                    this.setTiered(prefix, tier, defaults.tiered(prefix, tier));
                }
            }
        }

        for (int tier = 0; tier < 6; tier++) {
            if (this.tiered("storageFluidPerTank", tier) > 2000000000L) {
                this.setTiered("storageFluidPerTank", tier, 2000000000L);
            }

            if (this.tiered("storageTanks", tier) > 1000000L) {
                this.setTiered("storageTanks", tier, 1000000L);
            }
        }

        for (int tier = 0; tier < 6; tier++) {
            long ticks = this.tiered("calcTicksPerOperation", tier);
            this.setTiered("calcTicksPerOperation", tier, ticks <= 0L ? -1L : Math.min(72000L, ticks));
            long jobs = this.tiered("calcParallelJobs", tier);
            this.setTiered("calcParallelJobs", tier, jobs <= 0L ? -1L : Math.min(4096L, jobs));
            long energy = this.tiered("calcEnergyPerTick", tier);
            this.setTiered("calcEnergyPerTick", tier, energy < 0L ? -1L : Math.min(9007199254740991L, energy));
            long range = this.tiered("calcRangeBonus", tier);
            this.setTiered("calcRangeBonus", tier, range < 0L ? -1L : Math.min(1000000L, range));
        }
    }

    public record Setting(String name, String help, boolean bool, long min, long max, LongSupplier read, LongConsumer write) {
        public static SccServerConfig.Setting of(String name, String help, boolean bool, int min, int max, IntSupplier read, IntConsumer write) {
            return new SccServerConfig.Setting(
                    name, help, bool, min, max, read::getAsInt, value -> write.accept((int) Math.max(-2147483648L, Math.min(2147483647L, value)))
            );
        }

        public String show() {
            long value = this.read.getAsLong();
            return this.bool ? (value != 0L ? "on" : "off") : String.valueOf(value);
        }
    }
}
