package io.github.russianranger.exile4android;

import android.content.Context;
import android.net.Uri;
import android.system.Os;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import javax.net.ssl.HttpsURLConnection;

final class RuntimePack {
    static final RuntimePack SERVER=new RuntimePack("server","foundation-server-52974512411-1",
            "aeca19bd56ddeb913da571d342a4dae8575aa6ec1b05e0a614559a44bd3c341c",337822449L,1142324188L);
    static final RuntimePack WINDOWS=new RuntimePack("windows","foundation-windows-50625656289-1",
            "2acfe9a4cb4c9afaea84db5392ee71a57b4cf13b6a3776c7a53502ed750e987c",1029870962L,3672619923L);
    final String id,tag,hash;
    final long bytes,expanded;
    private RuntimePack(String id,String tag,String hash,long bytes,long expanded){
        this.id=id;this.tag=tag;this.hash=hash;this.bytes=bytes;this.expanded=expanded;
    }
    File parent(Context ctx){return new File(ctx.getNoBackupFilesDir(),"packs/"+id);}
    File work(Context ctx){return new File(ctx.getNoBackupFilesDir(),"probe-"+id);}
    private File current(Context ctx)throws IOException{
        File dir=parent(ctx),marker=new File(dir,"active");
        if(!marker.isFile()||marker.length()>120)throw new IOException("Package missing");
        String key=new String(Files.readAllBytes(marker.toPath()),StandardCharsets.US_ASCII);
        if(!key.startsWith(hash+"-")||!key.matches("[a-f0-9-]{101}"))throw new IOException("Package version mismatch");
        return new File(dir,key);
    }
    boolean installed(Context ctx){
        try{return new File(current(ctx),"opt/probe.sh").isFile();}catch(IOException ignored){return false;}
    }
    /** Whether an older version of this app has left its package here, and this one needs another. */
    boolean outdated(Context ctx){return !installed(ctx)&&new File(parent(ctx),"active").isFile();}
    static File safe(File dir,String path)throws IOException{
        if(path.isEmpty()||path.startsWith("/")||path.contains("\\")||path.length()>2048)throw new IOException("Invalid path");
        for(String part:path.split("/",-1))if(part.isEmpty()||part.equals(".")||part.equals(".."))throw new IOException("Invalid path part");
        return new File(dir,path);
    }
    private InputStream input(Context ctx,Uri uri)throws Exception{
        if(uri!=null){
            if(!"content".equals(uri.getScheme()))throw new IOException("Invalid document URI");
            return Objects.requireNonNull(ctx.getContentResolver().openInputStream(uri));
        }
        URL url=new URL("https://github.com/Russianranger/Exile4Android/releases/download/"+tag+"/exile-"+id+"-arm64.zip");
        for(int i=0;i<6;i++){
            String host=url.getHost();
            if(!url.getProtocol().equals("https")||!(host.equals("github.com")||host.endsWith(".githubusercontent.com")))
                throw new IOException("Unexpected download host");
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            c.setConnectTimeout(20000);c.setReadTimeout(40000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept-Encoding","identity");
            int status=c.getResponseCode();
            if(status==200)return c.getInputStream();
            String location=c.getHeaderField("Location");c.disconnect();
            if(status<300||status>=400||location==null)throw new IOException("HTTP "+status);
            url=new URL(url,location);
        }
        throw new IOException("Download redirect limit");
    }
    void install(Context ctx,Uri uri,Events events)throws Exception{
        File dir=parent(ctx);ProfileStore.mkdir(dir);
        File archive=new File(dir,"new.zip"),stage=new File(dir,"staging");
        Files.deleteIfExists(archive.toPath());ProfileStore.remove(stage);
        if(dir.getUsableSpace() < bytes+expanded+(512L<<20))throw new IOException("Insufficient space");
        ProfileStore.mkdir(stage);
        try {
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[128*1024];long copied=0;int last=-1;
            events.status(uri==null?"Connecting to GitHub":"Reading local archive");
            try(InputStream source=input(ctx,uri);FileOutputStream dest=new FileOutputStream(archive)){
                int n;
                while((n=source.read(buf))!=-1){
                    events.check();copied+=n;
                    // Someone looks for a place for his game, and this is the first button that names a ZIP.
                    if(copied>bytes&&uri!=null)throw new Stop("This file is not the package of "+(this==SERVER?"the local server":"the Windows runtime")+". If your game is in it, press Unpack a ZIP on the card of the game folder.");
                    if(copied>bytes)throw new IOException("Oversized download");
                    dest.write(buf,0,n);md.update(buf,0,n);
                    int pct=(int)(copied*100/bytes);
                    if(pct!=last){events.status("Verifying "+id+" package · "+pct+"%");last=pct;}
                }
                dest.getFD().sync();
            }
            if(copied!=bytes||!hash.equals(ProfileStore.hash(md.digest())))throw new IOException("Checksum mismatch");
            extract(archive,stage,events);
            events.check();
            checkElf(new File(stage,this==SERVER?"opt/exile/LocalExile":"opt/wine/bin/wine"));
            if(!new File(stage,"opt/probe.sh").isFile())throw new IOException("No probe");
            String key=hash+"-"+UUID.randomUUID();
            File root=new File(dir,key);
            Os.rename(stage.getPath(),root.getPath());
            File pointer=new File(dir,"next");
            try(FileOutputStream out=new FileOutputStream(pointer)){out.write(key.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();}
            Os.rename(pointer.getPath(),new File(dir,"active").getPath());
            new AndroidStorage().syncDirectory(dir);
            File[] old=dir.listFiles(f->f.getName().matches("[a-f0-9-]{101}")&&!f.equals(root));
            if(old!=null)for(File f:old)try{ProfileStore.remove(f);}catch(IOException ignored){}
        }finally{Files.deleteIfExists(archive.toPath());ProfileStore.remove(stage);}
    }
    static void checkElf(File path)throws IOException{
        try(DataInputStream in=new DataInputStream(new FileInputStream(path))){
            byte[] h=new byte[20];in.readFully(h);
            if(h[0]!=127||h[1]!='E'||h[2]!='L'||h[3]!='F'||h[4]!=2||h[5]!=1||(h[18]&255)!=183||h[19]!=0)
                throw new IOException("Unexpected ELF architecture");
        }
    }
    private void extract(File archive, File stage, Events events)throws Exception{
        byte[] buf=new byte[128*1024];long total=0;int last=-1;
        try(ZipFile zip=new ZipFile(archive)){
            ZipEntry meta=zip.getEntry("layout.tsv");
            if(meta==null||meta.getSize()>32L<<20||zip.size()>190001)throw new IOException("Bad layout");
            Enumeration<? extends ZipEntry> list=zip.entries();
            while(list.hasMoreElements()){
                ZipEntry entry=list.nextElement();
                if(entry.getName().equals("layout.tsv"))continue;
                if(!entry.getName().startsWith("root/")||entry.isDirectory())throw new IOException("Bad root");
                File target=safe(stage,entry.getName().substring(5));ProfileStore.mkdir(target.getParentFile());
                try(InputStream in=zip.getInputStream(entry);
                    OutputStream out=Files.newOutputStream(target.toPath(),StandardOpenOption.CREATE_NEW)){
                    int n;
                    while((n=in.read(buf))!=-1){
                        events.check();total+=n;if(total>expanded)throw new IOException("Too much data");
                        out.write(buf,0,n);
                        int pct=(int)(total*100/expanded);
                        if(last!=pct){events.status("Unpacking "+id+" · "+pct+"%");last=pct;}
                    }
                }
            }
            if(total!=expanded)throw new IOException("Incomplete runtime");
            List<String[]> links=new ArrayList<>();
            try(BufferedReader in=new BufferedReader(new InputStreamReader(zip.getInputStream(meta),StandardCharsets.UTF_8))){
                if(!("E4A1\t"+id+"\t"+expanded).equals(in.readLine()))throw new IOException("Unexpected package");
                String line;
                while((line=in.readLine())!=null){
                    events.check();
                    String[] f=line.split("\t",-1);
                    if(f.length<2||f.length>3)throw new IOException("Bad metadata");
                    File path=safe(stage,f[1]);
                    switch(f[0]){
                        case "d":ProfileStore.mkdir(path);break;
                        case "x":if(!path.isFile())throw new IOException("Missing program");Os.chmod(path.getPath(),0700);break;
                        case "l":
                            if(f.length!=3||f[2].startsWith("/")||!path.getParentFile().toPath().resolve(f[2]).normalize().startsWith(stage.toPath()))
                                throw new IOException("Link outside runtime");
                            ProfileStore.mkdir(path.getParentFile());links.add(f);break;
                        default:throw new IOException("Bad layout record");
                    }
                }
            }
            for(String name:new String[]{"proc","dev","sys","tmp","run","root","session","prefix","etc"})ProfileStore.mkdir(safe(stage,name));
            Files.write(safe(stage,"etc/hosts").toPath(),"127.0.0.1 localhost\n::1 localhost\n".getBytes(StandardCharsets.US_ASCII));
            File canonical=stage.getCanonicalFile();
            for(String[] f:links){
                events.check();File path=safe(stage,f[1]);
                if(!path.getParentFile().getCanonicalFile().equals(safe(canonical,f[1]).getParentFile()))throw new IOException("Nested link");
                Os.symlink(f[2],path.getPath());
            }
        }
    }
    /** Recognized device and driver names from the DXVK logs of the last Windows test. */
    volatile String adapter="unreported";
    private static String adapter(File work){
        File[] logs=work.listFiles(f->f.getName().matches("probe_(d3d11|dxgi)[.]log"));
        if(logs==null)return "unreported";
        java.util.regex.Pattern known=java.util.regex.Pattern.compile(
            "(?i)\\b(?:Adreno(?: ?[(]TM[)])? ?[0-9]{3,4}|FD[0-9]{3,4}|Turnip|Mesa [0-9]{1,2}[.][0-9]{1,2}[.][0-9]{1,2})\\b");
        Set<String> names=new TreeSet<>();
        for(File log:logs){
            if(log.length()>2*1024*1024||Files.isSymbolicLink(log.toPath()))continue;
            try(BufferedReader src=new BufferedReader(new InputStreamReader(new FileInputStream(log),StandardCharsets.UTF_8))){
                String line;
                while(names.size()<6&&(line=src.readLine())!=null){
                    java.util.regex.Matcher m=known.matcher(line);
                    while(names.size()<6&&m.find())names.add(m.group());
                }
            }catch(IOException ignored){}
        }
        return names.isEmpty()?"unreported":String.join(" / ",names);
    }
    /** An empty work folder for one run, and what starts programs in it. */
    private Runner runner(Context ctx,Events events,File work,String label)throws Exception {
        File root=current(ctx),libs=new File(ctx.getApplicationInfo().nativeLibraryDir);
        File proot=new File(libs,"libproot.so"),loader=new File(libs,"libproot-loader.so");
        if(!proot.canExecute()||!loader.canExecute())throw new IOException("Missing ARM64 launcher");
        keepLogs(ctx,label+"-interrupted",work);
        ProfileStore.remove(work);ProfileStore.mkdir(work);
        // Not the cache folder: Android may empty that while the servers use it. The short name keeps socket paths legal.
        File tmp=new File(ctx.getDir("t",Context.MODE_PRIVATE),label);
        Runner run=new Runner(new Runner.Device(){
            public InputStream asset(String name)throws IOException {return ctx.getAssets().open(name);}
            public long now(){return android.os.SystemClock.uptimeMillis();}
            public void send(int pid,int signal)throws Exception {Os.kill(pid,signal);}
        },events,proot,loader,root,work,tmp);
        // Not the Windows test. That one shows how fast this device can draw.
        if(this==SERVER&&Session.cool(ctx)){
            List<Cores.Group> groups=Cores.groups();
            run.cores=Cores.small(groups);run.moreCores=Cores.more(groups);
        }
        return run;
    }
    /** Runs this runtime's test. The result is one line of measurements. */
    String probe(Context ctx,Events events,boolean allowFast)throws Exception {
        File work=work(ctx);
        RuntimeTest test=new RuntimeTest(runner(ctx,events,work,id));
        try{
            if(this==SERVER)test.server(allowFast);else test.windows(allowFast,hash);
        }finally{
            if(this==WINDOWS)adapter=adapter(work);
            keepLogs(ctx,id,work);
        }
        return test.summary;
    }

    /** Keys, accounts, characters and the data read from the game. Outlives every runtime. */
    static File profile(Context ctx){return new File(ctx.getNoBackupFilesDir(),"localexile");}
    interface Job { void run(LocalGame game)throws Exception; }
    /** Runs one job with the player's own game folder, and keeps its logs. */
    static void game(Context ctx,Events events,File client,Job job)throws Exception {
        File work=new File(ctx.getNoBackupFilesDir(),"game");
        LocalGame game=new LocalGame(SERVER.runner(ctx,events,work,"game"),profile(ctx),client);
        try{job.run(game);}finally{keepLogs(ctx,"game",work,new File(profile(ctx),"logs"));}
    }
    /** Whether the servers could go on with the player databases in a folder: null, or what is wrong. Throws if nobody can tell. */
    static String saves(Context ctx,File folder,boolean allowFast)throws Exception {
        if(!SERVER.installed(ctx))throw new IOException("Package missing");
        File work=new File(ctx.getNoBackupFilesDir(),"check");
        boolean sound=false;
        try{
            // Nobody can cancel this. After a session the wish to stop is still there, and it was not meant for this.
            String trouble=SaveCheck.of(SERVER.runner(ctx,new Events(){
                public void status(String text){}
                public void detail(String note){}
                public void progress(String text,boolean frames){}
                public void check(){}
            },work,"check"),folder,allowFast);
            sound=trouble==null;
            return trouble;
        }finally{
            // Only what explains a trouble. The logs of the last sessions are worth more.
            if(!sound)keepLogs(ctx,"check",work);
            ProfileStore.remove(work);
        }
    }
    static RunLogs logs(Context ctx){return new RunLogs(new File(ctx.getFilesDir(),"logs"));}
    /** A full disk must not replace the reason why a test failed. */
    private static void keepLogs(Context ctx,String label,File... folders){
        try{logs(ctx).collect(label,folders);}catch(IOException ignored){}
    }
}
