package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.Files;
import java.util.Arrays;

/** What the user's Winlator needs to start the game: a shortcut file in its own format, and the game's first settings. */
final class Winlator {
    interface Assets { InputStream open(String name)throws IOException; }
    /** The class keeps this name in every variant of the fork, whatever the package is called. */
    static final String SCREEN="com.winlator.cmod.XServerDisplayActivity";
    static final String GAME="Game.patched.exe",ARGUMENTS="--patching-server 127.0.0.1:12995",FIRST="start.cmd";
    /** Settings to put in place, or none. */
    static final String DIRECTX="dx11",VULKAN="vulkan",KEEP="keep";

    /**
     * The folder as Windows programs see it. Winlator's drive D: is Download. Any other place needs one more drive,
     * which then has to lead to the folder that holds the game folder.
     */
    static String path(File folder,File downloads,char drive)throws Stop {
        String path=folder.getPath(),base=downloads.getPath();
        String windows=path.startsWith(base+"/")?"D:"+path.substring(base.length()):drive+":/"+folder.getName();
        // The way to the game leads through old Windows calls that know only the letters of one code page.
        if(!StandardCharsets.US_ASCII.newEncoder().canEncode(windows))throw new Stop("Rename the game folder so that its path has only plain English letters, digits and spaces.");
        // Winlator looks for the last "wine " in the line to find where the path begins.
        if(windows.contains("wine ")||windows.contains("\""))throw new Stop("Rename the game folder. Winlator cannot start a game from \""+windows+"\".");
        return windows.replace('/','\\');
    }
    static boolean inDownloads(File folder,File downloads){return folder.getPath().startsWith(downloads.getPath()+"/");}

    /** @param directory of the program, as {@link #path} gives it */
    static String shortcut(String directory,String program,String arguments,int container){
        // Winlator removes escapes twice. With fewer backslashes it fails while it reads the file. It also takes the
        // last dot of this line for the program's extension, so the arguments have to go elsewhere.
        return "[Desktop Entry]\nName=LocalExile\nExec=wine "+(directory+"\\"+program).replace("\\","\\\\\\\\")
            +"\nType=Application\nStartupNotify=True\ncontainer_id:"+container+"\n\n[Extra Data]\n"
            +(arguments.isEmpty()?"":"execArgs="+arguments+"\nenvVars=DXVK_LOG_PATH="+ClientFolder.OWN+"\n");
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
    /** While this is there, the next start with these settings puts the first ones in place again. The script then deletes it. */
    static File again(File folder,String settings){return new File(ClientFolder.own(folder),settings+".again");}

    /**
     * Writes the shortcut that starts the game. Winlator's files are closed to other apps, so the settings go along: a
     * small script inside Winlator puts them where the game looks, once in every container, and then starts the game. It
     * keeps a settings file for each renderer.
     *
     * @param windows the folder as {@link #path} gives it
     */
    static File prepare(Assets assets,File folder,String windows,String settings,int container)throws IOException {
        File own=ClientFolder.own(folder);
        ProfileStore.mkdir(own);
        write(new File(own,"settings.id"),settings+"\r\n");
        String text;
        if(settings.equals(KEEP))text=shortcut(windows,GAME,ARGUMENTS,container);
        else{
            text=shortcut(windows+"\\"+ClientFolder.OWN,FIRST,"",container);
            // With a byte order mark, as the game itself writes this file.
            write(new File(own,"settings.ini"),"\uFEFF"+read(assets,"settings.ini").replace("@RENDERER@",settings.equals(VULKAN)?"Vulkan":"DirectX11").replace("\n","\r\n"));
            write(new File(own,FIRST),read(assets,FIRST));
        }
        File shortcut=new File(own,"LocalExile.desktop");
        write(shortcut,text);
        return shortcut;
    }
    private static String read(Assets assets,String name)throws IOException {
        ByteArrayOutputStream text=new ByteArrayOutputStream();
        byte[] buffer=new byte[4096];
        try(InputStream in=assets.open(name)){
            int n;
            while((n=in.read(buffer))!=-1)text.write(buffer,0,n);
        }
        return new String(text.toByteArray(),StandardCharsets.US_ASCII);
    }
    private static void write(File file,String text)throws IOException {Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
}
