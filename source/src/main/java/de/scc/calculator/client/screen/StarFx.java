package de.scc.calculator.client.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Procedural drawing effects reconstructed from the original SCC 1.7.1
 * {@code StarFx}. All geometry, colors and animation constants are preserved;
 * only the NeoForge-specific "active" lookup was adapted to the Fabric port,
 * where each network block declares its own {@code active} property instead of
 * sharing one on a common base block entity.
 */
public final class StarFx {
    private static final Map<Integer, int[][]> RINGS = new HashMap<>();
    public static final int STAGE_TEXT = -1511947;
    public static final int STAGE_MUTED = -5984574;

    private StarFx() { }

    public static float time() {
        return (float) (Util.getMillis() % 3600000L) / 50.0F;
    }

    public static int argb(int color, float alpha) {
        return Math.max(0, Math.min(255, Math.round(alpha * 255.0F))) << 24 | color & 16777215;
    }

    public static int blend(int from, int to, float amount) {
        amount = Math.max(0.0F, Math.min(1.0F, amount));
        int result = 0;
        for (byte shift = 0; shift < 32; shift += 8) {
            int left = from >>> shift & 0xFF;
            int right = to >>> shift & 0xFF;
            result |= (Math.round(left + (right - left) * amount) & 0xFF) << shift;
        }
        return result;
    }

    public static void px(GuiGraphics graphics, int x, int y, int color) {
        graphics.fill(x, y, x + 1, y + 1, color);
    }

    public static void corners(GuiGraphics graphics, int x, int y, int width, int height, int length, int color) {
        graphics.fill(x, y, x + length, y + 1, color);
        graphics.fill(x, y, x + 1, y + length, color);
        graphics.fill(x + width - length, y, x + width, y + 1, color);
        graphics.fill(x + width - 1, y, x + width, y + length, color);
        graphics.fill(x, y + height - 1, x + length, y + height, color);
        graphics.fill(x, y + height - length, x + 1, y + height, color);
        graphics.fill(x + width - length, y + height - 1, x + width, y + height, color);
        graphics.fill(x + width - 1, y + height - length, x + width, y + height, color);
    }

    public static void frame(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x + 1, y + 15, x + width - 1, y + 16, argb(color, 0.45F));
        float time = time();
        int span = width - 2;
        int start = x + 1 + (int) (time * 1.2F % (span + 40)) - 20;
        for (int step = 0; step < 20; step++) {
            int at = start + step;
            if (at > x && at < x + width - 1) {
                float fade = 1.0F - Math.abs(step - 10) / 10.0F;
                graphics.fill(at, y + 15, at + 1, y + 16, argb(16777215, 0.55F * fade));
            }
        }
        corners(graphics, x + 2, y + 2, width - 4, height - 4, 5, argb(color, 0.6F));
    }

    public static void badge(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        if (text != null && !text.isEmpty()) {
            graphics.drawString(font, text, x - font.width(text), y, 0xFF000000 | color, false);
        }
    }

    static int[][] ringPoints(int radius) {
        return RINGS.computeIfAbsent(radius, key -> {
            Map<Long, int[]> points = new LinkedHashMap<>();
            int samples = Math.max(16, (int) Math.ceil((Math.PI * 2) * key * 2.0));
            for (int step = 0; step < samples; step++) {
                double angle = step * 2 * Math.PI / samples;
                int px = (int) Math.round(Math.sin(angle) * key);
                int py = (int) Math.round(-Math.cos(angle) * key);
                long id = (long) px << 32 ^ py & 4294967295L;
                points.putIfAbsent(id, new int[]{px, py, (int) Math.round(angle / (Math.PI * 2) * 1000.0)});
            }
            return points.values().toArray(new int[0][]);
        });
    }

    public static void ring(GuiGraphics graphics, int x, int y, int radius, int color) {
        for (int[] point : ringPoints(radius)) {
            px(graphics, x + point[0], y + point[1], color);
        }
    }

    public static void arc(GuiGraphics graphics, int x, int y, int radius, float from, float to, int color, float alpha) {
        int start = Math.round(from * 1000.0F);
        int end = Math.round(to * 1000.0F);
        for (int[] point : ringPoints(radius)) {
            int at = point[2];
            if (end > 1000 && at < start) {
                at += 1000;
            }
            if (at >= start && at <= end) {
                float progress = end == start ? 1.0F : (float) (at - start) / (end - start);
                px(graphics, x + point[0], y + point[1], argb(color, alpha * (0.25F + 0.75F * progress)));
            }
        }
    }

    public static void disc(GuiGraphics graphics, int x, int y, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int span = (int) Math.floor(Math.sqrt(Math.max(0.0, radius * radius - dy * dy + radius * 0.8)));
            graphics.fill(x - span, y + dy, x + span + 1, y + dy + 1, color);
        }
    }

    public static void glow(GuiGraphics graphics, int x, int y, int radius, int color, float intensity) {
        for (int r = radius; r > 0; r -= Math.max(1, radius / 5)) {
            disc(graphics, x, y, r, argb(color, intensity * 0.18F * (1.0F - (float) r / (radius + 1)) + 0.02F));
        }
    }

    public static void vGradient(GuiGraphics graphics, int x1, int y1, int x2, int y2, int top, int bottom) {
        int height = Math.max(1, y2 - y1);
        for (int y = y1; y < y2; y++) {
            graphics.fill(x1, y, x2, y + 1, blend(top, bottom, (float) (y - y1) / height));
        }
    }

    public static void star(GuiGraphics graphics, int x, int y, int size, int color) {
        px(graphics, x, y, color);
        if (size > 1) {
            int dim = (color >>> 24) * 3 / 5 << 24 | color & 16777215;
            for (int step = 1; step < size; step++) {
                px(graphics, x - step, y, dim);
                px(graphics, x + step, y, dim);
                px(graphics, x, y - step, dim);
                px(graphics, x, y + step, dim);
            }
        }
    }

    public static void starfield(GuiGraphics graphics, int x, int y, int width, int height, long seed, int count) {
        float time = time();
        Random random = new Random(seed * 31L + 7L);
        for (int index = 0; index < count; index++) {
            int sx = x + random.nextInt(Math.max(1, width));
            int sy = y + random.nextInt(Math.max(1, height));
            float twinkle = 0.5F + 0.5F * (float) Math.sin((time + index * 13) * 0.07F);
            float alpha = (50.0F + 160.0F * twinkle * random.nextFloat()) / 255.0F;
            int tint = random.nextInt(5) == 0 ? 10481919 : (random.nextInt(7) == 0 ? 16770984 : 16777215);
            if (random.nextInt(9) == 0) {
                star(graphics, sx, sy, 2, argb(tint, alpha));
            } else {
                px(graphics, sx, sy, argb(tint, alpha));
            }
        }
    }

    public static void stage(GuiGraphics graphics, int x, int y, int width, int height, int color, long seed) {
        SccGui.inset(graphics, x, y, width, height);
        vGradient(
                graphics, x + 1, y + 1, x + width - 1, y + height - 1,
                blend(-16447731, 0xFF000000 | color, 0.05F), blend(-16051680, 0xFF000000 | color, 0.16F)
        );
        starfield(graphics, x + 1, y + 1, width - 2, height - 2, seed, Math.max(6, width * height / 160));
    }

    public static void statusDot(GuiGraphics graphics, int x, int y, int color, boolean live) {
        float pulse = live ? 0.55F + 0.45F * (float) Math.sin(time() * 0.18F) : 0.35F;
        disc(graphics, x + 2, y + 2, 3, argb(color, 0.18F * pulse));
        disc(graphics, x + 2, y + 2, 2, argb(color, 0.95F));
        px(graphics, x + 1, y + 1, argb(16777215, 0.6F));
    }

    public static void glassBar(GuiGraphics graphics, int x, int y, int width, int height, float progress, int color) {
        SccGui.inset(graphics, x, y, width, height);
        int span = width - 2;
        int filled = Math.round(span * Math.max(0.0F, Math.min(1.0F, progress)));
        if (filled > 0) {
            vGradient(graphics, x + 1, y + 1, x + 1 + filled, y + height - 1,
                    blend(0xFF000000 | color, -1, 0.25F), blend(0xFF000000 | color, -16777216, 0.35F));
            int sheen = x + 1 + (int) (time() * 1.6F % (filled + 16)) - 8;
            for (int step = 0; step < 8; step++) {
                int at = sheen + step;
                if (at >= x + 1 && at < x + 1 + filled) {
                    graphics.fill(at, y + 1, at + 1, y + height - 1,
                            argb(16777215, 0.28F * (1.0F - Math.abs(step - 4) / 4.0F)));
                }
            }
        }
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, argb(16777215, 0.1F));
    }

    public static void sparks(GuiGraphics graphics, int x, int y, int color, float progress, int count, long seed) {
        if (!(progress < 0.0F) && !(progress > 1.0F)) {
            Random random = new Random(seed);
            for (int index = 0; index < count; index++) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                float distance = 6.0F + random.nextFloat() * 10.0F;
                int sx = x + (int) Math.round(Math.cos(angle) * distance * progress);
                int sy = y + (int) Math.round(Math.sin(angle) * distance * progress + 10.0F * progress * progress);
                px(graphics, sx, sy, argb(color, 1.0F - progress));
            }
        }
    }

    public static void wire(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int dx = Math.abs(x2 - x1);
        int dy = -Math.abs(y2 - y1);
        int sx = x1 < x2 ? 1 : -1;
        int sy = y1 < y2 ? 1 : -1;
        int error = dx + dy;
        for (int guard = 0; guard < 4000; guard++) {
            px(graphics, x1, y1, color);
            if (x1 == x2 && y1 == y2) {
                return;
            }
            int doubled = 2 * error;
            if (doubled >= dy) {
                error += dy;
                x1 += sx;
            }
            if (doubled <= dx) {
                error += dx;
                y1 += sy;
            }
        }
    }

    public static void ellipse(GuiGraphics graphics, int x, int y, int radiusX, int radiusY, int color) {
        int samples = Math.max(16, (int) Math.ceil((Math.PI * 2) * Math.max(radiusX, radiusY) * 1.5));
        int lastX = Integer.MIN_VALUE;
        int lastY = 0;
        for (int step = 0; step < samples; step++) {
            double angle = step * 2 * Math.PI / samples;
            int px = x + (int) Math.round(Math.sin(angle) * radiusX);
            int py = y + (int) Math.round(-Math.cos(angle) * radiusY);
            if (px != lastX || py != lastY) {
                px(graphics, px, py, color);
                lastX = px;
                lastY = py;
            }
        }
    }

    public static void ellipseFill(GuiGraphics graphics, int x, int y, int radiusX, int radiusY, int from, int to) {
        for (int layer = 4; layer >= 1; layer--) {
            float scale = layer / 4.0F;
            int rx = Math.max(1, Math.round(radiusX * scale));
            int ry = Math.max(1, Math.round(radiusY * scale));
            int color = blend(from, to, scale);
            for (int dy = -ry; dy <= ry; dy++) {
                double ratio = (double) dy / ry;
                int span = (int) Math.floor(rx * Math.sqrt(Math.max(0.0, 1.0 - ratio * ratio)));
                graphics.fill(x - span, y + dy, x + span + 1, y + dy + 1, color);
            }
        }
    }

    public static void pulseBeam(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color,
                                 float alpha, float speed, boolean pulse) {
        wire(graphics, x1, y1, x2, y2, argb(color, alpha * 0.32F));
        if (pulse) {
            int length = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
            if (length > 0) {
                float phase = time() * speed % 1.0F;
                for (int head = 0; head < 2; head++) {
                    float at = (phase + head / 2.0F) % 1.0F;
                    for (int step = -4; step <= 1; step++) {
                        float along = at + (float) step / length;
                        if (!(along < 0.0F) && !(along > 1.0F)) {
                            int px = x1 + Math.round((x2 - x1) * along);
                            int py = y1 + Math.round((y2 - y1) * along);
                            float fade = step != 0 && step != 1 ? 1.0F + step / 5.0F : 1.0F;
                            px(graphics, px, py, argb(blend(0xFF000000 | color, -1, 0.45F), alpha * fade));
                        }
                    }
                }
            }
        }
    }

    public static void bolt(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color,
                            float alpha, long seed, int jitter) {
        Random random = new Random(seed * -7046029254386353131L + 11L);
        double length = Math.hypot(x2 - x1, y2 - y1);
        if (!(length < 1.0)) {
            int segments = Math.max(2, (int) (length / 5.0));
            double normalX = -(y2 - y1) / length;
            double normalY = (x2 - x1) / length;
            int fromX = x1;
            int fromY = y1;
            for (int segment = 1; segment <= segments; segment++) {
                double along = (double) segment / segments;
                double offset = segment == segments ? 0.0
                        : (random.nextDouble() * 2.0 - 1.0) * jitter * Math.sin(Math.PI * along);
                int toX = (int) Math.round(x1 + (x2 - x1) * along + normalX * offset);
                int toY = (int) Math.round(y1 + (y2 - y1) * along + normalY * offset);
                wire(graphics, fromX + 1, fromY, toX + 1, toY, argb(color, alpha * 0.35F));
                wire(graphics, fromX, fromY + 1, toX, toY + 1, argb(color, alpha * 0.35F));
                wire(graphics, fromX, fromY, toX, toY, argb(blend(0xFF000000 | color, -1, 0.6F), alpha));
                fromX = toX;
                fromY = toY;
            }
        }
    }

    public static void flat(GuiGraphics graphics) {
        graphics.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    public static void itemAt(GuiGraphics graphics, ItemStack stack, float x, float y, float scale) {
        if (stack != null && !stack.isEmpty() && !(scale <= 0.01F)) {
            graphics.pose().pushPose();
            graphics.pose().translate(x - 8.0F * scale, y - 8.0F * scale, 0.0F);
            graphics.pose().scale(scale, scale, scale);
            graphics.renderItem(stack, 0, 0);
            graphics.pose().popPose();
            flat(graphics);
        }
    }

    public static boolean active(@Nullable BlockEntity entity) {
        if (entity == null) {
            return false;
        }
        BlockState state = entity.getBlockState();
        for (var property : state.getProperties()) {
            if (property instanceof BooleanProperty flag && "active".equals(flag.getName())) {
                return state.getValue(flag);
            }
        }
        return false;
    }

    public static int onStage(int color) {
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        int luminance = (red * 299 + green * 587 + blue * 114) / 1000;
        int solid = 0xFF000000 | color & 16777215;
        return luminance >= 130 ? solid : blend(solid, -1, 0.35F + (130 - luminance) / 260.0F);
    }

    public static void line(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int dx = Math.abs(x2 - x1);
        int dy = -Math.abs(y2 - y1);
        int sx = x1 < x2 ? 1 : -1;
        int sy = y1 < y2 ? 1 : -1;
        int error = dx + dy;
        for (int guard = 0; guard < 2000; guard++) {
            px(graphics, x1, y1, color);
            if (x1 == x2 && y1 == y2) {
                return;
            }
            int doubled = 2 * error;
            if (doubled >= dy) {
                error += dy;
                x1 += sx;
            }
            if (doubled <= dx) {
                error += dx;
                y1 += sy;
            }
        }
    }

    public static void beam(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color,
                            float alpha, float speed) {
        line(graphics, x1, y1, x2, y2, argb(color, alpha * 0.35F));
        int length = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (length > 0) {
            float phase = time() * speed % 1.0F;
            for (int head = 0; head < 3; head++) {
                float at = (phase + head / 3.0F) % 1.0F;
                for (int step = -3; step <= 3; step++) {
                    float along = at + (float) step / length;
                    if (!(along < 0.0F) && !(along > 1.0F)) {
                        int px = x1 + Math.round((x2 - x1) * along);
                        int py = y1 + Math.round((y2 - y1) * along);
                        px(graphics, px, py,
                                argb(blend(0xFF000000 | color, -1, 0.4F), alpha * (1.0F - Math.abs(step) / 4.0F)));
                    }
                }
            }
        }
    }

    public static void section(GuiGraphics graphics, Font font, String text, int x, int y, int right, int color) {
        int width = text != null && !text.isEmpty() ? font.width(text) : 0;
        if (width > 0) {
            graphics.drawString(font, text, x, y, 0xFF000000 | color, false);
        }
        int start = x + width + (width > 0 ? 4 : 0);
        if (start < right) {
            graphics.fill(start, y + 4, right, y + 5, argb(color, 0.35F));
            graphics.fill(start, y + 4, Math.min(right, start + 12), y + 5, argb(color, 0.7F));
        }
    }

    public static void plinth(GuiGraphics graphics, int x, int y, int radius, int color, float alpha) {
        graphics.fill(x - radius, y, x + radius, y + 2, -13879737);
        graphics.fill(x - radius, y, x + radius, y + 1, argb(color, 0.7F * alpha + 0.2F));
    }

    public static void bigItem(GuiGraphics graphics, ItemStack stack, float x, float y, float scale) {
        if (stack != null && !stack.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(x - 8.0F * scale, y - 8.0F * scale, 0.0F);
            graphics.pose().scale(scale, scale, scale);
            graphics.renderItem(stack, 0, 0);
            graphics.pose().popPose();
            flat(graphics);
        }
    }

    public static void emptyState(GuiGraphics graphics, Font font, int x, int y, int width, int height,
                                  String text, int color) {
        float time = time();
        List<FormattedCharSequence> lines = font.split(Component.literal(text), Math.max(40, width - 16));
        int textHeight = lines.size() * 10;
        int radius = Math.max(10, Math.min(22, (height - textHeight - 14) / 2));
        int centerX = x + width / 2;
        int centerY = y + Math.max(radius + 4, (height - textHeight - 8) / 2);
        glow(graphics, centerX, centerY, radius + 6, color, 0.35F);
        int points = 6;
        int[] xs = new int[points];
        int[] ys = new int[points];

        for (int index = 0; index < points; index++) {
            double angle = time * 0.01 + index * Math.PI * 2.0 / points + index % 2 * 0.35;
            double distance = radius * (index % 2 == 0 ? 1.0 : 0.62);
            xs[index] = centerX + (int) Math.round(Math.cos(angle) * distance);
            ys[index] = centerY + (int) Math.round(Math.sin(angle) * distance * 0.72);
        }

        for (int index = 0; index < points; index++) {
            int next = (index + 1) % points;
            int span = Math.max(Math.abs(xs[next] - xs[index]), Math.abs(ys[next] - ys[index]));
            for (int step = 1; step < span; step += 2) {
                px(graphics,
                        xs[index] + (xs[next] - xs[index]) * step / span,
                        ys[index] + (ys[next] - ys[index]) * step / span,
                        argb(color, 0.28F));
            }
        }

        for (int index = 0; index < points; index++) {
            float twinkle = 0.55F + 0.45F * (float) Math.sin(time * 0.09F + index * 1.7F);
            star(graphics, xs[index], ys[index], index % 2 == 0 ? 2 : 1,
                    argb(16777215, 0.5F + 0.5F * twinkle));
        }

        star(graphics, centerX, centerY, 3, argb(color, 0.85F));
        int lineY = centerY + (int) Math.round(radius * 0.72) + 10;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, centerX - font.width(line) / 2, lineY, SccGui.MUTED, false);
            lineY += 10;
        }
    }
}
