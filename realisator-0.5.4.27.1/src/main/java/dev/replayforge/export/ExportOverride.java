package dev.replayforge.export;

/** Taille de rendu forcée pendant un export (lue par WindowMixin). 0 = désactivé. */
public final class ExportOverride {
    public static volatile int width = 0;
    public static volatile int height = 0;

    private ExportOverride() {}
}
