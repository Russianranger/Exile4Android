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
        text(ClientFolder.own(pc),Winlator.file(pc).getName(),"");
        check(ClientFolder.changed(pc)&&ClientFolder.undo(pc).isEmpty()&&look(pc).equals(DESKTOP),"undo after the test of Winlator");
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

    private static void settings(File home)throws Exception {
        File client=new File(home,"game");
        ProfileStore.mkdir(client);
        // The helper is a Windows program, which only a full build of the app compiles.
        Winlator.Assets assets=name->name.equals(GameState.PROGRAM)?new ByteArrayInputStream(new byte[]{'M','Z',0,(byte)200}):new FileInputStream("app/src/main/assets/"+name);
        File own=ClientFolder.own(client);
        for(String kind:new String[]{Winlator.DIRECTX,Winlator.VULKAN}){
            // Every start goes through the script, because only it can see whether this container has the settings.
            String start=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(kind,1,30,"3,4,5,6",false)).getName());
            check(start.contains("start.cmd")&&!start.contains("execArgs"),start);
            check(Arrays.equals(Files.readAllBytes(new File(own,GameState.PROGRAM).toPath()),new byte[]{'M','Z',0,(byte)200}),"helper");
            check(text(own,"settings.ini").startsWith("\uFEFF[DISPLAY]\r\n")&&text(own,"settings.ini").contains("device_type="+(kind.equals(Winlator.VULKAN)?"Vulkan":"DirectX11")+"\r\n")&&!text(own,"settings.ini").contains("@"),"renderer");
            check(text(own,"settings.ini").contains("\r\nframerate_limit_enabled=true\r\nframerate_limit=30\r\n"),"limit");
            check(!text(own,Winlator.FIRST).replace("\r\n","").contains("\n"),"line ends");
            check(!Winlator.applied(client,kind),"counts as applied before the start");
            text(own,"settings.applied",text(own,"settings.id"));   // what the script does inside Winlator
            check(Winlator.applied(client,kind)&&text(own,"settings.id").matches("[a-z0-9]+\r\n"),"mark");   // Part of a file name.
            check(Winlator.chosen(client).equals(kind),"a new installation does not know the choice");
            text(own,Winlator.again(client,kind).getName(),"");
            check(!Winlator.applied(client,kind),"apply again");
            Files.delete(Winlator.again(client,kind).toPath());
            File other=Winlator.again(client,kind.equals(Winlator.VULKAN)?Winlator.DIRECTX:Winlator.VULKAN);
            text(own,other.getName(),"");
            check(Winlator.applied(client,kind),"apply the other one again");
            Files.delete(other.toPath());
        }
        check(!Winlator.applied(client,Winlator.DIRECTX),"another renderer counts as applied");
        // The first settings have the limit that the player has chosen here. Without one the game has none either.
        for(int limit:new int[]{40,0}){
            Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.VULKAN,1,limit,"",false));
            check(text(own,"settings.ini").contains("\r\nframerate_limit_enabled="+(limit>0)+"\r\nframerate_limit="+(limit>0?limit:60)+"\r\n"),"limit "+limit);
        }
        // What the game has made of them, as the helper writes it down.
        check(Winlator.own(client).isEmpty(),"settings of no game");
        text(own,"game.settings","[DISPLAY]\r\nresolution_width=1920\r\nresolution_height=1080\r\nframerate_limit_enabled=true\r\nframerate_limit=60\r\n[SOUND]\r\nmute=true\r\n");
        check(Winlator.own(client).equals(Map.of("limit","60","resolution","1920x1080")),"own settings "+Winlator.own(client));
        text(own,"game.settings","framerate_limit_enabled=false\nframerate_limit=30\nresolution_width=x\n");
        check(Winlator.own(client).equals(Map.of("limit","0")),"own settings "+Winlator.own(client));
        // With the game's own settings the script still starts the game and the helper, only without any settings of ours.
        Files.delete(new File(own,"settings.ini").toPath());
        String keep=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.KEEP,1,30,"",false)).getName());
        check(Winlator.chosen(client).equals(Winlator.KEEP)&&Winlator.chosen(new File(home,"none"))==null,"choice");
        text(own,"settings.id","something else");
        check(Winlator.chosen(client)==null,"unknown settings");
        check(keep.contains("start.cmd")&&!new File(own,"settings.ini").exists()&&text(own,"start.cmd").contains("if \"%WANTED%\"==\"keep\" goto play\r\n"),"settings of the player replaced");
        // Undo takes all of this out. The player's own things stay, and so does whatever else lies there.
        text(own,"game.status","end 1 2 3 00000000");text(own,"game.close","");text(own,"game.lock","");text(own,"vulkan.again","");text(own,"Game.patched_d3d11.log","x");
        tested(client,assets);
        text(own,SessionList.NAME,"date\n");text(new File(own,"data"),"characters.db","of a server for a PC");text(own,"notes.txt","mine");
        Winlator.clean(client);
        check(Arrays.equals(names(own),new String[]{"data","notes.txt","sessions.csv"}),"left "+Arrays.toString(names(own)));
        Winlator.clean(new File(home,"none"));
    }
    /** The same start for the short test without the game, and what the app makes of its result. */
    private static void tested(File client,Winlator.Assets assets)throws Exception {
        File own=ClientFolder.own(client);
        check(WinlatorCheck.read(client)==null,"a result before the first test");
        text(own,WinlatorCheck.RESULT,"stage=done");
        String shortcut=text(own,Winlator.check(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.VULKAN,2,40,"3,4,5,6",true),"ff full").getName());
        check(shortcut.contains("LocalExile\\\\\\\\check.cmd\n")&&shortcut.contains("\ncontainer_id:2\n"),shortcut);
        check(extras(shortcut).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=+timestamp,fixme-all,+fps fexcorePreset=PERFORMANCE hudMode=2 nativeFpsLimit=40 performanceBoost=0"),extras(shortcut));
        check(text(own,WinlatorCheck.FIRST).endsWith("start \"\" watch.exe check\r\n")&&WinlatorCheck.read(client)==null,"the last result still counts");
        check(text(own,WinlatorCheck.CORES).equals("ff full"),"the other cores");
        String[][] results={
            {"done device=0 layer=native vulkan=Turnip_Adreno_(TM)_740,_Vulkan_1.3.295 chip=Wrapper(Turnip_Adreno_(TM)_740) picture=right frames=330 ms=11000 sound=1 pad=1 used=1 net=0 data=none",
                "Turnip Adreno (TM) 740 draws 30 pictures a second. The controller works."},
            {"done device=0 layer=translated chip=Turnip picture=right frames=110 ms=11000 sound=0 net=0",
                "Turnip draws 10 pictures a second. No controller was seen. The sound did not play. The graphics layer runs translated. Choose the DXVK version named above to save power."},
            {"done device=0 layer=native vulkan=Wrapper(Turnip),_Vulkan_1.3.1 picture=000000_000000 frames=330 ms=11000",
                "DirectX 11 starts, but the picture comes out wrong. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page, or another DXVK version."},
            {"done device=80070057 vulkan=error_-9","DirectX 11 does not start, error 80070057. Vulkan finds no graphics chip either. Look at the graphics driver of the container."},
            {"graphics vulkan=Turnip,_Vulkan_1.3.1 end=crash","The test stopped while DirectX 11 started, with a crash. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page, or another DXVK version."},
            {"speed device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=0 end=crash","Turnip draws 30 pictures a second. The controller works. The test stopped while it measured the speed, with a crash."},
            {"vulkan cores=4 end=silence","The test stopped while it looked for the graphics chip, without an answer."},{"start","The test stopped at its start."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1","The graphics work, but the test did not find out whether the game can reach the servers on this device. Close Winlator completely and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=no_port data=0","The graphics work, but the test did not find out whether the game can reach the servers on this device. Close Winlator completely and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=0 data=0","Turnip draws 30 pictures a second. No button of the controller was pressed."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=10061","The graphics work, but the game could not reach the servers on this device: error 10061. Switch off any VPN or firewall app, close Winlator completely and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=silence","The graphics work, but the game could not reach the servers on this device: no answer. Switch off any VPN or firewall app, close Winlator completely and test again."}};
        for(int i=0;i<results.length;i++){
            text(own,WinlatorCheck.RESULT,"stage="+results[i][0].replace(" ","\r\n").replace('_',' ')+"\r\n");
            WinlatorCheck check=WinlatorCheck.read(client);
            check(check.text().equals(results[i][1])&&check.good()==results[i][1].contains(" draws ")&&check.speed().isEmpty(),check.good()+" "+check.text()+" "+check.speed());
            check(check.over()==!results[i][0].equals("start"),"over: "+results[i][0]);
        }
        // With an archive in the folder, the test has to have opened it.
        String fine="stage=done\r\ndevice=0\r\nchip=Turnip\r\npicture=right\r\nframes=330\r\nms=11000\r\nsound=1\r\nused=1\r\n";
        File archive=file(client,"Content.ggpk",9);
        String[][] archives={{"net=0 data=0","Turnip draws 30 pictures a second. The controller works."},
            {"net=0 data=8","The graphics work, but the game could not open its archive Content.ggpk as a whole: error 8. If the game is on a memory card, move it to the internal storage and test again."},
            {"net=0 data=none","The graphics work, but the game could not open its archive Content.ggpk as a whole: Winlator does not see it. If the game is on a memory card, move it to the internal storage and test again."},
            {"net=0","The graphics work, but the test did not find out whether the game can open its archive Content.ggpk. Close Winlator completely and test again."},
            {"","The graphics work, but the test did not find out whether the game can reach the servers on this device and whether the game can open its archive Content.ggpk. Close Winlator completely and test again."}};
        for(String[] found:archives){
            text(own,WinlatorCheck.RESULT,fine+found[0].replace(" ","\r\n")+"\r\n");
            WinlatorCheck check=WinlatorCheck.read(client);
            check(check.text().equals(found[1])&&check.good()==found[1].contains(" draws "),check.good()+" "+check.text());
        }
        Files.delete(archive.toPath());
        // How fast it is, in the order in which it is measured. A test that stops there still says what it has found.
        String deck=" A player reports 45 to 60 FPS there outside the endgame, so 30 FPS look ",weak="The graphics chip looks weak for 1280 × 720. Try a lower resolution in the game's menu if it stutters.";
        String[][] speeds={
            {"flops=1500 texels=40000 calls=300 ordered=1 one=5950 swapped=6160 full=8800 four=23000 disk=600",
                "One core does 66 % of a Steam Deck core's work in cool mode and 98 % at full speed."+deck+"possible here in cool mode. The graphics chip is strong enough for 1280 × 720. Fast translation brings only 4 % here, so leave it off."},
            {"flops=600 texels=40000 ordered=1 one=8800 swapped=9900 cool=5000 disk=39",
                "One core does 56 % of a Steam Deck core's work in cool mode and 98 % at full speed."+deck+"possible here at full speed. "+weak+" Fast translation is 13 % faster than the careful one. Try it when everything else works. The storage with the game is slow, with 39 MB a second. The internal storage would load faster."},
            {"flops=700 texels=20000 ordered=0 one=5000 swapped=4000 disk=40","One core does 56 % of a Steam Deck core's work."+deck+"possible here only in quiet places. "+weak+" Fast translation is 25 % faster than the careful one."},
            {"ordered=0 one=4000 swapped=4000","One core does 44 % of a Steam Deck core's work."+deck+"out of reach here. Fast translation brings nothing here. The careful one is the better choice."},
            {"one=9000","One core does 100 % of a Steam Deck core's work."+deck+"possible here."},{"flops=1500 texels=0",""},{"one=nonsense disk=","" }};
        for(String[] speed:speeds){
            text(own,WinlatorCheck.RESULT,"stage=speed\r\n"+speed[0].replace(" ","\r\n")+"\r\n");
            check(WinlatorCheck.read(client).speed().equals(speed[1]),WinlatorCheck.read(client).speed());
        }
        text(own,WinlatorCheck.RESULT,"nonsense");
        check(WinlatorCheck.read(client)==null,"nonsense");
        // What the test looks for on the network. Someone who says nothing is not in its way.
        File port=new File(own,WinlatorCheck.PORT);
        try(WinlatorCheck.Answer answer=new WinlatorCheck.Answer(client)){
            int number=Integer.parseInt(text(own,WinlatorCheck.PORT));
            new Socket("127.0.0.1",number).close();
            for(int i=0;i<2;i++)try(Socket caller=new Socket("127.0.0.1",number)){
                caller.setSoTimeout(5000);
                caller.getOutputStream().write(new byte[]{'E','4','A',0});
                byte[] back=new byte[4];new DataInputStream(caller.getInputStream()).readFully(back);
                check(Arrays.equals(back,new byte[]{'E','4','A',0}),"answer "+Arrays.toString(back));
            }
        }
        check(!port.exists(),"the port is still there");
        text(own,WinlatorCheck.PORT,"1");
        text(own,"watch_d3d11.log","x");text(own,"check.txt.new","x");
    }
    private static String[] names(File folder){String[] all=folder.list();Arrays.sort(all);return all;}
    /** Winlator writes into the shortcut as well. What the player has changed in its menu has to survive our next start. */
    private static void menu(File home)throws Exception {
        File client=new File(home,"game"),own=ClientFolder.own(client);
        ProfileStore.mkdir(client);
        Winlator.Assets assets=name->new ByteArrayInputStream("x".getBytes());
        String first=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,1,30,"3,4,5,6",false)).getName());
        check(extras(first).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=+timestamp,fixme-all,+fps hudMode=2 nativeFpsLimit=30 performanceBoost=0"),extras(first));
        // As Shortcut.saveData leaves it: the empty lines are gone, the rest stands in any order.
        text(own,"LocalExile.desktop",first.substring(0,first.indexOf("[Extra Data]")).replaceAll("\n+","\n")+"\n[Extra Data]\nlastRunAt=1766690000000\nhudMode=0\nnativeFpsLimit=60\n"
            +"nativeFpsLimiterEnabled=0\ngraphicsFpsPreset=0\ncpuList=0,1\nsyncCpuTopology=1\nperformanceBoost=1\ncontrolsProfile=3\nexecArgs=--other\nenvVars=TU_DEBUG=noconform\ngraphicsSharpness=40\n broken\n=\n");
        String next=text(own,Winlator.prepare(assets,client,"F:\\Games\\PoE",new Winlator.Choice(Winlator.DIRECTX,2,40,"",false)).getName());
        check(extras(next).equals("controlsProfile=3 envVars=TU_DEBUG=noconform WINEDEBUG=+timestamp,fixme-all,+fps graphicsSharpness=40 hudMode=0 lastRunAt=1766690000000 nativeFpsLimit=40"),extras(next));
        check(next.contains("\ncontainer_id:2\n")&&next.contains("Exec=wine F:\\\\\\\\Games"),next);
        // An older version asked Wine for less. What else the player has there stays.
        text(own,"LocalExile.desktop",next.replace(FrameRate.CHANNELS,FrameRate.OLDER));
        check(extras(text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,2,40,"",false)).getName())).equals(extras(next)),"an older shortcut");
        String quick=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,1,30,"",true)).getName());
        check(quick.contains("\nfexcorePreset=PERFORMANCE\n"),quick);
        text(own,"LocalExile.desktop",quick.replace(FrameRate.CHANNELS,"WINEDEBUG=+all"));
        String keep=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.KEEP,1,0,"",false)).getName());
        check(extras(keep).equals("controlsProfile=3 envVars=TU_DEBUG=noconform WINEDEBUG=+all graphicsSharpness=40 hudMode=0 lastRunAt=1766690000000 nativeFpsLimit=0"),extras(keep));
        // Starting over covers the menu too.
        text(own,"dx11.again","");
        String again=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,1,30,"3,4,5,6",false)).getName());
        check(extras(again).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=+timestamp,fixme-all,+fps hudMode=2 nativeFpsLimit=30 performanceBoost=0"),extras(again));
    }
    private static String extras(String shortcut){
        String[] lines=shortcut.substring(shortcut.indexOf("[Extra Data]\n")+13).trim().split("\n");
        Arrays.sort(lines);return String.join(" ",lines);
    }

    private static void logs(File home)throws Exception {
        File client=new File(home,"game"),storage=new File(home,"storage"),winlator=new File(storage,"Winlator/logs");
        check(ClientFolder.logs(client,storage).isEmpty(),"logs of nothing");
        text(new File(client,"logs"),"Client.txt","own");
        text(ClientFolder.own(client),"Game.patched_d3d11.log","graphics layer");text(ClientFolder.own(client),"settings.ini","no log");
        String[] names={"start_2026-12-25_10-00-00.txt","start_2026-12-25_11-00-00.txt","game.patched_2026-12-25_09-00-00.txt","othergame_2026-12-25_12-00-00.txt","start_menu.txt",
            "start_winlator_2026-12-25_10-00-00.txt","start_winlator_2026-12-25_11-00-00.txt"};
        for(int i=0;i<names.length;i++){text(winlator,names[i],"x");check(new File(winlator,names[i]).setLastModified(1800000000000L+i*1000L*(i==2?-1:1)),"date");}
        List<String> found=new ArrayList<>();
        for(File log:ClientFolder.logs(client,storage))found.add(log.getName());
        check(found.equals(Arrays.asList("Client.txt","Game.patched_d3d11.log",names[1],names[6])),"found "+found);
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
            folders(new File(home,"a"));ownership(new File(home,"f"));cut(new File(home,"g"));same(new File(home,"h"));settings(new File(home,"c"));logs(new File(home,"d"));menu(new File(home,"e"));
            System.out.println("Game folder, what is ours in it, first settings and logs passed");
        }finally{ProfileStore.remove(home);}
    }
}
