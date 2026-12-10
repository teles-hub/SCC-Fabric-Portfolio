package de.scc.calculator.client;

import de.scc.calculator.network.LogicPlan;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.Nullable;

/**
 * File-backed library of saved logic plans plus the editor's panel preferences.
 *
 * <p>Ported from the original {@code LogicLibrary}; the NeoForge
 * {@code FMLPaths.CONFIGDIR} is Fabric's {@link FabricLoader#getConfigDir()}.</p>
 */
public final class LogicLibrary {
    private static final String EXT = ".txt";
    private static final int MAX_FILES = 500;
    public static boolean paletteOpen = true;
    public static boolean inspectorOpen = true;
    public static boolean inspectorAuto = true;
    private static boolean prefsLoaded;

    private LogicLibrary() {
    }

    public static Path dir() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("scc").resolve("logic_plans");
        try {
            Files.createDirectories(path);
        } catch (IOException ignored) {
        }
        return path;
    }

    public static List<Entry> list() {
        ArrayList<Entry> entries = new ArrayList<>();
        Path dir = dir();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXT))
                    .limit(MAX_FILES)
                    .forEach(file -> entries.add(read(file)));
        } catch (IOException ignored) {
        }
        entries.sort((left, right) -> Long.compare(right.modified(), left.modified()));
        return entries;
    }

    public static Entry read(Path file) {
        String fileName = file.getFileName().toString();
        String name = fileName.substring(0, fileName.length() - EXT.length());
        long modified = 0L;
        try {
            modified = Files.getLastModifiedTime(file).toMillis();
            if (Files.size(file) > 196608L) {
                return new Entry(name, file, "", 0, modified, null, "toolarge");
            }
            String content = Files.readString(file, StandardCharsets.UTF_8);
            String description = "";
            for (String line : content.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#")) {
                    String header = trimmed.substring(1).trim();
                    if (header.regionMatches(true, 0, "name:", 0, 5)) {
                        name = header.substring(5).trim();
                    } else if (header.regionMatches(true, 0, "description:", 0, 12)) {
                        description = header.substring(12).trim();
                    }
                }
            }
            LogicPlan.Unpacked unpacked = LogicPlan.unpack(content);
            if (unpacked.error() != null) {
                return new Entry(name, file, description, 0, modified, null, unpacked.error());
            }
            LogicPlan plan = LogicPlan.decode(unpacked.text());
            return plan == null
                    ? new Entry(name, file, description, 0, modified, null, "format")
                    : new Entry(name, file, description, plan.nodes.size(), modified, unpacked.text(), null);
        } catch (IOException | RuntimeException failure) {
            return new Entry(name, file, "", 0, modified, null, "read");
        }
    }

    public static String fileName(String name) {
        StringBuilder builder = new StringBuilder();
        for (char character : name.trim().toCharArray()) {
            if (!Character.isLetterOrDigit(character) && character != ' ' && character != '-'
                    && character != '_' && character != '.') {
                builder.append('_');
            } else {
                builder.append(character);
            }
            if (builder.length() >= 48) {
                break;
            }
        }
        String result = builder.toString().trim();
        while (result.startsWith(".")) {
            result = result.substring(1);
        }
        return result.isEmpty() ? "plan" : result;
    }

    public static boolean exists(String name) {
        return Files.exists(dir().resolve(fileName(name) + EXT));
    }

    @Nullable
    public static String save(String name, String description, LogicPlan plan) {
        if (name.isBlank()) {
            return "noname";
        }
        Path file = dir().resolve(fileName(name) + EXT);
        StringBuilder content = new StringBuilder();
        content.append("# SCC Logic Calculator plan - load it in the editor: Library\n");
        content.append("# name: ").append(oneLine(name)).append('\n');
        if (!description.isBlank()) {
            content.append("# description: ").append(oneLine(description)).append('\n');
        }
        content.append("# nodes: ").append(plan.nodes.size())
                .append(", links: ").append(plan.links.size()).append('\n');
        content.append(plan.encode());
        try {
            Files.writeString(file, content.toString(), StandardCharsets.UTF_8);
            return null;
        } catch (IOException failure) {
            return "write";
        }
    }

    private static String oneLine(String text) {
        return text.replace('\n', ' ').replace('\r', ' ').trim();
    }

    public static boolean delete(Entry entry) {
        try {
            return Files.deleteIfExists(entry.file());
        } catch (IOException failure) {
            return false;
        }
    }

    private static Path prefsFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("scc").resolve("logic_editor.txt");
    }

    public static void loadPrefs() {
        if (prefsLoaded) {
            return;
        }
        prefsLoaded = true;
        try {
            Path file = prefsFile();
            if (!Files.exists(file)) {
                return;
            }
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] parts = line.split("=", 2);
                if (parts.length == 2) {
                    boolean value = parts[1].trim().equals("true");
                    switch (parts[0].trim()) {
                        case "palette" -> paletteOpen = value;
                        case "inspector" -> inspectorOpen = value;
                        case "inspectorAuto" -> inspectorAuto = value;
                        default -> {
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    public static void savePrefs() {
        try {
            Path file = prefsFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file, "palette=" + paletteOpen + "\ninspector=" + inspectorOpen
                    + "\ninspectorAuto=" + inspectorAuto + "\n", StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public record Entry(String name, Path file, String description, int nodes, long modified,
                        @Nullable String text, @Nullable String error) {
    }
}
