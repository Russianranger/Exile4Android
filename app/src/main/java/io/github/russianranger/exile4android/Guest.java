package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

/** One PRoot process and every program that runs under it. */
final class Guest {
    interface Signals { void send(int pid,int signal)throws Exception; }
    interface Lines { void line(String text)throws IOException; }
    /** Called several times a second. Throws to give up. */
    interface Tick { void run()throws IOException; }
    private static final int SIGABRT=6,SIGKILL=9;
    private static final int LOG_LIMIT=8<<20;
    private final Process process;
    private final File log;
    private final Signals signals;
    final int pid;
    /** Milliseconds between two looks at the output. Most of a game session needs none, and every look costs power. */
    volatile long pace=150;

    Guest(List<String> command,Map<String,String> environment,File log,Signals signals)throws IOException {
        ProcessBuilder builder=new ProcessBuilder(command);
        builder.environment().clear();builder.environment().putAll(environment);
        builder.redirectErrorStream(true);builder.redirectOutput(log);
        this.log=log;this.signals=signals;
        process=builder.start();
        // Android 13 has no Process.pid(). Both Android and OpenJDK print the ID here.
        Matcher id=Pattern.compile("pid=([0-9]+)").matcher(process.toString());
        pid=id.find()?Integer.parseInt(id.group(1)):-1;
    }

    /** Passes on each finished line of output until the guest ends. Returns its exit code. */
    int follow(Tick tick,Lines lines)throws Exception {
        try(FileInputStream source=new FileInputStream(log)){
            StringBuilder line=new StringBuilder();
            byte[] data=new byte[8192];
            long total=0;
            boolean ended=false;
            while(true){
                tick.run();
                int n=source.read(data);
                if(n>0){
                    total+=n;
                    if(total>LOG_LIMIT)throw new IOException("Probe log limit");
                    for(int i=0;i<n;i++){
                        char ch=(char)(data[i]&255);
                        if(ch=='\n'){lines.line(line.toString());line.setLength(0);}
                        else if(ch!='\r'&&line.length()<2048)line.append(ch);
                    }
                    continue;
                }
                if(ended)return process.exitValue();
                ended=process.waitFor(pace,TimeUnit.MILLISECONDS);
            }
        }
    }

    /** Gives a script that reads its input one line. */
    void send(String line)throws IOException {
        OutputStream in=process.getOutputStream();
        in.write((line+"\n").getBytes(StandardCharsets.UTF_8));in.flush();
    }
    /** Tells such a script to end. The end of its input says the same once more. */
    void end(){try{send("stop");process.getOutputStream().close();}catch(IOException closed){/* It is ending by itself. */}}

    /**
     * Ends the guest and everything in it. A script that reads its input gets "stop" and {@code patience} ms to finish.
     * After that PRoot gets SIGABRT, which makes it kill its guests first. It ignores SIGTERM, and SIGKILL would leave
     * the guests running without it.
     */
    void stop(long patience)throws Exception {
        if(patience>0&&process.isAlive()){
            end();
            process.waitFor(patience,TimeUnit.MILLISECONDS);
        }
        List<long[]> guests=pid>0?guestsOf(pid):Collections.emptyList();
        if(process.isAlive()){
            if(pid>0)signals.send(pid,SIGABRT);
            if(pid<=0||!process.waitFor(5,TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);}
        }
        for(int i=0;i<40&&!guests.isEmpty();i++){
            guests.removeIf(guest->!running(guest));
            for(long[] guest:guests)if(i==4)signals.send((int)guest[0],SIGKILL);
            if(!guests.isEmpty())Thread.sleep(50);
        }
        if(!guests.isEmpty())throw new IOException("Test programs still running");
    }

    /** Sends a signal straight to the guests that run this program, past any script that has started them. */
    void signal(String program,int signal)throws Exception {
        for(long[] guest:guestsOf(pid)){
            String name;
            try{name=new String(Files.readAllBytes(Paths.get("/proc/"+guest[0]+"/cmdline")),StandardCharsets.ISO_8859_1).split("\0",2)[0];}
            catch(IOException gone){continue;}
            if(name.endsWith(program))signals.send((int)guest[0],signal);
        }
    }

    /** Process ID and start time of all processes that PRoot is tracing. A daemon leaves the process tree, but not this list. */
    static List<long[]> guestsOf(int tracer){
        List<long[]> found=new ArrayList<>();
        File[] all=new File("/proc").listFiles(f->f.getName().matches("[0-9]+"));
        if(all!=null)for(File dir:all){
            try{
                for(String row:Files.readAllLines(new File(dir,"status").toPath(),StandardCharsets.ISO_8859_1))
                    if(row.startsWith("TracerPid:")&&Integer.parseInt(row.substring(10).trim())==tracer){
                        long guest=Long.parseLong(dir.getName());
                        found.add(new long[]{guest,Long.parseLong(stat(guest)[19])});
                    }
            }catch(IOException|RuntimeException gone){/* It ended while we looked. */}
        }
        return found;
    }
    private static boolean running(long[] guest){
        try{
            String[] now=stat(guest[0]);
            return !now[0].equals("Z")&&Long.parseLong(now[19])==guest[1];
        }catch(IOException|RuntimeException gone){return false;}
    }
    /** The fields of /proc/PID/stat that follow the program name. */
    private static String[] stat(long pid)throws IOException {
        String text=new String(Files.readAllBytes(Paths.get("/proc/"+pid+"/stat")),StandardCharsets.ISO_8859_1);
        return text.substring(text.lastIndexOf(')')+2).trim().split(" ");
    }
}
