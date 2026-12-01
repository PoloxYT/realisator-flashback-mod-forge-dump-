package dev.replayforge.edit;

public enum Interp {
    LINEAR, SMOOTH, HERMITE;

    public Interp next() {
        Interp[] v = values();
        return v[(ordinal() + 1) % v.length];
    }
}
