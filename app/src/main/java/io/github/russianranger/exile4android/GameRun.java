package io.github.russianranger.exile4android;

import com.winlator.cmod.sysvshm.*;
import com.winlator.cmod.xconnector.*;
import com.winlator.cmod.xserver.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * One start of a Windows program, with everything around it: the display server, its memory, and Wine itself. All of that
 * lives in the game's own process, so that nothing that goes wrong here can touch the servers.
 */
final class GameRun {
    interface Ending { void ended(int exit); }
    private static final int KILL=9,CONTINUE=18,STOP=19;
    /** So much of what Wine says is kept, from its start. Nobody reads more, and a program that complains all the time must not fill the storage. */
    private static final int LOG=1<<18;
    final XServer server=new XServer(new ScreenInfo(Windows.WIDTH,Windows.HEIGHT));
    final Compositor screen=new Compositor(server);
    private final Windows windows;
    private final SysVSharedMemory shared=new SysVSharedMemory();
    private XConnectorEpoll display,memory;
    private Process wine;
    private volatile boolean over;

    GameRun(Windows windows){this.windows=windows;}

    /** Takes some seconds. @param limit pictures per second at most, or 0 */
    void start(Map<String,String> environment,List<String> command,int limit,Ending ending)throws IOException {
        server.setFrameLimit(limit);screen.expect(limit);
        server.setSHMSegmentManager(new SHMSegmentManager(shared));
        memory=new XConnectorEpoll(new UnixSocketConfig(windows.memory().getPath()),new SysVSHMConnectionHandler(shared),new SysVSHMRequestHandler());
        memory.start();
        display=new XConnectorEpoll(new UnixSocketConfig(windows.display().getPath()),new XClientConnectionHandler(server),new XClientRequestHandler());
        display.setInitialInputBufferCapacity(262144);display.setCanReceiveAncillaryMessages(true);
        display.start();
        ProcessBuilder builder=new ProcessBuilder(command).directory(windows.box).redirectErrorStream(true);
        builder.environment().clear();builder.environment().putAll(environment);
        synchronized(this){
            if(over)return;
            wine=builder.start();
        }
        Process own=wine;
        Thread clerk=new Thread(()->{
            read(own.getInputStream());
            int exit=-1;
            try{exit=own.waitFor();}catch(InterruptedException never){}
            over=true;
            ending.ended(exit);
        },"wine");
        clerk.setDaemon(true);clerk.start();
    }
    private void read(InputStream from){
        byte[] data=new byte[8192];
        long kept=0;
        try(InputStream in=from;OutputStream out=new FileOutputStream(new File(windows.box,"wine.log"))){
            int n;
            while((n=in.read(data))!=-1)if(kept<LOG){out.write(data,0,n);out.flush();kept+=n;}
        }catch(IOException closed){/* It is ending. */}
    }
    boolean over(){return over;}
    File box(){return windows.box;}

    /** Every program of this Windows, also those that Wine has started by itself. */
    private static List<Integer> programs(File prefix){
        List<Integer> found=new ArrayList<>();
        byte[] mark=("WINEPREFIX="+prefix.getPath()+"\0").getBytes(StandardCharsets.UTF_8);
        File[] all=new File("/proc").listFiles((folder,name)->name.matches("[0-9]+"));
        if(all!=null)for(File one:all)try{
            if(contains(Files.readAllBytes(new File(one,"environ").toPath()),mark))found.add(Integer.parseInt(one.getName()));
        }catch(IOException|SecurityException other){/* Not ours, or gone. */}
        return found;
    }
    private static boolean contains(byte[] text,byte[] part){
        for(int i=0;i+part.length<=text.length;i++){
            int n=0;
            while(n<part.length&&text[i+n]==part[n])n++;
            if(n==part.length)return true;
        }
        return false;
    }
    private void signal(int signal){for(int program:programs(windows.prefix()))android.os.Process.sendSignal(program,signal);}
    /** Nothing of it runs while nobody can see it. The servers go on, and the game catches up with them afterwards. */
    void freeze(boolean frozen){signal(frozen?STOP:CONTINUE);}

    /** Ends everything, whatever state it is in. */
    void end(){
        synchronized(this){over=true;}
        // Some start others while they end.
        for(int i=0;i<20;i++){
            List<Integer> left=programs(windows.prefix());
            if(left.isEmpty())break;
            for(int program:left)android.os.Process.sendSignal(program,KILL);
            try{TimeUnit.MILLISECONDS.sleep(50);}catch(InterruptedException never){return;}
        }
        screen.stop();
        if(display!=null)display.stop();
        if(memory!=null)memory.stop();
        shared.deleteAll();
    }
}
