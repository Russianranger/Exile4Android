package io.github.russianranger.exile4android;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** What the app accepts as a game folder, and the copies of the characters that it keeps there. */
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
        file(alone,"Content.ggpk",5L<<30);   // sparse
        ClientFolder.look(alone);
        refused("Choose the folder \"alone\" itself",()->ClientFolder.look(home));
        check(ClientFolder.program(alone)==program&&ClientFolder.missing(alone)==2*program,"sizes");
        check(!ClientFolder.changed(alone),"an untouched folder");
        file(alone,"Game.exe",program);
        check(ClientFolder.missing(alone)==program,"one copy is there");
        check(ClientFolder.changed(alone),"a setup that was cut off");
        check(ClientFolder.original(alone)==program&&ClientFolder.original(home)==0,"the copies must not count as the original");

        file(steam,"Bundles2/_.index.bin",9);
        file(steam,"PathOfExileSteam.exe",program);
        ClientFolder.look(steam);
        file(steam,"Content.ggpk",4096);
        refused("small Content.ggpk",()->ClientFolder.look(steam));
        Files.delete(new File(steam,"Content.ggpk").toPath());
        Files.move(new File(steam,"PathOfExileSteam.exe").toPath(),new File(steam,"PathOfExileEGS.exe").toPath());
        refused("Epic",()->ClientFolder.look(steam));

        // What setup has added goes again. The list of servers comes back, and the player's own files stay.
        File loose=new File(home,"loose");
        file(loose,"Bundles2/_.index.bin",9);file(loose,"PathOfExileSteam.exe",program);
        byte[] list="Texas;Texas (US);dal.login.example.com:20481;dal.example.com;false\r\n".getBytes(StandardCharsets.UTF_16LE);
        Files.write(new File(loose,"gateway_list.txt").toPath(),list);
        LoginList.point(loose);
        check(ClientFolder.changed(loose)&&!Arrays.equals(Files.readAllBytes(new File(loose,"gateway_list.txt").toPath()),list),"nothing changed");
        file(loose,"Game.exe",program);file(loose,"Game.patched.exe",program);text(ClientFolder.own(loose),"saves.txt","characters");
        for(int i=0;i<2;i++){
            check(ClientFolder.undo(loose)&&!ClientFolder.changed(loose),"undo "+i);
            check(Arrays.equals(Files.readAllBytes(new File(loose,"gateway_list.txt").toPath()),list),"list");
            check(new TreeSet<>(Arrays.asList(loose.list())).equals(new TreeSet<>(Arrays.asList("Bundles2","LocalExile","PathOfExileSteam.exe","gateway_list.txt")))
                &&ClientFolder.own(loose).list().length==1,"files after undo "+Arrays.toString(loose.list()));
        }
        // Prepared somewhere else: the copies go, and the player hears that the list stays.
        LoginList.point(loose);Files.delete(LoginList.kept(loose).toPath());file(loose,"Game.exe",program);
        check(!ClientFolder.undo(loose)&&!new File(loose,"Game.exe").exists()&&!ClientFolder.changed(loose),"undo without the original list");
        // Where the game has no program of its own, Game.exe is the only one.
        Files.delete(new File(loose,"PathOfExileSteam.exe").toPath());file(loose,"Game.exe",program);
        check(!ClientFolder.changed(loose),"the player's own program");
        ClientFolder.undo(loose);
        check(new File(loose,"Game.exe").exists(),"the player's own program is gone");

        // LocalExile may take an old Game.exe although the game beside it has moved on.
        ClientFolder.unchanged(alone,"PathOfExile.exe");
        refused("updated itself",()->ClientFolder.unchanged(alone,"Game.exe"));
        file(alone,"PathOfExile.exe",900000);   // only the small launcher
        ClientFolder.unchanged(alone,"Game.exe");
    }

    private static void copies(File home)throws Exception {
        File client=new File(home,"client"),data=new File(home,"profile/data");
        ProfileStore.mkdir(client);
        SaveCopies copies=new SaveCopies(client);
        check(copies.list().length==0&&!SaveCopies.exist(data),"empty");
        try{copies.create(data,"x");throw new AssertionError("copied nothing");}catch(IOException expected){}
        text(data,"auth.db","accounts 1");text(data,"characters.db","characters 1");text(data,"characters.db-wal","not merged 1");
        text(data,"auth.db-wal","");text(data,"characters.db-shm","index");text(data,"login-keys.json","private");
        copies.create(data,"exile");
        text(data,"characters.db","characters 2");Files.delete(new File(data,"characters.db-wal").toPath());
        copies.create(data,"exile");
        check(copies.list().length==2&&SaveCopies.date(copies.list()[0]).after(SaveCopies.date(copies.list()[1])),"order");

        // Back to the first. What it replaces is copied, and nothing of the newer state stays.
        text(data,"auth.db-wal","newer");
        check(copies.restore(copies.list()[1],data,"exile").equals("exile"),"account");
        check(text(data,"characters.db").equals("characters 1")&&text(data,"characters.db-wal").equals("not merged 1"),"content");
        check(!new File(data,"auth.db-wal").exists()&&!new File(data,"characters.db-shm").exists()&&text(data,"login-keys.json").equals("private"),"leftovers");
        check(copies.list().length==3,"the replaced state has no copy");
        check(copies.restore(copies.list()[0],data,"exile").equals("exile")&&text(data,"characters.db").equals("characters 2")&&text(data,"auth.db-wal").equals("newer"),"forward again");

        // Going back to a copy was cut off, and only one of the two is there. The next try must not stumble over that.
        File[] all=copies.list();
        for(String lost:new String[]{"auth.db","characters.db"}){
            Files.delete(new File(data,lost).toPath());
            check(!SaveCopies.exist(data),"half a profile");
            copies.restore(all[1],data,"");
            check(SaveCopies.exist(data)&&text(data,"characters.db").equals("characters 2")&&Arrays.equals(copies.list(),all),"half a profile stays");
        }

        // The oldest of the five can be chosen too, although a new copy pushes it out.
        for(int i=0;i<4;i++){text(data,"characters.db","characters 2, day "+i);copies.create(data,"exile");}
        check(copies.list().length==5,"kept "+copies.list().length);
        // Nothing has changed since the newest one. Another copy of the same would only push out an older state.
        File newest=copies.list()[0];
        copies.create(data,"exile");
        check(copies.list()[0].equals(newest)&&newest.getParentFile().list().length==5,"a copy of the same");
        // Unless that one cannot be read any more. Then this state would have no copy at all.
        String now=text(data,"characters.db");
        Files.write(newest.toPath(),flip(Files.readAllBytes(newest.toPath())));
        copies.restore(copies.list()[1],data,"exile");
        check(!text(data,"characters.db").equals(now)&&!copies.list()[0].equals(newest),"a damaged copy stands for the current state");
        copies.restore(copies.list()[0],data,"exile");
        check(text(data,"characters.db").equals(now),"the state before is lost");
        text(data,"characters.db","characters 3");
        copies.restore(copies.list()[4],data,"exile");
        check(!text(data,"characters.db").equals("characters 3")&&copies.list().length==5,"oldest");

        File damaged=copies.list()[0];
        byte[] bytes=Files.readAllBytes(damaged.toPath());
        String before=text(data,"characters.db");
        for(byte[] bad:new byte[][]{Arrays.copyOf(bytes,bytes.length/2),flip(bytes),half()}){
            Files.write(damaged.toPath(),bad);
            try{copies.restore(damaged,data,"exile");throw new AssertionError("damaged copy used");}catch(IOException expected){}
            check(text(data,"characters.db").equals(before)&&!new File(data,"restore").exists(),"a damaged copy changed the profile");
        }
        check(client.list().length==1&&ClientFolder.own(client).list().length==1,"files outside its own folder");
    }
    /** A sound ZIP file, but without the characters. */
    private static byte[] half()throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            for(String name:new String[]{"auth.db","account.txt"}){zip.putNextEntry(new ZipEntry(name));zip.write(65);zip.closeEntry();}
        }
        return out.toByteArray();
    }
    private static byte[] flip(byte[] bytes){
        byte[] bad=bytes.clone();
        int at=new String(bad,StandardCharsets.ISO_8859_1).indexOf("auth.db")+12;
        bad[at]^=1;return bad;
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
        check(extras(shortcut).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=fixme-all,+fps fexcorePreset=PERFORMANCE hudMode=2 nativeFpsLimit=40 performanceBoost=0"),extras(shortcut));
        check(text(own,WinlatorCheck.FIRST).endsWith("start \"\" watch.exe check\r\n")&&WinlatorCheck.read(client)==null,"the last result still counts");
        check(text(own,WinlatorCheck.CORES).equals("ff full"),"the other cores");
        String[][] results={
            {"done device=0 layer=native vulkan=Turnip_Adreno_(TM)_740,_Vulkan_1.3.295 chip=Wrapper(Turnip_Adreno_(TM)_740) picture=right frames=330 ms=11000 sound=1 pad=1 used=1",
                "Turnip Adreno (TM) 740 draws 30 pictures a second. The controller works."},
            {"done device=0 layer=translated chip=Turnip picture=right frames=110 ms=11000 sound=0",
                "Turnip draws 10 pictures a second. No controller was seen. The sound did not play. The graphics layer runs translated. Choose the DXVK version named above to save power."},
            {"done device=0 layer=native vulkan=Wrapper(Turnip),_Vulkan_1.3.1 picture=000000_000000 frames=330 ms=11000",
                "DirectX 11 starts, but the picture comes out wrong. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page, or another DXVK version."},
            {"done device=80070057 vulkan=error_-9","DirectX 11 does not start, error 80070057. Vulkan finds no graphics chip either. Look at the graphics driver of the container."},
            {"graphics vulkan=Turnip,_Vulkan_1.3.1 end=crash","The test stopped while DirectX 11 started, with a crash. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page, or another DXVK version."},
            {"speed device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 end=crash","Turnip draws 30 pictures a second. The controller works. The test stopped while it measured the speed, with a crash."},
            {"vulkan cores=4 end=silence","The test stopped while it looked for the graphics chip, without an answer."},{"start","The test stopped at its start."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=0 data=8","The graphics work, but the game could not open its archive Content.ggpk as a whole: error 8. If the game is on a memory card, move it to the internal storage and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=0 data=0","Turnip draws 30 pictures a second. No button of the controller was pressed."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=10061","The graphics work, but the game could not reach the servers on this device: error 10061. Switch off any VPN or firewall app, close Winlator completely and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=silence","The graphics work, but the game could not reach the servers on this device: no answer. Switch off any VPN or firewall app, close Winlator completely and test again."}};
        for(int i=0;i<results.length;i++){
            text(own,WinlatorCheck.RESULT,"stage="+results[i][0].replace(" ","\r\n").replace('_',' ')+"\r\n");
            WinlatorCheck check=WinlatorCheck.read(client);
            check(check.text().equals(results[i][1])&&check.good()==results[i][1].contains(" draws ")&&check.speed().isEmpty(),check.good()+" "+check.text()+" "+check.speed());
            check(check.over()==!results[i][0].equals("start"),"over: "+results[i][0]);
        }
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
        check(extras(first).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=fixme-all,+fps hudMode=2 nativeFpsLimit=30 performanceBoost=0"),extras(first));
        // As Shortcut.saveData leaves it: the empty lines are gone, the rest stands in any order.
        text(own,"LocalExile.desktop",first.substring(0,first.indexOf("[Extra Data]")).replaceAll("\n+","\n")+"\n[Extra Data]\nlastRunAt=1766690000000\nhudMode=0\nnativeFpsLimit=60\n"
            +"nativeFpsLimiterEnabled=0\ngraphicsFpsPreset=0\ncpuList=0,1\nsyncCpuTopology=1\nperformanceBoost=1\ncontrolsProfile=3\nexecArgs=--other\nenvVars=TU_DEBUG=noconform\ngraphicsSharpness=40\n broken\n=\n");
        String next=text(own,Winlator.prepare(assets,client,"F:\\Games\\PoE",new Winlator.Choice(Winlator.DIRECTX,2,40,"",false)).getName());
        check(extras(next).equals("controlsProfile=3 envVars=TU_DEBUG=noconform WINEDEBUG=fixme-all,+fps graphicsSharpness=40 hudMode=0 lastRunAt=1766690000000 nativeFpsLimit=40"),extras(next));
        check(next.contains("\ncontainer_id:2\n")&&next.contains("Exec=wine F:\\\\\\\\Games"),next);
        String quick=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,1,30,"",true)).getName());
        check(quick.contains("\nfexcorePreset=PERFORMANCE\n"),quick);
        text(own,"LocalExile.desktop",quick.replace("WINEDEBUG=fixme-all,+fps","WINEDEBUG=+all"));
        String keep=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.KEEP,1,0,"",false)).getName());
        check(extras(keep).equals("controlsProfile=3 envVars=TU_DEBUG=noconform WINEDEBUG=+all graphicsSharpness=40 hudMode=0 lastRunAt=1766690000000 nativeFpsLimit=0"),extras(keep));
        // Starting over covers the menu too.
        text(own,"dx11.again","");
        String again=text(own,Winlator.prepare(assets,client,"D:\\PoE",new Winlator.Choice(Winlator.DIRECTX,1,30,"3,4,5,6",false)).getName());
        check(extras(again).equals("cpuList=3,4,5,6 envVars=WINEDEBUG=fixme-all,+fps hudMode=2 nativeFpsLimit=30 performanceBoost=0"),extras(again));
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
        File home=Files.createTempDirectory("e4-folder").toFile();
        try{
            folders(new File(home,"a"));copies(new File(home,"b"));settings(new File(home,"c"));logs(new File(home,"d"));menu(new File(home,"e"));
            System.out.println("Game folder, copies of the characters, first settings and logs passed");
        }finally{ProfileStore.remove(home);}
    }
}
