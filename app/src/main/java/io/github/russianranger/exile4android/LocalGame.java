package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;

/**
 * The player's own game. Its folder stays where it is, and the servers see it as their Client folder. Keys, accounts and
 * characters live in a permanent profile outside the runtime.
 */
final class LocalGame {
    interface Phase {
        /** The servers are up. */
        void ready();
        /**
         * Called about every second from then on.
         *
         * @param asked whether the player wants to stop
         * @return whether the servers should save and stop now
         */
        boolean over(boolean asked);
        /** The game server saves now. */
        void stopping();
    }
    private final Runner run;
    private final File profile,client;
    /** What the game server says while it runs. */
    final WorldLog world;
    /** For the report and the Diagnostics page. */
    String summary="";
    /** What the servers have cost during the last session, as {@link ServerProgress#load}, or null. */
    double[] load;
    /** The account in the profile, as soon as setup has named it. Also right when setup fails later. */
    String account="";

    LocalGame(Runner run,File profile,File client){
        this.run=run;this.profile=profile;this.client=client;
        world=new WorldLog(new File(run.work,"gateway-1.log"));
    }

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
        try{LoginList.point(client);}
        catch(Stop reason){throw reason;}
        catch(IOException e){throw new Stop("The login list of the game could not be changed. Check the memory card, then try again.");}
        finally{run.events.detail("Login list · "+LoginList.describe(client));}
        File data=new File(profile,"data");
        run.events.status("Looking for game data from an earlier installation");
        try{if(GameData.fit(data,client,found.version))run.events.detail("Game data brought back from the game folder");}
        catch(IOException e){run.events.detail("The game folder's copy of the game data cannot be read");}
        Guest guest=start("setup.log","setup",account==null?"":account);
        guest.send(password==null?"":password);
        prepare(guest,6*60*60*1000L);
        run.events.status("Keeping a copy of the game data in the game folder");
        try{GameData.keep(data,client,found.version);}
        catch(IOException e){run.events.detail("No copy of the game data · "+e.getClass().getSimpleName());}
        return found;
    }

    private SetupProgress prepare(Guest guest,long limit)throws Exception {
        SetupProgress progress=new SetupProgress(run.device.now());
        long end=run.device.now()+limit;
        String[] shown={""};
        int exit;
        try{
            exit=guest.follow(()->{
                run.events.check();run.events.look();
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

    /** Runs the servers until the session is over. To cancel means here: save and stop. */
    void serve(boolean allowFast,Phase phase)throws Exception {
        run.choose(allowFast,false);
        ServerProgress progress=new ServerProgress(run.device.now(),false);
        long[] end={0};
        boolean[] up={false},lost={false};
        String[] shown={""};
        Guest guest=start("session.log","serve");
        int exit;
        try{
            exit=guest.follow(()->{
                long now=run.device.now();
                if(end[0]==0){
                    boolean asked=false;
                    try{run.events.check();}catch(InterruptedIOException stop){asked=true;}
                    // Whatever goes wrong with the measuring, the servers must get to save.
                    boolean over=asked;
                    if(up[0])try{over=phase.over(asked);}
                    catch(RuntimeException broken){if(!lost[0])run.events.detail("Session watch · "+broken);lost[0]=true;}
                    if(over){
                        end[0]=now+90000;
                        guest.pace=150;
                        phase.stopping();
                        progress.stopping(now);
                        try{guest.send("stop");}catch(IOException closed){/* It is ending by itself. */}
                    }
                }else if(now>end[0])throw progress.timeout();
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
            load=progress.load;
        }
        progress.finish(exit);
    }
    /** A leftover that cannot be deleted now goes at the next start, and must not hide how this one ended. */
    private void discard(){try{run.clear();}catch(IOException later){}}
}
