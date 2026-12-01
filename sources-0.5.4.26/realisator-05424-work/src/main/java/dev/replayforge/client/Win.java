package dev.replayforge.client;

/** Fenêtre flottante de l'éditeur (position, taille, état d'ouverture et défilement de son contenu). */
public final class Win {
    public final String id, title;
    public int x, y, w;
    public final int baseWidth;
    public int h = 120;
    public boolean open;
    public double scroll; // scroll de la liste interne (joueurs / entités)
    public double contentScroll; // scroll du contenu de la fenêtre en petit écran

    public Win(String id, String title, int x, int y, int w) {
        this.id = id;
        this.title = title;
        this.x = x;
        this.y = y;
        this.w = w;
        this.baseWidth = w;
    }
}
