package io.github.russianranger.exile4android;

import java.util.*;
import java.util.regex.*;

/** Turns LocalExile's own JSON lines during check and setup, and the marks of the script around them, into status texts. */
final class SetupProgress {
    /** LocalExile writes flat objects, with every character outside plain ASCII escaped. */
    private static final Pattern FIELD=Pattern.compile("\"([A-Za-z]{1,20})\":(?:\"((?:[^\"\\\\]|\\\\.)*)\"|(-?[0-9]{1,18}))");
    private static final Pattern ESCAPE=Pattern.compile("\\\\(?:u([0-9A-Fa-f]{4})|(.))");
    /** From LocalExile when it has made one, and from the script for one that was there before. */
    private static final Pattern ACCOUNT=Pattern.compile("E4A:ACCOUNT:([A-Za-z0-9_-]{1,64})"),CREATED=Pattern.compile("account ([A-Za-z0-9_-]{1,64}) created");
    private static final Pattern FOUND=Pattern.compile("(?:.*/)?([^/]+) is the ([^ ]+) client \\((.+)\\)");
    /** The pack of game files that the servers read. LocalExile's guide gives its size, which makes a usable progress bar. */
    private static final long PACK=121L<<20;
    private static final Map<String,String> STEPS=new HashMap<>();
    static {
        STEPS.put("client-check","Checking the game version");
        STEPS.put("extract","Reading the game data. This can take a while");
        STEPS.put("keys","Making the local copy of the game program");
        STEPS.put("account","Checking your account");
        STEPS.put("login-list","Pointing the login list at this device");
    }
    private final ServerProgress servers;
    private String label="Checking the game version",step="",failure;
    private long changed;
    private int percent;
    private boolean prepared,done;
    /** Such as "3.29.3c (3.29.3.5 hotfix of 2026-11-09, build 328126)". */
    String version="";
    /** The file that the version was read from. */
    String program="";
    /** The name of the account in the profile. */
    String account="";
    SetupProgress(long now){changed=now;servers=new ServerProgress(now,false);}

    static Map<String,String> fields(String line){
        Map<String,String> found=new HashMap<>();
        Matcher m=FIELD.matcher(line);
        while(m.find()){
            if(m.group(3)!=null){found.putIfAbsent(m.group(1),m.group(3));continue;}
            Matcher code=ESCAPE.matcher(m.group(2));
            StringBuffer text=new StringBuffer();
            while(code.find()){
                char ch;
                if(code.group(1)!=null)ch=(char)Integer.parseInt(code.group(1),16);
                else switch(code.group(2).charAt(0)){
                    case 'n':ch='\n';break;
                    case 'r':ch='\r';break;
                    case 't':ch='\t';break;
                    case 'b':case 'f':ch=' ';break;
                    default:ch=code.group(2).charAt(0);
                }
                code.appendReplacement(text,Matcher.quoteReplacement(String.valueOf(ch)));
            }
            found.putIfAbsent(m.group(1),code.appendTail(text).toString());
        }
        return found;
    }

    /** Returns a note for the task history, or null. */
    String accept(String line,long now){
        if(line.equals("E4A:SETUP_OK")){done=true;return set("Game folder prepared",now);}
        Matcher named=ACCOUNT.matcher(line);
        if(named.matches()){account=named.group(1);return null;}
        if(line.startsWith("E4A:"))return servers.accept(line,now);
        if(!line.startsWith("{"))return null;
        Map<String,String> f=fields(line);
        String message=f.getOrDefault("message","");
        switch(f.getOrDefault("event","")){
            case "step":
                String next=STEPS.get(f.get("id"));
                if(next==null)return null;
                step=f.get("id");percent=0;
                return set(next,now);
            case "value":
                Matcher m=FOUND.matcher(f.getOrDefault("value",""));
                if(!"client".equals(f.get("name"))||!m.matches())return null;
                program=m.group(1);version=m.group(2)+" ("+m.group(3)+")";
                return "Game version "+version;
            case "progress":
                // The two extractions name themselves. The lines in between only say that one still works.
                return "extract".equals(f.get("id"))?message:null;
            case "info":
                Matcher made=CREATED.matcher(message);
                if(made.matches())account=made.group(1);
                return null;
            case "warning":return "Warning · "+first(message);
            case "done":
                prepared=true;step="servers";
                return set("Starting the servers once. This builds the game database",now);
            case "error":
                failure=reason(f.getOrDefault("kind",""),message);
                return "Failed · "+f.getOrDefault("kind","")+" · "+first(message);
            default:return null;
        }
    }
    private String set(String text,long now){label=text;changed=now;return text;}
    private static String first(String message){
        String line=message.trim().split("\n",2)[0];
        return line.length()>300?line.substring(0,300):line;
    }
    private static String reason(String kind,String message){
        if(message.contains("No space left"))return "The storage is full. Free some space and try again.";
        if(message.contains("Read-only file system")||message.contains("is denied"))return "The game folder cannot be changed. Check the memory card, then try again.";
        switch(kind){
            case "Client":
                if(message.contains("another build"))return "This is another version of the game. The server runs 3.29.3c and 3.29.3d only.";
                if(message.contains("mixes two builds"))return "The game files and the game program in this folder are from different versions.";
                if(message.contains(" has neither "))return "No game files in this folder.";
                if(message.contains("does not hold"))return "No game program in this folder. It needs PathOfExile.exe or PathOfExileSteam.exe.";
                if(message.contains("login list"))return "The login list could not be changed. Close the game and try again.";
                return "The local copy of the game program could not be made.";
            case "Extraction":return "The game data could not be read. Files may be missing or damaged.";
            case "Usage":return first(message).replaceFirst("^\\[auth\\] [^:]*: ","");
            case "NeedsInput":return "Choose an account name and a password first.";
            case "Busy":return "The game is still running. Close it first.";
            default:return "Setup stopped unexpectedly.";
        }
    }
    /** The size of the unfinished pack. */
    void packed(long bytes){percent=(int)Math.min(99,bytes*100/PACK);}
    /** The one step that edits a file of the game. It takes a moment and must not be cut off. */
    boolean writing(){return step.equals("login-list");}
    /** The servers run, and have to save when they are stopped now. */
    boolean serving(){return prepared&&!done;}
    String status(long now){
        if(failure!=null)return failure;
        return label+(percent>0&&step.equals("extract")?" · about "+percent+"%":"")+" · "+Math.max(0,(now-changed)/1000)+" s";
    }
    void finish(int exit)throws Exception {
        if(failure!=null)throw new Stop(failure);
        if(!done&&(prepared||servers.failed()))servers.finish(exit==0?1:exit);
        if(exit!=0||version.isEmpty()&&!done)throw new Stop("Setup ended early after \""+label+"\" · exit "+exit);
    }
    Stop timeout(){return new Stop("Timed out: "+label);}
}
