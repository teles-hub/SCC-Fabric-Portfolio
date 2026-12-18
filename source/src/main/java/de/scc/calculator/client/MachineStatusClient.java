package de.scc.calculator.client;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.compat.custommachinery.CmMachines;
import de.scc.calculator.network.payload.MachineStatusPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Client cache of the machine overview, ported from SCC 1.7.1.
 *
 * <p>Polls one calculator or the terminal machine list at the original
 * intervals and parses the compact {@code m}/{@code h} lines sent by
 * {@code MachineOverview}. The NeoForge send call became
 * {@link SccBigClient#toServer}, which keeps the original big-payload split.</p>
 */
public final class MachineStatusClient {
   private static final long ONE_MS = 500L;
   private static final long LIST_MS = 1000L;
   @Nullable
   private static BlockPos onePos;
   private static int oneSide;
   private static int oneHash;
   private static long oneAsked;
   @Nullable
   private static Entry one;
   @Nullable
   private static BlockPos listPos;
   private static int listHash;
   private static long listAsked;
   private static boolean listAnswered;
   private static boolean listOnline = true;
   private static boolean listTruncated;
   private static final List<Entry> LIST = new ArrayList<>();

   private MachineStatusClient() {
   }

   public static void pollOne(BlockPos pos, int side) {
      long now = Util.getMillis();
      if (!pos.equals(onePos) || side != oneSide) {
         onePos = pos.immutable();
         oneSide = side;
         oneHash = 0;
         one = null;
         oneAsked = 0L;
      }

      if (now - oneAsked >= ONE_MS) {
         oneAsked = now;
         SccBigClient.toServer(MachineStatusPayload.ask(pos, side, MachineStatusPayload.MODE_ONE, oneHash));
      }
   }

   @Nullable
   public static Entry one(BlockPos pos, int side) {
      return pos.equals(onePos) && side == oneSide ? one : null;
   }

   public static void pollList(BlockPos pos, boolean force) {
      long now = Util.getMillis();
      if (!pos.equals(listPos)) {
         listPos = pos.immutable();
         listHash = 0;
         listAnswered = false;
         LIST.clear();
         listAsked = 0L;
      }

      if (force || now - listAsked >= LIST_MS) {
         listAsked = now;
         SccBigClient.toServer(MachineStatusPayload.ask(pos, -1, MachineStatusPayload.MODE_LIST, force ? 0 : listHash));
      }
   }

   public static List<Entry> list() {
      return LIST;
   }

   /** Hash of the last answered list; changes whenever the server data changed. */
   public static int revision() {
      return listHash;
   }

   public static boolean listAnswered() {
      return listAnswered;
   }

   public static boolean listOnline() {
      return listOnline;
   }

   public static boolean listTruncated() {
      return listTruncated;
   }

   public static void receive(MachineStatusPayload payload) {
      if (payload.mode() == MachineStatusPayload.MODE_ONE) {
         if (payload.pos().equals(onePos) && payload.side() == oneSide) {
            oneHash = payload.hash();
            one = parse(payload.data());
         }
      } else if (payload.pos().equals(listPos)) {
         listHash = payload.hash();
         listAnswered = true;
         LIST.clear();

         for (String line : payload.data().split("\n")) {
            if (line.startsWith("h\u001e")) {
               String[] fields = line.split(String.valueOf('\u001e'), -1);
               listOnline = fields.length < 2 || !"0".equals(fields[1]);
               listTruncated = fields.length > 2 && "1".equals(fields[2]);
            } else {
               Entry entry = parse(line);
               if (entry != null) {
                  LIST.add(entry);
               }
            }
         }
      }
   }

   @Nullable
   static Entry parse(String line) {
      if (line != null && line.startsWith("m\u001e")) {
         String[] fields = line.split(String.valueOf('\u001e'), -1);
         if (fields.length < 17) {
            return null;
         }

         try {
            BlockPos pc = new BlockPos(Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
                    Integer.parseInt(fields[4]));
            BlockPos machine = new BlockPos(Integer.parseInt(fields[5]), Integer.parseInt(fields[6]),
                    Integer.parseInt(fields[7]));
            List<String> args = fields[13].isEmpty()
                    ? List.of() : List.of(fields[13].split(String.valueOf('\u001f'), -1));
            long job = Long.parseLong(fields[14]);
            StackKey jobItem = fields[15].isEmpty() ? null : StackKey.decode(fields[15]);
            return new Entry(fields[1], pc, machine, fields[8], fields[9], fields[10],
                    Integer.parseInt(fields[11]), fields[12], args, job, jobItem, Long.parseLong(fields[16]));
         } catch (RuntimeException invalid) {
            return null;
         }
      } else {
         return null;
      }
   }

   public static Component text(Entry entry) {
      Object[] args = new Object[entry.args().size()];

      for (int index = 0; index < args.length; index++) {
         args[index] = arg(entry.args().get(index));
      }

      return Component.translatable("scc.machine.status." + entry.key(), args);
   }

   private static Object arg(String value) {
      if (value.isEmpty()) {
         return "";
      }

      char kind = value.charAt(0);
      if (kind == 1) {
         StackKey key = StackKey.decode(value.substring(1));
         return key == null ? value.substring(1) : key.display().getHoverName().getString();
      } else if (kind == 2) {
         String id = value.substring(1);
         ResourceLocation location = ResourceLocation.tryParse(id);
         return location != null && BuiltInRegistries.BLOCK.containsKey(location)
                 ? BuiltInRegistries.BLOCK.get(location).getName().getString()
                 : Component.translatable("scc.machine.status.themachine").getString();
      } else {
         return value;
      }
   }

   @Nullable
   public static Component held(Entry entry) {
      return entry.job() != 0L && entry.jobItem() != null
              ? Component.translatable("scc.machine.status.held",
                      SccGui.num(entry.jobCount()), entry.jobItem().display().getHoverName())
              : null;
   }

   public static ItemStack icon(Entry entry) {
      if ("custommachinery:custom_machine_block".equals(entry.icon())) {
         ItemStack stack = CmMachines.stackOf(entry.machineName());
         if (!stack.isEmpty()) {
            return stack;
         }
      }

      ResourceLocation id = ResourceLocation.tryParse(entry.icon());
      if (id == null) {
         return ItemStack.EMPTY;
      }

      Item item = BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.get(id) : Items.AIR;
      if (item == Items.AIR && BuiltInRegistries.BLOCK.containsKey(id)) {
         item = BuiltInRegistries.BLOCK.get(id).asItem();
      }

      return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
   }

   public static String name(Entry entry) {
      ItemStack icon = icon(entry);
      if (!icon.isEmpty()) {
         return icon.getHoverName().getString();
      }

      String machine = entry.machineName();
      int colon = machine.indexOf(58);
      return colon > 0 ? machine.substring(colon + 1) : machine;
   }

   public static int colour(int state) {
      return switch (state) {
         case 0 -> SccGui.MUTED;
         case 1 -> SccGui.GOOD;
         case 2 -> SccGui.WARN;
         default -> SccGui.BAD;
      };
   }

   public record Entry(
           String dim,
           BlockPos pc,
           BlockPos machine,
           String icon,
           String machineName,
           String label,
           int state,
           String key,
           List<String> args,
           long job,
           @Nullable StackKey jobItem,
           long jobCount) {
   }
}
