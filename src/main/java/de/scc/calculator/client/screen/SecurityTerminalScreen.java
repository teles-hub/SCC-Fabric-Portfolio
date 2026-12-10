package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SecurityTerminalAcl;
import de.scc.calculator.network.SecurityTerminalBlockEntity;
import de.scc.calculator.network.SecurityTerminalMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 {@code SecurityScreen}.
 *
 * <p>Layout, the six-row list, right boxes, team glyph, remove cross,
 * scrollbar, add field, buttons, tooltips and keyboard handling mirror the
 * original 248x202 panel.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>The original is a standalone {@code SccPanelScreen} fed by
 *    {@code SecurityViewPayload} and edited through
 *    {@code SecurityEditPayload}. Fabric opens it as a menu
 *    ({@link SecurityTerminalMenu}), so it extends
 *    {@link SccContainerScreen} and reads the data straight from the
 *    terminal's {@link SecurityTerminalAcl} block entity.</li>
 *    <li>Edits are integer menu buttons: adding a name replays the text one
 *    character at a time ({@code CHAR_BASE}) because the port has no custom
 *    edit payload.</li>
 *    <li>{@code teamsOn}/{@code ownTeam}/{@code knownTeams} came from FTB
 *    Teams; the port resolves teams through the vanilla scoreboard, so teams
 *    are always available, the own team is the player's scoreboard team and
 *    the known teams are the scoreboard's team names.</li>
 *    <li>The original enabled flag is the server config; the port shows the
 *    terminal ACL's own {@code enabled} flag and, as in the original, the
 *    status line is not clickable.</li>
 *    <li>An empty team name field means "your own team" in the original; the
 *    port fills in the player's scoreboard team before sending it.</li>
 *    <li>{@code renderBackground} resolves to the container-screen version
 *    (dark gradient over the world) instead of the plain screen blur.</li>
 * </ul>
 */
public final class SecurityTerminalScreen extends SccContainerScreen<SecurityTerminalMenu> {
   private static final int PANEL_W = 248;
   private static final int PANEL_H = 202;
   private static final int HEADER_H = 18;
   private static final int STATUS_Y = 22;
   private static final int OWNER_Y = 44;
   private static final int DIVIDER_Y = 56;
   private static final int COLS_Y = 58;
   private static final int LIST_Y = 72;
   private static final int ROW_H = 14;
   private static final int ROWS = 6;
   private static final int ADD_Y = 162;
   private static final int ADD_H = 14;
   private static final int ADD_W = 178;
   private static final int ADD_BTN_W = 44;
   private static final int ADD_W_TEAMS = 118;
   private static final int ADD_BTN_W_TEAMS = 52;
   private static final int TEAM_INDENT = 11;
   private static final int FOOT_Y = 182;
   private static final int FOOT_H = 15;
   private static final int NAME_X = 10;
   private static final int NAME_W = 141;
   private static final int RIGHTS_X = 157;
   private static final int REMOVE_X = 220;
   private static final int REMOVE_SIZE = 12;
   private static final int SCROLL_X = 240;
   private final BlockPos pos;
   private boolean enabled;
   private String owner = "";
   private final List<SccSecurity.Trusted> entries = new ArrayList<>();
   private final List<SecurityTerminalScreen.Row> rows = new ArrayList<>();
   private boolean teamsOn;
   private String ownTeam = "";
   private List<String> knownTeams = List.of();
   private final List<SccButton> buttons = new ArrayList<>();
   private EditBox nameField;
   private int scroll;
   @Nullable
   private Component tip;
   private boolean layoutReady;
   private static final String[] TEAM_GLYPH = new String[]{".##..##.", ".##..##.", "........", "###..###", "###..###", "###..###", "........", "........"};

   public SecurityTerminalScreen(SecurityTerminalMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.pos = menu.pos();
      this.imageWidth = PANEL_W;
      this.imageHeight = PANEL_H;
      this.titleLabelX = -10000;
      this.titleLabelY = -10000;
      this.inventoryLabelX = -10000;
      this.inventoryLabelY = -10000;
      this.apply();
   }

   @Nullable
   private SecurityTerminalBlockEntity terminal() {
      return this.menu.terminal();
   }

   @Nullable
   private SecurityTerminalAcl acl() {
      SecurityTerminalBlockEntity terminal = this.terminal();
      return terminal == null ? null : terminal.acl();
   }

   /**
    * Reads the current access list into the screen model. Equivalent to the
    * original {@code apply(SecurityViewPayload)}: the payload is rebuilt on
    * the server after every edit, here the synced block entity is re-read.
    */
   private void apply() {
      SecurityTerminalAcl acl = this.acl();
      if (acl == null) {
         return;
      }
      this.enabled = acl.enabled();
      this.owner = acl.owner() == null ? "" : (acl.ownerName().isEmpty() ? acl.owner().toString() : acl.ownerName());
      this.entries.clear();

      for (SecurityTerminalAcl.Trusted entry : acl.trusted()) {
         this.entries.add(new SccSecurity.Trusted(entry.id(), entry.name(), entry.bits()));
      }

      boolean wasTeams = this.teamsOn;
      // FTB Teams is not part of the port; scoreboard teams always exist.
      this.teamsOn = true;
      this.ownTeam = this.ownTeam();
      this.knownTeams = this.knownTeams();
      this.rows.clear();

      for (SccSecurity.TeamTrust team : this.teams()) {
         this.rows.add(new SecurityTerminalScreen.Row(true, team.id(), team.name(), team.bits(), team.members(), team.count()));
      }

      for (SccSecurity.Trusted entry : this.entries) {
         this.rows.add(new SecurityTerminalScreen.Row(false, entry.id(), entry.name(), entry.bits(), "", 0));
      }

      this.clampScroll();
      if (wasTeams != this.teamsOn && this.layoutReady && this.minecraft != null) {
         this.init(this.minecraft, this.width, this.height);
      }
   }

   private List<SccSecurity.TeamTrust> teams() {
      List<SccSecurity.TeamTrust> teams = new ArrayList<>();
      SecurityTerminalAcl acl = this.acl();
      if (acl == null || this.minecraft == null || this.minecraft.level == null) {
         return teams;
      }
      for (SecurityTerminalAcl.TeamTrust team : acl.teams(this.minecraft.level)) {
         teams.add(new SccSecurity.TeamTrust(SecurityTerminalAcl.teamId(team.name()), team.name(),
               team.bits(), team.members(), team.count()));
      }
      return teams;
   }

   private String ownTeam() {
      if (this.minecraft == null || this.minecraft.player == null) {
         return "";
      }
      return this.minecraft.player.getTeam() == null ? "" : this.minecraft.player.getTeam().getName();
   }

   private List<String> knownTeams() {
      if (this.minecraft == null || this.minecraft.level == null) {
         return List.of();
      }
      List<String> names = new ArrayList<>(this.minecraft.level.getScoreboard().getTeamNames());
      names.sort(String::compareToIgnoreCase);
      return List.copyOf(names.subList(0, Math.min(names.size(), 24)));
   }

   private void clampScroll() {
      this.scroll = Math.max(0, Math.min(Math.max(0, this.rows.size() - 6), this.scroll));
   }

   @Override
   protected void init() {
      this.apply();
      super.init();
      String typed = this.nameField == null ? "" : this.nameField.getValue();
      this.nameField = new EditBox(this.font, this.leftPos + 10, this.topPos + 162, this.addW(), 14, Component.translatable(this.addHint()));
      this.nameField.setMaxLength(this.teamsOn ? 64 : 16);
      this.nameField.setValue(typed);
      this.addWidget(this.nameField);
      this.setInitialFocus(this.nameField);
      this.buttons.clear();
      if (this.teamsOn) {
         int buttonX = this.leftPos + 10 + 118 + 4;
         this.buttons
            .add(
               new SccButton(Component.translatable("scc.gui.security.addplayer").getString(), this::addTyped)
                  .bounds(buttonX, this.topPos + 162, 52, 14)
                  .icon("add")
                  .tooltip(Component.translatable("scc.gui.security.add.tip").getString())
            );
         this.buttons
            .add(
               new SccButton(Component.translatable("scc.gui.security.addteam").getString(), this::addTeam)
                  .bounds(buttonX + 52 + 2, this.topPos + 162, 52, 14)
                  .icon("add")
                  .tooltip(this.teamTip())
            );
      } else {
         this.buttons
            .add(
               new SccButton(Component.translatable("scc.gui.security.add").getString(), this::addTyped)
                  .bounds(this.leftPos + 248 - 10 - this.addBtnW(), this.topPos + 162, this.addBtnW(), 14)
                  .icon("add")
                  .tooltip(Component.translatable("scc.gui.security.add.tip").getString())
            );
      }

      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.security.refresh").getString(),
                  () -> this.send(SecurityTerminalMenu.REFRESH))
               .bounds(this.leftPos + 6, this.topPos + 182, 70, 15)
               .icon("cycle")
               .tooltip(Component.translatable("scc.gui.security.refresh.tip").getString())
         );
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.leftPos + 248 - 66, this.topPos + 182, 60, 15)
               .icon("close")
         );
      if (this.owner.isEmpty()) {
         SccButton claim = new SccButton(Component.translatable("scc.gui.security.claim").getString(),
               () -> this.send(SecurityTerminalMenu.CLAIM))
            .bounds(this.leftPos + 80, this.topPos + 182, 96, 15)
            .icon("flag")
            .tooltip(Component.translatable("scc.gui.security.claim.tip").getString());
         claim.alert = true;
         this.buttons.add(claim);
      }

      this.layoutReady = true;
   }

   private void send(int id) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
      }
   }

   private void addTyped() {
      if (this.nameField != null) {
         String name = this.nameField.getValue().trim();
         if (!name.isEmpty()) {
            this.sendName(SecurityTerminalMenu.ADD_PLAYER, name);
            this.nameField.setValue("");
         }
      }
   }

   private void addTeam() {
      if (this.nameField != null) {
         String name = this.nameField.getValue().trim();
         if (name.isEmpty()) {
            name = this.ownTeam;
         }
         if (name.isEmpty()) {
            return;
         }
         this.sendName(SecurityTerminalMenu.ADD_TEAM, name);
         this.nameField.setValue("");
      }
   }

   /**
    * Replaces the original {@code SecurityEditPayload.add}: the Fabric menu only
    * takes integers, so the name is cleared and replayed character by character.
    */
   private void sendName(int action, String name) {
      this.send(SecurityTerminalMenu.CLEAR_NAME);
      for (int i = 0; i < name.length(); i++) {
         this.send(SecurityTerminalMenu.CHAR_BASE + name.charAt(i));
      }
      this.send(action);
   }

   private int addW() {
      return this.teamsOn ? 118 : 178 - (this.addBtnW() - 44);
   }

   private int addBtnW() {
      int width = this.font.width(Component.translatable("scc.gui.security.add").getString()) + 24;
      return Math.max(44, Math.min(80, width));
   }

   private String addHint() {
      return this.teamsOn ? "scc.gui.security.addhint.teams" : "scc.gui.security.addhint";
   }

   private String teamTip() {
      StringBuilder tip = new StringBuilder(Component.translatable("scc.gui.security.addteam.tip").getString());
      tip.append('\n')
         .append(this.ownTeam.isEmpty()
            ? Component.translatable("scc.gui.security.addteam.none").getString()
            : Component.translatable("scc.gui.security.addteam.own", this.ownTeam).getString());
      if (!this.knownTeams.isEmpty()) {
         tip.append('\n').append(Component.translatable("scc.gui.security.addteam.known", String.join(", ", this.knownTeams)).getString());
      }
      return tip.toString();
   }

   @Override
   protected void containerTick() {
      super.containerTick();
      this.apply();
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      // The whole panel is drawn by sccRender; the original only asks for the
      // dark background here.
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.tip = null;
      this.renderBackground(graphics, mouseX, mouseY, partialTick);
      SccGui.panel(graphics, this.leftPos, this.topPos, PANEL_W, PANEL_H, SccGui.BG);
      SccGui.header(graphics, this.leftPos, this.topPos, PANEL_W, 18);
      graphics.drawString(this.font, this.title.getString(), this.leftPos + 10, this.topPos + 5, SccGui.ACCENT, false);
      this.renderStatus(graphics);
      graphics.drawString(
         this.font,
         Component.translatable("scc.gui.security.owner",
               this.owner.isEmpty() ? Component.translatable("scc.gui.security.owner.none") : this.owner).getString(),
         this.leftPos + 10,
         this.topPos + 44,
         SccGui.TEXT,
         false
      );
      SccGui.hLine(graphics, this.leftPos + 6, this.topPos + 56, PANEL_W - 12, SccGui.BORDER);
      this.renderColumns(graphics, mouseX, mouseY);
      this.renderList(graphics, mouseX, mouseY);
      SccGui.textField(
         graphics,
         this.font,
         this.nameField.getValue(),
         this.leftPos + 10,
         this.topPos + 162,
         this.addW(),
         14,
         this.nameField.isFocused(),
         Component.translatable(this.addHint()).getString()
      );

      for (SccButton button : this.buttons) {
         button.render(graphics, this.font, mouseX, mouseY);
         if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
            this.tip = Component.literal(button.tooltip);
         }
      }

      if (this.tip != null) {
         SccGui.tooltip(graphics, this.font, this.tip, mouseX, mouseY);
      }
   }

   private void renderStatus(GuiGraphics graphics) {
      MutableComponent text = Component.translatable(this.enabled ? "scc.gui.security.on" : "scc.gui.security.off");
      SccGui.wrapped(graphics, this.font, text, this.leftPos + 10, this.topPos + 22, PANEL_W - 20, 2,
            this.enabled ? SccGui.GOOD : SccGui.WARN);
   }

   private void renderColumns(GuiGraphics graphics, int mouseX, int mouseY) {
      graphics.drawString(
         this.font,
         Component.translatable(!this.teamsOn && this.rows.stream().noneMatch(SecurityTerminalScreen.Row::team)
               ? "scc.gui.security.players" : "scc.gui.security.players_teams").getString(),
         this.leftPos + 10,
         this.topPos + 58 + 2,
         SccGui.MUTED,
         false
      );

      for (SccSecurity.Right right : SccSecurity.Right.values()) {
         int x = this.leftPos + RightGlyphs.columnX(157, right);
         int y = this.topPos + 58;
         boolean hovered = over(mouseX, mouseY, x, y, 12, 12);
         RightGlyphs.draw(graphics, right, x + 2, y + 2, hovered ? SccGui.GLYPH : SccGui.MUTED);
         if (hovered) {
            this.tip = RightGlyphs.tip(right);
         }
      }
   }

   private void renderList(GuiGraphics graphics, int mouseX, int mouseY) {
      if (this.rows.isEmpty()) {
         SccGui.wrapped(
            graphics,
            this.font,
            Component.translatable(this.teamsOn ? "scc.gui.security.empty.teams" : "scc.gui.security.empty"),
            this.leftPos + 10,
            this.topPos + 72 + 4,
            PANEL_W - 20,
            3,
            SccGui.MUTED
         );
      } else {
         for (int i = 0; i < 6; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
               break;
            }

            SecurityTerminalScreen.Row row = this.rows.get(index);
            int y = this.topPos + 72 + i * 14;
            if ((index & 1) == 1) {
               graphics.fill(this.leftPos + 6, y, this.leftPos + PANEL_W - 6, y + 14, SccGui.ROW_ALT);
            }

            String name = row.name().isEmpty() ? row.id().toString() : row.name();
            if (row.team()) {
               boolean gone = row.count() < 0;
               drawTeamGlyph(graphics, this.leftPos + 10, y + 3, gone ? SccGui.MUTED : SccGui.ACCENT);
               String suffix = gone ? " (-)" : " (" + row.count() + ")";
               int suffixWidth = this.font.width(suffix);
               int nameWidth = 130 - suffixWidth;
               SccGui.clipped(graphics, this.font, name, this.leftPos + 10 + 11, y + 3, nameWidth,
                     gone ? SccGui.MUTED : SccGui.ACCENT);
               graphics.drawString(this.font, suffix, this.leftPos + 10 + 11 + Math.min(nameWidth, this.font.width(name)),
                     y + 3, SccGui.MUTED, false);
               if (over(mouseX, mouseY, this.leftPos + 10, y + 2, 141, 10)) {
                  this.tip = gone
                     ? Component.translatable("scc.gui.security.team.gone", name)
                     : Component.translatable("scc.gui.security.team.tip", name, row.count(),
                           row.members().isEmpty() ? "-" : row.members());
               }
            } else if (SccGui.clipped(graphics, this.font, name, this.leftPos + 10, y + 3, 141,
                  row.name().isEmpty() ? SccGui.MUTED : SccGui.TEXT)
                  && over(mouseX, mouseY, this.leftPos + 10, y + 2, 141, 10)) {
               this.tip = Component.literal(name);
            }

            for (SccSecurity.Right right : SccSecurity.Right.values()) {
               int x = this.leftPos + RightGlyphs.columnX(157, right);
               int boxY = y + 1;
               boolean hovered = over(mouseX, mouseY, x, boxY, 12, 12);
               RightGlyphs.box(graphics, right, x, boxY, (row.bits() & right.bit()) != 0, this.enabled, hovered);
               if (hovered) {
                  this.tip = RightGlyphs.tip(right);
               }
            }

            int removeX = this.leftPos + 220;
            boolean hoverRemove = over(mouseX, mouseY, removeX, y + 1, 12, 12);
            SccGui.inset(graphics, removeX, y + 1, 12, 12);
            SccGui.cross(graphics, removeX, y + 1, 12, hoverRemove ? SccGui.BAD : SccGui.MUTED);
            if (hoverRemove) {
               this.tip = Component.translatable("scc.gui.security.remove", name);
            }
         }

         SccGui.verticalScrollbar(graphics, this.leftPos + 240, this.topPos + 72, 84, this.rows.size(), 1, 6, this.scroll);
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

   private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
      return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton widget : this.buttons) {
         if (widget.click(mouseX, mouseY)) {
            return true;
         }
      }

      return this.clickedList(mouseX, mouseY) || super.sccMouseClicked(mouseX, mouseY, button);
   }

   private boolean clickedList(double mouseX, double mouseY) {
      for (int i = 0; i < 6; i++) {
         int index = this.scroll + i;
         if (index >= this.rows.size()) {
            break;
         }

         SecurityTerminalScreen.Row row = this.rows.get(index);
         int y = this.topPos + 72 + i * 14 + 1;

         for (SccSecurity.Right right : SccSecurity.Right.values()) {
            int x = this.leftPos + RightGlyphs.columnX(157, right);
            if (over(mouseX, mouseY, x, y, 12, 12)) {
               SccButton.clickSound();
               this.send(SecurityTerminalMenu.RIGHTS_BASE + index * 4 + right.acl().ordinal());
               return true;
            }
         }

         if (over(mouseX, mouseY, this.leftPos + 220, y, 12, 12)) {
            SccButton.clickSound();
            this.send(SecurityTerminalMenu.REMOVE_BASE + index);
            return true;
         }
      }

      return false;
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int max = Math.max(0, this.rows.size() - 6);
      this.scroll = Math.max(0, Math.min(max, this.scroll - (int)Math.signum(scrollY)));
      return true;
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if ((keyCode == 257 || keyCode == 335) && this.nameField != null && this.getFocused() == this.nameField) {
         this.addTyped();
         return true;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private record Row(boolean team, UUID id, String name, int bits, String members, int count) {
   }
}
