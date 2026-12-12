package de.scc.calculator.client.screen;

import de.scc.calculator.network.LogicPlan;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Thumbnail renderer of a logic plan, shared by the editor overlays and the guide. */
public final class LogicPreview {
    private LogicPreview() {
    }

    public static void draw(GuiGraphics graphics, Font font, LogicPlan plan, int x, int y,
                            int width, int height, long seed) {
        StarFx.stage(graphics, x, y, width, height, 11832575, seed);
        if (plan.nodes.isEmpty()) {
            String empty = Component.translatable("scc.logic.preview.empty").getString();
            graphics.drawString(font, empty, x + (width - font.width(empty)) / 2, y + height / 2 - 4, -5984574, false);
            return;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (LogicPlan.Node node : plan.nodes) {
            if (node.kind() != null) {
                minX = Math.min(minX, node.x);
                minY = Math.min(minY, node.y);
                maxX = Math.max(maxX, node.x + LogicEditorScreen.nodeW(node));
                maxY = Math.max(maxY, node.y + LogicEditorScreen.nodeH(node));
            }
        }
        if (minX == Integer.MAX_VALUE) {
            return;
        }
        float margin = 8.0F;
        float scale = Math.min((width - 2.0F * margin) / Math.max(1.0F, maxX - minX),
                (height - 2.0F * margin) / Math.max(1.0F, maxY - minY));
        scale = Math.min(scale, 0.9F);
        float originX = x + (width - (maxX - minX) * scale) / 2.0F - minX * scale;
        float originY = y + (height - (maxY - minY) * scale) / 2.0F - minY * scale;
        graphics.enableScissor(x + 1, y + 1, x + width - 1, y + height - 1);
        for (LogicPlan.Link link : plan.links) {
            LogicPlan.Node from = plan.node(link.from());
            LogicPlan.Node to = plan.node(link.to());
            if (from == null || to == null || from.kind() == null || to.kind() == null) {
                continue;
            }
            int x1 = Math.round(originX + (from.x + LogicEditorScreen.nodeW(from)) * scale);
            int y1 = Math.round(originY + LogicEditorScreen.portY(from, link.out()) * scale);
            int x2 = Math.round(originX + to.x * scale);
            int y2 = Math.round(originY + LogicEditorScreen.portY(to, link.in()) * scale);
            int color = LogicEditorScreen.kindRgb(from.kind().kind());
            int middle = (x1 + x2) / 2;
            StarFx.line(graphics, x1, y1, middle, y1, StarFx.argb(color, 0.85F));
            StarFx.line(graphics, middle, y1, middle, y2, StarFx.argb(color, 0.85F));
            StarFx.line(graphics, middle, y2, x2, y2, StarFx.argb(color, 0.85F));
        }
        for (LogicPlan.Node node : plan.nodes) {
            LogicPlan.Type type = node.kind();
            if (type == null) {
                continue;
            }
            int nx = Math.round(originX + node.x * scale);
            int ny = Math.round(originY + node.y * scale);
            int nw = Math.max(6, Math.round(LogicEditorScreen.nodeW(node) * scale));
            int nh = Math.max(5, Math.round(LogicEditorScreen.nodeH(node) * scale));
            int color = type.kind() == LogicPlan.Kind.NOTE
                    ? LogicEditorScreen.noteRgb(node) : LogicEditorScreen.kindRgb(type.kind());
            graphics.fill(nx + 1, ny + 2, nx + nw + 1, ny + nh + 2, 1426063360);
            graphics.fill(nx, ny, nx + nw, ny + nh, StarFx.argb(color, 0.75F));
            if (type.kind() == LogicPlan.Kind.NOTE) {
                graphics.fill(nx + 1, ny + 1, nx + nw - 1, ny + nh - 1, -266130890);
                graphics.fill(nx + 1, ny + 1, nx + 3, ny + nh - 1, StarFx.argb(color, 1.0F));
                float textScale = scale < 0.25F ? 0.0F : Math.max(0.5F, Math.min(0.75F, scale * 1.2F));
                if (textScale > 0.0F) {
                    List<FormattedCharSequence> lines = font.split(Component.literal(node.param("note")),
                            (int) ((nw - 8) / textScale));
                    graphics.pose().pushPose();
                    graphics.pose().translate(nx + 5, ny + 3, 0.0F);
                    graphics.pose().scale(textScale, textScale, 1.0F);
                    int visible = (int) ((nh - 4) / (10.0F * textScale));
                    for (int line = 0; line < Math.min(visible, lines.size()); line++) {
                        graphics.drawString(font, lines.get(line), 0, line * 10, -1186094, false);
                    }
                    graphics.pose().popPose();
                }
            } else {
                graphics.fill(nx + 1, ny + 1, nx + nw - 1, ny + nh - 1, -267118042);
                int header = Math.max(2, Math.round(14.0F * scale));
                graphics.fill(nx + 1, ny + 1, nx + nw - 1, ny + header, StarFx.blend(0xFF000000 | color, -16777216, 0.35F));
                int icon = Math.max(6, Math.min(12, Math.min(nh - header - 2, nw / 3)));
                if (nh - header - 2 >= 6) {
                    LogicEditorScreen.drawIcon(graphics, font, node.type, nx + 2, ny + header + 1, icon);
                }
                float textScale = scale < 0.25F ? 0.0F : Math.max(0.5F, Math.min(0.75F, scale * 1.2F));
                if (textScale > 0.0F && nw > 30) {
                    String name = Component.translatable("scc.logic.node." + node.type).getString();
                    graphics.pose().pushPose();
                    graphics.pose().translate(nx + 4 + icon,
                            ny + header + 1 + Math.max(0.0F, (icon - 10.0F * textScale) / 2.0F), 0.0F);
                    graphics.pose().scale(textScale, textScale, 1.0F);
                    SccGui.clipped(graphics, font, name, 0, 0, (int) ((nw - 7 - icon) / textScale), -1511947);
                    graphics.pose().popPose();
                }
            }
        }
        graphics.disableScissor();
    }
}
