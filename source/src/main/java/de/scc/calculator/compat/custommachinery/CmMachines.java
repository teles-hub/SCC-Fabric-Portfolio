package de.scc.calculator.compat.custommachinery;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.PlatformUtils;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

public final class CmMachines {
   public static final String MODID = "custommachinery";
   public static final String BLOCK = "custommachinery:custom_machine_block";
   public static final String ITEM = "custommachinery:custom_machine_item";
   private static final ResourceLocation TILE_TYPE = ResourceLocation.fromNamespaceAndPath("custommachinery", "custom_machine_tile");
   private static volatile Boolean loaded;
   private static volatile boolean coresBroken;
   private static volatile boolean failed;
   private static volatile boolean prepared;
   private static Class<?> tileClass;
   private static Method getMachine;
   private static Method getStatus;
   private static Method getProcessor;
   private static Method getRecipeIds;
   private static Method getName;
   private static Method getId;
   private static Method isDummy;
   private static Method getProcessorTemplate;
   private static Method makeMachineItem;
   private static Map<?, ?> machines;

   private CmMachines() {
   }

   public static boolean loaded() {
      Boolean var0 = loaded;
      if (var0 != null) {
         return var0;
      }

      boolean var1;
      try {
         var1 = PlatformUtils.isModLoaded("custommachinery");
      } catch (Throwable var3) {
         var1 = false;
      }

      loaded = var1;
      return var1;
   }

   public static String catalystId(String var0) {
      return "custommachinery:custom_machine_item".equals(var0) ? "custommachinery:custom_machine_block" : var0;
   }

   public static boolean notAnIngredient(@Nullable String var0) {
      if (var0 == null) {
         return false;
      }

      int var1 = var0.indexOf(58);
      if (var1 > 0 && (var0.substring(0, var1).startsWith("custommachinery") || var0.substring(0, var1).startsWith("modular_machinery_reborn"))) {
         try {
            ResourceLocation var2 = ResourceLocation.tryParse(var0);
            if (var2 != null && BuiltInRegistries.FLUID.containsKey(var2)) {
               return false;
            }
         } catch (Throwable var3) {
         }

         return true;
      } else {
         return false;
      }
   }

   public static boolean isMachine(@Nullable BlockEntity var0) {
      if (var0 != null && loaded()) {
         ResourceLocation var1 = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(var0.getType());
         return TILE_TYPE.equals(var1);
      } else {
         return false;
      }
   }

   @Nullable
   public static Set<String> recipeTypesAt(@Nullable Level var0, BlockPos var1) {
      if (var0 != null && var0.isLoaded(var1)) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isMachine(var2)) {
            return null;
         }

         Object var3 = machineOf(var2);
         if (var3 == null) {
            return Set.of();
         }

         try {
            if ((Boolean)isDummy.invoke(var3)) {
               return Set.of();
            }

            Object var4 = getProcessorTemplate.invoke(var3);
            if (var4 != null && var4.getClass().getName().contains("CraftProcessor")) {
               return Set.of();
            }

            LinkedHashSet var5 = new LinkedHashSet();

            for (Object var7 : (List)getRecipeIds.invoke(var3)) {
               var5.add(String.valueOf(var7));
            }

            return var5;
         } catch (Throwable var8) {
            fail(var8);
            return Set.of();
         }
      } else {
         return null;
      }
   }

   @Nullable
   public static Component nameAt(@Nullable Level var0, BlockPos var1) {
      if (var0 != null && var0.isLoaded(var1)) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isMachine(var2)) {
            return null;
         }

         Object var3 = machineOf(var2);
         if (var3 == null) {
            return null;
         }

         try {
            return (Boolean) isDummy.invoke(var3) ? null : (Component)getName.invoke(var3);
         } catch (Throwable var5) {
            fail(var5);
            return null;
         }
      } else {
         return null;
      }
   }

   @Nullable
   public static String idAt(@Nullable Level var0, BlockPos var1) {
      if (var0 != null && var0.isLoaded(var1)) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isMachine(var2)) {
            return null;
         }

         Object var3 = machineOf(var2);
         if (var3 == null) {
            return null;
         }

         try {
            return (Boolean) isDummy.invoke(var3) ? null : String.valueOf(getId.invoke(var3));
         } catch (Throwable var5) {
            fail(var5);
            return null;
         }
      } else {
         return null;
      }
   }

   public static ItemStack stackAt(@Nullable Level var0, BlockPos var1) {
      if (var0 != null && var0.isLoaded(var1)) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (!isMachine(var2)) {
            return ItemStack.EMPTY;
         }

         Object var3 = machineOf(var2);
         if (var3 == null) {
            return ItemStack.EMPTY;
         }

         try {
            return (ItemStack)makeMachineItem.invoke(null, getId.invoke(var3));
         } catch (Throwable var5) {
            fail(var5);
            return ItemStack.EMPTY;
         }
      } else {
         return ItemStack.EMPTY;
      }
   }

   public static ItemStack stackOf(@Nullable String var0) {
      if (var0 != null && loaded() && !failed) {
         ResourceLocation var1 = ResourceLocation.tryParse(var0);
         if (var1 == null) {
            return ItemStack.EMPTY;
         }

         try {
            prepare();
            return !machines.containsKey(var1) ? ItemStack.EMPTY : (ItemStack)makeMachineItem.invoke(null, var1);
         } catch (Throwable var3) {
            fail(var3);
            return ItemStack.EMPTY;
         }
      } else {
         return ItemStack.EMPTY;
      }
   }

   @Nullable
   public static Component machineName(@Nullable String var0) {
      if (var0 != null && loaded() && !failed) {
         ResourceLocation var1 = ResourceLocation.tryParse(var0);
         if (var1 == null) {
            return null;
         }

         try {
            prepare();
            Object var2 = machines.get(var1);
            return var2 == null ? null : (Component)getName.invoke(var2);
         } catch (Throwable var3) {
            fail(var3);
            return null;
         }
      } else {
         return null;
      }
   }

   public static int runningTicksLeft(@Nullable Level var0, BlockPos var1) {
      if (var0 != null && var0.isLoaded(var1)) {
         BlockEntity var2 = var0.getBlockEntity(var1);
         if (isMachine(var2) && !failed) {
            try {
               prepare();
               if (!tileClass.isInstance(var2)) {
                  return -1;
               } else {
                  return getStatus.invoke(var2) instanceof Enum var4 && "RUNNING".equals(var4.name()) ? Math.max(1, ticksLeft(getProcessor.invoke(var2))) : -1;
               }
            } catch (Throwable var5) {
               fail(var5);
               return -1;
            }
         } else {
            return -1;
         }
      } else {
         return -1;
      }
   }

   private static int ticksLeft(@Nullable Object var0) {
      if (var0 != null && !coresBroken) {
         try {
            if (!(var0.getClass().getMethod("getCores").invoke(var0) instanceof List var2)) {
               return 0;
            } else {
               double var3 = 0.0;

               for (Object var6 : var2) {
                  Class var7 = var6.getClass();
                  double var8 = ((Number)var7.getMethod("getRecipeTotalTime").invoke(var6)).doubleValue();
                  double var10 = ((Number)var7.getMethod("getRecipeProgressTime").invoke(var6)).doubleValue();
                  var3 = Math.max(var3, var8 - var10);
               }

               return (int)Math.min(2.147483647E9, Math.ceil(var3));
            }
         } catch (Throwable var12) {
            coresBroken = true;
            return 0;
         }
      } else {
         return 0;
      }
   }

   @Nullable
   private static Object machineOf(BlockEntity var0) {
      if (failed) {
         return null;
      }

      try {
         prepare();
         return !tileClass.isInstance(var0) ? null : getMachine.invoke(var0);
      } catch (Throwable var2) {
         fail(var2);
         return null;
      }
   }

   private static void prepare() throws ReflectiveOperationException {
      if (!prepared) {
         synchronized (CmMachines.class) {
            if (!prepared) {
               ClassLoader var1 = CmMachines.class.getClassLoader();
               tileClass = Class.forName("fr.frinn.custommachinery.api.machine.MachineTile", false, var1);
               getMachine = tileClass.getMethod("getMachine");
               getStatus = tileClass.getMethod("getStatus");
               getProcessor = tileClass.getMethod("getProcessor");
               Class var2 = Class.forName("fr.frinn.custommachinery.api.machine.ICustomMachine", false, var1);
               getRecipeIds = var2.getMethod("getRecipeIds");
               getName = var2.getMethod("getName");
               getId = var2.getMethod("getId");
               isDummy = var2.getMethod("isDummy");
               getProcessorTemplate = var2.getMethod("getProcessorTemplate");
               makeMachineItem = Class.forName("fr.frinn.custommachinery.common.init.CustomMachineItem", false, var1)
                  .getMethod("makeMachineItem", ResourceLocation.class);
               machines = (Map<?, ?>)Class.forName("fr.frinn.custommachinery.CustomMachinery", false, var1).getField("MACHINES").get(null);
               prepared = true;
            }
         }
      }
   }

   private static void fail(Throwable var0) {
      if (!failed) {
         failed = true;
         SccLog.caught("custommachinery", "Custom Machinery - SCC cannot read machines with this version", var0);
      }
   }
}
