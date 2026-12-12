package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccNetworkBlocks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Builds a small test network in the world, exercises it, then restores every
 * touched block. Ported from SCC 1.7.1 {@code network/SccSelfTest}.
 *
 * <p>Fabric adaptations (no behavior change intended):</p>
 * <ul>
 *   <li>{@code SccRegistry.BLOCKS.getEntries()} (NeoForge {@code DeferredHolder})
 *       becomes every block of the mod in {@link BuiltInRegistries#BLOCK}, the
 *       same live-registry approach the port's creative tab already uses.</li>
 *   <li>{@code NetworkView.online()} becomes
 *       {@code offlineReason().isEmpty()}: the port split the original
 *       {@code offline} field into a topology-only {@code online()} and the
 *       power/controller-aware {@code offlineReason()}, and the original test
 *       cared about the power rule.</li>
 *   <li>{@code NetworkView.storages()} (storage connector endpoints) becomes
 *       {@code connectors().size()}: the port keeps
 *       {@link SccStorageBlockEntity storages} and
 *       {@link SccStorageConnectorBlockEntity connectors} in separate lists.</li>
 *   <li>{@code NetworkView.extractFree(StackKey, int, boolean)} becomes
 *       {@code extractFree(StackKey, ItemStack, int, boolean)}: the port's
 *       extraction is keyed by an exemplar stack.</li>
 * </ul>
 */
public final class SccSelfTest {
   private static final int SIZE = 5;

   private SccSelfTest() {
   }

   public static List<SccSelfTest.Line> run(ServerLevel level, BlockPos origin) {
      List<SccSelfTest.Line> lines = new ArrayList<>();
      BlockPos room = findRoom(level, origin);
      if (room == null) {
         lines.add(new SccSelfTest.Line(false, "space", "no free 5x5x5 cube above the player"));
         return lines;
      }

      lines.add(new SccSelfTest.Line(true, "space", "testing at " + room.toShortString()));
      Map<BlockPos, BlockState> saved = new LinkedHashMap<>();

      try {
         testBlocks(level, room, saved, lines);
         testNetwork(level, room, saved, lines);
      } catch (Throwable error) {
         lines.add(new SccSelfTest.Line(false, "crash", String.valueOf(error)));
         SccLog.caught("selftest", "during the run", error);
      } finally {
         restore(level, saved);
      }

      int failed = 0;
      for (SccSelfTest.Line line : lines) {
         if (!line.ok()) failed++;
      }

      int failures = failed;
      lines.add(new SccSelfTest.Line(failures == 0, "total",
              failures == 0 ? lines.size() + " checks, no problems"
                      : failures + " of " + lines.size() + " checks failed"));

      for (SccSelfTest.Line line : lines) {
         SccLog.info("selftest", (line.ok() ? "ok   " : "FAIL ") + line.what()
                 + (line.detail().isEmpty() ? "" : " - " + line.detail()));
      }

      return lines;
   }

   private static void testBlocks(ServerLevel level, BlockPos base, Map<BlockPos, BlockState> saved,
                                  List<SccSelfTest.Line> lines) {
      BlockPos center = base.offset(2, 3, 2);

      for (Direction direction : Direction.values()) {
         put(level, saved, center.relative(direction), Blocks.STONE.defaultBlockState());
      }

      saved.putIfAbsent(center, level.getBlockState(center));
      int placed = 0;
      List<String> problems = new ArrayList<>();

      for (Block block : BuiltInRegistries.BLOCK) {
         ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
         if (!id.getNamespace().equals(SuperCoolCalculator.MOD_ID)) continue;
         BlockState state = block.defaultBlockState();

         try {
            if (!state.canSurvive(level, center)) {
               problems.add(id.getPath() + " (canSurvive says no, walls on all sides)");
               continue;
            }

            level.setBlock(center, state, 3);
            BlockState placedState = level.getBlockState(center);
            if (!placedState.is(block)) {
               problems.add(id.getPath() + " (did not stay placed)");
            } else if (state.hasBlockEntity() && level.getBlockEntity(center) == null) {
               problems.add(id.getPath() + " (no block entity after placing)");
            } else {
               placed++;
            }
         } catch (Throwable error) {
            problems.add(id.getPath() + " (" + error + ")");
         }

         level.setBlock(center, Blocks.AIR.defaultBlockState(), 3);
      }

      lines.add(new SccSelfTest.Line(
              problems.isEmpty(), "blocks",
              problems.isEmpty() ? placed + " blocks placed and removed"
                      : placed + " ok, problems: " + String.join(", ", problems)));
   }

   private static void testNetwork(ServerLevel level, BlockPos base, Map<BlockPos, BlockState> saved,
                                   List<SccSelfTest.Line> lines) {
      BlockPos controllerPos = base.offset(0, 0, 0);
      BlockPos cable1 = base.offset(1, 0, 0);
      BlockPos cable2 = base.offset(2, 0, 0);
      BlockPos connectorPos = base.offset(3, 0, 0);
      BlockPos chestPos = base.offset(4, 0, 0);
      BlockPos terminalPos = base.offset(1, 1, 0);
      put(level, saved, controllerPos, ControllerRegistry.CONTROLLER_BLOCK.get().defaultBlockState());
      put(level, saved, cable1, SccNetworkBlocks.CABLE.get().defaultBlockState());
      put(level, saved, cable2, SccNetworkBlocks.CABLE.get().defaultBlockState());
      put(level, saved, connectorPos,
              SccNetworkBlocks.STORAGE_CONNECTOR.get().defaultBlockState()
                      .setValue(BlockStateProperties.FACING, Direction.EAST));
      put(level, saved, chestPos, Blocks.CHEST.defaultBlockState());
      put(level, saved, terminalPos, SccNetworkBlocks.TERMINAL.get().defaultBlockState());
      if (level.getBlockEntity(controllerPos) instanceof CalculatorControllerBlockEntity controller) {
         SccNetworkCache.invalidate(level);
         SccNetworkView view = controller.network();
         int nodes = view.nodes().size();
         lines.add(new SccSelfTest.Line(nodes == 5, "network.nodes", nodes + " nodes found (5 expected)"));
         // The port's online() only checks topology; offlineReason() is the
         // power/controller-aware check the original online() performed.
         if (!view.offlineReason().isEmpty()) {
            lines.add(new SccSelfTest.Line(true, "network.power",
                    "the rule /scc power is on - storage and orders are not tested"));
         } else {
            // The port separates connector endpoints from storage blocks.
            int storages = view.connectors().size();
            lines.add(new SccSelfTest.Line(storages == 1, "network.storage",
                    storages + " storage connectors online (1 expected)"));
            int terminals = view.terminals().size();
            lines.add(new SccSelfTest.Line(terminals == 1, "network.terminal",
                    terminals + " terminals found (1 expected)"));
            if (storages != 1) {
               lines.add(new SccSelfTest.Line(false, "network.insert",
                       "skipped - the test network is not on its own"));
            } else {
               ItemStack stack = new ItemStack(Items.COBBLESTONE, 7);
               ItemStack leftover = view.insert(stack.copy(), false);
               lines.add(new SccSelfTest.Line(leftover.isEmpty(), "network.insert",
                       leftover.isEmpty() ? "7 cobblestone stored" : leftover.getCount() + " of 7 did not fit"));
               StackKey key = StackKey.of(stack);
               long counted = key == null ? -1L : view.count(key);
               lines.add(new SccSelfTest.Line(counted == 7 - leftover.getCount(), "network.count",
                       counted + " counted in stock (" + (7 - leftover.getCount()) + " expected)"));
               ItemStack taken = key == null ? ItemStack.EMPTY
                       : view.extractFree(key, stack, 7, false);
               lines.add(new SccSelfTest.Line(taken.getCount() == 7 - leftover.getCount(),
                       "network.extract", taken.getCount() + " taken back out"));
            }
         }
      } else {
         lines.add(new SccSelfTest.Line(false, "network", "the controller has no block entity"));
      }
   }

   private static void put(ServerLevel level, Map<BlockPos, BlockState> saved, BlockPos pos, BlockState state) {
      saved.putIfAbsent(pos, level.getBlockState(pos));
      level.setBlock(pos, state, 3);
   }

   private static void restore(ServerLevel level, Map<BlockPos, BlockState> saved) {
      List<BlockPos> positions = new ArrayList<>(saved.keySet());

      for (int index = positions.size() - 1; index >= 0; index--) {
         BlockPos pos = positions.get(index);

         try {
            if (level.getBlockEntity(pos) instanceof Container container) {
               container.clearContent();
            }

            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(pos, saved.get(pos), 3);
         } catch (Throwable error) {
            SccLog.caught("selftest", "clearing " + pos, error);
         }
      }
   }

   private static BlockPos findRoom(ServerLevel level, BlockPos origin) {
      for (int y = 3; y < 24; y++) {
         BlockPos candidate = origin.offset(0, y, 0);
         if (candidate.getY() + 5 >= level.getMaxBuildHeight()) {
            break;
         }

         if (clear(level, candidate)) {
            return candidate;
         }
      }

      return null;
   }

   private static boolean clear(ServerLevel level, BlockPos base) {
      for (int y = -1; y <= 5; y++) {
         for (int x = -1; x <= 5; x++) {
            for (int z = -1; z <= 5; z++) {
               BlockPos pos = base.offset(x, y, z);
               if (!level.isLoaded(pos)) {
                  return false;
               }

               if (!level.getBlockState(pos).isAir()) {
                  return false;
               }
            }
         }
      }

      return true;
   }

   public record Line(boolean ok, String what, String detail) {
   }
}
