package de.scc.calculator.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Minimal bridge between {@link SccDesigns} and the current client theme.
 *
 * <p>It provides the {@link SccDesigns.DesignBridge} contract and owns the
 * sprite-variant lookup used by
 * {@link BlockDesignClient#remap(String, TextureAtlasSprite)}. The pixel swap
 * itself is delegated to {@link DesignSwap}.</p>
 *
 * <p>Not implemented here (pending): applying a light/dark GUI theme
 * ({@code SccTheme}). {@link #applyTheme(boolean)} only records the requested
 * mode.</p>
 */
public final class SccThemeBridge implements SccDesigns.DesignBridge {

    private static final SccThemeBridge INSTANCE = new SccThemeBridge();

    private static final de.scc.calculator.api.SccDesignHooks.Handler HOOKS =
            new de.scc.calculator.api.SccDesignHooks.Handler() {
                @Override public void registerTextures(String modId, String namespace, String lightRoot) {
                    SccDesigns.registerTextures(modId, namespace, lightRoot);
                }
                @Override public void onChange(java.util.function.Consumer<String> listener) {
                    SccDesigns.onChange(listener);
                }
                @Override public String current() { return SccDesigns.current(); }
                @Override public String applied() { return SccDesigns.applied(); }
                @Override public boolean lightGui(String design) { return SccDesigns.lightGui(design); }
                @Override public boolean darkBase(String design) { return SccDesigns.darkBase(design); }
                @Override public int[] palette(String design) {
                    SccDesigns.Design candidate = SccDesigns.byId(design);
                    return candidate != null && !SccDesigns.darkBase(design) ? SccDesigns.palette(candidate) : null;
                }
            };

    private volatile String applied = "dark";
    private volatile boolean light;

    private SccThemeBridge() {
    }

    /** Installs this bridge in {@link SccDesigns} and in the common API. */
    public static SccThemeBridge install() {
        SccDesigns.setBridge(INSTANCE);
        de.scc.calculator.api.SccDesignHooks.install(HOOKS);
        return INSTANCE;
    }

    @Override
    public String applied() {
        return applied;
    }

    @Override
    public boolean canShow(String design) {
        return DesignSwap.canShow(design);
    }

    @Override
    public void apply(String design) {
        applied = design == null ? "dark" : design;
        DesignSwap.apply(applied);
    }

    @Override
    public void applyTheme(boolean light) {
        this.light = light;
        // SccTheme is not part of the port yet; the requested mode is only recorded.
    }

    public boolean light() {
        return light;
    }

    /**
     * Looks up the {@code namespace:sccd/<design>/<path>} sprite in the block
     * atlas, or null when it does not exist. This is the hook used for block
     * and item sprite remapping.
     */
    @Nullable
    public static TextureAtlasSprite variant(String design, ResourceLocation location) {
        if (design == null || location == null) return null;
        TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager()
                .getAtlas(TextureAtlas.LOCATION_BLOCKS)
                .getSprite(ResourceLocation.fromNamespaceAndPath(
                        location.getNamespace(), "sccd/" + design + "/" + location.getPath()));
        return sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? null : sprite;
    }
}
