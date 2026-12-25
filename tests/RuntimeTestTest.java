package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** The order and the decisions of a server test, with a script in place of PRoot. RuntimeRehearsal covers the real one. */
public final class RuntimeTestTest {
    private static final String PROOT="#!/bin/sh\n"
        +"cd \"${0%/*}\"\n"
        +"mode=compatibility; [ -n \"${PROOT_NO_SECCOMP+set}\" ] || mode=fast\n"
        +"echo \"$mode $*\" >>calls\n"
        +"[ $mode = compatibility ] || [ -e unseen ] || echo '"+Runner.FAST_SEEN+"'\n"
        +"[ ! -e broken-$mode ] || exit 1\n"
        +"case \"$*\" in\n"
        +"*proot_check.sh) echo E4A:PROOT_OK;;\n"
        +"*probe.sh*) [ ! -e no-tools ] || exit 1; for x in ARM64 SERVER_OK; do echo E4A:$x; done;;\n"
        +"*server_session.sh*) for x in START:1 READY:1:900 SAVED:1:9 START:2 READY:2:300 IDLE:5:1:700:15 SAVED:2:9 SERVERS_OK; do echo E4A:$x; done;;\n"
        +"esac\n";
    private static File home;
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static void set(String... flags)throws IOException {
        for(String name:new String[]{"calls","unseen","broken-fast","broken-compatibility","no-tools"})Files.deleteIfExists(new File(home,name).toPath());
        for(String name:flags)Files.createFile(new File(home,name).toPath());
    }
    private static Runner run;
    private static RuntimeTest test()throws IOException {
        File work=new File(home,"work");
        ProfileStore.remove(work);ProfileStore.mkdir(work);
        run=new Runner(RuntimeRehearsal.device(new File("app/src/main/assets")),new Events(){
            public void status(String text){} public void detail(String note){} public void progress(String text,boolean frames){} public void check(){}
        },new File(home,"proot"),new File(home,"loader"),new File(home,"root"),work,new File(home,"t"));
        return new RuntimeTest(run);
    }
    private static List<String> calls()throws IOException {return Files.readAllLines(new File(home,"calls").toPath());}
    private static void refused(String reason,boolean fast)throws Exception {
        try{test().server(fast);throw new AssertionError("passed without "+reason);}
        catch(IOException e){check(String.valueOf(e.getMessage()).contains(reason),String.valueOf(e.getMessage()));}
    }
    public static void main(String[] args)throws Exception {
        home=Files.createTempDirectory("e4-test").toFile();
        try{
            File proot=new File(home,"proot"),root=new File(home,"root");
            Files.write(proot.toPath(),PROOT.getBytes(StandardCharsets.UTF_8));
            check(proot.setExecutable(true),"script");

            set();
            RuntimeTest good=test();good.server(true);
            check(good.summary.matches("Fast mode · check took [0-9]+ ms, [0-9]+ ms in compatibility mode · First start 0[.]9 s · Repeat start 0[.]3 s · Idle, .* 700 MB"),good.summary);
            List<String> calls=calls();
            check(calls.size()==4&&calls.get(2).startsWith("fast ")&&calls.get(3).startsWith("fast "),"tests did not use fast mode");
            // Player files must land outside the runtime, except the table layouts that belong to its version.
            for(String name:new String[]{"data","Config","logs","Mods"})
                check(calls.get(3).contains("-b "+home+"/work/state/"+name+":/opt/exile/"+name+" "),name+" stays inside the runtime");
            check(calls.get(3).contains("-b "+home+"/root/opt/exile/data/schema:/opt/exile/data/schema "),"schema");
            check(!new File(home,"work/state").exists(),"databases left behind");

            set();
            RuntimeTest chosen=test();chosen.server(false);
            check(run.mode.equals("Compatibility mode")&&calls().stream().noneMatch(call->call.startsWith("fast")),"fast mode used against the setting");

            // Fast mode counts only when PRoot itself reports it.
            for(String flag:new String[]{"broken-fast","unseen"}){
                set(flag);
                RuntimeTest back=test();back.server(true);
                check(run.mode.equals("Compatibility mode · fast mode failed its check")&&calls().get(3).startsWith("compatibility "),flag+": "+run.mode);
            }
            set("broken-fast","broken-compatibility");refused("PRoot check failed",true);
            set("no-tools");refused("ended early",true);
            check(calls().size()==3,"servers started without their tools");

            try{Runner.profile(root,new File(root,"opt/state"));throw new AssertionError("profile inside the runtime accepted");}
            catch(IOException expected){}
            System.out.println("Mode choice, fallback, order of the server test and profile folders passed");
        }finally{ProfileStore.remove(home);}
    }
}
