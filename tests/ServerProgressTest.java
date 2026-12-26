package io.github.russianranger.exile4android;

public final class ServerProgressTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static void stopped(ServerProgress p,int exit,String reason){
        try{p.finish(exit);throw new AssertionError("false pass");}
        catch(Stop e){check(e.getMessage().contains(reason),e.getMessage());}
        catch(java.io.InterruptedIOException e){throw new AssertionError("cancelled");}
    }
    private static ServerProgress after(String... codes){
        ServerProgress p=new ServerProgress(0,true);
        for(String code:codes)p.accept("E4A:"+code,0);
        return p;
    }
    public static void main(String[] args)throws Exception {
        ServerProgress p=new ServerProgress(0,true);
        // Nothing but the fixed labels and bounded numbers may reach the screen or the history.
        for(String line:new String[]{"12:00:00.000 [auth] account Someone","E4A:/data/user/0/secret","E4A:UP:AUTH:secret","E4A:UP:SECRET:12",
                "E4A:FAIL:AUTH:secret:1","E4A:FAIL:AUTH:EXIT:1:secret","E4A:CORES:secret","E4A:CORES:0,","x E4A:SERVERS_OK","E4A:IDLE:1:2:3","E4A:START:3","E4A:READY:1","E4A:SAVED:2:99999999"})
            check(p.accept(line,0)==null,line);
        check(p.summary.isEmpty(),"summary");
        check(p.accept("E4A:SERVER_OK",0).equals("Server tools passed")&&p.toolsPassed(),"tools");
        check(p.accept("E4A:START:1",1000).contains("first start"),"start");
        check(p.status(4500).endsWith(" · 3 s"),p.status(4500));
        check(p.accept("E4A:UP:GATEWAY:37082",0).equals("Game server up after 37.1 s"),"up");
        p.accept("E4A:READY:1:37086",0);p.accept("E4A:SAVED:1:256",0);p.accept("E4A:START:2",0);p.accept("E4A:READY:2:18280",0);
        check(p.accept("E4A:IDLE:33:1250:697:15",0).equals("Idle, nobody connected: servers 0.33%, PRoot 12.50% of one core, 697 MB"),"idle");
        stopped(p,0,"ended early");
        check(p.accept("E4A:SERVERS_OK",0)!=null,"passed");
        p.finish(0);
        stopped(p,9,"exit 9");
        check(p.summary.equals(" · First start 37.1 s · Repeat start 18.3 s · Idle, nobody connected: servers 0.33%, PRoot 12.50% of one core, 697 MB"),p.summary);

        // A game session in cool mode, with a fight in between.
        p=new ServerProgress(0,false);
        p.accept("E4A:READY:1:9500",0);
        check(p.ready()&&p.accept("E4A:CORES:0,1,2",0).equals("Cool mode · cores 0,1,2")&&p.accept("E4A:CORES:0,1,2,3,4,5,6",0).endsWith("5,6")&&p.accept("E4A:CORES:0,1,2",0)!=null,"cores");
        p.accept("E4A:LOAD:2150:310:905:1800",0);p.accept("E4A:SAVED:1:300",0);
        p.finish(0);
        check(p.summary.equals(" · Ready after 9.5 s · Cores 0,1,2 · During 30 min of play: servers 21.50%, PRoot 3.10% of one core, 905 MB · Saved in 0.3 s"),p.summary);
        check(p.load.length==3&&p.load[0]==21.5&&p.load[1]==3.1&&p.load[2]==905,"load");
        p=new ServerProgress(0,false);
        check(p.accept("E4A:CORES:ALL",0).contains("does not allow")&&p.summary.isEmpty()&&p.load==null,"refused cores");

        stopped(after("SERVERS_OK"),0,"ended early");   // the tools never ran
        stopped(after("SERVER_OK","FAIL:PORTS:BUSY:6112"),1,"Port 6112 is in use");
        stopped(after("SERVER_OK","FAIL:AUTH:EXIT:134"),1,"Login server stopped early · exit 134");
        stopped(after("SERVER_OK","FAIL:GATEWAY:TIMEOUT:0"),1,"Game server not ready within 10 minutes");
        stopped(after("SERVER_OK","FAIL:SAVE:TIMEOUT:0","FAIL:SAVE:MISSING:137"),1,"did not stop in time");
        stopped(after("SERVER_OK","FAIL:SAVE:MISSING:0","SERVERS_OK"),0,"without confirming its save");
        System.out.println("Server progress, redaction, failure reasons and result gating passed");
    }
}
