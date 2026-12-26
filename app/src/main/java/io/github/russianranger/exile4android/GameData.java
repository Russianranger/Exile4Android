package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/**
 * The data that LocalExile has read out of the game. That takes minutes at full load, so a copy stays in the game folder
 * for the next installation of the app. LocalExile only knows the format of these files, not which version of the game they
 * came from, so this also takes care that they belong to the game that is there now.
 */
final class GameData {
    /** The last one is LocalExile's own note that the others are complete. */
    private static final String[] FILES={"client-constants.json","game-files.zip","extract-stamps.json"};
    /** Not "data": LocalExile for a PC keeps its characters under that name, and its folder can lie in the game folder too. */
    private static final String ORIGIN="game-version.txt",HOME="extracted",LIST="contents.txt";
    /** What has to stay free beside the game after the copy, which takes about 120 MB. */
    private static final long SPACE=256L<<20;

    /** What the files depend on: the version, and whether the game is one archive or many files. */
    private static String origin(File client,String version){return version+(new File(client,"Content.ggpk").isFile()?" · archive":" · files");}

    /** Before setup: drops what belongs to another version, and brings back what an earlier installation has read. */
    static boolean fit(File data,File client,String version)throws IOException {
        ProfileStore.mkdir(data);
        String origin=origin(client,version);
        File mark=new File(data,ORIGIN);
        if(mark.isFile()&&!text(mark).equals(origin))for(String name:FILES)Files.deleteIfExists(new File(data,name).toPath());
        // Before the game is read. A setup that is cut off after that must not leave data of unknown origin.
        Files.write(mark.toPath(),origin.getBytes(StandardCharsets.UTF_8));
        for(String name:FILES)if(new File(data,name).isFile())return false;
        return bring(new File(ClientFolder.own(client),HOME),data,origin);
    }
    /** After setup: keeps a copy in the game folder. */
    static void keep(File data,File client,String version)throws IOException {
        String origin=origin(client,version);
        File home=new File(ClientFolder.own(client),HOME),list=new File(home,LIST);
        StringBuilder contents=new StringBuilder(origin+"\n");
        for(String name:FILES)contents.append(sum(new File(data,name))).append(' ').append(name).append('\n');
        if(list.isFile()&&text(list).equals(contents.toString().trim()))return;
        // Without its list a copy does not count. So that goes first and comes back last.
        ProfileStore.mkdir(home);
        Files.deleteIfExists(list.toPath());
        if(home.getUsableSpace()<SPACE)throw new IOException("Little space beside the game");
        for(String name:FILES)copy(new File(data,name),new File(home,name));
        try(FileOutputStream out=new FileOutputStream(list)){out.write(contents.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
    }
    static boolean kept(File client){return new File(ClientFolder.own(client),HOME+"/"+LIST).isFile();}
    /** With undo. It can be read again. */
    static void drop(File client)throws IOException {
        File home=new File(ClientFolder.own(client),HOME);
        for(String name:FILES)Files.deleteIfExists(new File(home,name).toPath());
        Files.deleteIfExists(new File(home,LIST).toPath());
        String[] left=home.list();
        if(left!=null&&left.length==0)Files.delete(home.toPath());
    }

    private static boolean bring(File home,File data,String origin)throws IOException {
        File list=new File(home,LIST);
        if(!list.isFile()||list.length()>4096)return false;
        String[] lines=text(list).split("\n");
        if(lines.length!=FILES.length+1||!lines[0].equals(origin))return false;
        List<File> staged=new ArrayList<>();
        try{
            for(int i=0;i<FILES.length;i++){
                File from=new File(home,FILES[i]),to=new File(data,FILES[i]+".part");
                if(!from.isFile())return false;
                staged.add(to);
                copy(from,to);
                if(!lines[i+1].equals(sum(to)+" "+FILES[i]))return false;
            }
            for(String name:FILES)Files.move(new File(data,name+".part").toPath(),new File(data,name).toPath(),StandardCopyOption.ATOMIC_MOVE);
            return true;
        }finally{for(File part:staged)Files.deleteIfExists(part.toPath());}
    }
    private static String text(File file)throws IOException {return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).trim();}
    private static void copy(File from,File to)throws IOException {
        try(FileOutputStream out=new FileOutputStream(to)){Files.copy(from.toPath(),out);out.getFD().sync();}
    }
    private static String sum(File file)throws IOException {
        MessageDigest sum;
        try{sum=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException impossible){throw new IOException(impossible);}
        try(InputStream in=new FileInputStream(file)){
            byte[] buffer=new byte[1<<18];
            int n;
            while((n=in.read(buffer))!=-1)sum.update(buffer,0,n);
        }
        return ProfileStore.hash(sum.digest());
    }
}
