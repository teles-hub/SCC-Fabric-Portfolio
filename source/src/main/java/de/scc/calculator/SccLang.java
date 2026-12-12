package de.scc.calculator;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Translation helper that still resolves on a dedicated server, where the client
 * language files are absent: it falls back to the mod's own en_us table.
 */
public final class SccLang {
    private static Map<String, String> table;

    private SccLang() {
    }

    private static synchronized Map<String, String> table() {
        if (table != null) {
            return table;
        }

        Map<String, String> parsed = new HashMap<>(2048);
        try (InputStream stream = SccLang.class.getResourceAsStream("/assets/scc/lang/en_us.json")) {
            if (stream != null) {
                parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), parsed);
            } else {
                SccLog.warn("lang", "own language file not found in the jar - reports on a dedicated server will show raw keys");
            }
        } catch (Throwable error) {
            SccLog.caught("lang", "reading the own language file", error);
        }

        table = parsed;
        return table;
    }

    public static String tr(String key, Object... args) {
        MutableComponent component = Component.translatable(key, args);
        String translated = component.getString();
        if (!translated.equals(key)) {
            return translated;
        }

        String own = table().get(key);
        return own == null ? key : format(own, args);
    }

    public static Component trc(String key, Object... args) {
        return Component.literal(tr(key, args));
    }

    public static boolean has(String key) {
        return Language.getInstance().has(key) || table().containsKey(key);
    }

    /** Reads flat JSON string pairs; keys and values simply alternate, so structure is ignored. */
    private static void parse(String json, Map<String, String> into) {
        int index = 0;
        String key = null;

        while (index < json.length()) {
            char current = json.charAt(index);
            if (current != '"') {
                index++;
                continue;
            }

            StringBuilder value = new StringBuilder();
            index++;
            while (true) {
                if (index < json.length()) {
                    char ch = json.charAt(index);
                    if (ch == '\\' && index + 1 < json.length()) {
                        char escaped = json.charAt(index + 1);
                        switch (escaped) {
                            case 'n' -> value.append('\n');
                            case 'r' -> value.append('\r');
                            case 't' -> value.append('\t');
                            case 'u' -> {
                                if (index + 5 < json.length()) {
                                    value.append((char) Integer.parseInt(json.substring(index + 2, index + 6), 16));
                                    index += 4;
                                }
                            }
                            default -> value.append(escaped);
                        }
                        index += 2;
                        continue;
                    }

                    if (ch != '"') {
                        value.append(ch);
                        index++;
                        continue;
                    }
                }

                index++;
                if (key == null) {
                    key = value.toString();
                } else {
                    into.put(key, value.toString());
                    key = null;
                }
                break;
            }
        }
    }

    private static String format(String pattern, Object... args) {
        if (pattern.indexOf('%') < 0) {
            return pattern;
        }

        StringBuilder out = new StringBuilder(pattern.length() + 16);
        int next = 0;

        for (int index = 0; index < pattern.length(); index++) {
            char ch = pattern.charAt(index);
            if (ch != '%' || index + 1 >= pattern.length()) {
                out.append(ch);
                continue;
            }

            char kind = pattern.charAt(index + 1);
            if (kind == '%') {
                out.append('%');
                index++;
            } else if (kind == 's') {
                out.append(next < args.length ? String.valueOf(args[next++]) : "");
                index++;
            } else {
                int digits = index + 1;
                int position = 0;
                while (digits < pattern.length() && Character.isDigit(pattern.charAt(digits))) {
                    position = position * 10 + (pattern.charAt(digits) - '0');
                    digits++;
                }

                if (position > 0 && digits + 1 < pattern.length()
                        && pattern.charAt(digits) == '$' && pattern.charAt(digits + 1) == 's') {
                    out.append(position <= args.length ? String.valueOf(args[position - 1]) : "");
                    index = digits + 1;
                } else {
                    out.append(ch);
                }
            }
        }

        return out.toString();
    }
}
