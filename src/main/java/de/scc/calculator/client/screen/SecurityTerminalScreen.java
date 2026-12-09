package de.scc.calculator.client.screen;

import de.scc.calculator.network.SecurityTerminalAcl;
import de.scc.calculator.network.SecurityTerminalBlockEntity;
import de.scc.calculator.network.SecurityTerminalMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Ownership and ACL editor for the Security Terminal. The layout follows the
 * original 248x202 panel: status, owner, a six-row list with one rights box per
 * right and a remove cross, and an add field at the bottom.
 */
public final class SecurityTerminalScreen extends AbstractContainerScreen<SecurityTerminalMenu> {
    private static final int PANEL_W = 248;
    private static final int PANEL_H = 202;
    private static final int LIST_Y = 72;
    private static final int ROW_H = 14;
    private static final int VISIBLE_ROWS = 6;
    private static final int RIGHTS_X = 157;
    private static final int RIGHTS_SPACING = 14;
    private static final int REMOVE_X = 220;
    private static final int ADD_Y = 162;
    private static final int ADD_W = 118;
    private static final String[] RIGHT_LETTERS = {"T", "P", "O", "B"};
    private static final String[] TEAM_GLYPH = {
            ".##..##.", ".##..##.", "........", "###..###",
            "###..###", "###..###", "........", "........"
    };

    private EditBox nameField;
    private int scroll;
    @Nullable private Component tip;

    public SecurityTerminalScreen(SecurityTerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = PANEL_W;
        imageHeight = PANEL_H;
        titleLabelX = -10_000;
        titleLabelY = -10_000;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Nullable
    private SecurityTerminalBlockEntity terminal() {
        return menu.terminal();
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void init() {
        super.init();
        nameField = new EditBox(font, leftPos + 10, topPos + ADD_Y, ADD_W, 14,
                Component.translatable("scc.gui.security.addhint.teams"));
        nameField.setMaxLength(SecurityTerminalMenu.MAX_NAME);
        addWidget(nameField);
        setFocused(nameField);

        addRenderableWidget(new SccStyledButton(leftPos + 132, topPos + ADD_Y, 52, 14,
                Component.translatable("scc.gui.security.addplayer"), b -> sendName(SecurityTerminalMenu.ADD_PLAYER)));
        addRenderableWidget(new SccStyledButton(leftPos + 186, topPos + ADD_Y, 52, 14,
                Component.translatable("scc.gui.security.addteam"), b -> sendName(SecurityTerminalMenu.ADD_TEAM)));
        addRenderableWidget(new SccStyledButton(leftPos + 6, topPos + 182, 70, 15,
                Component.translatable("scc.gui.security.refresh"), b -> send(SecurityTerminalMenu.REFRESH)));
        addRenderableWidget(new SccStyledButton(leftPos + PANEL_W - 66, topPos + 182, 60, 15,
                Component.translatable("scc.gui.report.close"), b -> onClose()));
        SccStyledButton claim = new SccStyledButton(leftPos + 80, topPos + 182, 96, 15,
                Component.translatable("scc.gui.security.claim"), b -> send(SecurityTerminalMenu.CLAIM));
        SecurityTerminalBlockEntity terminal = terminal();
        claim.active = terminal == null || terminal.acl().owner() == null;
        addRenderableWidget(claim);
    }

    private void sendName(int action) {
        String name = nameField == null ? "" : nameField.getValue().trim();
        if (name.isEmpty()) return;
        send(SecurityTerminalMenu.CLEAR_NAME);
        for (int i = 0; i < name.length(); i++) {
            send(SecurityTerminalMenu.CHAR_BASE + name.charAt(i));
        }
        send(action);
        nameField.setValue("");
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, PANEL_W, PANEL_H, SccGui.BG);
        SccGui.header(graphics, leftPos, topPos, PANEL_W, 18);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        tip = null;
        SecurityTerminalBlockEntity terminal = terminal();
        graphics.drawString(font, title, 10, 5, SccGui.ACCENT, false);
        boolean enabled = terminal == null || terminal.acl().enabled();
        SccGui.wrapped(graphics, font,
                Component.translatable(enabled ? "scc.gui.security.on" : "scc.gui.security.off"),
                10, 22, PANEL_W - 20, 2, enabled ? SccGui.GOOD : SccGui.WARN);
        if (over(mouseX, mouseY, 10, 22, PANEL_W - 20, 10)) {
            tip = Component.translatable("scc.gui.security.on");
        }
        String owner = terminal == null || terminal.acl().owner() == null ? "" : terminal.acl().ownerName();
        graphics.drawString(font, Component.translatable("scc.gui.security.owner",
                        owner.isEmpty() ? Component.translatable("scc.gui.security.owner.none") : owner).getString(),
                10, 44, SccGui.TEXT, false);
        SccGui.hLine(graphics, 6, 56, PANEL_W - 12, SccGui.BORDER);

        List<SecurityTerminalAcl.Row> rows = terminal == null ? List.of() : terminal.rows();
        boolean hasTeam = !rows.isEmpty() && rows.get(0).team();
        graphics.drawString(font, Component.translatable(hasTeam
                        ? "scc.gui.security.players_teams" : "scc.gui.security.players").getString(),
                10, 60, SccGui.MUTED, false);
        for (int i = 0; i < SecurityTerminalAcl.Right.values().length; i++) {
            int x = RIGHTS_X + i * RIGHTS_SPACING;
            boolean hovered = over(mouseX, mouseY, x, 58, 12, 12);
            graphics.drawString(font, RIGHT_LETTERS[i], x + 4, 60, hovered ? SccGui.TEXT : SccGui.MUTED, false);
            if (hovered) tip = Component.translatable(
                    "scc.gui.security.right." + SecurityTerminalAcl.Right.values()[i].id());
        }

        if (rows.isEmpty()) {
            SccGui.wrapped(graphics, font, Component.translatable("scc.gui.security.empty.teams"),
                    10, LIST_Y + 4, PANEL_W - 20, 3, SccGui.MUTED);
        } else {
            renderRows(graphics, rows, terminal != null && enabled, mouseX, mouseY);
            SccGui.verticalScrollbar(graphics, 240, LIST_Y, 84, rows.size(), 1, VISIBLE_ROWS, scroll);
        }

        if (nameField != null) {
            SccGui.textField(graphics, font, nameField.getValue(), 10, ADD_Y, ADD_W, 14,
                    nameField.isFocused(), Component.translatable("scc.gui.security.addhint.teams").getString());
        }
    }

    private void renderRows(GuiGraphics graphics, List<SecurityTerminalAcl.Row> rows, boolean enabled,
                            int mouseX, int mouseY) {
        for (int i = 0; i < VISIBLE_ROWS; i++) {
            int index = scroll + i;
            if (index >= rows.size()) break;
            SecurityTerminalAcl.Row row = rows.get(index);
            int y = LIST_Y + i * ROW_H;
            if ((index & 1) == 1) graphics.fill(6, y, PANEL_W - 6, y + ROW_H, SccGui.ROW_ALT);

            String name = row.name().isEmpty() ? row.id().toString() : row.name();
            if (row.team()) {
                boolean gone = row.count() < 0;
                drawTeamGlyph(graphics, 10, y + 3, gone ? SccGui.MUTED : SccGui.ACCENT);
                String suffix = gone ? " (-)" : " (" + row.count() + ")";
                SccGui.clipped(graphics, font, name, 21, y + 3, 120, gone ? SccGui.MUTED : SccGui.ACCENT);
                graphics.drawString(font, suffix, 21 + Math.min(120, font.width(name)), y + 3,
                        SccGui.MUTED, false);
                if (over(mouseX, mouseY, 10, y + 2, 141, 10)) {
                    tip = gone
                            ? Component.translatable("scc.gui.security.team.gone", name)
                            : Component.translatable("scc.gui.security.team.tip", name, row.count(),
                                    row.members().isEmpty() ? "-" : row.members());
                }
            } else {
                SccGui.clipped(graphics, font, name, 10, y + 3, 141, SccGui.TEXT);
                if (over(mouseX, mouseY, 10, y + 2, 141, 10)) tip = Component.literal(name);
            }

            for (int right = 0; right < SecurityTerminalAcl.Right.values().length; right++) {
                SecurityTerminalAcl.Right value = SecurityTerminalAcl.Right.values()[right];
                int x = RIGHTS_X + right * RIGHTS_SPACING;
                boolean hovered = over(mouseX, mouseY, x, y + 1, 12, 12);
                SccGui.inset(graphics, x, y + 1, 12, 12);
                boolean on = (row.bits() & value.bit()) != 0;
                graphics.drawString(font, RIGHT_LETTERS[right], x + 4, y + 3,
                        on ? (enabled ? SccGui.GOOD : SccGui.MUTED) : SccGui.MUTED, false);
                if (hovered) tip = Component.translatable("scc.gui.security.right." + value.id());
            }

            boolean hoverRemove = over(mouseX, mouseY, REMOVE_X, y + 1, 12, 12);
            SccGui.inset(graphics, REMOVE_X, y + 1, 12, 12);
            SccGui.cross(graphics, REMOVE_X, y + 1, 12, hoverRemove ? SccGui.BAD : SccGui.MUTED);
            if (hoverRemove) tip = Component.translatable("scc.gui.security.remove", name);
        }
    }

    private static void drawTeamGlyph(GuiGraphics graphics, int x, int y, int color) {
        for (int row = 0; row < TEAM_GLYPH.length; row++) {
            String line = TEAM_GLYPH[row];
            for (int column = 0; column < line.length(); column++) {
                if (line.charAt(column) == '#') {
                    graphics.fill(x + column, y + row, x + column + 1, y + row + 1, color);
                }
            }
        }
    }

    private boolean over(double mouseX, double mouseY, int relX, int relY, int width, int height) {
        return mouseX >= leftPos + relX && mouseX < leftPos + relX + width
                && mouseY >= topPos + relY && mouseY < topPos + relY + height;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (nameField != null && mouseX >= leftPos + 10 && mouseX < leftPos + 10 + ADD_W
                && mouseY >= topPos + ADD_Y && mouseY < topPos + ADD_Y + 14) {
            setFocused(nameField);
            nameField.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (button == 0) {
            if (over(mouseX, mouseY, 10, 22, PANEL_W - 20, 10)) {
                send(SecurityTerminalMenu.TOGGLE_ENABLED);
                return true;
            }
            List<SecurityTerminalAcl.Row> rows = terminal() == null ? List.of() : terminal().rows();
            for (int i = 0; i < VISIBLE_ROWS; i++) {
                int index = scroll + i;
                if (index >= rows.size()) break;
                SecurityTerminalAcl.Row row = rows.get(index);
                int y = LIST_Y + i * ROW_H + 1;
                for (int right = 0; right < SecurityTerminalAcl.Right.values().length; right++) {
                    int x = RIGHTS_X + right * RIGHTS_SPACING;
                    if (over(mouseX, mouseY, x, y, 12, 12)) {
                        SccButton.clickSound();
                        send(SecurityTerminalMenu.RIGHTS_BASE + index * 4 + right);
                        return true;
                    }
                }
                if (over(mouseX, mouseY, REMOVE_X, y, 12, 12)) {
                    SccButton.clickSound();
                    send(SecurityTerminalMenu.REMOVE_BASE + index);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= leftPos && mouseX < leftPos + PANEL_W
                && mouseY >= topPos + LIST_Y && mouseY < topPos + LIST_Y + VISIBLE_ROWS * ROW_H) {
            int rows = terminal() == null ? 0 : terminal().rows().size();
            int max = Math.max(0, rows - VISIBLE_ROWS);
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && nameField != null && nameField.isFocused()) {
            sendName(SecurityTerminalMenu.ADD_PLAYER);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (tip != null) SccGui.tooltip(graphics, font, tip, mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
