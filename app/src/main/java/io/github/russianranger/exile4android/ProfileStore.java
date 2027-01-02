package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Closed, paired SQLite snapshots. A single durable pointer selects both files. */
final class ProfileStore {
    interface Storage {
        void create(File directory, int step) throws Exception;
        int inspect(File directory) throws Exception;
        void syncDirectory(File directory) throws Exception;
        default void beforeSwitch() throws IOException {}
        default long free(File directory) { return directory.getUsableSpace(); }
    }
    private static final String[] NAMES={"auth.db","characters.db","manifest.txt"};
    private static final long LIMIT=16L<<20;
    private final File home, generations, saved, pointer;
    private final Storage storage;
    private static final String FORMAT="exile4android-demo-1";

    ProfileStore(File home, Storage storage) throws IOException {
        this.home=home; this.storage=storage;
        generations=new File(home,"generations"); saved=new File(home,"snapshots");
        pointer=new File(home,"current");
        mkdir(generations); mkdir(saved);
        for (File d : new File[]{home,generations,saved}) {
            File[] list=d.listFiles(f->f.getName().startsWith(".stage-"));
            if(list!=null) for(File f:list) remove(f);
        }
    }
    /** A path from an archive, which must not lead out of this folder. */
    static File safe(File dir,String path)throws IOException {
        if(path.isEmpty()||path.startsWith("/")||path.contains("\\")||path.length()>2048)throw new IOException("Invalid path");
        for(String part:path.split("/",-1))if(part.isEmpty()||part.equals(".")||part.equals(".."))throw new IOException("Invalid path part");
        return new File(dir,path);
    }
    static void mkdir(File dir)throws IOException {
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Could not create private storage");
    }
    static void remove(File path)throws IOException {
        if(!Files.isSymbolicLink(path.toPath()) && path.isDirectory()){
            File[] children=path.listFiles();
            if(children==null)throw new IOException("Cannot list private files");
            for(File child:children)remove(child);
        }
        Files.deleteIfExists(path.toPath());
    }
    static String hash(byte[] data) {
        char[] digits="0123456789abcdef".toCharArray(); StringBuilder out=new StringBuilder();
        for(byte b:data)out.append(digits[(b&255)>>>4]).append(digits[b&15]);
        return out.toString();
    }
    private static String digest(File file)throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buffer=new byte[65536]; int n;
            while((n=in.read(buffer))!=-1)md.update(buffer,0,n);
        }
        return hash(md.digest());
    }
    private static void write(File dest,String s)throws IOException {
        try(FileOutputStream f=new FileOutputStream(dest)){
            f.write(s.getBytes(StandardCharsets.UTF_8));f.getFD().sync();
        }
    }
    private static String read(File file)throws IOException {
        if(file.length()>1024)throw new IOException("Unexpected header");
        return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
    }
    private static String manifest(File dir)throws Exception {
        return FORMAT+"\n"+digest(new File(dir,NAMES[0]))+"\n"+digest(new File(dir,NAMES[1]))+"\n";
    }
    private int verify(File dir)throws Exception {
        for(String name:NAMES){
            File f=new File(dir,name);
            if(!f.isFile()||f.length()<1||f.length()>LIMIT||Files.isSymbolicLink(f.toPath()))throw new IOException("Invalid snapshot");
        }
        if(!manifest(dir).equals(read(new File(dir,NAMES[2]))))throw new IOException("Backup checksum mismatch");
        int step=storage.inspect(dir);
        if(step<0||step>1000000)throw new IOException("Invalid checkpoint");
        return step;
    }
    private File id(String name)throws IOException {
        if(!name.matches("[0-9a-f-]{36}"))throw new IOException("Invalid profile pointer");
        return new File(generations,name);
    }
    private File[] pointers()throws IOException {
        if(!pointer.exists())return new File[]{null,null};
        String[] p=read(pointer).split("\n",-1);
        if(p.length!=2)throw new IOException("Damaged profile pointer");
        return new File[]{id(p[0]),p[1].isEmpty()?null:id(p[1])};
    }
    synchronized int checkpoint()throws Exception {
        File current=pointers()[0];
        return current==null?-1:verify(current);
    }
    synchronized boolean canRollback()throws IOException {return pointers()[1]!=null;}
    synchronized boolean hasSnapshot(){return snapshots().length>0;}
    private File[] snapshots(){
        File[] files=saved.listFiles(f->f.isDirectory()&&f.getName().matches("[0-9]+-[0-9a-f-]{36}"));
        if(files==null)return new File[0];
        Arrays.sort(files, Comparator.comparing(File::getName).reversed());return files;
    }
    private File staging(File parent)throws IOException {
        if(storage.free(home)<2*LIMIT+4*1024*1024)throw new IOException("Insufficient staging space");
        File f=new File(parent,".stage-"+UUID.randomUUID());mkdir(f);return f;
    }
    private static void move(File from,File to)throws IOException {
        Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private void select(File fresh,File previous)throws Exception {
        verify(fresh);
        File tmp=new File(home,".stage-"+UUID.randomUUID());
        write(tmp,fresh.getName()+"\n"+(previous==null?"":previous.getName()));
        storage.beforeSwitch();
        move(tmp,pointer);storage.syncDirectory(home);
    }
    private void activate(File stage)throws Exception {
        verify(stage);storage.syncDirectory(stage);
        File[] old=pointers();
        File next=new File(generations,UUID.randomUUID().toString());
        move(stage,next);storage.syncDirectory(generations);
        select(next,old[0]);
        // Only reclaim old or interrupted transactions after a successful switch.
        File[] unused=generations.listFiles(f->!f.equals(next)&&!f.equals(old[0]));
        if(unused!=null)for(File dir:unused)try{remove(dir);}catch(IOException ignored){}
    }
    synchronized void advance()throws Exception {
        int next=checkpoint()+1;
        File stage=staging(generations);
        try {
            storage.create(stage,next);
            if(storage.inspect(stage)!=next)throw new IOException("New profile check failed");
            for(int i=0;i<2;i++)try(RandomAccessFile f=new RandomAccessFile(new File(stage,NAMES[i]),"rw")){f.getFD().sync();}
            write(new File(stage,NAMES[2]),manifest(stage));
            activate(stage);
        }finally{remove(stage);}
    }
    private static void copy(InputStream in, OutputStream out, long limit)throws IOException {
        byte[] buffer=new byte[65536];int read;
        while((read=in.read(buffer))!=-1){
            limit-=read;
            if(limit<0)throw new IOException("Backup size limit exceeded");
            out.write(buffer,0,read);
        }
    }
    private void transfer(File from,File to)throws Exception {
        verify(from);
        for(String name:NAMES)try(InputStream in=new FileInputStream(new File(from,name));
                                   FileOutputStream out=new FileOutputStream(new File(to,name))){
            copy(in,out,LIMIT);out.getFD().sync();
        }
        verify(to);storage.syncDirectory(to);
    }
    synchronized void backup()throws Exception {
        File active=pointers()[0];
        if(active==null)throw new IOException("No test profile");
        File stage=staging(saved);
        try {
            transfer(active,stage);
            File[] existing=snapshots();
            long latest=existing.length==0?0:Long.parseLong(existing[0].getName().split("-")[0]);
            move(stage,new File(saved,Math.max(System.currentTimeMillis(),latest+1)+"-"+UUID.randomUUID()));
            storage.syncDirectory(saved);
            for(int i=6;i<existing.length;i++)remove(existing[i]);
        }finally{remove(stage);}
    }
    private File latest()throws IOException {
        File[] list=snapshots();
        if(list.length==0)throw new IOException("No snapshot");return list[0];
    }
    synchronized void restore()throws Exception {
        File stage=staging(generations);
        try{transfer(latest(),stage);activate(stage);}finally{remove(stage);}
    }
    synchronized void rollback()throws Exception {
        File[] files=pointers();
        if(files[1]==null)throw new IOException("No previous generation");
        select(files[1],files[0]);
    }
    synchronized void exportTo(OutputStream stream)throws Exception {
        try(ZipOutputStream zip=new ZipOutputStream(stream)){
            File source=latest();verify(source);
            for(String name:NAMES){
                zip.putNextEntry(new ZipEntry(name));
                try(InputStream in=new FileInputStream(new File(source,name))){copy(in,zip,LIMIT);}
                zip.closeEntry();
            }
        }
    }
    synchronized void importFrom(InputStream stream)throws Exception {
        File stage=staging(generations);
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(stream))){
            Set<String> remaining=new HashSet<>(Arrays.asList(NAMES));
            ZipEntry e;
            while((e=zip.getNextEntry())!=null){
                if(!remaining.remove(e.getName())||e.isDirectory())throw new IOException("Unexpected backup entry");
                try(FileOutputStream to=new FileOutputStream(new File(stage,e.getName()))){
                    copy(zip,to,e.getName().equals(NAMES[2])?1024:LIMIT);to.getFD().sync();
                }
                zip.closeEntry();
            }
            if(!remaining.isEmpty())throw new IOException("Missing backup contents");
            activate(stage);
        }finally{remove(stage);}
    }
}
