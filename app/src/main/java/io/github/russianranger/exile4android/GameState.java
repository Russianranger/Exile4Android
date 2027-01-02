package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;
import java.util.regex.*;

/**
 * What native/watch.c says about the game. It has started the game, runs beside it, and leaves one line for the app. Each of
 * these gets the folder in which that is.
 */
final class GameState {
    static final String PROGRAM="watch.exe",STATUS="game.status",CLOSE="game.close",LOCK="game.lock";
    private static final Pattern LINE=Pattern.compile("(wait|none|run|crash|end)(?: ([0-9]{1,7}) ([0-9]{1,10}) ([0-9]{1,6})(?: ([0-9]{1,3}))?(?: ([0-9a-f]{8}))?)?");
    /** "wait", "none", "run", "crash", "end", or empty if nothing is known. */
    final String kind;
    /** How long the game has been running, and the memory it has at the moment. */
    final int seconds,megabytes;
    /** Milliseconds of processor time, all cores together. */
    final long cpu;
    /** How much of one core the game's busiest thread has used during the last ten seconds, in percent, or -1. */
    final int thread;
    /** Windows' exit code, hexadecimal, after the end. */
    final String code;
    /** Its last word was that it runs, but the helper is not there any more. So something has ended them both. */
    final boolean gone;
    /** The helper's lock has been seen since the last start. Without that a free lock says nothing about the helper. */
    private static volatile boolean locks;
    /** Whether a game that has just started may still leave without a trace, because nobody has seen its lock yet. */
    boolean fresh(){return !locks&&(kind.equals("wait")||kind.equals("run")&&seconds<30);}
    private GameState(String kind,int seconds,long cpu,int megabytes,int thread,String code,boolean gone){
        this.kind=kind;this.seconds=seconds;this.cpu=cpu;this.megabytes=megabytes;this.thread=thread;this.code=code;this.gone=gone;
    }
    /** The helper holds this lock for as long as it lives, also while it is frozen. */
    private static boolean gone(File box){
        try(FileChannel file=FileChannel.open(new File(box,LOCK).toPath(),StandardOpenOption.WRITE);FileLock mine=file.tryLock()){
            if(mine==null)locks=true;
            return mine!=null&&locks;
        }catch(IOException|OverlappingFileLockException unknown){return false;}
    }
    /** Windows has ended. If its helper never said how the game did, then the game did not start. Returns whether that is so. */
    static boolean lost(File box){
        String kind=read(box).kind;
        if(!kind.isEmpty()&&!kind.equals("wait"))return false;
        try{Files.write(new File(box,STATUS).toPath(),"none\n".getBytes(StandardCharsets.US_ASCII));}catch(IOException full){/* The app waits for a while, and then it stops. */}
        return true;
    }
    static GameState read(File box){
        // First the lock: if the helper ends between the two, the line says how.
        boolean gone=gone(box);
        try{
            File file=new File(box,STATUS);
            Matcher m=LINE.matcher(file.length()<200?new String(Files.readAllBytes(file.toPath()),StandardCharsets.US_ASCII).trim():"");
            boolean running=m.matches()&&m.group(1).matches("run|crash|end");
            if(m.matches()&&running==(m.group(2)!=null)&&(m.group(5)==null||m.group(1).equals("run")))
                return !running?new GameState(m.group(1),0,0,0,-1,"",gone&&m.group(1).equals("wait")):new GameState(m.group(1),Integer.parseInt(m.group(2)),
                    Long.parseLong(m.group(3)),Integer.parseInt(m.group(4)),m.group(5)==null?-1:Integer.parseInt(m.group(5)),m.group(6)==null?"":m.group(6),gone&&!m.group(1).equals("end"));
        }catch(IOException none){/* Nothing has been written yet. */}
        return new GameState("",0,0,0,-1,"",false);
    }
    /** Before a start: what an earlier game has left does not count. Neither does a wish to close that it has not seen. */
    static void forget(File box)throws IOException {
        locks=false;
        for(String name:new String[]{STATUS,CLOSE,LOCK})Files.deleteIfExists(new File(box,name).toPath());
    }
    /** Asks the game to close, the way the button in its corner would. One that is only starting, or frozen, reads it later. */
    static void close(File box)throws IOException {new FileOutputStream(new File(box,CLOSE)).close();}

    boolean runs(){return !gone&&(kind.equals("run")||kind.equals("crash"));}
    boolean over(){return gone||kind.equals("end")||kind.equals("crash")||kind.equals("none");}
    /** Whether something went wrong: a crash, an error code of Windows, or an end before anybody could have played. */
    boolean failed(){return kind.equals("crash")||kind.equals("none")||(gone||kind.equals("end"))&&(seconds<45||code.matches("[c8].*"));}
    /** For the player and the report, or empty while it runs. */
    String end(){
        if(kind.equals("none")||kind.equals("wait")&&gone)return "The game did not start";
        if(kind.equals("run")&&gone)return "The game was closed after "+time();
        if(kind.equals("crash"))return "The game crashed after "+time();
        if(!kind.equals("end"))return "";
        return "The game closed after "+time()+(failed()&&!code.equals("00000000")?", code "+code:"");
    }
    private String time(){return seconds<120?seconds+" s":(seconds+30)/60+" min";}
    /** Cores that the game kept busy, on average. */
    double cores(){return seconds<20?0:cpu/1000d/seconds;}
    String cost(){return seconds<20?"":String.format(Locale.US,"game %.1f cores, %.1f GB",cores(),megabytes/1024d);}
}
