package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** The player's own folder with the Windows game. The app works in it where it is. */
final class ClientFolder {
    /** Holds everything the app adds beside the two copies of the game program that LocalExile makes. */
    static final String OWN="LocalExile";
    /** Any game program is far larger. Files under the same names can be a small launcher. */
    private static final long PROGRAM=16L<<20;
    private static final String[] ORIGINALS={"PathOfExile.exe","PathOfExileSteam.exe"};

    /** Refuses folders that LocalExile would take, or explain badly, although the game cannot run from them. */
    static void look(File folder)throws Stop {
        if(!folder.isDirectory())throw new Stop("The game folder is not there. Insert its memory card, or choose the folder again.");
        if(folder.list()==null)throw new Stop("The game folder cannot be read. Allow access to all files, then try again.");
        File archive=new File(folder,"Content.ggpk"),index=new File(folder,"Bundles2/_.index.bin");
        if(!archive.isFile()&&!index.isFile()){
            File[] inside=folder.listFiles(f->new File(f,"Content.ggpk").isFile()||new File(f,"Bundles2/_.index.bin").isFile());
            if(inside!=null&&inside.length>0)throw new Stop("The game is one folder further down. Choose the folder \""+inside[0].getName()+"\" itself.");
            throw new Stop("No game files here. Choose the folder that holds PathOfExile.exe and Content.ggpk, or Bundles2 for a Steam copy.");
        }
        // A wrong start of the Steam game leaves an empty archive, and then everything takes the folder for the other kind.
        if(archive.isFile()&&index.isFile()&&archive.length()<1L<<30)
            throw new Stop("Delete the small Content.ggpk in this folder. The Steam game made it by mistake, and it hides the real files.");
        if(new File(folder,"PathOfExileEGS.exe").isFile()&&program(folder)==0)throw new Stop("The Epic Games version cannot be used. The server needs the standalone or the Steam game.");
    }
    /**
     * LocalExile falls back to its own older copy when it does not know the original program. The game has then updated
     * itself, and the copy no longer fits the files beside it.
     *
     * @param program the file that LocalExile took the version from
     */
    static void unchanged(File folder,String program)throws Stop {
        if(!program.equals("Game.exe"))return;
        for(String name:ORIGINALS)if(new File(folder,name).length()>=PROGRAM)
            throw new Stop("The game in this folder has updated itself. The server runs 3.29.3c and 3.29.3d only.");
    }

    /** The size of the program that the game came with. When the game updates itself, this changes. */
    static long original(File folder){
        long size=0;
        for(String name:ORIGINALS)size+=new File(folder,name).length();
        return size;
    }
    /** The size of the game program, or 0 without one. Setup adds two copies of it. */
    static long program(File folder){
        long size=new File(folder,"Game.exe").length();
        for(String name:ORIGINALS)size=Math.max(size,new File(folder,name).length());
        return size;
    }
    /** How much of the two copies is not there yet. */
    static long missing(File folder){
        return Math.max(0,2*program(folder)-new File(folder,"Game.exe").length()-new File(folder,"Game.patched.exe").length());
    }

    static File own(File folder){return new File(folder,OWN);}
    /** Whether there is anything in this folder that undo takes out, also after a setup that was cut off. */
    static boolean changed(File folder){
        return LoginList.kept(folder).isFile()||new File(folder,"Game.patched.exe").isFile()
            ||new File(folder,"Game.exe").isFile()&&original(folder)>=PROGRAM||GameData.kept(folder)
            ||Winlator.file(folder).isFile()||WinlatorCheck.shortcut(folder).isFile();
    }
    /**
     * Takes out what setup has put in. The patched copy goes first: if this is cut off, no game starts any more, and it can
     * be repeated. Returns false if the login list stays, because it is not the one that setup has put there.
     */
    static boolean undo(File folder)throws IOException {
        Files.deleteIfExists(new File(folder,"Game.patched.exe").toPath());
        boolean whole=LoginList.restore(folder);
        // This is LocalExile's copy only where the game's own program is beside it.
        if(original(folder)>=PROGRAM)Files.deleteIfExists(new File(folder,"Game.exe").toPath());
        GameData.drop(folder);Winlator.clean(folder);
        return whole;
    }

    /**
     * The files that can explain a start of the game: its own log and settings, the logs of the graphics layer, the table of sessions, and
     * the newest that Winlator has written about one of our starts. Winlator writes two kinds, each only while its setting "Enable Wine
     * debug" or "Enable Winlator logcat" is on.
     *
     * @param storage the internal shared storage, where Winlator has its folder
     */
    static List<File> logs(File folder,File storage){
        List<File> found=new ArrayList<>();
        File game=new File(folder,"logs/Client.txt");
        if(game.isFile())found.add(game);
        File[] own=own(folder).listFiles(f->f.isFile()&&f.getName().endsWith(".log"));
        if(own!=null)Collections.addAll(found,own);
        for(String name:new String[]{SessionList.NAME,WinlatorCheck.RESULT,"game.settings"}){
            File file=new File(own(folder),name);
            if(file.isFile())found.add(file);
        }
        for(String kind:new String[]{"","_winlator"}){
            File[] winlator=new File(storage,"Winlator/logs").listFiles(f->f.isFile()&&f.getName().matches("(?:start|game[.]patched)"+kind+"_[0-9_-]+[.]txt"));
            if(winlator!=null&&winlator.length>0)found.add(Collections.max(Arrays.asList(winlator),Comparator.comparingLong(File::lastModified)));
        }
        return found;
    }
}
