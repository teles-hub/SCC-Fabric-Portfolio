package de.scc.calculator.compat.villagers;

import com.mojang.authlib.GameProfile;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.jetbrains.annotations.Nullable;

/**
 * Integração com Easy Villagers (blocos de troca de aldeões).
 *
 * <p>Adaptações Fabric: {@code ModList} vira {@code PlatformUtils} e
 * {@code FakePlayerFactory} vira {@code FakePlayer} da Fabric API. O mod é
 * opcional e só é tocado por reflexão (nomes simples de classe), então a
 * ausência dele desliga a integração sem falhar.</p>
 */
public final class VillagerTrades {
   public static final String MODID = "easy_villagers";
   public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("scc", "villager_trade");
   private static final String TRADER_CLASS = "TraderTileentity";
   private static final String VILLAGER_CLASS = "VillagerTileentity";
   private static final GameProfile NETWORK_TRADER = new GameProfile(
      UUID.nameUUIDFromBytes("scc:network_trader".getBytes(StandardCharsets.UTF_8)), "[SCC Network]"
   );
   public static final int MIN_CYCLES = 1000;
   public static final int MAX_CYCLES = 20000;
   public static final int CYCLES_PER_CALL = 1000;
   private static final int SAMPLES = 160;
   private static final int MAX_BOOKS = 128;
   private static final long SAMPLE_INTERVAL = 600L;
   private static final Map<BlockPos, VillagerTrades.Sample> SAMPLES_BY_POS = new ConcurrentHashMap<>();
   @Nullable
   private static Field OFFERS;
   private static boolean offersSearched;
   private static final Map<String, Integer> NOTES = new ConcurrentHashMap<>();

   public static boolean isTrade(@Nullable ResourceLocation var0) {
      return TYPE.equals(var0);
   }

   private VillagerTrades() {
   }

   public static boolean loaded() {
      try {
         return PlatformUtils.isModLoaded("easy_villagers");
      } catch (Throwable var1) {
         return false;
      }
   }

   public static List<VillagerTrades.Trade> tradesAt(Level var0, BlockPos var1) {
      if (loaded() && var0 != null) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isTrader(var2)) {
            return List.of();
         }

         Villager var3 = villagerOf(var2);
         if (var3 == null) {
            return List.of();
         }

         try {
            MerchantOffers var4 = var3.getOffers();
            if (var4 != null && !var4.isEmpty()) {
               ArrayList var5 = new ArrayList(var4.size());
               int var6 = -1;

               for (MerchantOffer var8 : var4) {
                  var6++;
                  if (var8 != null) {
                     ItemStack var9 = var8.getResult();
                     if (!var9.isEmpty()) {
                        var5.add(
                           new VillagerTrades.Trade(
                              var8.getCostA().copy(), var8.getCostB().copy(), var9.copy(), Math.max(0, var8.getMaxUses() - var8.getUses()), var6
                           )
                        );
                     }
                  }
               }

               return var5;
            } else {
               return List.of();
            }
         } catch (Throwable var10) {
            SccLog.caught("villager", "read offers at " + var1, var10);
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   public static boolean isTrader(@Nullable Level var0, BlockPos var1) {
      return var0 != null && var0.isLoaded(var1) ? isTrader(var0.getBlockEntity(var1)) : false;
   }

   public static boolean isTrader(@Nullable BlockEntity var0) {
      if (var0 == null) {
         return false;
      }

      for (Class var1 = var0.getClass(); var1 != null; var1 = var1.getSuperclass()) {
         String var2 = var1.getSimpleName();
         if ("TraderTileentity".equals(var2) || "VillagerTileentity".equals(var2)) {
            return true;
         }
      }

      return false;
   }

   @Nullable
   private static Villager villagerOf(BlockEntity var0) {
      try {
         Method var1 = findMethod(var0.getClass(), "getVillagerEntity");
         if (var1 == null) {
            return null;
         }

         var1.setAccessible(true);
         return var1.invoke(var0) instanceof Villager var3 ? var3 : null;
      } catch (Throwable var4) {
         SccLog.caught("villager", "fetch villager", var4);
         return null;
      }
   }

   @Nullable
   private static Method findMethod(Class<?> var0, String var1) {
      for (Class var2 = var0; var2 != null; var2 = var2.getSuperclass()) {
         try {
            return var2.getDeclaredMethod(var1);
         } catch (NoSuchMethodException var4) {
         }
      }

      return null;
   }

   public static boolean canCycle(Level var0, BlockPos var1) {
      if (loaded() && var0 != null) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isTrader(var2)) {
            return false;
         }

         Villager var3 = villagerOf(var2);
         if (var3 == null) {
            return false;
         }

         try {
            return var3.getVillagerData().getLevel() <= 1 && var3.getVillagerXp() <= 0;
         } catch (Throwable var5) {
            return false;
         }
      } else {
         return false;
      }
   }

   public static String encode(List<VillagerTrades.Trade> var0, BlockPos var1) {
      StringBuilder var2 = new StringBuilder(128);

      for (VillagerTrades.Trade var4 : var0) {
         StackKey var5 = StackKey.of(var4.result());
         StackKey var6 = StackKey.of(var4.costA());
         if (var5 != null && var6 != null) {
            StackKey var7 = var4.costB().isEmpty() ? null : StackKey.of(var4.costB());
            var2.append(var5.encode())
               .append('|')
               .append(var4.result().getCount())
               .append('|')
               .append(var6.encode())
               .append('|')
               .append(var4.costA().getCount())
               .append('|')
               .append(var7 == null ? "" : var7.encode())
               .append('|')
               .append(var7 == null ? 0 : var4.costB().getCount())
               .append('|')
               .append(var4.uses())
               .append('|')
               .append(var1.getX())
               .append(',')
               .append(var1.getY())
               .append(',')
               .append(var1.getZ())
               .append('|')
               .append(var4.slot())
               .append('\n');
         }
      }

      return var2.toString();
   }

   public static List<VillagerTrades.Offer> parse(String var0) {
      if (var0 != null && !var0.isEmpty()) {
         ArrayList var1 = new ArrayList();

         for (String var5 : var0.split("\n")) {
            if (!var5.isBlank()) {
               String[] var6 = var5.split("\\|", -1);
               if (var6.length >= 8) {
                  StackKey var7 = StackKey.decode(var6[0]);
                  StackKey var8 = StackKey.decode(var6[2]);
                  if (var7 != null && var8 != null) {
                     StackKey var9 = var6[4].isEmpty() ? null : StackKey.decode(var6[4]);
                     String[] var10 = var6[7].split(",");
                     if (var10.length >= 3) {
                        try {
                           var1.add(
                              new VillagerTrades.Offer(
                                 var7,
                                 Math.max(1, Integer.parseInt(var6[1])),
                                 var8,
                                 Math.max(1, Integer.parseInt(var6[3])),
                                 var9,
                                 Math.max(0, Integer.parseInt(var6[5])),
                                 Integer.parseInt(var6[6]),
                                 new BlockPos(Integer.parseInt(var10[0]), Integer.parseInt(var10[1]), Integer.parseInt(var10[2])),
                                 var6.length > 8 && !var6[8].isEmpty() ? Integer.parseInt(var6[8]) : -1
                              )
                           );
                        } catch (NumberFormatException var12) {
                        }
                     }
                  }
               }
            }
         }

         return var1;
      } else {
         return List.of();
      }
   }

   @Nullable
   public static VillagerTrades.Found find(Level var0, BlockPos var1, StackKey var2, StackKey var3, @Nullable StackKey var4) {
      return find(var0, var1, var2, var3, var4, -1);
   }

   @Nullable
   public static VillagerTrades.Found find(Level var0, BlockPos var1, StackKey var2, StackKey var3, @Nullable StackKey var4, int var5) {
      if (loaded() && var0 != null) {
         BlockEntity var6 = var0.getBlockEntity(var1);
         if (!isTrader(var6)) {
            return null;
         }

         Villager var7 = villagerOf(var6);
         if (var7 == null) {
            return null;
         }

         try {
            MerchantOffers var8 = var7.getOffers();
            if (var8 == null) {
               return null;
            }

            int var9 = -1;

            for (MerchantOffer var11 : var8) {
               if ((var5 < 0 || ++var9 == var5) && var11 != null && !var11.isOutOfStock() && var2.matches(var11.getResult()) && var3.matches(var11.getCostA())) {
                  ItemStack var12 = var11.getCostB();
                  if (var4 == null ? var12.isEmpty() : !var12.isEmpty() && var4.matches(var12)) {
                     return new VillagerTrades.Found(var1, var6, var7, var11);
                  }
               }
            }
         } catch (Throwable var13) {
            SccLog.caught("villager", "search offer at " + var1, var13);
         }

         return null;
      } else {
         return null;
      }
   }

   public static ItemStack complete(VillagerTrades.Found var0) {
      ItemStack var1;
      try {
         var1 = var0.offer().getResult().copy();
      } catch (Throwable var8) {
         note("The trade result at " + var0.pos() + " could not be read: " + var8);
         return ItemStack.EMPTY;
      }

      if (var1.isEmpty()) {
         return ItemStack.EMPTY;
      }

      int var2 = usesOf(var0.offer());
      int var3 = xpOf(var0.villager());

      try {
         notifyAsNetwork(var0);
      } catch (Throwable var7) {
         note("The trade at " + var0.pos() + " was carried out, but the villager could not count it: " + var7);
      }

      if (usesOf(var0.offer()) == var2) {
         try {
            var0.offer().increaseUses();
         } catch (Throwable var6) {
         }
      }

      if (xpOf(var0.villager()) == var3) {
         addXp(var0.villager(), var0.offer());
      }

      try {
         saveVillager(var0.be());
         var0.be().setChanged();
         sync(var0.be());
      } catch (Throwable var5) {
         note("the villager at " + var0.pos() + " could not be written back after the trade: " + var5);
      }

      return var1;
   }

   private static int usesOf(MerchantOffer var0) {
      try {
         return var0.getUses();
      } catch (Throwable var2) {
         return -1;
      }
   }

   private static int xpOf(Villager var0) {
      try {
         return var0.getVillagerXp();
      } catch (Throwable var2) {
         return -1;
      }
   }

   private static void notifyAsNetwork(VillagerTrades.Found var0) {
      Villager var1 = var0.villager();
      FakePlayer var2 = null;
      if (var1.getTradingPlayer() == null && var0.be().getLevel() instanceof ServerLevel var3) {
         try {
            var2 = FakePlayer.get(var3, NETWORK_TRADER);
            BlockPos var10 = var0.pos();
            var2.setPos(var10.getX() + 0.5, var10.getY() + 1.0, var10.getZ() + 0.5);
            var1.setTradingPlayer(var2);
         } catch (Throwable var8) {
            SccLog.caught("villager", "fake player for the trade at " + var0.pos(), var8);
            var2 = null;
         }
      }

      try {
         var1.notifyTrade(var0.offer());
      } finally {
         if (var2 != null && var1.getTradingPlayer() == var2) {
            var1.setTradingPlayer(null);
         }
      }
   }

   private static void addXp(Villager var0, MerchantOffer var1) {
      try {
         int var2 = var1.getXp();
         if (var2 <= 0) {
            return;
         }

         Method var3 = null;

         for (Class var4 = var0.getClass(); var4 != null; var4 = var4.getSuperclass()) {
            try {
               var3 = var4.getDeclaredMethod("setVillagerXp", int.class);
               break;
            } catch (Throwable var6) {
            }
         }

         if (var3 == null) {
            return;
         }

         var3.setAccessible(true);
         var3.invoke(var0, var0.getVillagerXp() + var2);
      } catch (Throwable var7) {
         note("experience could not be added: " + var7);
      }
   }

   private static void saveVillager(BlockEntity var0) {
      try {
         Method var1 = findMethod(var0.getClass(), "saveVillagerEntity");
         if (var1 == null) {
            return;
         }

         var1.setAccessible(true);
         var1.invoke(var0);
      } catch (Throwable var2) {
         SccLog.caught("villager", "write villager back", var2);
      }
   }

   private static void sync(BlockEntity var0) {
      try {
         Method var1 = findMethod(var0.getClass(), "sync");
         if (var1 == null) {
            return;
         }

         var1.setAccessible(true);
         var1.invoke(var0);
      } catch (Throwable var2) {
      }
   }

   public static List<VillagerTrades.Trade> possible(Level var0, BlockPos var1) {
      if (!canCycle(var0, var1)) {
         return List.of();
      }

      VillagerTrades.Sample var2 = SAMPLES_BY_POS.get(var1);
      long var3 = var0.getGameTime();
      if (var2 != null && var3 - var2.taken < 600L && var3 >= var2.taken) {
         return var2.trades;
      }

      BlockEntity var5 = var0.getBlockEntity(var1);
      Villager var6 = var5 == null ? null : villagerOf(var5);
      if (var6 == null) {
         return List.of();
      }

      try {
         List<ItemListing> var7 = listingsOf(var0, var6);
         if (var7.isEmpty()) {
            return List.of();
         }

         RandomSource var8 = RandomSource.create();
         LinkedHashMap var9 = new LinkedHashMap();

         for (int var10 = 0; var10 < 160 && var9.size() < 64; var10++) {
            ItemListing var11 = (ItemListing)var7.get(var8.nextInt(var7.size()));

            MerchantOffer var12;
            try {
               var12 = var11.getOffer(var6, var8);
            } catch (Throwable var15) {
               continue;
            }

            if (var12 != null && !var12.getResult().isEmpty() && !var12.getResult().is(Items.ENCHANTED_BOOK)) {
               StackKey var13 = StackKey.of(var12.getResult());
               if (var13 != null) {
                  var9.putIfAbsent(var13.encode(), new VillagerTrades.Trade(var12.getCostA().copy(), var12.getCostB().copy(), var12.getResult().copy(), -1));
               }
            }
         }

         Map<String, VillagerTrades.Book> var17 = books(var0, var6);

         for (Entry<String, VillagerTrades.Book> var20 : var17.entrySet()) {
            if (var9.size() >= 192) {
               break;
            }

            VillagerTrades.Book var22 = (VillagerTrades.Book)var20.getValue();
            var9.putIfAbsent((String)var20.getKey(), new VillagerTrades.Trade(var22.cost().copy(), var22.costB().copy(), var22.book().copy(), -1));
         }

         ArrayList<String> var19 = new ArrayList<>(var9.keySet());
         Collections.sort(var19);
         ArrayList var21 = new ArrayList(var19.size());

         for (String var14 : var19) {
            var21.add((VillagerTrades.Trade)var9.get(var14));
         }

         if (!var17.isEmpty() && (var2 == null || var2.books.size() != var17.size())) {
            SccLog.info("villager", var17.size() + " possible enchanted books at " + var1 + " (" + describe(var6) + ")");
         }

         if (SAMPLES_BY_POS.size() > 256) {
            SAMPLES_BY_POS.clear();
         }

         SAMPLES_BY_POS.put(var1.immutable(), new VillagerTrades.Sample(var3, var21, var17));
         return var21;
      } catch (Throwable var16) {
         SccLog.caught("villager", "possible offers at " + var1, var16);
         return List.of();
      }
   }

   private static List<ItemListing> listingsOf(Level var0, Villager var1) {
      VillagerProfession var2 = var1.getVillagerData().getProfession();
      Object var3 = null;
      if (var0.enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE)) {
         var3 = net.minecraft.world.entity.npc.VillagerTrades.EXPERIMENTAL_TRADES.get(var2);
      }

      if (var3 == null) {
         var3 = net.minecraft.world.entity.npc.VillagerTrades.TRADES.get(var2);
      }

      if (var3 instanceof Map var4) {
         if (var4.get(1) instanceof Object[] var6 && var6.length != 0) {
            ArrayList var7 = new ArrayList(var6.length);

            for (Object var11 : var6) {
               if (var11 instanceof ItemListing var12) {
                  var7.add(var12);
               }
            }

            return var7;
         } else {
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   @Nullable
   private static MerchantOffer offerOf(ItemListing var0, Villager var1, RandomSource var2) {
      try {
         MerchantOffer var3 = var0.getOffer(var1, var2);
         return var3 != null && !var3.getResult().isEmpty() ? var3 : null;
      } catch (Throwable var4) {
         return null;
      }
   }

   private static Map<String, VillagerTrades.Book> books(Level var0, Villager var1) {
      List<ItemListing> var2 = listingsOf(var0, var1);
      if (var2.isEmpty()) {
         return Map.of();
      }

      byte var3 = 2;
      int var4 = 0;
      LinkedHashMap<String, VillagerTrades.Book> var5 = new LinkedHashMap<>();

      for (ItemListing var7 : var2) {
         VillagerTrades.Script var8 = new VillagerTrades.Script(new int[0], -2);
         MerchantOffer var9 = offerOf(var7, var1, var8);
         if (var9 != null) {
            var4++;
            if (var9.getResult().is(Items.ENCHANTED_BOOK)) {
               int var10 = var8.bounds.isEmpty() ? 1 : Math.min(512, var8.bounds.get(0));

               for (int var11 = 0; var11 < var10; var11++) {
                  VillagerTrades.Script var12 = new VillagerTrades.Script(new int[]{var11}, -1);
                  MerchantOffer var13 = offerOf(var7, var1, var12);
                  if (var13 != null && var13.getResult().is(Items.ENCHANTED_BOOK)) {
                     MerchantOffer var14 = offerOf(var7, var1, new VillagerTrades.Script(new int[]{var11}, -2));
                     int[] var15 = new int[Math.max(1, var12.bounds.size())];
                     Arrays.fill(var15, -1);
                     var15[0] = var11;
                     if (var15.length > 1) {
                        var15[var15.length - 1] = -2;
                     }

                     MerchantOffer var16 = offerOf(var7, var1, new VillagerTrades.Script(var15, -2));
                     int var17 = levelOf(var13.getResult());
                     int var18 = var14 == null ? var17 : levelOf(var14.getResult());
                     int var19 = Math.max(1, var17 - var18 + 1);
                     StackKey var20 = StackKey.of(var13.getResult());
                     if (var20 != null) {
                        double var21 = 1.0 / var10 / var19;
                        int var23 = var16 == null ? var13.getCostA().getCount() : Math.min(var16.getCostA().getCount(), var13.getCostA().getCount());
                        VillagerTrades.Book var24 = (VillagerTrades.Book)var5.get(var20.encode());
                        if (var24 != null) {
                           var21 += var24.chance();
                           var23 = Math.min(var23, var24.minPrice());
                        }

                        var5.put(
                           var20.encode(),
                           new VillagerTrades.Book(var13.getResult().copy(), var13.getCostA().copy(), var13.getCostB().copy(), var23, var21, var18)
                        );
                     }
                  }
               }
            }
         }
      }

      if (!var5.isEmpty() && var4 != 0) {
         double var25 = Math.min(1.0, (double)var3 / var4);
         TreeMap<String, VillagerTrades.Book> var26 = new TreeMap<>();

         for (Entry<String, VillagerTrades.Book> var28 : var5.entrySet()) {
            if (var26.size() >= 128) {
               break;
            }

            VillagerTrades.Book var29 = (VillagerTrades.Book)var28.getValue();
            var26.put(
               (String)var28.getKey(),
               new VillagerTrades.Book(var29.book(), var29.cost(), var29.costB(), var29.minPrice(), var29.chance() * var25, var29.minLevel())
            );
         }

         return var26;
      } else {
         return Map.of();
      }
   }

   private static int levelOf(ItemStack var0) {
      ItemEnchantments var1 = (ItemEnchantments)var0.get(DataComponents.STORED_ENCHANTMENTS);
      if (var1 == null) {
         return 0;
      }

      int var2 = 0;

      for (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry var4 : var1.entrySet()) {
         var2 = Math.max(var2, var4.getIntValue());
      }

      return var2;
   }

   public static String bookName(ItemStack var0) {
      ItemEnchantments var1 = (ItemEnchantments)var0.get(DataComponents.STORED_ENCHANTMENTS);
      String var2 = var0.getHoverName().getString();
      if (var1 != null && !var1.isEmpty()) {
         ArrayList var3 = new ArrayList();

         for (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry var5 : var1.entrySet()) {
            var3.add(Enchantment.getFullname((Holder)var5.getKey(), var5.getIntValue()).getString());
         }

         return var2 + " (" + String.join(", ", var3) + ")";
      } else {
         return var2;
      }
   }

   private static String bookName(StackKey var0) {
      try {
         return bookName(var0.stack(1));
      } catch (Throwable var2) {
         return RecipeUtil.nameOf(var0);
      }
   }

   private static String describe(Villager var0) {
      try {
         VillagerData var1 = var0.getVillagerData();
         return BuiltInRegistries.VILLAGER_PROFESSION.getKey(var1.getProfession()).getPath()
            + " level "
            + var1.getLevel()
            + ", type "
            + BuiltInRegistries.VILLAGER_TYPE.getKey(var1.getType()).getPath();
      } catch (Throwable var2) {
         return "?";
      }
   }

   public static void forget(BlockPos var0) {
      SAMPLES_BY_POS.remove(var0);
   }

   private static Map<String, VillagerTrades.Book> booksAt(Level var0, BlockPos var1, Villager var2) {
      VillagerTrades.Sample var3 = SAMPLES_BY_POS.get(var1);
      long var4 = var0.getGameTime();
      if (var3 != null && var4 - var3.taken < 600L && var4 >= var3.taken) {
         return var3.books;
      }

      try {
         return books(var0, var2);
      } catch (Throwable var7) {
         SccLog.caught("villager", "books at " + var1, var7);
         return Map.of();
      }
   }

   private static int rollLimit(Map<String, VillagerTrades.Book> var0, StackKey var1) {
      if (!var0.isEmpty() && isBook(var1)) {
         VillagerTrades.Book var2 = bookFor(var0, var1);
         if (var2 == null) {
            return 0;
         }

         double var3 = 7.0 / Math.max(1.0E-9, var2.chance());
         return (int)Math.max(1000.0, Math.min(20000.0, Math.ceil(var3)));
      } else {
         return 1000;
      }
   }

   @Nullable
   private static VillagerTrades.Book bookFor(Map<String, VillagerTrades.Book> var0, StackKey var1) {
      VillagerTrades.Book var2 = (VillagerTrades.Book)var0.get(var1.encode());
      if (var2 != null) {
         return var2;
      }

      ItemStack var3;
      try {
         var3 = var1.stack(1);
      } catch (Throwable var11) {
         return null;
      }

      ItemEnchantments var4 = (ItemEnchantments)var3.get(DataComponents.STORED_ENCHANTMENTS);
      if (var4 != null && var4.size() == 1) {
         it.unimi.dsi.fastutil.objects.Object2IntMap.Entry var5 = (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry)var4.entrySet().iterator().next();

         for (VillagerTrades.Book var7 : var0.values()) {
            ItemEnchantments var8 = (ItemEnchantments)var7.book().get(DataComponents.STORED_ENCHANTMENTS);
            if (var8 != null && var8.size() == 1) {
               it.unimi.dsi.fastutil.objects.Object2IntMap.Entry var9 = (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry)var8.entrySet().iterator().next();
               if (((Holder)var9.getKey()).equals(var5.getKey())) {
                  int var10 = var5.getIntValue();
                  if (var10 >= var7.minLevel() && var10 <= var9.getIntValue()) {
                     return var7;
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static boolean isBook(StackKey var0) {
      return var0.item() == Items.ENCHANTED_BOOK;
   }

   public static String reason(Level var0, BlockPos var1, StackKey var2) {
      if (var0 == null) {
         return "notrader";
      }

      BlockEntity var3 = var0.getBlockEntity(var1);
      if (!isTrader(var3)) {
         return "notrader";
      }

      Villager var4 = villagerOf(var3);
      if (var4 == null) {
         return "novillager";
      }

      try {
         MerchantOffers var5 = var4.getOffers();
         if (var5 != null) {
            for (MerchantOffer var7 : var5) {
               if (var7 != null && var2.matches(var7.getResult()) && var7.isOutOfStock()) {
                  return "soldout";
               }
            }
         }
      } catch (Throwable var8) {
      }

      return canCycle(var0, var1) ? "notrader" : "traderspent";
   }

   @Nullable
   public static VillagerTrades.Found cycleTo(Level var0, BlockPos var1, StackKey var2) {
      VillagerTrades.Roll var3 = new VillagerTrades.Roll(null, 0, false);

      while (!var3.done()) {
         var3 = cycleTo(var0, var1, var2, var3.rolled());
      }

      return var3.found();
   }

   public static VillagerTrades.Roll cycleTo(Level var0, BlockPos var1, StackKey var2, int var3) {
      VillagerTrades.Roll var4 = new VillagerTrades.Roll(null, var3, true);
      if (!loaded()) {
         note("Easy Villagers is not loaded - no rerolling.");
         return var4;
      }

      BlockEntity var5 = var0 == null ? null : var0.getBlockEntity(var1);
      if (!isTrader(var5)) {
         note("At " + var1 + " there is no trading block - no rerolling.");
         return var4;
      }

      Villager var6 = villagerOf(var5);
      if (var6 == null) {
         note("In the trading block at " + var1 + " there is no villager right now.");
         return var4;
      }

      if (!canCycle(var0, var1)) {
         note(
            "the villager at "
               + var1
               + " has already traded (level "
               + var6.getVillagerData().getLevel()
               + ", experience "
               + var6.getVillagerXp()
               + ") - its offers are fixed."
         );
         return var4;
      }

      if (offersField(var6.getClass()) == null) {
         note("In " + var6.getClass().getName() + " the offer table cannot be found - rerolling is not possible.");
         return var4;
      }

      Map var7 = booksAt(var0, var1, var6);
      int var8 = rollLimit(var7, var2);
      if (var8 <= 0) {
         note(
            bookName(var2)
               + " can never come from the villager at "
               + var1
               + " ("
               + describe(var6)
               + ") - it is not among its "
               + var7.size()
               + " possible enchanted books. Not rolling."
         );
         return var4;
      }

      VillagerTrades.Book var9 = bookFor(var7, var2);
      int var10 = var3;

      try {
         long var11 = System.nanoTime();
         int var13 = Math.min(var8, var3 + 1000);

         while (true) {
            MerchantOffers var14 = var6.getOffers();
            if (var14 != null) {
               for (MerchantOffer var16 : var14) {
                  if (var16 != null && !var16.isOutOfStock() && var2.matches(var16.getResult())) {
                     SccLog.info(
                        "villager",
                        bookName(var2)
                           + " after "
                           + var10
                           + " rolls found at "
                           + var1
                           + (var9 == null ? "" : " (about " + Math.round(1.0 / var9.chance()) + " expected on average)")
                     );
                     finish(var1, var5);
                     return new VillagerTrades.Roll(new VillagerTrades.Found(var1, var5, var6, var16), var10, true);
                  }
               }
            }

            if (var10 >= var13) {
               SccLog.debug("villager", var10 - var3 + " rolls at " + var1 + " took " + (System.nanoTime() - var11) / 1000L + " us");
               if (var10 < var8) {
                  finish(var1, var5);
                  return new VillagerTrades.Roll(null, var10, false);
               }

               note(
                  "After "
                     + var10
                     + " rolls at "
                     + var1
                     + " the wanted offer ("
                     + bookName(var2)
                     + ") was not among them"
                     + (
                        var9 == null
                           ? " - this profession apparently does not offer it."
                           : " although it is possible (about 1 in " + Math.round(1.0 / var9.chance()) + " per roll) - just order it again."
                     )
               );
               break;
            }

            if (!reroll(var6)) {
               note("The roll at " + var1 + " changed nothing - aborted.");
               finish(var1, var5);
               return new VillagerTrades.Roll(null, var10, true);
            }

            var10++;
         }
      } catch (Throwable var17) {
         note("while rerolling at " + var1 + " something went wrong: " + var17);
         SccLog.caught("villager", "reroll at " + var1, var17);
      }

      finish(var1, var5);
      return new VillagerTrades.Roll(null, var10, true);
   }

   private static void finish(BlockPos var0, BlockEntity var1) {
      saveVillager(var1);
      var1.setChanged();
      sync(var1);
   }

   private static boolean reroll(Villager var0) {
      try {
         Field var1 = offersField(var0.getClass());
         if (var1 == null) {
            return false;
         }

         var1.set(var0, null);
         var0.getOffers();
         Method var2 = findMethod(var0.getClass(), "recalculateOffers");
         if (var2 != null) {
            var2.setAccessible(true);
            var2.invoke(var0);
         }

         return true;
      } catch (Throwable var3) {
         SccLog.caught("villager", "roll", var3);
         return false;
      }
   }

   public static void debugRolls(Level var0, BlockPos var1, int var2) {
      BlockEntity var3 = var0.getBlockEntity(var1);
      Villager var4 = var3 == null ? null : villagerOf(var3);
      if (var4 == null) {
         SccLog.info("villager", "debugRolls: no villager at " + var1);
      } else {
         TreeSet var5 = new TreeSet();
         long var6 = System.nanoTime();

         for (int var8 = 0; var8 < var2; var8++) {
            if (!reroll(var4)) {
               SccLog.info("villager", "debugRolls: roll failed");
               break;
            }

            StringBuilder var9 = new StringBuilder();

            for (MerchantOffer var11 : var4.getOffers()) {
               String var12 = bookName(var11.getResult());
               if (var11.getResult().is(Items.ENCHANTED_BOOK)) {
                  var5.add(var12);
               }

               var9.append(var11.getCostA().getCount())
                  .append("x ")
                  .append(var11.getCostA().getHoverName().getString())
                  .append(" -> ")
                  .append(var12)
                  .append(";  ");
            }

            if (var8 < 25) {
               SccLog.info("villager", "roll " + (var8 + 1) + ": " + var9);
            }
         }

         long var13 = (System.nanoTime() - var6) / 1000L;
         SccLog.info(
            "villager",
            "debugRolls: "
               + var2
               + " rolls in "
               + var13
               + " us ("
               + (var2 == 0 ? 0L : var13 / var2)
               + " us each), "
               + var5.size()
               + " different books: "
               + var5
         );
         finish(var1, var3);
      }
   }

   public static void debugBooks(Level var0, BlockPos var1) {
      BlockEntity var2 = var0.getBlockEntity(var1);
      Villager var3 = var2 == null ? null : villagerOf(var2);
      if (var3 != null) {
         Map<String, VillagerTrades.Book> var4 = books(var0, var3);
         SccLog.info("villager", "debugBooks at " + var1 + " (" + describe(var3) + "): " + var4.size() + " books");

         for (VillagerTrades.Book var6 : var4.values()) {
            String var7 = bookName(var6.book());
            SccLog.info(
               "villager",
               "  "
                  + var7
                  + "  price "
                  + var6.minPrice()
                  + "-"
                  + var6.maxPrice()
                  + "  1 in "
                  + Math.round(1.0 / var6.chance())
                  + "  limit "
                  + rollLimit(var4, StackKey.of(var6.book()))
            );
         }
      }
   }

   public static void debugFresh(Level var0, BlockPos var1) {
      BlockEntity var2 = var0.getBlockEntity(var1);
      Villager var3 = var2 == null ? null : villagerOf(var2);
      if (var3 != null) {
         try {
            var3.setVillagerXp(0);
            var3.setVillagerData(var3.getVillagerData().setLevel(1));
            Field var4 = offersField(var3.getClass());
            if (var4 != null) {
               var4.set(var3, null);
            }

            var3.getOffers();
         } catch (Throwable var5) {
            SccLog.caught("villager", "debugFresh", var5);
         }

         finish(var1, var2);
      }
   }

   @Nullable
   private static Field offersField(Class<?> var0) {
      if (offersSearched) {
         return OFFERS;
      }

      offersSearched = true;

      for (Class var1 = var0; var1 != null; var1 = var1.getSuperclass()) {
         for (Field var5 : var1.getDeclaredFields()) {
            if (MerchantOffers.class.equals(var5.getType())) {
               try {
                  var5.setAccessible(true);
                  OFFERS = var5;
                  return var5;
               } catch (Throwable var7) {
               }
            }
         }
      }

      return null;
   }

   private static void note(String var0) {
      Integer var1 = NOTES.get(var0);
      int var2 = var1 == null ? 0 : var1;
      if (var2 < 3) {
         if (NOTES.size() > 200) {
            NOTES.clear();
         }

         NOTES.put(var0, var2 + 1);
         SccLog.warn("villager", var0);
      }
   }

   public record Book(ItemStack book, ItemStack cost, ItemStack costB, int minPrice, double chance, int minLevel) {
      public int maxPrice() {
         return this.cost.getCount();
      }
   }

   public record Found(BlockPos pos, BlockEntity be, Villager villager, MerchantOffer offer) {
   }

   public record Offer(StackKey result, int resultCount, StackKey costA, int countA, @Nullable StackKey costB, int countB, int uses, BlockPos pos, int slot) {
      public boolean needsCycle() {
         return this.uses < 0;
      }
   }

   public record Roll(@Nullable VillagerTrades.Found found, int rolled, boolean done) {
   }

   private record Sample(long taken, List<VillagerTrades.Trade> trades, Map<String, VillagerTrades.Book> books) {
   }

   private static final class Script implements RandomSource {
      static final int MAX = -1;
      static final int MIN = -2;
      private final int[] plan;
      private final int rest;
      private final RandomSource other = RandomSource.create(0L);
      final List<Integer> bounds = new ArrayList<>(4);

      Script(int[] var1, int var2) {
         this.plan = var1;
         this.rest = var2;
      }

      public int nextInt(int var1) {
         int var2 = this.bounds.size();
         this.bounds.add(var1);
         int var3 = var2 < this.plan.length ? this.plan[var2] : this.rest;
         int var4 = var3 == -1 ? var1 - 1 : (var3 == -2 ? 0 : var3);
         return Math.max(0, Math.min(var1 - 1, var4));
      }

      public RandomSource fork() {
         return this.other.fork();
      }

      public PositionalRandomFactory forkPositional() {
         return this.other.forkPositional();
      }

      public void setSeed(long var1) {
         this.other.setSeed(var1);
      }

      public int nextInt() {
         return this.other.nextInt();
      }

      public long nextLong() {
         return this.other.nextLong();
      }

      public boolean nextBoolean() {
         return this.other.nextBoolean();
      }

      public float nextFloat() {
         return this.other.nextFloat();
      }

      public double nextDouble() {
         return this.other.nextDouble();
      }

      public double nextGaussian() {
         return this.other.nextGaussian();
      }
   }

   public record Trade(ItemStack costA, ItemStack costB, ItemStack result, int uses, int slot) {
      public Trade(ItemStack var1, ItemStack var2, ItemStack var3, int var4) {
         this(var1, var2, var3, var4, -1);
      }
   }
}
