package de.scc.calculator.client.screen;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Button decoration shared by the SCC screens, ported from SCC 1.6.5
 * {@code SccSettings}.
 *
 * <p>Every helper only mutates the given {@link SccButton}: icon, selection
 * state, label and tooltip lines. No platform-specific API is involved.</p>
 */
public final class SccSettings {
    private SccSettings() {
    }

    public static void redstone(SccButton button, int mode, String tipKey) {
        button.icon(switch (mode) {
            case 1 -> "rs_high";
            case 2 -> "rs_low";
            default -> "rs_ignore";
        });
        button.selected = false;
        button.dim = false;
        button.label = Component.translatable("scc.gui.transfer.redstone." + mode).getString();
        button.describe(
                Component.translatable("scc.gui.redstone.title"),
                Component.translatable("scc.gui.redstone.state." + Math.max(0, Math.min(2, mode))),
                Component.translatable(tipKey));
    }

    public static void filterList(SccButton button, boolean blacklist, String tipKey) {
        button.icon(blacklist ? "list_black" : "list_white");
        button.selected = false;
        button.dim = false;
        button.label = Component.translatable(blacklist
                ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist").getString();
        button.describe(
                Component.translatable("scc.gui.filter.title"),
                Component.literal(button.label),
                Component.translatable(tipKey));
    }

    public static void toggle(SccButton button, String icon, boolean on, String titleKey,
                              @Nullable String tipKey, String label) {
        button.icon(icon);
        button.toggled(on);
        button.label = label;
        button.describe(
                Component.translatable(titleKey),
                state(on),
                tipKey == null ? null : Component.translatable(tipKey));
    }

    public static Component state(boolean on) {
        return Component.translatable(on ? "scc.gui.state.on" : "scc.gui.state.off");
    }

    public static SccButton action(SccButton button, String icon, Component title,
                                   @Nullable Component tip) {
        button.icon(icon);
        button.describe(title, null, tip);
        return button;
    }
}
