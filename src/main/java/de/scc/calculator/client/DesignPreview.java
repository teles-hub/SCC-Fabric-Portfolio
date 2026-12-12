package de.scc.calculator.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.SccLog;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 3D block preview used by the Design Brush screen, ported from the original
 * {@code DesignPreview}.
 *
 * <p>Resource lookup uses the Fabric mod container instead of NeoForge's
 * {@code ModList/IModFile}. Textures are loaded from the mod (or the bundled
 * light resourcepack), recoloured with the {@link SccDesigns} palette and
 * registered as dynamic textures. The model geometry is read from the shipped
 * block model JSONs.</p>
 *
 * <p>{@code ClassicDesign} is not ported: the classic design goes through the
 * palette recolour path instead of its dedicated pixel mapping. The preview is
 * independent from {@code DesignSwap}/the atlas, so it works while the atlas
 * swap is still pending.</p>
 */
final class DesignPreview {

    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();
    private static final Map<String, List<Face>> MODELS = new HashMap<>();
    @Nullable
    private static List<Face> scene;
    private static final Direction[] ALONG_X = new Direction[]{
            Direction.NORTH, Direction.SOUTH, Direction.UP, Direction.DOWN};

    private DesignPreview() {
    }

    @Nullable
    private static ResourceLocation texture(String design, String texture) {
        String key = design + "/" + texture;
        if (TEXTURES.containsKey(key)) {
            return TEXTURES.get(key);
        }
        ResourceLocation location = null;
        NativeImage image = load(design, texture);
        if (image != null) {
            location = ResourceLocation.fromNamespaceAndPath("scc", "design_preview/" + design + "/" + texture);
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
        }
        TEXTURES.put(key, location);
        return location;
    }

    static void release() {
        TextureManager manager = Minecraft.getInstance().getTextureManager();
        for (ResourceLocation location : TEXTURES.values()) {
            if (location != null) manager.release(location);
        }
        TEXTURES.clear();
    }

    @Nullable
    private static NativeImage load(String design, String texture) {
        try {
            Path path = resource(design, texture);
            NativeImage image;
            try (InputStream stream = Files.newInputStream(path)) {
                image = NativeImage.read(stream);
            }
            int width = image.getWidth();
            if (image.getHeight() > width) {
                NativeImage square = new NativeImage(width, width, true);
                for (int x = 0; x < width; x++) {
                    for (int y = 0; y < width; y++) {
                        square.setPixelRGBA(x, y, image.getPixelRGBA(x, y));
                    }
                }
                image.close();
                image = square;
            }
            SccDesigns.Design palette = SccDesigns.byId(design);
            if (palette != null) {
                recolor(image, palette, texture);
            }
            return image;
        } catch (RuntimeException | IOException error) {
            SccLog.caught("theme", "Design-Vorschau: " + texture + " fehlt", error);
            return null;
        }
    }

    private static Path resource(String design, String texture) throws IOException {
        String root = SccDesigns.darkBase(design) ? "" : "resourcepacks/scc_light/";
        String path = root + "assets/scc/textures/block/" + texture + ".png";
        return FabricLoader.getInstance().getModContainer("scc")
                .flatMap(container -> container.findPath(path))
                .orElseThrow(() -> new IOException("missing resource " + path));
    }

    private static void recolor(NativeImage image, SccDesigns.Design design, String texture) {
        if (ClassicDesign.ID.equals(design.id()) && ClassicDesign.applies(texture)) {
            int width = image.getWidth();
            int height = image.getHeight();
            int[] source = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) source[y * width + x] = image.getPixelRGBA(x, y);
            }
            int[] target = source.clone();
            if (ClassicDesign.recolor(source, target, width, texture)) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) image.setPixelRGBA(x, y, target[y * width + x]);
                }
                return;
            }
        }
        // Palette fallback for every other design and for textures the classic
        // mapping does not touch.
        int[] palette = SccDesigns.palette(design);
        Map<Integer, Integer> mapping = new HashMap<>();
        for (int index = 0; index < SccDesigns.KEYS.length; index++) {
            mapping.put(SccDesigns.KEYS[index], palette[index]);
        }
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getPixelRGBA(x, y);
                int swapped = (pixel & 0xFF) << 16 | pixel & 0xFF00 | pixel >> 16 & 0xFF;
                Integer target = mapping.get(swapped);
                if (target != null) {
                    image.setPixelRGBA(x, y, pixel & 0xFF000000
                            | (target & 0xFF) << 16 | target & 0xFF00 | target >> 16 & 0xFF);
                }
            }
        }
    }

    static void scene(GuiGraphics graphics, float x, float y, float width, float height, String design) {
        List<Face> faces = scene();
        if (faces.isEmpty() || width < 8.0F || height < 8.0F) {
            return;
        }
        Quaternionf rotation = new Quaternionf()
                .rotationXYZ((float) Math.toRadians(30.0), (float) Math.toRadians(225.0), 0.0F);
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        Vector3f point = new Vector3f();
        for (Face face : faces) {
            for (int corner = 0; corner < 8; corner++) {
                point.set(
                                (corner & 1) == 0 ? face.from.x : face.to.x,
                                (corner & 2) == 0 ? face.from.y : face.to.y,
                                (corner & 4) == 0 ? face.from.z : face.to.z)
                        .div(16.0F);
                rotation.transform(point);
                minX = Math.min(minX, point.x);
                maxX = Math.max(maxX, point.x);
                minY = Math.min(minY, point.y);
                maxY = Math.max(maxY, point.y);
            }
        }
        float scale = Math.min(width / (maxX - minX), height / (maxY - minY));
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x + width / 2.0F - (minX + maxX) / 2.0F * scale,
                y + height / 2.0F + (minY + maxY) / 2.0F * scale, 400.0F);
        pose.scale(scale, -scale, scale);
        pose.mulPose(rotation);
        Lighting.setupFor3DItems();
        MultiBufferSource.BufferSource buffers = graphics.bufferSource();
        PoseStack.Pose last = pose.last();
        for (Face face : faces) {
            ResourceLocation texture = texture(design, face.texture);
            if (texture != null) {
                quad(buffers.getBuffer(RenderType.entityCutout(texture)), last, face);
            }
        }
        graphics.flush();
        pose.popPose();
    }

    private static void quad(VertexConsumer consumer, PoseStack.Pose pose, Face face) {
        float x0 = face.from.x / 16.0F;
        float y0 = face.from.y / 16.0F;
        float z0 = face.from.z / 16.0F;
        float x1 = face.to.x / 16.0F;
        float y1 = face.to.y / 16.0F;
        float z1 = face.to.z / 16.0F;
        float[][] corners = switch (face.dir) {
            case DOWN -> new float[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}};
            case UP -> new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case NORTH -> new float[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}};
            case SOUTH -> new float[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}};
            case WEST -> new float[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}};
            case EAST -> new float[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}};
            default -> throw new MatchException(null, null);
        };
        int rotation = face.rotation / 90;
        for (int corner = 0; corner < 4; corner++) {
            int index = (corner + rotation) % 4;
            float u = (index != 0 && index != 1 ? face.uv[2] : face.uv[0]) / 16.0F;
            float v = (index != 0 && index != 3 ? face.uv[3] : face.uv[1]) / 16.0F;
            consumer.addVertex(pose, corners[corner][0], corners[corner][1], corners[corner][2])
                    .setColor(255, 255, 255, 255)
                    .setUv(u, v)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(15728880)
                    .setNormal(pose, face.dir.getStepX(), face.dir.getStepY(), face.dir.getStepZ());
        }
    }

    private static List<Face> scene() {
        if (scene != null) {
            return scene;
        }
        List<Face> faces = new ArrayList<>();
        List<Face> storage = model("item_storage_yellow_star");
        faces.addAll(storage);
        for (Face face : model("processing_calculator")) {
            faces.add(moved(face, 32.0F));
        }
        Vector3f from = new Vector3f(16.0F, 6.0F, 6.0F);
        Vector3f to = new Vector3f(32.0F, 10.0F, 10.0F);
        for (Direction direction : ALONG_X) {
            faces.add(new Face(from, to, direction, "cable",
                    new float[]{0.0F, 0.0F, 16.0F, 4.0F}, 0));
        }
        float depth = eastDepth(storage);
        if (depth > 0.2F) {
            float whole = Math.min(1.0F, depth);
            float rest = depth - whole;
            if (rest > 0.01F) {
                Vector3f restFrom = new Vector3f(16.0F - rest, 6.0F, 6.0F);
                Vector3f restTo = new Vector3f(16.0F, 10.0F, 10.0F);
                for (Direction direction : ALONG_X) {
                    faces.add(new Face(restFrom, restTo, direction, "cable",
                            new float[]{0.0F, 0.0F, rest, 4.0F}, 0));
                }
            }
            Vector3f socketFrom = new Vector3f(16.0F - depth, 5.0F, 5.0F);
            Vector3f socketTo = new Vector3f(16.0F - rest, 11.0F, 11.0F);
            faces.add(new Face(socketFrom, socketTo, Direction.EAST, "cable_socket",
                    new float[]{5.0F, 5.0F, 11.0F, 11.0F}, 0));
            for (Direction direction : ALONG_X) {
                faces.add(new Face(socketFrom, socketTo, direction, "cable_socket",
                        new float[]{0.0F, 0.0F, 6.0F, whole}, 0));
            }
        }
        scene = faces;
        return faces;
    }

    private static float eastDepth(List<Face> faces) {
        float depth = -1.0F;
        for (Face face : faces) {
            if (face.dir == Direction.EAST && face.from.y < 8.0F && face.to.y > 8.0F
                    && face.from.z < 8.0F && face.to.z > 8.0F) {
                depth = Math.max(depth, face.to.x);
            }
        }
        return depth < 0.0F ? 0.0F : 16.0F - depth;
    }

    private static Face moved(Face face, float offset) {
        return new Face(new Vector3f(face.from).add(offset, 0.0F, 0.0F),
                new Vector3f(face.to).add(offset, 0.0F, 0.0F),
                face.dir, face.texture, face.uv, face.rotation);
    }

    private static List<Face> model(String name) {
        return MODELS.computeIfAbsent(name, key -> {
            List<Face> faces = new ArrayList<>();
            try {
                Path path = FabricLoader.getInstance().getModContainer("scc")
                        .flatMap(container -> container.findPath(
                                "assets/scc/models/block/" + key + ".json"))
                        .orElseThrow(() -> new IOException("missing model " + key));
                JsonObject json;
                try (BufferedReader reader = Files.newBufferedReader(path)) {
                    json = JsonParser.parseReader(reader).getAsJsonObject();
                }
                JsonObject textures = json.has("textures")
                        ? json.getAsJsonObject("textures") : new JsonObject();
                for (JsonElement element : json.getAsJsonArray("elements")) {
                    JsonObject object = element.getAsJsonObject();
                    Vector3f from = vec(object.getAsJsonArray("from"));
                    Vector3f to = vec(object.getAsJsonArray("to"));
                    for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("faces").entrySet()) {
                        Direction direction = Direction.byName(entry.getKey());
                        JsonObject face = entry.getValue().getAsJsonObject();
                        String texture = resolve(textures, face.get("texture").getAsString());
                        if (direction != null && texture != null) {
                            float[] uv = face.has("uv")
                                    ? floats(face.getAsJsonArray("uv"))
                                    : autoUv(from, to, direction);
                            int rotation = face.has("rotation") ? face.get("rotation").getAsInt() : 0;
                            faces.add(new Face(from, to, direction, texture, uv, rotation));
                        }
                    }
                }
            } catch (RuntimeException | IOException error) {
                SccLog.caught("theme", "Design-Vorschau: Modell " + key + " fehlt", error);
            }
            return faces;
        });
    }

    @Nullable
    private static String resolve(JsonObject textures, String reference) {
        String value = reference;
        for (int depth = 0; depth < 8 && value != null && value.startsWith("#"); depth++) {
            JsonElement element = textures.get(value.substring(1));
            value = element == null ? null : element.getAsString();
        }
        if (value == null) {
            return null;
        }
        int index = value.indexOf("block/");
        return index < 0 ? null : value.substring(index + 6);
    }

    private static float[] autoUv(Vector3f from, Vector3f to, Direction direction) {
        return switch (direction) {
            case DOWN -> new float[]{from.x, 16.0F - to.z, to.x, 16.0F - from.z};
            case UP -> new float[]{from.x, from.z, to.x, to.z};
            case NORTH -> new float[]{16.0F - to.x, 16.0F - to.y, 16.0F - from.x, 16.0F - from.y};
            case SOUTH -> new float[]{from.x, 16.0F - to.y, to.x, 16.0F - from.y};
            case WEST -> new float[]{from.z, 16.0F - to.y, to.z, 16.0F - from.y};
            case EAST -> new float[]{16.0F - to.z, 16.0F - to.y, 16.0F - from.z, 16.0F - from.y};
            default -> throw new MatchException(null, null);
        };
    }

    private static Vector3f vec(JsonArray array) {
        return new Vector3f(array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat());
    }

    private static float[] floats(JsonArray array) {
        float[] values = new float[array.size()];
        for (int index = 0; index < values.length; index++) {
            values[index] = array.get(index).getAsFloat();
        }
        return values;
    }

    private record Face(Vector3f from, Vector3f to, Direction dir, String texture, float[] uv, int rotation) {
    }
}
