package io.github.russianranger.exile4android;

import java.io.InterruptedIOException;
import java.util.*;
import java.util.regex.*;

/** Turns the fixed lines of probe.sh and server_session.sh into status texts. Raw server output never passes through. */
final class ServerProgress {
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
    private static final Pattern COST=Pattern.compile("(IDLE|LOAD):([0-9]{1,6}):([0-9]{1,6}):([0-9]{1,6}):([0-9]{1,7})");
    private static final Pattern FAIL=Pattern.compile("FAIL:([A-Z]{1,8}):(EXIT|TIMEOUT|BUSY|WEB|MISSING):([0-9]{1,5})");
    private String label,failure;
    private long changed;
    private final boolean test;
    private boolean tools,done,ready,saved;
    /** For the report and the Diagnostics page. */
    String summary="";
    /** What a game session has cost: percent of one core for the servers and for PRoot, megabytes. Or null. */
    double[] load;
    /** @param test the two starts of a test, or else the one start of a game session */
    ServerProgress(long now,boolean test){
        changed=now;this.test=test;
        label=test?"Checking the server tools":"Starting the servers";
    }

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
        if((m=COST.matcher(code)).matches()){
            String text=String.format(Locale.US,"%s: servers %s, PRoot %s of one core, %s MB",
                m.group(1).equals("IDLE")?"Idle, nobody connected":"During "+(Integer.parseInt(m.group(5))+30)/60+" min of play",
                percent(m.group(2)),percent(m.group(3)),m.group(4));
            summary+=" · "+text;
            if(m.group(1).equals("LOAD"))load=new double[]{Long.parseLong(m.group(2))/100d,Long.parseLong(m.group(3))/100d,Integer.parseInt(m.group(4))};
            return text;
        }
        if(code.equals("CHECKSUM"))return "Checksum of the game archive not refreshed";
        if(code.equals("CORES:ALL"))return "Cool mode · Android does not allow the small cores alone";
        if(code.matches("CORES:[0-9]+(,[0-9]+)*")){
            // During play the servers can change between two sets of cores. The first one is worth a mention.
            if(!summary.contains(" · Cores "))summary+=" · Cores "+code.substring(6);
            return "Cool mode · cores "+code.substring(6);
        }
        if((m=STEP.matcher(code)).matches()&&!test){
            if(m.group(3)==null)return null;
            ready=m.group(1).equals("READY");saved=m.group(1).equals("SAVED");
            summary+=(ready?" · Ready after ":" · Saved in ")+seconds(m.group(3));
            return set(ready?"Servers ready":"Progress saved",now)+" · "+seconds(m.group(3));
        }
        if(m.matches()){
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
            case "MISSING":return unit.equals("CLIENT")?"The prepared copy of the game program is missing. Prepare the folder again."
                :"Game server stopped without confirming its save";
            default:
                if(unit.equals("CARD"))return "The game folder did not take everything. Check the memory card, then try again";
                if(unit.equals("ACCOUNT"))return "The new password was not accepted";
                return name(unit)+" stopped early · exit "+code;
        }
    }
    boolean toolsPassed(){return tools;}
    boolean failed(){return failure!=null;}
    /** The servers of a game session are up, and nobody has stopped them yet. */
    boolean ready(){return ready;}
    /** The game server confirmed its last save. */
    boolean saved(){return saved;}
    void stopping(long now){ready=false;set("Saving and stopping",now);}
    /** Whether the script has said anything since then. At first that is what the session has cost. */
    boolean answered(){return load!=null||saved||failure!=null;}
    /** The game server has saved without the script. That may still have called its end a failure. */
    void direct(){saved=true;failure=null;summary+=" · Saved directly";}
    String status(long now){
        if(failure!=null)return failure;
        return ready?label:label+" · "+Math.max(0,(now-changed)/1000)+" s";
    }
    void finish(int exit)throws Stop,InterruptedIOException {
        if(failure!=null)throw new Stop(failure+(saved?" · Progress saved":""));
        if(!test&&exit==3)throw new InterruptedIOException();
        if(!(test?done:saved)||exit!=0)throw new Stop((test?"Server test":"Session")+" ended early after \""+label+"\" · exit "+exit);
    }
    Stop timeout(){return new Stop((test?"Server test timed out: ":"Timed out: ")+label);}
}
