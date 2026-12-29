package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;

/** The data read from the game: kept beside it, brought back into a new installation, and never used for another version. */
public final class GameDataTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static final String[] NAMES={"client-constants.json","extract-stamps.json","game-files.zip"};
    private static File home;

    private static void extract(File data,String version)throws IOException {
        for(String name:NAMES)write(new File(data,name),name+" of "+version);
    }
    private static void write(File file,String text)throws IOException {ProfileStore.mkdir(file.getParentFile());Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static String read(File file)throws IOException {return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static List<String> names(File folder){
        String[] all=folder.list();
        List<String> found=new ArrayList<>(all==null?Collections.emptyList():Arrays.asList(all));
        Collections.sort(found);return found;
    }
    /** A new installation of the app. */
    private static File fresh()throws IOException {File data=Files.createTempDirectory(home.toPath(),"data").toFile();write(new File(data,"characters.db"),"mine");return data;}

    /** One that has read the archive. */
    private static File again(File client)throws IOException {File data=fresh();GameData.fit(data,client,"c");extract(data,"c");return data;}

    public static void main(String[] args)throws Exception {
        home=Files.createTempDirectory("e4-data").toFile();
        try{
            File client=new File(home,"game"),kept=new File(client,"LocalExile/extracted");
            write(new File(client,"Content.ggpk"),"archive");
            File index=new File(client,"Bundles2/_.index.bin");
            write(index,"index");
            File data=fresh();
            check(!GameData.fit(data,client,"c")&&names(data).equals(Arrays.asList("characters.db","game-version.txt")),"nothing to bring back");
            extract(data,"c");
            GameData.keep(data,client,"c");
            check(names(kept).equals(Arrays.asList("client-constants.json","contents.txt","extract-stamps.json","game-files.zip")),"kept "+names(kept));
            check(!GameData.fit(data,client,"c")&&read(new File(data,"game-files.zip")).equals("game-files.zip of c"),"its own data is good");

            // Preparing again changes nothing, so nothing is written again.
            FileTime old=FileTime.fromMillis(1000000000000L);
            for(File file:kept.listFiles())Files.setLastModifiedTime(file.toPath(),old);
            GameData.keep(data,client,"c");
            for(File file:kept.listFiles())check(Files.getLastModifiedTime(file.toPath()).equals(old),file+" was written again");

            File next=fresh();
            check(GameData.fit(next,client,"c"),"a new installation did not take the copy");
            for(String name:NAMES)check(read(new File(next,name)).equals(name+" of c"),name);
            check(read(new File(next,"characters.db")).equals("mine")&&next.list().length==5,"other files "+names(next));

            // Another version of the game, or the same as many files: neither the copy nor the app's own data fits.
            check(!GameData.fit(fresh(),client,"d"),"the copy of another version");
            check(!GameData.fit(data,client,"d")&&names(data).equals(Arrays.asList("characters.db","game-version.txt")),"data of another version stayed: "+names(data));
            // The same when a setup was cut off after it had read the game, and the game is another one afterwards.
            File cut=fresh();
            GameData.fit(cut,client,"x");extract(cut,"x");
            check(!GameData.fit(cut,client,"d")&&names(cut).equals(Arrays.asList("characters.db","game-version.txt")),"data of a cut-off setup stayed: "+names(cut));
            Files.move(new File(client,"Content.ggpk").toPath(),new File(client,"other").toPath());
            check(!GameData.fit(fresh(),client,"c"),"the copy of another layout");
            // Many files, and the same version with other contents. Their index tells that.
            File many=fresh();
            GameData.fit(many,client,"c");extract(many,"c");GameData.keep(many,client,"c");
            check(!GameData.fit(many,client,"c")&&names(many).size()==5&&GameData.fit(fresh(),client,"c"),"the same files");
            write(index,"another");
            check(!GameData.fit(fresh(),client,"c"),"the copy of other files");
            check(!GameData.fit(many,client,"c")&&names(many).size()==2,"data of other files stayed: "+names(many));
            // Older versions did not note the index. What they have read stays, and from then on the index counts.
            extract(many,"c");GameData.keep(many,client,"c");
            String kind=read(new File(kept,"contents.txt")).split("\n")[0];
            write(new File(many,"game-version.txt"),"c · files");write(new File(kept,"contents.txt"),read(new File(kept,"contents.txt")).replace(kind,"c · files"));
            check(!GameData.fit(many,client,"c")&&names(many).size()==5&&GameData.fit(fresh(),client,"c"),"data of an older version was dropped");
            GameData.keep(many,client,"c");write(index,"index");
            check(!GameData.fit(many,client,"c")&&names(many).size()==2,"the index was not noted");
            GameData.drop(client);
            Files.move(new File(client,"other").toPath(),new File(client,"Content.ggpk").toPath());
            GameData.keep(data=again(client),client,"c");

            // From the version of the app that knew nothing about this. Its data stays.
            File before=fresh();extract(before,"c");
            check(!GameData.fit(before,client,"d")&&names(before).size()==5,"data without a note was dropped");

            // A copy that is damaged, incomplete or without its list does not count, and leaves nothing behind.
            for(String name:NAMES){
                String good=read(new File(kept,name));
                write(new File(kept,name),good.replace('c','x'));
                next=fresh();check(!GameData.fit(next,client,"c")&&next.list().length==2,"damaged "+name+": "+names(next));
                Files.delete(new File(kept,name).toPath());
                check(!GameData.fit(next,client,"c")&&next.list().length==2,"missing "+name+": "+names(next));
                write(new File(kept,name),good);
            }
            String list=read(new File(kept,"contents.txt"));
            Files.delete(new File(kept,"contents.txt").toPath());
            next=fresh();check(!GameData.fit(next,client,"c")&&next.list().length==2,"copy without its list");
            extract(data=fresh(),"c");GameData.keep(data,client,"c");
            check(read(new File(kept,"contents.txt")).equals(list)&&GameData.fit(next,client,"c"),"the copy was not repaired");
            // A newer server reads more from the same game.
            write(new File(data,"game-files.zip"),"more");GameData.keep(data,client,"c");
            next=fresh();check(GameData.fit(next,client,"c")&&read(new File(next,"game-files.zip")).equals("more"),"the newer data was not kept");

            // Undo deletes nothing but these. A server for a PC can keep its characters in a folder beside them.
            write(new File(client,"LocalExile/data/characters.db"),"of the PC");
            check(GameData.kept(client),"not known as kept");
            GameData.drop(client);GameData.drop(client);
            check(!GameData.kept(client)&&!kept.exists()&&read(new File(client,"LocalExile/data/characters.db")).equals("of the PC"),"undo");
            GameData.keep(data,client,"c");write(new File(kept,"mine.txt"),"x");GameData.drop(client);
            check(names(kept).equals(Arrays.asList("mine.txt")),"undo deleted "+names(kept));
            System.out.println("Game data passed: kept, brought back, and refused when it is damaged or of another version");
        }finally{ProfileStore.remove(home);}
    }
}
