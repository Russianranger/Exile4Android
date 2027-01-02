package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;

/**
 * What the game's process tells the rest of the app about itself, all the time and without waking anybody: a few numbers in a
 * piece of memory that both have open.
 */
final class Meter {
    private static final String NAME="meter";
    private static final int PICTURES=0,STALLS=4,FROZEN=8;
    /** A picture that stands for a second is a stall. The game also has them while it loads another area. */
    private static final long STALL=1_000_000_000L;
    private final MappedByteBuffer numbers;
    private long last;
    /** @param fresh whether a new game begins, and the numbers of the last one do not count */
    Meter(File box,boolean fresh)throws IOException {
        ProfileStore.mkdir(box);
        try(RandomAccessFile file=new RandomAccessFile(new File(box,NAME),"rw")){
            if(file.length()!=16)file.setLength(16);
            numbers=file.getChannel().map(FileChannel.MapMode.READ_WRITE,0,16);
            numbers.order(ByteOrder.nativeOrder());
        }
        if(fresh)for(int i=0;i<16;i+=4)numbers.putInt(i,0);
    }
    /** A new picture. */
    void picture(){
        long now=System.nanoTime();
        if(last>0&&now-last>=STALL&&!frozen())numbers.putInt(STALLS,stalls()+1);
        last=now;
        numbers.putInt(PICTURES,pictures()+1);
    }
    void freeze(boolean frozen){numbers.putInt(FROZEN,frozen?1:0);last=0;}
    int pictures(){return numbers.getInt(PICTURES);}
    int stalls(){return numbers.getInt(STALLS);}
    /** Whether the game stands still, because nobody can see it. */
    boolean frozen(){return numbers.getInt(FROZEN)!=0;}
}
