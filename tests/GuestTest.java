package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Follows and stops real processes. With E4A_PROOT and PROOT_LOADER set, the guest runs under PRoot as in the app. */
public final class GuestTest {
    private static final String PROOT=System.getenv("E4A_PROOT");
    private static File home;
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static Guest shell(String script)throws IOException {
        List<String> command=new ArrayList<>();
        if(PROOT!=null)Collections.addAll(command,PROOT,"--kill-on-exit","-0","-r","/","-w","/");
        Collections.addAll(command,"/bin/sh","-c",script);
        Map<String,String> environment=new HashMap<>(System.getenv());
        environment.put("PROOT_TMP_DIR",home.getPath());
        return new Guest(command,environment,new File(home,"guest.log"),RuntimeRehearsal.device(home));
    }
    /** A killed program that its new parent has not collected yet (Z) no longer runs. */
    private static boolean alive(File pid)throws IOException {
        try{
            String stat=new String(Files.readAllBytes(Paths.get("/proc",new String(Files.readAllBytes(pid.toPath())).trim(),"stat")));
            return stat.charAt(stat.lastIndexOf(')')+2)!='Z';
        }catch(NoSuchFileException gone){return false;}
    }
    private static void await(File file)throws Exception {
        for(int i=0;i<200&&file.length()==0;i++)Thread.sleep(25);
        check(file.length()>0,"no "+file.getName());
    }
    private static long millis(){return System.nanoTime()/1000000;}
    public static void main(String[] args)throws Exception {
        home=Files.createTempDirectory("e4-guest").toFile();
        try{
            List<String> lines=new ArrayList<>();
            Guest plain=shell("printf 'one\\r\\ntwo\\n'; head -c 5000 /dev/zero | tr '\\0' x; echo; echo unfinished >&2; exit 7");
            check(plain.pid>0,"no process ID");
            check(plain.follow(()->{},lines::add)==7,"exit code");
            check(lines.size()==4&&lines.get(0).equals("one")&&lines.get(1).equals("two")&&lines.get(2).length()==2048&&lines.get(3).equals("unfinished"),"lines "+lines.size());
            plain.stop(1000);   // already over

            // A script that listens gets the time it needs.
            Guest polite=shell("read word; sleep 0.4; echo \"$word\" >"+home+"/heard; exit 3");
            polite.stop(8000);
            check(new String(Files.readAllBytes(new File(home,"heard").toPath())).trim().equals("stop"),"stop not delivered");

            // Giving up passes the reason on, and the guest can still be stopped.
            Guest endless=shell("while :; do sleep 0.1; done");
            try{endless.follow(()->{throw new InterruptedIOException();},line->{});throw new AssertionError("went on");}
            catch(InterruptedIOException expected){}
            long began=millis();
            endless.stop(0);
            check(millis()-began<4000,"slow stop");

            if(PROOT!=null){
                // A daemon has left the process tree. Under PRoot it must end with everything else.
                File child=new File(home,"child"),daemon=new File(home,"daemon");
                Guest family=shell("sleep 300 & echo $! >"+child+"; setsid sh -c 'sleep 300 & echo $! >"+daemon+"' & trap '' TERM INT; while :; do sleep 0.1; done");
                await(child);await(daemon);Thread.sleep(200);
                check(alive(child)&&alive(daemon),"family not running");
                check(Guest.guestsOf(family.pid).size()>=3,"guests not found");
                family.stop(500);
                check(!alive(child)&&!alive(daemon),"programs left behind");
            }
            System.out.println("Guest output, exit codes, polite stop and forced stop passed"+(PROOT==null?"":" under PRoot"));
        }finally{ProfileStore.remove(home);}
    }
}
