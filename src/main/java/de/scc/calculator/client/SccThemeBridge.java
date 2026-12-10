package de.scc.calculator.client;

import de.scc.calculator.client.screen.SccTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Bridge between {@link SccDesigns} and the client atlas/theme.
 *
 * <p>It provides the {@link SccDesigns.DesignBridge} contract: the pixel swap
 * is delegated to {@link DesignSwap} and the light/dark GUI palette to
 * {@link SccTheme}. It also owns the sprite-variant lookup used by
 * {@link BlockDesignClient#remap(String, TextureAtlasSprite)}.</p>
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
        return DesignSwap.applied();
    }

    @Override
    public boolean canShow(String design) {
        return DesignSwap.canShow(design);
    }

    @Override
    public void apply(String design) {
        DesignSwap.apply(design == null ? SccDesigns.DARK : design);
    }

    @Override
    public void applyTheme(boolean light) {
        SccTheme.apply(light);
    }

    public boolean light() {
        return SccTheme.isLight();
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
