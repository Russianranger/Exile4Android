package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;

/** Starts programs of an installed runtime under PRoot, in the fastest mode that works here. Has no Android calls, so CI runs the same code on ARM64 Linux. */
final class Runner {
    interface Device extends Guest.Signals {
        InputStream asset(String name)throws IOException;
        /** Milliseconds that do not advance while the device sleeps. */
        long now();
    }
    static final String FAST_SEEN="TRASC PRoot: seccomp acceleration observed";
    final Device device;
    final Events events;
    final File root,work;
    private final File proot,loader,tmp;
    private boolean fast;
    /** Cool mode: the small cores for the servers, such as "0,1,2", and those that they get when these are not enough. */
    String cores="",moreCores="";
    /** For the report and the Diagnostics page. */
    String mode="";

    /** @param work becomes /session and @param tmp becomes /tmp. Both start empty. */
    Runner(Device device,Events events,File proot,File loader,File root,File work,File tmp){
        this.device=device;this.events=events;this.proot=proot;this.loader=loader;this.root=root;this.work=work;this.tmp=tmp;
    }

    /**
     * PRoot's fast mode stops the guest only for the system calls that PRoot must see. The slow mode stops it for every
     * one, which costs CPU time all through a session. Use fast mode only after a short check has passed with it.
     *
     * @param both also times the slow mode when the fast one works, for the test's report
     */
    void choose(boolean allowFast,boolean both)throws Exception {
        asset("proot_check.sh");
        long slow=both||!allowFast?check(false):-1,quick=allowFast?check(true):-1;
        if(quick<0&&allowFast&&!both)slow=check(false);
        if(slow<0&&quick<0)throw new Stop("PRoot check failed");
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

    Guest start(String log,List<String> options,List<String> binds,String... program)throws IOException {
        clear();ProfileStore.mkdir(tmp);
        List<String> command=new ArrayList<>();
        command.add(proot.getPath());command.addAll(options);
        Collections.addAll(command,"--kill-on-exit","-0","-r",root.getPath(),"-b","/dev","-b","/proc","-b","/sys",
            "-b",work+":/session","-b",tmp+":/tmp");
        for(String bind:binds)Collections.addAll(command,"-b",bind);
        Collections.addAll(command,"-w","/session","/usr/bin/env","-i","USER=root","HOME=/root",
            "PATH=/usr/local/bin:/usr/bin:/bin:/sbin","LANG=C.UTF-8","TMPDIR=/tmp","E4A_CORES="+cores,"E4A_MORE_CORES="+moreCores);
        Collections.addAll(command,program);
        Map<String,String> environment=new HashMap<>();
        environment.put("PATH","/system/bin");
        environment.put("PROOT_TMP_DIR",tmp.getPath());environment.put("PROOT_LOADER",loader.getPath());
        environment.put("TRASC_PROOT_REPORT","1");
        // PRoot looks only at whether the name exists, so a value of 0 would also switch fast mode off.
        if(!fast)environment.put("PROOT_NO_SECCOMP","1");
        return new Guest(command,environment,new File(work,log),device);
    }
    void asset(String name)throws IOException {
        try(InputStream in=device.asset(name);OutputStream out=new FileOutputStream(new File(work,name))){
            byte[] buffer=new byte[65536];
            int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
        }
    }
    /** Copied modules and sockets. Everything that must stay is elsewhere. */
    void clear()throws IOException {ProfileStore.remove(tmp);}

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
}
