package io.github.russianranger.exile4android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

public final class Session extends Service {
    static final String CHANNEL="e4-events", HEAT="e4-heat", PREFS="foundation", STOP="cancel";
    static volatile String action="", progress="";
    static volatile int change;
    /** The servers of a game session are up. */
    static volatile boolean ready;
    /** Play was pressed: the screen opens the game as soon as the servers are up. */
    static volatile boolean launch;
    /** Power, heat and the game's own load during a session. */
    static volatile String live="";
    /** What the last start of the game in this session was started with, or null. */
    static volatile Windows.Choice choice;
    /** Name and password of an account to create. Only in memory, and only until setup has taken them. */
    static volatile String[] login;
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
    static void stop(Context c){if(busy.get())stopAnyway(c);}
    /** From the game's own process, which does not know whether there is anything to stop. */
    static void stopAnyway(Context c){
        try{c.startService(new Intent(c,Session.class).setAction(STOP));}
        catch(IllegalStateException refused){/* Nothing of this app is at work, so there is nothing to stop. */}
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        notices=getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL,"Tasks and game sessions",NotificationManager.IMPORTANCE_LOW));
        // This one has to show up over the game.
        notices.createNotificationChannel(new NotificationChannel(HEAT,"Heat warnings",NotificationManager.IMPORTANCE_HIGH));
        awake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Exile4Android:task");
        awake.setReferenceCounted(false);
    }
    private Notification notification(String text){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,Home.class),flags);
        PendingIntent cancel=PendingIntent.getService(this,2,new Intent(this,Session.class).setAction(STOP),flags);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notice).setContentTitle("Exile4Android")
            .setContentText(ready?live.isEmpty()?"Servers ready. Tap to open the game.":live:text).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true);
        if(cancellable())b.addAction(new Notification.Action.Builder(null,ready?"Save and stop":"Cancel",cancel).build());
        return b.build();
    }
    static boolean cancellable(){return action.startsWith("install")||action.startsWith("probe")||action.startsWith("client")||action.equals("zip-look")||action.equals("zip-unpack")||playing();}
    static boolean playing(){return "play".equals(action);}
    @Override public int onStartCommand(Intent i,int flags,int startId){
        latest=startId;
        String op=i==null?"":i.getAction();
        if(STOP.equals(op)){
            if(cancellable()){cancelled=true;progress=ready?"Saving and stopping":"Stopping after the current operation";}
            if(!busy.get())stopSelf(startId);
            return START_NOT_STICKY;
        }
        if(op==null||op.isEmpty()){stopSelf(startId);return START_NOT_STICKY;}
        if(!busy.compareAndSet(false,true))return START_NOT_STICKY;
        ready=false;action=op;progress="Starting";live="";cancelled=false;change++;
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
        if(e instanceof Stop)return e.getMessage();
        if(e instanceof IOException){
            String msg=e.getMessage();
            if(msg!=null&&msg.matches("(?:Missing ARM64 launcher|Checksum mismatch|Insufficient space|Insufficient staging space|HTTP [0-9]+|Unexpected ELF architecture|Package missing|Package version mismatch|Backup checksum mismatch|Invalid snapshot|Not a foundation profile|Mismatched save pair|Missing backup contents|Unexpected backup entry|Incomplete runtime|Probe log limit|Test programs still running)"))
                return msg;
        }
        return "Operation failed. Check storage and the selected package.";
    }
    /** Of the preparation. A game session has its own. */
    private Vitals heat=new Vitals();
    private Gauges gauges;
    private long measured;
    private void record(String text){
        if(events.size()>=48)events.removeFirst();
        events.add((SystemClock.elapsedRealtime()-began)+" ms · "+text);
    }
    private final Reporter reporter=new Reporter();
    private final class Reporter implements Events {
        public void check()throws InterruptedIOException {if(cancelled)throw new InterruptedIOException();}
        /** Preparing and unpacking are the longest work of all, and they can go on without anybody near. */
        public void look()throws IOException {
            long now=SystemClock.uptimeMillis();
            if(now-measured<5000)return;
            measured=now;
            if(gauges==null)gauges=new Gauges(Session.this);
            heat.add(gauges.read());
            if(calm)calm(true);
            if(!prefs(Session.this).getBoolean("guard",true))return;
            if(action.equals("zip-unpack")){if(heat.warm())rest();}
            else if(heat.tooHot())throw new Stop("The device got too hot, "+Vitals.cause(heat.last())+". Let it cool down, then prepare the folder again.");
        }
        /** Unpacking loses nothing when it waits, so it does that long before the device is really hot. */
        void rest()throws IOException {
            record("Too warm · "+heat.live());
            while(!heat.cooled()){
                update("Waiting until the device has cooled down: "+Vitals.warmth(heat.last())+". Then it goes on by itself.");
                for(int i=0;i<10;i++){check();SystemClock.sleep(500);}
                heat.add(gauges.read());
            }
            record("Going on · "+heat.live());
        }
        public void status(String text){
            if(!text.contains("%"))record(text);
            update(text);
        }
        public void detail(String text){
            record(text);
            if(action.startsWith("probe"))prefs(Session.this).edit().putString("serverStage",text).apply();
        }
        public void progress(String text){
            String warm=action.equals("client-setup")||action.equals("zip-unpack")?heat.live():"";
            unpacked();
            update(warm.isEmpty()?text:text+"\n"+warm);
        }
        /** Notes how far it is, because the app can be ended without a word. */
        void unpacked(){
            SharedPreferences p=prefs(Session.this);
            if(unpacking!=null&&unpacking.percent()!=p.getInt("zipDone",-1))p.edit().putInt("zipDone",unpacking.percent()).apply();
        }
        private void update(String text){
            // A game session keeps talking after "stop", because saving takes a moment.
            if(cancelled&&!playing())return;
            progress=text;
            long now=SystemClock.elapsedRealtime();
            if(now-lastNotice>1200){lastNotice=now;notices.notify(44,notification(text));}
        }
    }
    private void execute(String op,Uri uri){
        began=SystemClock.elapsedRealtime();events.clear();heat=new Vitals();
        SharedPreferences p=prefs(this);
        p.edit().putBoolean("interrupted",true).putString("lastOp",op).commit();
        String result;
        boolean ok=false;
        RuntimePack rt=op.endsWith("server")?RuntimePack.SERVER:RuntimePack.WINDOWS;
        // The screen may go dark during a download, a test or setup, but the processor must not. The time is a backstop.
        if(cancellable()||op.startsWith("saves"))awake.acquire(7*60*60*1000L);
        try{
            switch(op){
                case "client-check":result=check(p,uri);break;
                case "client-setup":result=setup(p);break;
                case "undo":result=undo(p);break;
                case "zip-look":result=lookInto(p,uri);break;
                case "zip-unpack":result=unpack(p);break;
                case "zip-drop":result=drop(p);break;
                case "saves-copy":result=copyNow(p);break;
                case "play":result=play(p);break;
                case "saves-restore":result=restore(p,uri);break;
                case "saves-export":result=send(uri);break;
                case "saves-import":result=receive(p,uri);break;
                case "install-server":case "install-windows":
                    rt.install(this,uri,reporter);
                    p.edit().remove(rt.id+"Passed").apply();
                    if(rt==RuntimePack.WINDOWS){
                        // It may have a better one.
                        p.edit().remove("driver").remove("trouble").apply();
                        // The first start would do it too. Here the player waits anyway.
                        reporter.status("Setting up Windows");
                        RuntimePack.windows(this).prepare();
                    }
                    result="Package verified and installed";break;
                case "probe-server":
                    p.edit().remove("serverPassed").remove("serverResult").putString("serverStage","Starting server tools").apply();
                    String measured=rt.probe(this,reporter,p.getBoolean("fast",true));
                    p.edit().putString("serverResult",measured).putString("serverPassed",rt.hash).apply();
                    result="Servers started, saved and stopped";break;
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
            ready=launch=false;action="";progress="";live="";login=null;busy.set(false);change++;stopSelf(latest);
        });
    }
    /** The folder that the player chose, or null. */
    static File client(Context ctx){
        String path=prefs(ctx).getString("client","");
        return path.isEmpty()?null:new File(path);
    }
    /** Whether the servers and the preparation stay on the small cores, and the game off the fastest one. */
    static boolean cool(Context ctx){return prefs(ctx).getBoolean("cool",true);}
    /** What a prepared folder was prepared with. Another folder, server or game program needs setup again. */
    private static String stamp(File client){return RuntimePack.SERVER.hash+"|"+ClientFolder.original(client)+"|"+client;}
    static boolean prepared(Context ctx){
        File client=client(ctx);
        SharedPreferences p=prefs(ctx);
        return client!=null&&!p.getString("version","").isEmpty()&&stamp(client).equals(p.getString("prepared",""));
    }
    private File folder()throws Stop {
        File client=client(this);
        if(client==null)throw new Stop("Choose the game folder first.");
        if(!FolderAccess.granted())throw new Stop("Allow access to all files first.");
        ClientFolder.look(client);
        return client;
    }
    /** @param tree a newly chosen folder, or null to look at the current one again */
    private String check(SharedPreferences p,Uri tree)throws Exception {
        if(tree!=null)take(p,FolderAccess.path(this,tree));
        File client=folder();
        // Without a version nothing can be prepared or played. A folder that is refused now must not keep its old one.
        p.edit().remove("version").apply();
        if(!RuntimePack.SERVER.installed(this))return "Game folder chosen. Install the local server next.";
        String[] version={""};
        RuntimePack.game(this,reporter,client,game->version[0]=game.check(p.getBoolean("fast",true)).version);
        p.edit().putString("version",version[0]).apply();
        return "Found Path of Exile "+version[0];
    }
    private void take(SharedPreferences p,File chosen)throws Stop {
        ClientFolder.look(chosen);
        if(!chosen.equals(client(this)))p.edit().putString("client",chosen.getPath()).remove("version").remove("prepared").apply();
    }
    /** Looks into a ZIP file that the player has chosen, and finds a place for the game in it. Nothing is unpacked yet. */
    private String lookInto(SharedPreferences p,Uri uri)throws Exception {
        File file=FolderAccess.file(this,uri);
        reporter.status("Looking into "+file.getName());
        Unpacking.Game game;
        try(Zip zip=new Zip(file)){game=Unpacking.find(zip);}
        catch(Stop reason){throw reason;}
        catch(IOException e){throw new Stop("The ZIP cannot be read. Check its memory card, then choose it again.");}
        File best=null;
        for(File parent:FolderAccess.places(this))
            if(best==null||!Unpacking.fits(best,game.size)&&parent.getUsableSpace()>best.getUsableSpace())best=parent;
        if(best==null)throw new Stop("This device has no storage for the game.");
        reporter.detail("Game in a ZIP · "+(game.steam?"Steam, ":"")+game.files.size()+" files, "+Unpacking.gigabytes(game.size)+" from "+Unpacking.gigabytes(file.length()));
        p.edit().putString("zip",file.getPath()).putString("place",Unpacking.free(best).getPath()).putLong("zipSize",game.size).remove("zipDone").apply();
        return "The game is in this ZIP. Unpack it next.";
    }
    /** The one at work, for the notes about how far it is. */
    private Unpacking unpacking;
    /** Unpacks it, or goes on with that, and then uses it. */
    private String unpack(SharedPreferences p)throws Exception {
        File from=new File(p.getString("zip","")),place=new File(p.getString("place",""));
        if(place.getParentFile()==null)throw new Stop("Choose a ZIP first.");
        if(!FolderAccess.granted())throw new Stop("Allow access to all files first.");
        if(!from.isFile())throw new Stop("The ZIP is not there. Insert its memory card, then go on.");
        Unpacking.Host host=new Unpacking.Host(){
            public void look(File folder)throws Exception {
                if(!RuntimePack.SERVER.installed(Session.this))return;
                calm(false);
                try{RuntimePack.game(Session.this,reporter,folder,game->game.check(p.getBoolean("fast",true)));}
                finally{calm(cool(Session.this));}
            }
            public void flush(){
                // An app has no other way to write out everything, and thousands of files one by one would take minutes.
                try{if(!new ProcessBuilder("/system/bin/sync").start().waitFor(3,TimeUnit.MINUTES))record("Still writing");}
                catch(IOException|InterruptedException e){record("Not written out · "+e.getClass().getSimpleName());}
            }
        };
        try(Zip zip=new Zip(from)){
            unpacking=new Unpacking(zip,Unpacking.find(zip),place,reporter,host);
            calm(cool(this));
            if(calm)record("On the small cores");
            try{
                gauges=new Gauges(this);
                heat.add(gauges.read());
                if(p.getBoolean("guard",true)&&Vitals.warm(heat.last()))reporter.rest();
                unpacking.run();
            }
            catch(InterruptedIOException stopped){throw new Stop("Unpacking has stopped at "+unpacking.percent()+" %. It can go on from there.");}
            finally{
                calm(false);
                reporter.unpacked();
                unpacking=null;
            }
        }catch(Stop reason){
            if(!reason.getMessage().equals(SetupProgress.OTHER)&&!reason.getMessage().equals(SetupProgress.MIXED))throw reason;
            // This ZIP is of no use, and only its first files are there.
            drop(p);
            throw new Stop(reason.getMessage()+" Nothing of it was kept, and the ZIP is still there.");
        }
        catch(IOException e){
            record(String.valueOf(e.getMessage()));
            throw new Stop("Unpacking has stopped. Check the memory card, then go on.");
        }
        take(p,place);
        // Only now nobody has to know any more that it came from a ZIP.
        p.edit().remove("zip").remove("place").remove("zipSize").remove("zipDone").commit();
        Unpacking.forget(place);
        return "The game is unpacked. "+check(p,null)+(p.getString("version","").isEmpty()?"":". Prepare the folder next.");
    }
    /** The thread that unpacks is on the small cores. */
    private boolean calm;
    /** In cool mode it stays there, and has little weight beside everything else. What it starts inherits both. */
    private void calm(boolean yes){
        android.os.Process.setThreadPriority(yes?android.os.Process.THREAD_PRIORITY_BACKGROUND:android.os.Process.THREAD_PRIORITY_DEFAULT);
        List<Cores.Group> groups=Cores.groups();
        String small=Cores.small(groups);
        calm=!small.isEmpty()&&Cores.keep(android.os.Process.myTid(),yes?small:Cores.all(groups))&&yes;
    }
    /** Deletes what was unpacked of a game that is not complete. */
    private String drop(SharedPreferences p)throws Exception {
        reporter.status("Deleting what was unpacked");
        try{Unpacking.drop(new File(p.getString("place","")));}
        catch(IOException e){throw new Stop("Not everything could be deleted. Check that storage, then try again.");}
        p.edit().remove("zip").remove("place").remove("zipSize").remove("zipDone").apply();
        return "What was unpacked is deleted. The ZIP is still there.";
    }
    private String setup(SharedPreferences p)throws Exception {
        File client=folder(),data=new File(RuntimePack.profile(this),"data");
        // What setup puts aside only moves. Its copies still need their full space beside it.
        long needed=ClientFolder.missing(client)+(32L<<20);
        if(client.getUsableSpace()<needed)throw new Stop("Free "+(needed/1000000+1)+" MB beside the game first.");
        if(getNoBackupFilesDir().getUsableSpace()<1L<<30)throw new Stop("Free 1 GB of internal storage first.");
        SaveCopies copies=new SaveCopies(client,characters);
        String[] account=login==null?new String[]{null,null}:login;
        login=null;
        settle(data);
        if(p.getBoolean("uncopied",false)&&SaveCopies.exist(data))copy(copies,data);
        String back=!SaveCopies.exist(data)&&account[0]==null&&copies.list().length>0?bringBack(copies,data):"";
        p.edit().remove("prepared").apply();
        String[] version={""},name={""};
        try{
            RuntimePack.game(this,reporter,client,game->{
                try{version[0]=game.setup(p.getBoolean("fast",true),account[0],account[1]).version;}
                finally{name[0]=game.account;}
            });
        }finally{
            // Also after a failure. Without the name nobody can log in, and the next setup would ask for an account again.
            if(!name[0].isEmpty())p.edit().putString("account",name[0]).apply();
        }
        p.edit().putString("prepared",stamp(client)).putString("version",version[0]).apply();
        return "Ready to play"+back+copy(copies,data);
    }
    /** The newest copy that the servers can go on with. Returns what the player has to know about it. */
    private String bringBack(SaveCopies copies,File data)throws Exception {
        int useless=0;
        for(File copy:copies.list())try{
            copies.restore(copy,data,"");
            reporter.detail("Characters restored from "+copy.getName());
            return useless==0?"":". Your characters come from the copy of "+Home.when(copy)+", because "+(useless==1?"the newest one is":"newer ones are")+" damaged.";
        }catch(SaveCopies.Damaged e){useless++;record("Useless copy · "+copy.getName()+" · "+e.getMessage());}
        throw new Stop("No copy of your characters can be used. To begin anew, prepare the folder once more.");
    }
    private String undo(SharedPreferences p)throws Exception {
        File client=folder();
        p.edit().remove("prepared").apply();
        String stays;
        try{stays=ClientFolder.undo(client);}
        catch(IOException e){throw new Stop("The changes could not all be taken out. Close the game, check the memory card and press Undo again.");}
        return stays.isEmpty()?"Changes taken out of the game folder":"The changes are taken out, but not all. "+stays;
    }
    /** Looks whether the game, its patched copy and its login list are still those of the preparation. */
    private void same(SharedPreferences p,File client)throws Stop {
        File profile=RuntimePack.profile(this);
        reporter.status("Looking whether the game is still the same");
        String trouble;
        try{
            trouble=Prepared.known(profile)||Prepared.adopt(profile,client)?Prepared.changed(profile,client)
                :"The game folder is not as an older version of this app has left it";
        }catch(IOException e){throw new Stop("The game folder cannot be read. Check its memory card.");}
        if(trouble==null)return;
        p.edit().remove("prepared").apply();
        throw new Stop(trouble+". Prepare the folder again, under Setup.");
    }
    private String play(SharedPreferences p)throws Exception {
        File client=folder(),data=new File(RuntimePack.profile(this),"data");
        if(!prepared(this))throw new Stop("Prepare the game folder first.");
        Vitals.Reading now=new Gauges(this).read();
        if(p.getBoolean("guard",true)&&Vitals.critical(now))throw new Stop("The device is too hot to play, "+Vitals.cause(now)+". Let it cool down first.");
        same(p,client);
        try{ClientFolder.tidy(client);}catch(IOException stays){/* These files only take a few KB. */}
        SaveCopies copies=new SaveCopies(client,characters);
        settle(data);
        // The servers would make new ones, and the copies of those would push out the real ones.
        if(!SaveCopies.exist(data))throw new Stop("Your characters are gone from the storage of this app. Prepare the game folder again. That brings back the newest copy.");
        // The last session was cut off, and nothing has copied what it left.
        if(p.getBoolean("uncopied",false)&&copy(copies,data).equals(DAMAGED)&&copies.list().length>0)throw new Stop(DAMAGED.substring(2));
        p.edit().putBoolean("uncopied",true).commit();
        notices.cancel(45);
        choice=null;
        Play[] play={null};
        try{
            RuntimePack.game(this,reporter,client,game->{
                play[0]=new Play(client,game);
                try{game.serve(p.getBoolean("fast",true),play[0]);}
                finally{play[0].keep(p);}
            });
        }catch(Stop reason){
            // The servers are stopped here too. What they have saved up to now is worth a copy.
            String trouble=copy(copies,data);
            if(play[0]==null||play[0].watch==null)throw reason;
            // He was in the game, which ends with its server.
            notice(HEAT,"The servers have stopped: "+reason.getMessage()+(reason.getMessage().endsWith(".")?"":"."));
            throw new Stop(reason.getMessage()+(trouble.isEmpty()?" · Characters copied":trouble));
        }catch(Exception e){
            copy(copies,data);
            if(play[0]!=null&&play[0].watch!=null)notice(HEAT,"The servers have stopped unexpectedly, and the game with them.");
            throw e;
        }finally{ready=false;}
        SessionWatch watch=play[0].watch;
        String trouble=copy(copies,data),reason=watch==null?"":watch.reason();
        String result=(reason.isEmpty()?"":reason+". ")+"Progress saved. Servers stopped"+trouble;
        // The game is in front now. This tells why the servers are gone.
        if(!reason.isEmpty())notice(CHANNEL,result);
        if(trouble.equals(DAMAGED))throw new Stop(result);
        if(watch!=null&&watch.failed())
            throw new Stop(result+(trouble.isEmpty()?". ":" ")+(p.getBoolean("quick",false)?"Go back to careful translation under Setup.":"Try the other renderer on the Play page."));
        return result;
    }
    private void notice(String channel,String text){
        PendingIntent open=PendingIntent.getActivity(this,3,new Intent(this,Home.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        notices.notify(45,new Notification.Builder(this,channel).setSmallIcon(R.drawable.notice).setContentTitle("Exile4Android").setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build());
    }
    /** One game session, from the moment the servers are up: what it costs, and when it ends. */
    private final class Play implements LocalGame.Phase,SessionWatch.Host {
        private final File client;
        private final LocalGame game;
        private final Gauges gauges=new Gauges(Session.this);
        private final String began=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new Date());
        private final boolean cool=cool(Session.this);
        private long since,noticed,framed,thawed;
        private final PowerManager power=getSystemService(PowerManager.class);
        /** Keeps the device awake after the lid was closed, until the game server has saved once more. The time is a backstop. */
        private final PowerManager.WakeLock last=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Exile4Android:save");
        private final LastSave closing=new LastSave(new File(RuntimePack.profile(Session.this),"data"));
        private final BroadcastReceiver dark=new BroadcastReceiver(){
            @Override public void onReceive(Context context,Intent intent){last.acquire(LastSave.MOST+10000);closing.begin(SystemClock.uptimeMillis());}
        };
        private final Windows windows=RuntimePack.windows(Session.this);
        private final FrameRate rate=new FrameRate();
        /** What the game's process tells all the time, or null if that is not possible. */
        private Meter meter;
        /** While this holds on to the game's process, Android knows that it is still needed. */
        private final ServiceConnection link=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,IBinder service){}
            // The game has ended, and its process with it. Android would only start an empty one in its place.
            @Override public void onServiceDisconnected(ComponentName name){hold(false);}
        };
        private boolean held;
        private synchronized void hold(boolean wanted){
            if(held==wanted)return;
            held=wanted;
            if(wanted)GameLink.hold(Session.this,link);else unbindService(link);
        }
        /** Null until the servers are up. */
        SessionWatch watch;
        Play(File client,LocalGame game){this.client=client;this.game=game;}

        public void ready(){
            // What the last game has left does not count.
            try{GameState.forget(windows.box);meter=new Meter(windows.box,true);}catch(IOException e){record("No numbers from the game · "+e.getClass().getSimpleName());}
            since=SystemClock.uptimeMillis();
            watch=new SessionWatch(this,prefs(Session.this).getBoolean("guard",true));
            ready=true;change++;
            // The game keeps the device awake now. With the screen off, everything may sleep.
            if(awake.isHeld())awake.release();
            last.setReferenceCounted(false);
            registerReceiver(dark,new IntentFilter(Intent.ACTION_SCREEN_OFF));
            hold(true);
            notices.notify(44,notification(""));
        }
        public boolean over(boolean asked){
            long now=SystemClock.uptimeMillis();
            boolean end=watch.step(now,asked);
            // Somebody has opened it again after it was closed.
            if(watch.state().runs())hold(true);
            // The game is kept still while something covers it or the lid is closed. Those are no stalls of the game.
            if(covered()||!power.isInteractive())thawed=now;
            if(now-framed>=5000&&meter!=null){framed=now;rate.look(now,meter.pictures(),meter.stalls(),watch.playing(),now-thawed<7000);}
            if(closing.waiting()){
                game.world.look();
                String saved=closing.look(now,game.world.troubles());
                if(saved!=null){record("Lid closed · "+saved);if(last.isHeld())last.release();}
            }
            List<String> parts=new ArrayList<>(Arrays.asList(rate.live(),watch.vitals.live(),watch.game()));
            parts.removeIf(String::isEmpty);
            live=String.join(" · ",parts);
            if(watch.closing()&&!end)progress="Closing the game, then saving";
            // Every notice wakes the system's own screen, so not with every look.
            if(now-noticed>=30000){noticed=now;notices.notify(44,notification(""));}
            return end;
        }
        public void stopping(){ready=false;awake.acquire(5*60*1000L);change++;}

        public Vitals.Reading gauges(){return gauges.read();}
        public GameState game(){return GameState.read(windows.box);}
        public int players(){game.world.look();return game.world.players();}
        public boolean covered(){return meter!=null&&meter.frozen();}
        public void close(){
            try{GameState.close(windows.box);}catch(IOException e){record("The game could not be asked to close");}
            // It hears that only while it runs.
            if(held)GameLink.thaw(Session.this);
        }
        public void warn(String text){
            record(text);
            notice(HEAT,text);
        }

        /** Keeps what was measured, for the Diagnostics page and as a line in the game folder. */
        void keep(SharedPreferences p){
            if(watch==null){p.edit().putString("sessionResult",game.summary).apply();return;}
            unregisterReceiver(dark);
            if(last.isHeld())last.release();
            // The game ends with this, because without the servers there is nothing that it could go on with.
            hold(false);
            Vitals vitals=watch.vitals;
            game.world.look();
            String cost=watch.game(),heat=vitals.summary(),frames=rate.summary(),lid=closing.summary();
            int slow=game.world.slow();
            p.edit().putString("sessionResult",game.summary+(frames.isEmpty()?"":" · "+frames)+(heat.isEmpty()?"":" · "+heat)+(cost.isEmpty()?"":" · "+cost)+(slow==0?"":" · server late "+slow+"×")+(lid.isEmpty()?"":" · "+lid)
                +(watch.reason().isEmpty()?"":" · "+watch.reason())).apply();
            Map<String,String> row=new HashMap<>();
            row.put("date",began);row.put("app",BuildConfig.VERSION_NAME);
            row.put("minutes",String.valueOf((SystemClock.uptimeMillis()-since+30000)/60000));
            // Not what is chosen now: that may be for the next time.
            Windows.Choice last=choice;
            if(last!=null){row.put("settings",last.settings);row.put("limit",String.valueOf(last.limit));row.put("translation",last.fast?"fast":"careful");}
            row.put("cool",cool?"yes":"no");
            if(rate.known()){row.put("fps",String.format(Locale.US,"%.0f",rate.usual()));row.put("fps_low",String.format(Locale.US,"%.0f",rate.low()));row.put("stalls",String.valueOf(rate.stalls()));}
            if(last!=null){
                Map<String,String> own=windows.own();
                row.put("game_limit",own.getOrDefault("limit",""));row.put("resolution",own.getOrDefault("resolution",""));
            }
            if(watch.thread()>=0)row.put("game_thread",String.valueOf(watch.thread()));
            if(vitals.watts()>0)row.put("watts",String.format(Locale.US,"%.1f",vitals.watts()));
            if(vitals.first()!=null&&vitals.first().temperature>0){
                row.put("battery_from",String.valueOf(vitals.first().temperature/10));row.put("battery_to",String.valueOf(vitals.hottest()/10));
            }
            if(vitals.core()>0)row.put("processor_to",String.valueOf(vitals.core()));
            if(vitals.heat()>=0)row.put("heat",String.valueOf(vitals.heat()));
            if(game.load!=null){row.put("servers_percent",String.format(Locale.US,"%.0f",game.load[0]+game.load[1]));row.put("servers_mb",String.format(Locale.US,"%.0f",game.load[2]));}
            GameState state=watch.state();
            if(state.cores()>0){row.put("game_cores",String.format(Locale.US,"%.1f",state.cores()));row.put("game_mb",String.valueOf(watch.memory()));}
            row.put("slow_steps",String.valueOf(slow));row.put("end",watch.reason());
            if(vitals.dark()>0){row.put("screen_off",String.valueOf(vitals.dark()));row.put("asleep",vitals.asleep()<0?"charging":String.valueOf(vitals.asleep()));}
            try{SessionList.add(client,row);}catch(IOException e){record("The game folder did not take the session's line");}
        }
    }
    /** What the copies of the characters need from this app: the servers' own database program, and Android's storage. */
    private final SaveCopies.Host characters=new SaveCopies.Host(){
        public String check(File folder)throws Exception {
            String trouble;
            try{trouble=RuntimePack.saves(Session.this,folder,prefs(Session.this).getBoolean("fast",true));}
            catch(Exception unknown){
                record("Characters not checked · "+unknown.getClass().getSimpleName());
                throw new Stop("The copy could not be checked, so nothing has changed. Run the test of the local server, under Setup.");
            }
            record("Characters checked · "+(trouble==null?"sound":trouble));
            return trouble;
        }
        /** Whatever happens next, the coming session begins with a copy of this state. */
        public void account(String name)throws IOException {
            if(!prefs(Session.this).edit().putString("account",name).putBoolean("uncopied",true).commit())throw new IOException("Account not noted");
        }
        public void sync(File folder)throws Exception {new AndroidStorage().syncDirectory(folder);}
    };
    private static final String DAMAGED=". The database of your characters is damaged. Go back to a copy, on the Backups page.";
    /** The last copy was checked by the servers' own database program. */
    private boolean checked;

    /** Completes a change of the characters that was cut off. Before that nobody may open their databases. */
    private boolean settle(File data)throws Stop {
        try{return SaveCopies.finish(data,characters);}
        catch(Exception e){
            record("Characters · "+e.getClass().getSimpleName());
            throw new Stop("Going back to a copy of your characters is not complete, and the storage of this device does not let the app go on. Restart the device, then try again. No copy is lost.");
        }
    }
    /** The copy is an extra. Without it the progress is still safe in the profile. */
    private String copy(SaveCopies copies,File data){
        checked=false;
        try{
            checked=copies.create(data,prefs(this).getString("account",""));
            prefs(this).edit().remove("uncopied").apply();
            return "";
        }catch(SaveCopies.Damaged e){return DAMAGED;}
        catch(Exception e){
            record("Copy of the saves · "+e.getClass().getSimpleName());
            return ". The game folder could not take a copy of the saves.";
        }
    }
    /** By hand, or by itself after something was cut off. */
    private String copyNow(SharedPreferences p)throws Exception {
        File data=new File(RuntimePack.profile(this),"data");
        String before=p.getBoolean("cut",false)?"The last session was cut off. The server saves every 15 seconds, so little can be missing. ":"";
        p.edit().remove("cut").apply();
        try{
            if(settle(data))before+="Going back to a copy was interrupted. It is complete now. ";
            if(!SaveCopies.exist(data))throw new Stop("There are no characters yet.");
            String trouble=copy(new SaveCopies(folder(),characters),data);
            if(trouble.equals(DAMAGED))throw new Stop(DAMAGED.substring(2));
            if(!trouble.isEmpty())throw new Stop("The game folder could not take a copy. Check its memory card and the free space.");
        }catch(Stop reason){throw new Stop(before+reason.getMessage());}
        return before+"Your characters are copied into the game folder."+(checked?"":" The copy could not be checked. That needs the local server, under Setup.");
    }
    /** @param which names one copy in the game folder */
    private String restore(SharedPreferences p,Uri which)throws Exception {
        SaveCopies copies=new SaveCopies(folder(),characters);
        for(File copy:copies.list())if(which!=null&&copy.getName().equals(which.getSchemeSpecificPart()))
            return restore(p,copies,copy,"Your characters are those of "+Home.when(copy)+" again"," Choose an older one.");
        throw new Stop("This copy is no longer there.");
    }
    private String restore(SharedPreferences p,SaveCopies copies,File copy,String done,String advice)throws Exception {
        if(!RuntimePack.SERVER.installed(this))throw new Stop("Download the local server first, under Setup. It checks a copy before anything changes.");
        File data=new File(RuntimePack.profile(this),"data");
        settle(data);
        try{copies.restore(copy,data,p.getString("account",""));}
        catch(SaveCopies.Damaged e){throw new Stop("This copy cannot be used. "+e.getMessage()+". Nothing has changed."+advice);}
        catch(Stop reason){throw reason;}
        catch(IOException e){
            record("Characters · "+e.getClass().getSimpleName());
            // Either it is so far that it can be completed, or nothing has happened yet.
            if(!settle(data))throw new Stop("Your characters are as they were. Check the memory card of the game folder and the free space, then try again.");
        }
        // Otherwise the newest copy would be of the state that he did not want.
        return done+copy(copies,data);
    }
    /** Writes the newest copy to a place of the player's choice, outside the game folder, and reads it from there again. */
    private String send(Uri to)throws Exception {
        File data=new File(RuntimePack.profile(this),"data");
        settle(data);
        File client=folder(),place=FolderAccess.document(this,to);
        if(place!=null&&place.getPath().startsWith(client.getPath()+"/")){
            // Android has made an empty file there already.
            try{DocumentsContract.deleteDocument(getContentResolver(),to);}catch(Exception left){record("Empty file stays · "+left.getClass().getSimpleName());}
            throw new Stop("This is the game folder, which has these copies already. Choose a place outside of it.");
        }
        SaveCopies copies=new SaveCopies(client,characters);
        String trouble=SaveCopies.exist(data)?copy(copies,data):"";
        if(copies.list().length==0)throw new Stop("There is no copy of your characters yet"+trouble);
        File copy=copies.list()[0];
        try(OutputStream out=output(to)){java.nio.file.Files.copy(copy.toPath(),out);}
        catch(IOException e){throw new Stop("The copy did not get there. Choose another place.");}
        // A place in the network can take it and lose it.
        String arrived="";
        try(InputStream in=Objects.requireNonNull(getContentResolver().openInputStream(to))){arrived=SaveCopies.sum(in);}
        catch(Exception e){record("Copy elsewhere · "+e.getClass().getSimpleName());}
        try(InputStream in=new FileInputStream(copy)){
            if(!arrived.equals(SaveCopies.sum(in)))throw new Stop("The copy cannot be read again from there. Do not rely on it, and choose another place.");
        }
        return "The copy of "+Home.when(copy)+" is there too, and it can be read."+(FolderAccess.beside(this,to,client)?" But that is on the same storage as the game. Another one would be safer.":"")+trouble.replaceFirst("^[.]","");
    }
    /** Goes back to a copy from such a place. */
    private String receive(SharedPreferences p,Uri from)throws Exception {
        SaveCopies copies=new SaveCopies(folder(),characters);
        File file=new File(getNoBackupFilesDir(),"incoming.zip");
        try{
            try(InputStream in=Objects.requireNonNull(getContentResolver().openInputStream(from));FileOutputStream out=new FileOutputStream(file)){
                byte[] buffer=new byte[65536];
                long left=1L<<30;
                int n;
                while((n=in.read(buffer))!=-1){
                    if((left-=n)<0)throw new Stop("This file is far too large for a copy of your characters.");
                    out.write(buffer,0,n);
                }
            }catch(Stop reason){throw reason;}
            catch(IOException e){throw new Stop("This file cannot be read. Choose it again.");}
            return restore(p,copies,file,"Your characters are those of the file now","");
        }finally{java.nio.file.Files.deleteIfExists(file.toPath());}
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
            .put("testStep",p.getInt("step",-1));
        for(RuntimePack pack:new RuntimePack[]{RuntimePack.SERVER,RuntimePack.WINDOWS}){
            json.put(pack.id,new JSONObject().put("tag",pack.tag).put("installed",pack.installed(this))
                .put("probePassed",pack.hash.equals(p.getString(pack.id+"Passed",""))));
        }
        Windows windows=RuntimePack.windows(this);
        Check check=Check.read(windows.box,client(this));
        json.put("gameTest",check==null?"untested":check.toString())
            .put("serverStage",p.getString("serverStage","untested")).put("serverResult",p.getString("serverResult","untested"))
            .put("fastModeAllowed",p.getBoolean("fast",true))
            .put("game",game(p)).put("power",power())
            .put("soc",Build.SOC_MODEL);
        try(ZipOutputStream zip=new ZipOutputStream(output(uri))){
            zip.putNextEntry(new ZipEntry("device.json"));zip.write(json.toString(2).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            zip.putNextEntry(new ZipEntry("stages.txt"));zip.write(p.getString("history","").getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            RuntimePack.logs(this).exportTo(zip);
            // What the player has said with /bug in the game's chat. The servers keep the last hundred.
            File[] notes=new File(RuntimePack.profile(this),"logs/bug-reports").listFiles((folder,name)->name.matches("br-[0-9a-f-]{20}[.]json"));
            if(notes!=null)for(File note:notes){
                zip.putNextEntry(new ZipEntry("bugs/"+note.getName()));java.nio.file.Files.copy(note.toPath(),zip);zip.closeEntry();
            }
            File client=client(this);
            List<File> logs=new ArrayList<>(windows.logs());
            if(client!=null)logs.addAll(ClientFolder.logs(client));
            for(File log:logs)try{
                zip.putNextEntry(new ZipEntry("logs/game/"+log.getName()));RunLogs.copy(log,zip);zip.closeEntry();
            }catch(IOException gone){/* The card may be out. The rest of the report still counts. */}
            zip.putNextEntry(new ZipEntry("logs/game/settings.txt"));zip.write(windows.report().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
    }
    /** What this device tells about its cores, its battery and its heat, as it is and without our own judgement. */
    private JSONObject power()throws JSONException {
        JSONArray cores=new JSONArray();
        for(Cores.Group group:Cores.groups())cores.put(group.cores+" @ "+group.fastest/1000+" MHz");
        Gauges gauges=new Gauges(this);
        Vitals.Reading now=gauges.read();
        return new JSONObject().put("cores",cores).put("servers",Cores.small(Cores.groups())).put("game",Cores.game(Cores.groups()))
            .put("current",now.current).put("millivolts",now.millivolts).put("temperature",now.temperature).put("level",now.level)
            .put("charging",now.charging).put("processor",now.processor).put("sensors",gauges.thermometer.sensors()).put("heat",now.heat).put("clocks",new JSONArray(now.clocks));
    }
    /** Sizes and names only. No account, and no path except the last folder's name. */
    private JSONObject game(SharedPreferences p)throws JSONException {
        File client=client(this);
        JSONObject json=new JSONObject().put("allFiles",FolderAccess.granted()).put("chosen",client!=null).put("version",p.getString("version",""))
            .put("prepared",prepared(this)).put("session",p.getString("sessionResult","none yet")).put("settings",p.getString("settings",Windows.DIRECTX))
            .put("zip",p.contains("zip")?p.getInt("zipDone",0)+" % of "+Unpacking.gigabytes(p.getLong("zipSize",0)):"")
            .put("frameLimit",p.getInt("limit",30)).put("cool",cool(this)).put("heatGuard",p.getBoolean("guard",true)).put("fastTranslation",p.getBoolean("quick",false))
            .put("driver",p.getString("driver","")).put("driverTrouble",p.getString("trouble",""));
        if(client==null)return json;
        json.put("folder",client.getName()).put("volume",FolderAccess.label(this,client).split(" / ")[0]).put("free",client.getUsableSpace())
            .put("settingsApplied",RuntimePack.windows(this).applied(p.getString("settings",Windows.DIRECTX))).put("loginList",LoginList.describe(client));
        JSONObject files=new JSONObject();
        for(String name:new String[]{"PathOfExile.exe","PathOfExileSteam.exe","Game.exe","Game.patched.exe","Content.ggpk","Bundles2/_.index.bin","gateway_list.txt","logs/Client.txt"})
            files.put(name,new File(client,name).length());
        SaveCopies copies=new SaveCopies(client);
        return json.put("files",files).put("copies",copies.list().length).put("damagedCopies",copies.damaged().length);
    }
    @Override public void onDestroy(){cancelled=true;worker.shutdown();super.onDestroy();}
}
