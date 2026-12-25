package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Cuts off the change of the login list at every point, with the writes that LocalExile's tool makes. */
public final class ArchiveGuardTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static ByteBuffer little(int size){return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);}
    private static ByteBuffer little(byte[] data){return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);}
    private static byte[] utf(String text){return text.getBytes(StandardCharsets.UTF_16LE);}
    private static byte[] file(String name,byte[] body){
        ByteBuffer out=little(44+2*name.length()+2+body.length);
        out.putInt(out.capacity()).put("FILE".getBytes(StandardCharsets.US_ASCII)).putInt(name.length()+1).put(new byte[32]).put(utf(name+"\0")).put(body);
        return out.array();
    }
    private static byte[] folder(String name,long[][] entries){
        ByteBuffer out=little(48+2*name.length()+2+12*entries.length);
        out.putInt(out.capacity()).put("PDIR".getBytes(StandardCharsets.US_ASCII)).putInt(name.length()+1).putInt(entries.length).put(new byte[32]).put(utf(name+"\0"));
        for(long[] entry:entries)out.putInt((int)entry[0]).putLong(entry[1]);
        return out.array();
    }
    private static byte[] free(int length,long next){return little(length).putInt(length).put("FREE".getBytes(StandardCharsets.US_ASCII)).putLong(next).array();}
    private static byte[] number(long value){return little(8).putLong(value).array();}

    private static final byte[] OLD=utf("\uFEFFTexas (US);Texas (US);203.0.113.7:20481;Realm\r\n"),NEW=utf("\uFEFFTexas (US);Texas (US);127.0.0.1:20493;Realm\r\n");
    private static final byte[] OLD_FILE=file("gateway_list.txt",OLD),NEW_FILE=file("gateway_list.txt",NEW);
    private static final int NAME=44+34;
    private static byte[] archive;
    private static long list,root,firstGap,secondGap;
    /** One write, or with no bytes the new length of the archive. */
    private static Object[] op(long at,byte[] data){return new Object[]{at,data};}
    private static void apply(File game,Object[] op)throws IOException {
        try(RandomAccessFile file=new RandomAccessFile(game,"rw")){
            if(op[1]==null)file.setLength((Long)op[0]);
            else{file.seek((Long)op[0]);file.write((byte[])op[1]);}
        }
    }
    /** The new list goes to the end of the archive, or into its first gap. In the order of LocalExile's tool, from a trace. */
    private static List<Object[]> change(boolean intoGap){
        long at=intoGap?firstGap:archive.length;
        return Arrays.asList(op(list,Arrays.copyOf(free(OLD_FILE.length,0),16)),op(20,number(list)),op(list+8,number(intoGap?secondGap:firstGap)),
            op(at,Arrays.copyOf(NEW_FILE,NAME)),op(root+50+4,number(at)),op(at+NAME,Arrays.copyOfRange(NEW_FILE,NAME,NEW_FILE.length)));
    }
    /** And back from the end to the old place, which is a gap now. The tool cuts off the end of the archive first. */
    private static List<Object[]> back(){
        return Arrays.asList(op(list+8,number(firstGap)),op(archive.length,null),op(list,Arrays.copyOf(OLD_FILE,NAME)),op(20,number(firstGap)),
            op(root+50+4,number(list)),op(list+NAME,Arrays.copyOfRange(OLD_FILE,NAME,OLD_FILE.length)));
    }
    private static byte[] read(File file)throws IOException {return Files.readAllBytes(file.toPath());}
    private static void write(File file,byte[] data)throws IOException {Files.write(file.toPath(),data);}

    public static void main(String[] args)throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(new byte[28]);
        list=out.size();out.write(OLD_FILE);
        long other=out.size();out.write(file("other.txt",utf("no;list;here")));
        firstGap=out.size();out.write(new byte[NEW_FILE.length]);
        long inner=out.size();out.write(folder("Bundles2",new long[][]{{77,other}}));
        secondGap=out.size();out.write(free(64,0));
        root=out.size();out.write(folder("",new long[][]{{0x0a05986f,list},{5,inner},{9,other}}));
        archive=out.toByteArray();
        byte[] gap=free(NEW_FILE.length,secondGap);
        System.arraycopy(gap,0,archive,(int)firstGap,gap.length);
        little(archive).putInt(28).put("GGPK".getBytes(StandardCharsets.US_ASCII)).putInt(3).putLong(root).putLong(firstGap);

        File home=Files.createTempDirectory("e4-archive").toFile(),game=new File(home,"Content.ggpk"),kept=new File(home,"archive.keep");
        try{
            check(!ArchiveGuard.settle(game,kept),"nothing kept");
            int repaired=0;
            for(int kind=0;kind<3;kind++){
                write(game,archive);
                List<Object[]> writes=change(kind==1);
                if(kind==2){for(Object[] op:writes)apply(game,op);writes=back();}
                byte[] start=read(game);
                // After a power cut any of the writes can be missing, not only the last ones.
                for(int done=0;done<1<<writes.size();done++){
                    String what=kind+" "+Integer.toBinaryString(done);
                    write(game,start);
                    ArchiveGuard.keep(game,kept);
                    check(kept.length()>0&&kept.length()<2000&&Arrays.equals(read(game),start),"keep "+what);
                    for(int i=0;i<writes.size();i++)if((done>>i&1)==1)apply(game,writes.get(i));
                    byte[] cut=read(game);
                    boolean fixed=ArchiveGuard.settle(game,kept);
                    byte[] now=read(game);
                    check(!kept.exists(),"kept for ever");
                    if(fixed){
                        // As before the change. What lies inside a gap means nothing.
                        repaired++;
                        for(long hole:new long[]{firstGap,kind==2?list:firstGap})System.arraycopy(start,(int)hole+16,now,(int)hole+16,little(start).getInt((int)hole)-16);
                        check(Arrays.equals(now,start),"repair "+what);
                    }else check(Arrays.equals(now,cut),"changed "+what);
                    if(done==0||done==(1<<writes.size())-1)check(!fixed,"a finished change was taken back "+what);
                    // Whatever was lost, afterwards there is an old or a new list, and the rest of the game is untouched.
                    ArchiveGuard.keep(game,kept);
                    check(kept.isFile(),"unreadable "+what);Files.delete(kept.toPath());
                    now=read(game);
                    int at=(int)little(now).getLong((int)root+50+4);
                    byte[] text=Arrays.copyOfRange(now,at+NAME,at+little(now).getInt(at));
                    check(Arrays.equals(text,OLD)||Arrays.equals(text,NEW),"list "+what);
                    check(Arrays.equals(Arrays.copyOfRange(now,(int)other,(int)firstGap),Arrays.copyOfRange(archive,(int)other,(int)firstGap)),"another file "+what);
                }
            }
            check(repaired>130,"repaired "+repaired);

            // An update of the game after a cut: another archive that can be read stays as it is. So does one that has
            // grown by far more than our change could make it.
            write(game,archive);ArchiveGuard.keep(game,kept);
            byte[] updated=Arrays.copyOf(archive,archive.length+(5<<20));updated[(int)other+60]^=1;
            write(game,updated);
            check(!ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),updated),"an updated game was changed");
            write(game,archive);ArchiveGuard.keep(game,kept);
            updated[(int)list+4]^=1;
            write(game,updated);
            check(!ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),updated),"a different archive was changed");
            write(game,archive);ArchiveGuard.keep(game,kept);
            updated[(int)root+4]^=1;
            write(game,updated);
            check(!ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),updated),"an updated game that cannot be read was changed");
            write(game,archive);ArchiveGuard.keep(game,kept);
            byte[] shorter=Arrays.copyOf(archive,(int)root+30);
            write(game,shorter);
            check(!ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),shorter),"an archive that lost its folder was changed");
            // A damaged keep file is worth nothing.
            write(game,archive);ArchiveGuard.keep(game,kept);
            byte[] damaged=read(kept);damaged[damaged.length/2]^=1;write(kept,damaged);
            byte[] broken=archive.clone();broken[(int)list+4]^=1;write(game,broken);
            check(!ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),broken)&&!kept.exists(),"damaged keep file used");
            // Neither is a list that is not text, as a gap would show it before its content is written.
            write(game,archive);ArchiveGuard.keep(game,kept);
            byte[] noise=new byte[OLD.length];new Random(3).nextBytes(noise);
            byte[] unwritten=archive.clone();System.arraycopy(noise,0,unwritten,(int)list+NAME,OLD.length);
            write(game,unwritten);
            check(ArchiveGuard.settle(game,kept)&&Arrays.equals(read(game),archive),"noise taken for a list");
            // Anything else than an archive with a list is not guarded.
            for(byte[] odd:new byte[][]{new byte[0],new byte[100],"other data\n".getBytes(),broken,Arrays.copyOf(archive,archive.length-3)}){
                write(game,odd);ArchiveGuard.keep(game,kept);
                check(!kept.exists()&&home.list().length==1,"kept nonsense");
            }
            System.out.println("Archive guard passed: every combination of lost writes, an updated game, a damaged keep file and foreign files");
        }finally{ProfileStore.remove(home);}
    }
}
