package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.*;

/**
 * The copies of the characters, with real databases, the script that the app runs and SQLite's own program: which copies
 * count, and what is left when going back to one is cut off or fails anywhere. Needs sqlite3 and strace.
 */
public final class SaveCopiesTest {
    private static final String SCRIPT="app/src/main/assets/server_session.sh";
    /** The system's own. The Android SDK brings another one, which leaves its write-ahead log behind. */
    private static final String SQLITE="/usr/bin/sqlite3";
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private interface Job { void run()throws Exception; }
    private static void refused(Class<? extends Exception> how,String reason,Job job)throws Exception {
        try{job.run();}
        catch(Exception e){check(how.isInstance(e)&&String.valueOf(e.getMessage()).contains(reason),"another reason: "+e);return;}
        throw new AssertionError("accepted: "+reason);
    }
    private static String run(String... command)throws Exception {
        Process run=new ProcessBuilder(command).redirectErrorStream(true).start();
        String said=new String(run.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();
        check(run.waitFor()==0,String.join(" ",command)+": "+said);
        return said;
    }
    private static String text(File file)throws IOException {return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void text(File file,String text)throws IOException {ProfileStore.mkdir(file.getParentFile());Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static void cut(File file,long size)throws IOException {try(RandomAccessFile all=new RandomAccessFile(file,"rw")){all.setLength(size);}}

    /** What the app gives, only without Android and PRoot. */
    private static final class Phone implements SaveCopies.Host {
        final File home;
        /** Nobody can check a copy while the server package is missing. */
        boolean blind;
        Phone(File home){this.home=home;}
        public String check(File folder)throws Exception {
            if(blind)throw new IOException("No server package");
            File session=new File(home,"session"),place=new File(session,"saves");
            ProfileStore.mkdir(session);Files.deleteIfExists(place.toPath());
            Files.createSymbolicLink(place.toPath(),folder.getCanonicalFile().toPath());
            Map<String,String> environment=new HashMap<>();
            environment.put("PATH","/usr/bin:/bin");environment.put("E4A_SESSION",session.getPath());environment.put("E4A_EXILE",home.getPath());
            Runner.Device device=RuntimeRehearsal.device(null);
            return SaveCheck.follow(new Guest(Arrays.asList("bash",new File(SCRIPT).getAbsolutePath(),"saves"),environment,new File(session,"saves.log"),device),device);
        }
        public void account(String name)throws IOException {text(new File(home,"account"),name);}
        public void sync(File folder)throws IOException {try(FileChannel names=FileChannel.open(folder.toPath())){names.force(true);}}
        String account()throws IOException {return text(new File(home,"account"));}
    }

    /** A pair of databases as the servers leave them after an ordinary end. The state is a quest flag of its one character. */
    private static void play(File data,String state,String account)throws Exception {
        ProfileStore.mkdir(data);
        for(String name:new String[]{"auth.db","characters.db"})for(String part:new String[]{"","-wal","-shm"})ProfileStore.remove(new File(data,name+part));
        run(SQLITE,data+"/auth.db","PRAGMA journal_mode=WAL","CREATE TABLE accounts(id TEXT PRIMARY KEY,name TEXT NOT NULL UNIQUE COLLATE NOCASE,account TEXT NOT NULL) STRICT",
            "INSERT INTO accounts VALUES('"+account+"','exile','{}')");
        run(SQLITE,data+"/characters.db","PRAGMA journal_mode=WAL","CREATE TABLE account_characters(id TEXT PRIMARY KEY,account_id TEXT NOT NULL,name TEXT NOT NULL UNIQUE) STRICT",
            "CREATE TABLE character_saves(id INTEGER PRIMARY KEY,name TEXT NOT NULL,quest_flags TEXT) STRICT","CREATE TABLE items(id INTEGER PRIMARY KEY,note TEXT) STRICT",
            "INSERT INTO account_characters VALUES('c1','"+account+"','Hero')","INSERT INTO character_saves(name,quest_flags) VALUES('Hero','"+state+"')",
            "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<300) INSERT INTO items SELECT i,'a thing with a long enough name '||i FROM n");
    }
    /** The same, cut off: SQLite has not merged this state into the database yet. */
    private static void crash(File data,String state)throws Exception {
        File live=new File(data.getParentFile(),"live");
        play(live,"before","acc");ProfileStore.remove(data);ProfileStore.mkdir(data);
        Process shell=new ProcessBuilder(SQLITE,live+"/characters.db").redirectErrorStream(true).start();
        try(OutputStream in=shell.getOutputStream()){
            in.write(("PRAGMA wal_autocheckpoint=0;\nUPDATE character_saves SET quest_flags='"+state+"';\n.shell cp "+live+"/*.db "+live+"/*-wal "+data+"/\n").getBytes(StandardCharsets.UTF_8));
        }
        check(shell.waitFor()==0&&new File(data,"characters.db-wal").length()>0,"no crash: "+Arrays.toString(data.list()));
        ProfileStore.remove(live);
    }
    /** What the servers would find, or null without a whole profile. Works on its own copy, like a server on its next start. */
    private static String state(File data)throws Exception {
        if(!new File(data,"auth.db").isFile()||!new File(data,"characters.db").isFile())return null;
        File scratch=Files.createTempDirectory("state").toFile();
        try{
            for(File file:data.listFiles(f->f.getName().matches("(?:auth|characters)[.]db(?:-wal|-shm)?")))run("cp","-r",file.getPath(),scratch.getPath());
            return run(SQLITE,scratch+"/characters.db","ATTACH '"+scratch+"/auth.db' AS a","PRAGMA integrity_check","SELECT quest_flags||' of '||a.accounts.name FROM character_saves,account_characters c JOIN a.accounts ON c.account_id=a.accounts.id");
        }finally{ProfileStore.remove(scratch);}
    }
    private static String is(String state){return "ok\n"+state+" of exile";}
    /** The states in the copies, newest first. */
    private static List<String> states(File[] copies)throws Exception {
        List<String> all=new ArrayList<>();
        for(File copy:copies){
            File folder=Files.createTempDirectory("copy").toFile();
            try(ZipInputStream zip=new ZipInputStream(new FileInputStream(copy))){
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;)Files.copy(zip,new File(folder,entry.getName()).toPath());
                String state=state(folder);
                all.add(state==null?"half":state.replaceFirst("(?s)^ok\n(.*) of exile$","$1"));
            }finally{ProfileStore.remove(folder);}
        }
        return all;
    }
    private static void clean(File data,File client)throws IOException {
        check(!new File(data,"restore").exists()&&!new File(data,"restore.ready").exists()&&!new File(data,"check").exists(),"left behind: "+Arrays.toString(data.list()));
        check(client.list().length==1&&ClientFolder.own(client).list().length==1,"files outside its own folder");
    }

    private static void ordinary(File home)throws Exception {
        File client=new File(home,"client"),data=new File(home,"data");
        ProfileStore.mkdir(client);
        Phone phone=new Phone(home);
        SaveCopies copies=new SaveCopies(client,phone);
        check(copies.list().length==0&&!SaveCopies.exist(data)&&!SaveCopies.finish(data,phone),"empty");
        refused(IOException.class,"No saves",()->copies.create(data,"x"));
        play(data,"one","acc");text(new File(data,"login-keys.json"),"private");
        check(copies.create(data,"exile"),"not checked");
        crash(data,"two");
        text(new File(data,"login-keys.json"),"private");
        copies.create(data,"exile");
        check(states(copies.list()).equals(Arrays.asList("two","one")),"order "+states(copies.list()));
        check(SaveCopies.date(copies.list()[0]).after(SaveCopies.date(copies.list()[1])),"dates");
        // Checking a copy changes neither the copy nor the profile, also with something that is not merged yet.
        check(new File(data,"characters.db-wal").length()>0&&!new File(data,"characters.db-shm").exists(),"the check has touched the profile");

        // Back to the first. What it replaces has a copy already, and nothing of the newer state stays.
        text(new File(data,"characters.db-shm"),"an index of the newer state");
        copies.restore(copies.list()[1],data,"exile");
        check(state(data).equals(is("one"))&&phone.account().equals("exile"),"content");
        check(!new File(data,"characters.db-wal").exists()&&!new File(data,"characters.db-shm").exists()&&text(new File(data,"login-keys.json")).equals("private"),"leftovers "+Arrays.toString(data.list()));
        check(states(copies.list()).equals(Arrays.asList("two","one")),"copies "+states(copies.list()));
        // Forward again, with the part that was not merged. This time the replaced state is not the newest copy.
        copies.restore(copies.list()[0],data,"exile");
        check(state(data).equals(is("two"))&&new File(data,"characters.db-wal").length()>0,"forward again");
        check(states(copies.list()).equals(Arrays.asList("one","two","one")),"copies "+states(copies.list()));

        // The oldest of the five can be chosen too. It stays, and so do the others, until the next session has its copy.
        for(int i=3;i<8;i++){play(data,"day "+i,"acc");copies.create(data,"exile");}
        check(states(copies.list()).equals(Arrays.asList("day 7","day 6","day 5","day 4","day 3")),"five "+states(copies.list()));
        play(data,"day 8","acc");
        copies.restore(copies.list()[4],data,"exile");
        check(state(data).equals(is("day 3"))&&states(copies.list()).equals(Arrays.asList("day 8","day 7","day 6","day 5","day 4","day 3")),"oldest "+states(copies.list()));
        copies.create(data,"exile");
        check(states(copies.list()).equals(Arrays.asList("day 3","day 8","day 7","day 6","day 5")),"after a session "+states(copies.list()));
        // Back and forth between two states, as the app does it. None of the others gets lost by that.
        for(int i=0;i<4;i++){
            copies.restore(copies.list()[1],data,"exile");copies.create(data,"exile");
            check(states(copies.list()).equals(i%2==0?Arrays.asList("day 8","day 3","day 7","day 6","day 5"):Arrays.asList("day 3","day 8","day 7","day 6","day 5")),"back and forth "+states(copies.list()));
        }
        // Nothing has changed since the newest one. Another copy of the same would only push out an older state.
        File newest=copies.list()[0];
        copies.create(data,"exile");
        check(copies.list()[0].equals(newest)&&copies.list().length==5,"a copy of the same");
        // Unless that one cannot be read any more. Then this state would have no copy at all.
        Files.write(newest.toPath(),flip(Files.readAllBytes(newest.toPath())));
        copies.restore(copies.list()[1],data,"exile");
        check(state(data).equals(is("day 8")),"a damaged copy stands for the current state");
        copies.restore(copies.list()[0],data,"exile");
        check(state(data).equals(is("day 3")),"the state before is lost");
        clean(data,client);

        // An obstacle in a place of the databases, as in a review of 0.6.1. That version lost both databases by it.
        text(new File(data,"auth.db-shm/something"),"in the way");
        text(new File(data,"characters.db-wal/something"),"in the way");
        copies.restore(copies.list()[0],data,"exile");
        check(state(data).startsWith("ok")&&!new File(data,"auth.db-shm").exists(),"obstacle");
        clean(data,client);
    }

    /** Copies and profiles that a server could not go on with. */
    private static void damaged(File home)throws Exception {
        File client=new File(home,"client"),data=new File(home,"data"),other=new File(home,"other");
        ProfileStore.mkdir(client);
        Phone phone=new Phone(home);
        SaveCopies copies=new SaveCopies(client,phone);
        for(int i=1;i<6;i++){play(data,"day "+i,"acc");copies.create(data,"exile");}
        List<String> five=Arrays.asList("day 7","day 6","day 5","day 4","day 3");
        // Nobody can check it. Then it is kept, and so is everything else.
        phone.blind=true;
        for(int i=6;i<8;i++){play(data,"day "+i,"acc");check(!copies.create(data,"exile"),"checked by nobody");}
        check(copies.list().length==7,"pushed out by copies that nobody has checked");
        String before=state(data);
        refused(IOException.class,"No server package",()->copies.restore(copies.list()[2],data,"exile"));
        check(state(data).equals(before)&&copies.list().length==7,"restored without a check");
        phone.blind=false;
        check(copies.create(data,"exile")&&states(copies.list()).equals(five),"checked afterwards");

        // The profile itself is damaged. It gets a copy of its own, which pushes nothing out and nobody can choose.
        cut(new File(data,"characters.db"),9000);
        for(int i=0;i<3;i++)refused(SaveCopies.Damaged.class,"damaged",()->copies.create(data,"exile"));
        check(states(copies.list()).equals(five)&&copies.damaged().length==1,"copies of a damaged profile "+Arrays.toString(copies.damaged()));
        // A copy from before, when nobody could check it, does not count as a good one any more.
        phone.blind=true;copies.create(data,"exile");phone.blind=false;
        check(copies.list().length==6,"no copy");
        refused(SaveCopies.Damaged.class,"damaged",()->copies.create(data,"exile"));
        check(states(copies.list()).equals(five)&&copies.damaged().length==1,"a damaged copy still counts");
        copies.restore(copies.list()[0],data,"exile");
        check(state(data).equals(is("day 7"))&&states(copies.list()).equals(five)&&copies.damaged().length==1,"back from a damaged profile");
        // Only half a profile is there. The rest of it is kept as well.
        for(String lost:new String[]{"auth.db","characters.db"}){
            Files.delete(new File(data,lost).toPath());
            check(!SaveCopies.exist(data),"half a profile");
            for(int i=0;i<2;i++){copies.restore(copies.list()[1],data,"exile");if(i==0)Files.delete(new File(data,lost).toPath());}
            check(state(data).equals(is("day 6"))&&states(copies.list()).equals(five),"half a profile stays "+states(copies.list()));
        }
        check(copies.damaged().length==4,"halves "+Arrays.toString(copies.damaged()));

        // Copies that cannot be used: damaged on the card, without the characters, and sound ones with a database that is not.
        play(data,"now","acc");
        String now=state(data);
        play(other,"cut","acc");cut(new File(other,"characters.db"),256);
        File cut=new File(home,"cut.zip"),strangers=new File(home,"strangers.zip"),nobody=new File(home,"nobody.zip"),half=new File(home,"half.zip"),good=copies.list()[0];
        pack(cut,other);
        play(other,"another","somebody");Files.copy(new File(data,"auth.db").toPath(),new File(other,"auth.db").toPath(),StandardCopyOption.REPLACE_EXISTING);
        pack(strangers,other);
        play(other,"another","acc");run(SQLITE,other+"/auth.db","DELETE FROM accounts");
        pack(nobody,other);
        Files.delete(new File(other,"characters.db").toPath());
        pack(half,other);
        byte[] bytes=Files.readAllBytes(good.toPath());
        File[] all=copies.list();
        refused(SaveCopies.Damaged.class,"The database is damaged",()->copies.restore(cut,data,"exile"));
        refused(SaveCopies.Damaged.class,"another account",()->copies.restore(strangers,data,"exile"));
        refused(SaveCopies.Damaged.class,"no account",()->copies.restore(nobody,data,"exile"));
        refused(SaveCopies.Damaged.class,"cannot be read",()->copies.restore(half,data,"exile"));
        check(state(data).equals(now)&&Arrays.equals(copies.list(),all)&&cut.isFile(),"a damaged copy has changed something");
        // One of the five loses its place by that, and keeps its content.
        for(byte[] bad:new byte[][]{Arrays.copyOf(bytes,bytes.length/2),flip(bytes),"no ZIP file at all".getBytes(StandardCharsets.UTF_8),Files.readAllBytes(cut.toPath())}){
            Files.write(good.toPath(),bad);
            refused(SaveCopies.Damaged.class,"",()->copies.restore(good,data,"exile"));
            check(state(data).equals(now)&&copies.list().length==all.length-1&&!good.exists(),"a damaged copy is still offered");
            File kept=new File(good.getParentFile(),good.getName().replace("saves-","damaged-"));
            check(Arrays.equals(Files.readAllBytes(kept.toPath()),bad),"gone");
            Files.delete(kept.toPath());
        }
        clean(data,client);
    }
    private static void pack(File copy,File data)throws IOException {
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(copy))){
            for(String name:new String[]{"auth.db","characters.db"})if(new File(data,name).isFile()){
                zip.putNextEntry(new ZipEntry(name));Files.copy(new File(data,name).toPath(),zip);zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("account.txt"));zip.write("exile".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
    }
    private static byte[] flip(byte[] bytes){
        byte[] bad=bytes.clone();
        bad[new String(bad,StandardCharsets.ISO_8859_1).indexOf("auth.db")+12]^=1;
        return bad;
    }

    /** Goes back to the oldest of five copies while the profile has a sixth state, and is cut off at every place. */
    private static void interrupted(File home)throws Exception {
        File start=new File(home,"start"),client=new File(start,"client"),data=new File(start,"data");
        ProfileStore.mkdir(client);
        SaveCopies copies=new SaveCopies(client,new Phone(start));
        for(int i=1;i<6;i++){play(data,"day "+i,"acc");copies.create(data,"exile");}
        // This one has a part that is not merged, and the oldest copy has none. So files have to go, too.
        crash(data,"day 6");
        String chosen=copies.list()[4].getName();
        List<String> five=states(copies.list());
        File now=new File(home,"now"),profile=new File(now,"data"),chose=new File(now,"client/LocalExile/saves/"+chosen);
        int[] ends=new int[3];
        int cuts=Cut.everywhere(home,SaveCopiesTest.class,()->{ProfileStore.remove(now);run("cp","-a",start.getPath(),now.getPath());},(done,where)->{
            Phone phone=new Phone(now);
            SaveCopies after=new SaveCopies(new File(now,"client"),phone);
            // The app looks before it does anything else. Either nothing has happened yet, or it goes on from there.
            boolean went=SaveCopies.finish(profile,phone);
            String state=state(profile);
            boolean old=is("day 6").equals(state),fresh=is("day 1").equals(state);
            check(old||fresh,"neither the old state nor the new one but "+state+": "+where);
            check(!went||fresh,"no way forward: "+where);
            check(!fresh||phone.account().equals("exile"),"account: "+where);
            check(!done||fresh&&!went,"said to be done: "+where);
            check(!SaveCopies.pending(profile),"pending: "+where);
            // It has failed and nothing is left to be completed. Then the app says that the characters are as they were.
            check(done||went||old||where.startsWith("signal"),"the app would say something wrong: "+where);
            // The copy that he has chosen is there, and so is every other one. The state that was replaced has one now.
            List<String> all=states(after.list());
            check(chose.isFile()&&all.subList(all.size()-5,all.size()).equals(five)&&(!fresh||all.size()==6&&all.get(0).equals("day 6")),all+": "+where);
            // And then it works.
            after.restore(chose,profile,"exile");
            check(state(profile).equals(is("day 1"))&&!new File(profile,"characters.db-wal").exists(),"again: "+where);
            check(after.create(profile,"exile")&&states(after.list()).equals(Arrays.asList("day 1","day 6","day 5","day 4","day 3")),states(after.list())+": "+where);
            clean(profile,new File(now,"client"));
            ends[old?0:went?1:2]++;
        },now.getPath(),chosen);
        System.out.println("  Cut off "+cuts+" times: "+ends[0]+" with the old state, "+ends[1]+" completed afterwards, "+ends[2]+" with the new state");
        check(cuts>60&&ends[0]>10&&ends[1]>10,"too few cuts "+Arrays.toString(ends));
    }

    public static void main(String[] args)throws Exception {
        if(args.length==2){
            File home=new File(args[0]);
            new SaveCopies(new File(home,"client"),new Phone(home)).restore(new File(home,"client/LocalExile/saves/"+args[1]),new File(home,"data"),"exile");
            System.out.println(Cut.DONE);
            return;
        }
        File home=Files.createTempDirectory("e4-saves").toFile();
        try{
            ordinary(new File(home,"ordinary"));damaged(new File(home,"damaged"));interrupted(new File(home,"interrupted"));
        }finally{ProfileStore.remove(home);}
        System.out.println("Copies of the characters passed");
    }
}
