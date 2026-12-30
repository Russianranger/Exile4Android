package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** The player's own folder with the Windows game. The app works in it where it is. */
final class ClientFolder {
    /** Holds everything the app adds beside the two copies of the game program that LocalExile makes. */
    static final String OWN="LocalExile";
    /** Any game program is far larger. Files under the same names can be a small launcher. */
    private static final long PROGRAM=16L<<20;
    private static final String[] ORIGINALS={"PathOfExile.exe","PathOfExileSteam.exe"};
    /** What LocalExile makes of the program, the one with the player's own keys last. A LocalExile on a PC uses the same names. */
    private static final String COPY="Game.exe",PATCHED="Game.patched.exe";
    private static final String[] COPIES={COPY,PATCHED};
    /**
     * Which of the two are from this app, one in each line: its name, its size and its checksum. While setup is at work there
     * is only a dash behind the name. The file stays after undo, without any names.
     */
    private static final String MADE="made.txt",WORKING="-";
    /** Holds files of the same names that were there before. */
    private static final String KEPT="kept";

    /** Refuses folders that LocalExile would take, or explain badly, although the game cannot run from them. */
    static void look(File folder)throws Stop {
        if(!folder.isDirectory())throw new Stop("The game folder is not there. Insert its memory card, or choose the folder again.");
        if(folder.list()==null)throw new Stop("The game folder cannot be read. Allow access to all files, then try again.");
        if(Unpacking.partly(folder))throw new Stop("This game is not completely unpacked. Let the app finish that first, under Setup.");
        File archive=new File(folder,"Content.ggpk"),index=new File(folder,"Bundles2/_.index.bin");
        if(!archive.isFile()&&!index.isFile()){
            File[] inside=folder.listFiles(f->new File(f,"Content.ggpk").isFile()||new File(f,"Bundles2/_.index.bin").isFile());
            if(inside!=null&&inside.length>0)throw new Stop("The game is one folder further down. Choose the folder \""+inside[0].getName()+"\" itself.");
            File[] zips=folder.listFiles(f->f.getName().toLowerCase(Locale.ROOT).endsWith(".zip")&&f.length()>=1L<<30);
            if(zips!=null&&zips.length>0)throw new Stop("The game is still in the file \""+zips[0].getName()+"\". Press Unpack a ZIP instead.");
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
    /** How much space setup needs: for each of the two copies that is not there yet, or that is not from this app. */
    static long missing(File folder){
        Map<String,String> made=made(folder);
        long needed=0,size=program(folder);
        for(String name:COPIES){
            long there=new File(folder,name).length();
            // The only program of a folder is not copied under its own name.
            if(!name.equals(COPY)||original(folder)>=PROGRAM)needed+=older(folder,made)||made!=null&&made.containsKey(name)?Math.max(0,size-there):size;
        }
        return needed;
    }

    static File own(File folder){return new File(folder,OWN);}
    /** The files that this app has made, or null in a folder that no version since 0.7.0 has prepared. */
    private static Map<String,String> made(File folder){
        File list=new File(own(folder),MADE);
        if(!list.isFile())return null;
        Map<String,String> made=new TreeMap<>();
        try{
            if(list.length()<4096)for(String line:new String(Files.readAllBytes(list.toPath()),StandardCharsets.UTF_8).split("\n")){
                int end=line.indexOf(' ');
                if(end>0&&Arrays.asList(COPIES).contains(line.substring(0,end)))made.put(line.substring(0,end),line.substring(end+1).trim());
            }
        }catch(IOException unreadable){/* Then nothing here is ours, and undo leaves it alone. */}
        return made;
    }
    private static void write(File folder,Map<String,String> made)throws IOException {
        StringBuilder text=new StringBuilder("# Made by Exile4Android. Undo deletes these files as long as they are the same.\n");
        made.forEach((name,state)->text.append(name).append(' ').append(state).append('\n'));
        ProfileStore.mkdir(own(folder));
        File next=new File(own(folder),MADE+".new");
        try(FileOutputStream out=new FileOutputStream(next)){out.write(text.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        Files.move(next.toPath(),new File(own(folder),MADE).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    /** Versions before 0.7.0 kept no list, and replaced whatever had these names. What tells their folders is what they kept. */
    private static boolean older(File folder,Map<String,String> made){return made==null&&(LoginList.kept(folder).isFile()||GameData.kept(folder));}
    private static String state(File file)throws IOException {return file.length()+" "+GameData.sum(file);}
    private static boolean ours(File file,Map<String,String> made)throws IOException {
        String state=made==null?null:made.get(file.getName());
        return state!=null&&(state.equals(WORKING)||state.equals(state(file)));
    }
    /** Whether files are in the way that setup would put aside. Without a look into them, because that takes a second. */
    static boolean occupied(File folder){
        Map<String,String> made=made(folder);
        if(older(folder,made))return false;
        for(String name:COPIES)if(new File(folder,name).isFile()&&(made==null||!made.containsKey(name))&&(!name.equals(COPY)||original(folder)>=PROGRAM))return true;
        return false;
    }
    /**
     * Before setup, which would replace them without a word: puts files aside that have the names of LocalExile's copies and
     * are not from this app, or that somebody has changed since. Undo brings them back.
     *
     * @param program the file that LocalExile makes its copies of
     */
    static void claim(File folder,String program)throws IOException {
        Map<String,String> made=made(folder),next=new TreeMap<>();
        boolean older=older(folder,made);
        for(String name:COPIES){
            // The player's only program. LocalExile reads that one and leaves it where it is.
            if(name.equals(program))continue;
            File file=new File(folder,name);
            // Also if it is the very same as ours will be. A setup that is cut off would leave only half of it.
            if(file.isFile()&&!older&&!ours(file,made)){
                File kept=new File(own(folder),KEPT);
                ProfileStore.mkdir(kept);
                File to=new File(kept,name);
                for(int i=2;to.exists();i++)to=new File(kept,name+"."+i);
                if(!file.renameTo(to))throw new IOException("Not put aside");
            }
            next.put(name,WORKING);
        }
        write(folder,next);
    }
    /** After setup: what these files are like now. */
    static void claimed(File folder)throws IOException {
        Map<String,String> made=made(folder);
        if(made==null)return;
        for(String name:new ArrayList<>(made.keySet())){
            File file=new File(folder,name);
            if(file.isFile())made.put(name,state(file));else made.remove(name);
        }
        write(folder,made);
    }
    /** Whether there is anything in this folder that undo takes out, also after a setup that was cut off. */
    static boolean changed(File folder){
        Map<String,String> made=made(folder);
        if(made!=null&&!made.isEmpty()||LoginList.kept(folder).isFile()||GameData.kept(folder)||Winlator.file(folder).isFile()||WinlatorCheck.shortcut(folder).isFile())return true;
        for(String name:COPIES)if(new File(own(folder),KEPT+"/"+name).isFile())return true;
        return false;
    }
    /**
     * Takes out what setup has put in, and only that. The patched copy goes first: if this is cut off, no game starts any
     * more, and it can be repeated. Returns what stays all the same, for the player, or nothing.
     */
    static String undo(File folder)throws IOException {
        Map<String,String> made=made(folder);
        boolean older=older(folder,made);
        List<String> stays=new ArrayList<>();
        for(String name:new String[]{PATCHED,COPY}){
            File file=new File(folder,name);
            if(!file.isFile())continue;
            // An older version did not say so, but this is LocalExile's copy only where the game's own program is beside it.
            if(older?name.equals(PATCHED)||original(folder)>=PROGRAM:ours(file,made))Files.delete(file.toPath());
            else if(made!=null&&made.containsKey(name))stays.add(name+" stays, because somebody has changed it since it was made.");
        }
        if(!LoginList.restore(folder))stays.add("The login list stays as it is, because it is not the one that this app has put there.");
        GameData.drop(folder);
        // From here on nothing in this folder counts as ours, also if the rest has to be repeated.
        if(made!=null||older)write(folder,Collections.emptyMap());
        for(String name:COPIES){
            File aside=new File(own(folder),KEPT+"/"+name),place=new File(folder,name);
            if(aside.isFile()&&!place.exists()&&!aside.renameTo(place))throw new IOException("Not put back");
        }
        // Works only if it is empty.
        File kept=new File(own(folder),KEPT);
        String[] left=kept.delete()?null:kept.list();
        if(left!=null){Arrays.sort(left);stays.add("LocalExile/kept still holds "+String.join(" and ",left)+", because another file has that place.");}
        Winlator.clean(folder);
        return String.join(" ",stays);
    }

    /**
     * The files that can explain a start of the game: its own log and settings, the logs of the graphics layer, the table of
     * sessions, and the newest that Winlator has written about one of our starts. Winlator writes two kinds, each only while
     * its setting "Enable Wine debug" or "Enable Winlator logcat" is on.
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
