package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Follows the game server's log during a session: whether the game is connected, and how often it had to wait for a step of the world. */
final class WorldLog {
    /** A connection that has got into the world, and the end of any. One that is refused before has no line for its end. */
    private static final Pattern IN=Pattern.compile("[\\[]gateway[\\]] ([0-9.:]+) ticket 0x"),OUT=Pattern.compile("[\\[]gateway[\\]] DISCONNECT ([0-9.:]+) ");
    /** The same words that the script takes for a failed save. */
    private static final Pattern TROUBLE=Pattern.compile("not saved|still pending|checkpoint (of .* )?failed");
    private final File log;
    private long read;
    private final ByteArrayOutputStream line=new ByteArrayOutputStream();
    private final Set<String> players=new HashSet<>();
    private int slow,troubles;
    private boolean saved,failed;
    WorldLog(File log){this.log=log;}

    /** Reads what is new since the last look. */
    void look(){
        try(RandomAccessFile in=new RandomAccessFile(log,"r")){
            in.seek(read);
            byte[] data=new byte[1<<16];
            int n;
            while((n=in.read(data))>0){
                read+=n;
                for(int i=0;i<n;i++)if(data[i]=='\n'){take(new String(line.toByteArray(),StandardCharsets.UTF_8));line.reset();}
                    else if(line.size()<200)line.write(data[i]);
            }
        }catch(IOException later){/* The server has not written anything yet. */}
    }
    private void take(String text){
        Matcher m;
        if((m=IN.matcher(text)).find())players.add(m.group(1));
        else if((m=OUT.matcher(text)).find())players.remove(m.group(1));
        // The server says so itself when one step has taken 100 ms or more. Normal are 33.
        else if(text.contains("[frames] slow frame "))slow++;
        else if(text.contains("unsaved progress saved (the Gateway stopped)"))saved=true;
        else if(TROUBLE.matcher(text).find()){failed=true;troubles++;}
    }
    /** How many connections the game has at the moment. None in its menus before a character is in the world. */
    int players(){return players.size();}
    int slow(){return slow;}
    /** How often the server has said that something was not saved. It tries again by itself. */
    int troubles(){return troubles;}
    /** From here on it counts what the server says about its last save. That one makes good for any that failed before. */
    void ending(){look();saved=failed=false;}
    boolean saved(){return saved&&!failed;}
}
