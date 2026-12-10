package de.scc.calculator.data;

import de.scc.calculator.network.SccTier;

import java.util.EnumMap;
import java.util.Map;

/**
 * Balance values needed by the non-combat network/calculator tier model.
 *
 * <p>The full original balance loader also contains astronomy, star and gear
 * values. Those systems are intentionally not part of this Fabric core port.
 * This source preserves the tier-value and orbital-quarry contracts used by
 * {@link SccTier} and the Star Quarry.</p>
 */
public final class SccBalance {
    private SccBalance() { }

    public static OrbitalValues orbital() {
        return OrbitalHolder.VALUE;
    }

    /** Lazy so SccTier's own static initialization cannot observe a partial enum. */
    private static final class OrbitalHolder {
        private static final OrbitalValues VALUE = OrbitalValues.defaults();
    }

    public record TierValues(int ticksPerOperation, int parallelJobs, long energyPerTick, int rangeBonus) {
        public static TierValues defaults(SccTier tier) {
            if (tier == null) {
                throw new IllegalArgumentException("tier cannot be null");
            }
            return tier.builtIn();
        }

        public long energyRate() {
            return energyPerTick <= 0L ? 9_007_199_254_740_991L : energyPerTick;
        }
    }

    /**
     * Orbital mining values from {@code data/scc/scc_balance/orbital/ores.json}.
     *
     * <p>The Fabric core does not reload server datapacks for balance domains
     * yet, so these are the shipped 1.6.5 defaults. They are immutable and can
     * be replaced by a datapack loader later without changing callers.
     * Registry keys are strings so this balance class stays independent of the
     * Minecraft classpath (the tier/registry contract tests compile it alone).</p>
     */


    public record OrbitalValues(boolean useWorldgen, int fePerHaul,
                                Map<SccTier, Integer> ticks,
                                Map<SccTier, Double> exponents,
                                Map<String, Double> weights,
                                Map<String, Map<String, Double>> extra) {
        public OrbitalValues {
            if (fePerHaul < 0 || ticks == null || exponents == null || weights == null || extra == null) {
                throw new IllegalArgumentException("Invalid orbital balance values");
            }
            ticks = Map.copyOf(ticks);
            exponents = Map.copyOf(exponents);
            weights = Map.copyOf(weights);
            extra = Map.copyOf(extra);
        }

        public int ticksPerHaul(SccTier tier) {
            return Math.max(1, ticks.getOrDefault(tier, 120));
        }

        public double rarityExponent(SccTier tier) {
            return Math.max(0.01, exponents.getOrDefault(tier, 1.0));
        }

        public static OrbitalValues defaults() {
            Map<SccTier, Integer> ticks = new EnumMap<>(SccTier.class);
            Map<SccTier, Double> exponents = new EnumMap<>(SccTier.class);
            ticks.put(SccTier.BASIC, 120);
            ticks.put(SccTier.RED_DWARF, 90);
            ticks.put(SccTier.YELLOW_STAR, 60);
            ticks.put(SccTier.BLUE_GIANT, 36);
            ticks.put(SccTier.NEUTRON_STAR, 24);
            ticks.put(SccTier.SINGULARITY, 12);
            exponents.put(SccTier.BASIC, 1.0);
            exponents.put(SccTier.RED_DWARF, 0.95);
            exponents.put(SccTier.YELLOW_STAR, 0.9);
            exponents.put(SccTier.BLUE_GIANT, 0.85);
            exponents.put(SccTier.NEUTRON_STAR, 0.8);
            exponents.put(SccTier.SINGULARITY, 0.75);
            return new OrbitalValues(true, 250_000, ticks, exponents, Map.of(), Map.of());
        }
    }
}
