package io.github.russianranger.exile4android;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;

/** Turns the fixed lines of probe.sh and server_session.sh into status texts. Raw server output never passes through. */
final class ServerProgress {
    static final class Stop extends IOException {
        private Stop(String reason){super(reason);}
    }
    private static final Map<String,String> TOOLS=new LinkedHashMap<>();
    static {
        TOOLS.put("ARM64","ARM64 programs run");
        TOOLS.put("BUILDS","All three client versions known");
        TOOLS.put("MISSING_CLIENT_REJECTED","Missing client refused");
        TOOLS.put("NODE","Node tools run");
        TOOLS.put("SQLITE","Databases work");
        TOOLS.put("SERVER_OK","Server tools passed");
    }
    private static final Pattern UP=Pattern.compile("UP:(AUTH|PATCH|GATEWAY|LINK):([0-9]{1,7})");
    private static final Pattern STEP=Pattern.compile("(START|READY|SAVED):([12])(?::([0-9]{1,7}))?");
    private static final Pattern IDLE=Pattern.compile("IDLE:([0-9]{1,6}):([0-9]{1,6}):([0-9]{1,6})");
    private static final Pattern FAIL=Pattern.compile("FAIL:([A-Z]{1,8}):(EXIT|TIMEOUT|BUSY|WEB|MISSING):([0-9]{1,5})");
    private String label="Checking the server tools",failure;
    private long changed;
    private boolean tools,done;
    /** For the report and the Diagnostics page. */
    String summary="";
    ServerProgress(long now){changed=now;}

    /** Returns a note for the task history, or null when the line is not one of ours. */
    String accept(String line,long now){
        if(!line.startsWith("E4A:"))return null;
        String code=line.substring(4);
        String tool=TOOLS.get(code);
        if(tool!=null){
            if(code.equals("SERVER_OK"))tools=true;
            return set(tool,now);
        }
        Matcher m=FAIL.matcher(code);
        if(m.matches()){
            // A failed start also stops the others. The first failure is the cause.
            if(failure==null)failure=reason(m.group(1),m.group(2),m.group(3));
            return "Failed · "+code.substring(5);
        }
        if((m=UP.matcher(code)).matches())return name(m.group(1))+(m.group(1).equals("LINK")?" connected after ":" up after ")+seconds(m.group(2));
        if((m=IDLE.matcher(code)).matches()){
            String text=String.format(Locale.US,"Idle, nobody connected: servers %s, PRoot %s of one core, %s MB",
                percent(m.group(1)),percent(m.group(2)),m.group(3));
            summary+=" · "+text;
            return text;
        }
        if((m=STEP.matcher(code)).matches()){
            boolean first=m.group(2).equals("1");
            switch(m.group(1)){
                case "START":
                    if(m.group(3)!=null)return null;
                    return set(first?"Starting the servers. The first start builds the game database":"Starting the servers again",now);
                case "READY":
                    if(m.group(3)==null)return null;
                    summary+=(first?" · First start ":" · Repeat start ")+seconds(m.group(3));
                    return set(first?"Servers up. Saving and stopping":"Servers up. Measuring them at rest",now)+" · "+seconds(m.group(3));
                default:
                    if(m.group(3)==null)return null;
                    return set("Save confirmed",now)+" · "+seconds(m.group(3));
            }
        }
        if(code.equals("SERVERS_OK")){done=tools;return done?set("All server checks passed",now):null;}
        return null;
    }
    private String set(String text,long now){label=text;changed=now;return text;}
    private static String seconds(String millis){return String.format(Locale.US,"%.1f s",Long.parseLong(millis)/1000d);}
    /** From tenths of a millisecond of CPU per second. */
    private static String percent(String tenths){return String.format(Locale.US,"%.2f%%",Long.parseLong(tenths)/100d);}
    private static String name(String unit){
        switch(unit){
            case "AUTH":return "Login server";
            case "PATCH":return "Patch server";
            case "GATEWAY":return "Game server";
            case "LINK":return "Game and login servers";
            default:return "Servers";
        }
    }
    private static String reason(String unit,String kind,String code){
        switch(kind){
            case "BUSY":return "Port "+code+" is in use. Close the app that uses it, or restart the Thor.";
            case "TIMEOUT":return unit.equals("SAVE")?"Game server did not stop in time":name(unit)+" not ready within 10 minutes";
            case "WEB":return "Patch server has no web port";
            case "MISSING":return "Game server stopped without confirming its save";
            default:return name(unit)+" stopped early · exit "+code;
        }
    }
    boolean toolsPassed(){return tools;}
    String status(long now){
        if(failure!=null)return failure;
        return label+" · "+Math.max(0,(now-changed)/1000)+" s";
    }
    void finish(int exit)throws Stop {
        if(failure!=null)throw new Stop(failure);
        if(!done||exit!=0)throw new Stop("Server test ended early after \""+label+"\" · exit "+exit);
    }
    Stop timeout(){return new Stop("Server test timed out: "+label);}
}
