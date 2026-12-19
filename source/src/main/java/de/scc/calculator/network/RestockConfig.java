package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

public record RestockConfig(
   List<RestockConfig.Entry> items,
   boolean fluids,
   boolean energy,
   boolean quests,
   boolean repair,
   boolean magnet,
   boolean magnetBlacklist,
   List<String> magnetFilter,
   boolean feed,
   boolean feedBlacklist,
   List<String> feedFilter,
   int feedMode
) {
   public static final String[] FEED_MODES = new String[]{"no_waste", "when_hurt", "waste_1", "waste_2", "waste_4"};
   public static final int SLOTS = 9;
   public static final int MAX_WANT = 9999;
   private static final String TAG = "scc_restock";
   private static final String TAG_FLUIDS = "f";
   private static final String TAG_ENERGY = "e";
   private static final String TAG_QUESTS = "q";
   private static final String TAG_REPAIR = "x";
   private static final String TAG_ROWS = "r";
   private static final String TAG_MAGNET = "m";
   private static final String TAG_MAGNET_BLACK = "mb";
   private static final String TAG_MAGNET_FILTER = "mf";
   private static final String TAG_FEED = "fd";
   private static final String TAG_FEED_BLACK = "fdb";
   private static final String TAG_FEED_FILTER = "fdf";
   private static final String TAG_FEED_MODE = "fdm";
   public static final RestockConfig EMPTY = new RestockConfig(List.of(), false, false, false, false);

   public RestockConfig(
      List<RestockConfig.Entry> var1,
      boolean var2,
      boolean var3,
      boolean var4,
      boolean var5,
      boolean var6,
      boolean var7,
      List<String> var8,
      boolean var9,
      boolean var10,
      List<String> var11
   ) {
      this(var1, var2, var3, var4, var5, var6, var7, var8, var9, var10, var11, 0);
   }

   public RestockConfig(List<RestockConfig.Entry> var1, boolean var2, boolean var3, boolean var4, boolean var5, boolean var6, boolean var7, List<String> var8) {
      this(var1, var2, var3, var4, var5, var6, var7, var8, false, false, List.of());
   }

   public RestockConfig(List<RestockConfig.Entry> var1, boolean var2, boolean var3, boolean var4, boolean var5) {
      this(var1, var2, var3, var4, var5, false, false, List.of());
   }

   public int feedWaste() {
      return switch (this.feedMode) {
         case 2 -> 1;
         case 3 -> 2;
         case 4 -> 4;
         default -> 0;
      };
   }

   public boolean feedWhenHurt() {
      return this.feedMode == 1;
   }

   public RestockConfig withFeedMode(int var1) {
      return new RestockConfig(
         this.items,
         this.fluids,
         this.energy,
         this.quests,
         this.repair,
         this.magnet,
         this.magnetBlacklist,
         this.magnetFilter,
         this.feed,
         this.feedBlacklist,
         this.feedFilter,
         Math.floorMod(var1, FEED_MODES.length)
      );
   }

   public RestockConfig withMagnet(boolean var1, boolean var2, List<String> var3) {
      return new RestockConfig(
         this.items,
         this.fluids,
         this.energy,
         this.quests,
         this.repair,
         var1,
         var2,
         List.copyOf(var3),
         this.feed,
         this.feedBlacklist,
         this.feedFilter,
         this.feedMode
      );
   }

   public RestockConfig withFeed(boolean var1, boolean var2, List<String> var3) {
      return new RestockConfig(
         this.items,
         this.fluids,
         this.energy,
         this.quests,
         this.repair,
         this.magnet,
         this.magnetBlacklist,
         this.magnetFilter,
         var1,
         var2,
         List.copyOf(var3),
         this.feedMode
      );
   }

   public boolean restocks() {
      if (!this.fluids && !this.energy && !this.quests && !this.repair && !this.feed) {
         for (RestockConfig.Entry var2 : this.items) {
            if (var2.key() != null && var2.want() > 0) {
               return true;
            }
         }

         return false;
      } else {
         return true;
      }
   }

   public boolean active() {
      if (!this.fluids && !this.energy && !this.quests && !this.repair && !this.magnet && !this.magnetBlacklist && this.magnetFilter.isEmpty()) {
         if (!this.feed && !this.feedBlacklist && this.feedFilter.isEmpty() && this.feedMode == 0) {
            for (RestockConfig.Entry var2 : this.items) {
               if (var2.key() != null && var2.want() > 0) {
                  return true;
               }
            }

            return false;
         } else {
            return true;
         }
      } else {
         return true;
      }
   }

   public static RestockConfig of(ItemStack var0) {
      if (var0 != null && !var0.isEmpty()) {
         CompoundTag var1 = ((CustomData)var0.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).copyTag();
         if (!var1.contains("scc_restock")) {
            return EMPTY;
         }

         CompoundTag var2 = var1.getCompound("scc_restock");
         ArrayList var3 = new ArrayList(9);

         for (String var7 : var2.getString("r").split("\n")) {
            if (!var7.isBlank()) {
               int var8 = var7.lastIndexOf(32);
               if (var8 > 0) {
                  StackKey var9 = LegacyCalculators.remap(StackKey.decode(var7.substring(0, var8)), "restock setting");
                  if (var9 != null) {
                     int var10;
                     try {
                        var10 = Integer.parseInt(var7.substring(var8 + 1));
                     } catch (NumberFormatException var12) {
                        continue;
                     }

                     if (var10 > 0) {
                        var3.add(new RestockConfig.Entry(var9, Math.min(9999, var10)));
                        if (var3.size() >= 9) {
                           break;
                        }
                     }
                  }
               }
            }
         }

         ArrayList var13 = new ArrayList();

         for (String var20 : var2.getString("mf").split("\n")) {
            if (!var20.isBlank() && var13.size() < 9) {
               var13.add(var20);
            }
         }

         ArrayList var15 = new ArrayList();

         for (String var22 : var2.getString("fdf").split("\n")) {
            if (!var22.isBlank() && var15.size() < 9) {
               var15.add(var22);
            }
         }

         return new RestockConfig(
            List.copyOf(var3),
            var2.getBoolean("f"),
            var2.getBoolean("e"),
            var2.getBoolean("q"),
            var2.getBoolean("x"),
            var2.getBoolean("m"),
            var2.getBoolean("mb"),
            List.copyOf(var13),
            var2.getBoolean("fd"),
            var2.getBoolean("fdb"),
            List.copyOf(var15),
            Math.floorMod(var2.getInt("fdm"), FEED_MODES.length)
         );
      } else {
         return EMPTY;
      }
   }

   public void saveTo(ItemStack var1) {
      if (var1 != null && !var1.isEmpty()) {
         CompoundTag var2 = ((CustomData)var1.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).copyTag();
         if (!this.active()) {
            var2.remove("scc_restock");
            var1.set(DataComponents.CUSTOM_DATA, CustomData.of(var2));
         } else {
            CompoundTag var3 = new CompoundTag();
            StringBuilder var4 = new StringBuilder(64);

            for (RestockConfig.Entry var6 : this.items) {
               if (var6.key() != null && var6.want() > 0) {
                  if (var4.length() > 0) {
                     var4.append('\n');
                  }

                  var4.append(var6.key().encode()).append(' ').append(Math.min(9999, var6.want()));
               }
            }

            var3.putString("r", var4.toString());
            if (this.fluids) {
               var3.putBoolean("f", true);
            }

            if (this.energy) {
               var3.putBoolean("e", true);
            }

            if (this.quests) {
               var3.putBoolean("q", true);
            }

            if (this.repair) {
               var3.putBoolean("x", true);
            }

            if (this.magnet) {
               var3.putBoolean("m", true);
            }

            if (this.magnetBlacklist) {
               var3.putBoolean("mb", true);
            }

            if (!this.magnetFilter.isEmpty()) {
               var3.putString("mf", String.join("\n", this.magnetFilter));
            }

            if (this.feed) {
               var3.putBoolean("fd", true);
            }

            if (this.feedBlacklist) {
               var3.putBoolean("fdb", true);
            }

            if (!this.feedFilter.isEmpty()) {
               var3.putString("fdf", String.join("\n", this.feedFilter));
            }

            if (this.feedMode != 0) {
               var3.putInt("fdm", this.feedMode);
            }

            var2.put("scc_restock", var3);
            var1.set(DataComponents.CUSTOM_DATA, CustomData.of(var2));
         }
      }
   }

   public String encode() {
      StringBuilder var1 = new StringBuilder(80);
      var1.append((char)(this.fluids ? '1' : '0'))
         .append((char)(this.energy ? '1' : '0'))
         .append((char)(this.quests ? '1' : '0'))
         .append((char)(this.repair ? '1' : '0'))
         .append((char)(this.magnet ? '1' : '0'))
         .append((char)(this.magnetBlacklist ? '1' : '0'))
         .append((char)(this.feed ? '1' : '0'))
         .append((char)(this.feedBlacklist ? '1' : '0'))
         .append((char)(48 + Math.floorMod(this.feedMode, FEED_MODES.length)));

      for (RestockConfig.Entry var3 : this.items) {
         if (var3.key() != null && var3.want() > 0) {
            var1.append('\n').append(var3.key().encode()).append(' ').append(Math.min(9999, var3.want()));
         }
      }

      for (String var6 : this.magnetFilter) {
         if (var6 != null && !var6.isBlank()) {
            var1.append("\n\u0001").append(var6);
         }
      }

      for (String var7 : this.feedFilter) {
         if (var7 != null && !var7.isBlank()) {
            var1.append("\n\u0002").append(var7);
         }
      }

      return var1.toString();
   }

   public static RestockConfig decode(String var0) {
      if (var0 != null && var0.length() >= 2) {
         String[] var1 = var0.split("\n");
         String first = var1.length == 0 ? "" : var1[0];
         boolean var2 = !first.isEmpty() && first.charAt(0) == '1';
         boolean var3 = first.length() > 1 && first.charAt(1) == '1';
         boolean var4 = first.length() > 2 && first.charAt(2) == '1';
         boolean var5 = first.length() > 3 && first.charAt(3) == '1';
         boolean var6 = first.length() > 4 && first.charAt(4) == '1';
         boolean var7 = first.length() > 5 && first.charAt(5) == '1';
         boolean var8 = first.length() > 6 && first.charAt(6) == '1';
         boolean var9 = first.length() > 7 && first.charAt(7) == '1';
         int var10 = first.length() > 8 ? Math.floorMod(first.charAt(8) - '0', FEED_MODES.length) : 0;
         ArrayList var11 = new ArrayList(9);
         ArrayList var12 = new ArrayList();
         ArrayList var13 = new ArrayList();

         for (int var14 = 1; var14 < var1.length; var14++) {
            if (var1[var14].startsWith("\u0002")) {
               String var15 = var1[var14].substring(1);
               if (var13.size() < 9 && var15.length() <= 200 && (ItemFilter.body(var15).startsWith("i:") || ItemFilter.body(var15).startsWith("t:"))) {
                  var13.add(var15);
               }
            } else if (var1[var14].startsWith("\u0001")) {
               String var19 = var1[var14].substring(1);
               if (var12.size() < 9 && var19.length() <= 200 && (ItemFilter.body(var19).startsWith("i:") || ItemFilter.body(var19).startsWith("t:"))) {
                  var12.add(var19);
               }
            } else if (var11.size() < 9) {
               int var20 = var1[var14].lastIndexOf(32);
               if (var20 > 0) {
                  StackKey var16 = LegacyCalculators.remap(StackKey.decode(var1[var14].substring(0, var20)), "restock setting");
                  if (var16 != null) {
                     try {
                        int var17 = Integer.parseInt(var1[var14].substring(var20 + 1));
                        if (var17 > 0) {
                           var11.add(new RestockConfig.Entry(var16, Math.min(9999, var17)));
                        }
                     } catch (NumberFormatException var18) {
                     }
                  }
               }
            }
         }

         return new RestockConfig(List.copyOf(var11), var2, var3, var4, var5, var6, var7, List.copyOf(var12), var8, var9, List.copyOf(var13), var10);
      } else {
         return EMPTY;
      }
   }

   public record Entry(StackKey key, int want) {
   }
}
