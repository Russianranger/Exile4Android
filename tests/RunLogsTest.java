package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class RunLogsTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static void write(File file,byte[] data)throws IOException {Files.write(file.toPath(),data);}
    public static void main(String[] args)throws Exception {
        File home=Files.createTempDirectory("e4-logs").toFile(),work=new File(home,"work"),kept=new File(home,"logs");
        try{
            ProfileStore.mkdir(work);
            RunLogs logs=new RunLogs(kept);
            logs.collect("nothing",work);
            check(!kept.exists(),"empty run kept");

            byte[] big=new byte[3<<20];
            Arrays.fill(big,(byte)'m');big[0]='S';big[big.length-1]='E';
            write(new File(work,"gateway-1.log"),big);
            write(new File(work,"session.log"),"E4A:START:1\n".getBytes(StandardCharsets.UTF_8));
            write(new File(work,"characters.db"),new byte[10]);
            write(new File(home,"private.txt"),new byte[10]);
            Files.createSymbolicLink(new File(work,"link.log").toPath(),new File(home,"private.txt").toPath());
            logs.collect("server",work);
            check(new File(work,"characters.db").isFile(),"took more than logs");
            check(!new File(work,"session.log").exists(),"not moved");
            File run=Objects.requireNonNull(kept.listFiles())[0];
            check(Arrays.equals(new TreeSet<>(Arrays.asList(Objects.requireNonNull(run.list()))).toArray(),new String[]{"gateway-1.log","session.log"}),"contents");
            byte[] cut=Files.readAllBytes(new File(run,"gateway-1.log").toPath());
            check(cut.length<(1<<20)+100&&cut[0]=='S'&&cut[cut.length-1]=='E'&&new String(cut,StandardCharsets.US_ASCII).contains("bytes left out"),"cut "+cut.length);

            for(int i=0;i<9;i++){write(new File(work,"n.log"),new byte[]{(byte)('0'+i)});logs.collect("server",work);}
            check(Objects.requireNonNull(kept.list()).length==6,"runs kept");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(ZipOutputStream zip=new ZipOutputStream(out)){logs.exportTo(zip);}
            Set<String> newest=new HashSet<>();
            try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))){
                ZipEntry e;
                while((e=zip.getNextEntry())!=null){check(e.getName().matches("logs/[0-9]{8}-[0-9]{6}-[0-9]{3}-server/n[.]log"),e.getName());newest.add(new String(zip.readAllBytes()));}
            }
            check(newest.equals(new HashSet<>(Arrays.asList("3","4","5","6","7","8"))),"kept "+newest);
            System.out.println("Kept logs passed: size limit, newest runs, no databases, no links, export");
        }finally{ProfileStore.remove(home);}
    }
}
