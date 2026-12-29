package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * What the game was like when this app prepared it. The patched copy of its program and the data that the servers have read
 * fit that game and no other. So the app looks before every start whether all of it is still the same.
 */
final class Prepared {
    /** Beside the player's own keys, because only a copy that was made with these trusts the servers. */
    private static final String NOTE="prepared.txt";
    private static final String PATCHED="Game.patched.exe",ARCHIVE="Content.ggpk",INDEX="Bundles2/_.index.bin";

    static boolean known(File profile){return new File(profile,NOTE).isFile();}

    /** After setup: one line for each file, with its checksum, its size, its date and its name. */
    static void note(File profile,File client)throws IOException {
        StringBuilder all=new StringBuilder();
        List<String> names=new ArrayList<>(Arrays.asList(PATCHED,"PathOfExile.exe","PathOfExileSteam.exe"));
        // Some folders have no other program than this one.
        if(ClientFolder.program(client)>ClientFolder.original(client))names.add("Game.exe");
        boolean archive=new File(client,ARCHIVE).isFile();
        if(!archive)names.add(INDEX);
        for(String name:names){
            File file=new File(client,name);
            if(file.isFile())all.append(GameData.sum(file)).append(' ').append(file.length()).append(' ').append(file.lastModified()).append(' ').append(name).append('\n');
        }
        // It has up to 70 GB. The checksum that it keeps of itself is no sign of another game: nobody knows yet whether the
        // game changes that when it runs, and the servers read it anew with every start. One that somebody has put in its
        // place has the original login list.
        if(archive)all.append(' ').append(new File(client,ARCHIVE).length()).append(" 0 ").append(ARCHIVE).append('\n');
        File next=new File(profile,NOTE+".new");
        try(FileOutputStream out=new FileOutputStream(next)){out.write(all.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        Files.move(next.toPath(),new File(profile,NOTE).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    /** For a folder that a version before 0.7.0 has prepared. Takes it as it is now, unless that looks wrong. */
    static boolean adopt(File profile,File client)throws IOException {
        if(new File(client,PATCHED).length()<ClientFolder.program(client)||!LoginList.here(client))return false;
        note(profile,client);
        return true;
    }
    static void forget(File profile)throws IOException {Files.deleteIfExists(new File(profile,NOTE).toPath());}

    /** Null if everything is as it was, or what is different, for the player. */
    static String changed(File profile,File client)throws IOException {
        boolean moved=false;
        for(String line:Files.readAllLines(new File(profile,NOTE).toPath(),StandardCharsets.UTF_8)){
            String[] was=line.split(" ",4);
            if(!line.matches("[0-9a-f]* [0-9]{1,18} [0-9]{1,18} .+"))return "The app's note about the game folder cannot be read";
            File file=new File(client,was[3]);
            if(!file.isFile())return was[3]+" is not there any more";
            String now="";
            // The game may write behind the content of its archive. If there is less than before, something is missing.
            if(was[3].equals(ARCHIVE))now=file.length()<Long.parseLong(was[1])?"less":was[0];
            else if(!String.valueOf(file.length()).equals(was[1]))now="";
            // This one is going to run, so every byte of it counts. For the others the date tells that nobody has touched them.
            // On some memory cards that moves when the clocks change, and then their content decides.
            else if(!was[3].equals(PATCHED)&&String.valueOf(file.lastModified()).equals(was[2]))now=was[0];
            else{now=GameData.sum(file);moved|=!was[3].equals(PATCHED);}
            if(!now.equals(was[0]))return was[3]+" is not the same as when the folder was prepared";
        }
        if(!LoginList.here(client))return "The login list of the game does not lead to this device any more";
        if(moved)note(profile,client);
        return null;
    }
}
