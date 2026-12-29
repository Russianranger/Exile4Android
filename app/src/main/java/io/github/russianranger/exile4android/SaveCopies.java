package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.text.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.*;

/**
 * Copies of the accounts and characters in the game folder. They outlive the app, whose own storage goes when it is
 * uninstalled. A copy counts only if the servers could go on with it, and going back to one can be cut off at any moment:
 * the profile then has either the old state or the new one, and nothing that was replaced is lost.
 */
final class SaveCopies {
    /** What this needs from the app. */
    interface Host {
        /** Whether the servers could go on with the databases in a folder: null, or what is wrong. Throws if nobody can tell now. */
        String check(File folder)throws Exception;
        /** Whose characters the profile has from now on. That has to be on the storage when this returns. */
        void account(String name)throws IOException;
        /** Puts the names in a folder on the storage. */
        void sync(File folder)throws Exception;
    }
    /** The databases can be read, but the servers cannot go on with them. */
    static final class Damaged extends IOException { Damaged(String what){super(what);} }

    /** A database and the part of it that SQLite has not merged yet belong together. */
    private static final List<String> FILES=Arrays.asList("auth.db","auth.db-wal","characters.db","characters.db-wal");
    /** SQLite makes these indexes anew. One of another state must not stay. */
    private static final List<String> INDEXES=Arrays.asList("auth.db-shm","characters.db-shm");
    private static final String NAME="account.txt",LIST="files.txt";
    /**
     * In the profile. The first two only count while one of these tasks runs. The last one is complete and checked, and it has
     * to take the place of the databases before anything else happens to them.
     */
    private static final String LOOK="check",STAGE="restore",READY="restore.ready";
    private static final String GOOD="saves-",BAD="damaged-";
    private static final int KEPT=5;
    private static final long LIMIT=1L<<30;
    private final File home;
    private final Host host;
    SaveCopies(File client,Host host){home=new File(ClientFolder.own(client),"saves");this.host=host;}
    /** Only to look at the list. */
    SaveCopies(File client){this(client,null);}

    private static SimpleDateFormat stamp(){return new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US);}
    /** Newest first. */
    File[] list(){return list(GOOD);}
    /** States that were damaged already when they were copied. They push nothing else out. */
    File[] damaged(){return list(BAD);}
    private File[] list(String kind){
        File[] found=home.listFiles(f->f.isFile()&&f.getName().matches(kind+"[0-9]{8}-[0-9]{6}[.]zip"));
        if(found==null)return new File[0];
        Arrays.sort(found,Comparator.comparing(File::getName).reversed());
        return found;
    }
    static Date date(File copy)throws ParseException {
        String name=copy.getName();
        return stamp().parse(name.substring(name.length()-19,name.length()-4));
    }
    /** Whether the profile holds accounts and their characters. One without the other is what a cut has left of a copy. */
    static boolean exist(File data){return pending(data)||both(data);}
    /** Whether going back to a copy was cut off so late that only {@link #finish} can follow. */
    static boolean pending(File data){return new File(data,READY).isDirectory();}
    private static boolean both(File data){return new File(data,"auth.db").length()>0&&new File(data,"characters.db").length()>0;}

    /**
     * Copies the profile, with all servers stopped. A damaged one gets a copy that is kept apart from the good ones.
     *
     * @param data the profile's data folder
     * @return whether the copy was checked. While nobody can do that, it is kept, and so are all older ones.
     */
    boolean create(File data,String account)throws Exception {return create(data,account,true);}
    /** @param prune whether this may push out older copies */
    private boolean create(File data,String account,boolean prune)throws Exception {
        if(pending(data))throw new IOException("Going back to a copy is not complete");
        if(!both(data))throw new IOException("No saves to copy");
        File part=pack(data,account);
        String content=sum(part,true),trouble=null;
        if(content==null)throw new IOException("Copy not readable");
        boolean checked=true;
        File look=new File(data,LOOK);
        ProfileStore.remove(look);ProfileStore.mkdir(look);
        try{
            // What was copied, and not what it was copied from.
            read(part,look,null,true);
            try{trouble=host.check(look);}catch(Exception unknown){checked=false;}
        }finally{ProfileStore.remove(look);}
        if(trouble!=null){setAside(part);throw new Damaged(trouble);}
        // A start that was cancelled changes nothing. Its copy must not push out an older state. But only a copy that can
        // still be read makes this one superfluous.
        File[] before=list();
        if(before.length>0&&content.equals(sum(before[0],true)))Files.delete(part.toPath());else keep(part,GOOD);
        if(checked&&prune){
            // After going back and forth between two states, those must not fill all the places.
            File[] all=list();
            for(int i=1;i<all.length;i++)if(content.equals(sum(all[i],true)))Files.delete(all[i].toPath());
            prune(GOOD);
        }
        return checked;
    }
    /** Keeps a damaged state, or half of one, where it does not count as a copy. */
    private void setAside(File part)throws Exception {
        String content=sum(part,false);
        if(content==null)throw new IOException("Copy not readable");
        File[] before=damaged();
        if(before.length>0&&content.equals(sum(before[0],false)))Files.delete(part.toPath());
        else{keep(part,BAD);prune(BAD);}
        // Nobody could check it when it was copied for the first time.
        for(File same:list())if(content.equals(sum(same,false)))Files.delete(same.toPath());
    }
    private File pack(File data,String account)throws IOException {
        ProfileStore.mkdir(home);
        File part=new File(home,"unfinished.part");
        try(FileOutputStream out=new FileOutputStream(part);ZipOutputStream zip=new ZipOutputStream(out)){
            for(String name:FILES){
                File file=new File(data,name);
                if(!file.isFile()||file.length()==0)continue;
                zip.putNextEntry(new ZipEntry(name));Files.copy(file.toPath(),zip);zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry(NAME));zip.write(account.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            zip.finish();out.getFD().sync();
        }
        return part;
    }
    private void keep(File part,String kind)throws Exception {
        // A clock that was set back must not make this copy look older than the ones before.
        long time=System.currentTimeMillis();
        for(String any:new String[]{GOOD,BAD})for(File copy:list(any))time=Math.max(time,date(copy).getTime()+1000);
        if(!part.renameTo(new File(home,kind+stamp().format(new Date(time))+".zip")))throw new IOException("Copy not kept");
    }
    private void prune(String kind)throws IOException {
        File[] all=list(kind);
        for(int i=KEPT;i<all.length;i++)Files.deleteIfExists(all[i].toPath());
    }

    /**
     * Puts a copy into a profile. Nothing changes there before the whole copy has been read and checked, and before the
     * present state has a copy of its own, whatever that state is worth. No copy is pushed out by this.
     */
    void restore(File copy,File data,String account)throws Exception {
        finish(data,host);
        ProfileStore.mkdir(data);
        File stage=new File(data,STAGE);
        ProfileStore.remove(stage);ProfileStore.mkdir(stage);
        try{
            if(sum(copy,true)==null)throw new Damaged("It cannot be read");
            String restored=read(copy,stage,null,true),names=FILES.stream().filter(name->new File(stage,name).isFile()).collect(Collectors.joining("\n"));
            String trouble=host.check(stage);
            if(trouble!=null)throw new Damaged(trouble);
            try{
                if(both(data))create(data,account,false);
                // Half a profile. What there is can be worth something all the same.
                else if(FILES.stream().anyMatch(name->new File(data,name).length()>0))setAside(pack(data,account));
            }catch(Damaged kept){/* It has its copy, apart from the good ones. */}
            write(new File(stage,LIST),names);write(new File(stage,NAME),restored);
            host.sync(stage);
            // From here on there is no way back, only forward.
            Files.move(stage.toPath(),new File(data,READY).toPath(),StandardCopyOption.ATOMIC_MOVE);
        }catch(Damaged useless){demote(copy);throw useless;}
        finally{ProfileStore.remove(stage);}
        finish(data,host);
    }
    /** A copy that nobody can use must not take the place of one that he can. It stays under another name. */
    private void demote(File copy){
        if(Arrays.asList(list()).contains(copy))copy.renameTo(new File(home,copy.getName().replaceFirst(GOOD,BAD)));
    }
    /**
     * Gives the profile the databases that {@link #restore} has made ready, if there are any. This can be cut off and repeated
     * as often as it takes. Until it is through, nobody else may open the databases.
     *
     * @return whether there was something to do
     */
    static boolean finish(File data,Host host)throws Exception {
        File ready=new File(data,READY);
        if(!ready.isDirectory())return false;
        host.sync(data);
        List<String> names=Arrays.asList(text(new File(ready,LIST)).split("\n")),all=new ArrayList<>(FILES);
        all.addAll(INDEXES);
        for(String name:all){
            File from=new File(ready,name),to=new File(data,name);
            if(!names.contains(name)||to.isDirectory())ProfileStore.remove(to);
            if(!names.contains(name))continue;
            if(from.isFile())Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            else if(!to.isFile())throw new IOException("A part of the copy is gone");
        }
        host.sync(data);
        host.account(text(new File(ready,NAME)));
        // Its list must not go before its name. Under this one it counts for nothing.
        File done=new File(data,STAGE);
        ProfileStore.remove(done);
        Files.move(ready.toPath(),done.toPath(),StandardCopyOption.ATOMIC_MOVE);
        try{host.sync(data);}
        // If this did not last, a later start would do all of it again, over newer databases. So it is not done yet.
        catch(Exception uncertain){done.renameTo(ready);throw uncertain;}
        // The rest is rubbish, which goes at the latest before the next copy is unpacked.
        try{ProfileStore.remove(done);}catch(IOException left){/* It counts for nothing. */}
        return true;
    }

    /** Stands for the content of a file. */
    static String sum(InputStream in)throws Exception {
        MessageDigest sum=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536];
        int n;
        while((n=in.read(buffer))!=-1)sum.update(buffer,0,n);
        return ProfileStore.hash(sum.digest());
    }
    private static String text(File file)throws IOException {return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void write(File file,String text)throws IOException {
        try(FileOutputStream out=new FileOutputStream(file)){out.write(text.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
    }
    /** Stands for everything in a copy, read from its first to its last byte. Null if that fails. */
    private static String sum(File copy,boolean whole)throws NoSuchAlgorithmException {
        MessageDigest sum=MessageDigest.getInstance("SHA-256");
        try{read(copy,null,sum,whole);return ProfileStore.hash(sum.digest());}
        catch(IOException damaged){return null;}
    }
    /**
     * Reads every byte, so that a damaged copy is found by its checksums. Writes the files to a folder, or nowhere. Returns
     * the name of the account.
     */
    private static String read(File copy,File to,MessageDigest sum,boolean whole)throws IOException {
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
        if(whole&&!seen.containsAll(Arrays.asList("auth.db","characters.db",NAME)))throw new IOException("Incomplete copy");
        return account;
    }
}
