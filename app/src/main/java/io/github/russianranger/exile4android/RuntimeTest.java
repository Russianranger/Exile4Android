package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;

/** The tests of an installed runtime. */
final class RuntimeTest {
    private final Runner run;
    /** For the report and the Diagnostics page. */
    String summary="";

    RuntimeTest(Runner run){this.run=run;}

    void server(boolean allowFast)throws Exception {
        run.choose(allowFast,true);
        ServerProgress progress=new ServerProgress(run.device.now(),true);
        File state=new File(run.work,"state");
        try{
            follow("tools.log",Collections.emptyList(),progress,120000,0,"/bin/bash","/opt/probe.sh","device");
            if(!progress.toolsPassed())progress.finish(1);
            run.asset("server_session.sh");
            // Up to ten minutes for each of the two starts. Stopping gets long enough for a slow save.
            progress.finish(follow("session.log",Runner.profile(run.root,state),progress,25*60000,90000,
                "/bin/bash","/session/server_session.sh","test"));
        }finally{
            summary=run.mode+progress.summary;
            // 300 MB of databases and copied modules. What cannot be deleted now goes when the next test starts. It must
            // not hide this test's result.
            try{ProfileStore.remove(state);run.clear();}catch(IOException later){}
        }
    }

    void windows(boolean allowFast,String runtime)throws Exception {
        run.choose(allowFast,true);
        run.asset("windows_probe.py");run.asset("wine-template.zip");
        WineProgress progress=new WineProgress(run.device.now());
        long limit=run.device.now()+420000;
        String[] shown={""};
        Guest guest=run.start("windows.log",Arrays.asList("--link2symlink","--sysvipc"),Collections.emptyList(),
            "/usr/bin/python3","-I","-B","-u","/session/windows_probe.py",runtime,WineProgress.TEMPLATE);
        int exit;
        try{
            exit=guest.follow(()->{
                run.events.check();
                long now=run.device.now();
                if(now>limit)throw progress.timeout();
                String next=progress.status(now);
                if(!next.equals(shown[0]))run.events.progress(shown[0]=next,progress.frames());
            },line->{
                String note=progress.accept(line,run.device.now());
                if(note!=null)run.events.detail(note);
            });
        }finally{
            guest.stop(0);
            try{run.clear();}catch(IOException later){}
        }
        progress.finish(exit);
    }

    private int follow(String log,List<String> binds,ServerProgress progress,long limit,long patience,String... program)throws Exception {
        long end=run.device.now()+limit;
        String[] shown={""};
        Guest guest=run.start(log,Collections.emptyList(),binds,program);
        try{
            return guest.follow(()->{
                run.events.check();
                long now=run.device.now();
                if(now>end)throw progress.timeout();
                String next=progress.status(now);
                if(!next.equals(shown[0]))run.events.progress(shown[0]=next,false);
            },line->{
                String note=progress.accept(line,run.device.now());
                if(note!=null)run.events.detail(note);
            });
        }finally{guest.stop(patience);}
    }
}
