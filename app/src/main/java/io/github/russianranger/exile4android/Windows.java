package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * The Windows that the game runs in: a folder with Wine's registry, whose libraries are only links into the runtime. This
 * makes that folder, puts the game's first settings in place, and knows what Wine has to find around it. Nothing of it is
 * visible to other apps. Has no Android calls, so the tests run the same code.
 */
final class Windows {
    interface Assets { InputStream open(String name)throws IOException; }
    /** Settings to put in place, or none. */
    static final String DIRECTX="dx11",VULKAN="vulkan",KEEP="keep";
    /** The drivers for the graphics chip: the one that comes with the runtime, and the one of the device. */
    static final String TURNIP="turnip",OWN="own";
    /** The size of its screen. The display of the device enlarges that, and costs nothing for it. */
    static final int WIDTH=1280,HEIGHT=720;
    /** What the player has chosen in this app for the next start. */
    static final class Choice {
        /** The renderer that comes with our first settings, or none. */
        final String settings;
        /** Frames per second at most, or 0. */
        final int limit;
        /** The only cores for the game, such as "3,4,5,6", or empty for all. */
        final String cores;
        /** Leaves out some of the care with which the game's program is translated. It can cost less, and it can crash. */
        final boolean fast;
        /** The driver for the graphics chip, or empty for the one that suits it. */
        final String driver;
        Choice(String settings,int limit,String cores,boolean fast,String driver){this.settings=settings;this.limit=limit;this.cores=cores;this.fast=fast;this.driver=driver;}
        /** The same with another driver. */
        Choice with(String driver){return new Choice(settings,limit,cores,fast,driver);}
    }
    /** The folder for our helper and its notes, here and as Windows programs see it. */
    final File box;
    static final String BOX="C:\\exile4android";
    /** Where the game keeps its settings. They stay when the rest is made anew. */
    final File documents;
    /** For the sockets of the display, the shared memory and the controller. Their paths have to be short. */
    final File sockets,pad;
    private final File home,prefix,cache,games,runtime,libraries;

    /** @param runtime the installed package, or null if there is none. @param libraries those that came with this app */
    Windows(File home,File runtime,File libraries){
        this.home=home;this.runtime=runtime;this.libraries=libraries;
        box=new File(home,"box");documents=new File(home,"documents");sockets=new File(home,"t");pad=new File(home,"pad");
        prefix=new File(home,"p");cache=new File(home,"cache");games=new File(home,"games");
    }
    File display(){return new File(sockets,".X11-unix/X0");}
    File memory(){return new File(sockets,"shm");}
    /** Wine's own folder. Every program of this Windows has its path in its surroundings. */
    File prefix(){return prefix;}

    /** Makes the folder if there is none that belongs to this runtime. That takes a second, and nothing of the player gets lost. */
    void prepare()throws IOException {
        for(File folder:new File[]{home,box,documents,pad,cache,games})ProfileStore.mkdir(folder);
        ProfileStore.remove(sockets);ProfileStore.mkdir(display().getParentFile());
        File mark=new File(prefix,"runtime");
        if(runtime.getPath().equals(text(mark)))return;
        ProfileStore.remove(prefix);ProfileStore.mkdir(prefix);
        try(ZipFile zip=new ZipFile(new File(runtime,"template/windows.zip"))){
            List<String[]> links=new ArrayList<>();
            File own=new File(prefix,"drive_c/users/xuser");
            ProfileStore.mkdir(own);link(new File(own,"Documents"),documents.getPath());
            try(BufferedReader in=new BufferedReader(new InputStreamReader(zip.getInputStream(zip.getEntry("places.tsv")),StandardCharsets.UTF_8))){
                for(String line;(line=in.readLine())!=null;){
                    String[] place=line.split("\t");
                    if(place[0].equals("d"))ProfileStore.mkdir(ProfileStore.safe(prefix,place[1]));else links.add(place);
                }
            }
            for(String[] place:links){
                File at=ProfileStore.safe(prefix,place[1]);
                ProfileStore.mkdir(at.getParentFile());link(at,new File(runtime,place[2]).getPath());
            }
            for(Enumeration<? extends ZipEntry> all=zip.entries();all.hasMoreElements();){
                ZipEntry entry=all.nextElement();
                if(entry.getName().equals("places.tsv"))continue;
                File at=ProfileStore.safe(prefix,entry.getName());
                ProfileStore.mkdir(at.getParentFile());
                try(InputStream in=zip.getInputStream(entry)){Files.copy(in,at.toPath());}
            }
        }
        File drives=new File(prefix,"dosdevices");
        ProfileStore.mkdir(drives);
        link(new File(drives,"c:"),"../drive_c");link(new File(drives,"d:"),games.getPath());link(new File(drives,"z:"),"/");
        link(new File(prefix,"drive_c/exile4android"),box.getPath());
        write(mark,runtime.getPath());
    }
    /** Lets the game folder appear as D:\Path of Exile, wherever it is and whatever its name. Returns where that is for Windows programs. */
    String game(File client)throws IOException {
        File name=new File(games,"Path of Exile");
        link(name,client.getPath());
        return "D:\\"+name.getName();
    }

    /** What Wine, its display and its graphics find in their surroundings. Anything else of this app stays out of sight. */
    Map<String,String> environment(Choice choice,File client,boolean turnip)throws IOException {
        Map<String,String> all=new LinkedHashMap<>();
        String lib=runtime+"/lib";
        all.put("HOME",home.getPath());all.put("USER","xuser");all.put("TMPDIR",sockets.getPath());all.put("LC_ALL","en_US.UTF-8");
        all.put("PATH",runtime+"/wine/bin:/system/bin");
        all.put("LD_LIBRARY_PATH",lib+":/system/lib64");
        all.put("LD_PRELOAD",libraries+"/libandroid-sysvshm.so:"+libraries+"/libpad.so");
        all.put("ANDROID_SYSVSHM_SERVER",memory().getPath());all.put("E4A_PAD",pad.getPath());
        all.put("WINEPREFIX",prefix.getPath());all.put("DISPLAY",":0");
        // Errors as usual, none of Wine's many remarks.
        all.put("WINEDEBUG","fixme-all");
        all.put("WINE_NO_DUPLICATE_EXPLORER","1");all.put("WINE_DISABLE_FULLSCREEN_HACK","1");
        // Android's shared storage finds a file whatever the case of its name. Wine need not read the whole folder for that.
        all.put("WINE_FS_CASE_INSENSITIVE",client.getPath());
        write(new File(home,"fonts.conf"),"<?xml version=\"1.0\"?><!DOCTYPE fontconfig SYSTEM \"fonts.dtd\"><fontconfig><dir>"+xml(runtime+"/wine/share/wine/fonts")
            +"</dir><cachedir>"+xml(cache+"/fonts")+"</cachedir></fontconfig>\n");
        all.put("FONTCONFIG_FILE",home+"/fonts.conf");
        write(new File(home,"sound.conf"),"pcm.!default { type aaudio }\n");
        all.put("ALSA_CONFIG_PATH",home+"/sound.conf");all.put("ALSA_PLUGIN_DIR",libraries.getPath());
        // The graphics layer. It loads the driver of the device, or Turnip in place of that one.
        write(new File(home,"graphics.json"),"{\"file_format_version\":\"1.0.0\",\"ICD\":{\"api_version\":\"1.3.289\",\"library_path\":\""+lib+"/libvulkan_wrapper.so\"}}\n");
        all.put("VK_ICD_FILENAMES",home+"/graphics.json");
        if(turnip){all.put("ADRENOTOOLS_DRIVER_PATH",runtime+"/driver/");all.put("ADRENOTOOLS_HOOKS_PATH",lib);all.put("ADRENOTOOLS_DRIVER_NAME","vulkan.ad07xx.so");}
        // The same as in Winlator 5.1, with which these parts are known to work. The layer shows a picture only when it is complete.
        for(String set:("WRAPPER_VK_VERSION=1.3.0 WRAPPER_RESOURCE_TYPE=auto WRAPPER_SURFACE_FORMAT=rgba8 WRAPPER_MAX_IMAGE_COUNT=0 WRAPPER_DISABLE_PRESENT_WAIT=0 WRAPPER_EMULATE_BCN=3 WRAPPER_USE_BCN_CACHE=0 "
            +"MESA_VK_WSI_PRESENT_MODE=mailbox MESA_SHADER_CACHE_DISABLE=false MESA_SHADER_CACHE_MAX_SIZE=512MB FD_MESA_DEBUG=hiprio,sysmem DXVK_ASYNC=1 DXVK_GPLASYNCCACHE=1").split(" "))
            all.put(set.substring(0,set.indexOf('=')),set.substring(set.indexOf('=')+1));
        all.put("WRAPPER_LAYER_PATH",lib);all.put("WRAPPER_CACHE_PATH",cache.getPath());all.put("MESA_SHADER_CACHE_DIR",cache.getPath());
        all.put("DXVK_STATE_CACHE_PATH",BOX+"\\cache");all.put("DXVK_LOG_PATH",BOX);
        // How the translator treats the order in which a PC writes to its memory.
        all.put("FEX_TSOENABLED",choice.fast?"0":"1");all.put("FEX_VECTORTSOENABLED","0");all.put("FEX_HALFBARRIERTSOENABLED",choice.fast?"0":"1");
        all.put("FEX_MEMCPYSETTSOENABLED","0");all.put("FEX_X87REDUCEDPRECISION","1");all.put("FEX_MULTIBLOCK","1");
        ProfileStore.mkdir(new File(box,"cache"));
        return all;
    }
    /** Starts one program on a screen of its own. With cores, neither it nor anything that it starts uses any other. */
    List<String> command(String cores,String... program){
        List<String> all=new ArrayList<>();
        if(!cores.isEmpty())Collections.addAll(all,"/system/bin/taskset",Long.toHexString(Cores.mask(cores.replace(',',' '))));
        Collections.addAll(all,runtime+"/wine/bin/wine","explorer","/desktop=shell,"+WIDTH+"x"+HEIGHT);
        Collections.addAll(all,program);
        return all;
    }

    private File settings(String name){return new File(documents,"My Games/Path of Exile/"+name);}
    /** Whether these settings are in place, and the next start leaves them alone. */
    boolean applied(String settings){return settings.equals(text(settings("exile4android.id")))&&settings("production_Config.ini").isFile();}
    /**
     * Puts our settings where the game looks for them, once for each renderer. Each renderer has a file of its own, so nothing
     * that the player has changed in one gets lost.
     *
     * @param again whether to begin anew with the first ones, whatever the player has changed
     */
    void settle(Assets assets,Choice choice,boolean again)throws IOException {
        String wanted=choice.settings;
        if(wanted.equals(KEEP)||!again&&applied(wanted))return;
        File now=settings("production_Config.ini"),id=settings("exile4android.id"),kept=settings("production_Config."+wanted+".ini");
        ProfileStore.mkdir(now.getParentFile());
        String last=text(id);
        if(now.isFile())Files.copy(now.toPath(),settings("production_Config."+(last.isEmpty()?"before":last)+".ini").toPath(),StandardCopyOption.REPLACE_EXISTING);
        if(!again&&kept.isFile())Files.copy(kept.toPath(),now.toPath(),StandardCopyOption.REPLACE_EXISTING);
        // With a byte order mark, as the game itself writes this file.
        else write(now,"\uFEFF"+new String(read(assets,"settings.ini"),StandardCharsets.US_ASCII).replace("@RENDERER@",wanted.equals(VULKAN)?"Vulkan":"DirectX11")
            .replace("@LIMITED@",String.valueOf(choice.limit>0)).replace("@LIMIT@",String.valueOf(choice.limit>0?choice.limit:60)).replace("\n","\r\n"));
        write(id,wanted);
    }
    /** Some of the game's own settings, as it has left them last: "limit" in frames per second, 0 for none, and "resolution". Nothing about what nobody knows. */
    Map<String,String> own(){
        Map<String,String> all=new HashMap<>(),own=new HashMap<>();
        for(String line:text(settings("production_Config.ini")).split("\\R")){
            int at=line.indexOf('=');
            if(at>0)all.putIfAbsent(line.substring(0,at).trim(),line.substring(at+1).trim());
        }
        String limited=all.getOrDefault("framerate_limit_enabled",""),limit=all.getOrDefault("framerate_limit",""),size=all.getOrDefault("resolution_width","")+"x"+all.getOrDefault("resolution_height","");
        if(limited.equals("false"))own.put("limit","0");
        else if(limited.equals("true")&&limit.matches("[0-9]{1,4}"))own.put("limit",limit);
        if(size.matches("[0-9]{3,5}x[0-9]{3,5}"))own.put("resolution",size);
        return own;
    }
    /** The game's own settings for picture, sound and network, for the report. Nothing else, because the file also holds the saved login. */
    String report(){
        StringBuilder text=new StringBuilder();
        boolean take=false;
        for(String line:text(settings("production_Config.ini")).replace("\uFEFF","").split("\\R")){
            if(line.startsWith("["))take=line.matches("\\[(?:DISPLAY|SOUND|NETWORKING)\\].*");
            if(take)text.append(line).append('\n');
        }
        return text.toString();
    }

    /** What Wine and the graphics layer have said during the last start, and the result of the test. */
    List<File> logs(){
        File[] all=box.listFiles(f->f.isFile()&&f.getName().matches(".+[.]log|check[.]txt|game[.]status"));
        return all==null?new ArrayList<>():Arrays.asList(all);
    }

    private static final String ASIDE="turnip_";
    /** Makes room for the result of a test. */
    void clear()throws IOException {
        Files.deleteIfExists(new File(box,Check.RESULT).toPath());
        for(File log:logs())if(log.getName().startsWith(ASIDE))Files.delete(log.toPath());
    }
    /** Keeps what a test with Turnip has left, because the one with the other driver writes its own. */
    void aside()throws IOException {
        for(File log:logs())if(log.getName().matches("check[.]txt|wine[.]log|watch_.*"))
            Files.move(log.toPath(),new File(box,ASIDE+log.getName().replace(".txt",".log")).toPath(),StandardCopyOption.REPLACE_EXISTING);
    }

    /** Puts a program of this app beside the game. */
    void helper(Assets assets,String name)throws IOException {
        File at=new File(box,name),fresh=new File(box,name+".new");
        byte[] program=read(assets,name);
        if(at.isFile()&&Arrays.equals(program,Files.readAllBytes(at.toPath())))return;
        Files.write(fresh.toPath(),program);
        Files.move(fresh.toPath(),at.toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    static byte[] read(Assets assets,String name)throws IOException {
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        byte[] buffer=new byte[8192];
        try(InputStream in=assets.open(name)){
            int n;
            while((n=in.read(buffer))!=-1)all.write(buffer,0,n);
        }
        return all.toByteArray();
    }
    private static String text(File file){
        try{return file.length()<1<<20?new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).trim():"";}
        catch(IOException none){return "";}
    }
    private static void write(File file,String text)throws IOException {Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static void link(File at,String to)throws IOException {
        Files.deleteIfExists(at.toPath());
        Files.createSymbolicLink(at.toPath(),Paths.get(to));
    }
    private static String xml(String path){return path.replace("&","&amp;").replace("<","&lt;");}
}
