package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Optional FTB Quests bridge used by the restock ticker, ported from SCC 1.6.5.
 *
 * <p>Everything goes through reflection so SCC loads without FTB Quests. The
 * only platform change is {@code ModList} to {@link FabricLoader}; network stock
 * comes from the port's {@link SccNetworkView#stockLookup(long, int)}.</p>
 */
public final class FtbQuestsCompat {
   private static final int TASKS_PER_PASS = 2000;
   private static final int VARIANTS_PER_TASK = 256;
   private static boolean checked;
   private static boolean available;
   private static boolean disabled;
   private static Field serverFileInstance;
   private static Method fileWithPlayerContext;
   private static Method fileGetSubmitTasks;
   private static Method fileGetOrCreateTeamData;
   private static Method dataIsLocked;
   private static Method dataCanStartTasks;
   private static Method dataIsCompleted;
   private static Method dataGetProgress;
   private static Method dataSetProgress;
   private static Method taskGetQuest;
   private static Method taskGetMaxProgress;
   private static Method questSequential;
   private static Method questTasks;
   private static Class<?> itemTaskClass;
   private static Method itemTaskTest;
   private static Method itemTaskStack;
   private static Method itemTaskVariants;
   private static Method itemTaskScreenOnly;
   private static Method itemTaskOnlyCrafting;
   private static final Set<UUID> TOLD = ConcurrentHashMap.newKeySet();
   private static final Map<UUID, int[]> RUNS = new ConcurrentHashMap<>();
   private static final AtomicInteger TOTAL = new AtomicInteger(Integer.MAX_VALUE);
   private static final Map<Object, List<?>> VARIANTS =
           Collections.synchronizedMap(new WeakHashMap<>());

   private FtbQuestsCompat() {
   }

   public static boolean installed() {
      return FabricLoader.getInstance().isModLoaded("ftbquests");
   }

   private static void init() {
      if (!checked) {
         checked = true;
         if (FabricLoader.getInstance().isModLoaded("ftbquests")) {
            try {
               Class<?> file = Class.forName("dev.ftb.mods.ftbquests.quest.ServerQuestFile");
               Class<?> base = Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile");
               Class<?> teamData = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData");
               Class<?> quest = Class.forName("dev.ftb.mods.ftbquests.quest.Quest");
               Class<?> questObject = Class.forName("dev.ftb.mods.ftbquests.quest.QuestObject");
               Class<?> task = Class.forName("dev.ftb.mods.ftbquests.quest.task.Task");
               itemTaskClass = Class.forName("dev.ftb.mods.ftbquests.quest.task.ItemTask");
               serverFileInstance = file.getField("INSTANCE");
               fileWithPlayerContext = file.getMethod("withPlayerContext", ServerPlayer.class, Runnable.class);
               fileGetSubmitTasks = base.getMethod("getSubmitTasks");
               fileGetOrCreateTeamData = base.getMethod("getOrCreateTeamData", Entity.class);
               dataIsLocked = teamData.getMethod("isLocked");
               dataCanStartTasks = teamData.getMethod("canStartTasks", quest);
               dataIsCompleted = teamData.getMethod("isCompleted", questObject);
               dataGetProgress = teamData.getMethod("getProgress", task);
               dataSetProgress = teamData.getMethod("setProgress", task, long.class);
               taskGetQuest = task.getMethod("getQuest");
               taskGetMaxProgress = task.getMethod("getMaxProgress");
               questSequential = quest.getMethod("getRequireSequentialTasks");
               questTasks = quest.getMethod("getTasksAsList");
               itemTaskTest = itemTaskClass.getMethod("test", ItemStack.class);
               itemTaskStack = itemTaskClass.getMethod("getItemStack");
               itemTaskVariants = itemTaskClass.getMethod("getValidDisplayItems");
               itemTaskScreenOnly = itemTaskClass.getMethod("isTaskScreenOnly");
               itemTaskOnlyCrafting = itemTaskClass.getMethod("isOnlyFromCrafting");
               available = true;
            } catch (Throwable error) {
               available = false;
               SccLog.warn("quests", "FTB Quests is there but looks different than expected - network detection stays off: " + error);
            }
         }
      }
   }

   public static void scan(ServerPlayer player, SccNetworkView network, long gameTime, int every) {
      init();
      if (!available || disabled) {
         return;
      }

      try {
         Object file = serverFileInstance.get(null);
         if (file == null) {
            return;
         }

         List<?> tasks = (List<?>) fileGetSubmitTasks.invoke(file);
         if (tasks == null || tasks.isEmpty()) {
            return;
         }

         Object data = fileGetOrCreateTeamData.invoke(file, player);
         if (data == null || (Boolean) dataIsLocked.invoke(data)) {
            return;
         }

         int size = tasks.size();
         int start = Math.floorMod(gameTime / every * 2000L, size);
         Stock stock = new Stock(player, network, gameTime);
         Object teamData = data;
         int[] filled = new int[]{0};
         int[] skipped = new int[10];
         fileWithPlayerContext.invoke(file, player, (Runnable) () -> {
            try {
               for (int index = 0; index < TASKS_PER_PASS && index < size; index++) {
                  if (report(teamData, tasks.get((start + index) % size), stock, skipped)) {
                     filled[0]++;
                  }
               }
            } catch (Throwable error) {
               throw new IllegalStateException(error);
            }
         });
         TOTAL.set(size);
         tally(player, Math.min(TASKS_PER_PASS, size), filled[0], skipped);
      } catch (Throwable error) {
         disabled = true;
         SccLog.warn("quests", "FTB Quests cannot be supplied - switched off for this session: " + error);
      }
   }

   private static boolean report(Object data, Object task, Stock stock, int[] skipped) throws Exception {
      if (!itemTaskClass.isInstance(task)) {
         skipped[0]++;
         return false;
      }

      if ((Boolean) itemTaskScreenOnly.invoke(task)) {
         skipped[1]++;
         return false;
      }

      if ((Boolean) itemTaskOnlyCrafting.invoke(task)) {
         skipped[2]++;
         return false;
      }

      long maximum = (Long) taskGetMaxProgress.invoke(task);
      if (maximum <= 0L) {
         skipped[3]++;
         return false;
      }

      long progress = (Long) dataGetProgress.invoke(data, task);
      if (progress >= maximum) {
         skipped[4]++;
         return false;
      }

      if ((Boolean) dataIsCompleted.invoke(data, task)) {
         skipped[5]++;
         return false;
      }

      Object quest = taskGetQuest.invoke(task);
      if (quest == null || !(Boolean) dataCanStartTasks.invoke(data, quest)) {
         skipped[6]++;
         return false;
      }

      if (!inSequence(data, quest, task)) {
         skipped[7]++;
         return false;
      }

      ItemStack wanted = (ItemStack) itemTaskStack.invoke(task);
      if (wanted == null || wanted.isEmpty()) {
         skipped[8]++;
         return false;
      }

      long found = count(task, stock, maximum);
      if (found <= progress) {
         skipped[9]++;
         return false;
      }

      dataSetProgress.invoke(data, task, Math.min(maximum, found));
      return true;
   }

   private static void tally(ServerPlayer player, int looked, int filled, int[] skipped) {
      UUID id = player.getUUID();
      if (TOLD.contains(id)) {
         return;
      }

      int[] run = RUNS.computeIfAbsent(id, ignored -> new int[12]);
      run[0] += looked;
      run[1] += filled;
      for (int index = 0; index < skipped.length && index + 2 < run.length; index++) {
         run[index + 2] = run[index + 2] + skipped[index];
      }

      if (run[0] >= TOTAL.get()) {
         TOLD.add(id);
         RUNS.remove(id);
         player.sendSystemMessage(Component.translatable("scc.msg.quests.first", run[0], run[1])
                 .withStyle(ChatFormatting.GRAY));
         if (run[1] <= 0) {
            SccLog.warn("quests", "summary: " + run[0] + " looked at, " + run[1] + " filled. Bailed out on: no ItemTask="
                    + run[2] + ", task screen only=" + run[3] + ", by crafting only=" + run[4]
                    + ", no maximum=" + run[5] + ", already full=" + run[6] + ", already done=" + run[7]
                    + ", quest not startable=" + run[8] + ", order=" + run[9] + ", no filter=" + run[10]
                    + ", nothing found=" + run[11] + ".");
         }
      }
   }

   private static List<?> variantsOf(Object task) throws Exception {
      List<?> cached = VARIANTS.get(task);
      if (cached != null) {
         return cached;
      }

      List<?> variants = itemTaskVariants.invoke(task) instanceof List<?> list ? List.copyOf(list) : List.of();
      VARIANTS.put(task, variants);
      return variants;
   }

   private static boolean inSequence(Object data, Object quest, Object task) throws Exception {
      if (!(Boolean) questSequential.invoke(quest)) {
         return true;
      }
      if (questTasks.invoke(quest) instanceof List<?> tasks) {
         int index = tasks.indexOf(task);
         return index >= 0 && (index == 0 || (Boolean) dataIsCompleted.invoke(data, tasks.get(index - 1)));
      }
      return true;
   }

   private static long count(Object task, Stock stock, long maximum) throws Exception {
      List<?> variants = variantsOf(task);
      if (variants.isEmpty()) {
         return 0L;
      }

      long total = 0L;
      HashSet<Item> seen = new HashSet<>();
      int checked = 0;
      for (Object variant : variants) {
         if (checked++ >= VARIANTS_PER_TASK) {
            break;
         }

         if (variant instanceof ItemStack stack && !stack.isEmpty() && seen.add(stack.getItem())) {
            for (ItemStack candidate : stock.inventory(stack.getItem())) {
               if ((Boolean) itemTaskTest.invoke(task, candidate)) {
                  total += candidate.getCount();
               }
            }

            for (StackKey candidate : stock.network(stack.getItem())) {
               if ((Boolean) itemTaskTest.invoke(task, candidate.display())) {
                  total += stock.amount(candidate);
               }
            }

            if (total >= maximum) {
               return maximum;
            }
         }
      }

      return total;
   }

   private static final class Stock {
      private final Map<Item, List<ItemStack>> inventory = new HashMap<>();
      private final Map<Item, List<StackKey>> network = new HashMap<>();
      private final Map<StackKey, Long> amounts;

      Stock(ServerPlayer player, SccNetworkView view, long gameTime) {
         for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty()) {
               this.inventory.computeIfAbsent(stack.getItem(), ignored -> new ArrayList<>(2)).add(stack);
            }
         }

         this.amounts = view.stockLookup(gameTime, 0);
         for (StackKey key : this.amounts.keySet()) {
            this.network.computeIfAbsent(key.item(), ignored -> new ArrayList<>(1)).add(key);
         }
      }

      List<ItemStack> inventory(Item item) {
         List<ItemStack> stacks = this.inventory.get(item);
         return stacks == null ? List.of() : stacks;
      }

      List<StackKey> network(Item item) {
         List<StackKey> keys = this.network.get(item);
         return keys == null ? List.of() : keys;
      }

      long amount(StackKey key) {
         Long amount = this.amounts.get(key);
         return amount == null ? 0L : amount;
      }
   }
}
