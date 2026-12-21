package io.github.russianranger.exile4android;

public final class WineProgressTest {
    private static void check(boolean ok){
        if(!ok)throw new AssertionError();
    }
    private static void stopped(WineProgress p,int rc,String reason){
        try{
            p.finish(rc);
            throw new AssertionError("false pass");
        }catch(WineProgress.Stop e){check(e.getMessage().contains(reason));}
    }
    public static void main(String[] args)throws Exception{
        WineProgress p=new WineProgress(0);
        check(p.accept("E4A:/data/user/secret",0)==null);
        check(p.accept("E4A:FAIL:WINE_CMD:private:42",0)==null);
        check(p.accept("E4A:FAIL:SECRET:EXIT:42",0)==null);
        check(p.accept("untrusted E4A:WINDOWS_OK",0)==null);
        String hint=p.accept("123:err:module:import_dll Library private.dll failed",0);
        check(hint.equals("Wine hint · Windows dependency missing"));
        check(p.accept("missing c0000135",5)==null);
        p.accept("E4A:PREFIX_COPY",10);
        p.accept("E4A:COPY_60",20);
        check(p.status(7015).equals("Preparing Wine files 60% · 7 s"));
        p.accept("E4A:DISPLAY",7500);
        check(!p.frames());
        stopped(p,124,"Local display ready");
        p.accept("E4A:WINE_CMD",8000);
        check(p.status(18500).equals("Starting Wine services · 10 / 120 s"));
        p.accept("E4A:FAIL:WINE_CMD:TIMEOUT:124",128000);
        stopped(p,124,"Starting Wine services timed out after 120 s");
        check(!p.frames());

        WineProgress missing=new WineProgress(0);
        missing.accept("E4A:D3D11",0);
        missing.accept("E4A:ADRENO",0);
        missing.accept("E4A:WINDOWS_OK",0);
        stopped(missing,0,"probe exit");
        WineProgress gpu=new WineProgress(0);
        gpu.accept("E4A:FAIL:X64:NO_KGSL:11",0);
        stopped(gpu,11,"Adreno device unavailable");
        WineProgress ok=new WineProgress(0);
        for(String marker:new String[]{"DISPLAY","WINE_CMD","CMD_OK","X64_START","X64","D3D11"})
            ok.accept("E4A:"+marker,100);
        check(ok.frames());
        ok.accept("E4A:ADRENO",200);
        ok.accept("E4A:PREFIX_SAVED",210);
        ok.accept("E4A:WINDOWS_OK",220);
        check(!ok.frames());
        ok.finish(0);
        stopped(ok,9,"exit 9");
        System.out.println("Wine progress, timeouts, redaction and result gating passed");
    }
}
