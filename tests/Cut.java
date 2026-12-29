package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Cuts off a part of the app at every place where it changes a folder or a file: strace kills the program there, as Android
 * or an empty battery would, or lets the operation fail, as a bad memory card would.
 */
final class Cut {
    interface Before { void prepare()throws Exception; }
    interface After {
        /**
         * @param done whether the program has come to its end and says so
         * @param where for the message of a failed test
         */
        void look(boolean done,String where)throws Exception;
    }
    static final String DONE="done";
    private static final String[] CALLS={"rename","unlink","rmdir","mkdir","fsync","write"};

    /**
     * @param program has a main method that does the work, prints {@link #DONE} and ends
     * @return how often it was cut off
     */
    static int everywhere(File home,Class<?> program,Before before,After after,String... arguments)throws Exception {
        int cuts=0;
        File trace=new File(home,"trace");
        for(String way:new String[]{"signal=KILL","error=EIO"}){
            // One by one. Only the writes are many, so some of those have to do.
            for(String call:CALLS)for(int n=1;;n+=call.equals("write")?1+n/2:1){
                before.prepare();
                List<String> command=new ArrayList<>(Arrays.asList("strace","-f","-qq","-o",trace.getPath(),"-e","trace="+call,"-e","inject="+call+":"+way+":when="+n,
                    ProcessHandle.current().info().command().orElse("java"),"-XX:-UsePerfData","-XX:TieredStopAtLevel=1","-cp",System.getProperty("java.class.path"),program.getName()));
                Collections.addAll(command,arguments);
                Process run=new ProcessBuilder(command).redirectErrorStream(true).start();
                String said=new String(run.getInputStream().readAllBytes(),StandardCharsets.UTF_8),seen;
                run.waitFor();
                seen=new String(Files.readAllBytes(trace.toPath()),StandardCharsets.UTF_8);
                boolean struck=seen.contains(way.startsWith("signal")?"killed by SIGKILL":"(INJECTED)");
                after.look(said.contains(DONE),way+" at "+call+" "+n+", which said "+said+"\n"+seen);
                if(!struck){
                    // The last one of each kind is a run that nobody has disturbed.
                    if(!said.contains(DONE))throw new AssertionError("does not work at all: "+said);
                    break;
                }
                cuts++;
            }
        }
        return cuts;
    }
}
