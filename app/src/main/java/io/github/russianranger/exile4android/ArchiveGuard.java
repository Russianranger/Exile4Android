package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Content.ggpk holds nearly the whole game, and for the player it is the only copy. LocalExile changes the login list in it
 * with a few small writes. If the card comes out between them, the list cannot be read any more, and nothing here could
 * repair it. So this keeps the few bytes that the change can touch, and puts them back if the archive is damaged afterwards.
 * An archive that can be read is never changed, whatever has happened to it meanwhile.
 */
final class ArchiveGuard {
    private static final String LIST="gateway_list.txt";
    /** How the archive's folders name that file: the hash of its name. */
    private static final int LIST_HASH=0x0a05986f;
    /** Limits for an archive that is worth guarding. Beyond them this stays out of the way. */
    private static final int GAPS=50000,RECORD=4<<20;
    private static final int MAGIC=0x45344b31;

    private static byte[] bytes(RandomAccessFile file,long at,int length)throws IOException {
        if(at<0||length<0||at+length>file.length())return null;
        byte[] data=new byte[length];
        file.seek(at);file.readFully(data);
        return data;
    }
    private static ByteBuffer little(byte[] data){return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);}
    private static boolean is(byte[] record,String tag){return record!=null&&new String(record,4,4,StandardCharsets.US_ASCII).equals(tag);}
    /** A whole record of this kind, or null. */
    private static byte[] record(RandomAccessFile file,long at,String tag)throws IOException {
        byte[] head=bytes(file,at,8);
        if(!is(head,tag))return null;
        int length=little(head).getInt(0);
        return length<16||length>RECORD?null:bytes(file,at,length);
    }

    /**
     * Follows everything that a change of the login list uses: the header, the first folder, the list itself and the chain
     * of gaps. Returns these places with their bytes, or null if any of them does not fit.
     */
    private static Map<Long,byte[]> places(RandomAccessFile file)throws IOException {
        Map<Long,byte[]> found=new LinkedHashMap<>();
        byte[] head=bytes(file,0,28);
        if(!is(head,"GGPK")||little(head).getInt(0)!=28||little(head).getInt(8)!=3)return null;
        found.put(0L,head);
        long root=little(head).getLong(12),gap=little(head).getLong(20);
        byte[] folder=record(file,root,"PDIR");
        if(folder==null)return null;
        found.put(root,folder);
        boolean list=false;
        for(long at:entries(folder,0)){
            byte[] start=bytes(file,at,8);
            if(is(start,"PDIR")){
                // LocalExile would change a list in there first. No archive is known to have one.
                byte[] inner=record(file,at,"PDIR");
                if(inner==null||!entries(inner,LIST_HASH).isEmpty())return null;
                continue;
            }
            if(!is(start,"FILE")||at+little(start).getInt(0)>file.length())return null;
            byte[] name=bytes(file,at+8,36+2*LIST.length()+2);
            if(name==null||little(name).getInt(0)!=LIST.length()+1
                ||!new String(name,36,2*LIST.length(),StandardCharsets.UTF_16LE).equals(LIST))continue;
            byte[] whole=record(file,at,"FILE");
            int body=44+2*LIST.length()+2;
            // Rows of text. The last write brings the content, and before it there is whatever was there earlier.
            if(list||whole==null||whole.length<=body||!new String(whole,body,whole.length-body,StandardCharsets.UTF_16LE)
                .matches("\uFEFF?[^;\\x00-\\x1F\uFFFD]*;[^;\\x00-\\x1F\uFFFD]*;(?:[^\\x00-\\x1F\uFFFD]|\r\n|\n)*"))return null;
            found.put(at,whole);
            list=true;
        }
        while(gap!=0){
            byte[] start=bytes(file,gap,16);
            if(!is(start,"FREE")||found.size()>GAPS)return null;
            int length=little(start).getInt(0);
            if(length<16||gap+length>file.length()||found.put(gap,start)!=null)return null;
            gap=little(start).getLong(8);
        }
        return list?found:null;
    }
    /** Where the contents of a folder record are, all of them or only those with this name hash. */
    private static List<Long> entries(byte[] folder,int hash){
        ByteBuffer in=little(folder);
        long names=in.getInt(8),count=in.getInt(12),at=48+2*names;
        List<Long> found=new ArrayList<>();
        // A folder that does not add up leads nowhere, and that place then fits nothing.
        if(names<1||count<0||at+12*count>folder.length)return Collections.singletonList(-1L);
        for(int i=0;i<count;i++)if(hash==0||in.getInt((int)at+12*i)==hash)found.add(in.getLong((int)at+12*i+4));
        return found;
    }

    /** Keeps what the next change can touch. Does nothing for an archive that is not built as expected. */
    static void keep(File archive,File kept)throws IOException {
        Map<Long,byte[]> places;
        long size;
        try(RandomAccessFile file=new RandomAccessFile(archive,"r")){size=file.length();places=places(file);}
        if(places==null)return;
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(all);
        out.writeInt(MAGIC);out.writeLong(size);out.writeInt(places.size());
        for(Map.Entry<Long,byte[]> place:places.entrySet()){out.writeLong(place.getKey());out.writeInt(place.getValue().length);out.write(place.getValue());}
        CRC32 sum=new CRC32();sum.update(all.toByteArray());
        out.writeLong(sum.getValue());
        File part=new File(kept.getPath()+".part");
        try(FileOutputStream file=new FileOutputStream(part)){file.write(all.toByteArray());file.getFD().sync();}
        if(!part.renameTo(kept))throw new IOException("Archive not guarded");
    }

    /**
     * After a change that did not report its end, perhaps in an earlier run: repairs the archive if it is damaged, and
     * forgets what was kept.
     *
     * @return whether there was anything to repair
     */
    static boolean settle(File archive,File kept)throws IOException {
        if(!kept.isFile())return false;
        boolean repaired=false;
        byte[] all=Files.readAllBytes(kept.toPath());
        CRC32 sum=new CRC32();
        if(all.length>24)sum.update(all,0,all.length-8);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(all));
        if(all.length>24&&ByteBuffer.wrap(all).getLong(all.length-8)==sum.getValue()&&in.readInt()==MAGIC&&archive.isFile()){
            long size=in.readLong();
            Map<Long,byte[]> before=new LinkedHashMap<>();
            for(int left=in.readInt();left>0;left--){long at=in.readLong();byte[] data=new byte[in.readInt()];in.readFully(data);before.put(at,data);}
            try(RandomAccessFile file=new RandomAccessFile(archive,"rw")){
                Map<Long,byte[]> now=places(file);
                long grown=file.length()-size;
                boolean untouched=now!=null&&now.keySet().equals(before.keySet());
                if(untouched)for(Map.Entry<Long,byte[]> place:before.entrySet())untouched&=Arrays.equals(place.getValue(),now.get(place.getKey()));
                // An archive that has grown by more, or lost more than the list and gaps, has seen something else than our change.
                if((now==null||untouched&&grown>0)&&(grown<0?covered(before,file.length(),size):grown<=RECORD)){
                    file.setLength(size);
                    for(Map.Entry<Long,byte[]> place:before.entrySet()){file.seek(place.getKey());file.write(place.getValue());}
                    file.getFD().sync();
                    repaired=true;
                }
            }
        }
        Files.delete(kept.toPath());
        return repaired;
    }
    /** Whether the archive's end from here on was nothing but records that we have kept, or whose content means nothing. */
    private static boolean covered(Map<Long,byte[]> before,long from,long size){
        while(from<size){
            byte[] record=before.get(from);
            if(!is(record,"FILE")&&!is(record,"FREE"))return false;
            from+=little(record).getInt(0);
        }
        return from==size;
    }
}
