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
 * archive is the only copy of the game. This writes only where the archive already has the list, and always exactly as many
 * bytes as are there. So nothing else in the archive has to change, and even a write that is cut off leaves it readable.
 * LocalExile leaves a list alone that leads to it already.
 */
final class LoginList {
    private static final String NAME="gateway_list.txt",ARCHIVE="Content.ggpk",HERE="127.0.0.1:20493";
    /** The game reads both, and the one in Bundles2 counts. */
    private static final String[] LOOSE={"Bundles2/"+NAME,NAME};
    /** A file in the archive: its length, "FILE", the length of its name, the checksum of its content, its name, its content. */
    private static final int HEAD=44+2*(NAME.length()+1),SUM=12;
    /** Lists have a few kilobytes. A folder has twelve bytes for each of its files. */
    private static final int LIMIT=1<<20,FOLDER=16<<20;
    private static final int MAGIC=0x45344c31;
    /** A row begins with an ID, a name and the server's address. */
    private static final Pattern ROW=Pattern.compile("(?:^|(?<=\n))([^;\r\n]*;[^;\r\n]*);([^;\r\n]*)");

    /** The archive or the loose list, as a path in the game folder. */
    private final String file;
    /** Where the list begins in the archive. */
    private final long at;
    /** The whole file, in an archive with its head. Null if there is no such thing in that place. */
    private final byte[] data;
    private LoginList(String file,long at,byte[] data){this.file=file;this.at=at;this.data=data;}
    private boolean loose(){return !file.equals(ARCHIVE);}
    private int head(){return loose()?0:HEAD;}
    private byte[] text(){return Arrays.copyOfRange(data,head(),data.length);}

    /**
     * Leads the game's login to this device. The original is kept in the game folder before anything changes. Repeating
     * this completes whatever was cut off.
     */
    static void point(File client)throws IOException {
        LoginList now=find(client),kept=original(client),original=kept;
        if(kept==null||!kept.fits(client,now)||official(now)&&!Arrays.equals(now.data,kept.data)){
            List<String> servers=servers(now);
            if(servers.isEmpty())throw new Stop("The login list of the game was not found. Its files are damaged or built in an unknown way.");
            // Prepared by LocalExile somewhere else. Nobody here knows the original.
            if(Collections.frequency(servers,HERE)==servers.size())return;
            original=now;
            original.local();
            // An update brings a new original. A list for another local server, or a damaged one, is worth less than what
            // was kept before.
            if(official(now)||kept==null&&!local(servers))original.keep(client);
        }
        original.write(client,original.local());
    }
    /** Puts the original back. Returns false if the list that is there now is not the one that this has put there. */
    static boolean restore(File client)throws IOException {
        LoginList now=find(client),kept=original(client);
        // The game can have its own list again already, or a newer one.
        if(!official(now)){
            if(kept==null?local(servers(now)):!kept.fits(client,now))return false;
            if(kept!=null)kept.write(client,kept.data);
        }
        Files.deleteIfExists(kept(client).toPath());
        return true;
    }
    /** Holds the original while the game has another list. */
    static File kept(File client){return new File(ClientFolder.own(client),"login-list.original");}
    /** Whether every row of the list leads to this device. With another list the game would talk to the servers of its maker. */
    static boolean here(File client)throws IOException {
        List<String> servers=servers(find(client));
        return !servers.isEmpty()&&Collections.frequency(servers,HERE)==servers.size();
    }
    /**
     * The checksum that an archive keeps for everything in it. The patch server has to tell the game the same one, or the game
     * begins to update itself. Empty if it cannot be read, and null for a game in many files, which has none.
     */
    static String root(File client)throws IOException {
        if(!new File(client,ARCHIVE).isFile())return null;
        try(FileChannel archive=FileChannel.open(new File(client,ARCHIVE).toPath(),StandardOpenOption.READ)){
            byte[] head=record(archive,0,"GGPK",LIMIT),root=head==null||head.length<28?null:record(archive,little(head).getLong(12),"PDIR",FOLDER);
            return root==null||root.length<48?"":ProfileStore.hash(Arrays.copyOfRange(root,16,48));
        }
    }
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
            String root=root(client);
            return now.file+(now.data==null?", nothing readable":", "+now.data.length+" bytes")+" at "+now.at+", "+servers.size()+" servers, "
                +Collections.frequency(servers,HERE)+" lead here"+(original(client)==null?"":", original kept")
                // In the report of a setup and in a later one this tells whether the game changes it.
                +(root==null?"":root.isEmpty()?", archive without a checksum":", checksum of the archive "+root.substring(0,8));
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
    /** Whether this has exactly the size of the list that is there now. A loose list is replaced as a whole. */
    private boolean fits(File client,LoginList now){
        if(loose())return !new File(client,ARCHIVE).isFile()&&(!new File(client,file).isFile()||now.file.equals(file));
        return now!=null&&now.file.equals(file)&&now.at==at&&now.data!=null&&now.data.length==data.length;
    }
    /** Whether this is a list that the game itself has brought: whole, and none of its rows leads to a local server. */
    private static boolean official(LoginList list){
        List<String> servers=servers(list);
        return !servers.isEmpty()&&!local(servers)&&(list.loose()||Arrays.equals(Arrays.copyOfRange(list.data,SUM,SUM+32),checksum(list.text())));
    }

    /** Where the rows of a list lead. Empty if there is no list, or nothing in it that is a row. */
    private static List<String> servers(LoginList list){
        List<String> found=new ArrayList<>();
        if(list!=null&&list.data!=null)for(Matcher row=ROW.matcher(new String(list.text(),StandardCharsets.UTF_16LE));row.find();)found.add(row.group(2));
        return found;
    }
    /** Whether LocalExile has had its hands on a list. */
    private static boolean local(List<String> servers){return servers.stream().anyMatch(server->server.startsWith("127.0.0.1:"));}
    /** The same list with this device in every row. Spaces behind the names, which nobody sees, keep it as long as it was. */
    private byte[] local()throws Stop {
        int spare=0;
        for(String server:servers(this))spare+=server.length()-HERE.length();
        Matcher row=ROW.matcher(new String(text(),StandardCharsets.UTF_16LE));
        StringBuffer list=new StringBuffer();
        while(row.find()){
            StringBuilder name=new StringBuilder(row.group(1));
            for(int left=row.group(2).length()-HERE.length();left>0&&spare>0;left--,spare--)name.append(' ');
            row.appendReplacement(list,Matcher.quoteReplacement(name+";"+HERE));
        }
        byte[] text=row.appendTail(list).toString().getBytes(StandardCharsets.UTF_16LE),all=data.clone();
        if(text.length!=data.length-head())throw new Stop("The login list of the game is built in an unknown way.");
        System.arraycopy(text,0,all,head(),text.length);
        if(!loose())System.arraycopy(checksum(text),0,all,SUM,32);
        return all;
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
            // The last look before the only write into the archive: there is a list, and it has this very size.
            if(now==null)throw new IOException("Archive too short");
            for(int i=0;i<HEAD;i++)if((i<SUM||i>=SUM+32)&&now[i]!=wanted[i])throw new IOException("Not the list");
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
        byte[] head=bytes(file,at,16);
        if(head==null||!new String(head,4,4,StandardCharsets.US_ASCII).equals(kind))return null;
        int length=little(head).getInt(0);
        return length<16||length>limit?null:bytes(file,at,length);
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
