package de.scc.calculator.network;

/**
 * Original Star Quarry tier defaults recovered from the reference bytecode.
 * Server configuration overrides are intentionally applied by the owning
 * block entity once the Fabric config domain is ported.
 */
public record QuarryTierProfile(int maxSide, int maxDepth, int ticksPerOperation,
                                int layers, int columns, int fortune, int harvest,
                                int energyPerBlock, int energyCapacity, int orbitalTicks) {
    public QuarryTierProfile {
        if (maxSide < 1 || maxDepth < 1 || ticksPerOperation < 1 || layers < 1
                || columns < 1 || fortune < 0 || harvest < 0 || energyPerBlock < 0
                || energyCapacity < 0 || orbitalTicks < 1) {
            throw new IllegalArgumentException("Invalid quarry tier profile");
        }
    }

    public static QuarryTierProfile defaults(SccTier tier) {
        if (tier == null) throw new IllegalArgumentException("tier cannot be null");
        return switch (tier) {
            case BASIC -> new QuarryTierProfile(32, 64, 10, 1, 1, 1, 0, 800, 50_000, 120);
            case RED_DWARF -> new QuarryTierProfile(64, 128, 5, 1, 1, 2, 1, 1_000, 100_000, 90);
            case YELLOW_STAR -> new QuarryTierProfile(128, 192, 2, 1, 1, 3, 1, 1_200, 250_000, 60);
            case BLUE_GIANT -> new QuarryTierProfile(256, 256, 1, 1, 1, 3, 2, 1_500, 500_000, 36);
            case NEUTRON_STAR -> new QuarryTierProfile(512, 384, 1, 2, 1, 4, 2, 2_000, 1_000_000, 24);
            case SINGULARITY -> new QuarryTierProfile(1_000, 384, 1, 3, 2, 5, 2, 2_500, 4_000_000, 12);
        };
    }

    public double blocksPerSecond() {
        return 20.0 / ticksPerOperation * layers * columns;
    }

    public long fePerTick(long fePerBlock) {
        return (long) Math.ceil(fePerBlock * blocksPerSecond() / 20.0);
    }
}
