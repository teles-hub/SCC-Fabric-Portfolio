package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Faithful port of the original {@code SccSoundGate} playback logic.
 *
 * <p>The original intercepted NeoForge's {@code PlaySoundEvent} to mute SCC
 * sounds from the client config. Fabric has no equivalent event, so
 * {@link #allow(SoundInstance)} is called from {@code SoundEngineMixin} instead;
 * it applies the same master switch, mute map and star-sound switch, and the
 * same one-shot exemption for previews.</p>
 */
public final class SccSoundGate {
    @Nullable
    private static String preview;
    private static final Map<ResourceLocation, Long> LAST = new HashMap<>();

    private SccSoundGate() {
    }

    /**
     * Gate applied to every sound before the vanilla engine starts it.
     *
     * <p>{@code network_hum} additionally honours {@link SccConfig#networkHum}:
     * the original {@code NetworkHum} loop is not part of the Fabric port, so
     * the switch mutes the hum path here instead.</p>
     */
    public static boolean allow(SoundInstance sound) {
        ResourceLocation location = sound.getLocation();
        if (!"scc".equals(location.getNamespace())) {
            return true;
        }
        String path = location.getPath();
        if (path.equals(preview)) {
            preview = null;
            return true;
        }
        SccConfig config = SccConfig.get();
        if (!config.sounds) {
            return false;
        }
        if (config.isMuted(path)) {
            return false;
        }
        if ("network_hum".equals(path) && !config.networkHum) {
            return false;
        }
        return config.starSounds || !isStar(path);
    }

    public static boolean isStar(String path) {
        return path.startsWith("forge_") || path.startsWith("harvester_") || path.equals("lens_insert");
    }

    public static void preview(String path) {
        try {
            SoundEvent sound = BuiltInRegistries.SOUND_EVENT.get(
                    ResourceLocation.fromNamespaceAndPath("scc", path));
            if (sound == null) return;
            preview = path;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F, 0.8F));
        } catch (Throwable error) {
            SccLog.caught("gui", "preview " + path, error);
        }
    }

    public static void ui(SccHolder<SoundEvent> sound, float volume, float pitch) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null || minecraft.getSoundManager() == null) return;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound.get(), pitch, volume));
        } catch (Throwable error) {
            SccLog.caught("gui", "sound " + sound.getId(), error);
        }
    }

    public static void uiThrottled(SccHolder<SoundEvent> sound, float volume, float pitch, long interval) {
        long now = System.currentTimeMillis();
        Long last = LAST.get(sound.getId());
        if (last == null || now - last >= interval) {
            LAST.put(sound.getId(), now);
            ui(sound, volume, pitch);
        }
    }
}
