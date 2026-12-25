package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.CRC32;

/**
 * The list of login servers that the game reads, gateway_list.txt: a file inside Content.ggpk, or a loose one in a Steam
 * copy. LocalExile can change it too, but its library writes in several places of the archive, and for the player that
 * archive is the only copy of the game. A list that leads to this device is shorter than the original. So it goes into the
 * original's own place, in a single write that nothing else in the archive notices, and every byte can be put back.
 * LocalExile leaves a list alone that leads to it already.
 */
final class LoginList {
    private static final String NAME="gateway_list.txt",ARCHIVE="Content.ggpk",HERE="127.0.0.1:20493";
    /** The game reads both, and the one in Bundles2 counts. */
    private static final String[] LOOSE={"Bundles2/"+NAME,NAME};
    /** A file in the archive: its length, "FILE", the length of its name, a checksum, the name and then the content. */
    private static final int HEAD=44+2*(NAME.length()+1);
    /** The same for a gap: its length, "FREE" and where the next one is. */
    private static final int GAP=16;
    /** Lists have a few kilobytes. A folder has twelve bytes for each of its files. */
    private static final int LIMIT=1<<20,FOLDER=16<<20;
    private static final int MAGIC=0x45344c31;
    /** The server's address is the third field. */
    private static final Pattern ROW=Pattern.compile("(?:^|(?<=\n))([^;\r\n]*;[^;\r\n]*;)([^;\r\n]*)");

    /** The archive or the loose list, as a path in the game folder. */
    private final String file;
    /** Where the list begins in the archive. */
    private final long at;
    /** The whole file, in an archive with its head. Null if there is no such thing in that place. */
    private final byte[] data;
    private LoginList(String file,long at,byte[] data){this.file=file;this.at=at;this.data=data;}
    private boolean loose(){return !file.equals(ARCHIVE);}
    private byte[] text(){return loose()?data:Arrays.copyOfRange(data,HEAD,data.length);}

    /**
     * Leads the game's login to this device. The original is kept in the game folder before anything changes. Repeating
     * this completes whatever was cut off.
     */
    static void point(File client)throws IOException {
        LoginList now=find(client),original=original(client);
        if(original==null||!mine(client,now,original)){
            List<String> servers=servers(now);
            if(servers.isEmpty())throw new Stop("The login list of the game was not found. Its files are damaged or built in an unknown way.");
            // Prepared by LocalExile somewhere else. Nobody here knows the original.
            if(Collections.frequency(servers,HERE)==servers.size())return;
            original=now;
            original.local();
            original.keep(client);
        }
        original.write(client,original.local());
    }
    /** Puts the original back. Returns false if there is no telling what that is, or where. */
    static boolean restore(File client)throws IOException {
        LoginList now=find(client),original=original(client);
        if(original!=null&&mine(client,now,original))original.write(client,original.data);
        else{
            // A list that leads to some local server is not the game's own, and here nobody has put it there. Without any
            // list the archive is damaged, and what was kept may still be of use.
            List<String> servers=servers(now);
            if(servers.isEmpty()?original!=null:servers.stream().anyMatch(server->server.startsWith("127.0.0.1:")))return false;
        }
        Files.deleteIfExists(kept(client).toPath());
        return true;
    }
    /** Holds the original while the game has another list. */
    static File kept(File client){return new File(ClientFolder.own(client),"login-list.original");}
    /** One line for the report. */
    static String describe(File client){
        try{
            LoginList now=find(client);
            if(now==null){
                File archive=new File(client,ARCHIVE);
                if(!archive.isFile())return "none";
                try(FileChannel file=FileChannel.open(archive.toPath(),StandardOpenOption.READ)){
                    byte[] head=bytes(file,0,28);
                    return "none in an archive of "+file.size()+" bytes that begins with "+(head==null?"":ProfileStore.hash(head));
                }
            }
            List<String> servers=servers(now);
            return now.file+(now.data==null?", nothing readable":", "+now.data.length+" bytes")+" at "+now.at+", "+servers.size()+" servers, "
                +Collections.frequency(servers,HERE)+" lead here"+(original(client)==null?"":", original kept");
        }catch(IOException e){return e.getClass().getSimpleName();}
    }

    /** The place of the list and what is there now, or null if the game has no place for one. */
    private static LoginList find(File client)throws IOException {
        if(!new File(client,ARCHIVE).isFile()){
            for(String name:LOOSE){
                File list=new File(client,name);
                if(list.isFile())return new LoginList(name,0,list.length()>LIMIT?null:Files.readAllBytes(list.toPath()));
            }
            return null;
        }
        try(FileChannel archive=FileChannel.open(new File(client,ARCHIVE).toPath(),StandardOpenOption.READ)){
            byte[] head=record(archive,0,"GGPK",LIMIT);
            // Version 4, for macOS, has names in another encoding.
            if(head==null||head.length<28||little(head).getInt(8)==4)return null;
            byte[] root=record(archive,little(head).getLong(12),"PDIR",FOLDER);
            long at=entry(record(archive,entry(root,"Bundles2"),"PDIR",FOLDER),NAME);
            if(at==-1)at=entry(root,NAME);
            if(at==-1)return null;
            byte[] list=record(archive,at,"FILE",LIMIT);
            boolean named=list!=null&&list.length>=HEAD&&little(list).getInt(8)==NAME.length()+1
                &&new String(list,44,2*NAME.length(),StandardCharsets.UTF_16LE).equalsIgnoreCase(NAME);
            return new LoginList(ARCHIVE,at,named?list:null);
        }
    }
    /**
     * Whether the place of the list still belongs to us: it holds the original, our own list, a mix of both, or nothing
     * that is a list. Another program may have put its own there meanwhile, and then the bytes behind it can be in use.
     */
    private static boolean mine(File client,LoginList now,LoginList original)throws IOException {
        // A loose list is replaced as a whole. It is only missing if that was cut off.
        if(original.loose()&&!new File(client,original.file).isFile())return !new File(client,ARCHIVE).isFile();
        if(now==null||!now.file.equals(original.file)||now.at!=original.at)return false;
        if(now.data==null)return true;
        byte[] was=original.data,ours=original.local(),is=now.data;
        if(original.loose())return servers(now).isEmpty()||Arrays.equals(is,was)||Arrays.equals(is,ours);
        try(FileChannel archive=FileChannel.open(new File(client,ARCHIVE).toPath(),StandardOpenOption.READ)){is=bytes(archive,now.at,was.length);}
        if(is==null||!known(is,was,ours,0,HEAD))return false;
        // Another program can have written the very same list. But then a gap of its own, or a file, begins behind it.
        int gap=little(ours).getInt(0);
        return gap==was.length||known(is,was,ours,gap,GAP)||!Arrays.asList("FREE","FILE","PDIR").contains(new String(is,gap+4,4,StandardCharsets.US_ASCII));
    }
    /** Whether each of these bytes is the original's or ours. */
    private static boolean known(byte[] is,byte[] was,byte[] ours,int from,int length){
        for(int i=from;i<from+length;i++)if(is[i]!=was[i]&&is[i]!=ours[i])return false;
        return true;
    }

    /** Where the rows of a list lead. Empty if there is no list, or nothing in it that is a row. */
    private static List<String> servers(LoginList list){
        List<String> found=new ArrayList<>();
        if(list!=null&&list.data!=null)for(Matcher row=ROW.matcher(decode(list.text()));row.find();)found.add(row.group(2));
        return found;
    }
    private static String decode(byte[] text){
        String list=new String(text,StandardCharsets.UTF_16LE);
        return list.startsWith("\uFEFF")?list.substring(1):list;
    }
    /**
     * The same list with this device in every row, and in an archive with the same size: what it needs less becomes a gap.
     * {@link #mine} knows a list of an earlier version of this app by these bytes, so they must stay the same.
     */
    private byte[] local()throws Stop {
        Matcher row=ROW.matcher(decode(text()));
        StringBuffer list=new StringBuffer("\uFEFF");
        while(row.find())row.appendReplacement(list,Matcher.quoteReplacement(row.group(1)+HERE));
        row.appendTail(list);
        if(loose())return list.toString().getBytes(StandardCharsets.UTF_16LE);
        int left=data.length-HEAD-2*list.length();
        // Too little for a gap. It makes the first server's name longer, with spaces at its end.
        if(left>0&&left<GAP)for(int at=list.indexOf(";",list.indexOf(";")+1);left>0;left-=2)list.insert(at," ");
        if(left<0)throw new Stop("The login list of the game is built in an unknown way.");
        byte[] text=list.toString().getBytes(StandardCharsets.UTF_16LE);
        ByteBuffer out=little(data.clone());
        out.putInt(0,HEAD+text.length);
        out.position(12);out.put(checksum(text));
        out.position(HEAD);out.put(text);
        if(left>0){out.putInt(left);out.put("FREE".getBytes(StandardCharsets.US_ASCII));out.putLong(0);}
        return out.array();
    }
    private static byte[] checksum(byte[] text){
        try{return MessageDigest.getInstance("SHA-256").digest(text);}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }

    /** Puts these bytes in the place of the list, if they are not there already. Afterwards they are on the card. */
    private void write(File client,byte[] wanted)throws IOException {
        File target=new File(client,file);
        if(loose()){
            if(target.isFile()&&Arrays.equals(Files.readAllBytes(target.toPath()),wanted))return;
            File part=new File(ClientFolder.own(client),"login-list.part");
            try(FileOutputStream out=new FileOutputStream(part)){out.write(wanted);out.getFD().sync();}
            if(!part.renameTo(target))throw new IOException("Login list not replaced");
            return;
        }
        // Without the option to create it: if the card is gone, no empty archive may take its place.
        try(FileChannel archive=FileChannel.open(target.toPath(),StandardOpenOption.READ,StandardOpenOption.WRITE)){
            byte[] now=bytes(archive,at,wanted.length);
            if(now==null)throw new IOException("Archive too short");
            if(!Arrays.equals(now,wanted))for(ByteBuffer data=ByteBuffer.wrap(wanted);data.hasRemaining();)archive.write(data,at+data.position());
            archive.force(true);
        }
    }
    /** Keeps this list as the original, on the card before anything else is written there. */
    private void keep(File client)throws IOException {
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(all);
        out.writeInt(MAGIC);out.writeUTF(file);out.writeLong(at);out.writeInt(data.length);out.write(data);
        CRC32 sum=new CRC32();sum.update(all.toByteArray());
        out.writeLong(sum.getValue());
        File kept=kept(client);
        ProfileStore.mkdir(kept.getParentFile());
        try(FileOutputStream to=new FileOutputStream(kept)){to.write(all.toByteArray());to.getFD().sync();}
    }
    /** What {@link #keep} has kept, or null. One that was cut off does not count: the game still has its list then. */
    private static LoginList original(File client)throws IOException {
        File kept=kept(client);
        if(!kept.isFile()||kept.length()<32||kept.length()>2*LIMIT)return null;
        byte[] all=Files.readAllBytes(kept.toPath());
        CRC32 sum=new CRC32();sum.update(all,0,all.length-8);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(all));
        if(ByteBuffer.wrap(all).getLong(all.length-8)!=sum.getValue()||in.readInt()!=MAGIC)return null;
        String file=in.readUTF();
        long at=in.readLong();
        byte[] data=new byte[in.readInt()];
        in.readFully(data);
        return file.equals(ARCHIVE)||Arrays.asList(LOOSE).contains(file)?new LoginList(file,at,data):null;
    }

    private static ByteBuffer little(byte[] data){return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);}
    private static byte[] bytes(FileChannel file,long at,int length)throws IOException {
        if(at<0||at>file.size()-length)return null;
        ByteBuffer data=ByteBuffer.allocate(length);
        while(data.hasRemaining())if(file.read(data,at+data.position())<0)throw new EOFException();
        return data.array();
    }
    /** A whole record of this kind, or null. */
    private static byte[] record(FileChannel file,long at,String kind,int limit)throws IOException {
        byte[] head=bytes(file,at,GAP);
        if(head==null||!new String(head,4,4,StandardCharsets.US_ASCII).equals(kind))return null;
        int length=little(head).getInt(0);
        return length<GAP||length>limit?null:bytes(file,at,length);
    }
    /** Where a folder says that this name is, or -1. */
    private static long entry(byte[] folder,String name){
        if(folder==null)return -1;
        ByteBuffer in=little(folder);
        int count=in.getInt(12);
        long at=48+2L*in.getInt(8);
        if(at<48||count<0||at+12L*count>folder.length)return -1;
        for(int i=0,hash=hash(name);i<count;i++)if(in.getInt((int)at+12*i)==hash)return in.getLong((int)at+12*i+4);
        return -1;
    }
    /** MurmurHash2 of the name in lower case. Folders know their contents only by that. */
    private static int hash(String name){
        ByteBuffer in=little(name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_16LE));
        int m=0x5bd1e995,h=in.remaining();
        while(in.remaining()>=4){
            int k=in.getInt()*m;
            h=h*m^(k^k>>>24)*m;
        }
        if(in.hasRemaining())h=(h^in.getChar())*m;
        h=(h^h>>>13)*m;
        return h^h>>>15;
    }
}
