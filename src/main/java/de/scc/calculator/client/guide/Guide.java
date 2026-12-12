package de.scc.calculator.client.guide;

import de.scc.calculator.SccLog;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.BreakingCalculatorRegistry;
import de.scc.calculator.network.BreakingGrade;
import de.scc.calculator.network.BreakingOverdrive;
import de.scc.calculator.network.QuarryTierProfile;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.StorageTier;
import de.scc.calculator.platform.registry.SccHolder;
import de.scc.calculator.registry.SccItems;
import de.scc.calculator.registry.SccNetworkBlocks;
import de.scc.calculator.registry.SccStorageBlocks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

/**
 * Fabric port of the SCC 1.7.1 in-game guide catalog.
 *
 * <p>The chapter/page/part model, the add-on chapter registry, table rows,
 * storage and tier tables, scroll anchors and every chapter id of the original
 * are preserved. Chapters whose icon item is not ported keep their full text
 * and use an empty icon.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>Registry entries moved to {@link SccNetworkBlocks}, {@link SccItems}
 *    and {@link SccStorageBlocks}; {@code DeferredHolder} became
 *    {@link SccHolder}.</li>
 *    <li>Quarry tables read {@link QuarryTierProfile#defaults(SccTier)} and
 *    {@link StarQuarryBlockEntity#CARD_SLOTS} because the original
 *    {@code StarQuarryBlockEntity.stats(SccTier)}/fePerTick helpers are not
 *    ported.</li>
 *    <li>The breaking-calculator icon comes from
 *    {@link BreakingCalculatorRegistry#BREAKING}.</li>
 *    <li>Item/recipe entries for unported content were omitted (no stubs):
 *    {@code Cosmos} (Guide.java:685-746), gear/gadgets
 *    ({@code GearModules}, {@code ModuleInfo}, {@code OrbitRole},
 *    {@code StarGadgets}, {@code StellarGear}, {@code StellarModule},
 *    {@code StellarPocket}, Guide.java:752-934), {@code PowahSocket}
 *    (1612,1615) and the missing registry entries listed per chapter:
 *    first (277-278,304-305,323,325), start (451-452),
 *    energy (488-493,495,499,507,510,515-516), network (535),
 *    distributor (558-560), cosmos (685-746), stellar_gear (752-934),
 *    storage (985), terminals (1011), processing (1101-1104,1124,1137-1138),
 *    special (1182,1186-1187,1189-1190,1198-1199),
 *    automation (1212-1213,1224-1235,1238,1246,1253),
 *    sky (1318,1329-1330,1340,1345-1352,1371-1372),
 *    forge (1380-1384), cradle (1407-1409,1417-1424,1443),
 *    singularity (1455), integrations (1592-1593,1612-1615,1624),
 *    tools (1668-1675), observatory (1684-1685), power (1716) and
 *    recipes (1772).</li>
 * </ul>
 */
public final class Guide {
   private static List<Guide.Chapter> chapters;
   private static final Map<String, Supplier<Guide.Chapter>> EXTRA = Collections.synchronizedMap(new LinkedHashMap<>());
   private static final String[] GRADE_NAMES = new String[]{"Basic", "Red Dwarf", "Yellow Star", "Blue Giant", "Neutron Star", "Singularity"};

   private Guide() {
   }

   public static List<Guide.Chapter> chapters() {
      if (chapters == null) {
         ArrayList<Guide.Chapter> var0 = new ArrayList<>(build());
         addExtra(var0);
         chapters = List.copyOf(var0);
      }

      return chapters;
   }

   public static void addChapter(String var0, Supplier<Guide.Chapter> var1) {
      if (var0 != null && !var0.isBlank() && var1 != null) {
         EXTRA.put(var0, var1);
         chapters = null;
      }
   }

   public static void addChapter(String var0, Supplier<ItemStack> var1, String var2, Consumer<Guide.Page> var3) {
      addChapter(var0, () -> chapter(var0, var1.get(), var2, var3));
   }

   public static Guide.Chapter chapter(String var0, ItemStack var1, String var2, Consumer<Guide.Page> var3) {
      Guide.Page var4 = new Guide.Page(var0, var2);
      var3.accept(var4);
      return new Guide.Chapter(var0, var1 == null ? ItemStack.EMPTY : var1, List.copyOf(var4.out));
   }

   public static boolean hasAddonChapter(String var0) {
      return EXTRA.containsKey(var0);
   }

   private static void addExtra(List<Guide.Chapter> var0) {
      ArrayList<Entry<String, Supplier<Guide.Chapter>>> var1;
      synchronized (EXTRA) {
         var1 = new ArrayList<>(EXTRA.entrySet());
      }

      for (Entry<String, Supplier<Guide.Chapter>> var3 : var1) {
         try {
            Guide.Chapter var4 = var3.getValue().get();
            if (var4 != null) {
               var0.removeIf(var1x -> var1x.id().equals(var4.id()));
               var0.add(var4);
            }
         } catch (Throwable var5) {
            SccLog.caught("guide", "add-on chapter " + var3.getKey(), var5);
         }
      }
   }

   private static Guide.Chapter chapter(String var0, ItemLike var1, Consumer<Guide.Page> var2) {
      return chapter(var0, new ItemStack(var1), var2);
   }

   private static Guide.Chapter chapter(String var0, SccHolder<? extends ItemLike> var1, Consumer<Guide.Page> var2) {
      return chapter(var0, var1.get(), var2);
   }

   private static Guide.Chapter chapter(String var0, ItemStack var1, Consumer<Guide.Page> var2) {
      Guide.Page var3 = new Guide.Page(var0);
      var2.accept(var3);
      return new Guide.Chapter(var0, var1, List.copyOf(var3.out));
   }

   public static void invalidate() {
      chapters = null;
   }

   private static List<List<String>> breakingRows() {
      ArrayList<List<String>> var0 = new ArrayList<>();

      for (BreakingGrade var4 : BreakingGrade.values()) {
         int var5 = var4.configuredTicks();
         var0.add(
            List.of(
               GRADE_NAMES[var4.ordinal()],
               String.valueOf(var4.configuredBlocks()),
               "+" + var4.bonusFortune,
               var5 + " t  (" + String.format(Locale.ROOT, "%.1f", var5 / 20.0) + " s)"
            )
         );
      }

      return var0;
   }

   private static List<List<String>> tierRows() {
      ArrayList<List<String>> var0 = new ArrayList<>();

      for (SccTier var4 : SccTier.values()) {
         int var5 = var4.ticksPerOperation;
         String var6 = var5 == 1 ? "1 t" : var5 + " t  (" + var5 / 20.0 + " s)";
         var0.add(List.of(GRADE_NAMES[var4.ordinal()], var6, String.valueOf(var4.parallelJobs), "+" + var4.rangeBonus()));
      }

      return var0;
   }

   private static List<List<String>> storageRows(boolean var0) {
      ArrayList<List<String>> var1 = new ArrayList<>();

      for (StorageTier var5 : StorageTier.values()) {
         String var6 = GRADE_NAMES[var5.ordinal()];
         if (var0) {
            var1.add(List.of(var6, tanks(var5.tanks(), var5.perChemicalTank()), amount(var5.source()), amount(var5.souls())));
         } else {
            var1.add(List.of(var6, amount(var5.items()), tanks(var5.tanks(), var5.perTank()), amount(var5.energy())));
         }
      }

      return var1;
   }

   private static String amount(long var0) {
      return var0 < 0L ? "∞" : compact(var0);
   }

   private static String compact(long var0) {
      if (var0 >= 1000000000L && var0 % 1000000000L == 0L) {
         return String.format(Locale.ROOT, "%,dG", var0 / 1000000000L);
      } else if (var0 >= 1000000L && var0 % 1000000L == 0L) {
         return String.format(Locale.ROOT, "%,dM", var0 / 1000000L);
      } else {
         return var0 >= 1000L && var0 % 1000L == 0L ? String.format(Locale.ROOT, "%,dK", var0 / 1000L) : String.format(Locale.ROOT, "%,d", var0);
      }
   }

   private static String tanks(long var0, long var2) {
      String var4 = var0 < 0L ? "∞" : String.valueOf(var0);
      return var2 < 0L ? var4 + "×∞" : var4 + "×" + (var2 % 1000L == 0L ? compact(var2 / 1000L) + " B" : compact(var2) + " mB");
   }

   private static List<List<String>> quarryRows(boolean var0) {
      ArrayList<List<String>> var1 = new ArrayList<>();
      String[] var2 = new String[]{"0", "I", "II", "III", "IV", "V", "VI", "VII"};

      for (SccTier var6 : SccTier.values()) {
         QuarryTierProfile var7 = QuarryTierProfile.defaults(var6);
         String var8 = GRADE_NAMES[var6.ordinal()];
         if (var0) {
            var1.add(
               List.of(
                  var8,
                  String.format(Locale.ROOT, "%,d", var7.energyPerBlock()),
                  String.format(Locale.ROOT, "%,d", var7.fePerTick(var7.energyPerBlock())),
                  String.valueOf(Math.min(StarQuarryBlockEntity.CARD_SLOTS, var6.ordinal() + 1))
               )
            );
         } else {
            double var9 = var7.blocksPerSecond();
            var1.add(
               List.of(
                  var8,
                  !(var9 >= 10.0) && var9 != Math.rint(var9) ? String.format(Locale.ROOT, "%.1f", var9) : String.valueOf(Math.round(var9)),
                  var7.maxSide() + "×" + var7.maxSide() + "×" + var7.maxDepth(),
                  var2[Math.min(var2.length - 1, var7.fortune())]
               )
            );
         }
      }

      return var1;
   }

   private static List<List<String>> orbitalRows() {
      ArrayList<List<String>> var0 = new ArrayList<>();
      int var1 = StarQuarryBlockEntity.orbitalFe();

      for (SccTier var5 : SccTier.values()) {
         int var6 = QuarryTierProfile.defaults(var5).orbitalTicks();
         var0.add(
            List.of(
               GRADE_NAMES[var5.ordinal()],
               String.format(Locale.ROOT, "%.1f s", var6 / 20.0),
               String.format(Locale.ROOT, "%.0f", 1200.0 / var6),
               String.format(Locale.ROOT, "%,d", (long)Math.ceil((double)var1 / var6))
            )
         );
      }

      return var0;
   }

   private static List<List<String>> overdriveRows() {
      ArrayList<List<String>> var0 = new ArrayList<>();
      if (!BreakingOverdrive.available(BreakingGrade.SINGULARITY)) {
         var0.add(List.of("-", "off", "-", ""));
         return var0;
      }

      for (int var1 = 0; var1 <= 4; var1++) {
         var0.add(
            List.of(
               var1 == 0 ? "Base" : "Step " + var1,
               BreakingOverdrive.shown(BreakingOverdrive.rate(BreakingGrade.SINGULARITY, var1)),
               String.valueOf(BreakingOverdrive.cost(var1)),
               ""
            )
         );
      }

      return var0;
   }

   private static ItemLike breaking() {
      return BreakingCalculatorRegistry.BREAKING.get(SccTier.BASIC).get();
   }

   private static List<Guide.Chapter> build() {
      ArrayList<Guide.Chapter> var0 = new ArrayList<>();
      var0.add(
         chapter(
            "first",
            Items.CLOCK,
            var0x -> var0x.text("intro")
               .note("clicks")
               .gap()
               .head("core")
               .item(SccNetworkBlocks.CABLE, "cable")
               .recipe(SccNetworkBlocks.CABLE)
               .item(SccNetworkBlocks.STORAGE_CONNECTOR, "storage")
               .recipe(SccNetworkBlocks.STORAGE_CONNECTOR)
               .recipe(SccStorageBlocks.ITEM_STORAGES.get(StorageTier.BASIC))
               .item(SccNetworkBlocks.TERMINAL, "terminal")
               .recipe(SccNetworkBlocks.TERMINAL)
               .note("touch")
               .gap()
               .head("power")
               .item(SccStorageBlocks.ENERGY_STORAGES.get(StorageTier.BASIC), "power1")
               .note("power2")
               .link("energy")
               .gap()
               .head("store")
               .text("store1")
               .note("store2")
               .gap()
               .head("craft")
               .item(SccNetworkBlocks.CALCULATION_CRAFTER, "crafter")
               .recipe(SccNetworkBlocks.CALCULATION_CRAFTER)
               .text("order")
               .link("autocraft")
               .gap()
               .head("machine")
               .note("fuel")
               .link("processing")
               .gap()
               .head("stock")
               .item(SccNetworkBlocks.REQUESTER, "requester")
               .recipe(SccNetworkBlocks.REQUESTER)
               .link("automation")
               .gap()
               .head("wireless")
               .item(SccNetworkBlocks.NETWORK_ANTENNA, "antenna")
               .recipe(SccNetworkBlocks.NETWORK_ANTENNA)
               .item(SccItems.WIRELESS_TERMINAL, "terminal2")
               .recipe(SccItems.WIRELESS_TERMINAL)
               .link("tools")
               .gap()
               .head("next")
               .text("next0")
               .link("sky")
               .link("forge")
               .item(SccItems.UPGRADE_BASIC_RED_DWARF, "next.tiers")
               .link("tiers")
               .bullet("next.modules")
               .link("processing")
               .bullet("next.integrations")
               .link("integrations")
         )
      );
      var0.add(
         chapter(
            "tips",
            Items.LANTERN,
            var0x -> var0x.text("intro")
               .gap()
               .head("keys")
               .keys("k.open", "key.scc.open")
               .keys("k.wireless", "key.scc.wireless", "key.scc.wireless_crafting")
               .keys("k.search", "key.scc.search")
               .keys("k.settings", "key.scc.settings")
               .keys("k.job", "key.scc.job_details")
               .keys("k.hole", "key.scc.hole")
               .keys("k.magnet", "key.scc.toggle_magnet")
               .keys("k.lock", "key.scc.lock_slot")
               .keys("k.anim", "key.scc.toggle_animations", "key.scc.toggle_sounds")
               .note("k.unbound")
               .gap()
               .head("terminal")
               .bullet("t.take")
               .bullet("t.drag")
               .bullet("t.carry")
               .bullet("t.middle")
               .bullet("t.block")
               .bullet("t.pin")
               .bullet("t.locate")
               .bullet("t.ru")
               .bullet("t.dbl")
               .bullet("t.jei")
               .bullet("t.recent")
               .bullet("t.history")
               .bullet("t.search")
               .bullet("t.funnel")
               .bullet("t.amount")
               .bullet("t.menu")
               .bullet("t.chart")
               .bullet("t.window")
               .bullet("t.rows")
               .gap()
               .head("wireless")
               .bullet("w.pick")
               .bullet("w.tools")
               .bullet("w.air")
               .bullet("w.settings")
               .bullet("w.feed")
               .bullet("w.default")
               .gap()
               .head("filters")
               .bullet("f.slot")
               .bullet("f.scroll")
               .bullet("f.deny")
               .bullet("f.alt")
               .bullet("f.text")
               .bullet("f.fluid")
               .gap()
               .head("machines")
               .bullet("m.module")
               .bullet("m.upgrade")
               .bullet("m.batch")
               .bullet("m.custom")
               .bullet("m.flow")
               .bullet("m.auto")
               .bullet("m.machine")
               .bullet("m.ports")
               .bullet("m.overview")
               .bullet("m.tree")
               .bullet("m.requester")
               .bullet("m.steps")
               .gap()
               .head("gear")
               .bullet("g.settings")
               .bullet("g.shift")
               .keys("g.exo", "key.scc.exo_settings", "key.scc.exo_gravity")
               .keys("g.wings", "key.scc.exo_wings")
               .keys("g.pocket", "key.scc.pocket")
               .bullet("g.bind")
               .bullet("g.blade")
               .bullet("g.gauntlet")
               .gap()
               .head("tools")
               .keys("o.wrench", "key.scc.wrench_menu")
               .bullet("o.nettool")
               .bullet("o.dist")
               .bullet("o.brush")
               .bullet("o.monitor")
               .bullet("o.observatory")
         )
      );
      var0.add(
         chapter(
            "overview",
            new ItemStack(SccItems.GUIDE.get()),
            var0x -> var0x.head("what")
               .text("what1")
               .text("what2")
               .gap()
               .head("calc")
               .text("calc1")
               .text("calc2")
               .gap()
               .head("can")
               .bullet("can1")
               .bullet("can2")
               .bullet("can3")
               .bullet("can4")
               .bullet("can5")
               .gap()
               .note("net")
               .note("clicks")
         )
      );
      var0.add(
         chapter(
            "start",
            SccNetworkBlocks.TERMINAL,
            var0x -> var0x.head("need")
               .item(SccNetworkBlocks.CABLE, "cable")
               .recipe(SccNetworkBlocks.CABLE)
               .item(SccNetworkBlocks.STORAGE_CONNECTOR, "connector")
               .recipe(SccNetworkBlocks.STORAGE_CONNECTOR)
               .item(SccNetworkBlocks.TERMINAL, "terminal")
               .recipe(SccNetworkBlocks.TERMINAL)
               .gap()
               .head("steps")
               .bullet("s1b")
               .bullet("s2")
               .bullet("s3")
               .bullet("s4")
               .bullet("s5")
               .link("energy")
               .gap()
               .note("scan")
               .gap()
               .head("toolbar")
               .text("toolbar1")
         )
      );
      var0.add(
         chapter(
            "energy",
            SccStorageBlocks.ENERGY_STORAGES.get(StorageTier.BASIC),
            var0x -> var0x.head("why")
               .text("why1")
               .note("why2")
               .item(SccStorageBlocks.ENERGY_STORAGES.get(StorageTier.BASIC), "storage")
               .recipe(SccStorageBlocks.ENERGY_STORAGES.get(StorageTier.BASIC))
               .gap()
               .head("s1")
               .text("s1a")
               .gap()
               .head("s2")
               .bullet("s2a")
               .bullet("s2b")
               .bullet("s2c")
               .note("s2d")
               .recipe(SccNetworkBlocks.HARVESTER_MAST)
               .link("sky")
               .gap()
               .head("s3")
               .headRow("Star", "FE/t", "Lasts")
               .row("Red Dwarf", "80", "24 h")
               .row("Yellow Star", "500", "10 h")
               .row("Blue Giant", "2,500", "3 h")
               .row("Pulsar", "10,000", "6 h+")
               .row("Black Hole", "40,000", "fed")
               .note("s3a")
               .recipe(SccNetworkBlocks.CONFINEMENT_COIL)
               .link("forge")
               .link("cradle")
               .gap()
               .head("s4")
               .recipe(SccItems.FE_MODULE)
               .link("distributor")
               .gap()
               .head("s5")
               .text("s5a")
               .text("s5b")
               .link("power")
         )
      );
      var0.add(
         chapter(
            "network",
            SccNetworkBlocks.CABLE,
            var0x -> var0x.head("how")
               .text("how1")
               .text("how2")
               .gap()
               .head("blocks")
               .item(SccNetworkBlocks.CABLE, "cable")
               .item(SccNetworkBlocks.NETWORK_ANTENNA, "antenna")
               .item(SccNetworkBlocks.WIRELESS_TRANSMITTER, "tx")
               .item(SccNetworkBlocks.WIRELESS_RECEIVER, "rx")
               .note("rxload")
               .text("txwindow")
               .bullet("txwindow2")
               .bullet("txwindow3")
               .note("txwindow4")
               .item(SccNetworkBlocks.ITEM_COLLECTOR, "collector")
               .gap()
               .head("sky")
               .text("sky1")
               .bullet("sky2")
               .bullet("sky3")
               .bullet("sky4")
               .note("sky5")
         )
      );
      var0.add(
         chapter(
            "distributor",
            ItemStack.EMPTY,
            var0x -> var0x.text("what2")
               .link("energy")
               .gap()
               .head("modules")
               .item(SccItems.FE_MODULE, "fe")
               .recipe(SccItems.FE_MODULE)
               .note("fe2")
               .note("fe3")
               .item(SccItems.SOURCE_MODULE, "source")
               .recipe(SccItems.SOURCE_MODULE)
               .item(SccItems.CHARGING_MODULE, "charge")
               .recipe(SccItems.CHARGING_MODULE)
               .note("slotclick")
               .gap()
               .head("range")
               .text("range1")
               .bullet("range2")
               .bullet("range3")
               .gap()
               .head("linked")
               .text("linked1")
               .bullet("linked2")
               .bullet("linked3")
               .bullet("linked4")
               .gap()
               .head("tiers")
               .headRow("Tier", "FE/t", "Blocks")
               .row("Basic", "2,000", "16")
               .row("Red Dwarf", "8,000", "32")
               .row("Yellow Star", "32,000", "64")
               .row("Blue Giant", "128,000", "128")
               .row("Neutron Star", "512,000", "256")
               .row("Singularity", "unlimited", "1,024")
               .note("tiers2")
               .gap()
               .head("cost")
               .text("cost1")
               .bullet("cost2")
               .bullet("cost3")
               .note("cost4")
               .gap()
               .head("list")
               .text("list1")
               .note("list2")
         )
      );
      var0.add(
         chapter(
            "quarry",
            SccNetworkBlocks.STAR_QUARRY,
            var0x -> var0x.item(SccNetworkBlocks.STAR_QUARRY, "what")
               .recipe(SccNetworkBlocks.STAR_QUARRY)
               .text("what2")
               .gap()
               .head("area")
               .text("area1")
               .bullet("area2")
               .bullet("area3")
               .bullet("area4")
               .bullet("area5")
               .gap()
               .head("surveyhead")
               .item(SccItems.QUARRY_SURVEY_TOOL, "survey")
               .recipe(SccItems.QUARRY_SURVEY_TOOL)
               .bullet("survey1")
               .bullet("survey2")
               .bullet("survey3")
               .bullet("survey4")
               .note("survey5")
               .gap()
               .head("output")
               .text("output1")
               .note("output2")
               .gap()
               .head("cards")
               .text("cards1")
               .item(SccItems.QUARRY_CARD_VOID, "void")
               .item(SccItems.QUARRY_CARD_SILK, "silk")
               .item(SccItems.QUARRY_CARD_FORTUNE, "fortune")
               .item(SccItems.QUARRY_CARD_ORES, "ores")
               .item(SccItems.QUARRY_CARD_FLUIDS, "fluids")
               .item(SccItems.QUARRY_CARD_FILL, "fill")
               .item(SccItems.QUARRY_CARD_SMELT, "smelt")
               .item(SccItems.QUARRY_CARD_ORBITAL, "orbital")
               .recipe(SccItems.QUARRY_CARD_ORBITAL)
               .gap()
               .head("orbitalhead")
               .text("orbital1")
               .bullet("orbital2")
               .bullet("orbital3")
               .headRow("Tier", "Every", "Hauls/min", "FE/t")
               .rows(orbitalRows())
               .gap()
               .head("refillhead")
               .text("refill1")
               .bullet("refill2")
               .bullet("refill3")
               .gap()
               .head("tiers")
               .headRow("Tier", "Blocks/s", "Area", "Fortune")
               .rows(quarryRows(false))
               .note("tiers2")
               .gap()
               .head("power")
               .text("power1")
               .headRow("Tier", "FE/block", "FE/t", "Cards")
               .rows(quarryRows(true))
               .bullet("power2")
               .bullet("power3")
               .bullet("power4")
               .gap()
               .head("safety")
               .bullet("safe1")
               .bullet("safe2")
               .bullet("safe3")
               .gap()
               .head("redstone")
               .bullet("comparator")
               .bullet("notice")
               .link("forge")
         )
      );
      var0.add(
         chapter(
            "cosmos",
            ItemStack.EMPTY,
            var0x -> var0x.unavailable().text("intro")
               .gap()
               .head("meteors")
               .bullet("meteor2")
               .bullet("meteor6")
               .bullet("meteor3")
               .bullet("meteor4")
               .bullet("meteor5")
               .recipe(SccItems.RED_DWARF_EMBER)
               .gap()
               .head("shower")
               .text("shower1")
               .bullet("shower2")
               .bullet("shower3")
               .note("shower4")
               .gap()
               .head("sensor")
               .bullet("sensor2")
               .bullet("sensor3")
               .bullet("sensor4")
               .note("sensor5")
               .gap()
               .head("catch")
               .headRow("Lens", "Range")
               .row("Basic", "64")
               .row("Red Dwarf", "76")
               .row("Yellow Star", "89")
               .row("Blue Giant", "102")
               .row("Neutron Star", "115")
               .row("Singularity", "128")
               .bullet("catch2")
               .bullet("catch3")
               .note("catch4")
               .gap()
               .head("lift")
               .bullet("lift2")
               .bullet("lift3")
               .bullet("lift4")
               .bullet("lift5")
               .gap()
               .head("starlight")
               .bullet("light4")
               .gap()
               .head("brush")
               .item(SccItems.DESIGN_BRUSH, "brush1")
               .bullet("brush2")
               .bullet("brush3")
               .link("stellar_gear")
         )
      );
      var0.add(
         chapter(
            "stellar_gear",
            ItemStack.EMPTY,
            var0x -> var0x.unavailable().text("what2")
               .gap()
               .head("make")
               .bullet("anvil2")
               .bullet("anvil3")
               .gap()
               .head("power")
               .text("power1")
               .bullet("power2")
               .bullet("power3")
               .headRow("Tier", "FE", "FE/t", "Drill", "Blade")
               .row("Netherite", "250k", "2,000", "9", "9")
               .row("Red Dwarf", "500k", "4,000", "10", "11")
               .row("Yellow Star", "1M", "8,000", "11", "14")
               .row("Blue Giant", "2M", "16,000", "12.5", "18")
               .row("Neutron Star", "4M", "32,000", "14", "23")
               .row("Singularity", "8M", "64,000", "16", "31")
               .note("power4")
               .gap()
               .head("drillhead")
               .bullet("drill1")
               .bullet("drill2")
               .bullet("drill3")
               .bullet("drill4")
               .bullet("drill5")
               .note("drill6")
               .bullet("omni2")
               .bullet("omni3")
               .gap()
               .head("bladehead")
               .bullet("blade1")
               .bullet("blade2")
               .bullet("blade3")
               .bullet("blade4")
               .bullet("blade5")
               .note("blade6")
               .note("ench")
               .gap()
               .head("bowhead")
               .text("bow0")
               .bullet("bow1")
               .bullet("bow2")
               .bullet("bow3")
               .bullet("bow4")
               .bullet("bow5")
               .note("bow6")
               .gap()
               .head("exohead")
               .text("exo0")
               .bullet("exo1")
               .bullet("exonv")
               .bullet("exo2")
               .bullet("exo3")
               .bullet("exo4")
               .bullet("exo5")
               .bullet("exo6")
               .bullet("exowings")
               .note("exo7")
               .gap()
               .head("modhead")
               .bullet("mod2")
               .bullet("mod3")
               .bullet("mod4")
               .bullet("mod5")
               .bullet("mod6")
               .bullet("mod7")
               .note("mod8")
               .keys("mod9", "key.scc.module_menu")
               .bullet("mod10")
               .bullet("mod11")
               .text("modtable")
               .gap()
               .head("gadgets")
               .text("gadgets0")
               .bullet("gauntlet1")
               .bullet("gauntlet2")
               .note("gauntlet3")
               .bullet("lasso1")
               .bullet("lasso2")
               .note("lasso3")
               .note("grenade1")
               .bullet("orbit1")
               .bullet("orbit2")
               .bullet("orbit3")
               .bullet("orbit4")
               .bullet("orbit5")
               .bullet("orbit_full")
               .bullet("orbit_combo")
               .note("orbit6")
               .bullet("sun1")
               .bullet("sun2")
               .bullet("sun_redstone")
               .note("sun3")
               .bullet("shield1")
               .bullet("shield2")
               .note("shield3")
               .bullet("star1")
               .bullet("star2")
               .bullet("star4")
               .note("star3")
               .bullet("planet1")
               .bullet("planet3")
               .bullet("planet4")
               .note("planet2")
               .gap()
               .head("pockethead")
               .bullet("pocket1")
               .bullet("pocket2")
               .bullet("pocket5")
               .bullet("pocket3")
               .note("pocket4")
               .gap()
               .head("chargehead")
               .text("chargewarn")
               .gap()
               .head("controls")
               .bullet("controls1")
               .bullet("controls2")
               .bullet("controls3")
               .bullet("controls4")
               .bullet("controls5")
               .gap()
               .head("safety")
               .bullet("safe1")
               .bullet("safe2")
               .link("forge")
         )
      );
      var0.add(
         chapter("cabling", SccNetworkBlocks.CABLE, var0x -> var0x.item(SccNetworkBlocks.TOGGLE_BUS, "toggle").gap().head("labels").text("labels1"))
      );
      var0.add(
         chapter(
            "storage",
            SccNetworkBlocks.STORAGE_CONNECTOR,
            var0x -> var0x.item(SccNetworkBlocks.STORAGE_CONNECTOR, "connector")
               .item(SccStorageBlocks.ITEM_STORAGES.get(StorageTier.BASIC), "own")
               .item(SccStorageBlocks.FLUID_STORAGES.get(StorageTier.BASIC), "ownfluid")
               .item(SccStorageBlocks.ENERGY_STORAGES.get(StorageTier.BASIC), "ownenergy")
               .item(SccStorageBlocks.CHEMICAL_STORAGES.get(StorageTier.BASIC), "ownchemical")
               .item(SccStorageBlocks.SOURCE_STORAGES.get(StorageTier.BASIC), "ownsource")
               .item(SccStorageBlocks.SOUL_STORAGES.get(StorageTier.BASIC), "ownsoul")
               .note("owntiers")
               .note("owntable")
               .headRow("Tier", "Items", "Fluid", "Energy")
               .rows(storageRows(false))
               .gap()
               .headRow("Tier", "Chemicals", "Source", "Souls")
               .rows(storageRows(true))
               .note("owncarry")
               .note("owngauge")
               .gap()
               .head("flow")
               .text("flow1")
               .bullet("flow2")
               .bullet("flow3")
               .bullet("flow4")
               .gap()
               .head("prio")
               .text("prio1")
               .note("prio2")
               .gap()
               .head("void")
               .text("void1")
               .note("void2")
               .gap()
               .item(SccNetworkBlocks.INTERFACE, "interface")
               .text("interface2")
               .note("interface3")
               .note("interface4")
               .gap()
               .head("subnet")
               .text("subnet1")
               .bullet("subnet2")
               .bullet("subnet3")
               .note("subnet4")
               .gap()
               .note("monitor2")
               .note("monitor3")
               .note("monitor4")
               .note("monitor5")
               .gap()
               .item(SccNetworkBlocks.CREATIVE_STORAGE, "creative")
               .gap()
               .note("drain")
               .note("compress")
               .gap()
               .head("filter")
               .text("filter1")
               .text("filter2")
               .note("filter3")
               .gap()
               .head("fluids")
               .text("fluids1")
         )
      );
      var0.add(
         chapter(
            "terminals",
            SccNetworkBlocks.CRAFTING_TERMINAL,
            var0x -> var0x.item(SccNetworkBlocks.TERMINAL, "terminal")
               .item(SccNetworkBlocks.CRAFTING_TERMINAL, "crafting")
               .item(SccNetworkBlocks.WALL_TERMINAL, "wall")
               .item(SccNetworkBlocks.SECURITY_TERMINAL, "security")
               .gap()
               .head("search")
               .bullet("search1")
               .bullet("search2")
               .bullet("search3")
               .bullet("search4")
               .bullet("search5")
               .note("searchworld")
               .note("orderkeys")
               .note("searchfilter")
               .gap()
               .head("toolbar")
               .text("toolbar1")
               .text("toolbar2")
               .text("toolbar3")
               .text("toolbar4")
               .text("storeinv")
               .text("recentsort")
               .gap()
               .head("hidden")
               .text("hidden1")
               .text("hidden2")
               .gap()
               .head("hole")
               .text("hole1")
               .note("hole2")
               .link("cradle")
               .gap()
               .head("storagewarn")
               .text("storagewarn1")
               .note("storagewarn2")
               .gap()
               .head("stocktip")
               .text("stocktip1")
               .note("stocktip2")
               .gap()
               .head("history")
               .text("history1")
               .note("history2")
               .gap()
               .head("recentorders")
               .text("recentorders1")
               .gap()
               .head("window")
               .bullet("window1")
               .bullet("window2")
               .bullet("window3")
               .gap()
               .head("order")
               .text("order1")
               .text("order2")
               .text("order3")
               .text("order4")
               .text("order5")
               .text("order6")
               .gap()
               .head("rights")
               .text("rights1")
               .bullet("rights2")
               .bullet("rights3")
               .bullet("rights4")
               .bullet("rights5")
               .text("rights6")
               .note("rights7")
         )
      );
      var0.add(
         chapter(
            "autocraft",
            SccNetworkBlocks.CALCULATION_CRAFTER,
            var0x -> var0x.head("how")
               .text("how1")
               .text("how2")
               .gap()
               .item(SccNetworkBlocks.CALCULATION_CRAFTER, "crafter")
               .gap()
               .head("jobs")
               .text("jobs1")
               .note("jobs2")
               .note("eta")
               .note("chatorder")
               .note("jobui")
         )
      );
      var0.add(
         chapter(
            "processing",
            ItemStack.EMPTY,
            var0x -> var0x.text("intro")
               .gap()
               .head("modules")
               .text("modules1")
               .text("modules2")
               .note("modules3")
               .item(SccItems.ROUTING_MODULE, "routing")
               .recipe(SccItems.ROUTING_MODULE)
               .text("advanced_res")
               .text("ports")
               .note("ports2")
               .item(SccItems.SUPPLY_MODULE, "supply")
               .recipe(SccItems.SUPPLY_MODULE)
               .item(SccItems.PATTERN_MODULE, "custom")
               .recipe(SccItems.PATTERN_MODULE)
               .note("custom_book")
               .note("custom_more")
               .text("custom_flow")
               .note("custom_flow2")
               .note("legacy")
               .note("smithing")
               .note("trading")
               .note("composter")
               .note("grill")
               .note("farmersdelight")
               .note("casting")
               .note("create")
               .note("create_assembly")
               .note("create_more")
               .note("create_fan")
               .note("create_crafter")
               .note("custom_machinery")
               .note("batch")
               .note("furnace_xp")
               .gap()
               .head("enchant")
               .text("enchant1")
               .text("enchant2")
               .note("enchant3")
               .gap()
               .head("anvil")
               .text("anvil1")
               .bullet("anvil2")
               .bullet("anvil3")
               .bullet("anvil4")
               .text("anvil5")
               .gap()
               .head("altars")
               .text("altars1")
               .bullet("altars2")
               .bullet("altars3")
               .bullet("altars4")
               .bullet("altars5")
               .bullet("altars6")
               .note("altars7")
               .gap()
               .head("pick")
               .bullet("pick1")
               .bullet("pick2")
               .bullet("pick3")
               .bullet("pick4")
               .gap()
               .head("speed")
               .text("speed1")
         )
      );
      var0.add(
         chapter(
            "special",
            breaking(),
            var0x -> var0x.item(breaking(), "breaking")
               .text("breaking2")
               .text("breaking4")
               .note("breaking3")
               .gap()
               .text("transfer2")
               .text("transfer_sides")
               .gap()
               .gap()
               .text("wormhole2")
               .text("wormhole3")
               .text("wormhole_preview")
               .text("wormhole_redstone")
               .text("wormhole_style")
               .note("wormhole4")
               .gap()
               .text("wormhole_remote2")
               .text("wormhole_remote3")
               .note("wormhole_remote4")
         )
      );
      var0.add(
         chapter(
            "automation",
            SccNetworkBlocks.REQUESTER,
            var0x -> var0x.item(SccNetworkBlocks.REQUESTER, "requester")
               .note("requester2")
               .gap()
               .text("logic2")
               .head("logic_start")
               .bullet("logic_start1")
               .bullet("logic_start2")
               .bullet("logic_start3")
               .bullet("logic_start4")
               .text("logic_nodes")
               .text("logic_share")
               .note("logic3")
               .head("logic_examples")
               .text("logic_ex_iron_alarm")
               .text("logic_ex_keep_stock")
               .text("logic_ex_overflow")
               .text("logic_ex_power_saver")
               .text("logic_ex_night_shift")
               .text("logic_ex_storage_display")
               .gap()
               .item(SccNetworkBlocks.REDSTONE_EMITTER, "emitter")
               .gap()
               .item(SccNetworkBlocks.CONSTRUCTOR, "constructor")
               .note("constructor2")
               .item(SccNetworkBlocks.DESTRUCTOR, "destructor")
               .text("destructor2")
               .note("destructor3")
               .gap()
               .note("craftmon2")
               .note("craftmon3")
               .gap()
               .item(SccNetworkBlocks.JOB_ACCELERATOR, "accel")
               .gap()
               .head("rules")
               .bullet("rules2")
               .bullet("rules3")
               .note("rules4")
         )
      );
      var0.add(
         chapter(
            "orderlists",
            SccNetworkBlocks.TERMINAL,
            var0x -> var0x.head("lists")
               .text("lists1")
               .bullet("lists2")
               .bullet("lists3")
               .bullet("lists4")
               .bullet("lists5")
               .note("lists6")
               .gap()
               .head("clipboard")
               .text("clipboard1")
               .bullet("clipboard2")
               .bullet("clipboard3")
               .note("clipboard4")
               .note("clipboard5")
               .gap()
               .head("blueprint")
               .text("blueprint1")
               .bullet("blueprint2")
               .bullet("blueprint3")
               .note("blueprint4")
               .gap()
               .head("watch")
               .text("watch1")
               .bullet("watch2")
               .bullet("watch3")
               .bullet("watch4")
               .note("watch5")
         )
      );
      var0.add(
         chapter(
            "tiers",
            SccItems.UPGRADE_BASIC_SINGULARITY,
            var0x -> var0x.head("ladder")
               .text("ladder1")
               .headRow("Tier", "Per step", "Jobs", "Range")
               .rows(tierRows())
               .text("ladder2")
               .gap()
               .head("stones")
               .text("stones1")
               .note("stones2")
               .gap()
               .head("breaking")
               .text("breaking1")
               .headRow("Tier", "Blocks", "Fortune", "Every")
               .rows(breakingRows())
               .note("breaking2")
               .headRow("Overdrive", "Blocks/s", "Chronon/s", "")
               .rows(overdriveRows())
         )
      );
      var0.add(
         chapter(
            "sky",
            ItemStack.EMPTY,
            var0x -> var0x.unavailable().head("objects")
               .text("objects1")
               .bullet("o.red_dwarf")
               .bullet("o.yellow_star")
               .bullet("o.blue_giant")
               .bullet("o.neutron_star")
               .bullet("o.singularity")
               .note("objects2")
               .note("objects3")
               .gap()
               .recipe(SccNetworkBlocks.HARVESTER_MAST)
               .text("harvester2")
               .text("harvester4")
               .note("harvester3")
               .note("harvester5")
               .gap()
               .head("lenses")
               .text("lenses1")
               .text("lenses3")
               .note("lenses2")
               .gap()
               .head("prisms")
               .text("prisms1")
               .note("prisms2")
               .gap()
               .head("bonus")
               .bullet("bonus.height")
               .bullet("bonus.yellow")
               .bullet("bonus.neutron")
               .bullet("bonus.singularity")
               .gap()
               .head("photons")
               .text("photons1")
               .text("photons2")
               .note("photons3")
               .link("energy")
               .gap()
               .head("conjunctions")
               .text("conjunctions1")
               .note("conjunctions2")
               .gap()
               .note("chart2")
               .item(Items.SPYGLASS, "spyglass")
         )
      );
      var0.add(
         chapter(
            "forge",
            ItemStack.EMPTY,
            var0x -> var0x.unavailable().text("build")
               .recipe(SccNetworkBlocks.FOCUS_PYLON)
               .note("build2")
               .text("formed")
               .note("preview")
               .gap()
               .head("use")
               .text("use1")
               .text("use2")
               .note("use3")
               .gap()
               .head("events")
               .bullet("events.supernova")
               .bullet("events.collapse")
               .gap()
               .head("network")
               .text("network1")
               .note("network2")
         )
      );
      var0.add(
         chapter(
            "cradle",
            ItemStack.EMPTY,
            var0x -> var0x.unavailable().text("build")
               .recipe(SccNetworkBlocks.CONFINEMENT_COIL)
               .note("build2")
               .text("power")
               .link("energy")
               .gap()
               .head("seeds")
               .note("seeds.ignite")
               .gap()
               .head("life")
               .text("life1")
               .bullet("l.red_dwarf")
               .bullet("l.yellow_star")
               .bullet("l.blue_giant")
               .bullet("l.supernova")
               .bullet("l.pulsar")
               .bullet("l.black_hole")
               .note("life2")
               .text("keep")
               .gap()
               .head("hole")
               .text("hole1")
               .text("hole2")
               .note("hole3")
               .text("hole5")
               .gap()
               .head("rules")
               .text("interference")
               .note("interference2")
               .text("merge")
               .text("redstone")
         )
      );
      var0.add(
         chapter(
            "singularity",
            ItemStack.EMPTY,
            var0x -> var0x.text("intro")
               .gap()
               .head("perks")
               .bullet("p.crafter")
               .bullet("p.processing")
               .bullet("p.never_empty")
               .bullet("p.transfer")
               .bullet("p.breaking")
               .bullet("p.storage")
               .note("config")
         )
      );
      var0.add(
         chapter(
            "integrations",
            SccNetworkBlocks.NETWORK_ANTENNA,
            var0x -> var0x.head("what")
               .text("what1")
               .note("what2")
               .gap()
               .text("list")
               .bullet("l.jei")
               .bullet("l.jade")
               .bullet("l.ae2")
               .bullet("l.rs")
               .bullet("l.gadgets")
               .bullet("l.sticks")
               .bullet("l.effortless")
               .bullet("l.curios")
               .bullet("l.quests")
               .bullet("l.mek")
               .bullet("l.ars")
               .bullet("l.ifsouls")
               .bullet("l.justdire")
               .bullet("l.qed")
               .bullet("l.avaritia")
               .bullet("l.raven")
               .bullet("l.villagers")
               .bullet("l.storage")
               .bullet("l.enderio")
               .bullet("l.lognet")
               .bullet("l.powah")
               .bullet("l.draconic")
               .bullet("l.create")
               .bullet("l.chisel")
               .bullet("l.aa")
               .bullet("l.blueprints")
               .bullet("l.cm")
               .bullet("l.mmr")
               .bullet("l.domum")
               .bullet("l.extended")
               .bullet("l.ftbic")
               .bullet("l.ftbteams")
               .bullet("l.if")
               .bullet("l.ironfurnaces")
               .bullet("l.kubejs")
               .bullet("l.ltx")
               .bullet("l.magic")
               .bullet("l.mysticalag")
               .bullet("l.mysticalauto")
               .bullet("l.neovitae")
               .bullet("l.occultism")
               .bullet("l.oritech")
               .bullet("l.polymorph")
               .bullet("l.replication")
               .bullet("l.apotheosis")
               .bullet("l.client")
               .bullet("l.addons")
               .bullet("l.cobblemon")
               .gap()
               .head("jei")
               .text("jei1")
               .bullet("jei2")
               .bullet("jei3")
               .bullet("jei4")
               .note("jei5")
               .gap()
               .head("jade")
               .text("jade1")
               .gap()
               .head("ae2")
               .item(SccNetworkBlocks.NETWORK_ANTENNA, "ae2a")
               .text("ae2b")
               .text("ae2d")
               .text("ae2e")
               .note("ae2f")
               .text("ae2g")
               .note("ae2h")
               .note("ae2c")
               .gap()
               .head("rs")
               .item(SccNetworkBlocks.STORAGE_CONNECTOR, "rs1")
               .text("rs2")
               .item(SccNetworkBlocks.NETWORK_ANTENNA, "rs3")
               .note("rs4")
               .gap()
               .head("gadgets")
               .text("gadgets1")
               .text("gadgets2")
               .note("gadgets3")
               .gap()
               .head("effortless")
               .item(SccItems.WIRELESS_TERMINAL, "effortless1")
               .text("effortless2")
               .note("effortless3")
               .gap()
               .head("curios")
               .item(SccItems.WIRELESS_TERMINAL, "curios1")
               .gap()
               .head("quests")
               .text("quests1")
               .note("quests2")
               .gap()
               .head("mekanism")
               .text("mek1")
               .gap()
               .text("mek3")
               .bullet("mek4")
               .bullet("mek7")
               .bullet("mek5")
               .bullet("mek6")
               .gap()
               .item(SccStorageBlocks.CHEMICAL_STORAGES.get(StorageTier.BASIC), "mekstore")
               .note("mekkinds")
               .note("mek2")
               .gap()
               .head("ars")
               .item(SccStorageBlocks.SOURCE_STORAGES.get(StorageTier.BASIC), "ars1")
               .item(SccItems.SOURCE_MODULE, "ars4")
               .gap()
               .head("ifsouls")
               .item(SccStorageBlocks.SOUL_STORAGES.get(StorageTier.BASIC), "souls1")
               .item(SccNetworkBlocks.INTERFACE, "souls2")
               .text("souls3")
               .gap()
               .head("justdire")
               .text("goo3")
               .gap()
               .head("qed")
               .text("qed1")
               .gap()
               .head("avaritia")
               .text("avaritia1")
               .note("avaritia2")
               .gap()
               .head("draconic")
               .text("draconic1")
               .note("draconic2")
               .gap()
               .head("raven")
               .text("raven1")
               .note("raven2")
               .gap()
               .head("powah")
               .unavailable().text("powah2")
               .note("powah3")
               .gap()
               .head("enderio")
               .text("eio1")
               .note("eio2")
               .gap()
               .head("lognet")
               .text("ln1")
               .item(SccNetworkBlocks.INTERFACE, "ln2")
               .note("ln4")
               .note("ln5")
               .gap()
               .head("villagers")
               .text("vill1")
               .bullet("vill2")
               .bullet("vill3")
               .note("vill4")
               .note("vill5")
               .gap()
               .head("controllers")
               .text("ctrl1")
               .note("ctrl2")
               .gap()
               .head("vanilla")
               .text("van1")
               .bullet("van2")
               .bullet("van3")
               .bullet("van4")
               .bullet("van5")
               .bullet("van6")
               .gap()
               .head("none")
               .text("none1")
         )
      );
      var0.add(
         chapter(
            "tools",
            SccItems.WIRELESS_TERMINAL,
            var0x -> var0x.item(SccItems.WIRELESS_TERMINAL, "wt")
               .item(SccItems.WIRELESS_CRAFTING_TERMINAL, "wct")
               .note("quests")
               .note("xprepair")
               .note("magnet")
               .note("remotectl")
               .note("airstore")
               .note("effortless")
               .item(SccItems.RANGE_UPGRADE, "range")
               .item(SccItems.INFINITE_RANGE_UPGRADE, "infinite")
               .recipe(SccItems.INFINITE_RANGE_UPGRADE)
               .item(SccItems.DIMENSIONAL_UPGRADE, "dim")
               .recipe(SccItems.DIMENSIONAL_UPGRADE)
               .item(SccItems.DESIGN_BRUSH, "brush")
               .note("brush_gear")
               .item(SccItems.FACADE, "facade")
               .note("logbook2")
               .text("logbook3")
         )
      );
      var0.add(
         chapter(
            "observatory",
            ItemStack.EMPTY,
            var0x -> var0x.text("record")
               .note("record2")
               .gap()
               .head("holo")
               .text("holo1")
               .gap()
               .head("tabs")
               .bullet("tab.overview")
               .bullet("tab.machines")
               .bullet("tab.bottlenecks")
               .bullet("tab.energy")
               .bullet("tab.history")
               .bullet("tab.map")
               .gap()
               .head("estimate")
               .text("estimate1")
               .note("estimate2")
               .gap()
               .head("states")
               .bullet("st.work")
               .bullet("st.wait")
               .bullet("st.block")
               .bullet("st.idle")
               .note("analyzer")
               .link("power")
         )
      );
      var0.add(
         chapter(
            "power",
            ItemStack.EMPTY,
            var0x -> var0x.head("mode")
               .text("mode1")
               .text("mode2")
               .link("energy")
               .gap()
               .head("costs")
               .headRow("Block", "FE/t")
               .row("Network Cable", "0.1")
               .row("Storage Connector, panels", "0.5")
               .row("Network Terminal", "1.0")
               .row("Crafting Terminal", "1.5")
               .row("Processing Calculator", "1.0")
               .row("With modules", "1.5")
               .row("Calculation Crafter", "2.0")
               .row("Breaking Calculator", "2.0")
               .row("Antenna, wireless", "2.0")
               .row("+ per Range Upgrade", "+4.0")
               .row("+ Infinite Range", "+40")
               .row("+ Dimensional", "+96")
               .row("Sky Harvester", "2.0")
               .row("Wormhole Gate", "3.0")
               .row("Stellar Distributor", "4.0 (+0.1)")
               .row("Job Accelerator", "5.0")
               .text("costs1b")
               .text("costs2")
               .gap()
               .text("upgradeall")
               .text("upgradeall2")
               .gap()
               .head("settings")
               .text("settings1")
               .note("settings2")
               .gap()
               .head("designs")
               .text("designs1")
               .bullet("designs2")
               .bullet("designs3")
               .note("designs4")
               .note("designs5")
               .gap()
               .head("cmd")
               .text("cmd1")
               .bullet("cmd2")
               .bullet("cmd3")
               .bullet("cmd4")
               .bullet("cmd5")
               .bullet("cmd6")
               .bullet("cmd7")
               .bullet("cmd8")
               .bullet("cmd9")
         )
      );
      var0.add(
         chapter(
            "recipes",
            ItemStack.EMPTY,
            var0x -> var0x.head("cat")
               .text("cat1")
               .text("cat2")
               .gap()
               .head("rescan")
               .text("rescan1")
               .gap()
               .head("jei")
               .text("jei1")
               .gap()
               .head("block")
               .text("block1")
               .gap()
               .head("netrules")
               .text("netrules1")
               .bullet("netrules2")
               .bullet("netrules3")
               .bullet("netrules4")
               .text("netrules5")
               .gap()
               .head("materials")
               .text("materials1")
               .bullet("materials2")
               .bullet("materials3")
               .note("materials4")
               .gap()
               .head("tags")
               .text("tags1")
               .gap()
               .head("why")
               .text("why1")
         )
      );
      return List.copyOf(var0);
   }

   public record Chapter(String id, ItemStack icon, List<Guide.Part> parts) {
      public Component title() {
         return Component.translatable("scc.guide.chapter." + this.id);
      }
   }

   public enum Kind {
      HEAD,
      TEXT,
      BULLET,
      NOTE,
      ITEM,
      HEADROW,
      ROW,
      GAP,
      RECIPE,
      LINK,
      PLAN;
   }

   public static final class Page {
      private final String id;
      private final String prefix;
      private final List<Guide.Part> out = new ArrayList<>();

      private Page(String var1) {
         this(var1, "scc.guide." + var1);
      }

      private Page(String var1, String var2) {
         this.id = var1;
         this.prefix = var2;
      }

      private Guide.Page add(Guide.Kind var1, String var2, ItemStack var3, List<String> var4) {
         this.out.add(new Guide.Part(var1, var2, var3, var4));
         return this;
      }

      private String key(String var1) {
         return this.prefix + "." + var1;
      }

      public String id() {
         return this.id;
      }

      public Guide.Page part(Guide.Part var1) {
         if (var1 != null) {
            this.out.add(var1);
         }

         return this;
      }

      public Guide.Page item(ItemStack var1, String var2) {
         return this.add(Guide.Kind.ITEM, this.key(var2), var1 == null ? ItemStack.EMPTY : var1.copy(), List.of());
      }

      public Guide.Page recipe(ItemStack var1) {
         return this.add(Guide.Kind.RECIPE, "", var1 == null ? ItemStack.EMPTY : var1.copy(), List.of());
      }

      public Guide.Page head(String var1) {
         return this.add(Guide.Kind.HEAD, this.key(var1), ItemStack.EMPTY, List.of());
      }

      public Guide.Page text(String var1) {
         return this.add(Guide.Kind.TEXT, this.key(var1), ItemStack.EMPTY, List.of());
      }

      public Guide.Page bullet(String var1) {
         return this.add(Guide.Kind.BULLET, this.key(var1), ItemStack.EMPTY, List.of());
      }

      public Guide.Page keys(String var1, String... var2) {
         return this.add(Guide.Kind.BULLET, this.key(var1), ItemStack.EMPTY, List.of(var2));
      }

      public Guide.Page note(String var1) {
         return this.add(Guide.Kind.NOTE, this.key(var1), ItemStack.EMPTY, List.of());
      }

      /** Marks a chapter whose described system is not available in this port. */
      public Guide.Page unavailable() {
         return this.add(Guide.Kind.NOTE, "scc.guide.unavailable", ItemStack.EMPTY, List.of());
      }

      public Guide.Page item(ItemLike var1, String var2) {
         return this.add(Guide.Kind.ITEM, this.key(var2), new ItemStack(var1), List.of());
      }

      public Guide.Page item(SccHolder<? extends ItemLike> var1, String var2) {
         return this.item(var1.get(), var2);
      }

      public Guide.Page headRow(String... var1) {
         return this.add(Guide.Kind.HEADROW, "", ItemStack.EMPTY, List.of(var1));
      }

      public Guide.Page row(String... var1) {
         return this.add(Guide.Kind.ROW, "", ItemStack.EMPTY, List.of(var1));
      }

      public Guide.Page rows(List<List<String>> var1) {
         for (List<String> var3 : var1) {
            this.add(Guide.Kind.ROW, "", ItemStack.EMPTY, var3);
         }

         return this;
      }

      public Guide.Page gap() {
         return this.add(Guide.Kind.GAP, "", ItemStack.EMPTY, List.of());
      }

      public Guide.Page recipe(ItemLike var1) {
         return this.add(Guide.Kind.RECIPE, "", new ItemStack(var1), List.of());
      }

      public Guide.Page recipe(SccHolder<? extends ItemLike> var1) {
         return this.recipe(var1.get());
      }

      public Guide.Page plan(String var1) {
         return this.add(Guide.Kind.PLAN, var1, ItemStack.EMPTY, List.of());
      }

      public Guide.Page link(String var1) {
         return this.add(Guide.Kind.LINK, var1, ItemStack.EMPTY, List.of());
      }
   }

   public record Part(Guide.Kind kind, String key, ItemStack icon, List<String> cells) {
      public Component text() {
         if (!this.cells.isEmpty() && this.kind != Guide.Kind.ROW && this.kind != Guide.Kind.HEADROW) {
            Object[] var1 = new Object[this.cells.size()];

            for (int var2 = 0; var2 < var1.length; var2++) {
               int var3 = unbound(this.cells.get(var2)) ? SccGui.MUTED : SccGui.ACCENT;
               var1[var2] = Component.keybind(this.cells.get(var2)).withStyle(var1x -> var1x.withColor(var3 & 16777215));
            }

            return Component.translatable(this.key, var1);
         } else {
            return Component.translatable(this.key);
         }
      }

      private static boolean unbound(String var0) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1 != null && var1.options != null) {
            for (KeyMapping var5 : var1.options.keyMappings) {
               if (var5.getName().equals(var0)) {
                  return var5.isUnbound();
               }
            }

            return false;
         } else {
            return false;
         }
      }
   }
}
