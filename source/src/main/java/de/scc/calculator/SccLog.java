package de.scc.calculator;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Port of SCC 1.7.1's log: appends to {@code logs/scc.log}, rolls to
 * {@code scc-old.log} past 2 MB and mirrors warnings/errors to the JUL bridge.
 *
 * <p>The class stays JDK-only on purpose: several test harnesses compile it
 * standalone without fabric-loader, SccConfig or SuperCoolCalculator.</p>
 */
public final class SccLog {
    private static final long MAX_BYTES = 2097152L;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final Logger LOGGER = Logger.getLogger("scc");
    private static Writer writer;
    private static boolean broken;
    private static long written;
    private static long lastFlush;

    private SccLog() {
    }

    public static void info(String category, String message) {
        if (detail() >= 1) {
            write("INFO ", category, message, null);
        }
    }

    public static void debug(String category, String message) {
        if (detail() >= 2) {
            write("DEBUG", category, message, null);
        }
    }

    public static void warn(String category, String message) {
        write("WARN ", category, message, null);
        LOGGER.log(Level.WARNING, "[SCC/" + category + "] " + message);
    }

    public static void error(String category, String message, Throwable error) {
        write("ERROR", category, message, error);
        LOGGER.log(Level.SEVERE, "[SCC/" + category + "] " + message, error);
    }

    public static void caught(String category, String message, Throwable error) {
        if (detail() >= 1) {
            write("WARN ", category, "swallowed at " + message, error);
        }
    }

    public static void block(String category, String message, Iterable<String> values) {
        write("INFO ", category, message, null);
        for (String value : values) {
            write("     ", category, "  " + value, null);
        }
        flush();
    }

    public static boolean on() {
        return detail() >= 1;
    }

    private static int detail() {
        // shortcut: SccConfig has no logToFile/logDetail in this port, so the 1.7.1
        // defaults (file on, detail 1) are fixed here; wire SccConfig when it gains them.
        return 1;
    }

    private static synchronized void write(String level, String category, String message, Throwable error) {
        if (!broken && detail() >= 0) {
            try {
                Writer out = writer();
                if (out == null) {
                    return;
                }

                StringBuilder line = new StringBuilder(160);
                line.append(LocalTime.now().format(TIME)).append(' ').append(level)
                        .append(" [").append(category).append("] ").append(message).append('\n');
                if (error != null) {
                    StringWriter trace = new StringWriter();
                    error.printStackTrace(new PrintWriter(trace));
                    line.append(trace).append('\n');
                }

                String text = line.toString();
                out.write(text);
                written = written + text.length();
                long now = System.currentTimeMillis();
                if (error != null || now - lastFlush > 2000L) {
                    out.flush();
                    lastFlush = now;
                }

                if (written > MAX_BYTES) {
                    roll();
                }
            } catch (Throwable failure) {
                broken = true;
            }
        }
    }

    private static Writer writer() throws IOException {
        if (writer != null) {
            return writer;
        }

        Path file = file();
        Files.createDirectories(file.getParent());
        written = Files.exists(file) ? Files.size(file) : 0L;
        writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return writer;
    }

    private static void roll() {
        try {
            if (writer != null) {
                writer.flush();
                writer.close();
                writer = null;
            }

            Path file = file();
            Files.move(file, file.resolveSibling("scc-old.log"), StandardCopyOption.REPLACE_EXISTING);
            written = 0L;
        } catch (Throwable failure) {
            broken = true;
        }
    }

    private static Path file() {
        return gameDir().resolve("logs").resolve("scc.log");
    }

    private static Path gameDir() {
        try {
            Class<?> loaderType = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object loader = loaderType.getMethod("getInstance").invoke(null);
            return (Path) loaderType.getMethod("getGameDir").invoke(loader);
        } catch (Throwable unavailable) {
            // shortcut: the JDK-only test harnesses ship no fabric-loader stub; a direct
            // import returns once all of them do.
            return Path.of(System.getProperty("user.dir", "."));
        }
    }

    public static void begin(String version) {
        broken = false;
        write("INFO ", "start", "================================================", null);
        write("INFO ", "start", "SCC " + version + "  -  " + LocalDate.now(), null);

        try {
            Class<?> loaderType = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object loader = loaderType.getMethod("getInstance").invoke(null);
            Collection<?> mods = (Collection<?>) loaderType.getMethod("getAllMods").invoke(loader);
            write("INFO ", "start", "Mods loaded: " + mods.size(), null);
            write("INFO ", "start", "JEI: " + loaderType.getMethod("isModLoaded", String.class).invoke(loader, "jei")
                    + ", EMI: " + loaderType.getMethod("isModLoaded", String.class).invoke(loader, "emi"), null);
        } catch (Throwable ignored) {
        }
    }

    public static synchronized void flush() {
        try {
            if (writer != null) {
                writer.flush();
            }
        } catch (Throwable ignored) {
        }
    }
}
