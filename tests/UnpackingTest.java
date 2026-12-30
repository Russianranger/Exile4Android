package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Unpacks a small stand-in for the game from ZIP files of every kind, made by 7-Zip and by hand: whole, cut off at every
 * step, after a power cut and damaged. Needs 7-Zip and strace.
 */
public final class UnpackingTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private interface Job { void run()throws Exception; }
    private static void refused(String reason,Job job)throws Exception {
        try{job.run();}catch(Stop e){check(e.getMessage().contains(reason),"expected \""+reason+"\", but it says: "+e.getMessage());return;}
        throw new AssertionError("accepted: "+reason);
    }
    private static final Random random=new Random(5);

    /** What the game is made of. Its data hardly gets smaller, like the real one, except for some of it. */
    private static Map<String,byte[]> files(boolean steam){
        Map<String,byte[]> all=new LinkedHashMap<>();
        all.put("Redist/read me.txt","Path of Exile\r\n".getBytes());
        byte[] program=new byte[17<<20];
        for(int i=0;i<program.length;i+=4096)program[i]=(byte)random.nextInt();
        all.put(steam?"PathOfExileSteam.exe":"PathOfExile.exe",program);
        for(int i=0;i<(steam?40:3);i++)all.put((steam?"Bundles2/Folder "+i%7:"logs")+"/"+i+".bundle.bin",data(random.nextInt(60000)));
        all.put(steam?"Bundles2/_.index.bin":"Content.ggpk",data(5000000));
        all.put("empty.txt",new byte[0]);
        all.put("last.bin",data(700000));
        return all;
    }
    private static byte[] data(int count){
        byte[] all=new byte[count];
        random.nextBytes(all);
        for(int at=0;at<count;at+=100000)if(random.nextInt(3)==0)for(int i=at;i<Math.min(count,at+60000);i++)all[i]=(byte)(i%50);
        return all;
    }
    private static void write(File folder,Map<String,byte[]> files)throws IOException {
        for(Map.Entry<String,byte[]> one:files.entrySet()){
            File to=new File(folder,one.getKey());
            ProfileStore.mkdir(to.getParentFile());
            Files.write(to.toPath(),one.getValue());
        }
    }
    /** Everything that is not as it should be, or nothing. */
    private static String differs(File folder,Map<String,byte[]> files)throws IOException {
        Set<String> there=new TreeSet<>();
        try(var all=Files.walk(folder.toPath())){all.filter(Files::isRegularFile).forEach(one->there.add(folder.toPath().relativize(one).toString()));}
        there.remove("unpacking.txt");
        if(!there.equals(new TreeSet<>(files.keySet())))return "files "+there;
        for(String name:there)if(!Arrays.equals(Files.readAllBytes(new File(folder,name).toPath()),files.get(name)))return name;
        return "";
    }

    /** Remembers what the app would show, and stops when the test wants it. */
    private static final class Quiet implements Events {
        int most=Integer.MAX_VALUE,asked;
        final List<String> notes=new ArrayList<>(),shown=new ArrayList<>();
        public void status(String text){notes.add(text);}
        public void detail(String note){notes.add(note);}
        public void progress(String text,boolean frames){shown.add(text);}
        public void check()throws InterruptedIOException {if(++asked>=most)throw new InterruptedIOException();}
    }
    /** What LocalExile needs to tell the version has to be there, and nothing else yet. */
    private static Unpacking.Host host(int[] looked){
        return new Unpacking.Host(){
            public void look(File folder)throws Exception {
                looked[0]++;
                boolean steam=new File(folder,"PathOfExileSteam.exe").length()==17<<20;
                check(steam||new File(folder,"PathOfExile.exe").length()==17<<20,"no program to look at");
                check(steam?new File(folder,"Bundles2/_.index.bin").length()==5000000:new File(folder,"Content.ggpk").exists(),"no game to look at");
                check(!new File(folder,"last.bin").exists(),"it looked too late");
            }
            public void flush(){looked[0]+=100;}
        };
    }
    private static Quiet unpack(File from,File place,int most,Unpacking.Host host)throws Exception {return unpack(from,place,most,host,300000);}
    /** @param step after how many bytes it notes a place to go on */
    private static Quiet unpack(File from,File place,int most,Unpacking.Host host,long step)throws Exception {
        Quiet events=new Quiet();
        events.most=most;
        try(Zip zip=new Zip(from)){
            Unpacking all=new Unpacking(zip,Unpacking.find(zip),place,events,host);
            all.inflate.step=step;
            try{all.run();}finally{percent=all.percent();}
        }
        return events;
    }
    private static int percent;
    private static File fresh(File home)throws IOException {
        File place=new File(home,"games/Path of Exile");
        ProfileStore.remove(place.getParentFile());
        ProfileStore.mkdir(place.getParentFile());
        return place;
    }

    private static String seven;
    private static void run(File in,String... command)throws Exception {
        Process run=new ProcessBuilder(command).directory(in).redirectErrorStream(true).start();
        String said=new String(run.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
        check(run.waitFor()==0,String.join(" ",command)+": "+said);
    }
    private static File pack(File home,String name,File in,String... how)throws Exception {
        File zip=new File(home,name);
        Files.deleteIfExists(zip.toPath());
        List<String> command=new ArrayList<>(List.of(seven,"a","-bd","-y"));
        command.addAll(List.of(how));
        command.add(zip.getPath());command.add(".");
        run(in,command.toArray(new String[0]));
        return zip;
    }

    /** Writes ZIP files with all that programs have made of them over the years. */
    private static final class Maker {
        final ByteArrayOutputStream out=new ByteArrayOutputStream(),table=new ByteArrayOutputStream();
        int count,before;
        boolean large;
        static byte[] bytes(int count,Object... values){
            ByteBuffer all=ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN);
            for(Object one:values)if(one instanceof Short)all.putShort((Short)one);else if(one instanceof Integer)all.putInt((Integer)one);else if(one instanceof Long)all.putLong((Long)one);else all.put((byte[])one);
            check(all.position()==count,"length "+all.position());
            return all.array();
        }
        Maker add(String name,byte[] data){return add(name,data,0,0,data.length);}
        Maker add(String name,byte[] data,int flags,int method,long size){
            CRC32 sum=new CRC32();sum.update(data);
            byte[] text=name.getBytes(StandardCharsets.ISO_8859_1);
            int at=out.size()-before;
            out.writeBytes(bytes(30+text.length+5,0x04034b50,(short)20,(short)flags,(short)method,0,(int)sum.getValue(),data.length,(int)size,(short)text.length,(short)5,text,new byte[]{9,9,1,0,7}));
            out.writeBytes(data);
            byte[] extra=large?bytes(28,(short)1,(short)24,size,(long)data.length,(long)at):new byte[0];
            table.writeBytes(bytes(46+text.length+extra.length+3,0x02014b50,(short)20,(short)20,(short)flags,(short)method,0,(int)sum.getValue(),large?-1:data.length,large?-1:(int)size,
                (short)text.length,(short)extra.length,(short)3,(short)0,(short)0,0,large?-1:at,text,extra,new byte[3]));
            count++;
            return this;
        }
        byte[] done(int disk,String comment){
            int at=out.size(),from=at-before;
            out.writeBytes(table.toByteArray());
            if(large){
                long end=out.size()-before;
                out.writeBytes(bytes(56,0x06064b50,44L,(short)45,(short)45,disk,0,(long)count,(long)count,(long)table.size(),(long)from));
                out.writeBytes(bytes(20,0x07064b50,0,end,1));
            }
            byte[] text=comment.getBytes();
            out.writeBytes(bytes(22+text.length,0x06054b50,(short)disk,(short)disk,large?(short)-1:(short)count,large?(short)-1:(short)count,large?-1:table.size(),large?-1:from,(short)text.length,text));
            return out.toByteArray();
        }
        Maker all(String folder,Map<String,byte[]> files){files.forEach((name,data)->add(folder+name,data));return this;}
    }
    private static File file(File home,byte[] data)throws IOException {
        File zip=new File(home,"made.zip");
        Files.write(zip.toPath(),data);
        return zip;
    }

    private static void kinds(File home)throws Exception {
        for(boolean steam:new boolean[]{false,true}){
            Map<String,byte[]> files=files(steam);
            File plain=new File(home,"plain"),deep=new File(home,"deep");
            ProfileStore.remove(plain);ProfileStore.remove(deep);
            write(plain,files);write(new File(deep,"from the PC/Path of Exile"),files);
            write(deep,Map.of("read me.txt",data(100),"tools/Game.exe",new byte[17<<20]));
            for(File in:new File[]{plain,deep})for(String[] how:new String[][]{{"-tzip","-mm=Deflate64","-mx=1"},{"-tzip","-mm=Deflate64","-mx=5"},{"-tzip","-mm=Deflate","-mx=5"},{"-tzip","-mx=0"}}){
                File zip=pack(home,"game.zip",in,how),place=fresh(home);
                int[] looked={0};
                unpack(zip,place,Integer.MAX_VALUE,host(looked));
                check(looked[0]==101,"looked at the version "+looked[0]);
                check(differs(place,files).isEmpty(),String.join(" ",how)+": "+differs(place,files));
                check(!Unpacking.unfinished(place).exists()&&!Unpacking.partly(place),"not finished");
                // The app was ended before it could note the new place. Going on then changes nothing.
                unpack(zip,place,Integer.MAX_VALUE,host(looked));
                check(looked[0]==101,"unpacked again");
                Unpacking.forget(place);
                refused("another folder named",()->unpack(zip,place,Integer.MAX_VALUE,host(new int[1])));
                check(differs(place,files).isEmpty()&&Unpacking.free(place.getParentFile()).getName().equals("Path of Exile (new)"),"the finished game was touched");
            }
        }
        // By hand: with the large numbers of ZIP64, behind a program that unpacks itself, with backslashes and a comment.
        for(boolean large:new boolean[]{false,true})for(int before:new int[]{0,70000}){
            Maker maker=new Maker();
            maker.large=large;
            maker.out.writeBytes(data(before));maker.before=before;
            Map<String,byte[]> files=files(false);
            maker.add("Path of Exile/",new byte[0]).add("Path of Exile/logs/",new byte[0]);
            files.forEach((name,data)->maker.add("Path of Exile\\"+name.replace('/','\\'),data));
            File place=fresh(home);
            unpack(file(home,maker.done(0,before==0?"":"made by hand PK\5\6 ")),place,Integer.MAX_VALUE,host(new int[1]));
            check(differs(place,files).isEmpty(),"by hand: "+differs(place,files));
        }
    }

    /** What the app says about files that it cannot use. None of them leaves anything behind. */
    private static void refusals(File home)throws Exception {
        Map<String,byte[]> files=files(false);
        File plain=new File(home,"plain"),place=fresh(home);
        ProfileStore.remove(plain);write(plain,files);
        Unpacking.Host host=host(new int[1]);
        refused("RAR archive",()->unpack(file(home,"Rar!\32\7\1\0 and more".getBytes(StandardCharsets.ISO_8859_1)),place,9999,host));
        refused("7z archive",()->unpack(pack(home,"game.7z",plain,"-t7z","-mx=1"),place,9999,host));
        refused("not a ZIP file",()->unpack(file(home,data(100000)),place,9999,host));
        refused("not a ZIP file",()->unpack(file(home,new byte[0]),place,9999,host));
        refused("has a password",()->unpack(pack(home,"game.zip",plain,"-tzip","-mx=1","-psecret"),place,9999,host));
        refused("has a password",()->unpack(pack(home,"game.zip",plain,"-tzip","-mx=1","-psecret","-mem=AES256"),place,9999,host));
        refused("packed with LZMA",()->unpack(pack(home,"game.zip",plain,"-tzip","-mx=1","-mm=LZMA"),place,9999,host));
        refused("packed with BZip2",()->unpack(pack(home,"game.zip",plain,"-tzip","-mx=1","-mm=BZip2"),place,9999,host));
        byte[] whole=Files.readAllBytes(pack(home,"game.zip",plain,"-tzip","-mx=1").toPath());
        refused("The end of this ZIP is missing",()->unpack(file(home,Arrays.copyOf(whole,whole.length/2)),place,9999,host));
        refused("The end of this ZIP is missing",()->unpack(file(home,Arrays.copyOf(whole,whole.length-3)),place,9999,host));
        refused("only the last part of several",()->unpack(file(home,new Maker().all("",files).done(3,"")),place,9999,host));
        refused("is empty",()->unpack(file(home,new Maker().done(0,"")),place,9999,host));
        refused("There is no game in this ZIP",()->unpack(file(home,new Maker().add("PathOfExile.exe",files.get("PathOfExile.exe")).add("read me.txt",data(9)).done(0,"")),place,9999,host));
        refused("only holds another archive, PoE/client.7z",()->unpack(file(home,new Maker().add("PoE/client.7z",data(5000)).add("read me.txt",data(9)).done(0,"")),place,9999,host));
        refused("lacks its program",()->unpack(file(home,new Maker().add("PoE/Content.ggpk",data(5000)).add("PoE/PathOfExile.exe",data(5000)).done(0,"")),place,9999,host));
        refused("Epic Games version",()->unpack(file(home,new Maker().add("Bundles2/_.index.bin",data(5000)).add("PathOfExileEGS.exe",data(5000)).done(0,"")),place,9999,host));
        refused("impossible name",()->unpack(file(home,new Maker().all("",files).add("../../../evil.txt",data(9)).done(0,"")),place,9999,host));
        refused("impossible name",()->unpack(file(home,new Maker().all("",files).add("/evil.txt",data(9)).done(0,"")),place,9999,host));
        refused("impossible name",()->unpack(file(home,new Maker().all("",files).add("a\nb\nc",data(9)).done(0,"")),place,9999,host));
        refused("last.BIN twice",()->unpack(file(home,new Maker().all("",files).add("last.BIN",data(9)).done(0,"")),place,9999,host));
        // Numbers that lead nowhere, one byte after the other. It may also be well by chance, or stop later at a checksum.
        byte[] small=new Maker().add("Content.ggpk",data(50)).add("PathOfExile.exe",data(50)).done(0,"");
        for(int at=small.length-300;at<small.length;at++)for(int value:new int[]{0,1,127,255}){
            byte[] bad=small.clone();
            bad[at]=(byte)value;
            try(Zip zip=new Zip(file(home,bad))){for(Zip.Entry one:zip.entries)zip.start(one);}catch(Stop expected){/* With a reason. */}
        }
        // A Mac has written the size of a large file without its upper half. Sparse, so that it takes no room.
        File mac=new File(home,"mac.zip");
        byte[] end=new Maker().add("Content.ggpk",data(50)).done(0,"");
        try(RandomAccessFile out=new RandomAccessFile(mac,"rw")){
            out.write(end,0,30+12+5+50);out.seek((1L<<32)+30+12+5+50);out.write(end,97,end.length-97);
        }
        refused("cannot handle files over 4 GB",()->unpack(mac,place,9999,host));
        Files.delete(mac.toPath());
        check(place.getParentFile().list().length==0,"left behind: "+Arrays.toString(place.getParentFile().list()));

        // Another version: only its program was unpacked, and the rest never starts.
        File zip=pack(home,"game.zip",plain,"-tzip","-mx=1");
        Unpacking.Host other=new Unpacking.Host(){public void look(File folder)throws Stop {throw new Stop("This is another version of the game.");}public void flush(){}};
        for(int i=0;i<2;i++)refused("another version",()->unpack(zip,place,9999,other));
        refused("not completely unpacked",()->ClientFolder.look(Unpacking.unfinished(place)));
        check(Unpacking.begun(place)&&new TreeSet<>(Arrays.asList(Unpacking.unfinished(place).list())).toString().equals("[Content.ggpk, PathOfExile.exe, unpacking.txt]"),"more than the program was unpacked");
        // Another ZIP must not go on in this folder.
        refused("not the ZIP that was being unpacked",()->unpack(file(home,new Maker().all("",files).done(0,"")),place,9999,host));
        Unpacking.drop(place);
        check(place.getParentFile().list().length==0,"not deleted");
        // A folder of the player's with our name is not ours.
        for(String name:new String[]{"photo.jpg","another.jpg"}){
            write(Unpacking.unfinished(place),Map.of(name,data(10)));
            Unpacking.drop(place);
            refused("with other files",()->unpack(zip,place,9999,host));
            check(new File(Unpacking.unfinished(place),name).isFile(),"deleted the player's file");
        }
        fresh(home);
        refused("Insert its memory card",()->unpack(zip,new File(home,"gone/Path of Exile"),9999,host));
        refused("not enough room",()->{
            File tiny=new File("/dev/shm/unpacking-test-place"){
                @Override public File getParentFile(){return new File(super.getParent()){@Override public long getUsableSpace(){return 1000;}};}
            };
            unpack(zip,tiny,9999,host);
        });
    }

    /** Stops anywhere, and what is there may even be damaged by a power cut. In the end all is right. */
    private static void again(File home)throws Exception {
        Map<String,byte[]> files=files(false);
        File plain=new File(home,"plain");
        ProfileStore.remove(plain);write(plain,files);
        int stops=0,went=0,mended=0;
        for(String[] how:new String[][]{{"-tzip","-mm=Deflate64","-mx=1"},{"-tzip","-mm=Deflate","-mx=1"},{"-tzip","-mx=0"}}){
            File zip=pack(home,"game.zip",plain,how);
            for(int i=0;i<25;i++){
                File place=fresh(home),unfinished=Unpacking.unfinished(place);
                for(int tries=0;;tries++){
                    check(tries<60,"never comes to an end");
                    try{
                        Quiet events=unpack(zip,place,tries>50?Integer.MAX_VALUE:1+random.nextInt(40),host(new int[1]));
                        for(String note:events.notes)if(note.startsWith("Going on with "))went++;
                        break;
                    }catch(InterruptedIOException stopped){stops++;}
                    check(!place.exists()&&(tries==0||Unpacking.partly(unfinished)),"half a game looks like a whole one");
                    if(random.nextInt(4)>0)continue;
                    // The system had not written everything yet. The size is right, but the end is only zeros, or it is missing.
                    File large=new File(unfinished,"Content.ggpk");
                    if(large.length()<1000)continue;
                    try(RandomAccessFile out=new RandomAccessFile(large,"rw")){
                        long from=(long)(random.nextDouble()*large.length()),to=random.nextBoolean()?large.length():from+1;
                        int kind=random.nextInt(4);
                        if(kind==0)out.setLength(from);else if(kind==1)out.setLength(6000000);
                        else{out.seek(from);out.write(new byte[(int)(to-from)]);}
                    }
                    mended++;
                }
                check(differs(place,files).isEmpty(),String.join(" ",how)+" after stops: "+differs(place,files));
            }
            // One bit of the ZIP was read wrongly, and with it a place to go on was noted. The next try must not trust that.
            byte[] bytes=Files.readAllBytes(zip.toPath()),bad=bytes.clone();
            bad[bytes.length/2]^=16;
            File place=fresh(home);
            Files.write(zip.toPath(),bad);
            for(int i=0;i<2;i++){
                refused("does not have the checksum",()->unpack(zip,place,Integer.MAX_VALUE,host(new int[100])));
                check(new String(Files.readAllBytes(new File(Unpacking.unfinished(place),"unpacking.txt").toPath())).matches("(?s).*\nat [^\n]+\nwrong [0-9]+ end"),"its places still count");
            }
            Files.write(zip.toPath(),bytes);
            unpack(zip,place,Integer.MAX_VALUE,host(new int[100]));
            check(differs(place,files).isEmpty(),"after a wrong bit: "+differs(place,files));
        }
        check(went>20,"it hardly ever went on in the middle: "+went);
        System.out.println("  Stopped "+stops+" times, "+mended+" of them with damage as after a power cut. "+went+" times the large file went on in its middle");
    }

    /**
     * Beyond 4 GB, where the sizes and places in a ZIP need more than 32 bits, and those in its data too. The archive is
     * nothing but zeros in blocks that are not compressed, so this ZIP is full of holes and quickly made.
     */
    private static void large(File home)throws Exception {
        long size=(4L<<30)+(300L<<20)+12345,packed=size+5*((size+65534)/65535),behind;
        byte[] archive="Content.ggpk".getBytes(),program="PathOfExile.exe".getBytes(),nothing=new byte[17<<20];
        CRC32 zeros=new CRC32(),small=new CRC32();
        for(long left=size;left>0;left-=nothing.length)zeros.update(nothing,0,(int)Math.min(left,nothing.length));
        small.update(nothing);
        File zip=new File(home,"large.zip"),place=fresh(home);
        try(RandomAccessFile out=new RandomAccessFile(zip,"rw")){
            out.write(Maker.bytes(30+archive.length+20,0x04034b50,(short)45,(short)0,(short)9,0,(int)zeros.getValue(),-1,-1,(short)archive.length,(short)20,archive,(short)1,(short)16,size,packed));
            for(long left=size,at=out.length();left>0;){
                int count=(int)Math.min(left,65535);
                out.seek(at);
                out.write(new byte[]{(byte)(left==count?1:0),(byte)count,(byte)(count>>8),(byte)~count,(byte)(~count>>8)});
                at+=5+count;left-=count;
                if(left==0)out.setLength(at);
            }
            behind=out.length();
            out.seek(behind);
            out.write(Maker.bytes(30+program.length,0x04034b50,(short)45,(short)0,(short)0,0,(int)small.getValue(),nothing.length,nothing.length,(short)program.length,(short)0,program));
            out.write(nothing);
            long table=out.length();
            out.write(Maker.bytes(46+archive.length+20,0x02014b50,(short)45,(short)45,(short)0,(short)9,0,(int)zeros.getValue(),-1,-1,(short)archive.length,(short)20,(short)0,(short)0,(short)0,0,0,archive,(short)1,(short)16,size,packed));
            out.write(Maker.bytes(46+program.length+12,0x02014b50,(short)45,(short)45,(short)0,(short)0,0,(int)small.getValue(),nothing.length,nothing.length,(short)program.length,(short)12,(short)0,(short)0,(short)0,0,-1,program,(short)1,(short)8,behind));
            long end=out.length();
            out.write(Maker.bytes(56,0x06064b50,44L,(short)45,(short)45,0,0,2L,2L,end-table,table));
            out.write(Maker.bytes(20,0x07064b50,0,end,1));
            out.write(Maker.bytes(22,0x06054b50,(short)0,(short)0,(short)2,(short)2,(int)(end-table),-1,(short)0));
        }
        check(packed>1L<<32&&behind>1L<<32,"not large enough");
        try{unpack(zip,place,4250,host(new int[1]),64<<20);check(false,"was not stopped");}catch(InterruptedIOException stopped){/* As it should. */}
        long there=new File(Unpacking.unfinished(place),"Content.ggpk").length();
        check(there>1L<<32&&there<size&&percent==94,"stopped at "+there+", "+percent+" %");
        // Stopped again while it still compares what is there. That is as much as before.
        try{unpack(zip,place,100,host(new int[1]),64<<20);check(false,"was not stopped");}catch(InterruptedIOException stopped){/* As it should. */}
        check(percent==94,"it says "+percent+" %");
        Quiet events=unpack(zip,place,Integer.MAX_VALUE,host(new int[1]),64<<20);
        check(events.notes.contains("Going on with Content.ggpk at 4.4 GB")&&percent==100,"began anew: "+events.notes);
        // How long it will take is only known of what is unpacked.
        for(String text:events.shown)check(text.matches("Looking at what is there · [\\d.]+ of 4[.]4 GB( · \\d+ MB/s)?|Unpacking · [\\d.]+ of 4[.]6 GB( · \\d+ MB/s · about 1 min left)?"),"shows "+text);
        check(events.shown.get(0).startsWith("Looking"),"shows "+events.shown);
        check(new File(place,"Content.ggpk").length()==size&&new File(place,"PathOfExile.exe").length()==nothing.length,"sizes");
        Files.delete(zip.toPath());
        fresh(home);
        System.out.println("  Went on beyond 4 GB");
    }

    /** The program that {@link Cut} cuts off. */
    public static final class Run {
        public static void main(String[] args)throws Exception {
            unpack(new File(args[0]),new File(args[1]),Integer.MAX_VALUE,host(new int[1]));
            System.out.println(Cut.DONE);
        }
    }
    /** The one that deletes what was begun. */
    public static final class Drop {
        public static void main(String[] args)throws Exception {
            Unpacking.drop(new File(args[0]));
            System.out.println(Cut.DONE);
        }
    }
    private static void cut(File home)throws Exception {
        Map<String,byte[]> files=files(false);
        File plain=new File(home,"plain");
        ProfileStore.remove(plain);write(plain,files);
        File zip=pack(home,"game.zip",plain,"-tzip","-mm=Deflate64","-mx=1"),place=new File(home,"games/Path of Exile");
        int cuts=Cut.everywhere(home,Run.class,()->fresh(home),(done,where)->{
            check(done==place.exists(),"half a game looks like a whole one: "+where);
            if(!done)unpack(zip,place,Integer.MAX_VALUE,host(new int[1]));
            check(differs(place,files).isEmpty()&&!Unpacking.unfinished(place).exists(),differs(place,files)+" after "+where);
        },zip.getPath(),place.getPath());
        // Also while it deletes what was begun. Then it still knows that the rest is ours, and needs no ZIP for that.
        cuts+=Cut.everywhere(home,Drop.class,()->{
            fresh(home);
            try{unpack(zip,place,30,host(new int[1]));check(false,"was not stopped");}catch(InterruptedIOException stopped){/* As it should. */}
        },(done,where)->{
            check(!done||!Unpacking.unfinished(place).exists(),"says that it is gone: "+where);
            Unpacking.drop(place);
            check(place.getParentFile().list().length==0,"something stays after "+where);
        },place.getPath());
        System.out.println("  Cut off "+cuts+" times");
    }

    public static void main(String[] args)throws Exception {
        for(String name:new String[]{"7z","7zz","7za"})for(String folder:System.getenv("PATH").split(":"))if(seven==null&&new File(folder,name).canExecute())seven=new File(folder,name).getPath();
        check(seven!=null,"needs 7-Zip");
        File home=Files.createTempDirectory("unpacking").toFile();
        try{
            kinds(home);
            refusals(home);
            again(home);
            large(home);
            cut(home);
        }finally{ProfileStore.remove(home);}
        System.out.println("Unpacking passed: every kind of ZIP, those that cannot be used, stops, power cuts and wrong bits");
    }
}
