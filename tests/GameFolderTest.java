package io.github.russianranger.exile4android;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** What the app accepts as a game folder, and what it puts there and takes out again. */
public final class GameFolderTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private interface Job { void run()throws Exception; }
    private static void refused(String reason,Job job)throws Exception {
        try{job.run();throw new AssertionError("accepted: "+reason);}
        catch(Stop e){check(e.getMessage().contains(reason),e.getMessage());}
    }
    private static File file(File folder,String name,long size)throws IOException {
        File file=new File(folder,name);
        ProfileStore.mkdir(file.getParentFile());
        try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.setLength(size);}
        return file;
    }
    private static void text(File folder,String name,String text)throws IOException {
        ProfileStore.mkdir(folder);
        Files.write(new File(folder,name).toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    private static String text(File folder,String name)throws IOException {return new String(Files.readAllBytes(new File(folder,name).toPath()),StandardCharsets.UTF_8);}

    private static void folders(File home)throws Exception {
        long program=79394136;
        File alone=new File(home,"alone"),steam=new File(home,"steam");
        refused("not there",()->ClientFolder.look(alone));
        file(alone,"PathOfExile.exe",program);
        refused("No game files here",()->ClientFolder.look(alone));
        file(alone,"PoE 3.29.3c.ZIP",5L<<30);
        refused("still in the file \"PoE 3.29.3c.ZIP\"",()->ClientFolder.look(alone));
        Files.delete(new File(alone,"PoE 3.29.3c.ZIP").toPath());
        file(alone,"Content.ggpk",5L<<30);   // sparse
        ClientFolder.look(alone);
        refused("Choose the folder \"alone\" itself",()->ClientFolder.look(home));
        check(ClientFolder.program(alone)==program&&ClientFolder.missing(alone)==2*program,"sizes");
        check(!ClientFolder.changed(alone),"an untouched folder");
        file(alone,"Game.exe",program);
        check(ClientFolder.original(alone)==program&&ClientFolder.original(home)==0,"the copies must not count as the original");

        file(steam,"Bundles2/_.index.bin",9);
        file(steam,"PathOfExileSteam.exe",program);
        ClientFolder.look(steam);
        file(steam,"Content.ggpk",4096);
        refused("small Content.ggpk",()->ClientFolder.look(steam));
        Files.delete(new File(steam,"Content.ggpk").toPath());
        Files.move(new File(steam,"PathOfExileSteam.exe").toPath(),new File(steam,"PathOfExileEGS.exe").toPath());
        refused("Epic",()->ClientFolder.look(steam));

        // LocalExile may take an old Game.exe although the game beside it has moved on.
        ClientFolder.unchanged(alone,"PathOfExile.exe");
        refused("updated itself",()->ClientFolder.unchanged(alone,"Game.exe"));
        file(alone,"PathOfExile.exe",900000);   // only the small launcher
        ClientFolder.unchanged(alone,"Game.exe");
    }

    private static final byte[] LIST="Texas;Texas (US);dal.login.example.com:20481;dal.example.com;false\r\n".getBytes(StandardCharsets.UTF_16LE);
    /** A game program of the size that counts as one, with a mark in its middle. */
    private static void program(File folder,String name,String mark)throws IOException {
        try(RandomAccessFile out=new RandomAccessFile(file(folder,name,17<<20),"rw")){out.setLength(17<<20);out.seek(9<<20);out.write(mark.getBytes(StandardCharsets.UTF_8));}
    }
    /** The marks of the programs in a folder, and what else is there. Empty for a file that is no program. */
    private static String look(File folder)throws IOException {
        Map<String,String> all=new TreeMap<>();
        for(File file:Objects.requireNonNull(folder.listFiles()))if(!file.getName().matches("Bundles2|LocalExile")){
            byte[] mark=new byte[20];
            if(file.length()==17<<20)try(RandomAccessFile in=new RandomAccessFile(file,"r")){in.seek(9<<20);in.readFully(mark);}
            all.put(file.getName(),new String(mark,StandardCharsets.UTF_8).trim());
        }
        return all.toString();
    }
    /** A Steam copy of the game. */
    private static File game(File folder)throws IOException {
        file(folder,"Bundles2/_.index.bin",9);program(folder,"PathOfExileSteam.exe","the game");
        Files.write(new File(folder,"gateway_list.txt").toPath(),LIST);
        return folder;
    }
    /** What LocalExile does during setup. */
    private static void setup(File folder,String keys)throws IOException {
        Files.deleteIfExists(new File(folder,"Game.patched.exe").toPath());
        if(new File(folder,"PathOfExileSteam.exe").exists())program(folder,"Game.exe","the game");
        program(folder,"Game.patched.exe",keys);
    }
    private static final String GAME="{PathOfExileSteam.exe=the game, gateway_list.txt=}",READY="{Game.exe=the game, Game.patched.exe=my keys, PathOfExileSteam.exe=the game, gateway_list.txt=}";
    private static final String DESKTOP="{Game.exe=an older game, Game.patched.exe=the keys of a PC, PathOfExileSteam.exe=the game, gateway_list.txt=}";
    private static void desktop(File folder)throws IOException {game(folder);program(folder,"Game.exe","an older game");program(folder,"Game.patched.exe","the keys of a PC");}

    /** What setup has made goes again, and the login list comes back. Whatever else has the same names is the player's. */
    private static void ownership(File home)throws Exception {
        File plain=game(new File(home,"plain"));
        long size=17<<20;
        check(ClientFolder.missing(plain)==2*size&&!ClientFolder.occupied(plain)&&!ClientFolder.changed(plain),"an untouched folder");
        for(int turn=0;turn<2;turn++){
            ClientFolder.claim(plain,"PathOfExileSteam.exe");LoginList.point(plain);
            check(ClientFolder.changed(plain),"a setup that was cut off at once");
            setup(plain,"my keys");ClientFolder.claimed(plain);
            text(ClientFolder.own(plain),"notes.txt","mine");
            check(look(plain).equals(READY)&&ClientFolder.changed(plain)&&!ClientFolder.occupied(plain)&&ClientFolder.missing(plain)==0,"prepared "+look(plain));
        }
        for(int i=0;i<2;i++){
            check(ClientFolder.undo(plain).isEmpty()&&!ClientFolder.changed(plain)&&look(plain).equals(GAME),"undo "+i+" "+look(plain));
            check(Arrays.equals(Files.readAllBytes(new File(plain,"gateway_list.txt").toPath()),LIST),"list");
            check(Arrays.equals(names(ClientFolder.own(plain)),new String[]{"made.txt","notes.txt"}),"left "+Arrays.toString(names(ClientFolder.own(plain))));
        }

        // A LocalExile on a PC has made files of the same names. Version 0.6.1 took them for its own.
        File pc=new File(home,"pc"),kept=new File(ClientFolder.own(pc),"kept");
        desktop(pc);
        check(!ClientFolder.changed(pc)&&ClientFolder.occupied(pc)&&ClientFolder.missing(pc)==2*size,"not ours");
        check(ClientFolder.undo(pc).isEmpty()&&look(pc).equals(DESKTOP)&&!ClientFolder.changed(pc),"undo without a setup: "+look(pc));
        for(int turn=0;turn<3;turn++){
            ClientFolder.claim(pc,"PathOfExileSteam.exe");
            check(look(pc).equals(GAME)&&ClientFolder.changed(pc)&&!ClientFolder.occupied(pc),"in the way "+look(pc));
            // Cut off before LocalExile has made anything, in the middle of it, and not at all.
            if(turn==1)file(pc,"Game.exe",5000);
            if(turn==2){LoginList.point(pc);setup(pc,"my keys");ClientFolder.claimed(pc);ClientFolder.claim(pc,"PathOfExileSteam.exe");setup(pc,"my new keys");ClientFolder.claimed(pc);}
            check(ClientFolder.undo(pc).isEmpty()&&look(pc).equals(DESKTOP)&&!kept.exists()&&!ClientFolder.changed(pc),"back again "+turn+" "+look(pc));
        }
        // He has changed one of ours afterwards. Undo leaves it and says so, and a new setup does not destroy it.
        ClientFolder.claim(pc,"PathOfExileSteam.exe");setup(pc,"my keys");ClientFolder.claimed(pc);
        program(pc,"Game.patched.exe","my own patch");
        String taken=", because another file has that place.";
        check(ClientFolder.undo(pc).equals("Game.patched.exe stays, because somebody has changed it since it was made. LocalExile/kept still holds Game.patched.exe"+taken)&&look(pc).equals(DESKTOP.replace("the keys of a PC","my own patch")),"changed "+look(pc));
        check(ClientFolder.changed(pc)&&Arrays.equals(names(kept),new String[]{"Game.patched.exe"}),"the other one is lost");
        ClientFolder.claim(pc,"PathOfExileSteam.exe");setup(pc,"my keys");ClientFolder.claimed(pc);
        check(Arrays.equals(names(kept),new String[]{"Game.exe","Game.patched.exe","Game.patched.exe.2"})&&look(kept).contains("Game.patched.exe.2=my own patch"),"put aside "+look(kept));
        check(ClientFolder.undo(pc).equals("LocalExile/kept still holds Game.patched.exe.2"+taken)&&look(pc).equals(DESKTOP)&&look(kept).equals("{Game.patched.exe.2=my own patch}")&&!ClientFolder.changed(pc),"undo "+look(pc)+" "+look(kept));

        // The very same copy was there before. It is the player's too, and it stays whole if setup is cut off.
        File same=game(new File(home,"same"));
        program(same,"Game.exe","the game");
        ClientFolder.claim(same,"PathOfExileSteam.exe");file(same,"Game.exe",5000);
        check(ClientFolder.undo(same).isEmpty()&&look(same).equals("{Game.exe=the game, PathOfExileSteam.exe=the game, gateway_list.txt=}"),"the same copy "+look(same));
        // Where the game has no program of its own, Game.exe is the only one.
        File only=game(new File(home,"only"));
        Files.delete(new File(only,"PathOfExileSteam.exe").toPath());program(only,"Game.exe","the only one");
        check(!ClientFolder.occupied(only)&&ClientFolder.missing(only)==size,"the player's only program");
        ClientFolder.claim(only,"Game.exe");setup(only,"my keys");ClientFolder.claimed(only);
        check(ClientFolder.missing(only)==0&&ClientFolder.undo(only).isEmpty()&&look(only).equals("{Game.exe=the only one, gateway_list.txt=}"),"the only program "+look(only));

        // A folder that an older version has prepared. It left no list of its files, but the original login list.
        File old=game(new File(home,"old"));
        LoginList.point(old);setup(old,"my keys");
        check(ClientFolder.changed(old)&&!ClientFolder.occupied(old)&&ClientFolder.missing(old)==0,"of an older version");
        check(ClientFolder.undo(old).isEmpty()&&look(old).equals(GAME)&&!ClientFolder.changed(old),"undo for an older version "+look(old));
        LoginList.point(old);setup(old,"my keys");Files.delete(new File(ClientFolder.own(old),"made.txt").toPath());
        ClientFolder.claim(old,"PathOfExileSteam.exe");setup(old,"my new keys");ClientFolder.claimed(old);
        check(!new File(ClientFolder.own(old),"kept").exists()&&ClientFolder.undo(old).isEmpty()&&look(old).equals(GAME),"prepared again by this version "+look(old));
        // The list was changed somewhere else, and nobody has the original. Then it stays, and he hears about that.
        LoginList.point(old);Files.delete(LoginList.kept(old).toPath());
        ClientFolder.claim(old,"PathOfExileSteam.exe");setup(old,"my keys");ClientFolder.claimed(old);
        check(ClientFolder.undo(old).startsWith("The login list stays")&&look(old).equals(GAME)&&!ClientFolder.changed(old),"undo without the original list");
    }
    /** Preparing a folder with files of a PC, and taking that out again, both cut off at every place. */
    private static void cut(File home)throws Exception {
        File start=new File(home,"start"),now=new File(home,"now"),trace=home;
        desktop(start);
        Cut.Before again=()->{
            ProfileStore.remove(now);
            if(new ProcessBuilder("cp","-a","--sparse=always",start.getPath(),now.getPath()).inheritIO().start().waitFor()!=0)throw new IOException("cp");
        };
        // Whatever was on its way, undo leads back to what was there before.
        int first=Cut.everywhere(trace,GameFolderTest.class,again,(done,where)->{
            check(done||ClientFolder.changed(now)||look(now).equals(DESKTOP),"nobody offers undo: "+look(now)+" "+where);
            check(ClientFolder.undo(now).isEmpty()&&look(now).equals(DESKTOP),"undo: "+look(now)+" "+where);
            check(!new File(ClientFolder.own(now),"kept").exists()&&Arrays.equals(Files.readAllBytes(new File(now,"gateway_list.txt").toPath()),LIST),"left "+where);
        },"prepare",now.getPath());
        prepare(start);
        check(look(start).equals(READY),"prepared "+look(start));
        int second=Cut.everywhere(trace,GameFolderTest.class,again,(done,where)->{
            check(done||ClientFolder.changed(now)||look(now).equals(DESKTOP),"nobody offers to repeat it: "+look(now)+" "+where);
            // He presses Undo again, or he prepares the folder again and takes that out.
            if(where.contains("KILL"))prepare(now);
            check(ClientFolder.undo(now).isEmpty()&&look(now).equals(DESKTOP)&&!ClientFolder.changed(now),"undo again: "+look(now)+" "+where);
            check(!new File(ClientFolder.own(now),"kept").exists()&&Arrays.equals(Files.readAllBytes(new File(now,"gateway_list.txt").toPath()),LIST),"left "+where);
        },"undo",now.getPath());
        System.out.println("  Cut off "+first+" times while preparing, and "+second+" times during undo");
        check(first>10&&second>10,"too few cuts");
    }
    private static void prepare(File folder)throws IOException {
        ClientFolder.claim(folder,"PathOfExileSteam.exe");LoginList.point(folder);setup(folder,"my keys");ClientFolder.claimed(folder);
    }

    /** Before every start: is the game still the one that was prepared, down to the last byte of what is going to run? */
    private static void same(File home)throws Exception {
        File steam=game(new File(home,"steam")),alone=game(new File(home,"alone")),profile=new File(home,"profile");
        ProfileStore.mkdir(profile);
        Files.write(new File(alone,"Content.ggpk").toPath(),sealed(LoginListTest.archive(LIST,false,new long[1]),(byte)7));
        for(File game:new File[]{steam,alone}){
            boolean archive=game==alone;
            LoginList.point(game);setup(game,"my keys");
            Prepared.forget(profile);
            check(!Prepared.known(profile),"known");
            Prepared.note(profile,game);
            check(Prepared.known(profile)&&Prepared.changed(profile,game)==null,"unchanged: "+Prepared.changed(profile,game));
            // The size is the same in all of these. That was all that version 0.6.1 looked at.
            for(String name:archive?new String[]{"Game.patched.exe","PathOfExileSteam.exe"}:new String[]{"Game.patched.exe","PathOfExileSteam.exe","Bundles2/_.index.bin"}){
                File file=new File(game,name);
                byte[] before=Files.readAllBytes(file.toPath());
                java.nio.file.attribute.FileTime date=Files.getLastModifiedTime(file.toPath());
                byte[] after=before.clone();after[after.length/2]^=1;
                Files.write(file.toPath(),after);
                // What runs is read as a whole. Nobody can hide a change of it behind an old date.
                if(name.equals("Game.patched.exe"))Files.setLastModifiedTime(file.toPath(),date);
                else check(file.setLastModified(date.toMillis()+5000),"date");
                check((name+" is not the same as when the folder was prepared").equals(Prepared.changed(profile,game)),name+": "+Prepared.changed(profile,game));
                Files.write(file.toPath(),before);
                // Another date alone means nothing. Memory cards can lose it.
                check(file.setLastModified(date.toMillis()+3600000)&&Prepared.changed(profile,game)==null,"another date: "+Prepared.changed(profile,game));
                Files.write(file.toPath(),Arrays.copyOf(before,before.length-1));
                check(Prepared.changed(profile,game).startsWith(name+" is not the same"),"shorter");
                Files.delete(file.toPath());
                check(Prepared.changed(profile,game).equals(name+" is not there any more"),"gone: "+Prepared.changed(profile,game));
                Files.write(file.toPath(),before);
            }
            // The game or its launcher has put its own list back. The changed program must not go to the real servers.
            File list=new File(game,archive?"Content.ggpk":"gateway_list.txt");
            byte[] ours=Files.readAllBytes(list.toPath());
            LoginList.restore(game);
            check(Prepared.changed(profile,game).equals("The login list of the game does not lead to this device any more"),"list: "+Prepared.changed(profile,game));
            Files.write(list.toPath(),ours);
            check(Prepared.changed(profile,game)==null,"list again");
            if(archive){
                // Maybe the game itself changes the checksum that the archive keeps of itself, or writes at its end. Then it
                // must not have to be prepared before every session. Only less than before means that something is missing.
                Files.write(list.toPath(),sealed(ours,(byte)8));
                check(Prepared.changed(profile,game)==null,"another checksum: "+Prepared.changed(profile,game));
                Files.write(list.toPath(),Arrays.copyOf(ours,ours.length+100));
                check(Prepared.changed(profile,game)==null,"longer archive: "+Prepared.changed(profile,game));
                Files.write(list.toPath(),Arrays.copyOf(ours,ours.length-1));
                check(Prepared.changed(profile,game).startsWith("Content.ggpk is not the same"),"shorter archive");
                Files.write(list.toPath(),ours);
            }
        }
        text(profile,"prepared.txt","half a li");
        check(Prepared.changed(profile,steam).equals("The app's note about the game folder cannot be read"),"a damaged note");
        // Prepared by an older version, which left no note.
        Prepared.forget(profile);
        check(Prepared.adopt(profile,steam)&&Prepared.changed(profile,steam)==null,"an older version");
        Prepared.forget(profile);
        Files.write(new File(steam,"gateway_list.txt").toPath(),LIST);
        check(!Prepared.adopt(profile,steam)&&!Prepared.known(profile),"with the list of the real servers");
        LoginList.point(steam);file(steam,"Game.patched.exe",5000);
        check(!Prepared.adopt(profile,steam),"half a program");

        // What the patch server tells the game about the archive.
        File data=new File(home,"data");
        check(GameData.checksum(data).isEmpty()&&LoginList.root(steam)==null,"no checksum");
        text(data,"client-constants.json","{\"HncMask\":\"00\",\"GgpkRootHash\":\""+"0A".repeat(32)+"\"}");
        check(GameData.checksum(data).equals("0a".repeat(32))&&LoginList.root(alone).equals("07".repeat(32)),"checksums "+GameData.checksum(data)+" "+LoginList.root(alone));
        text(data,"client-constants.json","{\"HncMask\":\"00\",\"GgpkRootHash\":\"\"}");
        check(GameData.checksum(data).isEmpty(),"an empty checksum");
        Files.write(new File(alone,"Content.ggpk").toPath(),new byte[100]);
        check(LoginList.root(alone).isEmpty(),"no archive at all");
    }
    /** An archive with this checksum of its content, 32 times the same byte. */
    private static byte[] sealed(byte[] archive,byte sum){
        byte[] all=archive.clone();
        int root=(int)java.nio.ByteBuffer.wrap(all).order(java.nio.ByteOrder.LITTLE_ENDIAN).getLong(12);
        Arrays.fill(all,root+16,root+48,sum);
        return all;
    }

    private static String[] names(File folder){String[] all=folder.list();Arrays.sort(all);return all;}
    /** What versions before 0.10.0 have put into the folder for another app goes with undo. Everything else stays. */
    private static void older(File home)throws Exception {
        File client=new File(home,"game"),own=ClientFolder.own(client);
        game(client);
        String[] ours={"LocalExile.desktop","start.cmd","settings.ini","settings.id","settings.applied","vulkan.again","watch.exe","game.status","game.close","game.lock","game.settings",
            "Check.desktop","check.cmd","check.txt","check.cores","check.port","Game.patched_d3d11.log","watch_dxgi.log"};
        for(String name:ours)text(own,name,"x");
        text(own,SessionList.NAME,"date\n");text(new File(own,"data"),"characters.db","of a server for a PC");text(own,"notes.txt","mine");text(own,"my.log","mine");
        check(ClientFolder.changed(client)&&ClientFolder.undo(client).isEmpty()&&!ClientFolder.changed(client),"undo");
        check(Arrays.equals(names(own),new String[]{"data","my.log","notes.txt","sessions.csv"}),"left "+Arrays.toString(names(own)));
    }
    private static void logs(File home)throws Exception {
        File client=new File(home,"game");
        check(ClientFolder.logs(client).isEmpty(),"logs of nothing");
        text(new File(client,"logs"),"Client.txt","own");text(ClientFolder.own(client),SessionList.NAME,"date\n");text(ClientFolder.own(client),"notes.txt","no log");
        List<String> found=new ArrayList<>();
        for(File log:ClientFolder.logs(client))found.add(log.getName());
        check(found.equals(Arrays.asList("Client.txt","sessions.csv")),"found "+found);
    }
    public static void main(String[] args)throws Exception {
        if(args.length==2){
            File folder=new File(args[1]);
            if(args[0].equals("prepare"))prepare(folder);else ClientFolder.undo(folder);
            System.out.println(Cut.DONE);
            return;
        }
        File home=Files.createTempDirectory("e4-folder").toFile();
        try{
            folders(new File(home,"a"));ownership(new File(home,"f"));cut(new File(home,"g"));same(new File(home,"h"));older(new File(home,"c"));logs(new File(home,"d"));
            System.out.println("Game folder, what is ours in it, and logs passed");
        }finally{ProfileStore.remove(home);}
    }
}
