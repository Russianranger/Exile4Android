package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.text.*;
import java.util.*;
import java.util.zip.*;

/** Copies of the accounts and characters in the game folder. They outlive the app, whose own storage goes when it is uninstalled. */
final class SaveCopies {
    /** A database and the part of it that SQLite has not merged yet belong together. Its third file is only an index. */
    private static final List<String> FILES=Arrays.asList("auth.db","auth.db-wal","characters.db","characters.db-wal");
    private static final String NAME="account.txt";
    private static final int KEPT=5;
    private static final long LIMIT=1L<<30;
    private final File home;
    SaveCopies(File client){home=new File(ClientFolder.own(client),"saves");}

    private static SimpleDateFormat stamp(){return new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US);}
    /** Newest first. */
    File[] list(){
        File[] found=home.listFiles(f->f.isFile()&&f.getName().matches("saves-[0-9]{8}-[0-9]{6}[.]zip"));
        if(found==null)return new File[0];
        Arrays.sort(found,Comparator.comparing(File::getName).reversed());
        return found;
    }
    static Date date(File copy)throws ParseException {return stamp().parse(copy.getName().substring(6,21));}
    /** Whether the profile holds accounts and their characters. One without the other is what a cut has left of a copy. */
    static boolean exist(File data){return new File(data,"auth.db").length()>0&&new File(data,"characters.db").length()>0;}

    /** @param data the profile's data folder, with all servers stopped */
    void create(File data,String account)throws Exception {
        if(!exist(data))throw new IOException("No saves to copy");
        ProfileStore.mkdir(home);
        // A clock that was set back must not make this copy look older than the ones before.
        File[] before=list();
        long time=System.currentTimeMillis();
        if(before.length>0)time=Math.max(time,date(before[0]).getTime()+1000);
        File part=new File(home,"unfinished.part");
        try(FileOutputStream out=new FileOutputStream(part);ZipOutputStream zip=new ZipOutputStream(out)){
            for(String name:FILES){
                File file=new File(data,name);
                if(file.length()==0)continue;
                zip.putNextEntry(new ZipEntry(name));Files.copy(file.toPath(),zip);zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry(NAME));zip.write(account.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            zip.finish();out.getFD().sync();
        }
        String content=sum(part);
        if(content==null)throw new IOException("Copy not readable");
        // A start that was cancelled changes nothing. Its copy must not push out an older state. But only a copy that can
        // still be read makes this one superfluous.
        if(before.length>0&&content.equals(sum(before[0]))){Files.delete(part.toPath());return;}
        if(!part.renameTo(new File(home,"saves-"+stamp().format(new Date(time))+".zip")))throw new IOException("Copy not kept");
        File[] all=list();
        for(int i=KEPT;i<all.length;i++)Files.deleteIfExists(all[i].toPath());
    }

    /**
     * Puts a copy back into a profile and returns its account name. Nothing changes there before the whole copy has been
     * read, and saves that it replaces are copied first.
     */
    String restore(File copy,File data,String account)throws Exception {
        ProfileStore.mkdir(data);
        File stage=new File(data,"restore");
        ProfileStore.remove(stage);ProfileStore.mkdir(stage);
        try{
            String restored=read(copy,stage,null);
            if(exist(data))create(data,account);
            for(String name:FILES)Files.deleteIfExists(new File(data,name).toPath());
            for(String name:new String[]{"auth.db-shm","characters.db-shm"})Files.deleteIfExists(new File(data,name).toPath());
            for(File file:Objects.requireNonNull(stage.listFiles()))
                Files.move(file.toPath(),new File(data,file.getName()).toPath(),StandardCopyOption.ATOMIC_MOVE);
            return restored;
        }finally{ProfileStore.remove(stage);}
    }
    /** Stands for everything in a copy, read from its first to its last byte. Null if that fails. */
    private static String sum(File copy)throws NoSuchAlgorithmException {
        MessageDigest sum=MessageDigest.getInstance("SHA-256");
        try{read(copy,null,sum);return ProfileStore.hash(sum.digest());}
        catch(IOException damaged){return null;}
    }
    /** Reads every byte, so that a damaged copy is found by its checksums. Writes the files to a folder, or nowhere. */
    private static String read(File copy,File to,MessageDigest sum)throws IOException {
        String account="";
        Set<String> seen=new HashSet<>();
        byte[] buffer=new byte[65536];
        // Not ZipFile, which hands out damaged data without a word.
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(new FileInputStream(copy)))){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                String name=entry.getName();
                boolean text=name.equals(NAME);
                if(!seen.add(name)||!text&&!FILES.contains(name))throw new IOException("Unexpected file in the copy");
                if(sum!=null)sum.update((name+"\n").getBytes(StandardCharsets.UTF_8));
                ByteArrayOutputStream note=new ByteArrayOutputStream();
                try(OutputStream out=text||to==null?note:new FileOutputStream(new File(to,name))){
                    long left=text?256:LIMIT;
                    int n;
                    while((n=zip.read(buffer))!=-1){
                        if((left-=n)<0)throw new IOException("Copy too large");
                        if(text||to!=null)out.write(buffer,0,n);
                        if(sum!=null)sum.update(buffer,0,n);
                    }
                    if(out instanceof FileOutputStream)((FileOutputStream)out).getFD().sync();
                }
                if(text)account=new String(note.toByteArray(),StandardCharsets.UTF_8);
            }
        }
        if(!seen.containsAll(Arrays.asList("auth.db","characters.db",NAME)))throw new IOException("Incomplete copy");
        return account;
    }
}
