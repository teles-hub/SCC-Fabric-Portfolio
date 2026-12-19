package de.scc.calculator.client.emi;

/**
 * EMI presence probe.
 *
 * <p>This is the only class of the EMI bridge that may be loaded when EMI is
 * absent: it names no {@code dev.emi} type, not even in a descriptor, only the
 * class name as a string. Every class with an EMI type in a method descriptor is
 * reached only after {@link #isPresent()} returned true.</p>
 */
public final class EmiProbe {
    private static final boolean PRESENT = probe();

    private EmiProbe() {
    }

    private static boolean probe() {
        try {
            Class.forName("dev.emi.emi.api.EmiApi");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isPresent() {
        return PRESENT;
    }
}
