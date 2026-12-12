package de.scc.calculator.client;

import de.scc.calculator.network.SccStorageBlock;

/**
 * Faithful port of the original {@code StorageSymbols} (SCC 1.7.1).
 *
 * <p>Holds the 10x10 pixel masks, the per-kind palette and the lock colour used
 * by {@code StorageFillRenderer} to draw the storage gauge. Each mask row is
 * exactly ten characters wide: {@code I} is the inner fill, {@code O} the
 * outline, {@code L} the lock glyph and {@code .} a transparent pixel.</p>
 *
 * <p>Adaptation: the original class (and its nested {@code Colours} record)
 * was package-private and lived in the same package as the renderer. In this
 * port the block-entity renderers live in
 * {@code de.scc.calculator.client.renderer}, so the class, its members and the
 * record are public; the data and the arithmetic are unchanged. There is no
 * NeoForge API in the original, so no replacement was needed.</p>
 */
public final class StorageSymbols {
    /** Column origin of the 10x10 mask in the renderer's 4 px grid. */
    public static final int X0 = 3;
    /** Row origin of the 10x10 mask in the renderer's 4 px grid. */
    public static final int Y0 = 4;

    private static final String[] ITEM = {
            "..........",
            ".OOOOOOOO.",
            "OIIIIIIIIO",
            "OIIIIIIIIO",
            "OOOOLLOOOO",
            "OIIILLIIIO",
            "OIIIIIIIIO",
            "OIIIIIIIIO",
            "OIIIIIIIIO",
            "OOOOOOOOOO"
    };

    private static final String[] FLUID = {
            "....OO....",
            "....OO....",
            "...OIIO...",
            "...OIIO...",
            "..OIIIIO..",
            ".OIIIIIIO.",
            ".OIIIIIIO.",
            ".OIIIIIIO.",
            "..OIIIIO..",
            "...OOOO..."
    };

    private static final String[] SOURCE = {
            "..LLLLLL..",
            "..LLLLLL..",
            "...O..O...",
            ".OOIIIIOO.",
            ".OIIIIIIO.",
            ".OIIIIIIO.",
            ".OIIIIIIO.",
            ".OIIIIIIO.",
            ".OOOOOOOO.",
            "..LLLLLL.."
    };

    private static final String[] ENERGY = {
            "....OOOOO.",
            "...OIIIO..",
            "..OIIIO...",
            ".OIIIOOOO.",
            "OIIIIIIIO.",
            "OOOOIIIO..",
            "...OIIO...",
            "..OIIO....",
            ".OIIO.....",
            ".OOO......"
    };

    private static final String[] CHEMICAL = {
            "...OOOO...",
            "....OO....",
            "....OO....",
            "...OIIO...",
            "...OIIO...",
            "..OIIIIO..",
            "..OIIIIO..",
            ".OIIIIIIO.",
            "OIIIIIIIIO",
            "OOOOOOOOOO"
    };

    private static final String[] SOUL = {
            "...O......",
            "..OIO.....",
            "..OIIO..O.",
            ".OIIIIOOIO",
            ".OIIIIIIIO",
            "OIIIIIIIIO",
            "OIILIILIIO",
            "OIIIIIIIIO",
            ".OIIIIIIO.",
            "..OOOOOO.."
    };

    private StorageSymbols() {
    }

    /**
     * Returns the mask for a storage kind. The array is shared and must be
     * treated as read-only, exactly like the original.
     */
    public static String[] mask(SccStorageBlock.Kind kind) {
        return switch (kind) {
            case ITEM -> ITEM;
            case FLUID -> FLUID;
            case SOURCE -> SOURCE;
            case ENERGY -> ENERGY;
            case CHEMICAL -> CHEMICAL;
            case SOUL -> SOUL;
        };
    }

    /** Lock colour for {@code row}; source and soul have fixed palettes. */
    public static int lock(SccStorageBlock.Kind kind, int row) {
        if (kind == SccStorageBlock.Kind.SOURCE) {
            return row == 1 || row == 9 ? 0xFFFFE98C : 0xFF4A4058;
        }
        if (kind == SccStorageBlock.Kind.SOUL) {
            return 0xFF0B1D22;
        }
        return colours(kind).surface();
    }

    /** Palette used by the renderer: fill, surface, empty and lock-line. */
    public static Colours colours(SccStorageBlock.Kind kind) {
        return switch (kind) {
            case ITEM -> new Colours(0xFFFFC445, 0xFFFFF0B8, 0xFF2A2214, 0xFFC98A2A);
            case FLUID -> new Colours(0xFF3C9DFF, 0xFFC4E8FF, 0xFF111D2C, 0xFF2F6FB8);
            case SOURCE -> new Colours(0xFFD64DFF, 0xFFF6C9FF, 0xFF22142A, 0xFF7FD0E0);
            case ENERGY -> new Colours(0xFFFFD83A, 0xFFFFF7C2, 0xFF262010, 0xFFB38F1C);
            case CHEMICAL -> new Colours(0xFF77F25A, 0xFFDCFFD0, 0xFF14231A, 0xFF9FC8D0);
            case SOUL -> new Colours(0xFF2DE0F0, 0xFFC9FBFF, 0xFF0B1D22, 0xFF178A99);
        };
    }

    /** ARGB palette; in the original this was a package-private record. */
    public record Colours(int fill, int surface, int empty, int line) {
    }
}
