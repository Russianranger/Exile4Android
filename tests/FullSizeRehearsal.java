package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/**
 * Prepares, starts and undoes a game folder as large as the real one, and says how long each step takes and how much memory.
 * GameRehearsal covers everything else with a small folder.
 */
public final class FullSizeRehearsal {
    private static long began;
    private static double seconds(){return (System.nanoTime()-began)/1e9;}
    private static void say(String text){System.out.printf(Locale.US,"%8.1f s  %s%n",seconds(),text);}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    /** The most memory that any program of the servers has used so far, by name, in megabytes. */
    private static final Map<String,Long> peaks=new TreeMap<>();
    private static void measure(){
        ProcessHandle.current().descendants().forEach(process->{
            try{
                String name="";
                for(String line:Files.readAllLines(Paths.get("/proc/"+process.pid()+"/status"))){
                    if(line.startsWith("Name:"))name=line.substring(5).trim();
                    if(line.startsWith("VmHWM:"))peaks.merge(name,Long.parseLong(line.replaceAll("[^0-9]",""))/1024,Math::max);
                }
            }catch(IOException|RuntimeException gone){/* It has just ended. */}
        });
    }

    /** Arguments: proot, runtime folder, work folder, client folder, fast or compatibility, cores for cool mode or -. */
    public static void main(String[] args)throws Exception {
        File root=new File(args[1]).getCanonicalFile(),work=new File(args[2]),client=new File(args[3]).getCanonicalFile(),profile=new File(work,"profile"),session=new File(work,"session");
        boolean fast=args[4].equals("fast");
        ProfileStore.remove(work);ProfileStore.mkdir(session);
        AtomicBoolean stop=new AtomicBoolean();
        String[] last={"",""};
        Runner runner=new Runner(RuntimeRehearsal.device(new File("app/src/main/assets")),new Events(){
            public void status(String text){say(text);}
            public void detail(String note){say("  "+note);}
            public void progress(String text,boolean frames){
                last[0]=text;
                // Now and then what the player sees.
                int tens=(int)seconds()/10;
                if(!last[1].equals(""+tens)){last[1]=""+tens;say("    ["+text+"]");measure();}
            }
            public void check()throws InterruptedIOException {if(stop.get())throw new InterruptedIOException();}
        },new File(args[0]),new File(System.getenv("PROOT_LOADER")),root,session,new File(work,"t"));
        if(!args[5].equals("-")){runner.cores=args[5];runner.moreCores=args[5];}
        LocalGame game=new LocalGame(runner,profile,client);
        began=System.nanoTime();
        ClientFolder.look(client);
        say("Looked at the folder");
        game.check(fast);
        say("Checked");
        game.setup(fast,"exile","some secret");
        measure();
        say("Prepared");
        check(LoginList.describe(client).contains("14 servers, 14 lead here, original kept"),LoginList.describe(client));
        long packed=new File(profile,"data/game-files.zip").length();
        say("Game data of "+(packed>>20)+" MB");
        check(packed>100L<<20,"too little game data");
        double start=seconds();
        game.serve(fast,new LocalGame.Phase(){
            public void ready(){System.out.printf(Locale.US,"  up after %.1f s%n",seconds()-start);stop.set(true);}
            public boolean over(boolean asked){return asked;}
            public void stopping(){}
        });
        stop.set(false);
        say("Played · "+game.summary);
        check(ClientFolder.undo(client).isEmpty()&&!ClientFolder.changed(client),"undo");
        say("Undone");
        System.out.println("Most memory in MB: "+peaks);
        System.out.println("Result: passed");
        check(RuntimeRehearsal.left()==0,"programs left running");
    }
}
