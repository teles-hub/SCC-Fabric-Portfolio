package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccRequesterBlockEntity;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class RequesterProvider extends SccJadeProvider {
    RequesterProvider() {
        super("requester");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccRequesterBlockEntity requester) {
            int rows = 0;
            int pending = 0;
            for (SccRequesterBlockEntity.Row row : requester.activeRows()) {
                rows++;
                if (!"ok".equals(row.state) && !"off".equals(row.state)) pending++;
            }
            data.putInt("rows", rows);
            data.putInt("pending", pending);
            int index = 0;
            for (SccRequesterBlockEntity.Row row : requester.activeRows()) {
                String item = row.item.display().getDescriptionId();
                data.putString("r" + index,
                        (row.enabled ? "1" : "0")
                                + "\t" + item
                                + "\t" + amount(row, row.have)
                                + "\t" + amount(row, row.amount)
                                + "\t" + (row.state == null ? "" : row.state));
                index++;
            }
        }
    }

    /** The port Row carries only the fluid flag; it stands in for the original substance flag. */
    private static String amount(SccRequesterBlockEntity.Row row, long value) {
        if (row.fluid) {
            return value < 1000L ? value + "mB" : compact(value / 1000.0) + "B";
        }
        return compact(value);
    }

    private static String compact(double value) {
        if (value < 1000.0) {
            return value == Math.floor(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
        }
        String[] suffixes = new String[]{"K", "M", "G", "T"};
        int index;
        for (index = -1; value >= 1000.0 && index < suffixes.length - 1; index++) value /= 1000.0;
        String text = value >= 100.0 ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
        if (text.endsWith(".0")) text = text.substring(0, text.length() - 2);
        return text + suffixes[index];
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        int rows = data.getInt("rows");
        if (rows == 0) {
            line(tooltip, "scc.jade.requester.empty");
            return;
        }
        line(tooltip, "scc.jade.requester.rows", rows, data.getInt("pending"));
        for (int index = 0; index < 6; index++) {
            String[] fields = data.getString("r" + index).split("\t", -1);
            if (fields.length < 5) continue;
            boolean enabled = "1".equals(fields[0]);
            String state = !enabled ? "off" : (fields[4].isEmpty() ? "wait" : fields[4]);
            int color;
            if (!enabled) {
                color = 9081766;
            } else {
                color = switch (state) {
                    case "ok" -> 6081386;
                    case "order", "wait", "low" -> 16762414;
                    case "noterminal", "norecipe", "noplanner", "missing", "jobfailed" -> 15757688;
                    default -> 10792642;
                };
            }
            tooltip.add(Component.literal(enabled ? "\u25B6 " : "\u23F8 ")
                    .withColor(color)
                    .append(Component.translatable(fields[1]).withColor(enabled ? 16777215 : 9081766))
                    .append(Component.literal("  " + fields[2] + " / " + fields[3]).withColor(10792642))
                    .append(Component.literal("  ")
                            .append(Component.translatable("scc.jade.requester.state." + state).withColor(color))));
        }
    }
}
