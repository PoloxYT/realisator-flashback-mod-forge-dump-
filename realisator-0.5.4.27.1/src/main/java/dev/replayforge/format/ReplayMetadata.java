package dev.replayforge.format;

import java.util.ArrayList;
import java.util.List;

/** Contenu de metaData.json dans une archive .mcpr. */
public class ReplayMetadata {
    public boolean singleplayer;
    public String serverName = "";
    public String customServerName = "";
    public long duration;
    public long date;
    public String mcversion = "1.20.1";
    public String fileFormat = "MCPR";
    public int fileFormatVersion = 14;
    public int protocol = 763;
    public String generator = "Realisator 0.5.0";
    public int selfId = -1;
    public List<String> players = new ArrayList<>();
    /** ID global de BlockState -> nom stable, nécessaire aux mods dont les IDs diffèrent. */
    public List<String> blockStatePalette = new ArrayList<>();
    public List<String> itemPalette = new ArrayList<>();
}
