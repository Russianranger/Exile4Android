package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.CRC32;

/**
 * The table of contents of a ZIP file on the player's storage. Java's own class refuses a whole file as soon as Windows has
 * packed it as Deflate64, and does not tell what is wrong with one.
 */
final class Zip implements Closeable {
    static final int STORED=0,DEFLATE=8,DEFLATE64=9;

    static final class Entry {
        /** With slashes, as in the file. Those of a folder end with one. */
        final String name;
        final long size,packed;
        final int crc,method;
        final boolean locked;
        /** Where it is in the ZIP. No other file has the same place. */
        final long header;
        Entry(String name,long size,long packed,int crc,int method,boolean locked,long header){
            this.name=name;this.size=size;this.packed=packed;this.crc=crc;this.method=method;this.locked=locked;this.header=header;
        }
        boolean folder(){return name.endsWith("/");}
    }
    private static final int END=0x06054b50,END64=0x06064b50,LOCATOR=0x07064b50,ENTRY=0x02014b50,HEADER=0x04034b50;
    /** A game of 60000 files needs 8 MB. */
    private static final long MOST=64L<<20;

    private final RandomAccessFile file;
    final long length;
    final List<Entry> entries=new ArrayList<>();
    /** Tells this file from any other: its size and a checksum of its table of contents. */
    final String mark;

    Zip(File path)throws IOException {
        file=new RandomAccessFile(path,"r");
        try{
            length=file.length();
            mark=read();
        }catch(IOException|RuntimeException e){
            file.close();
            // Numbers in the table that lead nowhere.
            throw e instanceof IOException?(IOException)e:new Stop(DAMAGED);
        }
    }
    @Override public void close()throws IOException {file.close();}

    private static final String DAMAGED="The table of contents of this ZIP is damaged. Copy or download the ZIP again.";

    private ByteBuffer bytes(long from,int count)throws IOException {
        if(from<0||from+count>length)throw new Stop(DAMAGED);
        byte[] all=new byte[count];
        file.seek(from);
        file.readFully(all);
        return ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
    }
    private String read()throws IOException {
        // The table is found from the end. Behind it there may only be a comment of up to 65535 bytes.
        ByteBuffer tail=bytes(Math.max(0,length-65557),(int)Math.min(length,65557));
        long start=length-tail.capacity();
        for(int at=tail.capacity()-22;at>=0;at--)
            if(tail.getInt(at)==END&&at+22+(tail.getShort(at+20)&0xffff)<=tail.capacity())return table(start+at,tail,at);
        throw new Stop(what(length<8?0:bytes(0,8).getLong(0)));
    }
    /** What a file is that has no table of contents. */
    private String what(long first){
        if((first&0xffffffffffffL)==0x1c27afbc7a37L)return "This is a 7z archive. The app can only unpack ZIP files. Unpack it with a file manager, and then choose the folder.";
        if((first&0xffffffffffffL)==0x071a21726152L)return "This is a RAR archive. The app can only unpack ZIP files. Unpack it with a file manager, and then choose the folder.";
        if((int)first==HEADER||(int)first==0x08074b50)return "The end of this ZIP is missing, and with it its table of contents. Either it is only one part of several, or it is not complete. Copy or download it again.";
        return "This is not a ZIP file.";
    }
    private String table(long end,ByteBuffer tail,int at)throws IOException {
        long count=tail.getShort(at+10)&0xffff,size=tail.getInt(at+12)&0xffffffffL,offset=tail.getInt(at+16)&0xffffffffL;
        int disk=tail.getShort(at+4)&0xffff;
        long behind=end;
        if(end>=20){
            ByteBuffer locator=bytes(end-20,20);
            if(locator.getInt(0)==LOCATOR){
                // Something may have been put before the archive. Then its own numbers are too small.
                long place=locator.getLong(8);
                if(place<0||place>end-76||bytes(place,4).getInt(0)!=END64)place=end-76;
                ByteBuffer large=bytes(place,56);
                if(large.getInt(0)!=END64)throw new Stop(DAMAGED);
                disk=large.getInt(16);count=large.getLong(32);size=large.getLong(40);offset=large.getLong(48);
                behind=place;
            }
        }
        if(disk!=0&&disk!=0xffff)throw new Stop("This ZIP is only the last part of several. Put the parts together first, with the program that has made them.");
        if(size<0||size>MOST||count<0||count>size/46)throw new Stop(DAMAGED);
        if(count==0)throw new Stop("This ZIP is empty.");
        long moved=0;
        if(offset<0||offset+size>length||bytes(offset,4).getInt(0)!=ENTRY)moved=behind-size-offset;
        ByteBuffer all=bytes(offset+moved,(int)size);
        CRC32 sum=new CRC32();
        sum.update(all.array());
        for(int next=0;count>0;count--)next=entry(all,next,moved);
        return length+" "+String.format(Locale.US,"%08x",(int)sum.getValue());
    }
    /** Returns where the next one begins. */
    private int entry(ByteBuffer all,int at,long moved)throws IOException {
        if(all.getInt(at)!=ENTRY)throw new Stop(DAMAGED);
        int flags=all.getShort(at+8),method=all.getShort(at+10)&0xffff,crc=all.getInt(at+16);
        long packed=all.getInt(at+20)&0xffffffffL,size=all.getInt(at+24)&0xffffffffL,header=all.getInt(at+42)&0xffffffffL;
        int name=all.getShort(at+28)&0xffff,extra=all.getShort(at+30)&0xffff,comment=all.getShort(at+32)&0xffff;
        int from=at+46+name,end=from+extra;
        if(end+comment>all.capacity())throw new Stop(DAMAGED);
        while(from+4<=end){
            int id=all.getShort(from)&0xffff,next=from+4+(all.getShort(from+2)&0xffff);
            if(next>end)break;
            if(id==1){
                // Only the numbers that did not fit into the entry are here, in this order.
                int k=from+4;
                if(size==0xffffffffL&&k+8<=next){size=all.getLong(k);k+=8;}
                if(packed==0xffffffffL&&k+8<=next){packed=all.getLong(k);k+=8;}
                if(header==0xffffffffL&&k+8<=next)header=all.getLong(k);
            }
            from=next;
        }
        header+=moved;
        if(size<0||packed<0||header<0||header+30+packed>length||method==STORED&&size!=packed&&(flags&1)==0)throw new Stop(DAMAGED);
        entries.add(new Entry(name(all.array(),at+46,name),size,packed,crc,method,(flags&1)!=0,header));
        return end+comment;
    }
    /** Old Windows programs write backslashes. */
    private static String name(byte[] all,int from,int count){
        String name;
        try{name=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(all,from,count)).toString();}
        // From before there was a rule. The names of the game's files are the same in every alphabet.
        catch(CharacterCodingException old){name=new String(all,from,count,StandardCharsets.ISO_8859_1);}
        return name.replace('\\','/');
    }

    /** Where the data of a file begins. */
    long start(Entry entry)throws IOException {
        ByteBuffer header=bytes(entry.header,30);
        if(header.getInt(0)!=HEADER)throw new Stop(DAMAGED);
        long from=entry.header+30+(header.getShort(26)&0xffff)+(header.getShort(28)&0xffff);
        if(from+entry.packed>length)throw new Stop(DAMAGED);
        return from;
    }
    /** The data of a file as it is in the ZIP, from this byte of it on. */
    Inflate.Source source(Entry entry,long from)throws IOException {
        long start=start(entry),end=start+entry.packed;
        long[] at={start+from};
        return (into,where,count)->{
            if(at[0]>=end)return -1;
            file.seek(at[0]);
            int got=file.read(into,where,(int)Math.min(count,end-at[0]));
            if(got<=0)throw new EOFException("The ZIP has become shorter");
            at[0]+=got;
            return got;
        };
    }
    /** What unpacks this kind of data, for the player. */
    static String kind(int method){
        switch(method){
            case 1:case 2:case 3:case 4:case 5:case 6:return "an old method";
            case 12:return "BZip2";
            case 14:return "LZMA";
            case 93:case 20:return "Zstandard";
            case 95:return "XZ";
            case 98:return "PPMd";
            case 99:return "a password";
            default:return "method "+method;
        }
    }
}
