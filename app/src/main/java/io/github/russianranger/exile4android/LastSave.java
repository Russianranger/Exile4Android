package io.github.russianranger.exile4android;

import java.io.File;

/**
 * The lid is closed. Winlator has frozen the game, and after this nothing keeps the device awake any more. The game server
 * saves every 15 seconds and says nothing about it, but every save writes into the database of the characters. So this looks
 * for that, and only then the device may sleep.
 */
final class LastSave {
    private static final long EVERY=15000;
    /** One save writes several times. After so long without another it is through. */
    private static final long CALM=2000;
    /** Two saves without a change: there was nothing new since the last one before the lid was closed. */
    private static final long NOTHING=2*EVERY+4000;
    /** A save that has failed is tried again with the next one. But the device has to sleep at some time. */
    static final long MOST=90000;
    private final File[] files;
    private long closed=-1,written=-1;
    private String before;
    private int known;
    private boolean trouble;
    private int times,saved;

    /** @param data the profile's data folder */
    LastSave(File data){files=new File[]{new File(data,"characters.db-wal"),new File(data,"characters.db")};}
    private String stamp(){
        StringBuilder all=new StringBuilder();
        for(File file:files)all.append(file.length()).append(' ').append(file.lastModified()).append(' ');
        return all.toString();
    }
    /** The lid has just been closed. Can come from another thread than the looks. */
    synchronized void begin(long now){closed=now;written=known=-1;trouble=false;before=stamp();}
    /** Whether the device has to stay awake for this. */
    synchronized boolean waiting(){return closed>=0;}
    /**
     * Called about every second.
     *
     * @param failed how many times the game server has said so far that something was not saved
     * @return how it came out, or null while there is nothing to say
     */
    synchronized String look(long now,int failed){
        if(closed<0)return null;
        String stamp=stamp();
        if(known<0)known=failed;
        // It is tried again with the next one. What was written up to here can be a part of the one that has failed.
        else if(failed>known){known=failed;trouble=true;before=stamp;written=-1;}
        if(!stamp.equals(before)){before=stamp;written=now;}
        String end=null;
        if(written>=0){if(now-written>=CALM)end="saved after "+(written-closed+500)/1000+" s";}
        else if(!trouble&&now-closed>=NOTHING)end="nothing new to save";
        if(end!=null)saved++;
        else if(now-closed>=MOST)end="no save within "+MOST/1000+" s";
        else return null;
        closed=-1;times++;
        return end;
    }
    /** For the report, or empty. */
    synchronized String summary(){return times==0?"":"lid closed "+times+"×, "+(saved==times?"saved each time":"saved "+saved+"×");}
}
