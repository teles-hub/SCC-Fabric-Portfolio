package de.scc.calculator.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Amount-field maths: accepted characters, expression evaluation and the inline
 * result hint. Ported unchanged from the original SCC 1.6.5 terminal helpers.
 */
public final class AmountMath {
    public static final long INVALID = Long.MIN_VALUE;
    public static volatile int devModifiers = -1;

    private AmountMath() {
    }

    public static boolean allowed(char c) {
        return c >= '0' && c <= '9'
                || c == '+'
                || c == '-'
                || c == '*'
                || c == '/'
                || c == 'x'
                || c == 'X'
                || c == '('
                || c == ')'
                || c == ' '
                || c == '.'
                || c == ','
                || "kKmMgG".indexOf(c) >= 0;
    }

    public static boolean allowedText(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!allowed(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isExpression(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < '0' || c > '9') {
                return true;
            }
        }
        return false;
    }

    public static long eval(String text) {
        if (text == null) {
            return INVALID;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return INVALID;
        }
        try {
            Parser parser = new Parser(trimmed);
            double value = parser.expr();
            parser.skip();
            if (parser.pos != parser.text.length()) {
                return INVALID;
            } else if (Double.isNaN(value) || Double.isInfinite(value)) {
                return INVALID;
            } else if (value >= 9.0E15) {
                return 9000000000000000L;
            } else {
                return value <= -9.0E15 ? -9000000000000000L : Math.round(value);
            }
        } catch (RuntimeException e) {
            return INVALID;
        }
    }

    public static long clamped(String text, long min, long max, long fallback) {
        long value = eval(text);
        return value == INVALID ? fallback : Math.max(min, Math.min(max, value));
    }

    public static Component hint(String text, long min, long max) {
        if (!isExpression(text)) {
            return null;
        }
        long value = eval(text);
        if (value == INVALID) {
            return Component.translatable("scc.gui.amount.math.invalid");
        }
        long shown = Math.max(min, Math.min(max, value));
        return Component.translatable(value > max ? "scc.gui.amount.math.capped" : "scc.gui.amount.math.result",
                new Object[]{SccGui.num(shown)});
    }

    public static int drawHint(GuiGraphics graphics, Font font, String text, long min, long max, int right, int y) {
        Component hint = hint(text, min, max);
        if (hint == null) {
            return 0;
        }
        boolean invalid = eval(text) == INVALID;
        String line = hint.getString();
        int width = font.width(line);
        graphics.drawString(font, line, right - width, y, invalid ? -2072480 : -8399233, false);
        return width;
    }

    public static long wheelStep(boolean shift, boolean control, boolean substance) {
        if (devModifiers >= 0) {
            shift = (devModifiers & 1) != 0;
            control = (devModifiers & 2) != 0;
        }
        if (control) {
            return substance ? 10000L : 64L;
        } else if (shift) {
            return substance ? 1000L : 16L;
        } else {
            return 1L;
        }
    }

    public static long wheel(long value, double delta, long step, long min, long max) {
        if (delta == 0.0) {
            return Math.max(min, Math.min(max, value));
        }
        long next = value + (delta > 0.0 ? step : -step);
        return Math.max(min, Math.min(max, next));
    }

    private static boolean isNumberChar(char c) {
        return c >= '0' && c <= '9' || c == '.' || c == ',';
    }

    private static final class Parser {
        final String text;
        int pos;

        Parser(String text) {
            this.text = text;
        }

        void skip() {
            while (pos < text.length() && text.charAt(pos) == ' ') {
                pos++;
            }
        }

        double expr() {
            double value = term();
            while (true) {
                skip();
                if (pos >= text.length()) {
                    return value;
                }
                char c = text.charAt(pos);
                if (c == '+') {
                    pos++;
                    value += term();
                } else {
                    if (c != '-') {
                        return value;
                    }
                    pos++;
                    value -= term();
                }
            }
        }

        double term() {
            double value = factor();
            while (true) {
                skip();
                if (pos >= text.length()) {
                    return value;
                }
                char c = text.charAt(pos);
                if (c != '*' && c != 'x' && c != 'X') {
                    if (c != '/') {
                        return value;
                    }
                    pos++;
                    double divisor = factor();
                    if (divisor == 0.0) {
                        throw new ArithmeticException("div0");
                    }
                    value /= divisor;
                } else {
                    pos++;
                    value *= factor();
                }
            }
        }

        double factor() {
            skip();
            if (pos >= text.length()) {
                throw new IllegalStateException("end");
            }
            char c = text.charAt(pos);
            if (c == '+') {
                pos++;
                return factor();
            }
            if (c == '-') {
                pos++;
                return -factor();
            }
            if (c == '(') {
                pos++;
                double value = expr();
                skip();
                if (pos < text.length() && text.charAt(pos) == ')') {
                    pos++;
                    return value;
                } else {
                    throw new IllegalStateException(")");
                }
            } else {
                int start = pos;
                while (pos < text.length() && isNumberChar(text.charAt(pos))) {
                    pos++;
                }
                if (pos == start) {
                    throw new IllegalStateException("number");
                }
                String number = text.substring(start, pos);
                double multiplier = 1.0;
                if (pos < text.length()) {
                    char suffix = Character.toLowerCase(text.charAt(pos));
                    if (suffix == 'k') {
                        multiplier = 1000.0;
                    } else if (suffix == 'm') {
                        multiplier = 1000000.0;
                    } else if (suffix == 'g') {
                        multiplier = 1.0E9;
                    }
                    if (multiplier > 1.0) {
                        pos++;
                    }
                }
                if (multiplier == 1.0 && number.matches("[0-9]{1,3}([.,][0-9]{3})+")) {
                    number = number.replace(".", "").replace(",", "");
                } else {
                    number = number.replace(',', '.');
                }
                if (!number.matches("[0-9]+([.][0-9]+)?|[.][0-9]+")) {
                    throw new IllegalStateException("number");
                } else if (number.length() > 16) {
                    throw new IllegalStateException("long");
                } else {
                    return Double.parseDouble(number) * multiplier;
                }
            }
        }
    }
}
