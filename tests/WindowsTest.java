package io.github.russianranger.exile4android;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** The Windows folder inside the app, the game's first settings in it, and the test that needs no game. */
public final class WindowsTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static String text(File file)throws IOException {return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void text(File folder,String name,String text)throws IOException {
        File file=new File(folder,name);
        ProfileStore.mkdir(file.getParentFile());Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    private static String link(File at)throws IOException {return Files.readSymbolicLink(at.toPath()).toString();}
    private static String[] names(File folder){String[] all=folder.list();Arrays.sort(all);return all;}
    private static final Windows.Assets ASSETS=name->name.equals(GameState.PROGRAM)?new ByteArrayInputStream(new byte[]{'M','Z',0,(byte)200}):new FileInputStream("app/src/main/assets/"+name);

    /** A runtime with the folder that the real one brings. Its libraries are not needed here. */
    private static File runtime(File folder)throws IOException {
        ProfileStore.mkdir(new File(folder,"template"));
        Files.copy(Paths.get("packaging/windows/template/windows.zip"),new File(folder,"template/windows.zip").toPath());
        return folder;
    }
    private static void folder(File home)throws Exception {
        File own=new File(home,"w"),first=runtime(new File(home,"one")),second=runtime(new File(home,"two"));
        Windows windows=new Windows(own,first,new File("/app/lib"));
        windows.prepare();
        File system=new File(own,"p/drive_c/windows/system32");
        check(link(new File(system,"kernel32.dll")).equals(first+"/wine/lib/wine/aarch64-windows/kernel32.dll")&&link(new File(system,"d3d11.dll")).equals(first+"/dxvk/d3d11.dll"),"libraries");
        check(link(new File(own,"p/dosdevices/c:")).equals("../drive_c")&&link(new File(own,"p/dosdevices/d:")).equals(own+"/games")&&link(new File(own,"p/dosdevices/z:")).equals("/"),"drives");
        check(link(new File(own,"p/drive_c/exile4android")).equals(own+"/box")&&link(new File(own,"p/drive_c/users/xuser/Documents")).equals(own+"/documents"),"own places");
        String user=text(new File(own,"p/user.reg"));
        check(user.startsWith("WINE REGISTRY Version 2")&&user.contains("\"d3d11\"=\"native,builtin\"")&&user.contains("\"Audio\"=\"alsa\""),"registry");
        check(text(new File(own,"p/.update-timestamp")).equals("disable\n"),"Wine would look at every start whether its folder is complete");
        // Every path in there is one of this folder or of the runtime.
        try(java.util.stream.Stream<Path> all=Files.walk(new File(own,"p/drive_c").toPath())){
            for(Path path:(Iterable<Path>)all::iterator)if(Files.isSymbolicLink(path))
                check(link(path.toFile()).startsWith(home.getPath()+"/"),path+" leads to "+link(path.toFile()));
        }
        check(windows.display().getPath().length()<108-60&&windows.display().getParentFile().isDirectory(),"the place of the sockets");

        // Another start changes nothing, and what a start has left in the folder of the sockets goes.
        text(new File(own,"p"),"user.reg","changed");text(own,"t/.X11-unix/X0","left");
        windows.prepare();
        check(text(new File(own,"p/user.reg")).equals("changed")&&names(new File(own,"t/.X11-unix")).length==0,"second start");
        // A new runtime gets a new folder. What the game has written there stays, and nothing of the first one is touched.
        text(own,"documents/My Games/Path of Exile/production_Config.ini","mine");
        new Windows(own,second,new File("/app/lib")).prepare();
        check(text(new File(own,"p/user.reg")).equals(user)&&link(new File(system,"kernel32.dll")).startsWith(second+"/"),"new runtime");
        check(text(new File(own,"p/drive_c/users/xuser/Documents/My Games/Path of Exile/production_Config.ini")).equals("mine")&&new File(first,"template/windows.zip").isFile(),"what has to stay");

        // The game folder, whatever its name, and a changed one.
        File game=new File(home,"Spiele & mehr/PoE 3.29");
        text(game,"Content.ggpk","game");
        check(windows.game(game).equals("D:\\Path of Exile")&&text(new File(own,"games/Path of Exile/Content.ggpk")).equals("game"),"game folder");
        windows.game(home);check(link(new File(own,"games/Path of Exile")).equals(home.getPath()),"another game folder");
        surroundings(windows,own,first,game);
    }
    private static void surroundings(Windows windows,File own,File runtime,File game)throws Exception {
        Windows.Choice careful=new Windows.Choice(Windows.DIRECTX,30,"3,4,5,6",false,""),fast=new Windows.Choice(Windows.VULKAN,0,"",true,"");
        Map<String,String> all=windows.environment(careful,game,true),other=windows.environment(fast,game,false);
        check(all.get("WINEPREFIX").equals(own+"/p")&&all.get("TMPDIR").equals(own+"/t")&&all.get("WINE_FS_CASE_INSENSITIVE").equals(game.getPath()),"places "+all);
        check(all.get("LD_PRELOAD").equals("/app/lib/libandroid-sysvshm.so:/app/lib/libpad.so"),"libraries of this app");
        check(all.get("FEX_TSOENABLED").equals("1")&&other.get("FEX_TSOENABLED").equals("0"),"careful and fast translation");
        check(all.get("ADRENOTOOLS_DRIVER_NAME").equals("vulkan.ad07xx.so")&&!other.containsKey("ADRENOTOOLS_DRIVER_NAME"),"the driver is for Adreno only");
        for(String value:all.values())check(!value.contains("null"),"something is missing: "+all);
        for(String file:new String[]{"fonts.conf","sound.conf","graphics.json"})check(new File(own,file).isFile(),file);
        check(text(new File(own,"graphics.json")).contains("\"library_path\":\""+runtime+"/lib/libvulkan_wrapper.so\""),text(new File(own,"graphics.json")));
        check(windows.command(careful.cores,"a.exe","play","D:\\Path of Exile").equals(Arrays.asList("/system/bin/taskset","78",runtime+"/wine/bin/wine","explorer","/desktop=shell,1280x720","a.exe","play","D:\\Path of Exile")),"cool mode");
        check(windows.command("","a.exe").equals(Arrays.asList(runtime+"/wine/bin/wine","explorer","/desktop=shell,1280x720","a.exe")),"full speed");
    }

    private static void settings(File home)throws Exception {
        Windows windows=new Windows(home,new File("/none"),new File("/none"));
        File place=new File(home,"documents/My Games/Path of Exile"),now=new File(place,"production_Config.ini");
        check(windows.own().isEmpty()&&windows.report().isEmpty()&&!windows.applied(Windows.DIRECTX)&&windows.logs().isEmpty(),"before the first start");
        // Without any settings of ours the game makes its own.
        windows.settle(ASSETS,new Windows.Choice(Windows.KEEP,30,"",false,""),false);
        check(!now.exists(),"settings that nobody wanted");
        for(String kind:new String[]{Windows.DIRECTX,Windows.VULKAN}){
            windows.settle(ASSETS,new Windows.Choice(kind,30,"",false,""),false);
            String first=text(now);
            check(windows.applied(kind)&&!windows.applied(kind.equals(Windows.VULKAN)?Windows.DIRECTX:Windows.VULKAN),"applied");
            check(first.startsWith("\uFEFF[DISPLAY]\r\n")&&first.contains("device_type="+(kind.equals(Windows.VULKAN)?"Vulkan":"DirectX11")+"\r\n")&&!first.contains("@")&&!first.replace("\r\n","").contains("\n"),"renderer");
            check(first.contains("\r\nframerate_limit_enabled=true\r\nframerate_limit=30\r\n"),"limit");
            check(windows.own().equals(Map.of("limit","30","resolution","1280x720")),"own settings "+windows.own());
            // The player changes something, and it stays.
            text(place,now.getName(),first.replace("framerate_limit=30","framerate_limit=60")+"[LOGIN]\r\nsaved_password="+kind+"\r\n");
            windows.settle(ASSETS,new Windows.Choice(kind,30,"",false,""),false);
            check(windows.own().get("limit").equals("60"),"settings of the player replaced");
        }
        // Each renderer has its own file, and so nothing is lost by a look at the other one.
        windows.settle(ASSETS,new Windows.Choice(Windows.DIRECTX,30,"",false,""),false);
        check(text(now).contains("device_type=DirectX11")&&text(now).contains("saved_password=dx11"),"back to DirectX 11");
        windows.settle(ASSETS,new Windows.Choice(Windows.KEEP,30,"",false,""),false);
        check(text(now).contains("saved_password=dx11"),"left as they are");
        check(windows.report().startsWith("[DISPLAY]\n")&&windows.report().contains("framerate_limit=60\n")&&!windows.report().contains("saved_password"),"the report: "+windows.report());
        // Starting over, with the limit that the player has chosen here. Without one the game has none either.
        for(int limit:new int[]{40,0}){
            windows.settle(ASSETS,new Windows.Choice(Windows.VULKAN,limit,"",false,""),true);
            check(text(now).contains("\r\nframerate_limit_enabled="+(limit>0)+"\r\nframerate_limit="+(limit>0?limit:60)+"\r\n")&&!text(now).contains("saved_password"),"limit "+limit);
            check(windows.own().get("limit").equals(String.valueOf(limit)),"own limit "+windows.own());
        }
        // Settings that were there before this app, for example of a game that has written its own.
        File older=new File(home,"older");
        windows=new Windows(older,new File("/none"),new File("/none"));
        text(older,"documents/My Games/Path of Exile/production_Config.ini","framerate_limit_enabled=false\nframerate_limit=30\nresolution_width=x\n");
        check(windows.own().equals(Map.of("limit","0")),"own settings "+windows.own());
        windows.settle(ASSETS,new Windows.Choice(Windows.DIRECTX,30,"",false,""),false);
        check(text(new File(older,"documents/My Games/Path of Exile/production_Config.before.ini")).startsWith("framerate_limit_enabled=false"),"the older ones are gone");

        ProfileStore.mkdir(windows.box);
        for(int i=0;i<2;i++)windows.helper(ASSETS,GameState.PROGRAM);
        check(Arrays.equals(Files.readAllBytes(new File(windows.box,GameState.PROGRAM).toPath()),new byte[]{'M','Z',0,(byte)200})&&names(windows.box).length==1,"helper");
        text(windows.box,"wine.log","x");text(windows.box,"watch_d3d11.log","x");text(windows.box,Check.RESULT,"x");text(windows.box,GameState.LOCK,"");
        List<String> logs=new ArrayList<>();
        for(File log:windows.logs())logs.add(log.getName());
        Collections.sort(logs);
        check(logs.equals(Arrays.asList("check.txt","watch_d3d11.log","wine.log")),"logs "+logs);
        // A test with the other driver keeps what the first one has said, and the next test begins anew.
        windows.aside();
        check(Arrays.equals(names(windows.box),new String[]{GameState.LOCK,"turnip_check.log","turnip_watch_d3d11.log","turnip_wine.log",GameState.PROGRAM})&&windows.logs().size()==3,"aside "+Arrays.toString(names(windows.box)));
        text(windows.box,Check.RESULT,"y");text(windows.box,"wine.log","y");
        windows.clear();
        check(Arrays.equals(names(windows.box),new String[]{GameState.LOCK,GameState.PROGRAM,"wine.log"}),"clear "+Arrays.toString(names(windows.box)));
    }

    /** What the app makes of the result of the test. */
    private static void tested(File home)throws Exception {
        File box=new File(home,"box"),client=new File(home,"game");
        ProfileStore.mkdir(box);ProfileStore.mkdir(client);
        check(Check.read(box,client)==null,"a result before the first test");
        String[][] results={
            {"done device=0 layer=native vulkan=Turnip_Adreno_(TM)_740,_Vulkan_1.3.295 chip=Wrapper(Turnip_Adreno_(TM)_740) picture=right frames=330 ms=11000 sound=1 pad=1 used=1 net=0 data=none",
                "Turnip Adreno (TM) 740 draws 30 pictures a second. The controller works."},
            {"done device=0 layer=translated chip=Turnip picture=right frames=110 ms=11000 sound=0 net=0",
                "Turnip draws 10 pictures a second. No controller was seen. The sound did not play. The graphics layer runs translated, which costs power."},
            {"done device=0 layer=native vulkan=Wrapper(Turnip),_Vulkan_1.3.1 picture=000000_000000 frames=330 ms=11000",
                "DirectX 11 starts, but the picture comes out wrong. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page."},
            {"done device=80070057 vulkan=error_-9","DirectX 11 does not start, error 80070057. Vulkan finds no graphics chip either."},
            {"graphics vulkan=Turnip,_Vulkan_1.3.1 end=crash","The test stopped while DirectX 11 started, with a crash. Vulkan finds Turnip. Try Vulkan under Game settings on the Play page."},
            {"speed device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=0 end=crash","Turnip draws 30 pictures a second. The controller works. The test stopped while it measured the speed, with a crash."},
            {"vulkan cores=4 end=silence","The test stopped while it looked for the graphics chip, without an answer."},{"start","The test stopped at its start."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1","The graphics work, but the test did not find out whether the game can reach the servers on this device. Test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=no_port data=0","The graphics work, but the test did not find out whether the game can reach the servers on this device. Test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 pad=1 net=0 data=0","Turnip draws 30 pictures a second. No button of the controller was pressed."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=10061","The graphics work, but the game could not reach the servers on this device: error 10061. Switch off any VPN or firewall app and test again."},
            {"done device=0 chip=Turnip picture=right frames=330 ms=11000 sound=1 used=1 net=silence","The graphics work, but the game could not reach the servers on this device: no answer. Switch off any VPN or firewall app and test again."}};
        for(int i=0;i<results.length;i++)for(File folder:new File[]{client,null}){
            text(box,Check.RESULT,"stage="+results[i][0].replace(" ","\r\n").replace('_',' ')+"\r\n");
            Check check=Check.read(box,folder);
            check(check.text().equals(results[i][1])&&check.good()==results[i][1].contains(" draws ")&&check.speed().isEmpty(),check.good()+" "+check.text()+" "+check.speed());
            check(check.over()==!results[i][0].equals("start"),"over: "+results[i][0]);
        }
        // Which driver it was, and how far that came.
        String[][] drivers={{"stage=done\r\npicture=right\r\nframes=1\r\nms=9","2"},{"stage=graphics\r\nvulkan=Turnip, Vulkan 1.3.1\r\nend=crash","1"},{"stage=done\r\nvulkan=none\r\ndevice=80004005","0"}};
        for(String[] found:drivers)for(String driver:new String[]{"",Windows.TURNIP,Windows.OWN}){
            if(!driver.isEmpty())text(box,Check.DRIVER,driver);
            text(box,Check.RESULT,found[0]);
            check(Check.read(box,client).reach()==Integer.parseInt(found[1]),"reach of "+found[0]);
            if(!driver.isEmpty())check(Check.read(box,client).turnip()==driver.equals(Windows.TURNIP),"driver "+driver);
        }
        // With an archive in the folder, the test has to have opened it.
        String fine="stage=done\r\ndevice=0\r\nchip=Turnip\r\npicture=right\r\nframes=330\r\nms=11000\r\nsound=1\r\nused=1\r\n";
        text(client,"Content.ggpk","archive");
        String[][] archives={{"net=0 data=0","Turnip draws 30 pictures a second. The controller works."},
            {"net=0 data=8","The graphics work, but the game could not open its archive Content.ggpk as a whole: error 8. If the game is on a memory card, move it to the internal storage and test again."},
            {"net=0 data=none","The graphics work, but the game could not open its archive Content.ggpk as a whole: it is not there. If the game is on a memory card, move it to the internal storage and test again."},
            {"net=0","The graphics work, but the test did not find out whether the game can open its archive Content.ggpk. Test again."},
            {"","The graphics work, but the test did not find out whether the game can reach the servers on this device and whether the game can open its archive Content.ggpk. Test again."}};
        for(String[] found:archives){
            text(box,Check.RESULT,fine+found[0].replace(" ","\r\n")+"\r\n");
            Check check=Check.read(box,client);
            check(check.text().equals(found[1])&&check.good()==found[1].contains(" draws "),check.good()+" "+check.text());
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
            text(box,Check.RESULT,"stage=speed\r\n"+speed[0].replace(" ","\r\n")+"\r\n");
            check(Check.read(box,client).speed().equals(speed[1]),Check.read(box,client).speed());
        }
        text(box,Check.RESULT,"nonsense");
        check(Check.read(box,client)==null,"nonsense");
        // What the test looks for on the network. Someone who says nothing is not in its way.
        File port=new File(box,Check.PORT);
        try(Check.Answer answer=new Check.Answer(box)){
            int number=Integer.parseInt(text(port));
            new Socket("127.0.0.1",number).close();
            for(int i=0;i<2;i++)try(Socket caller=new Socket("127.0.0.1",number)){
                caller.setSoTimeout(5000);
                caller.getOutputStream().write(new byte[]{'E','4','A',0});
                byte[] back=new byte[4];new DataInputStream(caller.getInputStream()).readFully(back);
                check(Arrays.equals(back,new byte[]{'E','4','A',0}),"answer "+Arrays.toString(back));
            }
        }
        check(!port.exists(),"the port is still there");
    }
    /** What the process of the game tells the other one. */
    private static void meter(File home)throws Exception {
        ProfileStore.mkdir(home);
        Meter here=new Meter(home,true),there=new Meter(home,false);
        check(there.pictures()==0&&there.stalls()==0&&!there.frozen(),"fresh");
        for(int i=0;i<5;i++)here.picture();
        check(there.pictures()==5&&there.stalls()==0,"pictures "+there.pictures());
        Thread.sleep(1100);here.picture();
        check(there.stalls()==1,"a second without a picture");
        // Nobody could see it. That is no stall.
        here.freeze(true);check(there.frozen(),"frozen");Thread.sleep(1100);here.freeze(false);here.picture();
        check(there.stalls()==1&&there.pictures()==7&&!there.frozen(),"after that "+there.stalls());
        new Meter(home,true);check(here.pictures()==0&&here.stalls()==0,"the next game");
    }
    public static void main(String[] args)throws Exception {
        File home=Files.createTempDirectory("e4w").toFile();
        try{
            folder(new File(home,"a"));settings(new File(home,"b"));tested(new File(home,"c"));meter(new File(home,"d"));
            System.out.println("Windows folder, settings, test result and numbers of the game passed");
        }finally{ProfileStore.remove(home);}
    }
}
