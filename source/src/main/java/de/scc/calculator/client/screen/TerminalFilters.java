package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map.Entry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Filter popup and row filter for the terminal, ported from SCC 1.7.1.
 *
 * <p>Fabric adaptations: {@code ModList} becomes {@link FabricLoader} and
 * {@code TerminalBlockEntity.Entry} becomes
 * {@link TerminalSnapshotPayload.Entry}. Fluid and chemical rows are recognised
 * through the snapshot kind plus the shared
 * {@link TerminalList#keyOf(TerminalSnapshotPayload.Entry)} resolution.</p>
 */
public final class TerminalFilters {
    public static final String CRAFTABLE = "craftable";
    public static final String STORED = "stored";
    private static final int W = 156;
    private static final int CHIP_H = 14;
    private static final int ROW = 12;
    private static final int MOD_ROWS = 8;
    private boolean open;
    private int x;
    private int y;
    private int scroll;
    private Runnable onChange = () -> { };
    private final List<ModRow> mods = new ArrayList<>();
    private final List<SccButton> chips = new ArrayList<>();

    public static String avail() {
        String value = SccConfig.get().terminalFilterAvail;
        return !CRAFTABLE.equals(value) && !STORED.equals(value) ? "" : value;
    }

    public static boolean fluids() {
        return SccConfig.get().terminalFilterFluids;
    }

    public static boolean chemicals() {
        return SccConfig.get().terminalFilterChemicals && chemicalsAvailable();
    }

    public static String mod() {
        String value = SccConfig.get().terminalFilterMod;
        return value == null ? "" : value;
    }

    public static boolean chemicalsAvailable() {
        return FabricLoader.getInstance().isModLoaded("mekanism");
    }

    public static boolean any() {
        return !avail().isEmpty() || fluids() || chemicals() || !mod().isEmpty();
    }

    public static String signature() {
        return avail() + "|" + fluids() + "|" + chemicals() + "|" + mod();
    }

    public static boolean wantsCraftables(boolean fallback) {
        String value = avail();
        if (CRAFTABLE.equals(value)) {
            return true;
        } else {
            return STORED.equals(value) ? false : fallback;
        }
    }

    public static void reset() {
        SccConfig config = SccConfig.get();
        config.terminalFilterAvail = "";
        config.terminalFilterFluids = false;
        config.terminalFilterChemicals = false;
        config.terminalFilterMod = "";
        SccConfig.save();
    }

    public static List<TerminalSnapshotPayload.Entry> apply(List<TerminalSnapshotPayload.Entry> entries) {
        if (!any()) {
            return entries;
        }

        String availability = avail();
        boolean wantFluids = fluids();
        boolean wantChemicals = chemicals();
        String wantedMod = mod();
        ArrayList<TerminalSnapshotPayload.Entry> kept = new ArrayList<>(entries.size());

        for (TerminalSnapshotPayload.Entry entry : entries) {
            if ((!CRAFTABLE.equals(availability) || craftableRow(entry))
                    && (!STORED.equals(availability) || !craftableRow(entry))
                    && (!wantFluids && !wantChemicals
                        || wantFluids && fluidLike(entry)
                        || wantChemicals && chemicalLike(entry))
                    && (wantedMod.isEmpty() || wantedMod.equals(namespaceOf(entry)))) {
                kept.add(entry);
            }
        }

        return kept;
    }

    private static boolean craftableRow(TerminalSnapshotPayload.Entry entry) {
        return entry.count() <= 0L && entry.kind() == TerminalSnapshotPayload.KIND_ITEM;
    }

    private static boolean fluidLike(TerminalSnapshotPayload.Entry entry) {
        if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID
                || entry.kind() == TerminalSnapshotPayload.KIND_SOURCE
                || entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
            return true;
        }

        StackKey key = TerminalList.keyOf(entry);
        return SubstanceItem.is(key) && SubstanceItem.fluidOf(key) != null;
    }

    private static boolean chemicalLike(TerminalSnapshotPayload.Entry entry) {
        if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
            return true;
        }

        StackKey key = TerminalList.keyOf(entry);
        return SubstanceItem.is(key) && SubstanceItem.chemicalOf(key) != null;
    }

    static String namespaceOf(TerminalSnapshotPayload.Entry entry) {
        try {
            if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
                return chemicalNs(TerminalList.chemicalId(entry));
            }

            if (entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
                return "industrialforegoingsouls";
            }

            if (entry.kind() == TerminalSnapshotPayload.KIND_SOURCE) {
                return "ars_nouveau";
            }

            if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
                String id = TerminalList.fluidId(entry);
                return id == null ? "minecraft" : ns(id);
            }

            StackKey key = TerminalList.keyOf(entry);
            if (key == null) {
                return "";
            }

            if (SubstanceItem.is(key)) {
                String chemical = SubstanceItem.chemicalOf(key);
                if (chemical != null) {
                    return chemicalNs(chemical);
                }

                Fluid fluid = SubstanceItem.fluidOf(key);
                ResourceLocation id = fluid == null ? null : BuiltInRegistries.FLUID.getKey(fluid);
                return id == null ? "minecraft" : id.getNamespace();
            }

            ResourceLocation id = BuiltInRegistries.ITEM.getKey(key.item());
            return id == null ? "" : id.getNamespace();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Namespace of a chemical id. A bare id still belongs to the chemical mod
     * (Mekanism is the only provider the port knows), never to minecraft.
     */
    private static String chemicalNs(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return "";
        }

        return id.indexOf(58) > 0 ? ns(id) : "mekanism";
    }

    private static String ns(@Nullable String id) {
        if (id == null) {
            return "";
        }

        int colon = id.indexOf(58);
        return colon > 0 ? id.substring(0, colon) : "minecraft";
    }

    static String modName(String id) {
        if (id == null || id.isEmpty()) {
            return "";
        }

        try {
            return FabricLoader.getInstance().getModContainer(id)
                    .map(container -> container.getMetadata().getName())
                    .orElse(id);
        } catch (Throwable ignored) {
            return id;
        }
    }

    public static List<Component> describe() {
        ArrayList<Component> lines = new ArrayList<>();
        String availability = avail();
        if (CRAFTABLE.equals(availability)) {
            lines.add(Component.translatable("scc.gui.terminal.filter.craftable"));
        }

        if (STORED.equals(availability)) {
            lines.add(Component.translatable("scc.gui.terminal.filter.stored"));
        }

        if (fluids()) {
            lines.add(Component.translatable("scc.gui.terminal.filter.fluids"));
        }

        if (chemicals()) {
            lines.add(Component.translatable("scc.gui.terminal.filter.chemicals"));
        }

        if (!mod().isEmpty()) {
            lines.add(Component.translatable("scc.gui.terminal.filter.mod.one", modName(mod())));
        }

        return lines;
    }

    public static String summary() {
        StringBuilder text = new StringBuilder();

        for (Component line : describe()) {
            if (text.length() > 0) {
                text.append(", ");
            }

            text.append(line.getString());
        }

        return text.toString();
    }

    public boolean isOpen() {
        return this.open;
    }

    public void close() {
        this.open = false;
    }

    public void open(int anchorX, int anchorY, List<TerminalSnapshotPayload.Entry> entries, Runnable onChange) {
        this.open = true;
        this.x = anchorX - W;
        this.y = anchorY;
        this.scroll = 0;
        this.onChange = onChange;
        HashMap<String, Integer> counts = new HashMap<>();

        for (TerminalSnapshotPayload.Entry entry : entries) {
            String namespace = namespaceOf(entry);
            if (!namespace.isEmpty()) {
                counts.merge(namespace, 1, Integer::sum);
            }
        }

        if (!mod().isEmpty()) {
            counts.putIfAbsent(mod(), 0);
        }

        this.mods.clear();

        for (Entry<String, Integer> row : counts.entrySet()) {
            this.mods.add(new ModRow(row.getKey(), modName(row.getKey()), row.getValue()));
        }

        this.mods.sort((left, right) -> right.rows() != left.rows()
                ? Integer.compare(right.rows(), left.rows())
                : left.name().compareToIgnoreCase(right.name()));
        this.buildChips();
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable(key, args);
    }

    private void buildChips() {
        this.chips.clear();
        int chipWidth = 72;
        int rowY = this.y + 16;
        String availability = avail();
        this.chips.add(chip(
                tr("scc.gui.terminal.filter.craftable"),
                "hammer",
                CRAFTABLE.equals(availability),
                this.x + 4,
                rowY,
                chipWidth,
                "scc.gui.terminal.filter.craftable.tip",
                () -> this.setAvail(CRAFTABLE.equals(avail()) ? "" : CRAFTABLE)
        ));
        this.chips.add(chip(
                tr("scc.gui.terminal.filter.stored"),
                "bag",
                STORED.equals(availability),
                this.x + 8 + chipWidth,
                rowY,
                chipWidth,
                "scc.gui.terminal.filter.stored.tip",
                () -> this.setAvail(STORED.equals(avail()) ? "" : STORED)
        ));
        rowY += 17;
        boolean chemicalsAvailable = chemicalsAvailable();
        int secondWidth = chemicalsAvailable ? chipWidth : 148;
        this.chips.add(chip(tr("scc.gui.terminal.filter.fluids"), "drop", fluids(),
                this.x + 4, rowY, secondWidth, "scc.gui.terminal.filter.fluids.tip", () -> {
                    SccConfig config = SccConfig.get();
                    config.terminalFilterFluids = !config.terminalFilterFluids;
                    this.changed();
                }));
        if (chemicalsAvailable) {
            this.chips.add(chip(
                    tr("scc.gui.terminal.filter.chemicals"),
                    "flask",
                    chemicals(),
                    this.x + 8 + chipWidth,
                    rowY,
                    chipWidth,
                    "scc.gui.terminal.filter.chemicals.tip",
                    () -> {
                        SccConfig config = SccConfig.get();
                        config.terminalFilterChemicals = !config.terminalFilterChemicals;
                        this.changed();
                    }
            ));
        }

        SccButton reset = new SccButton(tr("scc.gui.terminal.filter.reset").getString(), () -> {
            reset();
            this.changed();
        }).bounds(this.x + 4, this.y + this.height() - 14 - 4, 148, 14).glyph("cross");
        reset.active = any();
        reset.tooltip(tr("scc.gui.terminal.filter.reset.tip").getString());
        this.chips.add(reset);
    }

    private static SccButton chip(Component title, String glyph, boolean selected, int x, int y, int width,
                                  String helpKey, SccButton.Action action) {
        SccButton button = new SccButton(title.getString(), action).bounds(x, y, width, CHIP_H).glyph(glyph);
        button.selected = selected;
        button.describe(title, Component.translatable(selected ? "scc.settings.on" : "scc.settings.off"),
                Component.translatable(helpKey));
        return button;
    }

    private void setAvail(String value) {
        SccConfig.get().terminalFilterAvail = value;
        this.changed();
    }

    private void changed() {
        SccConfig.save();
        this.buildChips();
        this.onChange.run();
    }

    private int modTop() {
        return this.y + 16 + 34 + ROW;
    }

    private int visibleMods() {
        return Math.min(MOD_ROWS, this.mods.size() + 1);
    }

    private int height() {
        return this.modTop() - this.y + this.visibleMods() * ROW + 4 + CHIP_H + 6;
    }

    public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (this.open) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 420.0F);
            int height = this.height();
            SccGui.panel(graphics, this.x, this.y, W, height, SccGui.PANEL);
            SccGui.header(graphics, this.x + 1, this.y + 1, W - 2, 12);
            graphics.drawString(font, tr("scc.gui.terminal.filter.title").getString(), this.x + 5, this.y + 3,
                    SccGui.ACCENT, false);
            SccButton.renderAll(this.chips, graphics, font, mouseX, mouseY);
            int top = this.modTop();
            graphics.drawString(font, tr("scc.gui.terminal.filter.mod").getString(), this.x + 5, top - 10,
                    SccGui.MUTED, false);
            SccGui.inset(graphics, this.x + 3, top - 1, W - 6, this.visibleMods() * ROW + 2);
            String selectedMod = mod();

            for (int row = 0; row < this.visibleMods(); row++) {
                int index = this.scroll + row;
                int rowY = top + row * ROW;
                String id = index == 0 ? "" : this.mods.get(index - 1).id();
                String name = index == 0
                        ? tr("scc.gui.terminal.filter.mod.all").getString()
                        : this.mods.get(index - 1).name();
                boolean selected = selectedMod.equals(id);
                boolean hovered = mouseX >= this.x + 4 && mouseX < this.x + W - 4
                        && mouseY >= rowY && mouseY < rowY + ROW;
                if (selected) {
                    graphics.fill(this.x + 4, rowY, this.x + W - 4, rowY + ROW, SccGui.ROW_SELECTED);
                } else if (hovered) {
                    graphics.fill(this.x + 4, rowY, this.x + W - 4, rowY + ROW, SccGui.ROW_HOVER);
                }

                if (selected) {
                    graphics.fill(this.x + 4, rowY + 1, this.x + 6, rowY + ROW - 1, SccGui.ACCENT);
                }

                String amount = index == 0 ? "" : String.valueOf(this.mods.get(index - 1).rows());
                int amountWidth = font.width(amount);
                graphics.drawString(font, font.plainSubstrByWidth(name, 136 - amountWidth), this.x + 9,
                        rowY + 2, selected ? SccGui.ACCENT : SccGui.TEXT, false);
                if (!amount.isEmpty()) {
                    graphics.drawString(font, amount, this.x + W - 7 - amountWidth, rowY + 2,
                            SccGui.MUTED, false);
                }
            }

            int entries = this.mods.size() + 1;
            if (entries > MOD_ROWS) {
                int thumb = Math.max(6, 768 / entries);
                int thumbY = top + (96 - thumb) * this.scroll / Math.max(1, entries - MOD_ROWS);
                graphics.fill(this.x + W - 5, thumbY, this.x + W - 4, thumbY + thumb, SccGui.ACCENT);
            }

            SccButton.renderTooltips(this.chips, graphics, font, mouseX, mouseY);
            graphics.pose().popPose();
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY) {
        if (!this.open) {
            return false;
        }

        if (mouseX >= this.x && mouseX < this.x + W && mouseY >= this.y && mouseY < this.y + this.height()) {
            for (SccButton button : this.chips) {
                if (button.click(mouseX, mouseY)) {
                    return true;
                }
            }

            int top = this.modTop();
            if (mouseY >= top && mouseY < top + this.visibleMods() * ROW
                    && mouseX >= this.x + 4 && mouseX < this.x + W - 4) {
                int index = this.scroll + (int) ((mouseY - top) / (double) ROW);
                String id = index <= 0 ? "" : (index - 1 < this.mods.size() ? this.mods.get(index - 1).id() : null);
                if (id != null) {
                    SccButton.clickSound();
                    SccConfig.get().terminalFilterMod = id.equals(mod()) ? "" : id;
                    this.changed();
                }
            }

            return true;
        } else {
            this.open = false;
            return true;
        }
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!this.open) {
            return false;
        } else if (mouseX >= this.x && mouseX < this.x + W && mouseY >= this.y && mouseY < this.y + this.height()) {
            int max = Math.max(0, this.mods.size() + 1 - MOD_ROWS);
            this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(delta)));
            return true;
        } else {
            return false;
        }
    }

    private record ModRow(String id, String name, int rows) {
    }
}
