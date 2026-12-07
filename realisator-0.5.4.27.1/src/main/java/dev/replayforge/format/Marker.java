package dev.replayforge.format;

/** Marqueur posé pendant l'enregistrement : instant du replay (ms) + position de la caméra. */
public record Marker(long time, String name, double x, double y, double z, float yaw, float pitch) {}
