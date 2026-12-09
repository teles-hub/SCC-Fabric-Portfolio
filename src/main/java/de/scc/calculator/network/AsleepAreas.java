package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Unloaded-area report of a network scan, ported from SCC 1.6.5
 * {@code AsleepAreas}.
 *
 * <p>{@code SccLang} is not part of this slice, so the same keys go through
 * {@link Component#translatable(String, Object...)}. The client
 * {@code AsleepMarker} (particles, chat marks, render event) stays a client
 * task; its text-only tooltip is reproduced by {@link #markerTooltip}.</p>
 */
public final class AsleepAreas {
    public static final int SENT = 16;
    public static final String RECEIVER = "rx";
    public static final String TRANSMITTER = "tx";
    public static final String CABLE = "cable";
    public static final int TIP_SHOWN = 6;

    private AsleepAreas() { }

    public static String encode(List<Spot> spots) {
        if (spots.isEmpty()) return "";
        ArrayList<Spot> sorted = new ArrayList<>(spots);
        sorted.sort(Comparator.comparing(Spot::dim).thenComparingLong(spot -> spot.pos().asLong()));
        StringBuilder result = new StringBuilder().append(spots.size());
        int written = 0;
        for (Spot spot : sorted) {
            if (written++ >= SENT) break;
            result.append('\n')
                    .append(spot.dim()).append(' ')
                    .append(spot.pos().getX()).append(' ')
                    .append(spot.pos().getY()).append(' ')
                    .append(spot.pos().getZ()).append(' ')
                    .append(spot.kind()).append(' ')
                    .append(spot.viaDim()).append(' ')
                    .append(spot.via().getX()).append(' ')
                    .append(spot.via().getY()).append(' ')
                    .append(spot.via().getZ()).append(' ')
                    .append(spot.viaBlock());
        }
        return result.toString();
    }

    public static Parsed decode(@Nullable String encoded) {
        if (encoded == null || encoded.isEmpty()) return Parsed.EMPTY;
        String[] lines = encoded.split("\n");
        int total;
        try {
            total = Integer.parseInt(lines[0].trim());
        } catch (NumberFormatException invalid) {
            return Parsed.EMPTY;
        }
        ArrayList<Spot> spots = new ArrayList<>();
        for (int index = 1; index < lines.length; index++) {
            String[] fields = lines[index].split(" ");
            if (fields.length < 10) continue;
            try {
                spots.add(new Spot(fields[0],
                        new BlockPos(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
                                Integer.parseInt(fields[3])),
                        fields[4], fields[5],
                        new BlockPos(Integer.parseInt(fields[6]), Integer.parseInt(fields[7]),
                                Integer.parseInt(fields[8])),
                        fields[9]));
            } catch (NumberFormatException ignored) {
                // A malformed row only loses that row, like the original.
            }
        }
        return new Parsed(Math.max(total, spots.size()), spots);
    }

    public static Lines lines(Spot spot, @Nullable String viewerDim, double viewerX, double viewerZ) {
        String kind = switch (spot.kind()) {
            case RECEIVER -> blockName("scc:wireless_receiver");
            case TRANSMITTER -> blockName("scc:wireless_transmitter");
            default -> tr("scc.asleep.kind.cable");
        };
        String where = tr("scc.asleep.where", kind, dimName(spot.dim()), at(spot.pos()),
                spot.pos().getX() >> 4, spot.pos().getZ() >> 4);
        String distance = null;
        if (viewerDim != null) {
            if (!viewerDim.equals(spot.dim())) {
                distance = tr("scc.asleep.otherdim", dimName(spot.dim()));
            } else {
                double dx = spot.pos().getX() + 0.5 - viewerX;
                double dz = spot.pos().getZ() + 0.5 - viewerZ;
                int blocks = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                distance = blocks < 8 ? tr("scc.asleep.here")
                        : tr("scc.asleep.distance", blocks, tr("scc.compass." + compass(dx, dz)));
            }
        }
        String via = at(spot.via()) + (spot.viaDim().equals(spot.dim()) ? "" : " (" + dimName(spot.viaDim()) + ")");
        String viaLine = tr("scc.asleep.via", blockName(spot.viaBlock()), via);
        return new Lines(where, distance, viaLine);
    }

    /** Text-only part of the original client AsleepMarker.tooltip. */
    public static List<Component> markerTooltip(Parsed parsed, boolean clickable, @Nullable Player viewer) {
        ArrayList<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.translatable("scc.gui.terminal.asleep", parsed.total()).withStyle(ChatFormatting.GOLD));
        String viewerDim = viewer == null ? null : viewer.level().dimension().location().toString();
        double viewerX = viewer == null ? 0.0 : viewer.getX();
        double viewerZ = viewer == null ? 0.0 : viewer.getZ();
        int shown = 0;
        for (Spot spot : parsed.spots()) {
            if (shown++ >= TIP_SHOWN) break;
            Lines lines = lines(spot, viewerDim, viewerX, viewerZ);
            tooltip.add(Component.literal(lines.where()).withStyle(ChatFormatting.WHITE));
            if (lines.distance() != null) {
                tooltip.add(Component.literal("  " + lines.distance()).withStyle(ChatFormatting.YELLOW));
            }
            tooltip.add(Component.literal("  " + lines.via()).withStyle(ChatFormatting.GRAY));
        }
        if (parsed.total() > Math.min(TIP_SHOWN, parsed.spots().size())) {
            tooltip.add(Component.translatable("scc.asleep.more",
                    parsed.total() - Math.min(TIP_SHOWN, parsed.spots().size())).withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.empty());
        tooltip.add(Component.translatable("scc.asleep.hint").withStyle(ChatFormatting.GRAY));
        if (clickable) tooltip.add(Component.translatable("scc.asleep.click").withStyle(ChatFormatting.AQUA));
        return tooltip;
    }

    public static String compass(double dx, double dz) {
        double degrees = Math.toDegrees(Math.atan2(dx, -dz));
        if (degrees < 0.0) degrees += 360.0;
        String[] points = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
        return points[(int) Math.round(degrees / 45.0) % 8];
    }

    public static String dimName(String dimension) {
        return switch (dimension) {
            case "minecraft:overworld" -> tr("scc.dim.overworld");
            case "minecraft:the_nether" -> tr("scc.dim.nether");
            case "minecraft:the_end" -> tr("scc.dim.end");
            default -> pretty(dimension);
        };
    }

    public static String blockName(String blockId) {
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
            String key = BuiltInRegistries.BLOCK.get(id).getDescriptionId();
            String translated = tr(key);
            if (!translated.equals(key)) return translated;
        }
        return pretty(blockId);
    }

    public static String at(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? Component.translatable(key).getString()
                : Component.translatable(key, args).getString();
    }

    private static String pretty(String raw) {
        String value = raw.contains(":") ? raw.substring(raw.indexOf(':') + 1) : raw;
        value = value.substring(value.lastIndexOf('/') + 1);
        StringBuilder result = new StringBuilder();
        for (String part : value.split("_")) {
            if (part.isEmpty()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1));
        }
        return result.isEmpty() ? raw : result.toString();
    }

    public record Lines(String where, @Nullable String distance, String via) {
        public String joined() {
            return where + (distance == null ? "" : " - " + distance) + " - " + via;
        }
    }

    public record Parsed(int total, List<Spot> spots) {
        public static final Parsed EMPTY = new Parsed(0, List.of());
    }

    public record Spot(String dim, BlockPos pos, String kind, String viaDim, BlockPos via, String viaBlock) { }
}
