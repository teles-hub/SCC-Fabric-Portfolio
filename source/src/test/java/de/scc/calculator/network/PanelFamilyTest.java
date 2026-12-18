package de.scc.calculator.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.scc.calculator.registry.SccNetworkBlocks;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Headless audit of the wall-panel family: every panel must be registered with
 * an item, expose a six-way FACING, answer every facing with a non-empty shape
 * that is flush with the facing side, and ship a blockstate variant for each
 * facing it can take.
 */
class PanelFamilyTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Map<String, Block> family() {
        Map<String, Block> blocks = new LinkedHashMap<>();
        blocks.put("wall_terminal", SccNetworkBlocks.WALL_TERMINAL.get());
        blocks.put("wall_crafting_terminal", SccNetworkBlocks.WALL_CRAFTING_TERMINAL.get());
        blocks.put("security_terminal", SccNetworkBlocks.SECURITY_TERMINAL.get());
        blocks.put("wall_redstone_emitter", SccNetworkBlocks.WALL_REDSTONE_EMITTER.get());
        blocks.put("storage_connector", SccNetworkBlocks.STORAGE_CONNECTOR.get());
        blocks.put("calculator_monitor", MonitorBlocks.CALCULATOR_MONITOR.get());
        blocks.put("storage_monitor", MonitorBlocks.STORAGE_MONITOR.get());
        blocks.put("crafting_monitor", MonitorBlocks.CRAFTING_MONITOR.get());
        for (SccTier tier : SccTier.values()) {
            String suffix = tier == SccTier.BASIC ? "" : "_" + tier.id();
            blocks.put("wall_processing_calculator" + suffix,
                    ProcessingCalculatorRegistry.WALL_PROCESSING.get(tier).get());
            blocks.put("wall_advanced_processing_calculator" + suffix,
                    ProcessingCalculatorRegistry.WALL_ADVANCED.get(tier).get());
            blocks.put("wall_custom_processing_calculator" + suffix,
                    ProcessingCalculatorRegistry.WALL_CUSTOM.get(tier).get());
            blocks.put("wall_transfer_calculator" + suffix,
                    ProcessingCalculatorRegistry.WALL_TRANSFER.get(tier).get());
        }
        return blocks;
    }

    @Test
    void everyPanelIsRegisteredWithItemAndFacing() {
        for (Map.Entry<String, Block> entry : family().entrySet()) {
            Block block = entry.getValue();
            assertNotNull(block, entry.getKey());
            Item item = block.asItem();
            assertNotNull(item, entry.getKey());
            assertFalse(item == net.minecraft.world.item.Items.AIR, entry.getKey() + " has no item");
            assertFalse(item.getDefaultInstance().isEmpty(), entry.getKey());
            assertNotNull(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item),
                    entry.getKey() + " item is not registered");
            BlockState state = block.defaultBlockState();
            assertTrue(state.hasProperty(BlockStateProperties.FACING),
                    entry.getKey() + " has no six-way FACING");
        }
    }

    @Test
    void everyFacingHasAFlushNonEmptyShape() {
        for (Map.Entry<String, Block> entry : family().entrySet()) {
            Block block = entry.getValue();
            for (Direction facing : Direction.values()) {
                BlockState state = block.defaultBlockState().setValue(BlockStateProperties.FACING, facing);
                AABB box = state.getShape(null, null).bounds();
                String where = entry.getKey() + " facing " + facing;
                assertFalse(box.getSize() <= 0.0D, where + " has an empty shape");
                assertTrue(box.minX >= 0.0D && box.maxX <= 1.0D && box.minY >= 0.0D
                        && box.maxY <= 1.0D && box.minZ >= 0.0D && box.maxZ <= 1.0D,
                        where + " leaves the block volume: " + box);
                switch (facing) {
                    case NORTH -> assertEquals(0.0D, box.minZ, 1.0E-6D, where);
                    case SOUTH -> assertEquals(1.0D, box.maxZ, 1.0E-6D, where);
                    case WEST -> assertEquals(0.0D, box.minX, 1.0E-6D, where);
                    case EAST -> assertEquals(1.0D, box.maxX, 1.0E-6D, where);
                    case UP -> assertEquals(1.0D, box.maxY, 1.0E-6D, where);
                    case DOWN -> assertEquals(0.0D, box.minY, 1.0E-6D, where);
                }
            }
        }
    }

    @Test
    void everyPanelHasABlockstateVariantForEachFacing() {
        for (String id : family().keySet()) {
            JsonObject blockstate = readJson("/assets/scc/blockstates/" + id + ".json");
            assertNotNull(blockstate, id + " has no blockstate");
            JsonObject itemModel = readJson("/assets/scc/models/item/" + id + ".json");
            assertNotNull(itemModel, id + " has no item model");
            if (itemModel.has("parent")) {
                String parent = itemModel.get("parent").getAsString();
                String path = "/assets/" + parent.replace(':', '/')
                        .replace("/block/", "/models/block/").replace("/item/", "/models/item/") + ".json";
                assertNotNull(readJson(path), id + " item model references missing parent " + parent);
            }
            if (blockstate.has("multipart")) {
                for (Direction facing : Direction.values()) {
                    String wanted = facing.getSerializedName();
                    boolean found = false;
                    for (JsonElement element : blockstate.getAsJsonArray("multipart")) {
                        JsonObject when = element.getAsJsonObject().getAsJsonObject("when");
                        if (when == null || !when.has("facing")) continue;
                        if (!wanted.equals(when.get("facing").getAsString())) continue;
                        found = true;
                        JsonObject apply = element.getAsJsonObject().getAsJsonObject("apply");
                        String model = apply.get("model").getAsString();
                        String path = "/assets/" + model.replace(':', '/').replace("/block/", "/models/block/")
                                .replace("/item/", "/models/item/") + ".json";
                        assertNotNull(readJson(path), id + " references missing model " + model);
                    }
                    assertTrue(found, id + " has no blockstate variant for facing " + facing);
                }
            } else if (blockstate.has("variants")) {
                for (String variant : blockstate.getAsJsonObject("variants").keySet()) {
                    assertTrue(variant.contains("facing="), id + " variant without facing: " + variant);
                }
            } else {
                fail(id + " blockstate is neither multipart nor variants");
            }
        }
    }

    @Test
    void screensCarryTheFlippedPropertyAndOthersDoNot() {
        for (Block monitor : new Block[]{MonitorBlocks.CALCULATOR_MONITOR.get(),
                MonitorBlocks.STORAGE_MONITOR.get(), MonitorBlocks.CRAFTING_MONITOR.get()}) {
            assertTrue(monitor.defaultBlockState().hasProperty(SccPanelProps.FLIPPED));
        }
        for (Block block : new Block[]{SccNetworkBlocks.WALL_TERMINAL.get(),
                SccNetworkBlocks.WALL_CRAFTING_TERMINAL.get(),
                SccNetworkBlocks.SECURITY_TERMINAL.get(),
                SccNetworkBlocks.STORAGE_CONNECTOR.get(),
                ProcessingCalculatorRegistry.WALL_PROCESSING.get(SccTier.BASIC).get(),
                ProcessingCalculatorRegistry.WALL_TRANSFER.get(SccTier.BASIC).get()}) {
            assertTrue(block.defaultBlockState().hasProperty(SccPanelProps.NECK),
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block) + " has no NECK property");
        }
        for (Block block : new Block[]{SccNetworkBlocks.STORAGE_CONNECTOR.get(),
                ProcessingCalculatorRegistry.WALL_PROCESSING.get(SccTier.BASIC).get(),
                ProcessingCalculatorRegistry.WALL_TRANSFER.get(SccTier.BASIC).get()}) {
            assertFalse(block.defaultBlockState().hasProperty(SccPanelProps.FLIPPED),
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block) + " must not carry FLIPPED");
        }
    }

    @Test
    void everyPanelCarriesTheSixCableArmsAndACoverProperty() {
        for (Map.Entry<String, Block> entry : family().entrySet()) {
            BlockState state = entry.getValue().defaultBlockState();
            for (Direction direction : Direction.values()) {
                assertTrue(state.hasProperty(SccCableBlock.propertyFor(direction)),
                        entry.getKey() + " has no cable arm " + direction);
            }
            assertTrue(state.hasProperty(SccFacadeShell.COVERED), entry.getKey() + " has no COVERED property");
        }
    }

    @Test
    void defaultPanelStateHasNoArmsNoCoverAndNoNeck() {
        for (Map.Entry<String, Block> entry : family().entrySet()) {
            BlockState state = entry.getValue().defaultBlockState();
            for (Direction direction : Direction.values()) {
                assertFalse(state.getValue(SccCableBlock.propertyFor(direction)),
                        entry.getKey() + " arm " + direction);
            }
            assertFalse(state.getValue(SccFacadeShell.COVERED), entry.getKey() + " covered");
            assertFalse(state.getValue(SccPanelProps.NECK), entry.getKey() + " neck");
        }
    }

    @Test
    void wallPanelShapeAlwaysIncludesTheNeck() {
        for (Block block : new Block[]{SccNetworkBlocks.WALL_TERMINAL.get(),
                SccNetworkBlocks.WALL_CRAFTING_TERMINAL.get(),
                SccNetworkBlocks.SECURITY_TERMINAL.get()}) {
            for (Direction facing : Direction.values()) {
                BlockState state = block.defaultBlockState()
                        .setValue(BlockStateProperties.FACING, facing);
                assertEquals(SccWallPanel.shape(state.setValue(SccPanelProps.NECK, true)),
                        SccWallPanel.shape(state.setValue(SccPanelProps.NECK, false)),
                        block + " facing " + facing);
            }
        }
    }

    @Test
    void anActiveCableArmFillsTheGapToTheNeighbour() {
        for (Block block : new Block[]{MonitorBlocks.CALCULATOR_MONITOR.get(),
                SccNetworkBlocks.WALL_TERMINAL.get(), SccNetworkBlocks.STORAGE_CONNECTOR.get()}) {
            BlockState state = block.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.NORTH);
            VoxelShape without = state.getShape(null, null);
            VoxelShape with = state.setValue(SccCableBlock.propertyFor(Direction.UP), true)
                    .getShape(null, null);
            assertFalse(contains(without, 0.5D, 0.75D, 0.5D), block + " has a stray UP arm");
            assertTrue(contains(with, 0.5D, 0.75D, 0.5D), block + " UP arm is too short");
        }
    }

    @Test
    void aCoveredPanelIsAFullBlock() {
        for (Block block : new Block[]{MonitorBlocks.CALCULATOR_MONITOR.get(),
                SccNetworkBlocks.WALL_TERMINAL.get(), SccNetworkBlocks.STORAGE_CONNECTOR.get()}) {
            AABB box = block.defaultBlockState().setValue(SccFacadeShell.COVERED, true)
                    .getShape(null, null).bounds();
            assertEquals(0.0D, box.minX, 1.0E-6D, block.toString());
            assertEquals(0.0D, box.minY, 1.0E-6D, block.toString());
            assertEquals(0.0D, box.minZ, 1.0E-6D, block.toString());
            assertEquals(1.0D, box.maxX, 1.0E-6D, block.toString());
            assertEquals(1.0D, box.maxY, 1.0E-6D, block.toString());
            assertEquals(1.0D, box.maxZ, 1.0E-6D, block.toString());
        }
    }

    private static boolean contains(VoxelShape shape, double x, double y, double z) {
        for (AABB box : shape.toAabbs()) {
            if (x >= box.minX && x <= box.maxX && y >= box.minY && y <= box.maxY
                    && z >= box.minZ && z <= box.maxZ) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject readJson(String path) {
        try (InputStream stream = PanelFamilyTest.class.getResourceAsStream(path)) {
            if (stream == null) return null;
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception error) {
            return null;
        }
    }
}
