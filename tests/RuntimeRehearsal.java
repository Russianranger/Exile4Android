package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the app's own test code against an unpacked runtime on Linux, with PRoot built for this machine. */
public final class RuntimeRehearsal {
    static Runner.Device device(File assets){
        return new Runner.Device(){
            public InputStream asset(String name)throws IOException {return new FileInputStream(new File(assets,name));}
            public long now(){return System.nanoTime()/1000000;}
            public void send(int pid,int signal)throws Exception {
                new ProcessBuilder("kill","-"+signal,String.valueOf(pid)).inheritIO().start().waitFor();
            }
        };
    }
    /** @param cancelAfter cancels once this many notes were seen, 0 never */
    static Events events(int cancelAfter){
        AtomicInteger notes=new AtomicInteger();
        return new Events(){
            public void status(String text){System.out.println("  "+text);}
            public void detail(String note){System.out.println("  "+note);notes.incrementAndGet();}
            public void progress(String text){}
            public void check()throws InterruptedIOException {
                if(cancelAfter>0&&notes.get()>=cancelAfter)throw new InterruptedIOException();
            }
        };
    }
    /** Arguments: proot, runtime folder, work folder, fast or compatibility, notes until cancel. */
    public static void main(String[] args)throws Exception {
        File root=new File(args[1]),work=new File(args[2]),session=new File(work,"session");
        ProfileStore.remove(session);ProfileStore.mkdir(session);
        RuntimeTest test=new RuntimeTest(new Runner(device(new File("app/src/main/assets")),events(Integer.parseInt(args[4])),
            new File(args[0]),new File(System.getenv("PROOT_LOADER")),root,session,new File(work,"t")));
        String result="passed";
        try{test.server(args[3].equals("fast"));}
        catch(InterruptedIOException cancelled){result="cancelled";}
        catch(Stop stopped){result=stopped.getMessage();}
        finally{new RunLogs(new File(work,"logs")).collect("server",session);}
        System.out.println("Summary: "+test.summary);
        System.out.println("Result: "+result);
        System.out.println("Programs left running: "+left());
    }
    static long left()throws IOException {
        try(java.util.stream.Stream<Path> all=Files.list(Paths.get("/proc"))){
            return all.filter(p->p.getFileName().toString().matches("[0-9]+")).filter(p->{
                try{return new String(Files.readAllBytes(p.resolve("cmdline"))).matches("(?s).*(GameServer[.]|LocalExile|GamePack|ooz_worker|proot_check|server_session).*");}
                catch(IOException gone){return false;}
            }).count();
        }
    }
}
