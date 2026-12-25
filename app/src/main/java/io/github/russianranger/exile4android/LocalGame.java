package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/**
 * The player's own game. Its folder stays where it is, and the servers see it as their Client folder. Keys, accounts and
 * characters live in a permanent profile outside the runtime.
 */
final class LocalGame {
    interface Phase {
        /** The servers are up. Nothing more happens until the player stops them. */
        void ready();
        /** The game server saves now. */
        void stopping();
    }
    private final Runner run;
    private final File profile,client;
    /** For the report and the Diagnostics page. */
    String summary="";
    /** The account in the profile, as soon as setup has named it. Also right when setup fails later. */
    String account="";

    LocalGame(Runner run,File profile,File client){this.run=run;this.profile=profile;this.client=client;}

    private Guest start(String log,String... arguments)throws IOException {
        run.asset("server_session.sh");
        // PRoot ends the first path at a colon. No storage that Windows games live on allows one anyway.
        if(client.getPath().contains(":"))throw new Stop("Rename the game folder so that it has no colon.");
        List<String> binds=Runner.profile(run.root,profile);
        ProfileStore.mkdir(new File(run.root,"opt/exile/Client"));
        binds.add(client.getPath()+":/opt/exile/Client");
        List<String> program=new ArrayList<>(Arrays.asList("/bin/bash","/session/server_session.sh"));
        Collections.addAll(program,arguments);
        return run.start(log,Collections.emptyList(),binds,program.toArray(new String[0]));
    }

    /** Names the version of the game in the folder, or says why it cannot be used. Only reads. */
    SetupProgress check(boolean allowFast)throws Exception {
        run.choose(allowFast,false);
        SetupProgress found=prepare(start("client-check.log","check"),180000);
        ClientFolder.unchanged(client,found.program);
        return found;
    }

    /**
     * Prepares the folder and the profile, and starts the servers once. Repeating it repairs whatever is missing.
     *
     * @param account created when the profile has none yet, or null
     * @param password of that account, or a new one for the account that exists, or null
     */
    SetupProgress setup(boolean allowFast,String account,String password)throws Exception {
        // LocalExile's setup does not say when it takes an old copy of the program, because it does not know the new one.
        SetupProgress found=check(allowFast);
        guarded(()->{
            Guest guest=start("setup.log","setup",account==null?"":account,client.getPath());
            guest.send(password==null?"":password);
            prepare(guest,3*60*60*1000L);
        });
        return found;
    }

    /**
     * Takes the changes of {@link #setup} out of the folder again. Short, and never cut off, because it edits a file of the
     * game. Returns false if the login list stays changed because nobody has its original.
     */
    boolean undo(boolean allowFast)throws Exception {
        run.choose(allowFast,false);
        run.events.progress("Putting the login list back",false);
        boolean[] done={false},lost={false};
        guarded(()->{
            Guest guest=start("undo.log","undo",client.getPath());
            long end=run.device.now()+180000;
            try{
                guest.follow(()->{if(run.device.now()>end)throw new Stop("Timed out: Putting the login list back");},
                    line->{if(line.startsWith("E4A:UNDONE")){done[0]=true;lost[0]=line.endsWith(":LIST_LOST");}});
            }finally{
                guest.stop(0);
                discard();
            }
            if(!done[0])throw new Stop("The login list could not be put back. Close the game and try again.");
        });
        return !lost[0];
    }

    private interface Change { void run()throws Exception; }
    /** Runs a change of the game folder. If the change of the login list in the archive is cut off, it never happened. */
    private void guarded(Change change)throws Exception {
        File archive=new File(client,"Content.ggpk"),kept=new File(ClientFolder.own(client),"archive.keep");
        if(ArchiveGuard.settle(archive,kept))run.events.detail("The game's archive was repaired after an interruption");
        if(archive.isFile()){
            run.events.progress("Looking at the game's archive",false);
            ProfileStore.mkdir(kept.getParentFile());
            ArchiveGuard.keep(archive,kept);
        }
        boolean done=false;
        try{change.run();done=true;}
        finally{
            if(done)Files.deleteIfExists(kept.toPath());
            else try{ArchiveGuard.settle(archive,kept);}catch(IOException later){/* The next change tries again. */}
        }
    }

    private SetupProgress prepare(Guest guest,long limit)throws Exception {
        SetupProgress progress=new SetupProgress(run.device.now());
        long end=run.device.now()+limit;
        String[] shown={""};
        int exit;
        try{
            exit=guest.follow(()->{
                if(!progress.writing())run.events.check();
                long now=run.device.now();
                if(now>end)throw progress.timeout();
                File[] pack=new File(profile,"data").listFiles(f->f.getName().matches("game-files[.]zip[.].*[.]tmp"));
                if(pack!=null&&pack.length>0)progress.packed(pack[0].length());
                String next=progress.status(now);
                if(!next.equals(shown[0]))run.events.progress(shown[0]=next,false);
            },line->{
                String note=progress.accept(line,run.device.now());
                if(note!=null)run.events.detail(note);
                if(!progress.account.isEmpty())account=progress.account;
            });
        }finally{
            guest.stop(progress.serving()?90000:0);
            discard();
        }
        progress.finish(exit);
        return progress;
    }

    /** Runs the servers until the player cancels, which here means: save and stop. */
    void serve(boolean allowFast,Phase phase)throws Exception {
        run.choose(allowFast,false);
        ServerProgress progress=new ServerProgress(run.device.now(),false);
        long[] end={0};
        boolean[] up={false};
        String[] shown={""};
        Guest guest=start("session.log","serve");
        int exit;
        try{
            exit=guest.follow(()->{
                long now=run.device.now();
                if(end[0]==0)try{run.events.check();}
                catch(InterruptedIOException asked){
                    end[0]=now+90000;
                    guest.pace=150;
                    phase.stopping();
                    progress.stopping(now);
                    try{guest.send("stop");}catch(IOException closed){/* It is ending by itself. */}
                }
                else if(now>end[0])throw progress.timeout();
                String next=progress.status(now);
                if(!next.equals(shown[0]))run.events.progress(shown[0]=next,false);
            },line->{
                String note=progress.accept(line,run.device.now());
                if(note!=null)run.events.detail(note);
                if(progress.ready()&&!up[0]){
                    up[0]=true;
                    guest.pace=1000;
                    phase.ready();
                }
            });
        }finally{
            guest.stop(0);
            discard();
            summary=run.mode+progress.summary;
        }
        progress.finish(exit);
    }
    /** A leftover that cannot be deleted now goes at the next start, and must not hide how this one ended. */
    private void discard(){try{run.clear();}catch(IOException later){}}
}
