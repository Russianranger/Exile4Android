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
                "E4A:FAIL:AUTH:secret:1","E4A:FAIL:AUTH:EXIT:1:secret","x E4A:SERVERS_OK","E4A:IDLE:1:2:3","E4A:START:3","E4A:READY:1","E4A:SAVED:2:99999999"})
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

        stopped(after("SERVERS_OK"),0,"ended early");   // the tools never ran
        stopped(after("SERVER_OK","FAIL:PORTS:BUSY:6112"),1,"Port 6112 is in use");
        stopped(after("SERVER_OK","FAIL:AUTH:EXIT:134"),1,"Login server stopped early · exit 134");
        stopped(after("SERVER_OK","FAIL:GATEWAY:TIMEOUT:0"),1,"Game server not ready within 10 minutes");
        stopped(after("SERVER_OK","FAIL:SAVE:TIMEOUT:0","FAIL:SAVE:MISSING:137"),1,"did not stop in time");
        stopped(after("SERVER_OK","FAIL:SAVE:MISSING:0","SERVERS_OK"),0,"without confirming its save");
        System.out.println("Server progress, redaction, failure reasons and result gating passed");
    }
}
