package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.Files;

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
            +(arguments.isEmpty()?"":"execArgs="+arguments+"\n");
    }

    /** Whether the start script has put these settings in place. */
    static boolean applied(File folder,String settings){
        try{
            File mark=new File(ClientFolder.own(folder),"settings.applied");
            return mark.length()<64&&new String(Files.readAllBytes(mark.toPath()),StandardCharsets.US_ASCII).trim().equals(settings);
        }catch(IOException none){return false;}
    }
    static void forget(File folder)throws IOException {Files.deleteIfExists(new File(ClientFolder.own(folder),"settings.applied").toPath());}

    /**
     * Writes the shortcut that starts the game. Winlator's files are closed to other apps, so new settings travel with
     * the first start: a small script inside Winlator puts them where the game looks, and then starts it.
     *
     * @param windows the folder as {@link #path} gives it
     */
    static File prepare(Assets assets,File folder,String windows,String settings,int container)throws IOException {
        File own=ClientFolder.own(folder);
        ProfileStore.mkdir(own);
        String text;
        if(settings.equals(KEEP)||applied(folder,settings))text=shortcut(windows,GAME,ARGUMENTS,container);
        else{
            text=shortcut(windows+"\\"+ClientFolder.OWN,FIRST,"",container);
            write(new File(own,"settings.ini"),read(assets,"settings.ini").replace("@RENDERER@",settings.equals(VULKAN)?"Vulkan":"DirectX11").replace("\n","\r\n"));
            write(new File(own,"settings.id"),settings+"\r\n");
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
    private static void write(File file,String text)throws IOException {Files.write(file.toPath(),text.getBytes(StandardCharsets.US_ASCII));}
}
