package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** What the user's Winlator needs to start the game: a shortcut file in its own format, and the game's first settings. */
final class Winlator {
    interface Assets { InputStream open(String name)throws IOException; }
    /** The class keeps this name in every variant of the fork, whatever the package is called. */
    static final String SCREEN="com.winlator.cmod.XServerDisplayActivity";
    static final String FIRST="start.cmd";
    /** Settings to put in place, or none. */
    static final String DIRECTX="dx11",VULKAN="vulkan",KEEP="keep";
    /** What the player has chosen in this app for the next start. */
    static final class Choice {
        /** The renderer that comes with our first settings, or none. */
        final String settings;
        final int container;
        /** Frames per second at most, or 0. */
        final int limit;
        /** The only cores for the game, such as "3,4,5,6", or empty for all. */
        final String cores;
        /** Leaves out some of the care with which the game's program is translated. It can cost less, and it can crash. */
        final boolean fast;
        Choice(String settings,int container,int limit,String cores,boolean fast){
            this.settings=settings;this.container=container;this.limit=limit;this.cores=cores;this.fast=fast;
        }
    }
    /** Winlator's own drive for the whole internal storage. Its containers have it since version 4.1. */
    static final char STORAGE='F';

    /**
     * The folder as Windows programs see it. Winlator's drive D: is Download, and F: the internal storage. Any other place
     * needs one more drive, which then has to lead to the folder that holds the game folder.
     */
    static String path(File folder,File downloads,File storage,char drive)throws Stop {
        String path=folder.getPath(),windows;
        if(inside(folder,downloads))windows="D:"+path.substring(downloads.getPath().length());
        else if(builtIn(folder,storage,drive))windows=drive+":"+path.substring(storage.getPath().length());
        else windows=drive+":/"+folder.getName();
        // The way to the game leads through old Windows calls that know only the letters of one code page.
        if(!StandardCharsets.US_ASCII.newEncoder().canEncode(windows))throw new Stop("Rename the game folder so that its path has only plain English letters, digits and spaces.");
        // Winlator looks for the last "wine " in the line to find where the path begins.
        if(windows.contains("wine ")||windows.contains("\""))throw new Stop("Rename the game folder. Winlator cannot start a game from \""+windows+"\".");
        return windows.replace('/','\\');
    }
    static boolean inside(File folder,File place){return folder.getPath().startsWith(place.getPath()+"/");}
    /** Whether this drive leads there without anything to set up. */
    static boolean builtIn(File folder,File storage,char drive){return drive==STORAGE&&inside(folder,storage);}

    /**
     * @param directory of the program, as {@link #path} gives it
     * @param extras Winlator's settings for this game. Those that are not named come from the container.
     */
    static String shortcut(String directory,String program,int container,Map<String,String> extras){
        // Winlator removes escapes twice. With fewer backslashes it fails while it reads the file. It also takes the
        // last dot of this line for the program's extension, so the arguments have to go elsewhere.
        StringBuilder text=new StringBuilder("[Desktop Entry]\nName=LocalExile\nExec=wine ").append((directory+"\\"+program).replace("\\","\\\\\\\\"))
            .append("\nType=Application\nStartupNotify=True\ncontainer_id:").append(container).append("\n\n[Extra Data]\n");
        extras.forEach((name,value)->text.append(name).append('=').append(value).append('\n'));
        return text.toString();
    }
    /** What the app sets with every start. The rest of the file belongs to Winlator, which keeps the player's choices there. */
    private static final Set<String> OURS=new HashSet<>(Arrays.asList("execArgs","nativeFpsLimit","nativeFpsLimiterEnabled","graphicsFpsPreset","cpuList","syncCpuTopology","performanceBoost","fexcorePreset"));
    private static Map<String,String> kept(File shortcut){
        Map<String,String> extras=new LinkedHashMap<>();
        if(shortcut.length()<1<<16)try{
            boolean extra=false;
            for(String line:new String(Files.readAllBytes(shortcut.toPath()),StandardCharsets.UTF_8).split("\\R")){
                if(line.startsWith("["))extra=line.equals("[Extra Data]");
                else if(extra&&line.matches("[A-Za-z0-9_]{1,40}=.{1,500}")){
                    String name=line.substring(0,line.indexOf('='));
                    if(!OURS.contains(name))extras.put(name,line.substring(name.length()+1));
                }
            }
        }catch(IOException none){/* The first start. */}
        return extras;
    }

    /** Whether these settings were in place at the last start, and the next one leaves them alone. */
    static boolean applied(File folder,String settings){return settings.equals(mark(folder,"settings.applied"))&&!again(folder,settings).exists();}
    /** The settings that the player chose last in this folder, or null. They outlive the app, like everything in there. */
    static String chosen(File folder){
        String last=mark(folder,"settings.id");
        return Arrays.asList(DIRECTX,VULKAN,KEEP).contains(last)?last:null;
    }
    private static String mark(File folder,String name){
        try{
            File mark=new File(ClientFolder.own(folder),name);
            return mark.length()<64?new String(Files.readAllBytes(mark.toPath()),StandardCharsets.US_ASCII).trim():null;
        }catch(IOException none){return null;}
    }
    /**
     * Some of the game's own settings, as it has left them last: "limit" in frames per second, 0 for none, and "resolution".
     * The helper beside the game writes them down. Nothing about what nobody knows.
     */
    static Map<String,String> own(File folder){
        Map<String,String> all=new HashMap<>(),own=new HashMap<>();
        File file=new File(ClientFolder.own(folder),"game.settings");
        try{
            if(file.length()<1<<16)for(String line:new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).split("\\R")){
                int at=line.indexOf('=');
                if(at>0)all.putIfAbsent(line.substring(0,at).trim(),line.substring(at+1).trim());
            }
        }catch(IOException none){/* No game has ended yet that said how it was set. */}
        String limited=all.getOrDefault("framerate_limit_enabled",""),limit=all.getOrDefault("framerate_limit",""),size=all.getOrDefault("resolution_width","")+"x"+all.getOrDefault("resolution_height","");
        if(limited.equals("false"))own.put("limit","0");
        else if(limited.equals("true")&&limit.matches("[0-9]{1,4}"))own.put("limit",limit);
        if(size.matches("[0-9]{3,5}x[0-9]{3,5}"))own.put("resolution",size);
        return own;
    }
    static File file(File folder){return new File(ClientFolder.own(folder),"LocalExile.desktop");}
    /** While this is there, the next start with these settings puts the first ones in place again. The script then deletes it. */
    static File again(File folder,String settings){return new File(ClientFolder.own(folder),settings+".again");}

    /**
     * Writes the shortcut that starts the game. Winlator's files are closed to other apps, so the settings go along: a
     * small script inside Winlator puts them where the game looks, once in every container, and then starts the game. It
     * keeps a settings file for each renderer. It also starts the helper that tells the app how the game is doing.
     *
     * @param windows the folder as {@link #path} gives it
     */
    static File prepare(Assets assets,File folder,String windows,Choice choice)throws IOException {
        String settings=choice.settings;
        File own=ClientFolder.own(folder),shortcut=file(folder);
        ProfileStore.mkdir(own);
        write(new File(own,"settings.id"),settings+"\r\n");
        // Starting over includes what the player has changed in Winlator's menu.
        Map<String,String> extras=extras(choice,again(folder,settings).exists()?new LinkedHashMap<>():kept(shortcut));
        // With a byte order mark, as the game itself writes this file.
        if(!settings.equals(KEEP))
            write(new File(own,"settings.ini"),"\uFEFF"+text(assets,"settings.ini").replace("@RENDERER@",settings.equals(VULKAN)?"Vulkan":"DirectX11")
                .replace("@LIMITED@",String.valueOf(choice.limit>0)).replace("@LIMIT@",String.valueOf(choice.limit>0?choice.limit:60)).replace("\n","\r\n"));
        write(new File(own,FIRST),text(assets,FIRST));
        helper(assets,own);
        write(shortcut,shortcut(windows+"\\"+ClientFolder.OWN,FIRST,choice.container,extras));
        return shortcut;
    }
    /**
     * Writes the shortcut for {@link WinlatorCheck}: the same start with the same settings, without the game.
     * @param others the other cores to measure, as {@link Cores#others} gives them
     */
    static File check(Assets assets,File folder,String windows,Choice choice,String others)throws IOException {
        File own=ClientFolder.own(folder),shortcut=WinlatorCheck.shortcut(folder);
        ProfileStore.mkdir(own);
        Files.deleteIfExists(new File(own,WinlatorCheck.RESULT).toPath());
        write(new File(own,WinlatorCheck.CORES),others);
        write(new File(own,WinlatorCheck.FIRST),text(assets,WinlatorCheck.FIRST));
        helper(assets,own);
        write(shortcut,shortcut(windows+"\\"+ClientFolder.OWN,WinlatorCheck.FIRST,choice.container,extras(choice,new LinkedHashMap<>())));
        return shortcut;
    }
    /** Adds our own settings for Winlator to those that the player has made there. */
    private static Map<String,String> extras(Choice choice,Map<String,String> extras){
        // Wine says how fast the game draws, see FrameRate. The player can have variables of his own there.
        String own=extras.getOrDefault("envVars","").replace(FrameRate.OLDER,FrameRate.CHANNELS);
        if(own.contains(FrameRate.CHANNELS))extras.put("envVars",own);
        if(!own.contains("WINEDEBUG="))extras.put("envVars",(own+" "+FrameRate.CHANNELS).trim());
        // Winlator's overlay shows the frame rate and the power. Its own menu switches it off for good.
        extras.putIfAbsent("hudMode","2");
        extras.put("nativeFpsLimit",String.valueOf(choice.limit));
        if(!choice.cores.isEmpty()){
            extras.put("cpuList",choice.cores);
            // Since version 5.1 Winlator asks Android for higher clocks, as if every game had to reach 60 FPS.
            extras.put("performanceBoost","0");
        }
        // Otherwise the container decides, and that is a careful one unless the player has changed it.
        if(choice.fast)extras.put("fexcorePreset","PERFORMANCE");
        return extras;
    }
    private static void helper(Assets assets,File own)throws IOException {
        // An older game can still be open with its helper. That one keeps its file, and the new one gets another.
        File helper=new File(own,GameState.PROGRAM),fresh=new File(own,GameState.PROGRAM+".new");
        byte[] program=read(assets,GameState.PROGRAM);
        if(helper.isFile()&&Arrays.equals(program,Files.readAllBytes(helper.toPath())))return;
        Files.write(fresh.toPath(),program);
        Files.move(fresh.toPath(),helper.toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    /** Takes out everything that a start has put into the game folder. */
    static void clean(File folder)throws IOException {
        File[] files=ClientFolder.own(folder).listFiles(f->f.isFile()&&f.getName().matches(
            "LocalExile[.]desktop|start[.]cmd|settings[.](?:ini|id|applied)|(?:dx11|vulkan|keep)[.]again|watch[.]exe(?:[.]new)?|game[.](?:status|status[.]new|close|lock|settings)|Check[.]desktop|check[.](?:cmd|port|cores|txt|txt[.]new)|(?:Game[.]patched|watch)_[a-z0-9]+[.]log"));
        if(files!=null)for(File file:files)Files.deleteIfExists(file.toPath());
    }
    private static byte[] read(Assets assets,String name)throws IOException {
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        byte[] buffer=new byte[4096];
        try(InputStream in=assets.open(name)){
            int n;
            while((n=in.read(buffer))!=-1)all.write(buffer,0,n);
        }
        return all.toByteArray();
    }
    private static String text(Assets assets,String name)throws IOException {return new String(read(assets,name),StandardCharsets.US_ASCII);}
    private static void write(File file,String text)throws IOException {Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
}
