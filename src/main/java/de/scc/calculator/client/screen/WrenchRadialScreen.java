package de.scc.calculator.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.SccClientRegistry;
import de.scc.calculator.client.SccFonts;
import de.scc.calculator.network.WrenchItem;
import de.scc.calculator.network.WrenchModes;
import de.scc.calculator.network.payload.WrenchModePayload;
import de.scc.calculator.registry.SccItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * Radial wrench-mode picker, ported from SCC 1.7.1.
 *
 * <p>The ring lists every item the wrench can lend its click to, twelve per
 * page, with the current mode highlighted. Holding the wrench key keeps it
 * open; releasing confirms the hovered wedge, and the scroll wheel pages.</p>
 *
 * <p>Omitted: the last "sky" wedge and its Constellation shortcut
 * (WrenchRadialScreen.java:83, 165-167, 229-230). In the original the network
 * tool was appended only as that shortcut, and
 * {@code ConstellationData}/{@code ConstellationView}/{@code ConstellationScreen}
 * are not part of the Fabric port; the ring therefore lists
 * {@link WrenchModes#all()} only.</p>
 */
public class WrenchRadialScreen extends Screen {
    private static final float INNER = 30.0F;
    private static final float OUTER = 68.0F;
    private static final float DEAD_ZONE = 22.0F;
    private static final int PER_PAGE = 12;

    private final List<Item> entries;
    private final List<ItemStack> icons = new ArrayList<>();
    private final InteractionHand hand;
    private final Item current;
    private boolean sawDown;
    private int page;
    private int hovered = -1;
    private boolean centre;
    private int ticks;

    private WrenchRadialScreen(List<Item> entries, InteractionHand hand, Item current) {
        super(Component.empty());
        this.entries = entries;
        this.hand = hand;
        this.current = current;

        for (Item item : entries) {
            this.icons.add(new ItemStack(item));
        }

        int index = entries.indexOf(current);
        this.page = index < 0 ? 0 : index / PER_PAGE;
    }

    @Override
    protected void init() {
        this.font = SccFonts.font();
        super.init();
    }

    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.screen != null) {
            return;
        }

        InteractionHand hand;
        if (player.getMainHandItem().getItem() instanceof WrenchItem) {
            hand = InteractionHand.MAIN_HAND;
        } else if (player.getOffhandItem().getItem() instanceof WrenchItem) {
            hand = InteractionHand.OFF_HAND;
        } else {
            return;
        }

        List<Item> entries = new ArrayList<>(WrenchModes.all());
        Item selected = WrenchModes.selected(player.getItemInHand(hand));
        minecraft.setScreen(new WrenchRadialScreen(entries, hand,
                selected == null ? SccItems.WRENCH.get() : selected));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int pages() {
        return Math.max(1, (this.entries.size() + PER_PAGE - 1) / PER_PAGE);
    }

    private int first() {
        return this.page * PER_PAGE;
    }

    private int count() {
        return Math.min(PER_PAGE, this.entries.size() - this.first());
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.ticks < 2 || this.minecraft == null) {
            return;
        }

        // 1.21.1 KeyMapping exposes no bound key; close on release after the key
        // was seen down, so an unbound key never closes the radial immediately.
        boolean down = SccClientRegistry.WRENCH_MENU != null && SccClientRegistry.WRENCH_MENU.isDown();
        if (down) {
            this.sawDown = true;
        } else if (this.sawDown) {
            this.confirm();
        }
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (SccClientRegistry.WRENCH_MENU.matches(keyCode, scanCode)) {
            this.confirm();
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) {
            return super.mouseClicked(x, y, button);
        }
        if (this.centre) {
            if (this.current != SccItems.WRENCH.get()) {
                this.send(SccItems.WRENCH.get());
            }
            this.onClose();
        } else {
            this.confirm();
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (SccClientRegistry.WRENCH_MENU.matchesMouse(button)) {
            this.confirm();
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (this.pages() > 1 && scrollY != 0.0) {
            this.page = Math.floorMod(this.page + (scrollY > 0.0 ? -1 : 1), this.pages());
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    private void confirm() {
        if (this.hovered >= 0) {
            Item chosen = this.entries.get(this.hovered);
            if (chosen != this.current) {
                this.send(chosen);
            }
        }
        this.onClose();
    }

    private void send(Item item) {
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }

        ItemStack held = this.minecraft.player.getItemInHand(this.hand);
        if (held.getItem() instanceof WrenchItem) {
            WrenchModes.select(held, item);
        }

        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        String mode = item != SccItems.WRENCH.get() && id != null ? id.toString() : "";
        PlatformNetworkClient.sendToServer(new WrenchModePayload(mode, this.hand == InteractionHand.OFF_HAND));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        float centreX = this.width / 2.0F;
        float centreY = this.height / 2.0F;
        int count = this.count();
        float step = 360.0F / count;
        this.hovered = this.indexAt(mouseX, mouseY, centreX, centreY, count, step);
        float dx = mouseX - centreX;
        float dy = mouseY - centreY;
        this.centre = dx * dx + dy * dy < DEAD_ZONE * DEAD_ZONE;

        for (int index = 0; index < count; index++) {
            int entry = this.first() + index;
            boolean hover = this.hovered == entry;
            boolean active = this.entries.get(entry) == this.current;
            int fill = hover ? SccGui.ACCENT & 0xFFFFFF | 0xE0000000
                    : (active ? SccGui.HEADER & 0xFFFFFF | 0xC0000000
                    : SccGui.PANEL & 0xFFFFFF | 0xB0000000);
            wedge(graphics, centreX, centreY, hover ? INNER - 2.0F : INNER, hover ? OUTER + 4.0F : OUTER,
                    index * step - step / 2.0F + 1.0F, index * step + step / 2.0F - 1.0F, fill);
        }

        graphics.flush();
        float iconRadius = 49.0F;

        for (int index = 0; index < count; index++) {
            int entry = this.first() + index;
            double angle = Math.toRadians(index * step);
            int x = Math.round(centreX + (float) Math.sin(angle) * iconRadius) - 8;
            int y = Math.round(centreY - (float) Math.cos(angle) * iconRadius) - 8;
            graphics.renderItem(this.icons.get(entry), x, y);
        }

        Component label;
        if (this.centre) {
            label = Component.translatable("scc.gui.wrench.default").withStyle(ChatFormatting.YELLOW);
        } else if (this.hovered >= 0) {
            label = this.icons.get(this.hovered).getHoverName();
        } else {
            int index = this.entries.indexOf(this.current) < 0 ? 0 : this.entries.indexOf(this.current);
            label = this.icons.get(index).getHoverName().copy().withStyle(ChatFormatting.DARK_GRAY);
        }

        boolean paged = this.pages() > 1;
        String pageLabel = paged ? this.page + 1 + " / " + this.pages() : "";
        int labelWidth = Math.max(this.font.width((FormattedText) label),
                paged ? this.font.width(pageLabel) : 0);
        graphics.fill((int) centreX - labelWidth / 2 - 4, (int) centreY - 7,
                (int) centreX + labelWidth / 2 + 4, (int) centreY + (paged ? 18 : 6),
                SccGui.BG & 0xFFFFFF | 0xD8000000);
        graphics.drawCenteredString(this.font, label, (int) centreX, (int) centreY - 4, SccGui.TEXT);
        if (paged) {
            graphics.drawCenteredString(this.font, pageLabel, (int) centreX, (int) centreY + 8, SccGui.MUTED);
        }

        int hidden = WrenchModes.hidden();
        if (hidden > 0) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("scc.gui.wrench.covered", hidden).getString(),
                    (int) centreX, this.height - 24, -7497813);
        }
    }

    private int indexAt(int mouseX, int mouseY, float centreX, float centreY, int count, float step) {
        float dx = mouseX - centreX;
        float dy = mouseY - centreY;
        if (dx * dx + dy * dy < DEAD_ZONE * DEAD_ZONE) {
            return -1;
        }

        double angle = Math.toDegrees(Math.atan2(dx, -dy));
        if (angle < 0.0) {
            angle += 360.0;
        }

        int index = (int) Math.round(angle / step) % count;
        return this.first() + index;
    }

    private static void wedge(GuiGraphics graphics, float centreX, float centreY,
                              float inner, float outer, float start, float end, int color) {
        Matrix4f matrix = graphics.pose().last().pose();
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.gui());
        int segments = Math.max(2, (int) Math.ceil((end - start) / 4.0F));
        float step = (end - start) / segments;

        for (int segment = 0; segment < segments; segment++) {
            double from = Math.toRadians(start + segment * step);
            double to = Math.toRadians(start + (segment + 1) * step);
            float fromSin = (float) Math.sin(from);
            float fromCos = (float) Math.cos(from);
            float toSin = (float) Math.sin(to);
            float toCos = (float) Math.cos(to);
            buffer.addVertex(matrix, centreX + fromSin * inner, centreY - fromCos * inner, 0.0F).setColor(color);
            buffer.addVertex(matrix, centreX + toSin * inner, centreY - toCos * inner, 0.0F).setColor(color);
            buffer.addVertex(matrix, centreX + toSin * outer, centreY - toCos * outer, 0.0F).setColor(color);
            buffer.addVertex(matrix, centreX + fromSin * outer, centreY - fromCos * outer, 0.0F).setColor(color);
        }
    }
}
