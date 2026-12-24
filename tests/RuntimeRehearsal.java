package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the app's own test code against an unpacked runtime on Linux, with PRoot built for this machine. */
public final class RuntimeRehearsal {
    static RuntimeTest.Device device(File assets){
        return new RuntimeTest.Device(){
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
            public void progress(String text,boolean frames){}
            public void check()throws InterruptedIOException {
                if(cancelAfter>0&&notes.get()>=cancelAfter)throw new InterruptedIOException();
            }
        };
    }
    /** Arguments: server or windows, proot, runtime folder, work folder, fast or compatibility, package hash, notes until cancel. */
    public static void main(String[] args)throws Exception {
        boolean server=args[0].equals("server"),fast=args[4].equals("fast");
        File root=new File(args[2]),work=new File(args[3]),session=new File(work,"session");
        ProfileStore.remove(session);ProfileStore.mkdir(session);
        RuntimeTest test=new RuntimeTest(device(new File("app/src/main/assets")),events(Integer.parseInt(args[6])),
            new File(args[1]),new File(System.getenv("PROOT_LOADER")),root,session,new File(work,"t"));
        String result="passed";
        try{if(server)test.server(fast);else test.windows(fast,args[5]);}
        catch(InterruptedIOException cancelled){result="cancelled";}
        catch(WineProgress.Stop|ServerProgress.Stop stopped){result=stopped.getMessage();}
        finally{new RunLogs(new File(work,"logs")).collect(session,args[0]);}
        System.out.println("Summary: "+test.summary);
        System.out.println("Result: "+result);
        System.out.println("Programs left running: "+left());
    }
    private static long left()throws IOException {
        try(java.util.stream.Stream<Path> all=Files.list(Paths.get("/proc"))){
            return all.filter(p->p.getFileName().toString().matches("[0-9]+")).filter(p->{
                try{return new String(Files.readAllBytes(p.resolve("cmdline"))).matches("(?s).*(GameServer[.]|/opt/wine|wineserver|Xtigervnc|proot_check|server_session).*");}
                catch(IOException gone){return false;}
            }).count();
        }
    }
}
