package de.scc.calculator.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.scc.calculator.SuperCoolCalculator;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Faithful port of the original {@code PinStore}.
 *
 * <p>Fabric adaptation: {@code FMLPaths.CONFIGDIR.get()} becomes
 * {@link FabricLoader#getConfigDir()}.</p>
 */
public final class PinStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static PinStore INSTANCE;
    public static final int MAX = 9;
    public List<String> pinned = new ArrayList<>();

    public static PinStore get() {
        if (INSTANCE == null) {
            load();
        }

        return INSTANCE;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("scc-pins.json");
    }

    public static synchronized void load() {
        PinStore data = null;
        Path path = file();

        try {
            if (Files.exists(path)) {
                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    data = GSON.fromJson(reader, PinStore.class);
                }
            }
        } catch (Exception error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] pins could not be read.", error);
        }

        if (data == null) {
            data = new PinStore();
        }

        if (data.pinned == null) {
            data.pinned = new ArrayList<>();
        }

        while (data.pinned.size() > 9) {
            data.pinned.remove(data.pinned.size() - 1);
        }

        INSTANCE = data;
    }

    public static synchronized void save() {
        if (INSTANCE != null) {
            try {
                Path path = file();
                Files.createDirectories(path.getParent());

                try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                    GSON.toJson(INSTANCE, writer);
                }
            } catch (Exception error) {
                SuperCoolCalculator.LOGGER.warn("[SCC] pins could not be saved.", error);
            }
        }
    }

    public boolean contains(String key) {
        return key != null && this.pinned.contains(key);
    }

    public boolean toggle(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }

        if (this.pinned.remove(key)) {
            save();
            return false;
        }

        this.pinned.add(key);

        while (this.pinned.size() > 9) {
            this.pinned.remove(0);
        }

        save();
        return true;
    }

    public void remove(String key) {
        if (key != null && this.pinned.remove(key)) {
            save();
        }
    }
}
