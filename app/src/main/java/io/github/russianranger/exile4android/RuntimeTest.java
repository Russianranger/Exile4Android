package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;

/** The tests of an installed runtime. Has no Android calls, so CI runs the same code on ARM64 Linux. */
final class RuntimeTest {
    interface Device extends Guest.Signals {
        InputStream asset(String name)throws IOException;
        /** Milliseconds that do not advance while the device sleeps. */
        long now();
    }
    static final String FAST_SEEN="TRASC PRoot: seccomp acceleration observed";
    private final Device device;
    private final Events events;
    private final File proot,loader,root,work,tmp;
    private boolean fast;
    /** For the report and the Diagnostics page. */
    String mode="",summary="";

    /** @param work becomes /session and @param tmp becomes /tmp. Both start empty. */
    RuntimeTest(Device device,Events events,File proot,File loader,File root,File work,File tmp){
        this.device=device;this.events=events;this.proot=proot;this.loader=loader;this.root=root;this.work=work;this.tmp=tmp;
    }

    void server(boolean allowFast)throws Exception {
        choose(allowFast);
        ServerProgress progress=new ServerProgress(device.now());
        File state=new File(work,"state");
        try{
            run("tools.log",Collections.emptyList(),Collections.emptyList(),progress,120000,0,"/bin/bash","/opt/probe.sh","device");
            if(!progress.toolsPassed())progress.finish(1);
            asset("server_session.sh");
            // Up to ten minutes for each of the two starts. Stopping gets long enough for a slow save.
            progress.finish(run("session.log",Collections.emptyList(),profile(root,state),progress,25*60000,90000,
                "/bin/bash","/session/server_session.sh","test"));
        }finally{
            summary=mode+progress.summary;
            discard(state);discard(tmp);   // 300 MB of databases and copied modules
        }
    }
    /** What cannot be deleted now goes when the next test starts. It must not hide this test's result. */
    private static void discard(File folder){try{ProfileStore.remove(folder);}catch(IOException later){}}

    void windows(boolean allowFast,String runtime)throws Exception {
        choose(allowFast);
        asset("windows_probe.py");asset("wine-template.zip");
        WineProgress progress=new WineProgress(device.now());
        long limit=device.now()+420000;
        String[] shown={""};
        Guest guest=start("windows.log",Arrays.asList("--link2symlink","--sysvipc"),Collections.emptyList(),
            "/usr/bin/python3","-I","-B","-u","/session/windows_probe.py",runtime,WineProgress.TEMPLATE);
        int exit;
        try{
            exit=guest.follow(()->{
                events.check();
                long now=device.now();
                if(now>limit)throw progress.timeout();
                String next=progress.status(now);
                if(!next.equals(shown[0]))events.progress(shown[0]=next,progress.frames());
            },line->{
                String note=progress.accept(line,device.now());
                if(note!=null)events.detail(note);
            });
        }finally{guest.stop(0);discard(tmp);}
        progress.finish(exit);
    }

    /**
     * PRoot's fast mode stops the guest only for the system calls that PRoot must see. The slow mode stops it for every
     * one, which costs CPU time all through a session. Use fast mode only after a short check has passed with it.
     */
    private void choose(boolean allowFast)throws Exception {
        asset("proot_check.sh");
        long slow=check(false),quick=allowFast?check(true):-1;
        if(slow<0&&quick<0)throw new IOException("PRoot check failed");
        fast=quick>=0;
        mode=fast?"Fast mode · check took "+quick+" ms"+(slow<0?"":", "+slow+" ms in compatibility mode")
            :"Compatibility mode"+(allowFast?" · fast mode failed its check":"");
        events.detail(mode);
    }
    /** Returns how long the check took in one mode, or -1 if that mode does not work here. */
    private long check(boolean fast)throws Exception {
        this.fast=fast;
        events.status(fast?"Checking fast mode":"Checking compatibility mode");
        boolean[] seen=new boolean[2];
        long began=device.now();
        Guest guest=start(fast?"check-fast.log":"check-compatibility.log",Collections.emptyList(),Collections.emptyList(),"/bin/sh","/session/proot_check.sh");
        try{
            int exit=guest.follow(()->{
                events.check();
                if(device.now()-began>30000)throw new IOException("PRoot check timeout");
            },line->{
                if(line.equals(FAST_SEEN))seen[0]=true;
                if(line.equals("E4A:PROOT_OK"))seen[1]=true;
            });
            return exit==0&&seen[1]&&seen[0]==fast?device.now()-began:-1;
        }catch(InterruptedIOException cancelled){throw cancelled;}
        catch(IOException broken){return -1;}
        finally{guest.stop(0);}
    }

    /**
     * The servers write next to their programs. These folders lead that out of the runtime, because installing the next
     * runtime deletes this one. The table layouts come from the runtime itself and always match its version.
     */
    static List<String> profile(File root,File state)throws IOException {
        if(state.getCanonicalFile().toPath().startsWith(root.getCanonicalFile().toPath()))throw new IOException("Profile inside the runtime");
        List<String> binds=new ArrayList<>();
        for(String name:new String[]{"data","Config","logs","Mods"}){
            File own=new File(state,name);
            ProfileStore.mkdir(own);ProfileStore.mkdir(new File(root,"opt/exile/"+name));
            binds.add(own.getPath()+":/opt/exile/"+name);
        }
        ProfileStore.mkdir(new File(state,"data/schema"));
        binds.add(new File(root,"opt/exile/data/schema").getPath()+":/opt/exile/data/schema");
        return binds;
    }

    private int run(String log,List<String> options,List<String> binds,ServerProgress progress,long limit,long patience,String... program)throws Exception {
        long end=device.now()+limit;
        String[] shown={""};
        Guest guest=start(log,options,binds,program);
        try{
            return guest.follow(()->{
                events.check();
                long now=device.now();
                if(now>end)throw progress.timeout();
                String next=progress.status(now);
                if(!next.equals(shown[0]))events.progress(shown[0]=next,false);
            },line->{
                String note=progress.accept(line,device.now());
                if(note!=null)events.detail(note);
            });
        }finally{guest.stop(patience);}
    }
    private Guest start(String log,List<String> options,List<String> binds,String... program)throws IOException {
        ProfileStore.remove(tmp);ProfileStore.mkdir(tmp);
        List<String> command=new ArrayList<>();
        command.add(proot.getPath());command.addAll(options);
        Collections.addAll(command,"--kill-on-exit","-0","-r",root.getPath(),"-b","/dev","-b","/proc","-b","/sys",
            "-b",work+":/session","-b",tmp+":/tmp");
        for(String bind:binds)Collections.addAll(command,"-b",bind);
        Collections.addAll(command,"-w","/session","/usr/bin/env","-i","USER=root","HOME=/root",
            "PATH=/usr/local/bin:/usr/bin:/bin:/sbin","LANG=C.UTF-8","TMPDIR=/tmp");
        Collections.addAll(command,program);
        Map<String,String> environment=new HashMap<>();
        environment.put("PATH","/system/bin");
        environment.put("PROOT_TMP_DIR",tmp.getPath());environment.put("PROOT_LOADER",loader.getPath());
        environment.put("TRASC_PROOT_REPORT","1");
        // PRoot looks only at whether the name exists, so a value of 0 would also switch fast mode off.
        if(!fast)environment.put("PROOT_NO_SECCOMP","1");
        return new Guest(command,environment,new File(work,log),device);
    }
    private void asset(String name)throws IOException {
        try(InputStream in=device.asset(name);OutputStream out=new FileOutputStream(new File(work,name))){
            byte[] buffer=new byte[65536];
            int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
        }
    }
}
