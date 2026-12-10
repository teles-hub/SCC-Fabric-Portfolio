package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import de.scc.calculator.calc.StackKey;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Surveys and plans a whole-network tier upgrade.
 *
 * <p>Reconstructed from the original {@code NetworkUpgrade} but driven by
 * {@link SccNetworkView} instead of the NeoForge {@code NetworkView.Site}: the
 * port's view exposes every network node, and Cable Bus parts are inspected at
 * their host position.</p>
 */
public final class NetworkUpgrade {
    private NetworkUpgrade() {
    }

    public static Plan survey(SccNetworkView view, SccTier target) {
        EnumMap<SccTier, Integer> steps = new EnumMap<>(SccTier.class);
        int blocks = 0;
        for (BlockEntity entity : parts(view)) {
            SccTier from = tierIfUpgradeable(entity.getBlockState().getBlock(), target);
            if (from == null) continue;
            blocks++;
            for (SccTier tier = from; tier != target; tier = TierUpgrades.next(tier)) {
                steps.merge(tier, 1, Integer::sum);
            }
        }
        return new Plan(target, steps, blocks);
    }

    @Nullable
    public static SccTier tierIfUpgradeable(@Nullable Block block, @Nullable SccTier target) {
        if (block == null || target == null) return null;
        SccTier current = SccTierFamilies.tierOf(block);
        return current != null && current.ordinal() < target.ordinal() ? current : null;
    }

    @Nullable
    public static Site next(SccNetworkView view, SccTier target, java.util.function.Predicate<Site> skip) {
        if (view == null || target == null) return null;
        for (BlockEntity entity : parts(view)) {
            Block block = entity.getBlockState().getBlock();
            SccTier from = tierIfUpgradeable(block, target);
            if (from == null) continue;
            SccTier to = TierUpgrades.next(from);
            if (to == null) continue;
            Block into = SccTierFamilies.sameFamily(block, to);
            Item stone = TierUpgrades.stepStone(from);
            if (into == null || stone == null) continue;
            Direction side = entity instanceof SccHostedNetworkPart hosted ? hosted.sccHostSide() : null;
            Site site = new Site(view.level(), entity.getBlockPos(), from, to, into, stone, side);
            if (!skip.test(site)) return site;
        }
        return null;
    }

    /**
     * Escrow-aware availability of an upgrade stone. The network upgrade job
     * must never consume material that durable escrow operations already
     * reserved for autocrafting.
     *
     * <p>Wiring note: the real extraction happens in
     * {@code SccTerminalBlockEntity.tickUpgrade}, which is outside this
     * change's file scope. Replace its {@code view.count(stoneKey) <= 0L} check
     * with {@code free(view, stoneKey) <= 0L}, and its
     * {@code view.extract(stoneKey, new ItemStack(site.stone()), 1, false)} call
     * with {@code extractStone(view, site, false)}.</p>
     */
    public static long free(SccNetworkView view, StackKey key) {
        return view == null || key == null ? 0L : view.free(key);
    }

    /** Escrow-aware availability for one upgrade site's step stone. */
    public static long free(SccNetworkView view, Site site) {
        StackKey key = stoneKey(site);
        return free(view, key);
    }

    /** Key of a site's step stone, or null when the item is unregistered. */
    @Nullable
    public static StackKey stoneKey(Site site) {
        return site == null || site.stone() == null ? null : StackKey.of(new ItemStack(site.stone()));
    }

    /** Extracts at most the free amount of one key, never touching active escrow stock. */
    public static ItemStack extractFree(SccNetworkView view, StackKey key, ItemStack exemplar,
                                        int amount, boolean simulate) {
        return view == null ? ItemStack.EMPTY
                : view.extractFree(key, exemplar, amount, simulate);
    }

    /** Escrow-aware extraction of the single stone needed by one upgrade step. */
    public static ItemStack extractStone(SccNetworkView view, Site site, boolean simulate) {
        if (view == null || site == null || site.stone() == null) return ItemStack.EMPTY;
        ItemStack exemplar = new ItemStack(site.stone());
        return extractFree(view, StackKey.of(exemplar), exemplar, 1, simulate);
    }

    public static List<Candidate> candidates(SccNetworkView view, SccTier target, Level originLevel, BlockPos originPos) {
        List<Candidate> result = new ArrayList<>();
        if (view == null || target == null) return result;
        for (BlockEntity entity : parts(view)) {
            Block block = entity.getBlockState().getBlock();
            SccTier from = tierIfUpgradeable(block, target);
            if (from == null) continue;
            Direction side = entity instanceof SccHostedNetworkPart hosted ? hosted.sccHostSide() : null;
            double distance = view.level() == originLevel && entity.getBlockPos() != null
                    ? entity.getBlockPos().distSqr(originPos) : Double.MAX_VALUE;
            result.add(new Candidate(key(view.level(), entity.getBlockPos(), side),
                    Group.of(block), from, block, distance));
        }
        return result;
    }

    private static List<BlockEntity> parts(SccNetworkView view) {
        List<BlockEntity> result = new ArrayList<>();
        if (view == null || view.level() == null) return result;
        for (BlockPos pos : view.nodes()) {
            BlockEntity entity = view.level().getBlockEntity(pos);
            if (entity == null) continue;
            result.add(entity);
            if (entity instanceof SccCableBusBlockEntity bus) result.addAll(bus.parts());
        }
        return result;
    }

    public static String key(Level level, BlockPos pos, @Nullable Direction side) {
        return level.dimension().location() + "@" + pos.asLong() + "@" + (side == null ? -1 : side.ordinal());
    }

    public static Map<Group, int[]> counts(List<Candidate> candidates) {
        EnumMap<Group, int[]> result = new EnumMap<>(Group.class);
        for (Candidate candidate : candidates) {
            result.computeIfAbsent(candidate.group(), ignored -> new int[SccTier.values().length])
                    [candidate.from().ordinal()]++;
        }
        return result;
    }

    public static Map<Group, int[]> allot(Map<Group, int[]> counts, List<Group> order,
                                          SccTier target, long[] budget) {
        EnumMap<Group, int[]> result = new EnumMap<>(Group.class);
        for (Group group : order) {
            int[] available = counts.get(group);
            if (available == null) continue;
            int[] chosen = new int[available.length];
            for (int tier = target.ordinal() - 1; tier >= 0; tier--) {
                if (available[tier] <= 0) continue;
                long allowed = available[tier];
                for (int step = tier; step < target.ordinal(); step++) {
                    allowed = Math.min(allowed, budget[step]);
                }
                if (allowed <= 0L) continue;
                for (int step = tier; step < target.ordinal(); step++) budget[step] -= allowed;
                chosen[tier] = (int) allowed;
            }
            result.put(group, chosen);
        }
        return result;
    }

    public static int max(Map<Group, int[]> counts, SccTier target, long[] budget) {
        int[] total = new int[SccTier.values().length];
        for (int[] row : counts.values()) {
            for (int tier = 0; tier < total.length; tier++) total[tier] += row[tier];
        }
        EnumMap<Group, int[]> single = new EnumMap<>(Group.class);
        single.put(Group.OTHER, total);
        return total(allot(single, List.of(Group.OTHER), target, budget.clone()));
    }

    public static int total(Map<Group, int[]> counts) {
        int result = 0;
        for (int[] row : counts.values()) {
            for (int value : row) result += value;
        }
        return result;
    }

    public static List<Group> parseOrder(@Nullable String encoded, Set<Group> off) {
        List<Group> result = new ArrayList<>();
        off.clear();
        if (encoded != null && !encoded.isEmpty()) {
            for (String part : encoded.split(",")) {
                boolean disabled = part.startsWith("-");
                Group group = Group.byId(disabled ? part.substring(1) : part);
                if (group != null && !result.contains(group)) {
                    result.add(group);
                    if (disabled) off.add(group);
                }
            }
        }
        for (Group group : Group.defaults()) if (!result.contains(group)) result.add(group);
        return result;
    }

    public static String writeOrder(List<Group> order, Set<Group> off) {
        StringBuilder result = new StringBuilder();
        for (Group group : order) {
            if (result.length() > 0) result.append(',');
            if (off.contains(group)) result.append('-');
            result.append(group.id());
        }
        return result.toString();
    }

    public static String groupRows(List<Candidate> candidates) {
        Map<Group, int[]> counts = counts(candidates);
        EnumMap<Group, Block> firstBlock = new EnumMap<>(Group.class);
        for (Candidate candidate : candidates) firstBlock.putIfAbsent(candidate.group(), candidate.block());
        StringBuilder result = new StringBuilder();
        for (Map.Entry<Group, int[]> entry : counts.entrySet()) {
            if (result.length() > 0) result.append('\n');
            result.append(entry.getKey().id()).append('\t')
                    .append(BuiltInRegistries.BLOCK.getKey(firstBlock.get(entry.getKey()))).append('\t');
            boolean first = true;
            for (SccTier tier : SccTier.values()) {
                int value = entry.getValue()[tier.ordinal()];
                if (value <= 0) continue;
                if (!first) result.append(';');
                first = false;
                result.append(tier.id()).append('=').append(value);
            }
        }
        return result.toString();
    }

    public static Set<String> choose(List<Candidate> candidates, Map<Group, int[]> allotment) {
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparingDouble(Candidate::distance));
        EnumMap<Group, int[]> remaining = new EnumMap<>(Group.class);
        allotment.forEach((group, row) -> remaining.put(group, row.clone()));
        LinkedHashSet<String> chosen = new LinkedHashSet<>();
        for (Candidate candidate : sorted) {
            int[] row = remaining.get(candidate.group());
            if (row == null || row[candidate.from().ordinal()] <= 0) continue;
            row[candidate.from().ordinal()]--;
            chosen.add(candidate.key());
        }
        return chosen;
    }

    public static List<SccTier> targets() {
        List<SccTier> result = new ArrayList<>();
        for (SccTier tier : SccTier.values()) if (tier != SccTier.BASIC) result.add(tier);
        return result;
    }

    public static ItemStack iconOf(Group group, List<Candidate> candidates) {
        for (Candidate candidate : candidates) {
            if (candidate.group() == group) return new ItemStack(candidate.block());
        }
        return ItemStack.EMPTY;
    }

    public record Candidate(String key, Group group, SccTier from, Block block, double distance) { }

    public enum Group {
        PROCESSING("processing"),
        ADVANCED("advanced"),
        CUSTOM("custom"),
        CRAFTER("crafter"),
        TRANSFER("transfer"),
        BREAKING("breaking"),
        DISTRIBUTOR("distributor"),
        ITEM_STORAGE("item_storage"),
        FLUID_STORAGE("fluid_storage"),
        OTHER_STORAGE("other_storage"),
        OTHER("other");

        private final String id;

        Group(String id) { this.id = id; }

        public String id() { return id; }

        @Nullable
        public static Group byId(String id) {
            if (id == null) return null;
            for (Group group : values()) if (group.id.equals(id)) return group;
            return null;
        }

        public static Group of(Block block) {
            if (block instanceof SccStorageBlock storage) {
                return switch (storage.kind()) {
                    case ITEM -> ITEM_STORAGE;
                    case FLUID -> FLUID_STORAGE;
                    default -> OTHER_STORAGE;
                };
            }
            String family = SccTierFamilies.familyOf(block);
            if (family != null && family.startsWith("processing:")) {
                String kind = family.substring("processing:".length());
                if (kind.contains("advanced")) return ADVANCED;
                if (kind.contains("custom")) return CUSTOM;
                if (kind.contains("transfer")) return TRANSFER;
                return PROCESSING;
            }
            if ("calculation_crafter".equals(family)) return CRAFTER;
            if ("stellar_distributor".equals(family)) return DISTRIBUTOR;
            return OTHER;
        }

        public static List<Group> defaults() {
            return List.of(values());
        }
    }

    public record Plan(SccTier target, Map<SccTier, Integer> steps, int blocks) {
        public boolean empty() { return blocks == 0; }

        public int stones() {
            int result = 0;
            for (int value : steps.values()) result += value;
            return result;
        }
    }

    public record Site(Level level, BlockPos pos, SccTier from, SccTier to,
                       Block into, Item stone, @Nullable Direction side) { }
}
