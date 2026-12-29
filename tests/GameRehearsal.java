package io.github.russianranger.exile4android;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Takes the app's own code through a player's whole path with the real programs: choose, prepare, play, save, come back. */
public final class GameRehearsal {
    private static File proot,root,work,profile;
    private static boolean fast;
    private static final List<String> notes=new ArrayList<>();
    private static final AtomicBoolean cancel=new AtomicBoolean();
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private static LocalGame game(File client)throws Exception {
        File session=new File(work,"session");
        new RunLogs(new File(work,"logs")).collect("game",session,new File(profile,"logs"));
        ProfileStore.remove(session);ProfileStore.mkdir(session);
        notes.clear();cancel.set(false);
        Runner runner=new Runner(RuntimeRehearsal.device(assets),new Events(){
            public void status(String text){}
            public void detail(String note){notes.add(note);System.out.println("  "+note);if(note.contains("[2/2] game-pack (")&&stopEarly)cancel.set(true);}
            public void progress(String text,boolean frames){shown=text;}
            public void check()throws InterruptedIOException {if(cancel.get()||building())throw new InterruptedIOException();}
        },proot,new File(System.getenv("PROOT_LOADER")),root,session,new File(work,"t"));
        // Cool mode with cores that this machine has, one of them for the servers.
        runner.cores="0";runner.moreCores="0,1";
        return new LocalGame(runner,profile,client);
    }
    private static File assets=new File("app/src/main/assets");
    private static String account="";
    /** The copies of the characters, checked by the servers' own database program. */
    private static SaveCopies copies(File client){
        return new SaveCopies(client,new SaveCopies.Host(){
            public String check(File folder)throws Exception {
                File own=new File(work,"check");
                ProfileStore.remove(own);ProfileStore.mkdir(own);
                Runner runner=new Runner(RuntimeRehearsal.device(assets),RuntimeRehearsal.events(0),proot,new File(System.getenv("PROOT_LOADER")),root,own,new File(work,"c"));
                try{return SaveCheck.of(runner,folder,fast);}
                finally{System.out.print(new String(Files.readAllBytes(new File(own,"saves.log").toPath()),StandardCharsets.UTF_8).replaceAll("(?m)^","  "));}
            }
            public void account(String name){account=name;}
            public void sync(File folder){}
        });
    }
    private static volatile boolean stopEarly,stopBuilding;
    private static long seen;
    /** Two seconds into the first start, when the servers' database has its tables but not all of their rows. */
    private static boolean building(){
        if(!stopBuilding||new File(profile,"data/client.db").length()==0)return false;
        if(seen==0)seen=System.nanoTime();
        return System.nanoTime()-seen>2e9;
    }
    private static volatile String shown="";

    /** Path, size, date and content of everything in a folder, without the game's own large program twice. */
    private static Map<String,String> state(File folder)throws Exception {
        Map<String,String> all=new TreeMap<>();
        List<Path> files=new ArrayList<>();
        try(java.util.stream.Stream<Path> walk=Files.walk(folder.toPath())){walk.filter(Files::isRegularFile).forEach(files::add);}
        for(Path file:files){
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            try(InputStream in=Files.newInputStream(file)){
                byte[] buffer=new byte[1<<20];
                int n;
                while((n=in.read(buffer))!=-1)md.update(buffer,0,n);
            }
            all.put(folder.toPath().relativize(file).toString(),Files.getLastModifiedTime(file)+" "+ProfileStore.hash(md.digest()));
        }
        return all;
    }
    private static Set<String> changed(Map<String,String> before,Map<String,String> after){
        Set<String> names=new TreeSet<>(before.keySet());names.addAll(after.keySet());
        names.removeIf(name->Objects.equals(before.get(name),after.get(name)));
        return names;
    }
    /** What the game does first: it asks the patch server for the checksum of its archive. */
    private static String greeting()throws IOException {
        try(Socket socket=new Socket("127.0.0.1",12995)){
            socket.setSoTimeout(10000);
            socket.getOutputStream().write(new byte[]{1,7});
            DataInputStream in=new DataInputStream(socket.getInputStream());
            check(in.readByte()==2,"patch server's answer");
            byte[] hash=new byte[32];in.readFully(hash);
            byte[] web=new byte[2*in.readUnsignedShort()];in.readFully(web);
            check(new String(web,StandardCharsets.UTF_16LE).equals("http://127.0.0.1:18080/"),"web address");
            return ProfileStore.hash(hash);
        }
    }
    /** The checksum that the game keeps in its archive's first folder. */
    private static String checksum(File archive)throws IOException {
        try(RandomAccessFile file=new RandomAccessFile(archive,"r")){
            file.seek(12);
            file.seek(Long.reverseBytes(file.readLong())+16);
            byte[] hash=new byte[32];file.readFully(hash);
            return ProfileStore.hash(hash);
        }
    }
    private static byte[] list(File client,boolean steam)throws IOException {return Files.readAllBytes(new File(client,steam?"gateway_list.txt":"Content.ggpk").toPath());}
    /** Only the list itself may differ, a single place of a few kilobytes. LocalExile's own way would change more of the archive. */
    private static void onlyTheList(byte[] before,byte[] after){
        check(before.length==after.length,"the archive has another size");
        int first=0,last=before.length-1;
        while(first<last&&before[first]==after[first])first++;
        while(last>first&&before[last]==after[last])last--;
        String was=new String(before,first,last-first,StandardCharsets.ISO_8859_1);
        System.out.println("  "+(last-first)+" bytes differ from "+first+" on");
        check(first>28&&last-first<4000&&was.contains(".\0e\0x\0a\0m\0p\0l\0e\0"),"more than the list has changed");
    }
    private static void refused(String reason,Callable job)throws Exception {
        try{job.call();throw new AssertionError("accepted without: "+reason);}
        catch(Stop e){check(e.getMessage().contains(reason),e.getMessage());System.out.println("  refused: "+e.getMessage());}
    }
    /** Stands in for an update of the game: its program is another one. */
    private static void resize(File client,boolean steam,int bytes)throws IOException {
        try(RandomAccessFile program=new RandomAccessFile(new File(client,steam?"PathOfExileSteam.exe":"PathOfExile.exe"),"rw")){program.setLength(program.length()+bytes);}
    }
    private interface Callable { void call()throws Exception; }
    private static volatile String affinity="";
    /** Where PRoot and the three servers may run, as the system says it. */
    private static String affinities(){
        List<String> found=new ArrayList<>();
        ProcessHandle.current().descendants().forEach(process->{
            try{
                String name=new String(Files.readAllBytes(Paths.get("/proc/"+process.pid()+"/comm"))).trim();
                if(!name.equals("proot")&&!name.startsWith("GameServer"))return;
                for(String line:Files.readAllLines(Paths.get("/proc/"+process.pid()+"/status")))if(line.startsWith("Cpus_allowed_list"))found.add(line.split("\\s+")[1]);
            }catch(IOException gone){/* It has just ended. */}
        });
        return found.toString();
    }
    private static void play(File client,Callable whenUp)throws Exception {
        boolean[] stopping={false};
        LocalGame game=game(client);
        game.serve(fast,new LocalGame.Phase(){
            public void ready(){try{whenUp.call();}catch(Exception e){throw new AssertionError(e);}}
            public boolean over(boolean asked){
                if(!asked&&notes.contains("Cool mode · cores 0")){affinity=affinities();cancel.set(true);}
                return asked;
            }
            public void stopping(){stopping[0]=true;}
        });
        check(stopping[0]&&notes.stream().anyMatch(note->note.startsWith("Progress saved")),"no confirmed save: "+notes);
        // The start may use everything. The servers of the running game stay on theirs, and so does PRoot.
        check(notes.stream().filter(note->note.equals("Cool mode · cores 0")).count()==1&&affinity.equals("[0, 0, 0, 0]"),"cores "+affinity+" "+notes);
        check(game.load!=null&&game.load[2]>300&&game.world.players()==0,"what the session has cost");
        check(game.summary.matches(".* · During [0-9]+ min of play: servers [0-9.]+%, PRoot [0-9.]+% of one core, [0-9]{3,4} MB · Saved in .*"),game.summary);
        System.out.println("  "+game.summary);
    }

    /** The script does not hear that the session is over, and measuring fails as well. The game server still has to save. */
    private static void deaf(File client)throws Exception {
        File own=new File(work,"deaf");
        ProfileStore.mkdir(own);
        for(String name:new String[]{"proot_check.sh","server_session.sh"}){
            String text=new String(Files.readAllBytes(new File(assets,name).toPath()),StandardCharsets.UTF_8);
            if(name.startsWith("server")){
                check(text.contains("then cancel; fi"),"the script has changed");
                text=text.replace("then cancel; fi","then [ -n \"$serving\" ] && sleep \"$1\" || cancel; fi");
            }
            Files.write(new File(own,name).toPath(),text.getBytes(StandardCharsets.UTF_8));
        }
        File real=assets;
        assets=own;
        long began=System.nanoTime();
        try{
            LocalGame game=game(client);
            game.serve(fast,new LocalGame.Phase(){
                public void ready(){cancel.set(true);}
                public boolean over(boolean asked){throw new IllegalStateException("no gauges");}
                public void stopping(){}
            });
            check(notes.stream().filter(note->note.startsWith("Session watch · java.lang.IllegalStateException")).count()==1,"no word about the gauges: "+notes);
            check(notes.contains("Progress saved by the game server itself")&&game.summary.endsWith(" · Saved directly"),notes+" "+game.summary);
        }finally{assets=real;ProfileStore.remove(own);}
        System.out.println("  Saved without the script after "+(System.nanoTime()-began)/1000000000+" s");
    }

    /** Arguments: proot, runtime folder, work folder, client folder, fast or compatibility. */
    public static void main(String[] args)throws Exception {
        proot=new File(args[0]);root=new File(args[1]).getCanonicalFile();work=new File(args[2]);fast=args[4].equals("fast");
        profile=new File(work,"profile");
        File client=new File(args[3]).getCanonicalFile(),data=new File(profile,"data"),kept=LoginList.kept(client);
        boolean steam=!new File(client,"Content.ggpk").isFile();
        ProfileStore.remove(work);ProfileStore.mkdir(work);
        String[] copied={"Game.exe","Game.patched.exe"};
        // LocalExile on a PC has been here before. Its two files are of an older game, and made with other keys.
        if(steam)for(String name:copied)Files.write(new File(client,name).toPath(),("of a PC: "+name).getBytes(StandardCharsets.UTF_8));
        Map<String,String> untouched=state(client);
        byte[] list=list(client,steam);

        System.out.println("Check the folder");
        ClientFolder.look(client);
        SetupProgress found=game(client).check(fast);
        check(found.version.equals("3.29.3c (stand-in for tests, build 0)"),found.version);
        check(state(client).equals(untouched),"the check changed the folder");

        System.out.println("Cancel while the game data is read");
        stopEarly=true;
        try{game(client).setup(fast,"exile","some secret");throw new AssertionError("not cancelled");}
        catch(InterruptedIOException expected){}
        stopEarly=false;
        check(!new File(data,"game-files.zip").exists(),"finished before the cancel");
        System.out.println("Prepare it without an account");
        refused("Choose an account name",()->game(client).setup(fast,null,null));
        System.out.println("Cancel while the servers build their database, and undo");
        stopBuilding=true;
        LocalGame first=game(client);
        try{first.setup(fast,"exile","some secret");throw new AssertionError("not cancelled");}
        catch(InterruptedIOException expected){}
        stopBuilding=false;
        check(first.account.equals("exile")&&ClientFolder.changed(client),"account "+first.account);
        check(ClientFolder.undo(client).isEmpty()&&Arrays.equals(list,list(client,steam))&&!ClientFolder.changed(client),"undo after a cancel");
        System.out.println("Prepare it");
        long began=System.nanoTime();
        game(client).setup(fast,"exile","some secret");
        System.out.printf("  %.1f s, last shown: %s%n",(System.nanoTime()-began)/1e9,shown);
        Map<String,String> prepared=state(client);
        Set<String> expected=new TreeSet<>(Arrays.asList("Game.exe","Game.patched.exe","LocalExile/made.txt","LocalExile/"+kept.getName(),steam?"gateway_list.txt":"Content.ggpk",
            "LocalExile/extracted/client-constants.json","LocalExile/extracted/contents.txt","LocalExile/extracted/extract-stamps.json","LocalExile/extracted/game-files.zip"));
        if(steam)for(String name:copied){
            expected.add("LocalExile/kept/"+name);
            check(untouched.get(name).equals(prepared.get("LocalExile/kept/"+name)),"a file of the PC is lost: "+name);
        }
        check(changed(untouched,prepared).equals(expected),"changed "+changed(untouched,prepared));
        check(Prepared.changed(profile,client)==null,"it has changed since: "+Prepared.changed(profile,client));
        byte[] original=Files.readAllBytes(kept.toPath());
        if(!steam)onlyTheList(list,list(client,false));
        check(LoginList.describe(client).contains("14 servers, 14 lead here, original kept"),LoginList.describe(client));
        check(data.list((d,name)->name.endsWith(".tmp")).length==0,"unfinished extraction left behind");

        System.out.println("Play");
        String[] hash={""};
        play(client,()->hash[0]=greeting());
        check(Prepared.changed(profile,client)==null,"a session has changed the game: "+Prepared.changed(profile,client));
        check(hash[0].equals(steam?"0".repeat(64):checksum(new File(client,"Content.ggpk"))),"checksum "+hash[0]);
        SaveCopies copies=copies(client);
        check(copies.create(data,"exile"),"nobody has checked the copy");

        System.out.println("Prepare it again, with a new password");
        LocalGame again=game(client);
        again.setup(fast,null,"another secret");
        String log=new String(Files.readAllBytes(new File(work,"session/setup.log").toPath()),StandardCharsets.UTF_8);
        check(again.account.equals("exile")&&log.contains("password of exile changed")&&!log.contains("another secret"),"new password "+log);
        check(Arrays.equals(original,Files.readAllBytes(kept.toPath())),"original list lost");
        check(state(client).get(steam?"gateway_list.txt":"Content.ggpk").equals(prepared.get(steam?"gateway_list.txt":"Content.ggpk")),"game files changed twice");

        System.out.println("A new installation of the app, with the copy of the characters");
        ProfileStore.remove(profile);
        copies.restore(copies.list()[0],data,"");
        check(account.equals("exile"),"account name");
        game(client).setup(fast,null,null);
        check(notes.contains("Game data brought back from the game folder")&&notes.stream().noneMatch(note->note.contains("game-pack")),"the game was read again: "+notes);
        check(Arrays.equals(original,Files.readAllBytes(kept.toPath())),"original list lost");
        check(!new File(data,"gateway_list.original.txt").exists(),"LocalExile has changed the list itself");
        play(client,()->check(greeting().equals(hash[0]),"checksum"));
        System.out.println("A script that does not hear the end");
        deaf(client);

        System.out.println("Undo, and prepare it once more");
        check(ClientFolder.undo(client).isEmpty(),"the original list is there");
        Map<String,String> undone=state(client);
        Set<String> left=changed(untouched,undone);
        left.removeIf(name->name.startsWith("LocalExile/saves/"));
        // Of the game's own files only the date of this one differs.
        check(left.equals(new TreeSet<>(Arrays.asList(steam?"gateway_list.txt":"Content.ggpk","LocalExile/made.txt"))),"undo left "+left);
        check(Arrays.equals(list,list(client,steam)),"not the original list");
        check(!ClientFolder.changed(client)&&copies.list().length==1&&!GameData.kept(client),"copies of the characters");
        game(client).check(fast);
        game(client).setup(fast,null,null);
        check(Arrays.equals(original,Files.readAllBytes(kept.toPath()))&&ClientFolder.changed(client),"original list lost");

        System.out.println("A patched copy that is gone");
        Files.delete(new File(client,"Game.patched.exe").toPath());
        refused("Prepare the folder again",()->play(client,()->{}));
        System.out.println("A game that has updated itself");
        resize(client,steam,4096);
        check(Prepared.changed(profile,client).contains(" is not "),"nobody sees that: "+Prepared.changed(profile,client));
        Map<String,String> updated=state(client);
        refused("updated itself",()->game(client).check(fast));
        refused("updated itself",()->game(client).setup(fast,null,null));
        check(state(client).equals(updated),"changed "+changed(updated,state(client)));
        System.out.println("A game that was prepared elsewhere and came without its original list");
        resize(client,steam,-4096);
        Files.delete(kept.toPath());
        byte[] local=list(client,steam);
        game(client).setup(fast,null,null);
        check(!kept.exists()&&ClientFolder.undo(client).startsWith("The login list stays"),"a changed list was taken for the original");
        check(Arrays.equals(local,list(client,steam))&&!ClientFolder.changed(client),"undo without the original list");
        System.out.println("Result: passed");
        check(RuntimeRehearsal.left()==0,"programs left running");
    }
}
