package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Follows the game server's log during a session: whether the game is connected, and how often it had to wait for a step of the world. */
final class WorldLog {
    private final File log;
    private long read;
    private final ByteArrayOutputStream line=new ByteArrayOutputStream();
    private int joined,left,slow;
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
        if(text.contains("[gateway] CONNECT "))joined++;
        else if(text.contains("[gateway] DISCONNECT "))left++;
        // The server says so itself when one step has taken 100 ms or more. Normal are 33.
        else if(text.contains("[frames] slow frame "))slow++;
    }
    /** How many connections the game has at the moment. None in its menus before a character is in the world. */
    int players(){return Math.max(0,joined-left);}
    boolean played(){return joined>0;}
    int slow(){return slow;}
}
