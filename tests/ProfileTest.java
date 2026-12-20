package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Offline transaction test with real SQLite files. */
public final class ProfileTest {
    static final class Host implements ProfileStore.Storage {
        boolean fail,full;
        public long free(File d){return full?0:Long.MAX_VALUE;}
        public void syncDirectory(File d){}
        public void beforeSwitch()throws IOException {if(fail)throw new IOException("injected interruption");}
        int sqlite(File d, int value)throws Exception {
            Process proc=new ProcessBuilder("python3","tests/fixture_db.py",d.getPath(),String.valueOf(value)).start();
            String result=new String(proc.getInputStream().readAllBytes()).trim();
            if(proc.waitFor()!=0)throw new IOException("pair rejected");
            return Integer.parseInt(result);
        }
        public void create(File d,int step)throws Exception {sqlite(d,step);}
        public int inspect(File d)throws Exception {return sqlite(d,-1);}
    }
    interface Job { void run()throws Exception; }
    static void refused(Job job)throws Exception {
        try{job.run();}catch(IOException ok){return;}
        throw new AssertionError("Bad transaction accepted");
    }
    static void equal(int actual,int expected){if(actual!=expected)throw new AssertionError(actual+" expected "+expected);}
    static byte[] mixed(File home,Host host,boolean broken,boolean escape)throws Exception {
        File a=new File(home,"a"), b=new File(home,"b");
        ProfileStore.mkdir(a);ProfileStore.mkdir(b);
        host.create(a,5);host.create(b,5);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            StringBuilder manifest=new StringBuilder("exile4android-demo-1\n");
            for(String name:new String[]{"auth.db","characters.db"}){
                byte[] data=Files.readAllBytes(new File(name.equals("auth.db")?a:b,name).toPath());
                manifest.append(ProfileStore.hash(MessageDigest.getInstance("SHA-256").digest(data))).append("\n");
                if(broken)data[3]^=12;
                zip.putNextEntry(new ZipEntry(escape?"../"+name:name));zip.write(data);zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("manifest.txt"));zip.write(manifest.toString().getBytes());zip.closeEntry();
        }
        return out.toByteArray();
    }
    public static void main(String[] args)throws Exception {
        File home=Files.createTempDirectory("e4-profile").toFile();Host host=new Host();
        try {
            ProfileStore s=new ProfileStore(home,host);equal(s.checkpoint(),-1);
            s.advance();s.backup();s.advance();equal(s.checkpoint(),1);
            s.restore();equal(s.checkpoint(),0);s.rollback();equal(s.checkpoint(),1);
            host.full=true;refused(s::backup);refused(s::restore);host.full=false;
            host.fail=true;refused(s::restore);host.fail=false;
            ProfileStore restarted=new ProfileStore(home,host);equal(restarted.checkpoint(),1);
            ByteArrayOutputStream stream=new ByteArrayOutputStream();
            restarted.exportTo(stream);byte[] clean=stream.toByteArray();
            for(byte[] bad:new byte[][]{Arrays.copyOf(clean,clean.length/2),mixed(home,host,true,false),
                    mixed(home,host,false,false),mixed(home,host,false,true)}){
                refused(()->restarted.importFrom(new ByteArrayInputStream(bad)));
                equal(restarted.checkpoint(),1);
            }
            restarted.importFrom(new ByteArrayInputStream(clean));equal(restarted.checkpoint(),0);
            for(int i=0;i<8;i++)restarted.backup();
            equal(Objects.requireNonNull(new File(home,"snapshots").list()).length,7);
            System.out.println("Profile transactions passed: WAL, upgrade, rollback, interrupted switch, low space, corruption, mismatched pair, traversal, retention and import");
        }finally{ProfileStore.remove(home);}
    }
}
