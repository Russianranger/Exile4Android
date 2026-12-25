package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;

/** The raw output of the latest runs. Without it, a failure on the device cannot be explained afterwards. */
final class RunLogs {
    private static final int RUNS=6;
    /** Per file. The start and the end matter most, so the middle goes first. */
    private static final int HEAD=256<<10,TAIL=768<<10;
    private final File home;
    RunLogs(File home){this.home=home;}

    /** Moves the *.log files of a finished or interrupted run here. */
    synchronized void collect(String label,File... folders)throws IOException {
        List<File> logs=new ArrayList<>();
        for(File folder:folders){
            File[] found=folder.listFiles(f->f.getName().matches("[A-Za-z0-9_.-]{1,60}[.]log")&&f.isFile()&&!Files.isSymbolicLink(f.toPath()));
            if(found!=null)Collections.addAll(logs,found);
        }
        if(logs.isEmpty())return;
        SimpleDateFormat stamp=new SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.US);
        File run;
        long time=System.currentTimeMillis();
        do run=new File(home,stamp.format(new Date(time++))+"-"+label);while(run.exists());
        ProfileStore.mkdir(run);
        for(File log:logs){keep(log,new File(run,log.getName()));Files.delete(log.toPath());}
        File[] runs=runs();
        for(int i=0;i<runs.length-RUNS;i++)if(!runs[i].equals(run))ProfileStore.remove(runs[i]);
    }
    private static void keep(File from,File to)throws IOException {try(OutputStream out=new FileOutputStream(to)){copy(from,out);}}
    /** The whole log, or its start and its end. */
    static void copy(File from,OutputStream out)throws IOException {
        long size=from.length(),skip=size-HEAD-TAIL;
        try(RandomAccessFile in=new RandomAccessFile(from,"r")){
            byte[] buffer=new byte[65536];
            long left=skip>0?HEAD:Long.MAX_VALUE;
            for(int part=0;part<2;part++){
                int n;
                while(left>0&&(n=in.read(buffer,0,(int)Math.min(buffer.length,left)))!=-1){out.write(buffer,0,n);left-=n;}
                if(skip<=0||part==1)break;
                out.write(("\n[... "+skip+" bytes left out ...]\n").getBytes("US-ASCII"));
                in.seek(HEAD+skip);left=TAIL;
            }
        }
    }
    private File[] runs(){
        File[] runs=home.listFiles(File::isDirectory);
        if(runs==null)return new File[0];
        Arrays.sort(runs,Comparator.comparing(File::getName));
        return runs;
    }
    synchronized void exportTo(ZipOutputStream zip)throws IOException {
        for(File run:runs()){
            File[] logs=run.listFiles(File::isFile);
            if(logs==null)continue;
            Arrays.sort(logs,Comparator.comparing(File::getName));
            for(File log:logs){
                zip.putNextEntry(new ZipEntry("logs/"+run.getName()+"/"+log.getName()));
                Files.copy(log.toPath(),zip);
                zip.closeEntry();
            }
        }
    }
}
