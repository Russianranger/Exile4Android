package io.github.russianranger.exile4android;

import java.util.*;

/** The lines are LocalExile's own, from a real setup. */
public final class SetupProgressTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static String event(String rest){return "{\"schema\":1,\"event\":"+rest.replace("+","\\u002B")+"}";}
    private static String error(int code,String kind,String message){
        return event("\"error\",\"time\":\"2026-12-25T11:57:41.1969664+00:00\",\"code\":"+code+",\"kind\":\""+kind+"\",\"message\":\""+message+"\"");
    }
    private static void stopped(String reason,int exit,String... lines)throws Exception {
        SetupProgress p=new SetupProgress(0);
        for(String line:lines)p.accept(line,0);
        try{p.finish(exit);throw new AssertionError("false pass: "+reason);}
        catch(Stop e){check(e.getMessage().contains(reason),e.getMessage());}
    }
    public static void main(String[] args)throws Exception {
        Map<String,String> f=SetupProgress.fields(event("\"info\",\"message\":\"pointing the client\\u0027s login \\\"list\\\"\\nC:\\\\x\",\"current\":-3"));
        check(f.get("message").equals("pointing the client's login \"list\"\nC:\\x")&&f.get("current").equals("-3")&&f.get("schema").equals("1"),f.toString());

        SetupProgress p=new SetupProgress(0);
        check(p.accept(event("\"value\",\"name\":\"client\",\"value\":\"Client/PathOfExile.exe is the 3.29.3c client (3.29.3.5 hotfix of 2026-11-09, build 328126)\""),0)!=null,"value");
        check(p.version.equals("3.29.3c (3.29.3.5 hotfix of 2026-11-09, build 328126)")&&p.program.equals("PathOfExile.exe"),p.version+" "+p.program);
        p.finish(0);

        p=new SetupProgress(0);
        for(String line:new String[]{"TRASC PRoot: seccomp acceleration observed","E4A:/data/user/0/secret",event("\"info\",\"message\":\"account Someone created\""),
                event("\"progress\",\"id\":\"extract-game-pack\",\"message\":\"still working (10 s)\""),event("\"step\",\"id\":\"client-copy\",\"message\":\"copying\"")})
            check(p.accept(line,0)==null,line);
        check(p.account.equals("Someone"),"new account "+p.account);
        p.accept(event("\"step\",\"time\":\"2026-12-25T11:57:38.99+00:00\",\"id\":\"extract\",\"message\":\"checking the game data ...\""),1000);
        check(p.accept(event("\"progress\",\"id\":\"extract\",\"message\":\"[2/2] game-pack (data\\\\game-files.zip missing) ...\",\"current\":1,\"total\":2"),2000).startsWith("[2/2] game-pack"),"extract");
        p.packed(60L<<20);
        check(p.status(61000).equals("Reading the game data. This can take a while · about 49% · 60 s"),p.status(61000));
        p.packed(999L<<20);
        check(p.status(61000).contains("99%"),"never done before it is done");
        check(!p.writing()&&!p.serving(),"too early");
        p.accept(event("\"step\",\"id\":\"login-list\",\"message\":\"checking the client\\u0027s login list ...\""),0);
        check(p.writing()&&!p.status(0).contains("%"),"the archive is being edited");
        p.accept(event("\"done\",\"message\":\"setup finished; start the game with LocalExile.exe\""),0);
        check(!p.writing()&&p.serving(),"servers");
        p.accept("E4A:UP:AUTH:900",0);p.accept("E4A:READY:1:30000",0);p.accept("E4A:SAVED:1:300",0);
        check(p.accept("E4A:SETUP_OK",0).equals("Game folder prepared")&&!p.serving(),"end");
        p.finish(0);

        String gone="Client/PathOfExile.exe (SHA-256 0123456789abcdef...) is another build of Path of Exile. LocalExile runs 3.29.3c (release, build 327984); other versions do not work (remove the Client folder to choose another)";
        stopped("another version of the game",3,error(3,"Client",gone));
        stopped("another version of the game",3,error(3,"Client","Client is a Steam install of another build; LocalExile runs Steam's 3.29.3c"));
        stopped("different versions",3,error(3,"Client","Client mixes two builds: Client/PathOfExileSteam.exe is 3.29.3c"));
        stopped("No game files",3,error(3,"Client","Client has neither Content.ggpk (the standalone client) nor Bundles2/_.index.bin (the Steam client)"));
        stopped("No game program",3,error(3,"Client","Client does not hold a Path of Exile 3.29.3c or 3.29.3d executable."));
        stopped("Close the game",3,error(3,"Client","could not change the client's login list; close every client and try again (exit 1; logs\\\\login-list.log):\\n"));
        stopped("could not be read",4,error(4,"Extraction","extracting game-pack failed (exit 1; logs\\\\extract-game-pack.log):\\nooz worker closed its output"));
        stopped("storage is full",3,error(3,"Client","auth-patch failed (exit 1; logs\\\\auth-patch.log):\\n[auth] No space left on device : '/opt/exile/Client/Game.patched.exe'"));
        stopped("cannot be changed",1,error(1,"Unexpected","System.IO.IOException: Read-only file system : '/opt/exile/Client/Game.exe'"));
        stopped("NameTaken",2,error(2,"Usage","[auth] exile: NameTaken"));
        stopped("stopped unexpectedly",1,error(1,"Unexpected","System.Exception: x"));
        stopped("ended early",0);                       // no version was named
        stopped("ended early",137,event("\"step\",\"id\":\"extract\",\"message\":\"x\""));
        String done=event("\"done\",\"message\":\"setup finished\"");
        stopped("Port 6112 is in use",1,done,"E4A:FAIL:PORTS:BUSY:6112");
        stopped("without confirming its save",1,done,"E4A:READY:1:9","E4A:FAIL:SAVE:MISSING:0");
        stopped("ended early",0,done,"E4A:READY:1:9","E4A:SAVED:1:9");   // the script never said it was done
        stopped("original could not be put back",1,"E4A:FAIL:LIST:EXIT:1");   // before LocalExile's setup began
        stopped("password was not accepted",1,done,"E4A:FAIL:ACCOUNT:EXIT:1");

        p=new SetupProgress(0);
        check(p.accept("E4A:ACCOUNT:Some_exile-1",0)==null&&p.account.equals("Some_exile-1"),"account "+p.account);
        p.accept("E4A:ACCOUNT:<b>",0);
        check(p.account.equals("Some_exile-1"),"not a name");

        // A game session: the same servers, other words, and another way to end.
        ServerProgress s=new ServerProgress(0,false);
        check(s.status(4000).equals("Starting the servers · 4 s"),s.status(4000));
        s.accept("E4A:CHECKSUM",0);s.accept("E4A:READY:1:12300",0);
        check(s.ready()&&s.status(99000).equals("Servers ready"),s.status(99000));
        s.stopping(100000);
        check(!s.ready()&&s.status(102000).equals("Saving and stopping · 2 s"),s.status(102000));
        s.accept("E4A:LOAD:310:21:812:1501",0);s.accept("E4A:SAVED:1:260",0);
        s.finish(0);
        check(s.saved()&&s.summary.equals(" · Ready after 12.3 s · During 25 min of play: servers 3.10%, PRoot 0.21% of one core, 812 MB · Saved in 0.3 s"),s.summary);
        s.accept("E4A:FAIL:AUTH:EXIT:134",0);
        try{s.finish(1);throw new AssertionError("crash ignored");}catch(Stop e){check(e.getMessage().equals("Login server stopped early · exit 134 · Progress saved"),e.getMessage());}
        ServerProgress early=new ServerProgress(0,false);
        try{early.finish(3);throw new AssertionError("cancel ignored");}catch(java.io.InterruptedIOException expected){}
        System.out.println("Setup and session progress passed: real event lines, redaction, reasons, the guarded step and every way to end");
    }
}
