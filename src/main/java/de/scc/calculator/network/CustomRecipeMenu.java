package de.scc.calculator.network;

import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;

/**
 * Custom Processing Calculator recipe menu, ported from SCC 1.7.1
 * {@code de.scc.calculator.network.CustomRecipeMenu}.
 *
 * <p>Preserved: the player inventory slots at {@link #INV_Y}, the menu button
 * protocol ({@link #ACTION_BACK}, {@link #ACTION_OWN_BOOK},
 * {@link #ACTION_ALSO_JEI} and the packed link range from
 * {@link #ACTION_LINK_BASE}), the {@link #linkButton(BlockPos)} /
 * {@code linkOffset} packing (offsets -16..16 on each axis, span 33), the
 * {@code SccParts.at(level, pos, side)} part lookup, the build-right security
 * checks, the notices, the pattern-module gate in {@link #stillValid(Player)}
 * and the inventory quick-move.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>The menu type lives here, as {@link #TYPE}, because this port keeps
 *       shared registry files owned by the integration layer. It is the
 *       original {@code SccRegistry.CUSTOM_RECIPE_MENU} under the id
 *       {@code scc:custom_recipe}; an integration owner must reference it
 *       during mod init and bind the client screen.</li>
 *   <li>{@link OpenData} carries the same opening data the original
 *       {@code IMenuTypeExtension} wrote: {@code writeBlockPos(pos)} plus
 *       {@code writeVarInt(side + 1)} (so {@code -1} means "not hosted on a
 *       cable face"). {@link #open(ServerPlayer, BlockPos, int)} uses
 *       {@link PlatformMenuHelper} instead of NeoForge's
 *       {@code ServerPlayer.openMenu(provider, writer)}.</li>
 *   <li>{@code CustomProcessingCalculatorBlockEntity.toggleLink(BlockPos)}
 *       does not exist in this port: the block entity exposes
 *       {@code cyclePort(target, face)} and {@code ports()}. The private
 *       {@link #toggleLink} helper reproduces the original algorithm exactly
 *       (cycle an existing port four times to remove it, otherwise try the
 *       original face order). The port's extra {@code FUEL} port result is
 *       reported as a link addition.</li>
 *   <li>The back button reopens {@link ProcessingCalculatorMenu}, the port's
 *       {@code ProcessorConfigMenu}. That menu derives the trader flag and the
 *       station kind from the block entity, so the original extra opening data
 *       (custom flag, trader, station kind) is not sent.</li>
 *   <li>The client screen is not created here. {@code CustomRecipeScreen}
 *       currently targets {@link ProcessingCalculatorMenu}; the integration
 *       owner decides whether it is re-bound to this menu or this menu type is
 *       only used for the button actions.</li>
 * </ul>
 */
public class CustomRecipeMenu extends AbstractContainerMenu {
    public static final int INV_Y = 124;
    public static final int ACTION_BACK = 1;
    public static final int ACTION_OWN_BOOK = 2;
    public static final int ACTION_ALSO_JEI = 3;
    public static final int ACTION_LINK_BASE = 1000;
    private static final int LINK_SPAN = 33;
    private static final int LINK_RANGE = 16;
    private static final int LINK_COUNT = LINK_SPAN * LINK_SPAN * LINK_SPAN;

    /** Menu type of this menu, registered as {@code scc:custom_recipe}. */
    public static final SccHolder<ExtendedScreenHandlerType<CustomRecipeMenu, OpenData>> TYPE =
            PlatformRegistry.registerExtendedMenu("custom_recipe", CustomRecipeMenu::new, OpenData.STREAM_CODEC);

    private final BlockPos pos;
    private final int side;

    /**
     * Opening data: the calculator position and the cable face hosting it
     * ({@code -1} when it is a standalone block), matching the original
     * {@code writeBlockPos} / {@code writeVarInt(side + 1)} pair.
     */
    public record OpenData(BlockPos pos, int side) {
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenData> STREAM_CODEC =
                StreamCodec.of(OpenData::encode, OpenData::decode);

        public OpenData {
            if (pos == null) throw new IllegalArgumentException("Missing custom recipe menu position");
            pos = pos.immutable();
        }

        private static void encode(RegistryFriendlyByteBuf buffer, OpenData data) {
            buffer.writeBlockPos(data.pos());
            buffer.writeVarInt(data.side() + 1);
        }

        private static OpenData decode(RegistryFriendlyByteBuf buffer) {
            return new OpenData(buffer.readBlockPos(), buffer.readVarInt() - 1);
        }
    }

    /** Packed link button id for a block offset, or {@code -1} outside -16..16. */
    public static int linkButton(BlockPos offset) {
        return Math.abs(offset.getX()) <= LINK_RANGE && Math.abs(offset.getY()) <= LINK_RANGE
                && Math.abs(offset.getZ()) <= LINK_RANGE
                ? ACTION_LINK_BASE + ((offset.getX() + LINK_RANGE) * LINK_SPAN
                        + offset.getY() + LINK_RANGE) * LINK_SPAN + offset.getZ() + LINK_RANGE
                : -1;
    }

    /** Inverse of {@link #linkButton(BlockPos)}. */
    private static BlockPos linkOffset(int id) {
        int packed = id - ACTION_LINK_BASE;
        int z = packed % LINK_SPAN - LINK_RANGE;
        packed /= LINK_SPAN;
        int y = packed % LINK_SPAN - LINK_RANGE;
        int x = packed / LINK_SPAN - LINK_RANGE;
        return new BlockPos(x, y, z);
    }

    public CustomRecipeMenu(int containerId, Inventory inventory, BlockPos pos) {
        this(containerId, inventory, pos, -1);
    }

    public CustomRecipeMenu(int containerId, Inventory inventory, BlockPos pos, int side) {
        this(containerId, inventory, new OpenData(pos, side));
    }

    public CustomRecipeMenu(int containerId, Inventory inventory, OpenData data) {
        super(TYPE.get(), containerId);
        this.pos = data.pos();
        this.side = data.side();
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, INV_Y + 58));
        }
    }

    public BlockPos pos() {
        return pos;
    }

    public int side() {
        return side;
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        open(player, pos, -1);
    }

    public static void open(ServerPlayer player, BlockPos pos, int side) {
        PlatformMenuHelper.openExtendedMenu(player,
                new SimpleMenuProvider(
                        (containerId, inventory, user) ->
                                new CustomRecipeMenu(containerId, inventory, pos, side),
                        Component.translatable("scc.gui.custom.title")),
                new OpenData(pos, side));
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        Level level = player.level();
        if (level.isClientSide) return true;
        if (!(player instanceof ServerPlayer serverPlayer)) return false;
        BlockEntity part = SccParts.at(level, pos, side);
        if (!(part instanceof CustomProcessingCalculatorBlockEntity custom)) return false;

        if (id == ACTION_OWN_BOOK) {
            if (!SccSecurity.check(serverPlayer, custom.network(), SccSecurity.Right.BUILD)) return true;
            custom.setOwnBook(!custom.ownBook());
            SccNotices.say(serverPlayer, Component.translatable(
                    custom.ownBook() ? "scc.msg.custom.book.own" : "scc.msg.custom.book.shared"));
            return true;
        }
        if (id == ACTION_ALSO_JEI) {
            if (!SccSecurity.check(serverPlayer, custom.network(), SccSecurity.Right.BUILD)) return true;
            custom.setAlsoJei(!custom.alsoJei());
            SccNotices.say(serverPlayer, Component.translatable(
                    custom.alsoJei() ? "scc.msg.custom.jei.on" : "scc.msg.custom.jei.off"));
            return true;
        }
        if (id >= ACTION_LINK_BASE && id < ACTION_LINK_BASE + LINK_COUNT) {
            if (!SccSecurity.check(serverPlayer, custom.network(), SccSecurity.Right.BUILD)) return true;
            BlockPos target = pos.offset(linkOffset(id));
            if (!level.isLoaded(target)) return true;
            MutableComponent name = level.getBlockState(target).getBlock().getName();
            switch (toggleLink(custom, target)) {
                case ADDED, INPUT, OUTPUT, FUEL -> SccNotices.say(serverPlayer, Component.translatable(
                        "scc.msg.custom.link.added", name, custom.ports().size()));
                case REMOVED -> SccNotices.say(serverPlayer, Component.translatable(
                        "scc.msg.custom.link.removed", name, custom.ports().size()));
                case FULL -> SccNotices.say(serverPlayer, Component.translatable("scc.msg.ports.full", 16));
                case RANGE -> SccNotices.say(serverPlayer, Component.translatable("scc.msg.ports.range", 16));
                case OWN -> SccNotices.say(serverPlayer, Component.translatable("scc.msg.ports.own"));
                case NOACCESS -> SccNotices.say(serverPlayer, Component.translatable(
                        "scc.msg.custom.link.noaccess", name));
            }
            return true;
        }
        if (id == ACTION_BACK) {
            SimpleMenuProvider provider = new SimpleMenuProvider(
                    (containerId, inventory, user) ->
                            new ProcessingCalculatorMenu(containerId, inventory, pos),
                    SccLabels.title(level, pos, side, "scc.gui.processor.title"));
            PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
            return true;
        }
        return false;
    }

    /**
     * Original {@code CustomProcessingCalculatorBlockEntity.toggleLink}: the
     * port block entity only exposes {@code cyclePort(target, face)}, so the
     * same algorithm lives here.
     */
    private static AdvancedProcessingCalculatorBlockEntity.PortResult toggleLink(
            AdvancedProcessingCalculatorBlockEntity calculator, BlockPos target) {
        boolean existing = false;
        for (AdvancedProcessingCalculatorBlockEntity.Port port : new ArrayList<>(calculator.ports())) {
            if (!calculator.portPos(port).equals(target)) continue;
            existing = true;
            int cycles = 0;
            while (cycles < 4 && calculator.cyclePort(target, port.face())
                    != AdvancedProcessingCalculatorBlockEntity.PortResult.REMOVED) {
                cycles++;
            }
        }
        if (existing) return AdvancedProcessingCalculatorBlockEntity.PortResult.REMOVED;

        Direction[] order = new Direction[]{
                Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN};
        AdvancedProcessingCalculatorBlockEntity.PortResult result =
                AdvancedProcessingCalculatorBlockEntity.PortResult.NOACCESS;
        for (Direction face : order) {
            result = calculator.cyclePort(target, face);
            if (result != AdvancedProcessingCalculatorBlockEntity.PortResult.NOACCESS) return result;
        }
        return result;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved = index < 27
                ? moveItemStackTo(stack, 27, 36, false)
                : moveItemStackTo(stack, 0, 27, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return SccParts.at(player.level(), pos, side) instanceof CustomProcessingCalculatorBlockEntity custom
                && custom.patternModule()
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
