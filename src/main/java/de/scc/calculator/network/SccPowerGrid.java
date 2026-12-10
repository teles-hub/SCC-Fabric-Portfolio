package de.scc.calculator.network;

import java.lang.StackWalker.Option;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * SCC power-grid catalogue and per-network energy entry points.
 *
 * <p>Ported from SCC 1.6.5 {@code SccPowerGrid}: the group/source catalogue is
 * the single owner of power classification, and every feed or draw is
 * attributed to a source or group and recorded in the lead controller's
 * {@link PowerLedger}. The NeoForge {@code NetworkView} is the port's
 * {@link SccNetworkView}; its energy operations use the Fabric/Team Reborn
 * stores registered for the network.</p>
 */
public final class SccPowerGrid {
    private static final Map<String, Group> GROUPS = new LinkedHashMap<>();
    private static final Map<String, Source> SOURCES = new LinkedHashMap<>();
    public static final String CABLES = "cables";
    public static final String STORAGE = "storage";
    public static final String TERMINALS = "terminals";
    public static final String WIRELESS = "wireless";
    public static final String LOGISTICS = "logistics";
    public static final String OTHER = "other";
    public static final String HARVESTERS = "harvesters";
    public static final String DISTRIBUTOR = "distributor";
    public static final String CHARGING = "charging";
    public static final String EXPORT = "export";
    public static final String FORGE = "forge";
    public static final String ACCELERATORS = "accelerators";
    public static final String MACHINES = "machines";
    public static final String CRAFTERS = "crafters";
    public static final String DEFENSE = "defense";
    public static final String SRC_CONTROLLER = "controller";
    public static final String SRC_TRANSFER = "transfer";
    public static final String SRC_OTHER = "other";
    public static final String SRC_CRADLE = "stellar_cradle";
    public static final String SRC_PHOTONS = "photons";
    private static final StackWalker WALKER = StackWalker.getInstance(Option.RETAIN_CLASS_REFERENCE);

    private SccPowerGrid() { }

    public static synchronized Group group(String id, boolean sheddable, int rank, int colour) {
        return GROUPS.computeIfAbsent(id, key -> new Group(key, sheddable, rank, colour));
    }

    public static synchronized Source source(String id, int colour) {
        return SOURCES.computeIfAbsent(id, key -> new Source(key, colour));
    }

    @Nullable
    public static synchronized Group groupById(String id) {
        return GROUPS.get(id);
    }

    public static synchronized Source sourceById(String id) {
        Source known = SOURCES.get(id);
        if (known != null) return known;
        if (!id.startsWith("transfer@") && !id.startsWith("transfer#")) {
            return new Source(id, -10444704 | id.hashCode() & 2039583);
        }
        int offset = Math.floorMod(id.hashCode(), 7) * 14 - 42;
        int red = Math.max(0, Math.min(255, 155 + offset));
        int green = Math.max(0, Math.min(255, 224 + offset / 2));
        int blue = Math.max(0, Math.min(255, 138 + offset));
        return new Source(id, 0xFF000000 | red << 16 | green << 8 | blue);
    }

    public static synchronized Collection<Group> groups() {
        return Collections.unmodifiableCollection(new ArrayList<>(GROUPS.values()));
    }

    public static synchronized List<String> defaultOrder() {
        List<Group> sheddable = new ArrayList<>();
        for (Group group : GROUPS.values()) {
            if (group.sheddable()) sheddable.add(group);
        }
        sheddable.sort((left, right) -> Integer.compare(left.rank(), right.rank()));
        List<String> order = new ArrayList<>(sheddable.size());
        for (Group group : sheddable) order.add(group.id());
        return order;
    }

    /**
     * Power group of one device.
     *
     * <p>The SCC 1.6.5 branches for {@code JustGooeyCalculatorBlockEntity},
     * {@code JustTransformationCalculatorBlockEntity},
     * {@code SkyHarvesterBlockEntity} and {@code StarForgeBlockEntity} have no
     * class in this port slice; every ported device keeps its original branch.</p>
     */
    public static String groupOf(BlockEntity entity) {
        if (entity instanceof Consumer consumer) return consumer.powerGroup();
        if (entity instanceof SccCableBlockEntity || entity instanceof SccCableBusBlockEntity) return CABLES;
        if (entity instanceof SccStorageConnectorBlockEntity) return STORAGE;
        if (entity instanceof SccWirelessTransmitterBlockEntity
                || entity instanceof SccWirelessReceiverBlockEntity
                || entity instanceof SccNetworkAntennaBlockEntity) return WIRELESS;
        if (entity instanceof SccTerminalBlockEntity
                || entity instanceof CalculatorMonitorBlockEntity
                || entity instanceof SccRedstoneEmitterBlockEntity
                || entity instanceof StorageMonitorBlockEntity
                || entity instanceof CraftingMonitorBlockEntity
                || entity instanceof SecurityTerminalBlockEntity) return TERMINALS;
        if (entity instanceof SccCalculationCrafterBlockEntity) return CRAFTERS;
        if (entity instanceof JobAcceleratorBlockEntity) return ACCELERATORS;
        if (entity instanceof ProcessingCalculatorBlockEntity
                || entity instanceof BreakingCalculatorBlockEntity) return MACHINES;
        if (entity instanceof TransferCalculatorBlockEntity
                || entity instanceof ItemCollectorBlockEntity
                || entity instanceof SccRequesterBlockEntity
                || entity instanceof LogicCalculatorBlockEntity
                || entity instanceof InterfaceBlockEntity
                || entity instanceof ConstructorBlockEntity
                || entity instanceof DestructorBlockEntity) return LOGISTICS;
        if (entity instanceof StellarDistributorBlockEntity) return DISTRIBUTOR;
        String name = entity.getClass().getName();
        if (name.startsWith("de.scc.machinery.")
                || name.startsWith("de.scc.farming.")
                || name.startsWith("de.scc.mobs.")
                || name.startsWith("de.scc.foundry.")) return MACHINES;
        return name.startsWith("de.scc.defense.") ? DEFENSE : OTHER;
    }

    static String groupOfCaller() {
        String caller = WALKER.walk(frames -> frames
                .<String>map(frame -> frame.getDeclaringClass().getName())
                .filter(name -> !name.startsWith(SccNetworkView.class.getName())
                        && !name.startsWith(SccPowerGrid.class.getName())
                        && !name.startsWith("de.scc.calculator.api.SccNetwork"))
                .findFirst()
                .orElse(""));
        if (caller.startsWith("de.scc.machinery.")
                || caller.startsWith("de.scc.farming.")
                || caller.startsWith("de.scc.mobs.")
                || caller.startsWith("de.scc.foundry.")) return MACHINES;
        return caller.startsWith("de.scc.defense.") ? DEFENSE : OTHER;
    }

    public static long feed(@Nullable SccNetworkView view, String source, long amount) {
        if (view == null || amount <= 0L) return 0L;
        long fed = view.giveEnergy(amount, false);
        fed(view, source, fed);
        return fed;
    }

    public static String cleanSourceName(String name) {
        StringBuilder text = new StringBuilder(Math.min(name.length(), 48));
        for (int index = 0; index < name.length() && text.length() < 48; index++) {
            char character = name.charAt(index);
            text.append(character != '=' && character != ';' && character >= ' ' ? character : ' ');
        }
        return text.toString().strip();
    }

    public static void fed(@Nullable SccNetworkView view, String source, long amount) {
        if (amount <= 0L) return;
        PowerLedger ledger = ledger(view);
        if (ledger != null) ledger.fed(source, amount);
    }

    public static boolean powered(@Nullable SccNetworkView view, String group) {
        return view == null || !view.isShed(group);
    }

    public static long draw(@Nullable SccNetworkView view, String group, long amount, boolean simulate) {
        if (view == null || amount <= 0L || !powered(view, group)) return 0L;
        long drawn = view.drawEnergy(amount, simulate);
        if (!simulate) drew(view, group, drawn);
        return drawn;
    }

    public static long drawPower(@Nullable SccNetworkView view, String group, long amount, boolean simulate) {
        if (view == null || amount <= 0L || !powered(view, group)) return 0L;
        long drawn = view.drawPowerRaw(amount, simulate);
        if (!simulate) drew(view, group, drawn);
        return drawn;
    }

    public static void drew(@Nullable SccNetworkView view, String group, long amount) {
        if (amount == 0L) return;
        PowerLedger ledger = ledger(view);
        if (ledger != null) ledger.drew(group, amount);
    }

    public static long giveBack(@Nullable SccNetworkView view, String group, long amount) {
        if (view == null || amount <= 0L) return 0L;
        long given = view.giveEnergy(amount, false);
        drew(view, group, -given);
        return given;
    }

    @Nullable
    private static PowerLedger ledger(@Nullable SccNetworkView view) {
        if (view == null) return null;
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        if (controllers.isEmpty()) return null;
        CalculatorControllerBlockEntity controller = controllers.get(0);
        return controller.isRemoved() ? null : controller.ledger();
    }

    static {
        group(CABLES, false, 0, -11115910);
        group(STORAGE, false, 0, -12269408);
        group(TERMINALS, false, 0, -9460993);
        group(WIRELESS, false, 0, -10499592);
        group(LOGISTICS, false, 0, -3616548);
        group(OTHER, false, 0, -7563610);
        group(HARVESTERS, true, 10, -3118081);
        group(DISTRIBUTOR, true, 20, -30080);
        group(CHARGING, true, 30, -14802);
        group(EXPORT, true, 35, -2056128);
        group(FORGE, true, 40, -38339);
        group(ACCELERATORS, true, 50, -6625537);
        group(MACHINES, true, 60, -2047904);
        group(CRAFTERS, true, 70, -4944641);
        group(DEFENSE, false, 0, -2074006);
        source(SRC_CONTROLLER, -10695830);
        source(SRC_TRANSFER, -6561654);
        source(SRC_OTHER, -8412278);
        source(SRC_CRADLE, -20904);
        source(SRC_PHOTONS, -8054);
    }

    public interface Consumer {
        String powerGroup();
    }

    public record Group(String id, boolean sheddable, int rank, int colour) { }

    public record Source(String id, int colour) { }
}
