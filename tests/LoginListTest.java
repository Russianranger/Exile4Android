package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** The one change inside the player's only copy of the game. Whatever happens to it, nothing around the list may change. */
public final class LoginListTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static final Random RANDOM=new Random(7);
    private static final String LIST="gateway_list.txt",HERE="127.0.0.1:20493";
    private static byte[] utf16(String text){return text.getBytes(StandardCharsets.UTF_16LE);}
    private static ByteBuffer little(byte[] data){return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);}
    private static byte[] sha(byte[] data)throws Exception {return MessageDigest.getInstance("SHA-256").digest(data);}

    /** The format of the real list: an ID, a name, the login server, a server to measure the way to, and a switch. */
    private static String real(){
        StringBuilder rows=new StringBuilder("\uFEFF");
        for(String town:"Amsterdam,Auckland,California,Frankfurt,Hong Kong,London,Milan,Paris,Singapore,Sydney,São Paulo,Texas,Toronto,Washington".split(","))
            rows.append(town).append(";").append(town).append(" (X);").append(town.toLowerCase(Locale.ROOT).replace(' ','-')).append(".login.example.com:20481;speed.example.com;false\r\n");
        return rows.toString();
    }
    /** The rows as LocalExile itself would write them. Ours may only differ in spaces behind the names. */
    private static String expected(String list){
        String[] rows=list.split("\r\n",-1);
        for(int i=0;i<rows.length;i++){
            String[] fields=rows[i].split(";",-1);
            if(fields.length>=3){fields[1]=fields[1].trim();fields[2]=HERE;}
            rows[i]=String.join(";",fields);
        }
        return String.join("\r\n",rows);
    }
    private static void ours(String original,byte[] now){
        String list=new String(now,StandardCharsets.UTF_16LE);
        check(list.length()==original.length()&&expected(list).equals(expected(original)),"list "+list);
        for(String row:list.split("\r\n",-1))if(row.split(";",-1).length>=3)check(row.split(";",-1)[2].equals(HERE),"row "+row);
    }

    /** An archive in the game's format, as LibGGPK3 reads it. */
    private static final class Archive {
        final ByteArrayOutputStream out=new ByteArrayOutputStream();
        long list=-1;
        Archive(){out.writeBytes(new byte[28]);}
        long record(String kind,byte[] body){
            long at=out.size();
            ByteBuffer head=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            head.putInt(8+body.length).put(kind.getBytes(StandardCharsets.US_ASCII));
            out.writeBytes(head.array());out.writeBytes(body);
            return at;
        }
        long file(String name,byte[] content)throws Exception {
            ByteBuffer body=ByteBuffer.allocate(36+2*name.length()+2+content.length).order(ByteOrder.LITTLE_ENDIAN);
            body.putInt(name.length()+1).put(sha(content)).put(utf16(name+"\0")).put(content);
            long at=record("FILE",body.array());
            if(name.equals(LIST))list=at;
            return at;
        }
        long folder(String name,Object... inside){
            TreeMap<Long,Long> entries=new TreeMap<>();
            for(int i=0;i<inside.length;i+=2)entries.put(hash((String)inside[i])&0xffffffffL,(Long)inside[i+1]);
            ByteBuffer body=ByteBuffer.allocate(40+2*name.length()+2+12*entries.size()).order(ByteOrder.LITTLE_ENDIAN);
            body.putInt(name.length()+1).putInt(entries.size()).put(new byte[32]).put(utf16(name+"\0"));
            for(Map.Entry<Long,Long> entry:entries.entrySet())body.putInt(entry.getKey().intValue()).putLong(entry.getValue());
            return record("PDIR",body.array());
        }
        long gap(int size,long next){return record("FREE",ByteBuffer.allocate(size-8).order(ByteOrder.LITTLE_ENDIAN).putLong(next).array());}
        byte[] finish(int version,long root,long gap){
            byte[] all=out.toByteArray();
            little(all).putInt(28).put("GGPK".getBytes(StandardCharsets.US_ASCII)).putInt(version).putLong(root).putLong(gap);
            return all;
        }
        static int hash(String name){
            byte[] data=utf16(name.toLowerCase(Locale.ROOT));
            int m=0x5bd1e995,h=data.length,i=0;
            for(;i+4<=data.length;i+=4){int k=little(data).getInt(i)*m;k^=k>>>24;k*=m;h*=m;h^=k;}
            if(i<data.length){h^=little(data).getShort(i)&0xffff;h*=m;}
            h^=h>>>13;h*=m;return h^h>>>15;
        }
    }
    private static byte[] noise(int size){byte[] data=new byte[size];RANDOM.nextBytes(data);return data;}
    /** @param last the list is the last thing in the archive, and otherwise a gap and another file follow */
    static byte[] archive(byte[] list,boolean last,long[] at)throws Exception {
        Archive a=new Archive();
        long other=a.file("other.txt",noise(300+RANDOM.nextInt(500))),index=a.file("_.index.bin",noise(777));
        long bundles=a.folder("Bundles2","_.index.bin",index),root=a.folder("",LIST,(long)a.out.size()+48+2+3*12,"other.txt",other,"Bundles2",bundles);
        a.file(LIST,list);
        long gap=last?0:a.gap(200,0);
        if(!last)a.file("behind.bin",noise(400));
        at[0]=a.list;
        return a.finish(3,root,gap);
    }
    private static byte[] list(byte[] archive,long at){
        int length=little(archive).getInt((int)at);
        check(new String(archive,(int)at+4,4,StandardCharsets.US_ASCII).equals("FILE")&&little(archive).getInt((int)at+8)==LIST.length()+1,"head of the list");
        return Arrays.copyOfRange(archive,(int)at+44+2*LIST.length()+2,(int)at+length);
    }
    private static File game,archive;
    private static void set(byte[] all)throws IOException {Files.write(archive.toPath(),all);}
    private static byte[] get()throws IOException {return Files.readAllBytes(archive.toPath());}
    /** Only the checksum and the text of the list may differ. Everything that holds the archive together stays, in every state. */
    private static void around(byte[] before,byte[] after,long at,int length,String what){
        check(before.length==after.length,"the archive's size changed: "+what);
        for(int i=0;i<before.length;i++){
            boolean free=i>=at+12&&i<at+44||i>=at+44+2*LIST.length()+2&&i<at+length;
            check(free||before[i]==after[i],"byte "+i+" changed: "+what);
        }
    }
    private interface Job { void run()throws Exception; }
    private static void refused(Job job)throws Exception {
        try{job.run();throw new AssertionError("accepted");}catch(Stop expected){check(expected.getMessage().contains("login list"),expected.getMessage());}
    }

    private static void inPlace()throws Exception {
        String same="a;b;192.0.2.1:20481;c";   // An address as long as ours.
        String[] lists={real(),real().substring(1),same,"\uFEFF"+same+"\r\n\r\nno row\r\n","\uFEFFTexas (US);Texas (US);203.0.113.7:20481;Realm\r\n",
            "\uFEFFa;b;1.2.3.4:20481;c\r\na;b;some.long.host.example.com:20481;c\r\nd;e;x.example.com:20481;f"};
        for(String list:lists)for(boolean last:new boolean[]{false,true}){
            long[] at={0};
            byte[] before=archive(utf16(list),last,at);
            int length=little(before).getInt((int)at[0]);
            set(before);LoginList.point(game);
            byte[] after=get();
            around(before,after,at[0],length,list);
            ours(list,list(after,at[0]));
            check(Arrays.equals(Arrays.copyOfRange(after,(int)at[0]+12,(int)at[0]+44),sha(list(after,at[0]))),"checksum");
            check(LoginList.describe(game).contains(" lead here, original kept, checksum of the archive "),LoginList.describe(game));
            LoginList.point(game);
            check(Arrays.equals(after,get()),"changed twice");
            check(LoginList.restore(game)&&Arrays.equals(before,get())&&!LoginList.kept(game).exists(),"not the original");
            check(LoginList.restore(game)&&Arrays.equals(before,get()),"undone twice");
        }
        byte[] tight=archive(utf16("a;b;1.2.3.4:20481;c"),false,new long[1]);
        set(tight);refused(()->LoginList.point(game));
        check(Arrays.equals(tight,get())&&!LoginList.kept(game).exists(),"a refused archive was changed");
    }
    private static void cuts()throws Exception {
        long[] place={0};
        byte[] before=archive(utf16(real()),false,place);
        set(before);LoginList.point(game);
        byte[] after=get(),kept=Files.readAllBytes(LoginList.kept(game).toPath());
        int at=(int)place[0],length=little(before).getInt(at),end=at+length;
        List<byte[]> states=new ArrayList<>();
        // The app was killed: the write stopped after any number of bytes.
        for(int i=at;i<=end;i+=1+RANDOM.nextInt(40))for(byte[][] way:new byte[][][]{{before,after},{after,before}}){
            byte[] cut=way[0].clone();System.arraycopy(way[1],at,cut,at,i-at);states.add(cut);
        }
        // The power went: every block of the card may be old or new. With bad luck one holds nonsense.
        int first=at/512,blocks=(end-1)/512-first+1;
        for(int mix=0;mix<1<<blocks;mix++)for(int bad=-1;bad<blocks;bad+=mix%5==0?1:blocks+1){
            byte[] cut=before.clone();
            for(int b=0;b<blocks;b++){
                int from=Math.max(at,(first+b)*512),to=Math.min(end,(first+b+1)*512);
                byte[] source=(mix>>b&1)==0?before:after;
                if(b==bad){source=mix%2==0?new byte[before.length]:noise(before.length);}
                System.arraycopy(source,from,cut,from,to-from);
            }
            states.add(cut);
        }
        int whole=0;
        for(byte[] cut:states){
            // Unless the card has written nonsense, the archive is sound after every cut, and the list is there.
            boolean sound=Arrays.equals(Arrays.copyOfRange(cut,at,at+12),Arrays.copyOfRange(before,at,at+12))&&Arrays.equals(Arrays.copyOfRange(cut,at+44,at+78),Arrays.copyOfRange(before,at+44,at+78));
            Files.write(LoginList.kept(game).toPath(),kept);set(cut);
            if(sound){LoginList.point(game);whole++;}
            else refused(()->LoginList.point(game));
            check(Arrays.equals(get(),sound?after:cut),"not completed after a cut");
            Files.write(LoginList.kept(game).toPath(),kept);set(cut);
            check(LoginList.restore(game)==sound&&Arrays.equals(get(),sound?before:cut),"not restored after a cut");
            check(sound||Arrays.equals(kept,Files.readAllBytes(LoginList.kept(game).toPath())),"the original is lost with a damaged head");
        }
        check(whole>200&&whole<states.size(),"cuts "+whole+" of "+states.size());
        // Or it stopped while the original was being kept. The game still has its own list then.
        for(int i=0;i<=kept.length;i+=1+RANDOM.nextInt(30)){
            byte[] part=Arrays.copyOf(kept,i);
            if(i==kept.length)part[RANDOM.nextInt(i)]^=1;
            Files.write(LoginList.kept(game).toPath(),part);set(before);
            check(LoginList.restore(game)&&Arrays.equals(get(),before),"a kept list that is not whole was used");
            Files.write(LoginList.kept(game).toPath(),part);
            LoginList.point(game);
            check(Arrays.equals(get(),after)&&Arrays.equals(Files.readAllBytes(LoginList.kept(game).toPath()),kept),"cut while keeping");
        }
        Files.delete(LoginList.kept(game).toPath());
        System.out.println("  "+states.size()+" cuts");
    }

    private static void others()throws Exception {
        long[] place={0},second={0};
        byte[] before=archive(utf16(real()),false,place);
        int at=(int)place[0],length=little(before).getInt(at);
        set(before);LoginList.point(game);
        byte[] after=get(),kept=Files.readAllBytes(LoginList.kept(game).toPath());

        // The game has updated itself. Its list may be at another place now, or at the same one. It is the original from then on.
        byte[] text=utf16(real().replace("example.com","example.org")),same=before.clone();
        System.arraycopy(text,0,same,at+length-text.length,text.length);
        for(byte[] updated:new byte[][]{archive(utf16(real()+"new;new;new.login.example.com:20481\r\n"),true,second),same}){
            // Without its checksum it is no whole list, and what was kept is the better one.
            if(updated==same){
                Files.write(LoginList.kept(game).toPath(),kept);set(updated);
                check(LoginList.restore(game)&&Arrays.equals(get(),before),"a damaged list was taken for a new one");
                System.arraycopy(sha(text),0,updated,at+12,32);
            }
            Files.write(LoginList.kept(game).toPath(),kept);set(updated);
            check(LoginList.restore(game)&&Arrays.equals(get(),updated)&&!LoginList.kept(game).exists(),"an update was undone");
            Files.write(LoginList.kept(game).toPath(),kept);
            LoginList.point(game);
            check(!Arrays.equals(get(),updated)&&LoginList.restore(game)&&Arrays.equals(get(),updated),"the new original was lost");
        }

        // Or the very same list is somewhere else now. The old place belongs to another file then.
        byte[] moved=archive(utf16(real()),true,second);
        check(second[0]!=place[0],"the list is where it was");
        for(boolean undo:new boolean[]{false,true}){
            Files.write(LoginList.kept(game).toPath(),kept);set(moved);
            if(undo)LoginList.restore(game);else LoginList.point(game);
            around(moved,get(),second[0],length,"a list that has moved");
            check(Arrays.equals(moved,get())==undo&&LoginList.restore(game)&&Arrays.equals(moved,get()),"a list that has moved");
        }

        // Another program was cut off while it moved the list. What was kept is worth more than such a half one.
        byte[] torn=moved.clone();
        torn[(int)second[0]+12]^=1;
        Files.write(LoginList.kept(game).toPath(),kept);set(torn);
        check(!LoginList.restore(game)&&Arrays.equals(torn,get()),"half a list was taken for the original");
        LoginList.point(game);
        around(torn,get(),second[0],length,"half a list elsewhere");
        ours(real(),list(get(),second[0]));
        check(!LoginList.restore(game)&&Arrays.equals(kept,Files.readAllBytes(LoginList.kept(game).toPath())),"half a list replaced the original");

        // LocalExile on a computer has written a shorter list. The rest belongs to whatever the archive has put there since.
        for(String login:new String[]{HERE,"127.0.0.1:20481"}){
            byte[] shorter=utf16(expected(real()).replace(HERE,login)),foreign=before.clone();
            int used=44+2*LIST.length()+2+shorter.length;
            little(foreign).putInt(at,used);System.arraycopy(sha(shorter),0,foreign,at+12,32);System.arraycopy(shorter,0,foreign,at+used-shorter.length,shorter.length);
            little(foreign).putInt(at+used,length-used).put(at+used+4,(byte)'F').put(at+used+5,(byte)'R').put(at+used+6,(byte)'E').put(at+used+7,(byte)'E').putLong(at+used+8,0);
            for(boolean known:new boolean[]{true,false}){
                if(known)Files.write(LoginList.kept(game).toPath(),kept);else Files.deleteIfExists(LoginList.kept(game).toPath());
                set(foreign);LoginList.point(game);
                byte[] now=get();
                around(foreign,now,at,used,"a list of LocalExile on a computer");
                ours(expected(real()),list(now,at));
                check(!LoginList.restore(game)&&Arrays.equals(get(),now),"a foreign list was undone");
                check(known?Arrays.equals(kept,Files.readAllBytes(LoginList.kept(game).toPath())):!LoginList.kept(game).exists(),"a local list was taken for the original");
            }
        }
        // It has found our list half written, and has given that a checksum. The place and the size are still those of the original.
        byte[] half=after.clone();
        System.arraycopy(before,at+length/2,half,at+length/2,length-length/2);
        System.arraycopy(sha(list(half,at)),0,half,at+12,32);
        for(boolean undo:new boolean[]{false,true}){
            Files.write(LoginList.kept(game).toPath(),kept);set(half);
            if(undo)check(LoginList.restore(game),"half a list was not undone");else LoginList.point(game);
            check(Arrays.equals(get(),undo?before:after),"half a list");
        }
        // The folder still names the old place, but there is something else now.
        for(String kind:new String[]{"FREE","PDIR","FILE","none"}){
            byte[] other=after.clone();
            if(kind.equals("none"))System.arraycopy(noise(length),0,other,at,length);
            else{System.arraycopy(kind.getBytes(StandardCharsets.US_ASCII),0,other,at+4,4);other[at+44]='x';}
            Files.write(LoginList.kept(game).toPath(),kept);set(other);
            refused(()->LoginList.point(game));
            check(!LoginList.restore(game)&&Arrays.equals(get(),other)&&LoginList.kept(game).isFile(),"something else was overwritten");
        }
        Files.delete(LoginList.kept(game).toPath());

        // Prepared elsewhere: nothing to do, nothing to undo, and nothing to keep.
        set(after);LoginList.point(game);
        check(Arrays.equals(get(),after)&&!LoginList.kept(game).exists()&&!LoginList.restore(game)&&Arrays.equals(get(),after),"prepared elsewhere");

        // The list in Bundles2 counts if there are two.
        Archive two=new Archive();
        long outer=two.file(LIST,utf16(real())),inner=two.file(LIST,utf16(real())),bundles=two.folder("Bundles2",LIST,inner);
        byte[] both=two.finish(3,two.folder("",LIST,outer,"Bundles2",bundles),0);
        set(both);LoginList.point(game);
        around(both,get(),inner,length,"two lists");
        check(!Arrays.equals(both,get())&&LoginList.restore(game)&&Arrays.equals(both,get()),"two lists");

        // Nothing changes before the original is safe.
        ProfileStore.mkdir(LoginList.kept(game));
        try{LoginList.point(game);throw new AssertionError("changed without a copy of the original");}catch(IOException expected){}
        check(Arrays.equals(both,get()),"changed before the original was kept");
        Files.delete(LoginList.kept(game).toPath());

        // Damage anywhere, or an unknown format: refused or repaired, but never a byte changed around the list.
        for(int i=0;i<3000;i++){
            byte[] odd=(i%2==0?before:after).clone();
            for(int n=1+RANDOM.nextInt(3);n>0;n--){
                int where=RANDOM.nextInt(4)==0?RANDOM.nextInt(28):RANDOM.nextInt(odd.length);
                odd[where]=(byte)(RANDOM.nextBoolean()?0:RANDOM.nextInt());
            }
            boolean undo=RANDOM.nextBoolean();
            Files.write(LoginList.kept(game).toPath(),kept);set(odd);
            LoginList.describe(game);
            try{if(undo)LoginList.restore(game);else LoginList.point(game);}catch(IOException refused){}
            around(odd,get(),at,length,"damaged archive "+i);
        }
        // What was kept stays as long as the archive cannot even say where its list is.
        byte[] lost=after.clone();little(lost).putLong(12,40);
        Files.write(LoginList.kept(game).toPath(),kept);set(lost);
        check(!LoginList.restore(game)&&Arrays.equals(get(),lost)&&LoginList.kept(game).isFile(),"the original is lost with the way to it");
        set(after);
        check(LoginList.restore(game)&&Arrays.equals(get(),before),"not restored in the end");
        byte[] renamed=before.clone(),mac=before.clone();
        renamed[at+44]='h';little(mac).putInt(8,4);
        for(byte[] odd:new byte[][]{new byte[0],new byte[5000],mac,new Archive().finish(3,28,0),renamed}){
            set(odd);refused(()->LoginList.point(game));
            check(Arrays.equals(get(),odd)&&LoginList.restore(game)&&Arrays.equals(get(),odd),"an unknown archive was changed");
            check(LoginList.describe(game).startsWith(odd==renamed?"Content.ggpk, nothing readable at "+at:"none in an archive of "+odd.length),LoginList.describe(game));
        }
    }

    /** Real archives have 40 GB. */
    private static void far()throws Exception {
        Archive head=new Archive(),tail=new Archive();
        long base=9L<<30;
        tail.file("other.txt",noise(50));
        long list=base+tail.file(LIST,utf16(real())),root=base+tail.folder("",LIST,list);
        byte[] end=tail.out.toByteArray();
        try(RandomAccessFile file=new RandomAccessFile(archive,"rw")){
            file.setLength(0);file.write(head.finish(3,root,0));file.seek(base);file.write(end);
            LoginList.point(game);
            byte[] now=new byte[end.length];
            file.seek(base);file.readFully(now);
            check(file.length()==base+end.length&&!Arrays.equals(now,end),"not changed behind 9 GB");
            around(end,now,list-base,little(end).getInt((int)(list-base)),"behind 9 GB");
            check(LoginList.restore(game),"restored behind 9 GB");
            file.seek(base);file.readFully(now);
            check(Arrays.equals(now,end),"not restored behind 9 GB");
        }
    }

    /** In a Steam copy the list is a file of its own. */
    private static void loose()throws Exception {
        Files.delete(archive.toPath());
        refused(()->LoginList.point(game));
        ProfileStore.mkdir(new File(game,"Bundles2"));
        for(String name:new String[]{LIST,"Bundles2/"+LIST}){
            Path list=new File(game,name).toPath();
            byte[] before=utf16(real()),newer=utf16(real().replace(".com",".org")),shorter=utf16(expected(real()));
            Files.write(list,before);LoginList.point(game);
            byte[] after=Files.readAllBytes(list);
            ours(real(),after);
            byte[] kept=Files.readAllBytes(LoginList.kept(game).toPath());
            for(byte[] cut:new byte[][]{after,before,shorter,Arrays.copyOf(shorter,900),{},new byte[2000],null}){
                for(boolean undo:new boolean[]{false,true}){
                    Files.write(LoginList.kept(game).toPath(),kept);
                    if(cut==null)Files.delete(list);else Files.write(list,cut);
                    if(undo)check(LoginList.restore(game),"loose list not restored");else LoginList.point(game);
                    check(Arrays.equals(Files.readAllBytes(list),undo?before:after),"loose list after a cut");
                }
            }
            Files.write(LoginList.kept(game).toPath(),kept);Files.write(list,newer);
            LoginList.point(game);
            check(LoginList.restore(game)&&Arrays.equals(Files.readAllBytes(list),newer),"newer loose list lost");
            Files.write(list,after);
            check(!LoginList.restore(game)&&Arrays.equals(Files.readAllBytes(list),after),"loose list prepared elsewhere");
            check(ClientFolder.own(game).list().length==0,"leftovers "+Arrays.toString(ClientFolder.own(game).list()));
            Files.delete(list);
        }
        byte[] list=utf16(real());
        for(String name:new String[]{LIST,"Bundles2/"+LIST})Files.write(new File(game,name).toPath(),list);
        LoginList.point(game);
        check(LoginList.describe(game).startsWith("Bundles2/"+LIST+", ")&&Arrays.equals(Files.readAllBytes(new File(game,LIST).toPath()),list),"two loose lists");
    }

    public static void main(String[] args)throws Exception {
        game=Files.createTempDirectory("e4-list").toFile();archive=new File(game,"Content.ggpk");
        try{
            inPlace();cuts();others();far();loose();
            System.out.println("Login list passed: one place, every cut, other programs, damaged archives and loose lists");
        }finally{ProfileStore.remove(game);}
    }
}
