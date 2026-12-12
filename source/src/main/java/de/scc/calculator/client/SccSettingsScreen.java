package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.screen.HiddenItemsScreen;
import de.scc.calculator.client.screen.SccButton;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.OrderTimeouts;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * SCC settings screen, ported from SCC 1.7.1 {@code SccSettingsScreen}.
 *
 * <p>The row model ({@link Row}/{@link Choice}), the scrollable panel, the
 * design dropdown with its live 3D preview, the animated switches and the font
 * picker keep the original layout and behaviour. Rows whose options live in
 * config fields that the Fabric port does not have yet are listed in the
 * integration note instead of being invented here; the ported rows use the
 * existing {@link SccConfig} fields, {@link OrderTimeouts} for the order
 * timeout and the vanilla resource-pack repository for the flat-block pack.</p>
 *
 * <p>The sounds section mirrors the original: the master "Sounds (all)"
 * switch on the section header, one group switch per sound group (the Star
 * Forge and Sky Harvester groups also drive {@code starSounds}) and one row per
 * sound backed by the mute map and {@code networkHum} in {@link SccConfig}.
 * The speaker icon previews each sound through {@link SccSoundGate}. The
 * autocraft-notice, job-toast and storage-warning rows use the retained
 * {@link SccConfig} fields; the job sound switch and volume are kept as port
 * extras.</p>
 */
public class SccSettingsScreen extends Screen {
    private static final int ROW_H = 20;
    private static final int HEAD_H = 22;
    private static final int FOOT_H = 40;
    private static final int DD_W = 150;
    private static final int CHOICE_W = 100;
    private static final int DD_ROW_H = 14;
    private static final int DD_VISIBLE = 10;
    private static final int PV_W = 124;
    private static final String FLAT_PACK = "mod/scc:resourcepacks/scc_flat";
    private static final String[] VOLUME_NAMES = {
            "0 %", "10 %", "20 %", "30 %", "40 %", "50 %", "60 %", "70 %", "80 %", "90 %", "100 %"
    };
    /** Sound groups of the original settings screen, each entry lists its sound paths. */
    private static final String[][] GROUPS = {
            {"network", "network_hum"},
            {"orders", "order_placed", "job_done", "job_stuck"},
            {"terminal", "terminal_open", "terminal_close", "ui_click", "item_stored", "item_taken", "wireless_link"},
            {"forge", "forge_charge", "forge_laser", "forge_complete", "forge_supernova", "forge_collapse"},
            {"harvester", "harvester_beam", "harvester_pulse", "harvester_collect", "lens_insert"},
            {"gear", "drill_whir"}
    };

    private int W = 300;
    @Nullable
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final Map<Row, Choice> choices = new HashMap<>();
    private final Map<Row, Runnable> actions = new HashMap<>();
    private final Map<Row, Float> knob = new HashMap<>();
    private final FontPicker fonts = new FontPicker();
    private int scroll;
    private int left;
    private int top;
    private int panelH;
    private boolean ddOpen;
    static int devOpenDropdown;
    private int ddScroll;
    private int ddX;
    private int ddY;
    private String ddPick = "dark";
    private long lastPickClick;
    private final SccButton pvPrev = new SccButton("◀", () -> this.step(-1));
    private final SccButton pvNext = new SccButton("▶", () -> this.step(1));
    private final SccButton pvApply = new SccButton("", this::applyPick);
    private final SccButton done = new SccButton(Component.translatable("gui.done").getString(), this::onClose);

    public SccSettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("scc.settings.title"));
        this.parent = parent;
    }

    private void build() {
        this.rows.clear();
        this.choices.clear();
        this.actions.clear();
        SccConfig config = SccConfig.get();
        Supplier<Boolean> always = () -> true;

        this.rows.add(new Row(0, Component.translatable("scc.settings.section.display"), null, null, null, always));

        Row particles = new Row(5, Component.translatable("scc.settings.upgradeParticles"), null, null, null, always);
        this.choices.put(particles, new Choice(
                () -> particleName(config.upgradeParticles),
                value -> config.upgradeParticles = particleValue(value),
                new String[]{"full", "reduced", "off"},
                "scc.settings.upgradeParticles."));
        this.rows.add(particles);

        this.rows.add(new Row(2, Component.translatable("scc.settings.windowFade"),
                () -> config.windowFade, value -> config.windowFade = value, null, always));

        this.rows.add(new Row(3, Component.translatable("scc.settings.design"), null, null, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.flatBlocks"),
                SccSettingsScreen::flatSelected, SccSettingsScreen::setFlat, null, always));
        this.rows.add(new Row(4, Component.translatable("scc.settings.font"), null, null, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.largeText"),
                () -> config.largeText, value -> config.largeText = value, null, always));

        Row notice = new Row(5, Component.translatable("scc.settings.noticePosition"), null, null, null, always);
        this.choices.put(notice, new Choice(
                () -> config.noticePosition,
                value -> config.noticePosition = value,
                SccNotice.CORNERS,
                "scc.settings.noticePosition."));
        this.rows.add(notice);

        this.rows.add(new Row(0, Component.translatable("scc.settings.section.terminal"), null, null, null, always));
        Row hiddenItems = new Row(6, Component.translatable("scc.settings.hiddenItems",
                config.hiddenCraftables == null ? 0 : config.hiddenCraftables.size()), null, null, null, always);
        this.actions.put(hiddenItems, () -> {
            if (this.minecraft != null) {
                this.minecraft.setScreen(new HiddenItemsScreen(this));
            }
        });
        this.rows.add(hiddenItems);
        this.rows.add(new Row(2, Component.translatable("scc.settings.focusSearchOnOpen"),
                () -> config.focusSearchOnOpen, value -> config.focusSearchOnOpen = value, null, always));

        Row notices = new Row(5, Component.translatable("scc.settings.autocraftNotices"), null, null, null, always);
        this.choices.put(notices, new Choice(
                () -> config.autocraftNotices,
                value -> config.autocraftNotices = value,
                AutocraftNotices.LEVELS,
                "scc.settings.autocraftNotices."));
        this.rows.add(notices);
        this.rows.add(new Row(2, Component.translatable("scc.settings.jobToast"),
                () -> config.jobToast, value -> config.jobToast = value, null, always));

        Row timeout = new Row(5, Component.translatable("scc.settings.orderTimeout"), null, null, null, always);
        this.choices.put(timeout, new Choice(
                () -> OrderTimeouts.nameOf(OrderTimeouts.defaultSeconds),
                name -> {
                    OrderTimeouts.defaultSeconds = OrderTimeouts.codeOf(name);
                    OrderTimeouts.sendMine();
                },
                OrderTimeouts.NAMES,
                "scc.settings.orderTimeout."));
        this.rows.add(timeout);
        this.rows.add(new Row(2, Component.translatable("scc.settings.storageWarnings"),
                () -> config.storageWarnings, value -> config.storageWarnings = value, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.bredSeedsAsIngredients"),
                () -> config.bredSeedsAsIngredients, value -> config.bredSeedsAsIngredients = value, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.showReservedSeparately"),
                () -> config.showReservedSeparately, value -> config.showReservedSeparately = value, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.pickKeepTools"),
                () -> config.pickKeepTools, value -> config.pickKeepTools = value, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.stockTooltip"),
                () -> config.stockTooltip, value -> config.stockTooltip = value, null, always));
        this.rows.add(new Row(2, Component.translatable("scc.settings.enchantedAsIngredients"),
                () -> config.enchantedAsIngredients, value -> {
                    config.enchantedAsIngredients = value;
                    de.scc.calculator.client.PlatformNetworkClient.sendToServer(
                            new de.scc.calculator.network.EnchantedUse.Payload(value));
                }, null, always));

        this.rows.add(new Row(0, Component.translatable("scc.settings.section.sounds"),
                () -> config.sounds, value -> config.sounds = value, null, always));
        Supplier<Boolean> sounds = () -> config.sounds;
        for (String[] group : GROUPS) {
            boolean star = group[0].equals("forge") || group[0].equals("harvester");
            Supplier<Boolean> groupActive = star ? () -> config.sounds && config.starSounds : sounds;
            List<String> names = List.of(group).subList(1, group.length);
            this.rows.add(new Row(1, Component.translatable("scc.settings.group." + group[0]),
                    () -> (!star || config.starSounds) && names.stream().anyMatch(name -> soundOn(config, name)),
                    value -> {
                        if (star && value) {
                            config.starSounds = true;
                        }
                        for (String name : names) {
                            setSound(config, name, value);
                        }
                    },
                    null, groupActive));
            for (String name : names) {
                this.rows.add(new Row(2, Component.translatable("subtitles.scc." + name),
                        () -> soundOn(config, name), value -> setSound(config, name, value), name, groupActive));
            }
        }
        this.rows.add(new Row(2, Component.translatable("scc.gui.jobs.sound"),
                () -> config.jobSound, value -> config.jobSound = value, "job_done", always));
        Row jobVolume = new Row(5, Component.literal("Volume"), null, null, null, always);
        this.choices.put(jobVolume, new Choice(
                () -> volumeName(config.jobSoundVolume),
                name -> config.jobSoundVolume = volumeValue(name),
                VOLUME_NAMES,
                ""));
        this.rows.add(jobVolume);
    }

    private static boolean soundOn(SccConfig config, String sound) {
        return !sound.equals("network_hum") ? !config.isMuted(sound) : config.networkHum && !config.isMuted(sound);
    }

    private static void setSound(SccConfig config, String sound, boolean on) {
        if (sound.equals("network_hum")) {
            config.networkHum = on;
        }
        config.setMuted(sound, !on);
    }

    private static String particleName(SccConfig.UpgradeParticles particles) {
        return switch (particles == null ? SccConfig.UpgradeParticles.ON : particles) {
            case ON -> "full";
            case REDUCED -> "reduced";
            case OFF -> "off";
        };
    }

    private static SccConfig.UpgradeParticles particleValue(String name) {
        return switch (name) {
            case "reduced" -> SccConfig.UpgradeParticles.REDUCED;
            case "off" -> SccConfig.UpgradeParticles.OFF;
            default -> SccConfig.UpgradeParticles.ON;
        };
    }

    private static String volumeName(float volume) {
        int percent = Math.round(Math.max(0.0F, Math.min(1.0F, volume)) * 10.0F) * 10;
        return percent + " %";
    }

    private static float volumeValue(String name) {
        return Integer.parseInt(name.substring(0, name.length() - 2).trim()) / 100.0F;
    }

    private static boolean flatSelected() {
        return Minecraft.getInstance().getResourcePackRepository().getSelectedIds().contains(FLAT_PACK);
    }

    private static void setFlat(boolean selected) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() != null) {
            minecraft.tell(() -> setFlat(selected));
        } else {
            PackRepository repository = minecraft.getResourcePackRepository();
            if (repository.getPack(FLAT_PACK) != null) {
                ArrayList<String> ids = new ArrayList<>(repository.getSelectedIds());
                if (ids.contains(FLAT_PACK) != selected) {
                    ids.remove(FLAT_PACK);
                    if (selected) {
                        ids.add(FLAT_PACK);
                    }
                    repository.setSelected(ids);
                    minecraft.options.updateResourcePacks(repository);
                }
            }
        }
    }

    @Override
    protected void init() {
        this.font = SccFonts.font();
        this.build();
        if (devOpenDropdown > 0) {
            this.openDropdown();
            if (devOpenDropdown > 1) {
                this.ddPick = SccDesigns.ids().get((devOpenDropdown - 1) % SccDesigns.ids().size());
            }
            devOpenDropdown = 0;
        }
        if (FontPicker.devOpen > 0) {
            this.fonts.open = true;
            FontPicker.devOpen = 0;
        }
        int contentH = this.rows.size() * ROW_H;
        this.panelH = Math.min(this.height - 16, HEAD_H + contentH + FOOT_H + 8);
        this.W = Math.min(300, this.width - 8);
        this.left = (this.width - this.W) / 2;
        this.top = (this.height - this.panelH) / 2;
        this.clampScroll();
    }

    private int listTop() {
        return this.top + HEAD_H + 4;
    }

    private int listH() {
        return this.panelH - HEAD_H - FOOT_H - 4;
    }

    private void clampScroll() {
        int max = Math.max(0, this.rows.size() * ROW_H - this.listH());
        this.scroll = Math.max(0, Math.min(max, this.scroll));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        SccGui.panel(graphics, this.left, this.top, this.W, this.panelH, SccGui.BG);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.W - 2, 20);
        graphics.drawString(this.font, this.title, this.left + 8, this.top + 7, SccGui.ACCENT, false);
        int listTop = this.listTop();
        int listH = this.listH();
        SccGui.inset(graphics, this.left + 6, listTop - 2, this.W - 12, listH + 4);
        graphics.enableScissor(this.left + 6, listTop, this.left + this.W - 6, listTop + listH);
        for (int index = 0; index < this.rows.size(); index++) {
            int rowY = listTop + index * ROW_H - this.scroll;
            if (rowY + ROW_H >= listTop && rowY <= listTop + listH) {
                this.drawRow(graphics, this.rows.get(index), rowY, mouseX, mouseY, partialTick);
            }
        }
        graphics.disableScissor();
        SccGui.verticalScrollbar(graphics, this.left + this.W - 12, listTop, listH,
                this.rows.size(), 1, Math.max(1, listH / ROW_H), this.scroll / ROW_H);
        int noteY = this.top + this.panelH - FOOT_H + 4;
        SccGui.fitted(graphics, this.font, Component.translatable("scc.settings.note").getString(),
                this.left + 8, noteY, this.W - 16, SccGui.MUTED);
        this.done.bounds(this.doneX(), this.doneY(), 80, 16);
        this.done.render(graphics, this.font, mouseX, mouseY);
        if (this.ddOpen) {
            this.drawDropdown(graphics, mouseX, mouseY);
            this.drawPreview(graphics, mouseX, mouseY);
        }
        if (this.fonts.open) {
            this.fonts.render(graphics, mouseX, mouseY);
        }
    }

    private void openDropdown() {
        this.ddOpen = true;
        this.ddPick = SccDesigns.current();
        this.ddScroll = Math.max(0, SccDesigns.ids().indexOf(this.ddPick) - 3) * DD_ROW_H;
        this.clampDdScroll();
    }

    private boolean ddUp() {
        int below = this.height - 4 - (this.ddY + ROW_H - 3);
        int above = this.ddY - 4;
        return below < this.ddFullH() && above > below;
    }

    private int ddFullH() {
        return Math.min(DD_VISIBLE, SccDesigns.ids().size()) * DD_ROW_H + 4;
    }

    private int ddRows() {
        int room = this.ddUp() ? this.ddY - 4 : this.height - 4 - (this.ddY + ROW_H - 3);
        int rows = (room - 4) / DD_ROW_H;
        return Math.max(3, Math.min(Math.min(DD_VISIBLE, SccDesigns.ids().size()), rows));
    }

    private int ddListY() {
        return this.ddUp() ? this.ddY - 1 - this.ddListH() : this.ddY + ROW_H - 3;
    }

    private int ddListH() {
        return this.ddRows() * DD_ROW_H + 4;
    }

    private void drawDesignEntry(GuiGraphics graphics, String design, int x, int y, int width) {
        int[] swatch = swatch(design);
        graphics.fill(x, y + 1, x + 10, y + 11, 0xFF000000 | swatch[1]);
        graphics.fill(x + 2, y + 3, x + 8, y + 9, 0xFF000000 | swatch[0]);
        graphics.fill(x + 4, y + 4, x + 6, y + 5, -1001942);
        SccGui.clipped(graphics, this.font, Component.translatable("scc.design." + design).getString(),
                x + 14, y + 2, width - 14, SccGui.TEXT);
    }

    private static int[] swatch(String design) {
        if ("dark".equals(design)) {
            return new int[]{2239032, 790293};
        }
        if ("light".equals(design)) {
            return new int[]{12898011, 5200491};
        }
        SccDesigns.Design entry = SccDesigns.byId(design);
        return entry == null ? new int[]{8421504, 2105376} : new int[]{entry.base(), entry.edge()};
    }

    private void drawDropdown(GuiGraphics graphics, int mouseX, int mouseY) {
        List<String> ids = SccDesigns.ids();
        int listY = this.ddListY();
        int listH = this.ddListH();
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        SccGui.panel(graphics, this.ddX - 2, listY - 2, DD_W + 4, listH + 4, SccGui.BG);
        graphics.enableScissor(this.ddX, listY, this.ddX + DD_W, listY + listH);
        String current = SccDesigns.current();
        for (int index = 0; index < ids.size(); index++) {
            int rowY = listY + 2 + index * DD_ROW_H - this.ddScroll;
            if (rowY + DD_ROW_H >= listY && rowY <= listY + listH) {
                boolean hover = over(mouseX, mouseY, this.ddX, rowY, DD_W - 6, DD_ROW_H)
                        && mouseY >= listY && mouseY < listY + listH;
                if (ids.get(index).equals(current)) {
                    graphics.fill(this.ddX, rowY, this.ddX + DD_W - 6, rowY + DD_ROW_H, SccGui.HEADER);
                }
                if (hover) {
                    graphics.fill(this.ddX, rowY, this.ddX + DD_W - 6, rowY + DD_ROW_H, SccGui.ROW_HOVER);
                }
                this.drawDesignEntry(graphics, ids.get(index), this.ddX + 3, rowY + 1, 138);
            }
        }
        graphics.disableScissor();
        SccGui.verticalScrollbar(graphics, this.ddX + DD_W - 5, listY, listH, ids.size(), 1,
                this.ddRows(), this.ddScroll / DD_ROW_H);
        graphics.pose().popPose();
    }

    private int pvX() {
        int x = this.ddX - 4 - PV_W;
        if (x >= 2) {
            return x;
        }
        x = this.ddX + DD_W + 6;
        return x + PV_W <= this.width - 2 ? x : -1;
    }

    private String previewed(int mouseX, int mouseY) {
        int listY = this.ddListY();
        if (this.overDropdown(mouseX, mouseY)) {
            int index = (mouseY - listY - 2 + this.ddScroll) / DD_ROW_H;
            List<String> ids = SccDesigns.ids();
            if (index >= 0 && index < ids.size()) {
                return ids.get(index);
            }
        }
        return this.ddPick;
    }

    private void step(int direction) {
        List<String> ids = SccDesigns.ids();
        int index = Math.floorMod(ids.indexOf(this.ddPick) + direction, ids.size());
        this.ddPick = ids.get(index);
        int visible = (this.ddListH() - 4) / DD_ROW_H;
        int first = this.ddScroll / DD_ROW_H;
        if (index < first) {
            this.ddScroll = index * DD_ROW_H;
        } else if (index >= first + visible) {
            this.ddScroll = (index - visible + 1) * DD_ROW_H;
        }
        this.clampDdScroll();
    }

    private void applyPick() {
        this.ddOpen = false;
        if (!this.ddPick.equals(SccDesigns.current())) {
            SccDesigns.select(this.ddPick);
        }
    }

    private void drawPreview(GuiGraphics graphics, int mouseX, int mouseY) {
        String design = this.previewed(mouseX, mouseY);
        int previewX = this.pvX();
        if (previewX < 0) {
            return;
        }
        int listY = this.ddListY();
        int listH = this.ddListH();
        boolean tall = listH >= 140;
        int sceneH = tall ? 56 : listH - 42;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        SccGui.panel(graphics, previewX - 2, listY - 2, PV_W + 4, listH + 4, SccGui.BG);
        SccGui.clipped(graphics, this.font, Component.translatable("scc.design." + design).getString(),
                previewX + 6, listY + 5, PV_W - 12, SccGui.ACCENT);
        if (sceneH >= 20) {
            DesignPreview.scene(graphics, previewX + 4, listY + 16, PV_W - 8, sceneH, design);
        }
        SccDesigns.Design entry = SccDesigns.byId(design);
        boolean light = "light".equals(design) || entry != null && entry.lightGui();
        int miniY = listY + 78;
        if (tall) {
            miniWindow(graphics, previewX + 8, miniY, light);
            List<FormattedCharSequence> lines = this.font.split(
                    Component.translatable(light
                            ? "scc.settings.design.windowsLight" : "scc.settings.design.windowsDark"), 64);
            int textY = miniY + 14 - lines.size() * 5;
            for (FormattedCharSequence line : lines) {
                graphics.drawString(this.font, line, previewX + 56, textY, SccGui.MUTED, false);
                textY += 10;
            }
            SccGui.clipped(graphics, this.font, Component.translatable("scc.settings.design.hint").getString(),
                    previewX + 6, listY + listH - 34, PV_W - 12, SccGui.MUTED);
        }
        int buttonsY = listY + listH - 20;
        this.pvPrev.bounds(previewX + 4, buttonsY, 18, 16);
        this.pvNext.bounds(previewX + PV_W - 22, buttonsY, 18, 16);
        boolean active = this.ddPick.equals(SccDesigns.current());
        this.pvApply.label = Component.translatable(active
                ? "scc.settings.design.active" : "scc.settings.design.apply").getString();
        this.pvApply.active = !active;
        this.pvApply.bounds(previewX + 26, buttonsY, 72, 16);
        this.pvPrev.render(graphics, this.font, mouseX, mouseY);
        this.pvNext.render(graphics, this.font, mouseX, mouseY);
        this.pvApply.render(graphics, this.font, mouseX, mouseY);
        graphics.pose().popPose();
    }

    private static void miniWindow(GuiGraphics graphics, int x, int y, boolean light) {
        int outer = light ? -7628886 : -13418406;
        int inner = light ? -1446155 : -15855079;
        int bar = light ? -2892826 : -14801356;
        int title = light ? -13664336 : -10499592;
        int slot = light ? -3813412 : -14933200;
        graphics.fill(x, y, x + 44, y + 28, outer);
        graphics.fill(x + 1, y + 1, x + 43, y + 27, inner);
        graphics.fill(x + 1, y + 1, x + 43, y + 6, bar);
        graphics.fill(x + 3, y + 3, x + 16, y + 4, title);
        for (int row = 0; row < 2; row++) {
            for (int column = 0; column < 5; column++) {
                int slotX = x + 4 + column * 8;
                int slotY = y + 9 + row * 8;
                graphics.fill(slotX, slotY, slotX + 6, slotY + 6, slot);
            }
        }
    }

    private boolean overPreview(double mouseX, double mouseY) {
        return this.pvX() >= 0
                && mouseX >= this.pvX() - 2 && mouseX < this.pvX() + PV_W + 2
                && mouseY >= this.ddListY() - 2 && mouseY < this.ddListY() + this.ddListH() + 2;
    }

    private void clampDdScroll() {
        int max = Math.max(0, SccDesigns.ids().size() * DD_ROW_H + 4 - this.ddListH());
        this.ddScroll = Math.max(0, Math.min(max, this.ddScroll));
    }

    private boolean overDropdown(double mouseX, double mouseY) {
        return mouseX >= this.ddX && mouseX < this.ddX + DD_W
                && mouseY >= this.ddListY() && mouseY < this.ddListY() + this.ddListH();
    }

    private int doneX() {
        return this.left + this.W - 88;
    }

    private int doneY() {
        return this.top + this.panelH - 20;
    }

    private void drawRow(GuiGraphics graphics, Row row, int rowY, int mouseX, int mouseY, float partialTick) {
        int rowLeft = this.left + 8;
        int rowRight = this.left + this.W - 14;
        boolean enabled = row.active().get();
        boolean hovered = mouseY >= rowY && mouseY < rowY + ROW_H
                && mouseX >= rowLeft && mouseX < rowRight
                && mouseY >= this.listTop() && mouseY < this.listTop() + this.listH();
        if (row.kind() == 4) {
            if (hovered) {
                graphics.fill(rowLeft, rowY, rowRight, rowY + ROW_H, SccGui.ROW_HOVER);
            }
            SccGui.fitted(graphics, this.font, row.label().getString(), rowLeft + 14, rowY + 6, 90, SccGui.TEXT);
            this.fonts.drawBox(graphics, rowRight - DD_W, rowY + 2, 16, this.height);
        } else if (row.kind() == 5) {
            if (hovered) {
                graphics.fill(rowLeft, rowY, rowRight, rowY + ROW_H, SccGui.ROW_HOVER);
            }
            SccGui.fitted(graphics, this.font, row.label().getString(), rowLeft + 14, rowY + 6,
                    rowRight - rowLeft - CHOICE_W - 20, SccGui.TEXT);
            Choice choice = this.choices.get(row);
            int choiceX = rowRight - CHOICE_W;
            SccGui.inset(graphics, choiceX, rowY + 2, CHOICE_W, 16);
            if (choice != null) {
                String value = choice.get().get();
                String text = choice.langPrefix().isEmpty()
                        ? value
                        : Component.translatable(choice.langPrefix() + value).getString();
                SccGui.clipped(graphics, this.font, text, choiceX + 4, rowY + 6, CHOICE_W - 16, SccGui.TEXT);
            }
            graphics.drawString(this.font, "▶", rowRight - 10, rowY + 6, SccGui.MUTED, false);
        } else if (row.kind() == 6) {
            if (hovered) {
                graphics.fill(rowLeft, rowY, rowRight, rowY + ROW_H, SccGui.ROW_HOVER);
            }
            SccGui.fitted(graphics, this.font, row.label().getString(), rowLeft + 14, rowY + 6,
                    rowRight - rowLeft - 34, SccGui.TEXT);
            graphics.drawString(this.font, "▶", rowRight - 10, rowY + 6,
                    hovered ? SccGui.ACCENT : SccGui.MUTED, false);
        } else if (row.kind() == 3) {
            if (hovered) {
                graphics.fill(rowLeft, rowY, rowRight, rowY + ROW_H, SccGui.ROW_HOVER);
            }
            SccGui.fitted(graphics, this.font, row.label().getString(), rowLeft + 14, rowY + 6, 90, SccGui.TEXT);
            this.ddX = rowRight - DD_W;
            this.ddY = rowY + 2;
            SccGui.inset(graphics, this.ddX, this.ddY, DD_W, 16);
            this.drawDesignEntry(graphics, SccDesigns.current(), this.ddX + 3, this.ddY + 1, 134);
            graphics.drawString(this.font, this.ddOpen ? "▲" : "▼", rowRight - 10, rowY + 6, SccGui.MUTED, false);
        } else {
            if (row.kind() == 0) {
                graphics.fill(rowLeft, rowY + 2, rowRight, rowY + ROW_H - 2, SccGui.HEADER);
                graphics.drawString(this.font, row.label(), rowLeft + 4, rowY + 6, SccGui.ACCENT, false);
            } else {
                if (hovered) {
                    graphics.fill(rowLeft, rowY, rowRight, rowY + ROW_H, SccGui.ROW_HOVER);
                }
                if (row.kind() == 1) {
                    graphics.fill(rowLeft, rowY + 4, rowLeft + 2, rowY + ROW_H - 4,
                            enabled ? SccGui.ACCENT : SccGui.BORDER);
                }
                int labelX = rowLeft + (row.kind() == 1 ? 6 : 14);
                if (row.sound() != null) {
                    boolean overSound = over(mouseX, mouseY, labelX - 2, rowY + 3, 14, 14);
                    int color = overSound ? SccGui.ACCENT : SccGui.MUTED;
                    for (int step = 0; step < 5; step++) {
                        graphics.fill(labelX + 2 + step, rowY + 5 + step,
                                labelX + 3 + step, rowY + 15 - step, color);
                    }
                    labelX += 16;
                }
                int color = !enabled ? SccGui.MUTED : SccGui.TEXT;
                SccGui.fitted(graphics, this.font, row.label().getString(), labelX, rowY + 6,
                        rowRight - labelX - 36, color);
                if (hovered && row.label().getContents() instanceof TranslatableContents contents
                        && I18n.exists(contents.getKey() + ".tip")) {
                    this.setTooltipForNextRenderPass(
                            this.font.split(Component.translatable(contents.getKey() + ".tip"), 220));
                }
            }
            if (row.get() != null) {
                this.drawSwitch(graphics, row, rowRight - 28, rowY + 4, enabled, partialTick);
            }
        }
    }

    private void drawSwitch(GuiGraphics graphics, Row row, int x, int y, boolean active, float partialTick) {
        boolean on = row.get().get();
        float target = on ? 1.0F : 0.0F;
        float value = this.knob.getOrDefault(row, target);
        value += (target - value) * 0.35F;
        if (Math.abs(target - value) < 0.02F) {
            value = target;
        }
        this.knob.put(row, value);
        int width = 24;
        int height = 12;
        int color = on ? SccGui.GOOD : SccGui.BORDER;
        if (!active) {
            color = color & 0xFFFFFF | 0x66000000;
        }
        graphics.fill(x + 1, y, x + width - 1, y + height, color);
        graphics.fill(x, y + 1, x + width, y + height - 1, color);
        int knobX = x + 1 + Math.round(value * (width - height));
        int knobColor = active ? -722949 : -6248264;
        graphics.fill(knobX + 1, y + 1, knobX + height - 3, y + height - 1, knobColor);
        graphics.fill(knobX, y + 2, knobX + height - 2, y + height - 2, knobColor);
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.fonts.open) {
            if (this.fonts.click(mouseX, mouseY)) {
                this.click();
            }
            return true;
        }
        if (this.ddOpen) {
            if (!this.overDropdown(mouseX, mouseY)) {
                if (this.overPreview(mouseX, mouseY)) {
                    if (!this.pvPrev.click(mouseX, mouseY) && !this.pvNext.click(mouseX, mouseY)) {
                        this.pvApply.click(mouseX, mouseY);
                    }
                    return true;
                }
                this.ddOpen = false;
                return true;
            }
            int index = (int) ((mouseY - this.ddListY() - 2.0 + this.ddScroll) / DD_ROW_H);
            List<String> ids = SccDesigns.ids();
            if (index >= 0 && index < ids.size()) {
                long now = Util.getMillis();
                boolean doubleClick = ids.get(index).equals(this.ddPick) && now - this.lastPickClick < 400L;
                this.ddPick = ids.get(index);
                this.lastPickClick = now;
                this.click();
                if (doubleClick) {
                    this.applyPick();
                }
            }
            return true;
        }
        if (this.done.click(mouseX, mouseY)) {
            return true;
        }
        int listTop = this.listTop();
        if (mouseY < listTop || mouseY >= listTop + this.listH()
                || mouseX < this.left + 8 || mouseX >= this.left + this.W - 14) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int index = (int) ((mouseY - listTop + this.scroll) / ROW_H);
        if (index < 0 || index >= this.rows.size()) {
            return true;
        }
        Row row = this.rows.get(index);
        int rowY = listTop + index * ROW_H - this.scroll;
        if (row.sound() != null && over(mouseX, mouseY, this.left + 8 + 12, rowY + 3, 14, 14)) {
            SccSoundGate.preview(row.sound());
            return true;
        }
        if (row.kind() == 3) {
            this.openDropdown();
            this.click();
            return true;
        }
        if (row.kind() == 4) {
            this.fonts.toggle();
            this.click();
            return true;
        }
        if (row.kind() == 6) {
            Runnable action = this.actions.get(row);
            this.click();
            if (action != null) {
                action.run();
            }
            return true;
        }
        if (row.kind() == 5) {
            Choice choice = this.choices.get(row);
            if (choice != null) {
                List<String> values = List.of(choice.values());
                choice.set().accept(values.get((values.indexOf(choice.get().get()) + 1) % values.size()));
                SccConfig.save();
                this.click();
            }
            return true;
        }
        if (row.get() != null && row.set() != null) {
            row.set().accept(!row.get().get());
            SccConfig.save();
            this.click();
        }
        return true;
    }

    private void click() {
        SccSoundGate.ui(SccSounds.UI_CLICK, 1.0F, 0.4F);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.fonts.open) {
            this.fonts.scroll(scrollY);
            return true;
        }
        if (this.ddOpen) {
            this.ddScroll -= (int) (scrollY * DD_ROW_H * 2.0);
            this.clampDdScroll();
            return true;
        }
        this.scroll -= (int) (scrollY * ROW_H * 2.0);
        this.clampScroll();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.fonts.open) {
            if (this.ddOpen) {
                switch (keyCode) {
                    case 256 -> this.ddOpen = false;
                    case 257, 335 -> this.applyPick();
                    case 262, 264 -> this.step(1);
                    case 263, 265 -> this.step(-1);
                    default -> {
                        return super.keyPressed(keyCode, scanCode, modifiers);
                    }
                }
                return true;
            }
            // SccKeyMappings.SETTINGS is not part of the Fabric port yet; E keeps
            // the original shortcut and Escape stays with the vanilla screen.
            if (keyCode != 69) {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
            this.onClose();
            return true;
        }
        return this.fonts.key(keyCode) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        DesignPreview.release();
        super.removed();
    }

    @Override
    public void onClose() {
        SccConfig.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private record Choice(Supplier<String> get, Consumer<String> set, String[] values, String langPrefix) {
    }

    private record Row(int kind, Component label, @Nullable Supplier<Boolean> get,
                       @Nullable Consumer<Boolean> set, @Nullable String sound, Supplier<Boolean> active) {
    }

    /**
     * Font dropdown with live preview, ported from the original {@code FontPicker}.
     * It lives here because the Fabric port has no standalone FontPicker class;
     * the choice itself is stored in {@link SccConfig#font} through {@link SccFonts}.
     */
    private static final class FontPicker {
        private static final int WIDTH = 150;
        private static final int ROW_H = 14;
        static int devOpen;
        boolean open;
        private int scroll;
        private int x;
        private int y;
        private int rowH;
        private int screenH;

        void drawBox(GuiGraphics graphics, int x, int y, int rowH, int screenH) {
            this.x = x;
            this.y = y;
            this.rowH = rowH;
            this.screenH = screenH;
            SccGui.inset(graphics, this.x, this.y, WIDTH, rowH);
            entry(graphics, SccFonts.current(), this.x + 3, this.y + 1, 134);
            graphics.drawString(Minecraft.getInstance().font, this.open ? "▲" : "▼",
                    this.x + WIDTH - 10, this.y + 4, SccGui.MUTED, false);
        }

        void toggle() {
            this.open = !this.open;
            if (this.open) {
                this.scroll = Math.max(0, SccFonts.ids().indexOf(SccFonts.current()) - 3) * ROW_H;
                this.clampScroll();
            }
        }

        private boolean up() {
            int below = this.screenH - 4 - (this.y + this.rowH + 1);
            int above = this.y - 4;
            return below < this.fullH() && above > below;
        }

        private int fullH() {
            return SccFonts.ids().size() * ROW_H + 4;
        }

        private int rows() {
            int room = this.up() ? this.y - 4 : this.screenH - 4 - (this.y + this.rowH + 1);
            return Math.max(3, Math.min(SccFonts.ids().size(), (room - 4) / ROW_H));
        }

        private int listH() {
            return this.rows() * ROW_H + 4;
        }

        private int listY() {
            return this.up() ? this.y - 1 - this.listH() : this.y + this.rowH + 1;
        }

        private void clampScroll() {
            this.scroll = Math.max(0, Math.min(Math.max(0, this.fullH() - this.listH()), this.scroll));
        }

        boolean overList(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX < this.x + WIDTH
                    && mouseY >= this.listY() && mouseY < this.listY() + this.listH();
        }

        private String hovered(double mouseX, double mouseY) {
            if (this.overList(mouseX, mouseY)) {
                int index = (int) ((mouseY - this.listY() - 2.0 + this.scroll) / ROW_H);
                List<String> ids = SccFonts.ids();
                if (index >= 0 && index < ids.size()) {
                    return ids.get(index);
                }
            }
            return SccFonts.current();
        }

        void render(GuiGraphics graphics, int mouseX, int mouseY) {
            List<String> ids = SccFonts.ids();
            int listY = this.listY();
            int listH = this.listH();
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 300.0F);
            SccGui.panel(graphics, this.x - 2, listY - 2, WIDTH + 4, listH + 4, SccGui.BG);
            graphics.enableScissor(this.x, listY, this.x + WIDTH, listY + listH);
            String current = SccFonts.current();
            for (int index = 0; index < ids.size(); index++) {
                int rowY = listY + 2 + index * ROW_H - this.scroll;
                if (rowY + ROW_H >= listY && rowY <= listY + listH) {
                    boolean hover = this.overList(mouseX, mouseY) && mouseX < this.x + WIDTH - 6
                            && mouseY >= rowY && mouseY < rowY + ROW_H;
                    if (ids.get(index).equals(current)) {
                        graphics.fill(this.x, rowY, this.x + WIDTH - 6, rowY + ROW_H, SccGui.HEADER);
                    }
                    if (hover) {
                        graphics.fill(this.x, rowY, this.x + WIDTH - 6, rowY + ROW_H, SccGui.ROW_HOVER);
                    }
                    entry(graphics, ids.get(index), this.x + 3, rowY + 1, 138);
                }
            }
            graphics.disableScissor();
            SccGui.verticalScrollbar(graphics, this.x + WIDTH - 5, listY, listH, ids.size(), 1,
                    this.rows(), this.scroll / ROW_H);
            this.preview(graphics, this.hovered(mouseX, mouseY), listY, listH);
            graphics.pose().popPose();
        }

        private static void entry(GuiGraphics graphics, String fontId, int x, int y, int width) {
            Font font = Minecraft.getInstance().font;
            graphics.drawString(font, in(fontId, Component.literal("Aa")), x, y + 2, SccGui.ACCENT, false);
            line(graphics, in(fontId, Component.translatable("scc.settings.font." + fontId)),
                    x + 18, y + 2, width - 18, SccGui.TEXT);
        }

        private int previewX() {
            int x = this.x - 4 - WIDTH;
            if (x >= 2) {
                return x;
            }
            x = this.x + WIDTH + 6;
            return x + WIDTH <= Minecraft.getInstance().getWindow().getGuiScaledWidth() - 2 ? x : -1;
        }

        private void preview(GuiGraphics graphics, String fontId, int listY, int listH) {
            int previewX = this.previewX();
            if (previewX < 0) {
                return;
            }
            SccGui.panel(graphics, previewX - 2, listY - 2, WIDTH + 4, listH + 4, SccGui.BG);
            int textX = previewX + 6;
            int width = 138;
            int textY = listY + 5;
            line(graphics, in(fontId, Component.translatable("scc.settings.font." + fontId)),
                    textX, textY, width, SccGui.ACCENT);
            textY += 13;
            line(graphics, in(fontId, Component.translatable("block.scc.terminal")),
                    textX, textY, width, SccGui.TEXT);
            textY += 10;
            line(graphics, in(fontId, Component.literal("1,234 ")
                    .append(Component.translatable("block.minecraft.cobblestone"))), textX, textY, width, SccGui.TEXT);
            textY += 10;
            line(graphics, in(fontId, Component.literal("Il1 O0 5S 8B rn m")),
                    textX, textY, width, SccGui.MUTED);
            textY += 13;
            Font sccFont = SccFonts.font();
            List<FormattedCharSequence> hint = sccFont.split(
                    Component.translatable("scc.settings.font.hint"), width);
            int hintY = listY + listH - 3 - Math.min(2, hint.size()) * 10;
            for (int index = 0; index < Math.min(2, hint.size()); index++) {
                graphics.drawString(sccFont, hint.get(index), textX, hintY + index * 10, SccGui.MUTED, false);
            }
            List<FormattedCharSequence> about = sccFont.split(
                    Component.translatable("scc.settings.font." + fontId + ".about"), width);
            int room = Math.max(0, (hintY - 3 - textY) / 10);
            for (int index = 0; index < Math.min(room, about.size()); index++) {
                graphics.drawString(sccFont, about.get(index), textX, textY + index * 10, SccGui.TEXT, false);
            }
        }

        private static MutableComponent in(String fontId, MutableComponent text) {
            return text.withStyle(style -> style.withFont(SccFonts.location(fontId)));
        }

        private static void line(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
            Font font = Minecraft.getInstance().font;
            List<FormattedCharSequence> lines = font.split(text, width);
            if (!lines.isEmpty()) {
                graphics.drawString(font, lines.get(0), x, y, color, false);
            }
        }

        boolean click(double mouseX, double mouseY) {
            if (this.overList(mouseX, mouseY)) {
                String hovered = this.hovered(mouseX, mouseY);
                if (!hovered.equals(SccFonts.current())) {
                    SccFonts.select(hovered);
                }
                this.open = false;
                return true;
            }
            this.open = false;
            return false;
        }

        void scroll(double amount) {
            this.scroll -= (int) (amount * ROW_H * 2.0);
            this.clampScroll();
        }

        boolean key(int keyCode) {
            List<String> ids = SccFonts.ids();
            switch (keyCode) {
                case 256, 257, 335 -> this.open = false;
                case 262, 263, 264, 265 -> {
                    int direction = keyCode != 265 && keyCode != 263 ? 1 : -1;
                    int index = Math.floorMod(ids.indexOf(SccFonts.current()) + direction, ids.size());
                    SccFonts.select(ids.get(index));
                    int first = this.scroll / ROW_H;
                    if (index < first) {
                        this.scroll = index * ROW_H;
                    } else if (index >= first + this.rows()) {
                        this.scroll = (index - this.rows() + 1) * ROW_H;
                    }
                    this.clampScroll();
                }
                default -> {
                    return false;
                }
            }
            return true;
        }
    }
}
