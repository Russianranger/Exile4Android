package io.github.russianranger.exile4android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

public final class Session extends Service {
    static final String CHANNEL="e4-events", PREFS="foundation", STOP="cancel";
    static volatile String action="", progress="";
    static volatile int change;
    static volatile boolean frames;
    static final AtomicBoolean busy=new AtomicBoolean();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private final ArrayDeque<String> events=new ArrayDeque<>();
    private int latest;
    private long began;
    private NotificationManager notices;
    private PowerManager.WakeLock awake;
    private long lastNotice;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,MODE_PRIVATE);}
    static void request(Context c,String op,Uri uri){
        Intent intent=new Intent(c,Session.class).setAction(op);
        if(uri!=null)intent.setData(uri);
        c.startForegroundService(intent);
    }
    static void stop(Context c){if(busy.get())c.startService(new Intent(c,Session.class).setAction(STOP));}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        notices=getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL,"Foundation checks",NotificationManager.IMPORTANCE_LOW));
        awake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Exile4Android:task");
        awake.setReferenceCounted(false);
    }
    private Notification notification(String text){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,Home.class),flags);
        PendingIntent cancel=PendingIntent.getService(this,2,new Intent(this,Session.class).setAction(STOP),flags);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.mark).setContentTitle("Exile4Android")
            .setContentText(text).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true);
        if(cancellable())b.addAction(new Notification.Action.Builder(null,"Cancel",cancel).build());
        return b.build();
    }
    static boolean cancellable(){return action.startsWith("install")||action.startsWith("probe");}
    @Override public int onStartCommand(Intent i,int flags,int startId){
        latest=startId;
        String op=i==null?"":i.getAction();
        if(STOP.equals(op)){
            if(cancellable()){cancelled=true;progress="Stopping after the current operation";}
            if(!busy.get())stopSelf(startId);
            return START_NOT_STICKY;
        }
        if(op==null||op.isEmpty()){stopSelf(startId);return START_NOT_STICKY;}
        if(!busy.compareAndSet(false,true))return START_NOT_STICKY;
        frames=false;action=op;progress="Starting";cancelled=false;change++;
        startForeground(44,notification(progress));
        Uri uri=i.getData();worker.execute(()->execute(op,uri));
        return START_NOT_STICKY;
    }
    static String error(Exception e){
        if(e instanceof InterruptedIOException&&!(e instanceof java.net.SocketTimeoutException))return "Cancelled";
        if(e instanceof android.database.sqlite.SQLiteException)return "SQLite check failed. The previous profile is available.";
        if(e instanceof java.net.SocketException||e instanceof java.net.UnknownHostException||e instanceof java.net.SocketTimeoutException)
            return "Connection interrupted. Retry or import the ZIP.";
        if(e instanceof SecurityException)return "Access denied. Reselect the file.";
        if(e instanceof WineProgress.Stop||e instanceof ServerProgress.Stop)return e.getMessage();
        if(e instanceof IOException){
            String msg=e.getMessage();
            if(msg!=null&&msg.matches("(?:Missing ARM64 launcher|Checksum mismatch|Insufficient space|Insufficient staging space|HTTP [0-9]+|Unexpected ELF architecture|Package missing|Package version mismatch|Backup checksum mismatch|Invalid snapshot|Not a foundation profile|Mismatched save pair|Missing backup contents|Unexpected backup entry|Incomplete runtime|Probe log limit|PRoot check failed|Test programs still running)"))
                return msg;
        }
        return "Operation failed. Check storage and the selected package.";
    }
    private void record(String text){
        if(events.size()>=48)events.removeFirst();
        events.add((SystemClock.elapsedRealtime()-began)+" ms · "+text);
    }
    private final Events reporter=new Events(){
        public void check()throws InterruptedIOException {if(cancelled)throw new InterruptedIOException();}
        public void status(String text){
            if(!text.contains("%"))record(text);
            update(text);
        }
        public void detail(String text){
            record(text);
            prefs(Session.this).edit().putString("probe-windows".equals(action)?"wineStage":"serverStage",text).apply();
        }
        public void progress(String text,boolean rendering){
            frames=rendering;
            update(text);
        }
        private void update(String text){
            if(cancelled)return;
            progress=text;
            long now=SystemClock.elapsedRealtime();
            if(now-lastNotice>1200){lastNotice=now;notices.notify(44,notification(text));}
        }
    };
    private void execute(String op,Uri uri){
        began=SystemClock.elapsedRealtime();events.clear();
        SharedPreferences p=prefs(this);
        p.edit().putBoolean("interrupted",true).putString("lastOp",op).commit();
        String result;
        boolean ok=false;
        RuntimePack rt=op.endsWith("server")?RuntimePack.SERVER:RuntimePack.WINDOWS;
        // The screen may go dark during a download or a test, but the processor must not. Two hours is only a backstop.
        if(cancellable())awake.acquire(2*60*60*1000L);
        try{
            switch(op){
                case "install-server":case "install-windows":
                    rt.install(this,uri,reporter);
                    p.edit().remove(rt.id+"Passed").apply();
                    result="Package verified and installed";break;
                case "probe-server":case "probe-windows":
                    p.edit().remove(rt.id+"Passed").apply();
                    if(rt==RuntimePack.WINDOWS)p.edit().remove("display").remove("adapter").putString("wineStage","Starting Windows tools").apply();
                    else p.edit().remove("serverResult").putString("serverStage","Starting server tools").apply();
                    try{
                        String measured=rt.probe(this,reporter,p.getBoolean("fast",true));
                        if(rt==RuntimePack.SERVER)p.edit().putString("serverResult",measured).apply();
                    }finally{
                        if(rt==RuntimePack.WINDOWS){
                            record("DXVK adapter · "+rt.adapter);
                            p.edit().putString("adapter",rt.adapter).apply();
                        }
                    }
                    p.edit().putString(rt.id+"Passed",rt.hash).apply();
                    result=rt==RuntimePack.SERVER?"Servers started, saved and stopped":"Windows render test completed";break;
                case "report":
                    report(uri);result="Diagnostics exported";break;
                default:
                    ProfileStore store=new ProfileStore(new File(getNoBackupFilesDir(),"test-profile"),new AndroidStorage());
                    switch(op){
                        case "refresh": result="Profile checked";break;
                        case "advance":store.advance();result="Test progress saved";break;
                        case "backup":store.backup();result="Snapshot verified";break;
                        case "restore":store.restore();result="Latest snapshot restored";break;
                        case "rollback":store.rollback();result="Previous generation restored";break;
                        case "export":
                            try(OutputStream out=output(uri)){store.exportTo(out);}result="Test snapshot exported";break;
                        case "import":
                            try(InputStream in=Objects.requireNonNull(getContentResolver().openInputStream(uri))){store.importFrom(in);}
                            result="Test snapshot imported";break;
                        default:throw new IOException();
                    }
                    p.edit().putInt("step",store.checkpoint()).putBoolean("snap",store.hasSnapshot())
                        .putBoolean("rollback",store.canRollback()).apply();
            }
            ok=true;
        }catch(Exception e){
            record(e.getClass().getSimpleName());
            result=error(e);
        }finally{if(awake.isHeld())awake.release();}
        long elapsed=SystemClock.elapsedRealtime()-began;
        if(!op.equals("report")&&!op.equals("refresh")){
            record(result);
            String entry=op+" · "+(ok?"OK":"STOP")+" · "+elapsed+" ms\n"+String.join("\n",events);
            String history=entry+"\n\n"+p.getString("history","");
            p.edit().putString("history",history.substring(0,Math.min(history.length(),6000))).apply();
        }
        SharedPreferences.Editor edit=p.edit().putBoolean("interrupted",false);
        if(!op.equals("refresh")||!ok)edit.putString("last",result).putBoolean("ok",ok);
        edit.commit();
        new Handler(Looper.getMainLooper()).post(()->{
            stopForeground(STOP_FOREGROUND_REMOVE);
            frames=false;action="";progress="";busy.set(false);change++;stopSelf(latest);
        });
    }
    private OutputStream output(Uri uri)throws Exception{
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException();
        return Objects.requireNonNull(getContentResolver().openOutputStream(uri,"wt"));
    }
    private void report(Uri uri)throws Exception{
        SharedPreferences p=prefs(this);
        JSONObject json=new JSONObject();
        json.put("version",BuildConfig.VERSION_NAME).put("versionCode",BuildConfig.VERSION_CODE)
            .put("sdk",Build.VERSION.SDK_INT).put("model",Build.MODEL).put("abis",new JSONArray(Arrays.asList(Build.SUPPORTED_ABIS)))
            .put("pssKiB",Debug.getPss()).put("freeStorage",getFilesDir().getUsableSpace())
            .put("thermal",getSystemService(PowerManager.class).getCurrentThermalStatus())
            .put("testStep",p.getInt("step",-1)).put("hardwareBuffer",p.getBoolean("hardware",true));
        for(RuntimePack pack:new RuntimePack[]{RuntimePack.SERVER,RuntimePack.WINDOWS}){
            json.put(pack.id,new JSONObject().put("tag",pack.tag).put("installed",pack.installed(this))
                .put("probePassed",pack.hash.equals(p.getString(pack.id+"Passed",""))));
        }
        json.put("display",p.getString("display","untested"))
            .put("wineStage",p.getString("wineStage","untested"))
            .put("serverStage",p.getString("serverStage","untested")).put("serverResult",p.getString("serverResult","untested"))
            .put("fastModeAllowed",p.getBoolean("fast",true))
            .put("dxvkAdapter",p.getString("adapter","untested"))
            .put("packagedRenderer","DXVK 2.7.1 / Turnip 25.2.8")
            .put("soc",Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:"unreported");
        try(ZipOutputStream zip=new ZipOutputStream(output(uri))){
            zip.putNextEntry(new ZipEntry("device.json"));zip.write(json.toString(2).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            zip.putNextEntry(new ZipEntry("stages.txt"));zip.write(p.getString("history","").getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            RuntimePack.logs(this).exportTo(zip);
        }
    }
    @Override public void onDestroy(){cancelled=true;worker.shutdown();super.onDestroy();}
}
