package io.github.russianranger.exile4android;

import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only fixed event labels and bounded numbers can leave the private process log. */
final class WineProgress {
    static final String TEMPLATE="279cb34621b0fc86f8e085cadf025fde0b0664e990d98352a615fc0d6b87ebc1";
    static final class Stop extends IOException {
        private Stop(String reason){super(reason);}
    }
    private enum Stage {
        LAUNCH("Starting Windows tools",0),
        WINE_VERSION("Checking Wine",12),
        PREFIX_CHECK("Checking the Wine environment",0),
        PREFIX_COPY("Preparing Wine files",0),
        PREFIX_READY("Wine files ready",0),
        X_START("Opening the local display",18),
        DISPLAY("Local display ready",0),
        WINE_CMD("Starting Wine services",120),
        CMD_OK("Wine command passed",0),
        X64_START("Testing x64 translation",75),
        X64("Checking Adreno access",0),
        D3D11("Testing D3D11",120);
        final String label;
        final int limit;
        Stage(String label,int limit){this.label=label;this.limit=limit;}
    }
    private static final Pattern FAILURE=Pattern.compile(
        "FAIL:([A-Z0-9_]{1,18}):(TIMEOUT|EXIT|TEMPLATE|SOURCE|HIVES|SPACE|X_SERVER|NO_KGSL|GPU|FRAME|AUDIO|OS):(-?[0-9]{1,4})");
    private static final Pattern COPY=Pattern.compile("COPY_([1-9]0|100)");
    private final Set<String> seen=new HashSet<>();
    private Stage stage=Stage.LAUNCH;
    private long changed;
    private int pct;
    private String failure;
    private boolean done,display,command,translated,rendered,adreno;
    WineProgress(long now){changed=now;}

    // The process may write diagnostics from many libraries. Never return a raw line.
    String accept(String line,long now){
        if(!line.startsWith("E4A:")){
            String category=hint(line);
            return category!=null&&seen.add(category)?"Wine hint · "+category:null;
        }
        String code=line.substring(4);
        if(code.length()>64)return null;
        Matcher copy=COPY.matcher(code);
        if(copy.matches()&&stage==Stage.PREFIX_COPY){
            pct=Integer.parseInt(copy.group(1));
            return null;
        }
        Matcher error=FAILURE.matcher(code);
        if(error.matches()){
            Stage failed;
            try{failed=Stage.valueOf(error.group(1));}catch(IllegalArgumentException bad){return null;}
            int rc=Integer.parseInt(error.group(3));
            String why=error.group(2);
            failure=switch(why){
                case "TIMEOUT" -> failed.label+" timed out after "+failed.limit+" s";
                case "NO_KGSL" -> "Wine and x64 passed. Adreno device unavailable.";
                case "GPU" -> "D3D11 ran but no Adreno adapter was detected.";
                case "HIVES" -> "Wine registry verification failed";
                case "SPACE" -> "Free 2.5 GB internally for the Wine test";
                case "TEMPLATE" -> "Wine template failed verification";
                case "SOURCE" -> "Installed Wine files failed verification. Reimport the Windows ZIP.";
                case "X_SERVER" -> "Could not connect to the local display";
                case "FRAME" -> "D3D11 frame verification failed";
                case "AUDIO" -> "Audio sample missing or incomplete";
                case "OS" -> failed.label+" · system error "+rc;
                default -> failed.label+" · command exit "+rc;
            };
            return "Failed · "+failed.name()+" · "+why+" · "+rc;
        }
        switch(code){
            case "REUSE":return "Reusing verified Wine environment";
            case "PREFIX_SAVED":return "Wine environment saved";
            case "CLEANUP_WARNING":return "Wine shutdown incomplete";
            case "PAD":return "Controller input received";
            case "ADRENO":adreno=rendered;return "Adreno detected";
            case "WINDOWS_OK":done=adreno;return done?"Windows checks complete":null;
            default:break;
        }
        Stage next;
        try{next=Stage.valueOf(code);}catch(IllegalArgumentException unknown){return null;}
        if(next==Stage.DISPLAY)display=true;
        if(next==Stage.CMD_OK)command=display;
        if(next==Stage.X64)translated=command;
        if(next==Stage.D3D11)rendered=translated;
        changed=now;stage=next;
        return next.name()+" · "+next.label;
    }

    static String hint(String line){
        String lower=line.toLowerCase(Locale.ROOT);
        if(lower.contains("could not load kernel32")||lower.contains("c0000135")||lower.contains("err:module:import_dll"))return "Windows dependency missing";
        if(lower.contains("bad exe format")||lower.contains("c000007b"))return "Executable format";
        if(lower.contains("cannot open display")||lower.contains("nodrv_creatwindow"))return "X display";
        if(lower.contains("failed to map segment")||lower.contains("mprotect failed"))return "Memory mapping";
        if(lower.contains("permission denied")||lower.contains("operation not permitted"))return "Permission";
        if(lower.contains("address already in use"))return "Socket busy";
        if(lower.contains("name too long")||lower.contains("path too long"))return "Path length";
        if(lower.contains("no space left"))return "Storage full";
        if(lower.contains("wine: could not")||lower.contains("wineserver:"))return "Wine startup";
        if(lower.contains("err:")&&lower.contains("timeout"))return "Internal Wine timeout";
        if(lower.contains("segmentation fault"))return "Process fault";
        return null;
    }

    boolean frames(){return stage==Stage.D3D11&&failure==null&&!done;}
    String status(long now){
        if(failure!=null)return failure;
        if(done)return "Finishing Windows test";
        return stage.label+(stage==Stage.PREFIX_COPY?" "+pct+"%":"")+" · "+
               Math.max(0,(now-changed)/1000)+(stage.limit>0?" / "+stage.limit:"")+" s";
    }
    Stop timeout(){return new Stop(stage.label+" · Windows test timed out");}
    void finish(int rc)throws Stop{
        if(failure!=null)throw new Stop(failure);
        if(!done||rc!=0)throw new Stop(stage.label+" · probe exit "+rc);
    }
}
